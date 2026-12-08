// MetroLoop (Metrolist fork), GPL-3.0.
// Visual design derived from Obsidian Music (Varun7009), reimplemented for MetroLoop.
package com.metrolist.shared.ui.obsidian.morph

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
 *
 * Android needs API 33+ and a shader that compiles; skiko targets are no-ops for now.
 */
@Composable
internal expect fun Modifier.obsidianPrismOverlay(
    progress: () -> Float,
    origin: () -> Offset,
    primary: Color,
    accent: Color,
    enabled: Boolean,
): Modifier
