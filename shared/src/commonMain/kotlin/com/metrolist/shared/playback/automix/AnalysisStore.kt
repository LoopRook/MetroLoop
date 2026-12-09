/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Cache behaviour follows the design recorded from Obsidian Music v3.5.1:
 * one JSON file per track, atomic writes, a small in-memory LRU, pruning by age, and discarding an analysis
 * whose duration differs from the player's by more than 5 s. Written fresh; no Obsidian source is copied.
 */

package com.metrolist.shared.playback.automix

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

/** One cache file as the store sees it. */
data class AnalysisFileInfo(
    val name: String,
    val sizeBytes: Long,
    val modifiedMs: Long,
)

/**
 * Flat folder of small text files. The platform supplies the folder (Android `filesDir/automix_analysis`,
 * desktop its own data directory), which keeps [AnalysisStore] pure Kotlin. Calls block; run them off the
 * main thread. Implementations must make [writeAtomic] all-or-nothing: a reader sees the old or the new
 * content, never a partial file.
 */
interface AnalysisDirectory {
    /** Complete files only, never temporary ones. */
    fun list(): List<AnalysisFileInfo>

    fun read(name: String): String?

    /** True when [name] is still there. The default reads the file; a folder should answer without reading. */
    fun exists(name: String): Boolean = read(name) != null

    fun writeAtomic(
        name: String,
        content: String,
    )

    fun delete(name: String)

    /** Marks [name] as used at [timeMs] so that pruning after a restart still follows recency. */
    fun touch(
        name: String,
        timeMs: Long,
    )
}

/**
 * Persistent cache of [TrackAnalysis] with a memory LRU in front.
 *
 * An entry is a miss, and its file is deleted, when its schema or analyzer version differs from the
 * current one, when it cannot be decoded or is inconsistent, when it is marked incomplete, when its decode ended more
 * than [durationToleranceMs] before the end of the track (a truncated analysis), or when its duration is more than
 * [durationToleranceMs] away from the duration the caller reports. [put] refuses the same analyses, so a short decode
 * or an empty result from a reused source is never cached. The folder is pruned to [maxFiles] files and [maxBytes]
 * bytes, least recently used first. All methods are safe to call from several coroutines and from any dispatcher: the file
 * work runs on the I/O dispatcher.
 */
