/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Runs Automix track analysis in the background (task A5).
 */

package com.metrolist.android.playback.automix

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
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
import com.metrolist.shared.playback.automix.AnalysisSchedulePolicy
import com.metrolist.shared.playback.automix.AnalysisStore
import com.metrolist.shared.playback.automix.AutomixChange
import com.metrolist.shared.playback.automix.AutomixJob
import com.metrolist.shared.playback.automix.AutomixKind
import com.metrolist.shared.playback.automix.AutomixOutcome
import com.metrolist.shared.playback.automix.AutomixSourcePolicy
import com.metrolist.shared.playback.automix.AutomixTrack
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
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Executors

/**
 * Decides which tracks get analysed, in what order, and runs the analysis off the playback path. The policy (order,
 * retries, the Wi-Fi rule, the switch) lives in [AnalysisSchedulePolicy]; this class runs what the policy hands out.
 *
 * - **Triggers.** [onTracksChanged] (the current and next track when playback moves), [onDownloadCompleted], and
 *   [onEnabledChanged] (the Automix switch). Network changes come from a connectivity callback that exists only while
 *   the switch is on.
 * - **Order.** Work on a local file comes before work on a stream. Among files, the current track goes first,
 *   then the next one, then the download backlog; each group is first-come first-served.
 * - **One at a time**, on a single dedicated thread at `THREAD_PRIORITY_BACKGROUND`, so playback never competes
 *   with more than one decoder and one DSP loop.
 * - **A skip cancels the running analysis** unless it is for a track that is still the current or next one. A
 *   download-backlog analysis is also cancelled (and queued again, from the start) so the track change gets the quiet CPU.
 * - **Wi-Fi only for streams.** A source that fetches data (a stream, or a `content://` document from a cloud
 *   provider) runs only on an unmetered network. It is checked before opening, again every few blocks, and when the
 *   network changes; a track that was stopped by a metered network waits and is queued again when Wi-Fi returns.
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
    private val lock = Any()
    private val policy = AnalysisSchedulePolicy<SongItem>(clock, isEnabled)
    private var runningTask: Job? = null
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null
    private var lastNetwork: Pair<Boolean, Boolean>? = null
    private val connectivity = ConnectivityWatcher(context)
    private val localAuthorities = AutomixSourcePolicy.LOCAL_CONTENT_AUTHORITIES + "${context.packageName}.fileprovider"

    /** Priority of the analysis and decode threads (an Android nice-style value); the debug hook overrides it for measurements. */
    @Volatile
    internal var analysisPriority: Int = Process.THREAD_PRIORITY_BACKGROUND

    /** Decode on a second thread so decoding and analysis overlap; the debug hook switches it off to compare. */
    @Volatile
    internal var pipelined: Boolean = true

    /** Debug hook only: treat every `content://` descriptor as having no reported length, to exercise that path. */
    @Volatile
    internal var debugUnknownLength: Boolean = false

    /** Debug hook only: treat every `content://` document as served by a remote provider, to exercise that path. */
    @Volatile
    internal var debugRemoteContent: Boolean = false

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

    /**
     * Drops [resolve] if it is still the attached resolver, so a destroyed service is not kept alive by this singleton, and
     * stops the connectivity watcher with it (the next track change starts it again while Automix is on). A stale detach from
     * an older service changes nothing.
     */
    fun detachResolver(resolve: suspend (SongItem) -> PlaybackResource?) {
        if (resolver !== resolve) return
        resolver = null
        connectivity.stop()
    }

    private val storedAnalyses =
        MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Ids of tracks whose analysis was just stored, so the transition planner can replace a plan made without it. */
    val analysisStored: SharedFlow<String> = storedAnalyses.asSharedFlow()

    /** Playback moved: [current] is the track now playing and [next] the one after it, either may be null. */
    fun onTracksChanged(
        current: SongItem?,
        next: SongItem?,
    ) {
        val change = synchronized(lock) { policy.tracksChanged(current?.toTrack(), next?.toTrack()).also(::cancelRunning) }
        afterChange(change)
    }

    /** The Automix switch changed: off drops the queue and stops the running analysis; on queues the latest current and next track. */
    fun onEnabledChanged() {
        val change = synchronized(lock) { policy.enabledChanged().also(::cancelRunning) }
        afterChange(change)
    }

    /** A download finished: analyse its file ahead of time. */
    fun onDownloadCompleted(song: SongItem) {
        if (!isEnabled()) return
        startWatching()
        scope.launch(Dispatchers.IO) { enqueue(song.toTrack(), AutomixKind.DOWNLOAD) }
    }

    private fun SongItem.toTrack() = AutomixTrack(id, this)

    private fun cancelRunning(change: AutomixChange<SongItem>) {
        val job = change.cancel ?: return
        Timber.tag(TAG).d("cancel running analysis id=%s kind=%s", job.id, job.kind)
        runningTask?.cancel()
    }

    private fun afterChange(change: AutomixChange<SongItem>) {
        if (isEnabled()) startWatching() else connectivity.stop()
        if (change.offer.isEmpty()) return
        Timber.tag(TAG).d("tracks changed offer=%s", change.offer.joinToString { "${it.first.id}:${it.second}" })
        scope.launch(Dispatchers.IO) {
            for ((track, kind) in change.offer) enqueue(track, kind)
        }
    }

    private fun startWatching() {
        connectivity.start { connected, unmetered -> onNetworkChanged(connected, unmetered) }
    }

    private fun onNetworkChanged(
        connected: Boolean,
        unmetered: Boolean,
    ) {
        val released =
            synchronized(lock) {
                if (lastNetwork == (connected to unmetered)) return
                lastNetwork = connected to unmetered
                val effect = policy.networkChanged(connected, unmetered)
                if (effect.pause != null) {
                    Timber.tag(TAG).d("pause analysis id=%s (network connected=%s unmetered=%s)", effect.pause?.id, connected, unmetered)
                    runningTask?.cancel()
                }
                if (effect.released > 0) ensureWorker()
                effect.released
            }
        if (released > 0) {
            Timber.tag(TAG).d("network back: %d track(s) queued again", released)
            wake.trySend(Unit)
        }
    }

    private suspend fun enqueue(
        track: AutomixTrack<SongItem>,
        kind: AutomixKind,
    ) {
        val song = track.payload
        if (!isEnabled() || !isAnalysable(song)) return
        if (!synchronized(lock) { policy.canOffer(song.id, kind) }) return
        if (store.get(song.id, song.durationMs()) != null) return
        val local = kind == AutomixKind.DOWNLOAD || audioCacheManager.isCached(song.id)
        val queued =
            synchronized(lock) {
                val job = policy.offer(track, kind, local)
                if (job != null) ensureWorker()
                job != null
            }
        if (!queued) return
        Timber.tag(TAG).d("queued id=%s kind=%s local=%s", song.id, kind, local)
        wake.trySend(Unit)
    }

    /** Call with [lock] held. */
    private fun ensureWorker() {
        if (worker?.isActive != true) worker = scope.launch { workLoop() }
    }

    private fun isAnalysable(song: SongItem): Boolean = !song.isLive && !song.isPodcast

    /** One job in flight: the policy's job, the coroutine running it and how it ended (cancelled until it says otherwise). */
    private class Run(
        val job: AutomixJob<SongItem>,
    ) {
        lateinit var task: Job

        @Volatile
        var outcome: AutomixOutcome = AutomixOutcome.CANCELLED
    }

    private suspend fun workLoop() {
        while (currentCoroutineContext().isActive) {
            // Picking and publishing the running task in one step keeps a track change from missing it.
            val run =
                synchronized(lock) {
                    val job = policy.take() ?: return@synchronized null
                    Run(job).also { run ->
                        run.task = scope.launch(start = CoroutineStart.LAZY) { process(run) }
                        runningTask = run.task
                    }
                }
            if (run == null) {
                wake.receive()
                continue
            }
            run.task.start()
            run.task.join()
            synchronized(lock) {
                policy.finish(run.job, run.outcome)
                runningTask = null
            }
        }
    }

    private suspend fun process(run: Run) {
        val job = run.job
        run.outcome =
            try {
                runItem(job)
            } catch (e: CancellationException) {
                Timber.tag(TAG).d("analysis cancelled id=%s kind=%s", job.id, job.kind)
                throw e
            } catch (e: MeteredInterrupt) {
                Timber.tag(TAG).d("analysis stopped id=%s: network is metered", job.id)
                AutomixOutcome.METERED
            } catch (e: TooLongToAnalyse) {
                Timber.tag(TAG).d("analysis skipped id=%s: %s", job.id, e.message)
                AutomixOutcome.UNSUPPORTED
            } catch (e: Throwable) {
                Timber.tag(TAG).w(e, "analysis failed id=%s kind=%s", job.id, job.kind)
                AutomixOutcome.FAILED
            }
        if (run.outcome != AutomixOutcome.DONE) Timber.tag(TAG).d("analysis ended id=%s kind=%s outcome=%s", job.id, job.kind, run.outcome)
    }

    private suspend fun runItem(job: AutomixJob<SongItem>): AutomixOutcome {
        if (!isEnabled()) return AutomixOutcome.CANCELLED
        val song = job.payload
        val durationMs = song.durationMs()
        if (durationMs > MAX_ANALYSIS_MS) throw TooLongToAnalyse("duration ${durationMs / 1000}s")
        if (store.get(song.id, durationMs) != null) return AutomixOutcome.DONE
        val resource =
            if (job.kind == AutomixKind.DOWNLOAD) {
                audioCacheManager.getCachedPlaybackResource(song, touch = false)
            } else {
                resolver?.invoke(song)
            }
        if (resource == null) return if (job.kind == AutomixKind.DOWNLOAD) AutomixOutcome.FAILED else AutomixOutcome.NO_RESOURCE
        // A complete analysis that could not be written would be decoded again at every track change: count it as a failure.
        return when (val outcome = analyzeResource(song.id, resource, durationMs, job.kind.name)) {
            is AnalysisOutcome.Done -> if (outcome.report.stored) AutomixOutcome.DONE else AutomixOutcome.FAILED
            is AnalysisOutcome.Incomplete -> AutomixOutcome.INCOMPLETE
            AnalysisOutcome.Unsupported -> AutomixOutcome.UNSUPPORTED
            AnalysisOutcome.Metered -> AutomixOutcome.METERED
        }
    }

    /**
     * Decodes and analyses [resource], stores the result (when [useCache]) and logs the timing.
     * With [respectSetting] false the Automix switch and the metered-network guard are not consulted while decoding
     * (debug hook). The outcome is [AnalysisOutcome.Unsupported] for a kind that cannot be analysed (SABR, HLS/DASH,
     * muxed video, a stream of unknown size) and [AnalysisOutcome.Metered] for a source that needs the network on a
     * metered one. Throws on decode failure; cancellation ends the decode at its next block and aborts a blocked read.
     */
    internal suspend fun analyzeResource(
        trackId: String,
        resource: PlaybackResource,
        durationMs: Long,
        label: String,
        useCache: Boolean = true,
        respectSetting: Boolean = true,
    ): AnalysisOutcome {
        val kind = inputKind(resource)
        if (kind == null) {
            Timber.tag(TAG).d("unsupported id=%s url=%s", trackId, resource.url.substringBefore('?').take(MAX_LOGGED_URL))
            return AnalysisOutcome.Unsupported
        }
        // The policy decision comes before anything is opened: a cloud provider can block on open.
        val needsNetwork = (debugRemoteContent && kind == "content") || AutomixSourcePolicy.needsNetwork(resource.url, localAuthorities)
        if (needsNetwork && !isUnmetered()) return AnalysisOutcome.Metered
        val input = openInput(resource, kind, needsNetwork)
        Timber.tag(TAG).d("start id=%s kind=%s src=%s", trackId, label, input.kind)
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
        // The analyser says whether it saw the whole track; a short or empty decode is returned but the store refuses it.
        val complete = a.complete && !a.isTruncated()
        val stored = useCache && complete && store.put(a)
        if (stored) storedAnalyses.tryEmit(trackId)
        Timber.tag(TAG).i(
            "analysed id=%s kind=%s src=%s fmt=%s rate=%dHz decodeMs=%d analyseMs=%d waitMs=%d setupMs=%d totalMs=%d cpuMs=%d " +
                "audioSec=%d decodedSec=%d complete=%s stored=%s bpm=%.1f conf=%.2f downbeatConf=%.2f key=%s pipelined=%s prio=%d " +
                "heapKb=%d->%d",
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
            a.decodedDurationMs / 1000,
            complete,
            stored,
            a.bpm,
            a.beatConfidence,
            a.downbeatConfidence,
            a.key,
            pipelined,
            analysisPriority,
            heapBefore,
            usedHeapKb(),
        )
        val report = result.report(totalMs, complete, stored)
        return if (complete) AnalysisOutcome.Done(report) else AnalysisOutcome.Incomplete(report)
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
        fun report(
            totalMs: Long,
            complete: Boolean,
            stored: Boolean,
        ) = AnalysisReport(
            analysis = analysis,
            mime = mime,
            sampleRate = sampleRate,
            decodeMs = decodeMs,
            analyseMs = analyseMs,
            setupMs = setupMs,
            totalMs = totalMs,
            cpuMs = cpuMs,
            complete = complete,
            decodedDurationMs = analysis.decodedDurationMs,
            stored = stored,
        )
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
        val job = currentCoroutineContext()[Job]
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
        val prefetch =
            if (pipelined) {
                try {
                    PrefetchingPcmSource(source, analysisPriority)
                } catch (e: Throwable) {
                    source.close()
                    throw e
                }
            } else {
                null
            }
        try {
            val guard: () -> Unit = {
                if (respectSetting && !isEnabled()) throw CancellationException("Automix switched off")
                if (respectSetting && input.isNetwork && !isUnmetered()) throw MeteredInterrupt()
            }
            val pcm = GateSource(prefetch ?: source, source.sampleRate, job, guard)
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
            // With a decode thread, closing stops that thread and it releases the codec itself; otherwise this thread owns it.
            (prefetch ?: source).close()
        }
    }

    /** The network turned metered under a stream that is being analysed. */
    private class MeteredInterrupt : Exception("Metered network")

    /** The audio is longer than [MAX_ANALYSIS_MS], which the analyser would hold in memory for the whole run. */
    private class TooLongToAnalyse(
        reason: String,
    ) : Exception("Too long to analyse ($reason)")

    /**
     * Sits between the decoder and the analyser. Ends the analysis between blocks when the coroutine is cancelled (a skip),
     * when [guard] objects (the switch went off, the network turned metered), or when the audio runs past [MAX_ANALYSIS_MS].
     */
    private class GateSource(
        private val delegate: MonoPcmSource,
        override val sampleRate: Int,
        private val job: Job?,
        private val guard: () -> Unit,
    ) : MonoPcmSource {
        private var blocks = 0
        private var frames = 0L
        private val maxFrames = MAX_ANALYSIS_MS / 1000L * sampleRate

        override fun read(
            buffer: FloatArray,
            offset: Int,
            length: Int,
        ): Int {
            if (job != null && !job.isActive) throw CancellationException("Analysis cancelled")
            if (++blocks % GATE_CHECK_BLOCKS == 0) guard()
            val n = delegate.read(buffer, offset, length)
            if (n > 0) {
                frames += n
                if (frames > maxFrames) throw TooLongToAnalyse("more than ${MAX_ANALYSIS_MS / 60_000L} minutes of audio")
            }
            return n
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

    /** Which kind of source [resource] is, or null when it cannot be analysed. Opens nothing. */
    private fun inputKind(resource: PlaybackResource): String? {
        if (resource.isLive || resource.isMuxedProgressive) return null
        val url = resource.url
        return when {
            url.startsWith("content://") -> {
                "content"
            }

            url.startsWith("file:") -> {
                "file"
            }

            url.startsWith("${LegacyAudioFile.SCHEME}:") -> {
                "legacy"
            }

            resource.isSabr || !resource.isDirectFile -> {
                null
            }

            // Without a size the extractor would open the URL itself, and nothing could stop that read when the track is skipped.
            url.startsWith("https://") || url.startsWith("http://") -> {
                if (resource.contentLengthBytes?.takeIf { it > 0L } != null) "stream" else null
            }

            else -> {
                null
            }
        }
    }

    private fun openInput(
        resource: PlaybackResource,
        kind: String,
        needsNetwork: Boolean,
    ): Input {
        val url = resource.url
        return when (kind) {
            "content" -> {
                openContent(url.toUri(), needsNetwork)
            }

            "file" -> {
                val path = checkNotNull(url.toUri().path) { "File URL without a path" }
                Input("file", false, null, { it.setDataSource(path) }, null)
            }

            "legacy" -> {
                val manifest = checkNotNull(LegacyAudioFile.fromPath(context, checkNotNull(url.toUri().path)))
                val source = LegacyAudioSource(manifest)
                val data = ExtractorMediaDataSource(source, checkNotNull(source.mediaSize))
                Input("legacy", false, data, { it.setDataSource(data) }, null)
            }

            else -> {
                val size = checkNotNull(resource.contentLengthBytes)
                val stream =
                    HttpRangeInputStream(
                        url = url,
                        requestHeaders = resource.headers,
                        mediaSize = size,
                        chunkSize = directMediaChunkSize(resource, video = false),
                    )
                val data = ExtractorMediaDataSource(stream, size)
                Input("stream", true, data, { it.setDataSource(data) }, null)
            }
        }
    }

    /**
     * A `content://` document. A provider that reports its length is read straight from its descriptor. One that does not
     * (`UNKNOWN_LENGTH`, common for cloud and virtual files) is opened by the extractor through the content resolver, as
     * playback does. A cloud provider ([needsNetwork]) is read through a channel that [Input.abort] can close, so a skip
     * ends a stalled read.
     */
    private fun openContent(
        uri: Uri,
        needsNetwork: Boolean,
    ): Input {
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
        if (needsNetwork) {
            val data =
                try {
                    DescriptorMediaDataSource(afd)
                } catch (e: Throwable) {
                    runCatching { afd.close() }
                    throw e
                }
            return Input("content-remote", true, data, { it.setDataSource(data) }, null)
        }
        if (afd.length >= 0L && !debugUnknownLength) {
            return Input("content", false, null, { it.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length) }, afd)
        }
        runCatching { afd.close() }
        return Input("content", false, null, { it.setDataSource(context, uri, null) }, null)
    }

    private fun SongItem.durationMs(): Long = (duration ?: 0L).coerceAtLeast(0L) * 1000L

    private fun usedHeapKb(): Long = with(Runtime.getRuntime()) { (totalMemory() - freeMemory()) / 1024 }

    companion object {
        const val TAG = "MetroLoopAutomix"

        /**
         * Longest audio analysed. The analyser keeps per-frame curves for the whole track, so a long mix or a wrong duration
         * would grow without bound; those tracks are skipped.
         */
        const val MAX_ANALYSIS_MS = 20 * 60_000L
        private const val GATE_CHECK_BLOCKS = 32
        private const val NANOS_PER_MS = 1_000_000L
        private const val MAX_LOGGED_URL = 120
    }
}

