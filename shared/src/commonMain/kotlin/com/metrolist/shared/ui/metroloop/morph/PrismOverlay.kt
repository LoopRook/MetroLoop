// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.morph

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

/**
 * Draws the prism wavefront over this node while `0 < progress < 1`.
 *
 * @param progress read in the draw phase only; the sheet's expansion (0..1).
 * @param origin where the wave starts, as a fraction of this node's size (0..1 on each axis).
 * @param enabled false (or no shader support) returns the modifier unchanged.
 * @param fadeInEnd progress at which the wave reaches full strength; 0 starts it at full strength.
 *
 * Android needs API 33+ and a shader that compiles; skiko targets are no-ops for now.
 */
@Composable
expect fun Modifier.metroLoopPrismOverlay(
    progress: () -> Float,
    origin: () -> Offset,
    primary: Color,
    accent: Color,
    enabled: Boolean,
    fadeInEnd: Float = 0f,
): Modifier
