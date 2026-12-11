// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.morph

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.colorspace.ColorSpaces

private const val TAG = "PrismOverlay"
private const val PRISM_MIN_SDK = 33

/** The overlay fades out over the last part of the motion so it never pops off at progress 1. */
private const val FADE_START = 0.8f

@Composable
actual fun Modifier.metroLoopPrismOverlay(
    progress: () -> Float,
    origin: () -> Offset,
    primary: Color,
    accent: Color,
    enabled: Boolean,
    fadeInEnd: Float,
): Modifier {
    if (!enabled || Build.VERSION.SDK_INT < PRISM_MIN_SDK) return this
    val shader = remember { createPrismShader() } ?: return this
    return this.drawWithContent {
        drawContent()
        val p = progress()
        if (p > 0f && p < 1f) {
            val o = origin()
            val p1 = primary.convert(ColorSpaces.Srgb)
            val a1 = accent.convert(ColorSpaces.Srgb)
            val rise = if (fadeInEnd > 0f) (p / fadeInEnd).coerceIn(0f, 1f) else 1f
            val fade = ((1f - p) / (1f - FADE_START)).coerceIn(0f, 1f) * rise * rise
            shader.setFloatUniform("uSize", size.width, size.height)
            shader.setFloatUniform("uOrigin", o.x, o.y)
            shader.setFloatUniform("uProgress", p)
            shader.setFloatUniform("uColorPrimary", p1.red, p1.green, p1.blue, p1.alpha)
            shader.setFloatUniform("uColorAccent", a1.red, a1.green, a1.blue, a1.alpha)
            shader.setFloatUniform("uIntensity", fade)
            drawRect(brush = ShaderBrush(shader))
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createPrismShader(): RuntimeShader? =
    runCatching { RuntimeShader(PRISM_SHADER_SOURCE) }
        .onFailure { Log.w(TAG, "Prism shader failed to compile, overlay disabled: ${it.message}") }
        .getOrNull()
