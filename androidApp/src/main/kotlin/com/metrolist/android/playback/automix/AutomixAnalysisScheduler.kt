/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Runs Automix track analysis in the background (task A5).
 */

package com.metrolist.android.playback.automix

import android.content.Context
import android.media.MediaExtractor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.core.net.toUri
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.LegacyAudioFile
import com.metrolist.android.playback.LegacyAudioSource
import com.metrolist.android.playback.directMediaChunkSize
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.isLive
import com.metrolist.shared.model.isPodcast
import com.metrolist.shared.playback.automix.AnalysisStore
import com.metrolist.shared.playback.automix.MonoPcmSource
import com.metrolist.shared.playback.automix.TrackAnalysis
import com.metrolist.shared.playback.automix.TrackAnalyzer
import com.metrolist.shared.playback.ffmpeg.HttpRangeInputStream
import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Decides which tracks get analysed, in what order, and runs the analysis off the playback path.
 *
 * - **Triggers.** [onTracksChanged] (the current and next track when playback moves) and [onDownloadCompleted].
 * - **Order.** Work on a local file comes before work on a stream. Among files, the current track goes first,
 *   then the next one, then the download backlog; each group is first-come first-served. Streams are fetched only
 *   on an unmetered network.
 * - **One at a time**, on a single dedicated thread at `THREAD_PRIORITY_BACKGROUND`, so playback never competes
 *   with more than one decoder and one DSP loop.
 * - **A skip cancels the running analysis** unless it is for a track that is still the current or next one. A
 *   download-backlog analysis is also cancelled (and queued again) so the track change gets the quiet CPU.
 * - Everything is gated by `Settings.metroLoopAutomix` (off by default); turning it off drops the queue and
 *   stops the running analysis at its next block.
 *
 * Results go to [store]; one log line per track on tag [TAG] carries the timings.
 */
