/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0.
 */

package com.metrolist.shared.ui.metroloop.player

import com.metrolist.shared.ui.metroloop.transition.ArtworkChangeSource
import com.metrolist.shared.ui.metroloop.transition.ArtworkChangeTracker
import com.metrolist.shared.ui.metroloop.transition.ManualSkipSignal
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins what the swipe box's callback does to the tracker. The box reports the settle direction; the transition needs
 * the visual direction. T17 once dropped the conversion while moving this code, and nothing caught it.
 */
class MetroLoopSwipeTest {
    private fun directionAfterSwipe(settleDirection: Int): Int? {
        ManualSkipSignal.clear()
        val tracker = ArtworkChangeTracker()
        swipeNavigator(tracker)(settleDirection)
        val change = tracker.consumeChange()
        assertEquals(ArtworkChangeSource.SWIPE, change.source)
        return change.swipeDirection
    }

    @Test
    fun artSettlingFromTheLeftEntersFromTheLeft() {
        // Dragging right (settle from the left) brings the new art in from the left: visual direction -1.
        assertEquals(-1, directionAfterSwipe(1))
    }

    @Test
    fun artSettlingFromTheRightEntersFromTheRight() {
        assertEquals(1, directionAfterSwipe(-1))
    }
}
