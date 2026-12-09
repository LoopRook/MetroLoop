/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Classic song-change transition. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.transition

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

/**
 * Classic fade and slide for artwork changes: the incoming pane slides in from
 * the direction of travel at 95% scale while the outgoing one slides away and
 * fades. [dir] is +1 for next and -1 for previous.
 */
fun classicArtworkTransform(dir: Int): ContentTransform {
    val sign = if (dir < 0) -1 else 1
    return ContentTransform(
        targetContentEnter =
            slideInHorizontally(
                animationSpec = tween(280, easing = FastOutSlowInEasing),
                initialOffsetX = { fullWidth -> sign * fullWidth },
            ) +
                fadeIn(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                ) +
                scaleIn(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                    initialScale = 0.95f,
                ),
        initialContentExit =
            slideOutHorizontally(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                targetOffsetX = { fullWidth -> -sign * fullWidth },
            ) +
                fadeOut(
                    animationSpec = tween(220, easing = FastOutSlowInEasing),
                ) +
                scaleOut(
                    animationSpec = tween(260, easing = FastOutSlowInEasing),
                    targetScale = 0.95f,
                ),
    )
}
