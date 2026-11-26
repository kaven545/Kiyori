// Kiyori Built-in Super-Resolution Shader Suite (MIT License)
// Lightweight Contrast Adaptive Sharpening (CAS) finishing pass.
// Preserves original art direction with crisp micro-contrast and strict anti-ringing.

//!DESC Kiyori-CAS-Detail
//!HOOK POSTKERNEL
//!BIND HOOKED

vec4 hook() {
    vec4 center = HOOKED_tex(HOOKED_pos);
    vec3 e = center.rgb;
    vec3 b = HOOKED_texOff(vec2( 0.0, -1.0)).rgb;
    vec3 d = HOOKED_texOff(vec2(-1.0,  0.0)).rgb;
    vec3 f = HOOKED_texOff(vec2( 1.0,  0.0)).rgb;
    vec3 h = HOOKED_texOff(vec2( 0.0,  1.0)).rgb;

    // Local 5-tap min/max envelope.
    vec3 minRGB = min(e, min(min(b, d), min(f, h)));
    vec3 maxRGB = max(e, max(max(b, d), max(f, h)));

    // Contrast-adaptive weight: stronger on soft details, gentler on already-razor-sharp edges.
    vec3 rcpMax = 1.0 / max(maxRGB, vec3(1e-4));
    vec3 amp = clamp(min(minRGB, 1.0 - maxRGB) * rcpMax, vec3(0.0), vec3(1.0));
    amp = sqrt(amp);

    // Conservative peak (-0.125) keeps lines clean and zero-halo on both anime and 4K footage.
    const float peak = -0.125;
    vec3 w = amp * peak;
    vec3 rcpWeight = 1.0 / (1.0 + 4.0 * w);
    vec3 result = clamp((e + (b + d + f + h) * w) * rcpWeight, minRGB, maxRGB);

    return vec4(result, center.a);
}
