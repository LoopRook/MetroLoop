/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): title transition. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.title

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import com.metrolist.shared.ui.obsidian.ObsidianMotionTokens

/**
 * Recovered title and artist entrance: fade in over 350 ms and slide up from a
 * quarter of the slot height; the outgoing line fades over 200 ms and slides up
 * out of the slot. An instant swap when [enabled] is false.
 */
fun obsidianTitleTransform(enabled: Boolean): ContentTransform {
    if (!enabled) {
        return ContentTransform(EnterTransition.None, ExitTransition.None)
    }
    val slideSpec =
        spring<IntOffset>(
            dampingRatio = ObsidianMotionTokens.TitleSlideSpring.dampingRatio,
            stiffness = ObsidianMotionTokens.TitleSlideSpring.stiffness,
        )
    return ContentTransform(
        targetContentEnter =
            fadeIn(
                animationSpec =
                    tween(
                        ObsidianMotionTokens.TITLE_ENTER_FADE_MS,
                        easing = ObsidianMotionTokens.StandardEasing,
                    ),
            ) +
                slideInVertically(animationSpec = slideSpec) { height ->
                    (height * ObsidianMotionTokens.TITLE_SLIDE_OFFSET_FRACTION).toInt()
                },
        initialContentExit =
            fadeOut(
                animationSpec =
                    tween(
                        ObsidianMotionTokens.TITLE_EXIT_FADE_MS,
                        easing = ObsidianMotionTokens.StandardEasing,
                    ),
            ) +
                slideOutVertically(animationSpec = slideSpec) { height ->
                    -(height * ObsidianMotionTokens.TITLE_SLIDE_OFFSET_FRACTION).toInt()
                },
    )
}
