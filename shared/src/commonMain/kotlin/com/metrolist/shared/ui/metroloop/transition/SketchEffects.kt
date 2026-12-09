// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.transition

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.RenderEffect

/** Lowest Android API level with `RuntimeShader` (AGSL). */
internal const val SKETCH_SHADER_MIN_SDK = 33

/** Which renderer draws a Sketch Wave session. */
internal enum class SketchRenderer { SHADER, COMPAT, NONE }

/**
 * Pure renderer choice, testable on the JVM.
 *
 * - Motion off: [SketchRenderer.NONE].
 * - API 33+, shader compiled and GPU rendering: [SketchRenderer.SHADER].
 * - Anything else (old API, compile failure, software rendering, no shader on this platform):
 *   [SketchRenderer.COMPAT].
 *
 * Platforms without an AGSL effect pass `shaderCompiled = false` (see [rememberSketchWaveEffect] returning null).
 */
internal fun selectSketchRenderer(
    sdkInt: Int,
    shaderCompiled: Boolean,
    motionEnabled: Boolean,
    softwareRendering: Boolean,
): SketchRenderer =
    when {
        !motionEnabled -> SketchRenderer.NONE
        sdkInt >= SKETCH_SHADER_MIN_SDK && shaderCompiled && !softwareRendering -> SketchRenderer.SHADER
        else -> SketchRenderer.COMPAT
    }

/**
 * Plain inputs for one shader frame. The caller maps its own timeline frame onto these.
 *
 * @param mode 0 lens to pencil, 1 pencil out, 2 pencil in, 3 pencil to color bloom.
 * @param progress progress inside the current mode, 0..1.
 * @param band wave front width.
 * @param glow crest glow strength.
 * @param zoom artwork scale for this frame. The shader does not read it; the caller applies it in `graphicsLayer`.
 * @param direction +1 sweeps left to right, -1 right to left.
 */
internal data class SketchWaveParams(
    val mode: Int,
    val progress: Float,
    val band: Float,
    val glow: Float,
    val zoom: Float = 1f,
    val direction: Int = 1,
)

/** A compiled Sketch Wave shader that can produce a [RenderEffect] for the artwork layer. */
internal interface SketchWaveEffect {
    fun renderEffect(
        params: SketchWaveParams,
        widthPx: Float,
        heightPx: Float,
    ): RenderEffect
}

/**
 * Returns the compiled effect, or null when this platform or device has none. Android requires API 33+ and a
 * shader that compiles; skiko targets return null for now.
 */
@Composable
internal expect fun rememberSketchWaveEffect(): SketchWaveEffect?
