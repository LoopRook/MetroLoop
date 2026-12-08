// MetroLoop (Metrolist fork), GPL-3.0.
// Live Background design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009). This AGSL was
// written for MetroLoop from the maths recorded in plans/piece1b-spec.md section 4.1 (domain
// p = uv * 2 - 1, three sinusoidal warps of p with amplitudes 0.4 / 0.4 / 0.2 and speeds 0.3 / 0.4 / 0.2,
// four points drifting on 0.3 orbits around the corners at +-0.8, inverse-square weights
// 1 / (d + 0.1)^2, weighted colour average). It is a generic inverse-distance blend and no line, name
// or comment of Obsidian's shader was copied. One deliberate difference: the four drifting points
// are computed once per frame on the CPU (meshShaderPoints) and passed as uniforms, which takes eight
// sin/cos per pixel out of the shader. The warp constants not given by the record were chosen by eye.
package com.metrolist.shared.ui.obsidian.background

/**
 * AGSL source for the Live Background mesh. It is drawn as a full-size [androidx.compose.ui.graphics.ShaderBrush];
 * there is no child shader.
 *
 * Uniforms: `uResolution` (px), `uTime` (seconds of mesh clock), `uPointsA` (x1 y1 x2 y2) and `uPointsB`
 * (x3 y3 x4 y4) in clip space, `uColor1..4` (sRGB, one slot each). Output is opaque.
 */
internal val OBSIDIAN_MESH_SHADER_SOURCE: String =
    """
    uniform float2 uResolution;
    uniform float uTime;
    uniform float4 uPointsA;
    uniform float4 uPointsB;
    uniform float3 uColor1;
    uniform float3 uColor2;
    uniform float3 uColor3;
    uniform float3 uColor4;

    float weightAt(float2 p, float2 point) {
        float d = length(p - point) + 0.1;
        return 1.0 / (d * d);
    }

    half4 main(float2 fragCoord) {
        float2 p = fragCoord / uResolution * 2.0 - 1.0;

        p.x += 0.4 * sin(p.y * 1.6 + uTime * 0.3);
        p.y += 0.4 * cos(p.x * 1.4 + uTime * 0.4);
        p += 0.2 * sin(p.yx * 2.4 + uTime * 0.2);

        float w1 = weightAt(p, uPointsA.xy);
        float w2 = weightAt(p, uPointsA.zw);
        float w3 = weightAt(p, uPointsB.xy);
        float w4 = weightAt(p, uPointsB.zw);

        float3 mixed = (uColor1 * w1 + uColor2 * w2 + uColor3 * w3 + uColor4 * w4) / (w1 + w2 + w3 + w4);
        return half4(half3(mixed), 1.0);
    }
    """.trimIndent()
