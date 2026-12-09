// MetroLoop (Metrolist fork), GPL-3.0.
// Live Background design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); math after
// Obsidian's FLUID_SHADER (shader01): domain p = uv * 2 - 1, three sinusoidal warps of p (amplitudes 0.4 / 0.4 /
// 0.2, time speeds 0.3 / 0.4 / 0.2, spatial frequencies 2.0 / 2.5 / 1.5, the third warp being x only and a
// cosine), four points drifting on 0.3 paths around the corners at +-0.8, inverse-square weights
// 1 / (d + 0.1)^2 and a weighted colour average. It is a generic inverse-distance blend, but the three warp lines
// reproduce Obsidian's expressions with the same constants, so credit is owed for them; the rest of the AGSL is
// written for MetroLoop. Obsidian is published under Apache-2.0. One deliberate difference: the four drifting
// points are computed once per frame on the CPU (meshShaderPoints) and passed as uniforms, which takes eight
// sin/cos per pixel out of the shader and does not change the picture.
package com.metrolist.shared.ui.metroloop.background

/**
 * AGSL source for the Live Background mesh. It is drawn as a full-size [androidx.compose.ui.graphics.ShaderBrush];
 * there is no child shader.
 *
 * Uniforms: `uResolution` (px), `uTime` (seconds of mesh clock), `uPointsA` (x1 y1 x2 y2) and `uPointsB`
 * (x3 y3 x4 y4) in clip space, `uColor1..4` (colour uniforms, so the framework converts them to the working
 * colour space). Output is opaque.
 */
internal val METROLOOP_MESH_SHADER_SOURCE: String =
    """
    uniform float2 uResolution;
    uniform float uTime;
    uniform float4 uPointsA;
    uniform float4 uPointsB;
    layout(color) uniform half4 uColor1;
    layout(color) uniform half4 uColor2;
    layout(color) uniform half4 uColor3;
    layout(color) uniform half4 uColor4;

    float weightAt(float2 p, float2 point) {
        float d = length(p - point) + 0.1;
        return 1.0 / (d * d);
    }

    half4 main(float2 fragCoord) {
        float2 p = fragCoord / uResolution * 2.0 - 1.0;

        p.x += sin(uTime * 0.3 + p.y * 2.0) * 0.4;
        p.y += cos(uTime * 0.4 + p.x * 2.5) * 0.4;
        p.x += cos(uTime * 0.2 + p.y * 1.5) * 0.2;

        float w1 = weightAt(p, uPointsA.xy);
        float w2 = weightAt(p, uPointsA.zw);
        float w3 = weightAt(p, uPointsB.xy);
        float w4 = weightAt(p, uPointsB.zw);

        float3 mixed = (float3(uColor1.rgb) * w1 + float3(uColor2.rgb) * w2 + float3(uColor3.rgb) * w3 + float3(uColor4.rgb) * w4) /
            (w1 + w2 + w3 + w4);
        return half4(half3(mixed), 1.0);
    }
    """.trimIndent()
