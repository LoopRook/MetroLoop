// MetroLoop (Metrolist fork), GPL-3.0.
// Ported from the AGSL in Obsidian Music v3.5.1 (Varun7009, github.com/Varun7009; published under an
// Apache-2.0 label), recovered by decompiling the APK (shader03): the equations, constants and
// statement order follow the original; identifiers were renamed and the code was split into helpers
// and adapted for MetroLoop. See docs/metroloop/NOTICE.md for the licence status.
package com.metrolist.shared.ui.metroloop.morph

/**
 * AGSL source for the expand/collapse prism overlay. It is drawn as a full-size [androidx.compose.ui.graphics.ShaderBrush].
 *
 * Uniforms: `uSize` (px), `uOrigin` (0..1 in the overlay), `uProgress` (0..1), `uColorPrimary` and
 * `uColorAccent` (RGB, half4), `uIntensity` (overall strength).
 * Output is premultiplied.
 */
internal val PRISM_SHADER_SOURCE: String =
    """
    uniform float2 uSize;
    uniform float2 uOrigin;
    uniform float uProgress;
    uniform half4 uColorPrimary;
    uniform half4 uColorAccent;
    uniform float uIntensity;

    half4 main(float2 frag) {
        float2 size = max(uSize, float2(1.0));
        float aspect = size.x / size.y;
        float2 uv = clamp(frag / size, float2(0.0), float2(1.0));
        float p = clamp(uProgress, 0.0, 1.0);

        // Distance and angle from the origin, x stretched so rings stay round.
        float2 d = (uv - uOrigin) * float2(aspect, 1.0);
        float radius = length(d);
        float theta = (abs(d.x) < 1e-4 && abs(d.y) < 1e-4) ? atan(d.y, 1e-4) : atan(d.y, d.x);

        float wobble = sin(theta * 3.0 + p * 6.2) * 0.032
            + cos(uv.y * 8.0 - p * 7.5) * 0.024
            + sin(uv.x * 6.5 + p * 5.0) * 0.018;

        // The front travels from just off the origin to beyond the farthest corner.
        float2 far = float2(max(uOrigin.x, 1.0 - uOrigin.x) * aspect, max(uOrigin.y, 1.0 - uOrigin.y));
        float reach = length(far) + 0.18;
        float offset = (radius + wobble) - mix(0.04, reach, p);

        float wake = 1.0 - smoothstep(-0.24, 0.08, offset);
        float rim = smoothstep(-0.14, 0.0, offset) * (1.0 - smoothstep(0.0, 0.14, offset));
        float echo = smoothstep(-0.34, -0.16, offset) * (1.0 - smoothstep(-0.16, -0.02, offset));

        float tilt = clamp(uv.x * 0.5 + (1.0 - uv.y) * 0.5, 0.0, 1.0);
        half3 tint = mix(uColorPrimary.rgb, uColorAccent.rgb, half(tilt));
        half3 white = half3(0.95, 0.97, 1.0);

        float body = (wake * 0.26 + echo * 0.16) * uIntensity;
        float edge = rim * 0.48 * uIntensity;
        float alpha = clamp(body + edge, 0.0, 0.72);
        half3 rgb = tint * half(body) + mix(tint, white, half(0.65)) * half(edge);
        return half4(clamp(rgb, half3(0.0), half3(alpha)), half(alpha));
    }
    """.trimIndent()
