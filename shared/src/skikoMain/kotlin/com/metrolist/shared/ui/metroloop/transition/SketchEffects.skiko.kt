// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.transition

import androidx.compose.runtime.Composable

// Desktop and iOS: no shader effect yet (owner decision Q5). Callers use the compat wipe.
@Composable
internal actual fun rememberSketchWaveEffect(): SketchWaveEffect? = null
