/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): press squish. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.motion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import com.metrolist.shared.ui.metroloop.MetroLoopMotionTokens

/**
 * Scales the element down while it is pressed, using only `graphicsLayer`, so
 * hit targets do not move. A no-op when [enabled] is false.
 */
fun Modifier.pressSquish(
    enabled: Boolean,
    pressedScale: Float = MetroLoopMotionTokens.PRESS_SQUISH_SCALE,
): Modifier =
    if (!enabled) {
        this
    } else {
        composed {
            val targetScale =
                pressedScale.coerceIn(
                    MetroLoopMotionTokens.PRESS_SQUISH_PARAM_MIN_SCALE,
                    MetroLoopMotionTokens.PRESS_SQUISH_PARAM_MAX_SCALE,
                )
            var pressed by remember { mutableStateOf(false) }
            val scale by animateFloatAsState(
                targetValue = if (pressed) targetScale else 1f,
                animationSpec = MetroLoopMotionTokens.PressSquishSpring,
                label = "press_squish",
            )
            graphicsLayer {
                val clamped =
                    scale.coerceIn(
                        MetroLoopMotionTokens.PRESS_SQUISH_VALUE_MIN_SCALE,
                        MetroLoopMotionTokens.PRESS_SQUISH_VALUE_MAX_SCALE,
                    )
                scaleX = clamped
                scaleY = clamped
            }.pointerInput(enabled) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                    }
                }
            }
        }
    }