class AutomixAnalysisScheduler(
    private val context: Context,
    private val audioCacheManager: AudioCacheManager,
    val store: AnalysisStore,
    private val scope: CoroutineScope,
    private val isEnabled: () -> Boolean,
    private val isUnmetered: () -> Boolean = { context.isActiveNetworkUnmetered() },
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val analyzer: TrackAnalyzer = TrackAnalyzer(),
) {
    private enum class Kind { CURRENT, NEXT, DOWNLOAD }

    private class Item(
        val song: SongItem,
        val kind: Kind,
        val local: Boolean,
        val seq: Long,
    )

    private class Running(
        val item: Item,
        val task: Job,
    )

    /** Why a track produced no analysis, for the log and for the retry back-off. */
    private enum class Skip(
        val backoffMs: Long,
    ) {
        DISABLED(0L),
        NO_RESOURCE(60_000L),
        METERED(60_000L),
        UNSUPPORTED(10 * 60_000L),
        FAILED(5 * 60_000L),
    }

    private val lock = Any()
    private val pending = ArrayList<Item>()
    private var running: Running? = null
    private var seq = 0L
    private var lastCurrent: String? = null
    private var lastNext: String? = null
    private var wantedIds: Set<String> = emptySet()
    private val retryAfter = HashMap<String, Long>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null

    /** Priority of the analysis and decode threads (an Android nice-style value); the debug hook overrides it for measurements. */
    @Volatile
    internal var analysisPriority: Int = Process.THREAD_PRIORITY_BACKGROUND

    /** Decode on a second thread so decoding and analysis overlap; the debug hook switches it off to compare. */
    @Volatile
    internal var pipelined: Boolean = true

    @Volatile
    private var resolver: (suspend (SongItem) -> PlaybackResource?)? = null

    private val dispatcher: ExecutorCoroutineDispatcher =
        Executors
            .newSingleThreadExecutor { runnable ->
                Thread(
                    {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                        runnable.run()
                    },
                    "automix-analysis",
                ).apply { isDaemon = true }
            }.asCoroutineDispatcher()

    /** Supplies the stream (or file) resource of a song; the player service passes `fetchPlaybackResource`. */
    fun attachResolver(resolve: suspend (SongItem) -> PlaybackResource?) {
        resolver = resolve
    }

    /** Playback moved: [current] is the track now playing and [next] the one after it, either may be null. */
    fun onTracksChanged(
        current: SongItem?,
        next: SongItem?,
    ) {
        if (!isEnabled()) {
            clearAll()
            return
        }
        val unchanged: Boolean
        val toQueue = listOfNotNull(current?.let { it to Kind.CURRENT }, next?.let { it to Kind.NEXT })
        synchronized(lock) {
            unchanged = current?.id == lastCurrent && next?.id == lastNext
            lastCurrent = current?.id
            lastNext = next?.id
            if (unchanged) return
            Timber.tag(TAG).d("tracks changed current=%s next=%s", current?.id, next?.id)
            wantedIds = setOfNotNull(current?.id, next?.id)
            pending.removeAll { it.kind != Kind.DOWNLOAD && it.song.id !in wantedIds }
            val active = running
            if (active != null && (active.item.kind == Kind.DOWNLOAD || active.item.song.id !in wantedIds)) {
                Timber.tag(TAG).d("cancel running analysis id=%s kind=%s (track change)", active.item.song.id, active.item.kind)
                active.task.cancel()
                if (active.item.kind == Kind.DOWNLOAD) pending += active.item
            }
        }
        scope.launch(Dispatchers.IO) {
            for ((song, kind) in toQueue) enqueue(song, kind)
        }
    }

    /** A download finished: analyse its file ahead of time. */
    fun onDownloadCompleted(song: SongItem) {
        if (!isEnabled()) return
        scope.launch(Dispatchers.IO) { enqueue(song, Kind.DOWNLOAD) }
    }

    private suspend fun enqueue(
        song: SongItem,
        kind: Kind,
    ) {
        if (!isEnabled() || !isAnalysable(song)) return
        val now = clock()
        synchronized(lock) {
            if (kind != Kind.DOWNLOAD && song.id !in wantedIds) return
            if ((retryAfter[song.id] ?: 0L) > now) return
            if (pending.any { it.song.id == song.id } || running?.item?.song?.id == song.id) return
        }
        if (store.get(song.id, song.durationMs()) != null) return
        val local = kind == Kind.DOWNLOAD || audioCacheManager.isCached(song.id)
        synchronized(lock) {
            if (kind != Kind.DOWNLOAD && song.id !in wantedIds) return
            if (pending.any { it.song.id == song.id } || running?.item?.song?.id == song.id) return
            pending += Item(song, kind, local, ++seq)
            Timber.tag(TAG).d("queued id=%s kind=%s local=%s pending=%d", song.id, kind, local, pending.size)
            if (worker?.isActive != true) worker = scope.launch { workLoop() }
        }
        wake.trySend(Unit)
    }

    private fun isAnalysable(song: SongItem): Boolean = !song.isLive && !song.isPodcast

    private fun clearAll() {
        synchronized(lock) {
            pending.clear()
            wantedIds = emptySet()
            lastCurrent = null
            lastNext = null
            running?.task?.cancel()
        }
    }

    private suspend fun workLoop() {
        while (currentCoroutineContext().isActive) {
            // Picking and publishing the running task in one step keeps a track change from missing it.
            val task =
                synchronized(lock) {
                    val item = pending.minWithOrNull(PRIORITY)?.also { pending.remove(it) } ?: return@synchronized null
                    scope.launch(start = CoroutineStart.LAZY) { process(item) }.also { running = Running(item, it) }
                }
            if (task == null) {
                wake.receive()
                continue
            }
            task.start()
            task.join()
            synchronized(lock) { running = null }
        }
    }

    private suspend fun process(item: Item) {
        val song = item.song
        val skip =
            try {
                runItem(item)
            } catch (e: CancellationException) {
                Timber.tag(TAG).d("analysis cancelled id=%s kind=%s", song.id, item.kind)
                throw e
            } catch (e: Throwable) {
                Timber.tag(TAG).w(e, "analysis failed id=%s kind=%s", song.id, item.kind)
                Skip.FAILED
            }
        if (skip != null) {
            Timber.tag(TAG).d("analysis skipped id=%s kind=%s reason=%s", song.id, item.kind, skip)
            if (skip.backoffMs > 0) synchronized(lock) { retryAfter[song.id] = clock() + skip.backoffMs }
        }
    }

    private suspend fun runItem(item: Item): Skip? {
        if (!isEnabled()) return Skip.DISABLED
        val song = item.song
        val durationMs = song.durationMs()
        if (store.get(song.id, durationMs) != null) return null
        val resource =
            if (item.kind == Kind.DOWNLOAD) {
                audioCacheManager.getCachedPlaybackResource(song, touch = false)
            } else {
                resolver?.invoke(song)
            } ?: return Skip.NO_RESOURCE
        return when (analyzeResource(song.id, resource, durationMs, item.kind.name)) {
            is AnalysisOutcome.Done -> null
            AnalysisOutcome.Unsupported -> Skip.UNSUPPORTED
            AnalysisOutcome.Metered -> Skip.METERED
        }
    }

    /**
     * Decodes and analyses [resource], stores the result (when [useCache]) and logs the timing.
     * With [respectSetting] false the Automix switch is not consulted (debug hook). The outcome is
     * [AnalysisOutcome.Unsupported] for a kind that cannot be analysed (SABR, HLS/DASH, muxed video) and
     * [AnalysisOutcome.Metered] for a stream on a metered network. Throws on decode failure; cancellation closes
     * the data source so a blocked network read ends promptly.
     */
    internal suspend fun analyzeResource(
        trackId: String,
        resource: PlaybackResource,
        durationMs: Long,
        label: String,
        useCache: Boolean = true,
        respectSetting: Boolean = true,
    ): AnalysisOutcome {
        val input = openInput(resource) ?: return AnalysisOutcome.Unsupported
        Timber.tag(TAG).d("start id=%s kind=%s src=%s", trackId, label, input.kind)
        if (input.isNetwork && !isUnmetered()) {
            input.release()
            return AnalysisOutcome.Metered
        }
        val heapBefore = usedHeapKb()
        val startMs = SystemClock.elapsedRealtime()
        val result =
            coroutineScope {
                var finished = false
                // The decode thread is blocked in the data source while a network read is pending; close it from another thread.
                val watcher =
                    launch(Dispatchers.Default) {
                        try {
                            awaitCancellation()
                        } finally {
                            if (!finished) input.abort()
                        }
                    }
                try {
                    withContext(dispatcher) { decodeAndAnalyze(trackId, input, durationMs, respectSetting) }
                } finally {
                    finished = true
                    watcher.cancel()
                    input.release()
                }
            }
        val totalMs = SystemClock.elapsedRealtime() - startMs
        val a = result.analysis
        if (useCache) store.put(a)
        Timber.tag(TAG).i(
            "analysed id=%s kind=%s src=%s fmt=%s rate=%dHz decodeMs=%d analyseMs=%d waitMs=%d setupMs=%d totalMs=%d cpuMs=%d " +
                "audioSec=%d bpm=%.1f conf=%.2f downbeatConf=%.2f key=%s pipelined=%s prio=%d heapKb=%d->%d",
            trackId,
            label,
            input.kind,
            result.mime,
            result.sampleRate,
            result.decodeMs,
            result.analyseMs,
            result.waitMs,
            result.setupMs,
            totalMs,
            result.cpuMs,
            result.audioMs / 1000,
            a.bpm,
            a.beatConfidence,
            a.downbeatConfidence,
            a.key,
            pipelined,
            analysisPriority,
            heapBefore,
            usedHeapKb(),
        )
        return AnalysisOutcome.Done(result.report(totalMs))
    }

    private class Decoded(
        val analysis: TrackAnalysis,
        val mime: String,
        val sampleRate: Int,
        val decodeMs: Long,
        val analyseMs: Long,
        val setupMs: Long,
        val cpuMs: Long,
        val audioMs: Long,
        val waitMs: Long,
    ) {
        fun report(totalMs: Long) = AnalysisReport(analysis, mime, sampleRate, decodeMs, analyseMs, setupMs, totalMs, cpuMs)
    }

    private suspend fun decodeAndAnalyze(
        trackId: String,
        input: Input,
        durationMs: Long,
        respectSetting: Boolean,
    ): Decoded {
        Process.setThreadPriority(analysisPriority)
        val cpuStart = Debug.threadCpuTimeNanos()
        val wallStart = System.nanoTime()
        val source =
            try {
                openAnalysisSource(input.abortable, input.configure)
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                throw e
            }
        val openedAt = System.nanoTime()
        val openMs = (openedAt - wallStart) / NANOS_PER_MS
        Timber.tag(TAG).d("opened id=%s src=%s fmt=%s rate=%dHz openMs=%d", trackId, input.kind, source.mime, source.sampleRate, openMs)
        val prefetch = if (pipelined) PrefetchingPcmSource(source, analysisPriority) else null
        try {
            val pcm = GateSource(prefetch ?: source, source.sampleRate) { !respectSetting || isEnabled() }
            val analysis = analyzer.analyze(trackId, pcm, durationMs)
            val wallNanos = System.nanoTime() - wallStart
            val decodeNanos = source.decodeNanos
            Timber.tag(TAG).d("decode detail id=%s %s", trackId, source.stats())
            val setupNanos = (openedAt - wallStart) - source.primeNanos
            val waitNanos = prefetch?.waitNanos ?: decodeNanos
            val analyseNanos = wallNanos - setupNanos - waitNanos
            return Decoded(
                analysis = analysis,
                mime = source.mime,
                sampleRate = source.sampleRate,
                decodeMs = decodeNanos / NANOS_PER_MS,
                analyseMs = analyseNanos / NANOS_PER_MS,
                setupMs = setupNanos / NANOS_PER_MS,
                cpuMs = (Debug.threadCpuTimeNanos() - cpuStart) / NANOS_PER_MS,
                audioMs = source.framesRead * 1000L / source.sampleRate,
                waitMs = waitNanos / NANOS_PER_MS,
            )
        } catch (e: Throwable) {
            // An abort from the watcher surfaces as an IOException; report it as the cancellation it is.
            currentCoroutineContext().ensureActive()
            throw e
        } finally {
            (prefetch ?: source).close()
        }
    }

    /** Stops an analysis when the feature is switched off mid-track; cancellation ends it without caching a partial result. */
    private class GateSource(
        private val delegate: MonoPcmSource,
        override val sampleRate: Int,
        private val enabled: () -> Boolean,
    ) : MonoPcmSource {
        private var blocks = 0

        override fun read(
            buffer: FloatArray,
            offset: Int,
            length: Int,
        ): Int {
            if (++blocks % GATE_CHECK_BLOCKS == 0 && !enabled()) throw CancellationException("Automix switched off")
            return delegate.read(buffer, offset, length)
        }
    }

    /** How to open one resource: the extractor setup, what to close on abort, and what to release afterwards. */
    private class Input(
        val kind: String,
        val isNetwork: Boolean,
        val abortable: AutoCloseable?,
        val configure: (MediaExtractor) -> Unit,
        private val cleanup: AutoCloseable?,
    ) {
        fun abort() {
            runCatching { abortable?.close() }
        }

        fun release() {
            runCatching { abortable?.close() }
            runCatching { cleanup?.close() }
        }
    }

    private fun openInput(resource: PlaybackResource): Input? {
        if (resource.isLive || resource.isMuxedProgressive) return null
        val url = resource.url
        return when {
            url.startsWith("content://") -> {
                val uri = url.toUri()
                val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
                Input("content", false, null, { it.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length) }, afd)
            }

            url.startsWith("file:") -> {
                val path = checkNotNull(url.toUri().path) { "File URL without a path" }
                Input("file", false, null, { it.setDataSource(path) }, null)
            }

            url.startsWith("${LegacyAudioFile.SCHEME}:") -> {
                val manifest = checkNotNull(LegacyAudioFile.fromPath(context, checkNotNull(url.toUri().path)))
                val source = LegacyAudioSource(manifest)
                val data = ExtractorMediaDataSource(source, checkNotNull(source.mediaSize))
                Input("legacy", false, data, { it.setDataSource(data) }, null)
            }

            resource.isSabr || !resource.isDirectFile -> {
                null
            }

            url.startsWith("https://") || url.startsWith("http://") -> {
                val size = resource.contentLengthBytes?.takeIf { it > 0L }
                if (size != null) {
                    val stream =
                        HttpRangeInputStream(
                            url = url,
                            requestHeaders = resource.headers,
                            mediaSize = size,
                            chunkSize = directMediaChunkSize(resource, video = false),
                        )
                    val data = ExtractorMediaDataSource(stream, size)
                    Input("stream", true, data, { it.setDataSource(data) }, null)
                } else {
                    Input("stream", true, null, { it.setDataSource(url, resource.headers) }, null)
                }
            }

            else -> {
                null
            }
        }
    }

    private fun SongItem.durationMs(): Long = (duration ?: 0L).coerceAtLeast(0L) * 1000L

    private fun usedHeapKb(): Long = with(Runtime.getRuntime()) { (totalMemory() - freeMemory()) / 1024 }

    companion object {
        const val TAG = "MetroLoopAutomix"
        private const val GATE_CHECK_BLOCKS = 64
        private const val NANOS_PER_MS = 1_000_000L
        private val PRIORITY = compareBy<Item>({ if (it.local) 0 else 1 }, { it.kind.ordinal }, { it.seq })
    }
}

/** What one analysis cost. All durations are wall time in milliseconds; [cpuMs] is the analysis thread's CPU time. */
internal sealed interface AnalysisOutcome {
    data class Done(
        val report: AnalysisReport,
    ) : AnalysisOutcome

    data object Unsupported : AnalysisOutcome

    data object Metered : AnalysisOutcome
}

data class AnalysisReport(
    val analysis: TrackAnalysis,
    val mime: String,
    val sampleRate: Int,
    val decodeMs: Long,
    val analyseMs: Long,
    val setupMs: Long,
    val totalMs: Long,
    val cpuMs: Long,
)

private fun Context.isActiveNetworkUnmetered(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}
