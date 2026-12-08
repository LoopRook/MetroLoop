/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009); platform plumbing for the mesh shader in
 * ObsidianMeshShaderSource.kt.
 */

package com.metrolist.shared.ui.obsidian.background

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

private const val TAG = "ObsidianMesh"

@Composable
internal actual fun rememberObsidianMeshShader(): ObsidianMeshShader? {
    if (Build.VERSION.SDK_INT < MESH_SHADER_MIN_SDK) return null
    return remember { createMeshShader() }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createMeshShader(): ObsidianMeshShader? =
    runCatching { RuntimeShader(OBSIDIAN_MESH_SHADER_SOURCE) }
        .onFailure { Log.w(TAG, "Mesh shader failed to compile, using the Compose fallback: ${it.message}") }
        .getOrNull()
        ?.let(::AndroidMeshShader)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidMeshShader(
    private val shader: RuntimeShader,
) : ObsidianMeshShader {
    private val brush = ShaderBrush(shader)

    override fun draw(
        scope: DrawScope,
        timeSeconds: Float,
        points: FloatArray,
        colors: FloatArray,
    ) {
        shader.setFloatUniform("uResolution", scope.size.width, scope.size.height)
        shader.setFloatUniform("uTime", timeSeconds)
        shader.setFloatUniform("uPointsA", points[0], points[1], points[2], points[3])
        shader.setFloatUniform("uPointsB", points[4], points[5], points[6], points[7])
        shader.setFloatUniform("uColor1", colors[0], colors[1], colors[2])
        shader.setFloatUniform("uColor2", colors[3], colors[4], colors[5])
        shader.setFloatUniform("uColor3", colors[6], colors[7], colors[8])
        shader.setFloatUniform("uColor4", colors[9], colors[10], colors[11])
        scope.drawRect(brush)
    }
}
