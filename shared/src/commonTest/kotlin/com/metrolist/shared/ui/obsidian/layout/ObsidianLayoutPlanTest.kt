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
        assertTrue(useObsidianPortraitLayout(obsidianLayout = true, isTv = false, useLandscapeLayout = false))
        assertFalse(useObsidianPortraitLayout(obsidianLayout = false, isTv = false, useLandscapeLayout = false))
        assertFalse(useObsidianPortraitLayout(obsidianLayout = true, isTv = false, useLandscapeLayout = true))
        assertFalse(useObsidianPortraitLayout(obsidianLayout = true, isTv = true, useLandscapeLayout = false))
    }

    @Test
    fun listenerWithCastGetsLyricsSleepTimerQueueCast() {
        val plan = planObsidianActions(isListenTogetherGuest = false, castAvailable = true, videoSwitchAvailable = false)
        assertEquals(
            listOf(ObsidianRowAction.LYRICS, ObsidianRowAction.SLEEP_TIMER, ObsidianRowAction.QUEUE, ObsidianRowAction.CAST),
            plan.row,
        )
        assertEquals(listOf(ObsidianMenuAction.SHUFFLE, ObsidianMenuAction.REPEAT), plan.menu)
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
    fun videoSwitchMovesIntoTheMenuAheadOfShuffleAndRepeat() {
        val plan = planObsidianActions(isListenTogetherGuest = false, castAvailable = true, videoSwitchAvailable = true)
        assertEquals(
            listOf(ObsidianMenuAction.VIDEO_SWITCH, ObsidianMenuAction.SHUFFLE, ObsidianMenuAction.REPEAT),
            plan.menu,
        )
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
    fun codecLabelIsNullWhenTheStreamReportsNothing() {
        assertNull(obsidianCodecLabel(null, null, 128_000))
        assertNull(obsidianCodecLabel("", "audio/mp4", 128_000))
        assertNull(obsidianCodecLabel(" , ", null, null))
    }
}
