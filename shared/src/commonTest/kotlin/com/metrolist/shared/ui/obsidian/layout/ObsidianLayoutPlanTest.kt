/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.obsidian.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ObsidianLayoutPlanTest {
    @Test
    fun obsidianLayoutAppliesOnlyToPortraitPhones() {
        val phone = isObsidianPhone(obsidianLayout = true, isTv = false, smallestWidthDp = 411f)
        assertTrue(useObsidianPortraitLayout(phone, useLandscapeLayout = false))
        assertFalse(useObsidianPortraitLayout(phone, useLandscapeLayout = true))
        assertFalse(isObsidianPhone(obsidianLayout = false, isTv = false, smallestWidthDp = 411f))
        assertFalse(isObsidianPhone(obsidianLayout = true, isTv = true, smallestWidthDp = 411f))
    }

    @Test
    fun tabletsAndUnfoldedFoldablesKeepMetrolist() {
        assertTrue(isObsidianPhone(obsidianLayout = true, isTv = false, smallestWidthDp = 599.9f))
        assertFalse(isObsidianPhone(obsidianLayout = true, isTv = false, smallestWidthDp = 600f))
        // Pixel Tablet (about 800 dp) and an unfolded foldable (about 673 dp) in portrait.
        assertFalse(isObsidianPhone(obsidianLayout = true, isTv = false, smallestWidthDp = 800f))
        assertFalse(isObsidianPhone(obsidianLayout = true, isTv = false, smallestWidthDp = 673f))
    }

    @Test
    fun listenerWithCastGetsLyricsSleepTimerQueueCast() {
        val plan = planObsidianActions(isListenTogetherGuest = false, castAvailable = true, videoSwitchAvailable = false)
        assertEquals(
            listOf(ObsidianRowAction.LYRICS, ObsidianRowAction.SLEEP_TIMER, ObsidianRowAction.QUEUE, ObsidianRowAction.CAST),
            plan.row,
        )
        assertTrue(plan.menu.isEmpty())
    }

    @Test
    fun withoutCastTheFourthButtonOpensThePlayerMenu() {
        val plan = planObsidianActions(isListenTogetherGuest = false, castAvailable = false, videoSwitchAvailable = false)
        assertEquals(
            listOf(ObsidianRowAction.LYRICS, ObsidianRowAction.SLEEP_TIMER, ObsidianRowAction.QUEUE, ObsidianRowAction.MENU),
            plan.row,
        )
    }

    @Test
    fun listenTogetherGuestGetsMuteAndNoPlaybackActions() {
        val plan = planObsidianActions(isListenTogetherGuest = true, castAvailable = true, videoSwitchAvailable = false)
        assertEquals(
            listOf(ObsidianRowAction.LYRICS, ObsidianRowAction.MUTE, ObsidianRowAction.QUEUE, ObsidianRowAction.MENU),
            plan.row,
        )
        assertTrue(plan.menu.isEmpty())
    }

    @Test
    fun videoSwitchMovesIntoTheMenu() {
        val plan = planObsidianActions(isListenTogetherGuest = false, castAvailable = true, videoSwitchAvailable = true)
        assertEquals(listOf(ObsidianMenuAction.VIDEO_SWITCH), plan.menu)
    }

    @Test
    fun everyPlanHasFourButtonsIncludingQueueAndLyrics() {
        for (guest in listOf(false, true)) {
            for (cast in listOf(false, true)) {
                val row = planObsidianActions(guest, cast, videoSwitchAvailable = false).row
                assertEquals(4, row.size)
                assertTrue(ObsidianRowAction.QUEUE in row)
                assertTrue(ObsidianRowAction.LYRICS in row)
            }
        }
    }

    @Test
    fun titleRowWithoutLyricsHasOnlyThePlayerMenu() {
        assertEquals(listOf(ObsidianTitleAction.PLAYER_MENU), planObsidianTitleActions(false))
    }

    @Test
    fun lyricsKeepTheirExpandAndOptionsButtonsNextToThePlayerMenu() {
        assertEquals(
            listOf(ObsidianTitleAction.LYRICS_EXPAND, ObsidianTitleAction.LYRICS_MENU, ObsidianTitleAction.PLAYER_MENU),
            planObsidianTitleActions(true),
        )
    }

    @Test
    fun codecLabelNamesTheRealCodecAndBitrate() {
        assertEquals(ObsidianCodecLabel("Opus", 160), obsidianCodecLabel("opus", "audio/webm", 160_000))
        assertEquals(ObsidianCodecLabel("AAC", 128), obsidianCodecLabel("mp4a.40.2", "audio/mp4", 128_400))
        assertEquals(ObsidianCodecLabel("FLAC", null), obsidianCodecLabel("flac", null, null))
        assertEquals(ObsidianCodecLabel("MP3", null), obsidianCodecLabel("mp4a.40.34", null, 0))
    }

    @Test
    fun codecLabelFallsBackToTheMimeTypeCodecs() {
        assertEquals(ObsidianCodecLabel("Opus", 96), obsidianCodecLabel(null, "audio/webm; codecs=\"opus\"", 96_000))
        assertEquals(ObsidianCodecLabel("Opus", null), obsidianCodecLabel("  ", "audio/webm; codecs=opus", null))
    }

    @Test
    fun muxedProgressiveStreamShowsTheAudioCodecWithoutTheCombinedBitrate() {
        val muxed = obsidianCodecLabel("avc1.42001E, mp4a.40.2", "video/mp4", 1_536_000)
        assertEquals(ObsidianCodecLabel("AAC", null), muxed)
        // Order in the list does not matter, and a missing video mime does not bring the bitrate back.
        assertEquals(ObsidianCodecLabel("AAC", null), obsidianCodecLabel("mp4a.40.2,avc1.64001F", null, 1_536_000))
        assertEquals(ObsidianCodecLabel("Opus", null), obsidianCodecLabel("vp9, opus", "video/webm", 900_000))
    }

    @Test
    fun videoOnlyCodecsShowNothing() {
        assertNull(obsidianCodecLabel("avc1.42001E", "video/mp4", 1_500_000))
        assertNull(obsidianCodecLabel("av01.0.05M.08, vp09.00.10.08", null, 1_500_000))
        assertNull(obsidianCodecLabel("somethingnew", "video/mp4", 1_500_000))
    }

    @Test
    fun audioOnlyStreamKeepsItsOwnBitrateAndUnknownCodecsStillShow() {
        assertEquals(ObsidianCodecLabel("Opus", 160), obsidianCodecLabel("opus, vorbis", "audio/webm", 160_000))
        assertEquals(ObsidianCodecLabel("DTS", 768), obsidianCodecLabel("dts", "audio/mp4", 768_000))
    }

    @Test
    fun codecLabelIsNullWhenTheStreamReportsNothing() {
        assertNull(obsidianCodecLabel(null, null, 128_000))
        assertNull(obsidianCodecLabel("", "audio/mp4", 128_000))
        assertNull(obsidianCodecLabel(" , ", null, null))
    }
}
