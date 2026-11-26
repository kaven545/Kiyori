// Kiyori Built-in Super-Resolution Shader Suite (MIT License)
// Robust Contrast Adaptive Sharpening (FSR RCAS-inspired, anti-ringing + film-grain safe).

//!DESC Kiyori-FSR-RCAS-Sharpen
//!HOOK POSTKERNEL
//!BIND HOOKED

float rcasLuma(vec3 c) {
    return c.g * 0.5 + (c.r + c.b) * 0.25;
}

vec4 hook() {
    vec4 center = HOOKED_tex(HOOKED_pos);
    vec3 e = center.rgb;
    vec3 b = HOOKED_texOff(vec2( 0.0, -1.0)).rgb;
    vec3 d = HOOKED_texOff(vec2(-1.0,  0.0)).rgb;
    vec3 f = HOOKED_texOff(vec2( 1.0,  0.0)).rgb;
    vec3 h = HOOKED_texOff(vec2( 0.0,  1.0)).rgb;

    float bL = rcasLuma(b);
    float dL = rcasLuma(d);
    float eL = rcasLuma(e);
    float fL = rcasLuma(f);
    float hL = rcasLuma(h);

    // Noise detection attenuates sharpening in noisy/grainy flat regions.
    float nz = 0.25 * (bL + dL + fL + hL) - eL;
    float rangeL = max(max(max(bL, dL), max(fL, hL)), eL) - min(min(min(bL, dL), min(fL, hL)), eL);
    nz = clamp(abs(nz) / max(rangeL, 1e-4), 0.0, 1.0);
    nz = -0.5 * nz + 1.0;

    // Ringing-free adaptive lobe calculation per channel envelope (negative denominator clamped away from 0).
    vec3 mn4 = min(min(b, d), min(f, h));
    vec3 mx4 = max(max(b, d), max(f, h));
    vec3 hitMin = mn4 / max(4.0 * mx4, vec3(1e-4));
    vec3 hitMax = (1.0 - mx4) / min(4.0 * mn4 - 4.0, vec3(-1e-4));
    vec3 lobeRGB = max(-hitMin, hitMax);
    float lobe = max(-0.1875, min(max(lobeRGB.r, max(lobeRGB.g, lobeRGB.b)), 0.0));

    // Conservative 0.72 sharpness factor gives crisp natural detail without oversharpening halos.
    float w = lobe * 0.72 * nz;
    vec3 result = (w * (b + d + f + h) + e) / (4.0 * w + 1.0);
    return vec4(clamp(result, vec3(0.0), vec3(1.0)), center.a);
}
