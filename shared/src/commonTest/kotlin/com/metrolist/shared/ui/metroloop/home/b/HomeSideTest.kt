/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T58: the rules for moving between Home's music side and podcast side.
 */

package com.metrolist.shared.ui.metroloop.home.b

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeSideTest {
    private var hidden = false
    private val state = HomeSideState { hidden }

    @Test
    fun coldStartIsMusic() {
        assertEquals(HomeSide.MUSIC, state.side.value)
    }

    @Test
    fun buttonGoesHomeToItsSide() {
        // From anywhere, on Home or not, the button names the other side and goes there.
        assertEquals(HomeSide.PODCASTS, state.pressButton(onHome = false))
        assertEquals(HomeSide.PODCASTS, state.side.value)
        assertEquals(HomeSide.MUSIC, state.pressButton(onHome = true))
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertEquals(HomeSide.PODCASTS, state.pressButton(onHome = true))
    }

    @Test
    fun homeTabOnHomeGoesToTheTop() {
        state.pressButton(onHome = true)
        assertEquals(HomeSideAction.TOP_OF_SIDE, state.pressHomeTab(onHome = true))
        assertEquals(HomeSide.PODCASTS, state.side.value)
    }

    @Test
    fun homeTabElsewhereKeepsTheSide() {
        state.pressButton(onHome = true)
        assertEquals(HomeSideAction.GO_HOME, state.pressHomeTab(onHome = false))
        assertEquals(HomeSide.PODCASTS, state.side.value)
    }

    @Test
    fun backOnPodcastsReturnsToMusic() {
        state.pressButton(onHome = true)
        assertTrue(state.back())
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertFalse(state.back())
        assertEquals(HomeSide.MUSIC, state.side.value)
    }

    @Test
    fun hidingPodcastsReturnsToMusic() {
        state.pressButton(onHome = true)
        hidden = true
        state.refresh()
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertFalse(state.buttonShown())
        assertFalse(state.back())
    }

    @Test
    fun theButtonDoesNothingWhilePodcastsAreHidden() {
        hidden = true
        assertEquals(HomeSide.MUSIC, state.pressButton(onHome = true))
        assertEquals(HomeSide.MUSIC, state.side.value)
    }

    @Test
    fun showingPodcastsAgainStartsOnMusic() {
        state.pressButton(onHome = true)
        hidden = true
        state.refresh()
        hidden = false
        state.refresh()
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertTrue(state.buttonShown())
    }
}
