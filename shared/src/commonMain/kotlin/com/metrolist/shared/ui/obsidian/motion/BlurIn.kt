/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): text blur-in. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import com.metrolist.shared.ui.obsidian.ObsidianMotionTokens
import com.metrolist.shared.ui.utils.supportsNativeBlur

/**
 * Replays the Obsidian text entrance whenever [key] changes: blur 16dp to 0,
 * scale 0.92 to 1 and alpha 0 to 1 with a soft spring. Blur is visual only and
 * runs only when the platform can render it; otherwise alpha and scale still
 * animate. A no-op when [enabled] is false.
 */
fun Modifier.obsidianBlurIn(
    key: Any?,
    enabled: Boolean = true,
): Modifier =
    if (!enabled) {
        this
    } else {
        composed {
            val progress = remember(key) { Animatable(0f) }
            LaunchedEffect(key) {
                progress.snapTo(0f)
                progress.animateTo(1f, ObsidianMotionTokens.SoftSpring)
            }
            graphicsLayer {
                val fraction = progress.value
                alpha = fraction.coerceIn(0f, 1f)
                val scale =
                    ObsidianMotionTokens.TEXT_BLUR_IN_SCALE +
                        (1f - ObsidianMotionTokens.TEXT_BLUR_IN_SCALE) * fraction
                scaleX = scale
                scaleY = scale
                if (supportsNativeBlur()) {
                    val blurred = (1f - fraction.coerceIn(0f, 1f)) * ObsidianMotionTokens.TextBlurInRadius.toPx()
                    renderEffect =
                        if (blurred > 0f) {
                            BlurEffect(blurred, blurred, TileMode.Clamp)
                        } else {
                            null
                        }
                }
            }
        }
    }
