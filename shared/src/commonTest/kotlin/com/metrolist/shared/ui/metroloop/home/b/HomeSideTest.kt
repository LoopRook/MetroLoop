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
        // The button names the other side and goes there, wherever the app is.
        assertEquals(HomeSide.PODCASTS, state.pressButton())
        assertEquals(HomeSide.PODCASTS, state.side.value)
        assertEquals(HomeSide.MUSIC, state.pressButton())
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertEquals(HomeSide.PODCASTS, state.pressButton())
    }

    @Test
    fun homeTabScrollsTheSideOnScreenNow() {
        // The scroll-to-top reads the side when the event arrives, so it follows every change after the page opened.
        assertEquals(HomeSide.MUSIC, state.current())
        state.pressButton()
        assertEquals(HomeSide.PODCASTS, state.current())
        state.pressButton()
        assertEquals(HomeSide.MUSIC, state.current())
        state.pressButton()
        state.back()
        assertEquals(HomeSide.MUSIC, state.current())
    }

    @Test
    fun backOnPodcastsReturnsToMusic() {
        state.pressButton()
        assertTrue(state.back())
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertFalse(state.back())
        assertEquals(HomeSide.MUSIC, state.side.value)
    }

    @Test
    fun hidingPodcastsReturnsToMusic() {
        state.pressButton()
        hidden = true
        state.refresh()
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertFalse(state.back())
    }

    @Test
    fun theButtonDoesNothingWhilePodcastsAreHidden() {
        hidden = true
        assertEquals(HomeSide.MUSIC, state.pressButton())
        assertEquals(HomeSide.MUSIC, state.side.value)
        assertEquals(HomeSide.MUSIC, state.current())
    }

    @Test
    fun showingPodcastsAgainStartsOnMusic() {
        state.pressButton()
        hidden = true
        state.refresh()
        hidden = false
        state.refresh()
        assertEquals(HomeSide.MUSIC, state.side.value)
    }
}
