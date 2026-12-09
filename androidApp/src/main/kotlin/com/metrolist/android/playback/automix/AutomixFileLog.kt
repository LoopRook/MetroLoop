/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. A persistent, rotating file of the Automix log lines, for debug builds only (B3 fix round).
 * The owner tests in the car, away from adb; the file is pulled afterwards:
 * `adb exec-out run-as com.metroloop.music.debug cat files/automix-log/automix.log` (and `automix.log.1` for the older half).
 */

package com.metrolist.android.playback.automix

import timber.log.Timber
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Appends lines to `automix.log` in [directory] and, once it would pass [maxBytes], moves it to `automix.log.1` (replacing the
 * older one) and starts again: at most about 2 x [maxBytes] on disk, the newest lines always kept. All access is synchronised.
 */
class RotatingLogFile(
    private val directory: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val current get() = File(directory, NAME)
    private val previous get() = File(directory, "$NAME.1")

    @Synchronized
    fun append(line: String) {
        try {
            directory.mkdirs()
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            if (current.length() + bytes.size > maxBytes) {
                previous.delete()
                current.renameTo(previous)
            }
            current.appendBytes(bytes)
        } catch (_: Exception) {
            // A log must never take playback down: a full disk or a missing folder just loses the line.
        }
    }

    companion object {
        const val NAME = "automix.log"
        const val DEFAULT_MAX_BYTES = 1_000_000L
    }
}

/**
 * A Timber tree that copies the Automix tags into a [RotatingLogFile], on a background thread. Plant it only in debug builds
 * ([createOrNull] returns null otherwise, so a release build cannot write the file even if the call site is reached).
 */
class AutomixFileLogTree(
    private val file: RotatingLogFile,
    private val clock: () -> Long = System::currentTimeMillis,
) : Timber.Tree() {
    private val executor =
        Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "automix-file-log").apply { isDaemon = true } }

    override fun log(
        priority: Int,
        tag: String?,
        message: String,
        t: Throwable?,
    ) {
        if (tag != "Automix" && tag != "MetroLoopAutomix") return
        val line = format(clock(), priority, tag, message)
        try {
            executor.execute { file.append(line) }
        } catch (_: Exception) {
            // The executor is gone (process ending): nothing to do.
        }
    }

    companion object {
        /** The tree for [directory], or null when [debug] is false (release builds write nothing). */
        fun createOrNull(
            directory: File,
            debug: Boolean,
        ): AutomixFileLogTree? = if (debug) AutomixFileLogTree(RotatingLogFile(directory)) else null

        /** `12-09 11:03:36.048 I/Automix: message`: the logcat time format, so a pulled file reads like the logcat one. */
        fun format(
            timeMs: Long,
            priority: Int,
            tag: String,
            message: String,
        ): String {
            val level =
                when (priority) {
                    android.util.Log.VERBOSE -> 'V'
                    android.util.Log.DEBUG -> 'D'
                    android.util.Log.INFO -> 'I'
                    android.util.Log.WARN -> 'W'
                    android.util.Log.ERROR -> 'E'
                    else -> '?'
                }
            val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date(timeMs))
            return "$stamp $level/$tag: $message"
        }
    }
}
