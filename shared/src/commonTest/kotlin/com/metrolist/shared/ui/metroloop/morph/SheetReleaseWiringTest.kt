/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): mini to full player morph.
 *
 * Drives the real BottomSheetState.performFling, so the policy argument, the dismiss-zone guard and the
 * started-expanded anchor are covered, not only SheetReleasePolicy.settle.
 */

package com.metrolist.shared.ui.metroloop.morph

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.ui.components.BottomSheetState
import com.metrolist.shared.ui.components.COLLAPSED_ANCHOR
import com.metrolist.shared.ui.components.DISMISSED_ANCHOR
import com.metrolist.shared.ui.components.EXPANDED_ANCHOR
import com.metrolist.shared.ui.components.metroLoopReleaseSettle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SheetReleaseWiringTest {
    private val collapsed = 100.dp
    private val expanded = 500.dp

    private fun dpAt(progress: Float): Dp = collapsed + (expanded - collapsed) * progress

    /** Frame clock that advances 16 ms per frame so animations finish inline on the unconfined dispatcher. */
    private class StepClock : MonotonicFrameClock {
        private var now = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            now += 16_000_000L
            return onFrame(now)
        }
    }

    private fun sheet(
        policy: SheetReleasePolicy?,
        initialAnchor: Int,
        initialValue: Dp,
    ): BottomSheetState {
        val animatable =
            Animatable(initialValue, Dp.VectorConverter).apply {
                updateBounds(0.dp, expanded)
            }
        return BottomSheetState(
            draggableState = DraggableState { },
            coroutineScope = CoroutineScope(Dispatchers.Unconfined + StepClock()),
            animatable = animatable,
            onAnchorChanged = { },
            initialCollapsedBound = collapsed,
            initialAnchor = initialAnchor,
            spatialSpec = MetroLoopSheetMotion.spatialSpec,
            releasePolicy = policy,
        )
    }

    private val policy = SheetReleasePolicy()

    @Test
    fun policyOpensAtLowProgressWhereTheStockRuleCloses() {
        val withPolicy = sheet(policy, COLLAPSED_ANCHOR, dpAt(0.23f))
        withPolicy.performFling(0f, onDismiss = null)
        assertEquals(EXPANDED_ANCHOR, withPolicy.targetAnchor)

        val stock = sheet(null, COLLAPSED_ANCHOR, dpAt(0.23f))
        stock.performFling(0f, onDismiss = null)
        assertEquals(COLLAPSED_ANCHOR, stock.targetAnchor)
    }

    @Test
    fun policyClosesBelowTheOpenThreshold() {
        val state = sheet(policy, COLLAPSED_ANCHOR, dpAt(0.21f))
        state.performFling(0f, onDismiss = null)
        assertEquals(COLLAPSED_ANCHOR, state.targetAnchor)
    }

    @Test
    fun dragStartedExpandedNeedsMoreProgressToStayOpen() {
        val low = sheet(policy, EXPANDED_ANCHOR, dpAt(0.7f))
        low.performFling(0f, onDismiss = null)
        assertEquals(COLLAPSED_ANCHOR, low.targetAnchor)

        val high = sheet(policy, EXPANDED_ANCHOR, dpAt(0.79f))
        high.performFling(0f, onDismiss = null)
        assertEquals(EXPANDED_ANCHOR, high.targetAnchor)

        // The stock rule would reopen at 0.7, so this also fails if the policy argument is dropped.
        val stock = sheet(null, EXPANDED_ANCHOR, dpAt(0.7f))
        stock.performFling(0f, onDismiss = null)
        assertEquals(EXPANDED_ANCHOR, stock.targetAnchor)
    }

    @Test
    fun flingBeyondTheVelocityThresholdDecidesRegardlessOfProgress() {
        val up = sheet(policy, COLLAPSED_ANCHOR, dpAt(0.01f))
        up.performFling(421f, onDismiss = null)
        assertEquals(EXPANDED_ANCHOR, up.targetAnchor)

        val down = sheet(policy, EXPANDED_ANCHOR, dpAt(0.99f))
        down.performFling(-421f, onDismiss = null)
        assertEquals(COLLAPSED_ANCHOR, down.targetAnchor)
    }

    @Test
    fun swipeAwayBelowTheCollapsedAnchorStillReachesDismiss() {
        // A moderate downward fling: the MetroLoop rule would call it a plain collapse, the stock rule dismisses.
        var dismissed = 0
        val fling = sheet(policy, COLLAPSED_ANCHOR, 40.dp)
        fling.performFling(-300f, onDismiss = { dismissed++ })
        assertEquals(DISMISSED_ANCHOR, fling.targetAnchor)
        assertEquals(1, dismissed)

        // A slow release in the lower half of the dismiss zone also dismisses.
        var slowDismissed = 0
        val slow = sheet(policy, COLLAPSED_ANCHOR, 20.dp)
        slow.performFling(0f, onDismiss = { slowDismissed++ })
        assertEquals(DISMISSED_ANCHOR, slow.targetAnchor)
        assertEquals(1, slowDismissed)
    }

    @Test
    fun releaseSettleIsNullWithoutPolicyOrInTheDismissZone() {
        assertNull(metroLoopReleaseSettle(null, 0f, dpAt(0.5f), collapsed, 0.5f, COLLAPSED_ANCHOR))
        assertNull(metroLoopReleaseSettle(policy, -300f, 40.dp, collapsed, -0.15f, COLLAPSED_ANCHOR))
        assertEquals(
            SheetSettle.OPEN,
            metroLoopReleaseSettle(policy, 0f, dpAt(0.23f), collapsed, 0.23f, COLLAPSED_ANCHOR),
        )
        // Exactly at the collapsed anchor still belongs to the MetroLoop rule.
        assertEquals(
            SheetSettle.CLOSE,
            metroLoopReleaseSettle(policy, 0f, collapsed, collapsed, 0f, COLLAPSED_ANCHOR),
        )
    }
}
