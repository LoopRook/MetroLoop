// MetroLoop (Metrolist fork), GPL-3.0.
package com.metrolist.shared.ui.obsidian.morph

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

// Desktop and iOS: no overlay yet (owner decision Q5).
@Composable
internal actual fun Modifier.obsidianPrismOverlay(
    progress: () -> Float,
    origin: () -> Offset,
    primary: Color,
    accent: Color,
    enabled: Boolean,
): Modifier = this
