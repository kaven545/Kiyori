// Kiyori Built-in Super-Resolution Shader Suite (MIT License)
// Luma-Guided Joint Bilateral Chroma Upscaler for 4:2:0 video.
// Eliminates color bleeding and jagged red/blue chroma edges on anime lineart and movies.

//!DESC Kiyori-Chroma-Guided-Edge-Upscaler
//!HOOK CHROMA
//!BIND CHROMA
//!BIND LUMA
//!WIDTH LUMA.w
//!HEIGHT LUMA.h
//!WHEN CHROMA.w LUMA.w <

vec4 hook() {
    float centerLuma = LUMA_tex(LUMA_pos).x;
    vec2 chromaCenter = CHROMA_tex(CHROMA_pos).xy;

    // Sigma tuned for crisp chroma-luma edge alignment without introducing noise.
    const float invTwoSigmaSq = 1.0 / (2.0 * 0.045 * 0.045);

    vec2 sumChroma = chromaCenter * 0.35;
    float sumWeight = 0.35;

    for (int dy = -1; dy <= 1; ++dy) {
        for (int dx = -1; dx <= 1; ++dx) {
            vec2 stepUv = vec2(float(dx), float(dy)) * CHROMA_pt;
            vec2 c = CHROMA_tex(CHROMA_pos + stepUv).xy;
            float y = LUMA_tex(LUMA_pos + stepUv).x;
            float dyLuma = y - centerLuma;
            float spatialW = (dx == 0 && dy == 0) ? 1.0 : ((dx == 0 || dy == 0) ? 0.65 : 0.40);
            float rangeW = exp(-(dyLuma * dyLuma) * invTwoSigmaSq);
            float w = spatialW * rangeW;
            sumChroma += c * w;
            sumWeight += w;
        }
    }

    return vec4(sumChroma / max(sumWeight, 1e-5), 0.0, 1.0);
}
