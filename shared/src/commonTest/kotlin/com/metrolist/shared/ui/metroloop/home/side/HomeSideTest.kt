/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T58: the rules for moving between Home's music side and podcast side. T59 moved it to the style-neutral side package.
 */

package com.metrolist.shared.ui.metroloop.home.side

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

    @Test
    fun setGoesToThatSide() {
        assertEquals(HomeSide.PODCASTS, state.set(HomeSide.PODCASTS))
        assertEquals(HomeSide.PODCASTS, state.side.value)
        // Setting the side it is already on changes nothing.
        assertEquals(HomeSide.PODCASTS, state.set(HomeSide.PODCASTS))
        assertEquals(HomeSide.MUSIC, state.set(HomeSide.MUSIC))
        assertEquals(HomeSide.MUSIC, state.side.value)
    }

    @Test
    fun setPodcastsDoesNothingWhilePodcastsAreHidden() {
        hidden = true
        assertEquals(HomeSide.MUSIC, state.set(HomeSide.PODCASTS))
        assertEquals(HomeSide.MUSIC, state.side.value)
    }

    @Test
    fun switchingStylesKeepsTheSide() {
        // The side lives in one process-wide state, not in a page: a page that leaves and a page that arrives (style B
        // for A and back) read the same value, and back still returns to music from either.
        state.set(HomeSide.PODCASTS)
        val readByTheOtherStyle = state.current()
        assertEquals(HomeSide.PODCASTS, readByTheOtherStyle)
        assertTrue(state.back())
        assertEquals(HomeSide.MUSIC, state.current())
        // The button of one style and the switch of the other move the same state.
        state.pressButton()
        assertEquals(HomeSide.PODCASTS, state.side.value)
        state.set(HomeSide.MUSIC)
        assertEquals(HomeSide.PODCASTS, state.pressButton())
    }
}
