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
import androidx.compose.ui.graphics.drawscope.DrawScope

/** Lowest Android API level with `RuntimeShader` (AGSL). */
internal const val MESH_SHADER_MIN_SDK = 33

/** A compiled mesh shader that fills a draw scope. */
internal interface MetroLoopMeshShader {
    /**
     * Fills the whole [scope].
     *
     * @param timeSeconds the mesh clock.
     * @param points the four drifting points from [meshShaderPoints] (8 floats).
     * @param colors the 12 sRGB components (r, g, b per slot).
     *
     * Called every frame: implementations must not allocate.
     */
    fun draw(
        scope: DrawScope,
        timeSeconds: Float,
        points: FloatArray,
        colors: FloatArray,
    )
}

/**
 * Returns the compiled shader, or null when this platform or device has none; the caller then draws the
 * Compose fallback. Android needs API 33+ and a shader that compiles (one log line when it does not);
 * skiko targets return null for now.
 */
@Composable
internal expect fun rememberMetroLoopMeshShader(): MetroLoopMeshShader?
