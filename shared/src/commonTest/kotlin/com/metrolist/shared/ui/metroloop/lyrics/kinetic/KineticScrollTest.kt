// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Kinetic scroll in pixels.
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KineticScrollTest {
    private val visible =
        listOf(
            KineticItemBounds(index = 3, topPx = 100f, heightPx = 200f),
            KineticItemBounds(index = 4, topPx = 320f, heightPx = 100f),
            KineticItemBounds(index = 5, topPx = 440f, heightPx = 300f),
        )

    @Test
    fun theDeltaIsTheItemCentreMinusTheAnchor() {
        val move = planKineticScroll(KineticScrollTarget(index = 5, leadMs = 500), visible, anchorCenterPx = 400f)
        assertTrue(move is KineticScrollMove.Animate)
        assertEquals(590f - 400f, move.deltaPx, 1e-4f)
        assertEquals(500, move.durationMs)
    }

    @Test
    fun aScrollBackwardsHasANegativeDelta() {
        val move = planKineticScroll(KineticScrollTarget(3, 460), visible, anchorCenterPx = 400f) as KineticScrollMove.Animate
        assertEquals(200f - 400f, move.deltaPx, 1e-4f)
    }

    @Test
    fun theStaggerSpanIsTheMovePlusTheLongestDelay() {
        val move = planKineticScroll(KineticScrollTarget(5, 500), visible, 400f) as KineticScrollMove.Animate
        assertEquals(670, move.spanMs) // 500 * (1 + 4 * 0.085) = 670
    }

    @Test
    fun anItemAlreadyOnTheAnchorNeedsNoMove() {
        assertEquals(KineticScrollMove.None, planKineticScroll(KineticScrollTarget(4, 500), visible, anchorCenterPx = 370f))
        assertEquals(KineticScrollMove.None, planKineticScroll(KineticScrollTarget(4, 500), visible, anchorCenterPx = 371.4f))
        assertTrue(planKineticScroll(KineticScrollTarget(4, 500), visible, anchorCenterPx = 372f) is KineticScrollMove.Animate)
    }

    @Test
    fun aTargetThatIsNotComposedIsJumpedToAndCorrected() {
        assertEquals(
            KineticScrollMove.JumpThenCorrect(index = 40, correctionMs = KineticScroll.CORRECTION_MS),
            planKineticScroll(KineticScrollTarget(40, 500), visible, 400f),
        )
        assertEquals(
            KineticScrollMove.JumpThenCorrect(index = 0, correctionMs = 260),
            planKineticScroll(KineticScrollTarget(0, 500), emptyList(), 400f),
        )
    }

    @Test
    fun noTargetMeansNoMove() {
        assertEquals(KineticScrollMove.None, planKineticScroll(KineticScrollTarget(KineticTimeline.NONE, 460), visible, 400f))
    }
}
