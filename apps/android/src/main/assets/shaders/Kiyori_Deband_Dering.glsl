// Kiyori Built-in Super-Resolution Shader Suite (MIT License)
// Edge-Preserving Debanding & Anti-Ringing Pre-Filter.
// Smooths 8-bit sky gradients, dark shadow banding, and compression mosquito noise
// while preserving crisp anime lineart and fine real-world edges.

//!DESC Kiyori-Edge-Preserving-Deband-Dering
//!HOOK MAIN
//!BIND HOOKED

float kiyoriLuma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec4 hook() {
    vec4 center = HOOKED_tex(HOOKED_pos);
    vec3 c0 = center.rgb;
    float y0 = kiyoriLuma(c0);

    // 4 symmetric directional pairs at radius 1 + 4 wider pairs at radius 2.5 for smooth banding gradients.
    vec2 dirs[4] = vec2[4](
        vec2(1.0, 0.0),
        vec2(0.0, 1.0),
        vec2(1.0, 1.0),
        vec2(1.0, -1.0)
    );

    vec3 accum = c0 * 2.0;
    float wSum = 2.0;

    // Tight threshold protects real edges and thin lines; smooths low-amplitude quantization steps.
    const float bandThreshold = 0.028;

    for (int i = 0; i < 4; ++i) {
        vec3 a1 = HOOKED_texOff(dirs[i]).rgb;
        vec3 b1 = HOOKED_texOff(-dirs[i]).rgb;
        float dA1 = max(abs(kiyoriLuma(a1) - y0), length(a1 - c0) * 0.65);
        float dB1 = max(abs(kiyoriLuma(b1) - y0), length(b1 - c0) * 0.65);
        float wA1 = 1.0 - smoothstep(0.006, bandThreshold, dA1);
        float wB1 = 1.0 - smoothstep(0.006, bandThreshold, dB1);
        // Symmetric pair gating prevents blurring across one-sided edges.
        float pairW1 = min(wA1, wB1);
        accum += (a1 + b1) * (0.5 * pairW1);
        wSum += pairW1;

        vec2 wide = dirs[i] * 2.25;
        vec3 a2 = HOOKED_texOff(wide).rgb;
        vec3 b2 = HOOKED_texOff(-wide).rgb;
        float dA2 = max(abs(kiyoriLuma(a2) - y0), length(a2 - c0) * 0.65);
        float dB2 = max(abs(kiyoriLuma(b2) - y0), length(b2 - c0) * 0.65);
        float wA2 = 1.0 - smoothstep(0.004, bandThreshold * 0.82, dA2);
        float wB2 = 1.0 - smoothstep(0.004, bandThreshold * 0.82, dB2);
        float pairW2 = min(wA2, wB2) * 0.65;
        accum += (a2 + b2) * (0.5 * pairW2);
        wSum += pairW2;
    }

    vec3 filtered = accum / wSum;
    return vec4(filtered, center.a);
}
