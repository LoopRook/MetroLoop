/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: what the top row shows for each side, placement and hidden setting, and where the bottom bar's button goes.
 */

package com.metrolist.shared.ui.metroloop.home.a

import com.metrolist.shared.settings.HomeAPodcasts
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.ui.metroloop.home.side.HomeSide
import com.metrolist.shared.ui.metroloop.home.side.homeSideUse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeATopRowTest {
    @Test
    fun switchModeMusicShowsTheSwitchAndTheHeart() {
        val row = homeATopRow(HomeSide.MUSIC, HomeAPodcasts.SWITCH_AT_TOP, podcastsHidden = false)
        assertTrue(row.switchShown)
        assertEquals(HomeATopAction.LIKED, row.action)
        assertFalse(row.labelled)
    }

    @Test
    fun switchModePodcastsTurnTheHeartIntoSavedEpisodes() {
        val row = homeATopRow(HomeSide.PODCASTS, HomeAPodcasts.SWITCH_AT_TOP, podcastsHidden = false)
        assertTrue(row.switchShown)
        assertEquals(HomeSide.PODCASTS, row.side)
        assertEquals(HomeATopAction.SAVED, row.action)
        assertFalse(row.labelled)
    }

    @Test
    fun barModeHasNoSwitchAndAPillWithTheName() {
        val music = homeATopRow(HomeSide.MUSIC, HomeAPodcasts.BUTTON_IN_BAR, podcastsHidden = false)
        assertFalse(music.switchShown)
        assertEquals(HomeATopAction.LIKED, music.action)
        assertTrue(music.labelled)
        val podcasts = homeATopRow(HomeSide.PODCASTS, HomeAPodcasts.BUTTON_IN_BAR, podcastsHidden = false)
        assertFalse(podcasts.switchShown)
        assertEquals(HomeATopAction.SAVED, podcasts.action)
        assertTrue(podcasts.labelled)
    }

    @Test
    fun placementAndHidingPodcasts() {
        // Hiding podcasts shows music at once, with no switch and no bar button, whatever side was chosen.
        for (placement in HomeAPodcasts.entries) {
            val row = homeATopRow(HomeSide.PODCASTS, placement, podcastsHidden = true)
            assertEquals(HomeSide.MUSIC, row.side)
            assertFalse(row.switchShown)
            assertEquals(HomeATopAction.LIKED, row.action)
            assertTrue(row.labelled)
        }
        assertFalse(homeSideUse(HomeStyle.HOME_A, HomeAPodcasts.SWITCH_AT_TOP, podcastsHidden = true).sideActive)
        assertFalse(homeSideUse(HomeStyle.HOME_A, HomeAPodcasts.BUTTON_IN_BAR, podcastsHidden = true).barButton)

        // Changing "Podcasts sits" to the bottom bar while on podcasts: the side is kept, the switch goes, the button comes.
        val before = homeSideUse(HomeStyle.HOME_A, HomeAPodcasts.SWITCH_AT_TOP, podcastsHidden = false)
        val after = homeSideUse(HomeStyle.HOME_A, HomeAPodcasts.BUTTON_IN_BAR, podcastsHidden = false)
        assertFalse(before.barButton)
        assertTrue(after.barButton)
        assertTrue(before.sideActive)
        assertTrue(after.sideActive)
        val kept = homeATopRow(HomeSide.PODCASTS, HomeAPodcasts.BUTTON_IN_BAR, podcastsHidden = false)
        assertEquals(HomeSide.PODCASTS, kept.side)
        assertFalse(kept.switchShown)
    }

    @Test
    fun theBarButtonRulesPerStyle() {
        // B always has the button and side back (unless podcasts are hidden); A has the button only in bar mode but back always.
        for (placement in HomeAPodcasts.entries) {
            val b = homeSideUse(HomeStyle.HOME_B, placement, podcastsHidden = false)
            assertTrue(b.barButton)
            assertTrue(b.sideActive)
            assertFalse(homeSideUse(HomeStyle.HOME_B, placement, podcastsHidden = true).barButton)
            val metrolist = homeSideUse(HomeStyle.METROLIST, placement, podcastsHidden = false)
            assertFalse(metrolist.barButton)
            assertFalse(metrolist.sideActive)
        }
    }
}
