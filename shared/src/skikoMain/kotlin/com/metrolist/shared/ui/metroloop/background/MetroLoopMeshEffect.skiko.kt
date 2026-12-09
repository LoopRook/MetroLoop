/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009); platform plumbing for the mesh shader in
 * MetroLoopMeshShaderSource.kt.
 */

package com.metrolist.shared.ui.metroloop.background

import androidx.compose.runtime.Composable

// Desktop and iOS: no shader effect yet (owner decision Q5). The caller draws the Compose fallback.
@Composable
internal actual fun rememberMetroLoopMeshShader(): MetroLoopMeshShader? = null