class AnalysisStore(
    private val directory: AnalysisDirectory,
    private val clock: () -> Long,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val memoryEntries: Int = DEFAULT_MEMORY_ENTRIES,
    private val durationToleranceMs: Long = DEFAULT_DURATION_TOLERANCE_MS,
) {
    private val mutex = Mutex()
    private val memory = LinkedHashMap<String, TrackAnalysis>()

    // Oldest first. Rebuilt from the folder on first use, then kept in step by every operation.
    private var index: LinkedHashMap<String, AnalysisFileInfo>? = null
    private var indexBytes = 0L

    // File I/O, so every operation hops to the I/O dispatcher; callers on the main thread are safe.
    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }

    /** The cached analysis of [trackId], or null. [durationMs] <= 0 skips the duration check. */
    suspend fun get(
        trackId: String,
        durationMs: Long,
    ): TrackAnalysis? =
        io {
            val name = fileNameFor(trackId)
            val cached = memory.remove(trackId)
            if (cached != null) {
                if (isUsable(cached, trackId, durationMs)) {
                    memory[trackId] = cached
                    markUsed(name)
                    return@io cached
                }
                discard(name)
                return@io null
            }
            val loaded = readFile(name, trackId) ?: return@io null
            if (!isUsable(loaded, trackId, durationMs)) {
                discard(name)
                return@io null
            }
            remember(trackId, loaded)
            markUsed(name)
            loaded
        }

    /**
     * Stores [analysis]. Returns false when nothing was stored: the write failed, or the analysis is incomplete,
     * truncated or inconsistent (see the class comment). A previous file, if any, is left intact in both cases.
     */
    suspend fun put(analysis: TrackAnalysis): Boolean =
        io {
            if (!analysis.complete || analysis.isTruncated(durationToleranceMs) || !analysis.isConsistent()) return@io false
            val name = fileNameFor(analysis.trackId)
            val text = CODEC.encodeToString(TrackAnalysis.serializer(), analysis)
            try {
                directory.writeAtomic(name, text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@io false
            }
            val now = clock()
            runCatching { directory.touch(name, now) }
            remember(analysis.trackId, analysis)
            val files = loadedIndex()
            files.remove(name)?.let { indexBytes -= it.sizeBytes }
            val size = text.encodeToByteArray().size.toLong()
            files[name] = AnalysisFileInfo(name, size, now)
            indexBytes += size
            prune(keep = name)
            true
        }

    suspend fun remove(trackId: String) {
        io {
            memory.remove(trackId)
            discard(fileNameFor(trackId))
        }
    }

    suspend fun clear() {
        io {
            memory.clear()
            for (name in loadedIndex().keys.toList()) discard(name)
        }
    }

    private fun isUsable(
        analysis: TrackAnalysis,
        trackId: String,
        durationMs: Long,
    ): Boolean =
        analysis.trackId == trackId &&
            analysis.schema == ANALYSIS_SCHEMA_VERSION &&
            analysis.analyzerVersion == ANALYZER_VERSION &&
            analysis.complete &&
            !analysis.isTruncated(durationToleranceMs) &&
            (
                durationMs <= 0L ||
                    (
                        abs(analysis.durationMs - durationMs) <= durationToleranceMs &&
                            // A decode that is shorter than the track the caller has now is a truncated one.
                            (analysis.decodedDurationMs <= 0L || analysis.decodedDurationMs >= durationMs - durationToleranceMs)
                    )
            )

    private fun readFile(
        name: String,
        trackId: String,
    ): TrackAnalysis? {
        var failed = false
        val text =
            try {
                directory.read(name)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                null
            }
        if (text == null) {
            // A file that is gone (removed by the system or another component) must also leave the index, or it keeps
            // counting against the file and byte limits. A read that failed may be temporary: keep the entry then.
            if (!failed) discard(name)
            return null
        }
        val decoded =
            try {
                val root = CODEC.parseToJsonElement(text).jsonObject
                // Check the version before decoding: an old layout may not decode at all.
                if (root.schemaOrNull() != ANALYSIS_SCHEMA_VERSION) null else CODEC.decodeFromJsonElement(TrackAnalysis.serializer(), root)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        if (decoded == null || decoded.trackId != trackId || !decoded.isConsistent()) {
            discard(name)
            return null
        }
        return decoded
    }

    private fun JsonObject.schemaOrNull(): Int? = this["schema"]?.let { runCatching { it.jsonPrimitive.int }.getOrNull() }

    private fun remember(
        trackId: String,
        analysis: TrackAnalysis,
    ) {
        memory.remove(trackId)
        memory[trackId] = analysis
        while (memory.size > memoryEntries) memory.remove(memory.keys.first())
    }

    private fun markUsed(name: String) {
        // The analysis can come from the memory LRU while its file was deleted behind the store's back: it must not be put
        // back into the index then, or it counts against the limits and evicts good entries.
        if (!runCatching { directory.exists(name) }.getOrDefault(true)) {
            discard(name)
            return
        }
        val now = clock()
        runCatching { directory.touch(name, now) }
        val files = loadedIndex()
        files.remove(name)?.let { files[name] = it.copy(modifiedMs = now) }
    }

    private fun discard(name: String) {
        runCatching { directory.delete(name) }
        loadedIndex().remove(name)?.let { indexBytes -= it.sizeBytes }
    }

    private fun prune(keep: String) {
        val files = loadedIndex()
        while ((files.size > maxFiles || indexBytes > maxBytes) && files.size > 1) {
            val oldest = files.keys.first()
            if (oldest == keep) break
            discard(oldest)
        }
    }

    private fun loadedIndex(): LinkedHashMap<String, AnalysisFileInfo> {
        index?.let { return it }
        val files = LinkedHashMap<String, AnalysisFileInfo>()
        var bytes = 0L
        for (info in directory.list().sortedWith(compareBy<AnalysisFileInfo>({ it.modifiedMs }, { it.name }))) {
            files[info.name] = info
            bytes += info.sizeBytes
        }
        index = files
        indexBytes = bytes
        return files
    }

    companion object {
        const val DEFAULT_MAX_FILES = 3000
        const val DEFAULT_MAX_BYTES = 30L * 1024 * 1024
        const val DEFAULT_MEMORY_ENTRIES = 48
        const val DEFAULT_DURATION_TOLERANCE_MS = TrackAnalysis.DEFAULT_TOLERANCE_MS

        private val CODEC =
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
            }

        /** File name of [trackId]'s analysis: the SHA-1 of the id keeps it short and safe on every file system. */
        fun fileNameFor(trackId: String): String = sha1Hex(trackId) + ".json"
    }
}
