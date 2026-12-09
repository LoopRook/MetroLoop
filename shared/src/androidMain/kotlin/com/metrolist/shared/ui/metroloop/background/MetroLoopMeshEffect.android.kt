/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009); platform plumbing for the mesh shader in
 * MetroLoopMeshShaderSource.kt.
 */

package com.metrolist.shared.ui.metroloop.background

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

private const val TAG = "MetroLoopMesh"

@Composable
internal actual fun rememberMetroLoopMeshShader(): MetroLoopMeshShader? {
    if (Build.VERSION.SDK_INT < MESH_SHADER_MIN_SDK) return null
    return remember { sharedMeshShader() }
}

private var meshShaderResolved = false
private var meshShader: MetroLoopMeshShader? = null

// One compiled shader for the process (UI thread only): it has no inputs, so every player open reuses it instead of
// compiling again, and a compile failure is logged once.
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun sharedMeshShader(): MetroLoopMeshShader? {
    if (!meshShaderResolved) {
        meshShader = createMeshShader()
        meshShaderResolved = true
    }
    return meshShader
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createMeshShader(): MetroLoopMeshShader? =
    runCatching { RuntimeShader(METROLOOP_MESH_SHADER_SOURCE) }
        .onFailure { Log.w(TAG, "Mesh shader failed to compile, using the Compose fallback: ${it.message}") }
        .getOrNull()
        ?.let(::AndroidMeshShader)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidMeshShader(
    private val shader: RuntimeShader,
) : MetroLoopMeshShader {
    private val brush = ShaderBrush(shader)
    private var lastWidth = -1f
    private var lastHeight = -1f

    override fun draw(
        scope: DrawScope,
        timeSeconds: Float,
        points: FloatArray,
        colors: FloatArray,
    ) {
        if (scope.size.width != lastWidth || scope.size.height != lastHeight) {
            lastWidth = scope.size.width
            lastHeight = scope.size.height
            shader.setFloatUniform("uResolution", lastWidth, lastHeight)
        }
        shader.setFloatUniform("uTime", timeSeconds)
        shader.setFloatUniform("uPointsA", points[0], points[1], points[2], points[3])
        shader.setFloatUniform("uPointsB", points[4], points[5], points[6], points[7])
        shader.setColorUniform("uColor1", argb(colors, 0))
        shader.setColorUniform("uColor2", argb(colors, 3))
        shader.setColorUniform("uColor3", argb(colors, 6))
        shader.setColorUniform("uColor4", argb(colors, 9))
        scope.drawRect(brush)
    }

    private fun argb(
        colors: FloatArray,
        offset: Int,
    ): Int =
        (0xFF shl 24) or
            (channel(colors[offset]) shl 16) or
            (channel(colors[offset + 1]) shl 8) or
            channel(colors[offset + 2])

    private fun channel(value: Float): Int = (value * 255f + 0.5f).toInt().coerceIn(0, 255)
}
