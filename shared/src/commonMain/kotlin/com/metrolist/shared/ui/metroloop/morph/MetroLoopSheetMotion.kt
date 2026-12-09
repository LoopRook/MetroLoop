/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): mini to full player morph.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.morph

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Dp

/** Spring for the mini to full player sheet: damping ratio 0.86, stiffness 295. */
object MetroLoopSheetMotion {
    const val DAMPING_RATIO = 0.86f
    const val STIFFNESS = 295f

    val spatialSpec: AnimationSpec<Dp> =
        spring(
            dampingRatio = DAMPING_RATIO,
            stiffness = STIFFNESS,
            visibilityThreshold = Dp.VisibilityThreshold,
        )

    /** One shared instance: the sheet state is keyed on it, so it must not change between recompositions. */
    val releasePolicy: SheetReleasePolicy = SheetReleasePolicy()
}

/** Where a released sheet should settle, between its collapsed and expanded anchors. */
enum class SheetSettle { OPEN, CLOSE }

/**
 * Release rule for the player sheet.
 *
 * A fling faster than [flingVelocity] decides the direction. Otherwise the sheet settles open when its
 * progress is above [openProgress], or above [reopenProgress] when the drag started from the expanded state.
 */
@Immutable
class SheetReleasePolicy(
    private val flingVelocity: Float = FLING_VELOCITY,
    private val openProgress: Float = OPEN_PROGRESS,
    private val reopenProgress: Float = REOPEN_PROGRESS,
) {
    /**
     * @param velocity upward velocity in px/s (negative when the sheet is being dragged down).
     * @param progress sheet expansion, 0 (collapsed) to 1 (expanded).
     * @param startedExpanded whether the drag began from the expanded state.
     */
    fun settle(
        velocity: Float,
        progress: Float,
        startedExpanded: Boolean,
    ): SheetSettle =
        when {
            velocity > flingVelocity -> SheetSettle.OPEN
            velocity < -flingVelocity -> SheetSettle.CLOSE
            progress > (if (startedExpanded) reopenProgress else openProgress) -> SheetSettle.OPEN
            else -> SheetSettle.CLOSE
        }

    companion object {
        const val FLING_VELOCITY = 420f
        const val OPEN_PROGRESS = 0.22f
        const val REOPEN_PROGRESS = 0.78f
    }
}
