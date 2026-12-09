// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.transition

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asComposeRenderEffect

private const val TAG = "SketchWave"

@Composable
internal actual fun rememberSketchWaveEffect(): SketchWaveEffect? {
    if (Build.VERSION.SDK_INT < SKETCH_SHADER_MIN_SDK) return null
    return remember { createSketchWaveEffect() }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createSketchWaveEffect(): SketchWaveEffect? =
    runCatching { RuntimeShader(SKETCH_WAVE_SHADER_SOURCE) }
        .onFailure { Log.w(TAG, "Sketch Wave shader failed to compile, using compat wipe: ${it.message}") }
        .getOrNull()
        ?.let(::AndroidSketchWaveEffect)

/**
 * A [RenderEffect] snapshots the shader's uniforms when it is created, so an effect cannot be kept and fed new values:
 * a new effect is needed whenever the frame changes. What can be saved is the repeat: every layer that asks for the same
 * frame (two panes of one session, a second read of the same frame, a held wall clock while the art loads) shares one
 * effect instead of building another.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidSketchWaveEffect(
    private val shader: RuntimeShader,
) : SketchWaveEffect {
    private var lastParams: SketchWaveParams? = null
    private var lastWidth = 0f
    private var lastHeight = 0f
    private var lastEffect: androidx.compose.ui.graphics.RenderEffect? = null

    override fun renderEffect(
        params: SketchWaveParams,
        widthPx: Float,
        heightPx: Float,
    ): androidx.compose.ui.graphics.RenderEffect {
        lastEffect?.let { if (params == lastParams && widthPx == lastWidth && heightPx == lastHeight) return it }
        shader.setFloatUniform("uSize", widthPx, heightPx)
        shader.setFloatUniform("uProgress", params.progress)
        shader.setFloatUniform("uMode", params.mode.toFloat())
        shader.setFloatUniform("uDir", if (params.direction >= 0) 1f else -1f)
        shader.setFloatUniform("uBand", params.band)
        shader.setFloatUniform("uGlow", params.glow)
        val effect = RenderEffect.createRuntimeShaderEffect(shader, "uArt").asComposeRenderEffect()
        lastParams = params
        lastWidth = widthPx
        lastHeight = heightPx
        lastEffect = effect
        return effect
    }
}
