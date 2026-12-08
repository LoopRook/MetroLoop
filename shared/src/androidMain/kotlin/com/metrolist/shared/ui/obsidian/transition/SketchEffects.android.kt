// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.obsidian.transition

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

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidSketchWaveEffect(
    private val shader: RuntimeShader,
) : SketchWaveEffect {
    override fun renderEffect(
        params: SketchWaveParams,
        widthPx: Float,
        heightPx: Float,
    ): androidx.compose.ui.graphics.RenderEffect {
        shader.setFloatUniform("uSize", widthPx, heightPx)
        shader.setFloatUniform("uProgress", params.progress)
        shader.setFloatUniform("uMode", params.mode.toFloat())
        shader.setFloatUniform("uDir", if (params.direction >= 0) 1f else -1f)
        shader.setFloatUniform("uBand", params.band)
        shader.setFloatUniform("uGlow", params.glow)
        return RenderEffect.createRuntimeShaderEffect(shader, "uArt").asComposeRenderEffect()
    }
}