/** What one analysis cost. All durations are wall time in milliseconds; [cpuMs] is the analysis thread's CPU time. */
internal sealed interface AnalysisOutcome {
    data class Done(
        val report: AnalysisReport,
    ) : AnalysisOutcome

    /** The decode ended early or was empty: the analysis is usable for this play but is not stored, and is not retried. */
    data class Incomplete(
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
    /** False when the decode was empty or ended more than 5 s before the track did. */
    val complete: Boolean,
    /** Audio the analyser actually received, in milliseconds. */
    val decodedDurationMs: Long,
    /** Whether the analysis was written to the cache. */
    val stored: Boolean,
)

/** A [MediaDataSource] over a content descriptor, read with positional channel reads so that closing it ends a blocked read. */
internal class DescriptorMediaDataSource(
    private val afd: AssetFileDescriptor,
) : MediaDataSource() {
    private val channel = FileInputStream(afd.fileDescriptor).channel

    @Volatile
    private var closed = false

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (closed) throw IOException("Closed")
        if (size == 0) return 0
        val length = afd.length
        if (length >= 0L && position >= length) return -1
        val wanted = if (length >= 0L) minOf(size.toLong(), length - position).toInt() else size
        return channel.read(ByteBuffer.wrap(buffer, offset, wanted), afd.startOffset + position)
    }

