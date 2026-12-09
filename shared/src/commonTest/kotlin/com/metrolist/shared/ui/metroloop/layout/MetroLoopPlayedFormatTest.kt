package com.metrolist.shared.ui.metroloop.layout

import com.metrolist.shared.youtube.playback.PlaybackResource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class MetroLoopPlayedFormatTest {
    private fun resource(
        videoId: String = "song",
        mimeType: String? = "audio/webm",
        codecs: String? = "opus",
        bitrate: Int? = 136_000,
    ) = PlaybackResource(
        videoId = videoId,
        url = "file:///music/song.m4a",
        headers = emptyMap(),
        loudnessDb = null,
        expiresAt = null,
        mimeType = mimeType,
        codecs = codecs,
        bitrate = bitrate,
    )

    private fun label(resource: PlaybackResource) = metroLoopCodecLabel(resource.codecs, resource.mimeType, resource.bitrate)

    @Test
    fun `a saved m4a replaces the stored opus metadata`() {
        val played = PlayedAudioFormat("song", "audio/mp4a-latm", "mp4a.40.2", 128_000)
        assertEquals(MetroLoopCodecLabel("AAC", 128), label(resource().withPlayedAudioFormat(played)))
    }

    @Test
    fun `a saved mp3 is named MP3 from its mime type or its mp4 codec`() {
        assertEquals(
            MetroLoopCodecLabel("MP3", 320),
            label(resource(codecs = null, bitrate = null).withPlayedAudioFormat(PlayedAudioFormat("song", "audio/mpeg", null, 320_000))),
        )
        assertEquals(
            MetroLoopCodecLabel("MP3", null),
            label(resource().withPlayedAudioFormat(PlayedAudioFormat("song", "audio/mp4a-latm", "mp4a.6B", null))),
        )
    }

    @Test
    fun `an unreported bitrate is kept only for the same codec`() {
        val sameCodec = resource().withPlayedAudioFormat(PlayedAudioFormat("song", "audio/opus", null, null))
        assertEquals(MetroLoopCodecLabel("Opus", 136), label(sameCodec))
        val otherCodec = resource().withPlayedAudioFormat(PlayedAudioFormat("song", "audio/flac", null, null))
        assertEquals(MetroLoopCodecLabel("FLAC", null), label(otherCodec))
    }

    @Test
    fun `a muxed stream's combined bitrate is never reused for its audio`() {
        val muxed = resource(mimeType = "video/mp4", codecs = "avc1.42001E, mp4a.40.2", bitrate = 1_536_000)
        val shown = muxed.withPlayedAudioFormat(PlayedAudioFormat("song", "audio/mp4a-latm", "mp4a.40.2", null))
        assertEquals(MetroLoopCodecLabel("AAC", null), label(shown))
    }

    @Test
    fun `the played bitrate wins over the stored one`() {
        val shown = resource().withPlayedAudioFormat(PlayedAudioFormat("song", "audio/opus", "opus", 96_000))
        assertEquals(MetroLoopCodecLabel("Opus", 96), label(shown))
    }

    @Test
    fun `another song's format or no format leaves the resource alone`() {
        val original = resource()
        assertSame(original, original.withPlayedAudioFormat(null))
        assertSame(original, original.withPlayedAudioFormat(PlayedAudioFormat("other", "audio/flac", "flac", 900_000)))
        assertSame(original, original.withPlayedAudioFormat(PlayedAudioFormat("song", "audio/raw", null, null)))
    }

    @Test
    fun `codec choice never invents a name`() {
        assertEquals("opus", playedAudioCodecs("audio/opus", null))
        assertEquals("mp3", playedAudioCodecs("audio/mpeg", "mp4a.40.34"))
        assertEquals("mp4a.40.5", playedAudioCodecs("audio/mp4a-latm", "mp4a.40.5"))
        assertEquals("mp4a.40.2", playedAudioCodecs("audio/mp4a-latm", null))
        assertNull(playedAudioCodecs(null, null))
        assertNull(playedAudioCodecs("audio/raw", null))
    }
}
