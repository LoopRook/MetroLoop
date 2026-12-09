/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.metroloop.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroLoopLayoutPlanTest {
    @Test
    fun metroLoopLayoutAppliesOnlyToPortraitPhones() {
        val phone = isMetroLoopPhone(metroLoopLayout = true, isTv = false, smallestWidthDp = 411f)
        assertTrue(useMetroLoopPortraitLayout(phone, useLandscapeLayout = false))
        assertFalse(useMetroLoopPortraitLayout(phone, useLandscapeLayout = true))
        assertFalse(isMetroLoopPhone(metroLoopLayout = false, isTv = false, smallestWidthDp = 411f))
        assertFalse(isMetroLoopPhone(metroLoopLayout = true, isTv = true, smallestWidthDp = 411f))
    }

    @Test
    fun tabletsAndUnfoldedFoldablesKeepMetrolist() {
        assertTrue(isMetroLoopPhone(metroLoopLayout = true, isTv = false, smallestWidthDp = 599.9f))
        assertFalse(isMetroLoopPhone(metroLoopLayout = true, isTv = false, smallestWidthDp = 600f))
        // Pixel Tablet (about 800 dp) and an unfolded foldable (about 673 dp) in portrait.
        assertFalse(isMetroLoopPhone(metroLoopLayout = true, isTv = false, smallestWidthDp = 800f))
        assertFalse(isMetroLoopPhone(metroLoopLayout = true, isTv = false, smallestWidthDp = 673f))
    }

    @Test
    fun listenerWithCastGetsLyricsSleepTimerQueueCast() {
        val plan = planMetroLoopActions(isListenTogetherGuest = false, castAvailable = true, videoSwitchAvailable = false)
        assertEquals(
            listOf(MetroLoopRowAction.LYRICS, MetroLoopRowAction.SLEEP_TIMER, MetroLoopRowAction.QUEUE, MetroLoopRowAction.CAST),
            plan.row,
        )
        assertTrue(plan.menu.isEmpty())
    }

    @Test
    fun withoutCastTheFourthButtonOpensThePlayerMenu() {
        val plan = planMetroLoopActions(isListenTogetherGuest = false, castAvailable = false, videoSwitchAvailable = false)
        assertEquals(
            listOf(MetroLoopRowAction.LYRICS, MetroLoopRowAction.SLEEP_TIMER, MetroLoopRowAction.QUEUE, MetroLoopRowAction.MENU),
            plan.row,
        )
    }

    @Test
    fun listenTogetherGuestGetsMuteAndNoPlaybackActions() {
        val plan = planMetroLoopActions(isListenTogetherGuest = true, castAvailable = true, videoSwitchAvailable = false)
        assertEquals(
            listOf(MetroLoopRowAction.LYRICS, MetroLoopRowAction.MUTE, MetroLoopRowAction.QUEUE, MetroLoopRowAction.MENU),
            plan.row,
        )
        assertTrue(plan.menu.isEmpty())
    }

    @Test
    fun videoSwitchMovesIntoTheMenu() {
        val plan = planMetroLoopActions(isListenTogetherGuest = false, castAvailable = true, videoSwitchAvailable = true)
        assertEquals(listOf(MetroLoopMenuAction.VIDEO_SWITCH), plan.menu)
    }

    @Test
    fun everyPlanHasFourButtonsIncludingQueueAndLyrics() {
        for (guest in listOf(false, true)) {
            for (cast in listOf(false, true)) {
                val row = planMetroLoopActions(guest, cast, videoSwitchAvailable = false).row
                assertEquals(4, row.size)
                assertTrue(MetroLoopRowAction.QUEUE in row)
                assertTrue(MetroLoopRowAction.LYRICS in row)
            }
        }
    }

    @Test
    fun titleRowWithoutLyricsHasOnlyThePlayerMenu() {
        assertEquals(listOf(MetroLoopTitleAction.PLAYER_MENU), planMetroLoopTitleActions(false))
    }

    @Test
    fun lyricsKeepTheirExpandAndOptionsButtonsNextToThePlayerMenu() {
        assertEquals(
            listOf(MetroLoopTitleAction.LYRICS_EXPAND, MetroLoopTitleAction.LYRICS_MENU, MetroLoopTitleAction.PLAYER_MENU),
            planMetroLoopTitleActions(true),
        )
    }

    @Test
    fun codecLabelNamesTheRealCodecAndBitrate() {
        assertEquals(MetroLoopCodecLabel("Opus", 160), metroLoopCodecLabel("opus", "audio/webm", 160_000))
        assertEquals(MetroLoopCodecLabel("AAC", 128), metroLoopCodecLabel("mp4a.40.2", "audio/mp4", 128_400))
        assertEquals(MetroLoopCodecLabel("FLAC", null), metroLoopCodecLabel("flac", null, null))
        assertEquals(MetroLoopCodecLabel("MP3", null), metroLoopCodecLabel("mp4a.40.34", null, 0))
    }

    @Test
    fun codecLabelFallsBackToTheMimeTypeCodecs() {
        assertEquals(MetroLoopCodecLabel("Opus", 96), metroLoopCodecLabel(null, "audio/webm; codecs=\"opus\"", 96_000))
        assertEquals(MetroLoopCodecLabel("Opus", null), metroLoopCodecLabel("  ", "audio/webm; codecs=opus", null))
    }

    @Test
    fun muxedProgressiveStreamShowsTheAudioCodecWithoutTheCombinedBitrate() {
        val muxed = metroLoopCodecLabel("avc1.42001E, mp4a.40.2", "video/mp4", 1_536_000)
        assertEquals(MetroLoopCodecLabel("AAC", null), muxed)
        // Order in the list does not matter, and a missing video mime does not bring the bitrate back.
        assertEquals(MetroLoopCodecLabel("AAC", null), metroLoopCodecLabel("mp4a.40.2,avc1.64001F", null, 1_536_000))
        assertEquals(MetroLoopCodecLabel("Opus", null), metroLoopCodecLabel("vp9, opus", "video/webm", 900_000))
    }

    @Test
    fun videoOnlyCodecsShowNothing() {
        assertNull(metroLoopCodecLabel("avc1.42001E", "video/mp4", 1_500_000))
        assertNull(metroLoopCodecLabel("av01.0.05M.08, vp09.00.10.08", null, 1_500_000))
        assertNull(metroLoopCodecLabel("somethingnew", "video/mp4", 1_500_000))
    }

    @Test
    fun audioOnlyStreamKeepsItsOwnBitrateAndUnknownCodecsStillShow() {
        assertEquals(MetroLoopCodecLabel("Opus", 160), metroLoopCodecLabel("opus, vorbis", "audio/webm", 160_000))
        assertEquals(MetroLoopCodecLabel("DTS", 768), metroLoopCodecLabel("dts", "audio/mp4", 768_000))
    }

    @Test
    fun codecLabelIsNullWhenTheStreamReportsNothing() {
        assertNull(metroLoopCodecLabel(null, null, 128_000))
        assertNull(metroLoopCodecLabel("", "audio/mp4", 128_000))
        assertNull(metroLoopCodecLabel(" , ", null, null))
    }
}
