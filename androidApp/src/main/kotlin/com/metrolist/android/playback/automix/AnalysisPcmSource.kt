/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Decoder selection for Automix analysis (task A5).
 */

package com.metrolist.android.playback.automix

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.decoder.opus.OpusLibrary
import com.metrolist.shared.playback.automix.MonoPcmSource
import java.io.IOException

/** A decoder of one audio track into mono float PCM at the native rate, with the figures the log needs. */
internal interface AnalysisPcmSource :
    MonoPcmSource,
    AutoCloseable {
    /** The container's MIME type for the audio track. */
    val mime: String

    /** Duration the container reports, or 0 when it does not say. */
    val containerDurationMs: Long

    /** Wall time spent inside the decoder and extractor, in nanoseconds. */
    val decodeNanos: Long

    /** The part of [decodeNanos] spent before the first sample was available. */
    val primeNanos: Long

    /** PCM frames delivered so far, at the native rate. */
    val framesRead: Long

    /** Which decoder ran and where its time went, for the log. */
    fun stats(): String

    /** Safe from any thread: makes a read that is blocked on the data source fail. */
    fun abort()
}

/**
 * Opens the first audio track found by [configure] (which must call one of `MediaExtractor.setDataSource`).
 * Opus goes to libopus in this process when it is available, because the platform decoder costs one service round
 * trip per 20 ms frame; everything else uses the platform decoder. [dataSource] is closed with the source and by
 * `abort`. Throws [IOException] when no audio is decodable; everything already opened is released in that case.
 */
internal fun openAnalysisSource(
    dataSource: AutoCloseable?,
    configure: (MediaExtractor) -> Unit,
): AnalysisPcmSource {
    val extractor = MediaExtractor()
    try {
        configure(extractor)
        val track =
            (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("No audio track")
        val format = extractor.getTrackFormat(track)
        val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
        extractor.selectTrack(track)
        val durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000L else 0L
        return if (mime == MediaFormat.MIMETYPE_AUDIO_OPUS && OpusLibrary.isAvailable()) {
            OpusPcmSource.create(extractor, format, dataSource, durationMs)
        } else {
            MediaCodecPcmSource.create(extractor, format, mime, dataSource, durationMs)
        }
    } catch (e: Throwable) {
        runCatching { extractor.release() }
        runCatching { dataSource?.close() }
        throw e
    }
}
