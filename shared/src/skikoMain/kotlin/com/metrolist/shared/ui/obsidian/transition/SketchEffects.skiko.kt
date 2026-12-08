// MetroLoop (Metrolist fork), GPL-3.0.
package com.metrolist.shared.ui.obsidian.transition

import androidx.compose.runtime.Composable

// Desktop and iOS: no shader effect yet (owner decision Q5). Callers use the compat wipe.
@Composable
internal actual fun rememberSketchWaveEffect(): SketchWaveEffect? = null
