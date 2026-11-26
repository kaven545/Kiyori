// Kiyori Built-in Super-Resolution Shader Suite (MIT License)
// SSim-Inspired Structural Detail Reconstruction (Cinema-Safe, Zero Plastic Skin).
// Enhances micro-structure proportionally to local signal-to-noise ratio while clamping to 3x3 extrema.

//!DESC Kiyori-SSim-Cinema-SuperRes
//!HOOK POSTKERNEL
//!BIND HOOKED

float ssimLuma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec4 hook() {
    vec4 center = HOOKED_tex(HOOKED_pos);
    vec3 c = center.rgb;

    vec3 n  = HOOKED_texOff(vec2( 0.0, -1.0)).rgb;
    vec3 s  = HOOKED_texOff(vec2( 0.0,  1.0)).rgb;
    vec3 w  = HOOKED_texOff(vec2(-1.0,  0.0)).rgb;
    vec3 e  = HOOKED_texOff(vec2( 1.0,  0.0)).rgb;
    vec3 nw = HOOKED_texOff(vec2(-1.0, -1.0)).rgb;
    vec3 ne = HOOKED_texOff(vec2( 1.0, -1.0)).rgb;
    vec3 sw = HOOKED_texOff(vec2(-1.0,  1.0)).rgb;
    vec3 se = HOOKED_texOff(vec2( 1.0,  1.0)).rgb;

    // Gaussian 3x3 local mean (1-2-1 separable kernel).
    vec3 mean = (c * 4.0 + (n + s + w + e) * 2.0 + (nw + ne + sw + se)) * (1.0 / 16.0);

    // Local luma variance estimates true structural energy vs flat sensor/compression noise.
    float yM = ssimLuma(mean);
    float d0 = ssimLuma(c)  - yM;
    float d1 = ssimLuma(n)  - yM;
    float d2 = ssimLuma(s)  - yM;
    float d3 = ssimLuma(w)  - yM;
    float d4 = ssimLuma(e)  - yM;
    float d5 = ssimLuma(nw) - yM;
    float d6 = ssimLuma(ne) - yM;
    float d7 = ssimLuma(sw) - yM;
    float d8 = ssimLuma(se) - yM;

    float varY = (d0 * d0 * 4.0 + (d1 * d1 + d2 * d2 + d3 * d3 + d4 * d4) * 2.0 +
                  (d5 * d5 + d6 * d6 + d7 * d7 + d8 * d8)) * (1.0 / 16.0);

    // Wiener-like SNR gain: near zero in flat/noisy shadows, rises cleanly on real texture & edges,
    // and gently tapers on extreme step edges to avoid ringing.
    const float noiseFloor = 0.00045;
    float snrGain = varY / (varY + noiseFloor);
    float edgeTaper = 1.0 / (1.0 + varY * 22.0);
    float boost = 0.55 * snrGain * (0.45 + 0.55 * edgeTaper);

    // Apply structural correction strictly in luma space to preserve authentic cinema skin tones & hues.
    float yCorr = clamp((ssimLuma(c) - yM) * boost, -0.08, 0.08);
    vec3 enhanced = c + vec3(yCorr);

    vec3 minNb = min(c, min(min(n, s), min(w, e)));
    vec3 maxNb = max(c, max(max(n, s), max(w, e)));
    vec3 softMin = mix(minNb, min(minNb, min(min(nw, ne), min(sw, se))), 0.35);
    vec3 softMax = mix(maxNb, max(maxNb, max(max(nw, ne), max(sw, se))), 0.35);

    return vec4(clamp(enhanced, softMin, softMax), center.a);
}