    override fun getSize(): Long = afd.length

    override fun close() {
        if (closed) return
        closed = true
        runCatching { channel.close() }
        runCatching { afd.close() }
    }
}

/** Reports connectivity changes of the default network while it is started; the callback exists only then. */
private class ConnectivityWatcher(
    private val context: Context,
) {
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    fun start(onChange: (connected: Boolean, unmetered: Boolean) -> Unit) {
        if (callback != null) return
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val created =
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) {
                    onChange(
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
                    )
                }

                override fun onLost(network: Network) {
                    onChange(false, false)
                }
            }
        runCatching {
            manager.registerDefaultNetworkCallback(created)
            callback = created
        }.onFailure { Timber.tag(AutomixAnalysisScheduler.TAG).w(it, "cannot watch the network") }
    }

    @Synchronized
    fun stop() {
        val registered = callback ?: return
        callback = null
        runCatching { context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(registered) }
    }
}

private fun Context.isActiveNetworkUnmetered(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    val network = manager.activeNetwork ?: return false
    val capabilities = manager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

/** What the player service reports to the scheduler: the playing and next song, whether it plays, and the Automix switch. */
internal data class AutomixTracks(
    val current: SongItem?,
    val next: SongItem?,
    val playing: Boolean,
    val on: Boolean,
)
