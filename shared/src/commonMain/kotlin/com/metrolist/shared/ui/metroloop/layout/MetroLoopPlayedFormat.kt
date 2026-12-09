/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The codec badge describes what the player is decoding.
 */

package com.metrolist.shared.ui.metroloop.layout

import com.metrolist.shared.youtube.playback.PlaybackResource

/**
 * The audio format the player actually selected for [videoId], read from the player's own track list.
 * A stream and a saved file both report it, so the badge no longer depends on where the audio came from.
 * [bitrateBps] is null when the container does not state one (a WebM or Ogg Opus file usually does not).
 */
data class PlayedAudioFormat(
    val videoId: String?,
    val sampleMimeType: String?,
    val codecs: String?,
    val bitrateBps: Int?,
)

/**
 * The codec string for the badge: the player's MIME type decides for the well-known audio types,
 * otherwise its codecs string, otherwise nothing. MP3 is reported as "mp4a.6B" inside MP4, so it is named explicitly.
 */
fun playedAudioCodecs(
    sampleMimeType: String?,
    codecs: String?,
): String? {
    val mime = sampleMimeType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    val fromMime =
        when (mime) {
            "audio/opus" -> "opus"
            "audio/mpeg" -> "mp3"
            "audio/flac" -> "flac"
            "audio/alac" -> "alac"
            "audio/vorbis" -> "vorbis"
            "audio/ac3" -> "ac-3"
            "audio/eac3" -> "ec-3"
            else -> null
        }
    if (fromMime != null) return fromMime
    val raw = codecs?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    if (raw != null) {
        return if (raw.startsWith("mp4a.6b") || raw.startsWith("mp4a.69")) "mp3" else raw
    }
    return if (mime == "audio/mp4a-latm") "mp4a.40.2" else null
}

/**
 * [this] with the format the player really plays. The saved file's codec and bitrate, or the stream's, come from
 * what the player reports. A bitrate the player does not report is kept from the resource only while both name
 * the same codec, so a saved file never borrows another stream's bitrate. Anything for another song,
 * or without a usable codec, leaves the resource unchanged.
 */
fun PlaybackResource.withPlayedAudioFormat(played: PlayedAudioFormat?): PlaybackResource {
    if (played == null || played.videoId != videoId) return this
    val playedCodecs = playedAudioCodecs(played.sampleMimeType, played.codecs) ?: return this
    val playedName = metroLoopCodecLabel(playedCodecs, null, null)?.codec ?: return this
    // A muxed stream's bitrate covers video too, and metroLoopCodecLabel gives it no bitrate, so it is not kept.
    val declared = metroLoopCodecLabel(codecs, mimeType, bitrate)
    val keptBitrate = bitrate?.takeIf { declared?.codec == playedName && declared.bitrateKbps != null }
    return copy(
        codecs = playedCodecs,
        mimeType = played.sampleMimeType?.takeIf { it.isNotBlank() } ?: mimeType,
        bitrate = played.bitrateBps?.takeIf { it > 0 } ?: keptBitrate,
    )
}
