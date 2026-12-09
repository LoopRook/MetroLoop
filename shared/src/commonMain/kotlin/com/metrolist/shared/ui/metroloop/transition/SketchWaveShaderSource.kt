// MetroLoop (Metrolist fork), GPL-3.0.
// Ported from the AGSL in Obsidian Music v3.5.1 (Varun7009, github.com/Varun7009; published under an
// Apache-2.0 label), recovered by decompiling the APK (shader04): the equations, constants and
// statement order follow the original; identifiers were renamed and the code was split into helpers
// and adapted for MetroLoop. See docs/metroloop/NOTICE.md for the licence status.
package com.metrolist.shared.ui.metroloop.transition

/**
 * AGSL source for the Sketch Wave artwork effect, applied as a RenderEffect on the artwork layer
 * (child shader name `uArt`).
 *
 * Uniforms: `uSize` (px), `uProgress` (0..1 inside the current stage), `uMode` (0 lens to pencil,
 * 1 pencil out, 2 pencil in, 3 pencil to color bloom), `uDir` (+1 sweeps left to right, -1 the
 * reverse), `uBand` (front width), `uGlow` (crest glow strength).
 */
internal val SKETCH_WAVE_SHADER_SOURCE: String =
    """
    uniform shader uArt;
    uniform float2 uSize;
    uniform float uProgress;
    uniform float uMode;
    uniform float uDir;
    uniform float uBand;
    uniform float uGlow;

    const float PI = 3.14159265;

    float luma(half3 c) {
        return dot(float3(c), float3(0.299, 0.587, 0.114));
    }

    half3 art(float2 p) {
        return uArt.eval(p).rgb;
    }

    // Graphite rendering of the artwork around point p; `centerPx` is the artwork sample at p.
    half4 pencilAt(float2 p, half4 centerPx, float2 frag) {
        const float R1 = 1.4;
        const float R3 = 7.5;
        const float D2 = 2.7;
        const float D3 = 5.3;

        half3 n1 = art(p + float2(0.0, -R1));
        half3 s1 = art(p + float2(0.0, R1));
        half3 w1 = art(p + float2(-R1, 0.0));
        half3 e1 = art(p + float2(R1, 0.0));
        half3 nw2 = art(p + float2(-D2, -D2));
        half3 ne2 = art(p + float2(D2, -D2));
        half3 sw2 = art(p + float2(-D2, D2));
        half3 se2 = art(p + float2(D2, D2));
        half3 n3 = art(p + float2(0.0, -R3));
        half3 s3 = art(p + float2(0.0, R3));
        half3 w3 = art(p + float2(-R3, 0.0));
        half3 e3 = art(p + float2(R3, 0.0));
        half3 nw3 = art(p + float2(-D3, -D3));
        half3 ne3 = art(p + float2(D3, -D3));
        half3 sw3 = art(p + float2(-D3, D3));
        half3 se3 = art(p + float2(D3, D3));

        float l0 = luma(centerPx.rgb);
        float lumSum = l0
            + luma(n1) + luma(s1) + luma(w1) + luma(e1)
            + luma(nw2) + luma(ne2) + luma(sw2) + luma(se2)
            + luma(n3) + luma(s3) + luma(w3) + luma(e3)
            + luma(nw3) + luma(ne3) + luma(sw3) + luma(se3);
        float localMean = lumSum / 17.0;

        // Dodge: how much brighter than its surroundings this pixel is.
        float ratio = clamp(l0 / max(localMean + 0.03, 0.03), 0.0, 1.25) * 0.96;
        float dodge = clamp(ratio * ratio * (1.28 - 0.28 * ratio), 0.0, 1.0);

        // Edge strength, fine ring plus broad rings, strongest channel wins.
        half3 fx = e1 - w1;
        half3 fy = s1 - n1;
        float fine = max(length(float2(fx.r, fy.r)), max(length(float2(fx.g, fy.g)), length(float2(fx.b, fy.b))));
        half3 bx = (ne2 + se2 - nw2 - sw2) * 0.7 + (e3 - w3) * 0.5;
        half3 by = (sw2 + se2 - nw2 - ne2) * 0.7 + (s3 - n3) * 0.5;
        float broad = max(length(float2(bx.r, by.r)), max(length(float2(bx.g, by.g)), length(float2(bx.b, by.b))));
        float stroke = clamp((fine - 0.035) * 1.65 + (broad - 0.09) * 0.95, 0.0, 0.94);

        // Cross hatching in the shadows.
        float shade = 1.0 - smoothstep(0.06, 0.54, l0);
        float deep = 1.0 - smoothstep(0.02, 0.28, l0);
        float h1 = 0.5 + 0.5 * sin((frag.x + frag.y) * 0.88 + sin(frag.x * 0.055) * 1.15);
        float h2 = 0.5 + 0.5 * sin((frag.x - frag.y) * 0.96 + cos(frag.y * 0.055) * 1.15);
        float hatch = shade * (1.0 - smoothstep(0.18, 0.68, h1)) * 0.28
            + deep * (1.0 - smoothstep(0.22, 0.72, h2)) * 0.25;

        float graphite = clamp(1.0 - dodge * (1.0 - stroke) + hatch, 0.0, 0.95);
        float value = clamp(1.0 - graphite, 0.04, 0.98);
        float grain = sin(frag.x * 1.37 + frag.y * 0.91) * cos(frag.x * 0.53 - frag.y * 1.61) * 0.020;
        half3 paper = clamp(half3(0.958, 0.953, 0.934) + half3(half(grain)), half3(0.0), half3(1.0));
        half3 lead = half3(0.092, 0.102, 0.132);
        return half4(mix(lead, paper, half(value)) * centerPx.a, centerPx.a);
    }

    half4 main(float2 frag) {
        float u = clamp(frag.x / max(uSize.x, 1.0), 0.0, 1.0);
        float v = clamp(frag.y / max(uSize.y, 1.0), 0.0, 1.0);
        float along = (uDir > 0.0) ? u : 1.0 - u;
        float band = max(uBand, 0.04);

        // Frontier position: slanted, bowed, and rippled.
        float vc = v - 0.5;
        float ripple = sin(v * 7.2 + uProgress * 6.0) * 0.030
            + sin(v * 17.0 - uProgress * 8.5) * 0.012
            + cos(along * 9.0 + v * 11.0) * 0.012;
        float front = clamp(along + vc * 0.16 + vc * vc * 0.44 + ripple, 0.0, 1.24);
        float wave = smoothstep(0.0, 1.0, (uProgress * (1.28 + band) - front) / band);
        float crest = clamp(sin(wave * PI), 0.0, 1.0);

        // Lens refraction and RGB split, only on the crest and only for modes 0 to 2.
        float lens = (uMode < 2.5) ? crest * crest : 0.0;
        float2 bend = float2(-uDir * lens * 13.0, cos(v * 12.0 + uProgress * 6.0) * lens * 5.5);
        float2 p = frag + bend;

        half4 centerPx = uArt.eval(p);
        half4 rawPx = uArt.eval(frag);
        float split = lens * 4.2;
        half rr = uArt.eval(p + float2(uDir * split, 0.0)).r;
        half bb = uArt.eval(p - float2(uDir * split, 0.0)).b;
        half4 lensPx = half4(
            mix(centerPx.r, rr, half(lens * 0.65)),
            centerPx.g,
            mix(centerPx.b, bb, half(lens * 0.65)),
            centerPx.a);

        half4 pencil = pencilAt(p, centerPx, frag);

        if (uMode > 2.5) {
            // Watercolor bloom: color spreads from a corner-biased origin, dark areas last.
            float t = clamp(uProgress, 0.0, 1.0);
            float ox = (uDir > 0.0) ? 0.20 : 0.80;
            float dist = length(float2(u - ox, (v - 0.46) * 0.86));
            float tone = clamp(dot(pencil.rgb, half3(0.299, 0.587, 0.114)), 0.0, 1.0);
            float jitter = sin(u * 19.0 + cos(v * 17.0) * 1.5) * 0.026;
            float gate = clamp(dist * 0.55 + tone * 0.24 + jitter, 0.0, 0.86);
            float start = gate * (1.0 - t);
            float amount = clamp(smoothstep(start, start + 0.28, t) * 0.74 + smoothstep(0.0, 1.0, t) * 0.26, 0.0, 1.0);
            float edge = sin(amount * PI);
            float sheen = edge * edge * edge * 0.20 * (1.0 - smoothstep(0.84, 1.0, t));
            half4 blended = mix(pencil, rawPx, half(amount));
            blended.rgb = clamp(blended.rgb + half3(1.0, 0.96, 0.90) * half(sheen * rawPx.a), half3(0.0), half3(rawPx.a));
            return blended;
        }

        half4 src = lensPx;
        half4 dst = pencil;
        if (uMode > 0.5 && uMode < 1.5) {
            src = pencil;
            dst = half4(0.0);
        } else if (uMode >= 1.5) {
            src = half4(0.0);
            dst = pencil;
        }
        half4 outPx = mix(src, dst, half(wave));
        float a = outPx.a;

        // Warm core and cool trail glow along the crest, scaled by how opaque the pixel is.
        float seen = smoothstep(0.03, 0.38, a);
        float core = crest * crest * crest * uGlow * seen;
        float trail = crest * crest * uGlow * 0.50 * seen;
        half3 glow = half3(1.0, 0.98, 0.94) * half(core * a) + half3(0.72, 0.90, 1.0) * half(trail * a * 0.45);
        outPx.rgb = clamp(outPx.rgb + glow, half3(0.0), half3(a));
        return outPx;
    }
    """.trimIndent()
