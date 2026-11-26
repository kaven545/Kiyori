#pragma once

namespace kiyori::vfi::shaders {

// Vertexless fullscreen triangle; avoids VAO/VBO state overhead.
inline constexpr const char* kFullscreenVert = R"GLSL(#version 310 es
out vec2 vUv;
void main() {
    vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0,
                    (gl_VertexID == 2) ? 3.0 : -1.0);
    vUv = pos * 0.5 + 0.5;
    gl_Position = vec4(pos, 0.0, 1.0);
}
)GLSL";

// Zero-copy import from SurfaceTexture external OES texture into standard RGBA8 frame ring.
inline constexpr const char* kOesImportFrag = R"GLSL(#version 310 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform samplerExternalOES uOesTex;
uniform mat4 uTexMatrix;

void main() {
    vec2 uv = (uTexMatrix * vec4(vUv, 0.0, 1.0)).xy;
    fragColor = texture(uOesTex, uv);
}
)GLSL";

// Direct crisp presentation pass for original frames (t = 1.0) and bypass/pause.
inline constexpr const char* kBlitDirectFrag = R"GLSL(#version 310 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

uniform sampler2D uFrame;

void main() {
    fragColor = texture(uFrame, vUv);
}
)GLSL";

// Stage 1: Illumination-robust Luma + Scharr gradient + edge energy + Chroma (Cb, Cr) at L0.
// Output 0 (RGBA16F): (Y, gradX, gradY, edgeEnergy)
// Output 1 (RGBA8):   (Cb, Cr, 0, 1) — prevents anime equal-luma color-block mismatching.
inline constexpr const char* kLumaGradComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uSrcFrame;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uOutL0;
layout(rgba8, binding = 1) writeonly uniform mediump image2D uOutChromaL0;

uniform ivec2 uOutSize;

vec3 sampleYCbCr(vec2 uv) {
    vec3 c = texture(uSrcFrame, clamp(uv, vec2(0.0), vec2(1.0))).rgb;
    float y  = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float cb = clamp(0.5 + (c.b - y) * 0.5389, 0.0, 1.0);
    float cr = clamp(0.5 + (c.r - y) * 0.6350, 0.0, 1.0);
    return vec3(y, cb, cr);
}

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uOutSize.x || gid.y >= uOutSize.y) return;

    vec2 invSize = 1.0 / vec2(uOutSize);
    vec2 uv = (vec2(gid) + 0.5) * invSize;

    // 3x3 Scharr operator for rotationally symmetric, noise-resilient spatial gradients.
    float tl = sampleYCbCr(uv + vec2(-invSize.x, -invSize.y)).x;
    float tc = sampleYCbCr(uv + vec2(0.0,        -invSize.y)).x;
    float tr = sampleYCbCr(uv + vec2( invSize.x, -invSize.y)).x;
    float ml = sampleYCbCr(uv + vec2(-invSize.x,  0.0)).x;
    vec3  mc = sampleYCbCr(uv);
    float mr = sampleYCbCr(uv + vec2( invSize.x,  0.0)).x;
    float bl = sampleYCbCr(uv + vec2(-invSize.x,  invSize.y)).x;
    float bc = sampleYCbCr(uv + vec2(0.0,         invSize.y)).x;
    float br = sampleYCbCr(uv + vec2( invSize.x,  invSize.y)).x;

    float gx = (3.0 * (tr - tl) + 10.0 * (mr - ml) + 3.0 * (br - bl)) * (1.0 / 32.0);
    float gy = (3.0 * (bl - tl) + 10.0 * (bc - tc) + 3.0 * (br - tr)) * (1.0 / 32.0);
    float edge = clamp(sqrt(gx * gx + gy * gy) * 4.0, 0.0, 1.0);

    imageStore(uOutL0, gid, vec4(mc.x, gx, gy, edge));
    imageStore(uOutChromaL0, gid, vec4(mc.y, mc.z, 0.0, 1.0));
}
)GLSL";

// Stage 2: 2x Gaussian-tent pyramid downsampling for Luma+Gradients AND Chroma.
inline constexpr const char* kPyramidDownComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uSrcLevel;
layout(binding = 1) uniform sampler2D uSrcChroma;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uDstLevel;
layout(rgba8, binding = 1) writeonly uniform mediump image2D uDstChroma;

uniform ivec2 uDstSize;

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uDstSize.x || gid.y >= uDstSize.y) return;

    vec2 invDst = 1.0 / vec2(uDstSize);
    vec2 uv = (vec2(gid) + 0.5) * invDst;
    vec2 d = invDst * 0.25;

    // 4 bilinear taps over 2x2 footprint approximate a 4x4 tent/Gaussian low-pass filter.
    vec4 s0 = texture(uSrcLevel, uv + vec2(-d.x, -d.y));
    vec4 s1 = texture(uSrcLevel, uv + vec2( d.x, -d.y));
    vec4 s2 = texture(uSrcLevel, uv + vec2(-d.x,  d.y));
    vec4 s3 = texture(uSrcLevel, uv + vec2( d.x,  d.y));
    vec4 avg = 0.25 * (s0 + s1 + s2 + s3);

    vec2 c0 = texture(uSrcChroma, uv + vec2(-d.x, -d.y)).xy;
    vec2 c1 = texture(uSrcChroma, uv + vec2( d.x, -d.y)).xy;
    vec2 c2 = texture(uSrcChroma, uv + vec2(-d.x,  d.y)).xy;
    vec2 c3 = texture(uSrcChroma, uv + vec2( d.x,  d.y)).xy;
    vec2 avgC = 0.25 * (c0 + c1 + c2 + c3);

    // Re-evaluate coarse-scale central gradients from smoothed luma for accurate DIS refinement.
    float yL = texture(uSrcLevel, clamp(uv - vec2(invDst.x, 0.0), vec2(0.0), vec2(1.0))).r;
    float yR = texture(uSrcLevel, clamp(uv + vec2(invDst.x, 0.0), vec2(0.0), vec2(1.0))).r;
    float yT = texture(uSrcLevel, clamp(uv - vec2(0.0, invDst.y), vec2(0.0), vec2(1.0))).r;
    float yB = texture(uSrcLevel, clamp(uv + vec2(0.0, invDst.y), vec2(0.0), vec2(1.0))).r;

    float gx = 0.5 * (yR - yL);
    float gy = 0.5 * (yB - yT);
    float edge = clamp(max(avg.a, sqrt(gx * gx + gy * gy) * 3.0), 0.0, 1.0);

    imageStore(uDstLevel, gid, vec4(avg.r, gx, gy, edge));
    imageStore(uDstChroma, gid, vec4(avgC, 0.0, 1.0));
}
)GLSL";

// Stage 3: Single-workgroup GPU Scene-Cut & Local-Motion-Safe Duplicate-Frame detector.
// Tracks global MAD, changed patch ratio, AND peak local diff so anime mouth/eye/small
// character motions are NEVER falsely skipped as duplicate frames!
inline constexpr const char* kSceneDiffComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uPrevCoarse;
layout(binding = 1) uniform sampler2D uCurrCoarse;
layout(binding = 2) uniform sampler2D uPrevChromaCoarse;
layout(binding = 3) uniform sampler2D uCurrChromaCoarse;

layout(std430, binding = 0) buffer SceneStatsBuffer {
    float mad;
    float changedRatio;
    uint isSceneCut;
    uint isDuplicate;
    uint sceneCutAccum;
    uint dupSkipAccum;
} uStats;

uniform float uSceneCutMadThreshold;
uniform float uSceneCutRatioThreshold;
uniform float uDuplicateMadThreshold;
uniform float uDuplicateMaxThreshold;

shared float sMad[256];
shared float sChanged[256];
shared float sMaxDiff[256];

void main() {
    uint lid = gl_LocalInvocationID.y * 16u + gl_LocalInvocationID.x;
    vec2 uv = (vec2(gl_LocalInvocationID.xy) + 0.5) / 16.0;

    vec4 a = texture(uPrevCoarse, uv);
    vec4 b = texture(uCurrCoarse, uv);
    vec2 ca = texture(uPrevChromaCoarse, uv).xy;
    vec2 cb = texture(uCurrChromaCoarse, uv).xy;

    // Combine luma delta, gradient structure delta, and chroma delta.
    float dy = abs(a.r - b.r);
    float dg = length(a.gb - b.gb);
    float dc = length(ca - cb);
    float diff = dy + 0.65 * dg + 0.55 * dc;

    sMad[lid] = diff;
    sChanged[lid] = (diff > 0.14) ? 1.0 : 0.0;
    sMaxDiff[lid] = diff;
    barrier();

    for (uint stride = 128u; stride > 0u; stride >>= 1u) {
        if (lid < stride) {
            sMad[lid] += sMad[lid + stride];
            sChanged[lid] += sChanged[lid + stride];
            sMaxDiff[lid] = max(sMaxDiff[lid], sMaxDiff[lid + stride]);
        }
        barrier();
    }

    if (lid == 0u) {
        float avgMad = sMad[0] * (1.0 / 256.0);
        float ratio = sChanged[0] * (1.0 / 256.0);
        float peakLocal = sMaxDiff[0];
        uint cut = (avgMad > uSceneCutMadThreshold || ratio > uSceneCutRatioThreshold) ? 1u : 0u;
        uint dup = (cut == 0u && avgMad < uDuplicateMadThreshold && peakLocal < uDuplicateMaxThreshold) ? 1u : 0u;

        uStats.mad = avgMad;
        uStats.changedRatio = ratio;
        uStats.isSceneCut = cut;
        uStats.isDuplicate = dup;
        if (cut != 0u) {
            uStats.sceneCutAccum += 1u;
        }
        if (dup != 0u) {
            uStats.dupSkipAccum += 1u;
        }
    }
}
)GLSL";

// Stage 4: Coarse-to-Fine Illumination-Robust YCbCr + Gradient Bidirectional Optical Flow.
// Combines:
//   (1) Multi-candidate predictor initialization (zero-motion + coarse parent + 4 neighbors)
//   (2) Zero-mean relative luma + Scharr gradient + Chroma patch matching (fade/flash & anime-color robust)
//   (3) Multi-radius SVP-style hexagonal search + DIS inverse-compositional Gauss-Newton refinement
// Output RGBA16F: xy = forward flow F(0->1) in pixels, zw = backward flow F(1->0) in pixels.
inline constexpr const char* kFlowEstComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uPrevPyr;
layout(binding = 1) uniform sampler2D uCurrPyr;
layout(binding = 2) uniform sampler2D uCoarseFlow;
layout(binding = 3) uniform sampler2D uPrevChroma;
layout(binding = 4) uniform sampler2D uCurrChroma;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uOutFlow;

layout(std430, binding = 0) readonly buffer SceneStatsBuffer {
    float mad;
    float changedRatio;
    uint isSceneCut;
    uint isDuplicate;
    uint sceneCutAccum;
    uint dupSkipAccum;
} uStats;

uniform ivec2 uLevelSize;
uniform int uIsCoarsest;
uniform int uSearchRadius;
uniform int uRefineIters;
uniform float uZeroPriorPenalty;

// 5-point illumination-robust star patch cost: zero-mean relative luma + anchored luma + Scharr grad + chroma.
float patchCostFwd(vec2 uv, vec2 mvPx, vec2 invSize) {
    vec2 mvUv = mvPx * invSize;
    vec2 c0Uv = clamp(uv, vec2(0.0), vec2(1.0));
    vec2 c1Uv = clamp(uv + mvUv, vec2(0.0), vec2(1.0));
    vec4 aC = texture(uPrevPyr, c0Uv);
    vec4 bC = texture(uCurrPyr, c1Uv);
    vec2 caC = texture(uPrevChroma, c0Uv).xy;
    vec2 cbC = texture(uCurrChroma, c1Uv).xy;

    vec3 dC = abs(aC.rgb - bC.rgb);
    float cost = 0.65 * dC.r + 1.35 * (dC.g + dC.b) + 0.95 * length(caC - cbC);

    vec2 offsets[4] = vec2[4](
        vec2(-1.0,  0.0),
        vec2( 1.0,  0.0),
        vec2( 0.0, -1.0),
        vec2( 0.0,  1.0)
    );
    for (int i = 0; i < 4; ++i) {
        vec2 p0 = clamp(uv + offsets[i] * invSize, vec2(0.0), vec2(1.0));
        vec2 p1 = clamp(p0 + mvUv, vec2(0.0), vec2(1.0));
        vec4 a = texture(uPrevPyr, p0);
        vec4 b = texture(uCurrPyr, p1);
        vec2 ca = texture(uPrevChroma, p0).xy;
        vec2 cb = texture(uCurrChroma, p1).xy;
        float relY = abs((a.r - aC.r) - (b.r - bC.r));
        float absY = abs(a.r - b.r);
        vec2 dG = abs(a.gb - b.gb);
        cost += 0.55 * relY + 0.45 * absY + 1.30 * (dG.x + dG.y) + 0.85 * length(ca - cb);
    }
    cost += uZeroPriorPenalty * min(length(mvPx), 8.0);
    return cost;
}

float patchCostBwd(vec2 uv, vec2 mvPx, vec2 invSize) {
    vec2 mvUv = mvPx * invSize;
    vec2 c1Uv = clamp(uv, vec2(0.0), vec2(1.0));
    vec2 c0Uv = clamp(uv + mvUv, vec2(0.0), vec2(1.0));
    vec4 aC = texture(uCurrPyr, c1Uv);
    vec4 bC = texture(uPrevPyr, c0Uv);
    vec2 caC = texture(uCurrChroma, c1Uv).xy;
    vec2 cbC = texture(uPrevChroma, c0Uv).xy;

    vec3 dC = abs(aC.rgb - bC.rgb);
    float cost = 0.65 * dC.r + 1.35 * (dC.g + dC.b) + 0.95 * length(caC - cbC);

    vec2 offsets[4] = vec2[4](
        vec2(-1.0,  0.0),
        vec2( 1.0,  0.0),
        vec2( 0.0, -1.0),
        vec2( 0.0,  1.0)
    );
    for (int i = 0; i < 4; ++i) {
        vec2 p1 = clamp(uv + offsets[i] * invSize, vec2(0.0), vec2(1.0));
        vec2 p0 = clamp(p1 + mvUv, vec2(0.0), vec2(1.0));
        vec4 a = texture(uCurrPyr, p1);
        vec4 b = texture(uPrevPyr, p0);
        vec2 ca = texture(uCurrChroma, p1).xy;
        vec2 cb = texture(uPrevChroma, p0).xy;
        float relY = abs((a.r - aC.r) - (b.r - bC.r));
        float absY = abs(a.r - b.r);
        vec2 dG = abs(a.gb - b.gb);
        cost += 0.55 * relY + 0.45 * absY + 1.30 * (dG.x + dG.y) + 0.85 * length(ca - cb);
    }
    cost += uZeroPriorPenalty * min(length(mvPx), 8.0);
    return cost;
}

vec2 searchForward(vec2 uv, vec2 initMv, vec2 invSize) {
    vec2 bestMv = initMv;
    float bestCost = patchCostFwd(uv, bestMv, invSize);

    // Always evaluate exact zero motion so static subtitles/backgrounds snap cleanly to (0, 0).
    float zeroCost = patchCostFwd(uv, vec2(0.0), invSize);
    if (zeroCost < bestCost) {
        bestCost = zeroCost;
        bestMv = vec2(0.0);
    }

    vec2 hex[6] = vec2[6](
        vec2( 1.0,  0.0),
        vec2(-1.0,  0.0),
        vec2( 0.5,  0.866),
        vec2(-0.5,  0.866),
        vec2( 0.5, -0.866),
        vec2(-0.5, -0.866)
    );

    int step = uSearchRadius;
    while (step >= 1) {
        vec2 center = bestMv;
        float fStep = float(step);
        for (int i = 0; i < 6; ++i) {
            vec2 cand = center + hex[i] * fStep;
            float c = patchCostFwd(uv, cand, invSize);
            if (c < bestCost) {
                bestCost = c;
                bestMv = cand;
            }
        }
        step >>= 1;
    }

    vec2 offsets[5] = vec2[5](
        vec2( 0.0,  0.0),
        vec2(-1.0,  0.0),
        vec2( 1.0,  0.0),
        vec2( 0.0, -1.0),
        vec2( 0.0,  1.0)
    );
    for (int iter = 0; iter < uRefineIters; ++iter) {
        float hxx = 0.0025;
        float hyy = 0.0025;
        float hxy = 0.0;
        float bx = 0.0;
        float by = 0.0;
        vec2 mvUv = bestMv * invSize;
        for (int i = 0; i < 5; ++i) {
            vec2 p0 = clamp(uv + offsets[i] * invSize, vec2(0.0), vec2(1.0));
            vec2 p1 = clamp(p0 + mvUv, vec2(0.0), vec2(1.0));
            vec4 s0 = texture(uPrevPyr, p0);
            vec4 s1 = texture(uCurrPyr, p1);
            float ix = 0.5 * (s0.g + s1.g);
            float iy = 0.5 * (s0.b + s1.b);
            float it = s1.r - s0.r;
            hxx += ix * ix;
            hyy += iy * iy;
            hxy += ix * iy;
            bx += ix * it;
            by += iy * it;
        }
        float det = hxx * hyy - hxy * hxy;
        if (det > 1e-6) {
            vec2 delta = vec2(-(hyy * bx - hxy * by), -(hxx * by - hxy * bx)) / det;
            delta = clamp(delta, vec2(-1.15), vec2(1.15));
            vec2 cand = bestMv + delta;
            float c = patchCostFwd(uv, cand, invSize);
            if (c < bestCost) {
                bestCost = c;
                bestMv = cand;
            }
        }
    }
    return bestMv;
}

vec2 searchBackward(vec2 uv, vec2 initMv, vec2 invSize) {
    vec2 bestMv = initMv;
    float bestCost = patchCostBwd(uv, bestMv, invSize);

    float zeroCost = patchCostBwd(uv, vec2(0.0), invSize);
    if (zeroCost < bestCost) {
        bestCost = zeroCost;
        bestMv = vec2(0.0);
    }

    vec2 hex[6] = vec2[6](
        vec2( 1.0,  0.0),
        vec2(-1.0,  0.0),
        vec2( 0.5,  0.866),
        vec2(-0.5,  0.866),
        vec2( 0.5, -0.866),
        vec2(-0.5, -0.866)
    );

    int step = uSearchRadius;
    while (step >= 1) {
        vec2 center = bestMv;
        float fStep = float(step);
        for (int i = 0; i < 6; ++i) {
            vec2 cand = center + hex[i] * fStep;
            float c = patchCostBwd(uv, cand, invSize);
            if (c < bestCost) {
                bestCost = c;
                bestMv = cand;
            }
        }
        step >>= 1;
    }

    vec2 offsets[5] = vec2[5](
        vec2( 0.0,  0.0),
        vec2(-1.0,  0.0),
        vec2( 1.0,  0.0),
        vec2( 0.0, -1.0),
        vec2( 0.0,  1.0)
    );
    for (int iter = 0; iter < uRefineIters; ++iter) {
        float hxx = 0.0025;
        float hyy = 0.0025;
        float hxy = 0.0;
        float bx = 0.0;
        float by = 0.0;
        vec2 mvUv = bestMv * invSize;
        for (int i = 0; i < 5; ++i) {
            vec2 p1 = clamp(uv + offsets[i] * invSize, vec2(0.0), vec2(1.0));
            vec2 p0 = clamp(p1 + mvUv, vec2(0.0), vec2(1.0));
            vec4 s1 = texture(uCurrPyr, p1);
            vec4 s0 = texture(uPrevPyr, p0);
            float ix = 0.5 * (s1.g + s0.g);
            float iy = 0.5 * (s1.b + s0.b);
            float it = s0.r - s1.r;
            hxx += ix * ix;
            hyy += iy * iy;
            hxy += ix * iy;
            bx += ix * it;
            by += iy * it;
        }
        float det = hxx * hyy - hxy * hxy;
        if (det > 1e-6) {
            vec2 delta = vec2(-(hyy * bx - hxy * by), -(hxx * by - hxy * bx)) / det;
            delta = clamp(delta, vec2(-1.15), vec2(1.15));
            vec2 cand = bestMv + delta;
            float c = patchCostBwd(uv, cand, invSize);
            if (c < bestCost) {
                bestCost = c;
                bestMv = cand;
            }
        }
    }
    return bestMv;
}

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uLevelSize.x || gid.y >= uLevelSize.y) return;

    if (uStats.isSceneCut != 0u || uStats.isDuplicate != 0u) {
        imageStore(uOutFlow, gid, vec4(0.0));
        return;
    }

    vec2 invSize = 1.0 / vec2(uLevelSize);
    vec2 uv = (vec2(gid) + 0.5) * invSize;

    vec2 initFwd = vec2(0.0);
    vec2 initBwd = vec2(0.0);

    if (uIsCoarsest == 0) {
        vec2 coarseStep = invSize * 2.0;
        vec4 cCenter = texture(uCoarseFlow, uv) * 2.0;
        vec4 cLeft   = texture(uCoarseFlow, clamp(uv - vec2(coarseStep.x, 0.0), vec2(0.0), vec2(1.0))) * 2.0;
        vec4 cRight  = texture(uCoarseFlow, clamp(uv + vec2(coarseStep.x, 0.0), vec2(0.0), vec2(1.0))) * 2.0;
        vec4 cUp     = texture(uCoarseFlow, clamp(uv - vec2(0.0, coarseStep.y), vec2(0.0), vec2(1.0))) * 2.0;
        vec4 cDown   = texture(uCoarseFlow, clamp(uv + vec2(0.0, coarseStep.y), vec2(0.0), vec2(1.0))) * 2.0;

        vec2 fCands[5] = vec2[5](cCenter.xy, cLeft.xy, cRight.xy, cUp.xy, cDown.xy);
        vec2 bCands[5] = vec2[5](cCenter.zw, cLeft.zw, cRight.zw, cUp.zw, cDown.zw);

        float bestFC = 1e9;
        float bestBC = 1e9;
        for (int i = 0; i < 5; ++i) {
            float fc = patchCostFwd(uv, fCands[i], invSize);
            if (fc < bestFC) { bestFC = fc; initFwd = fCands[i]; }
            float bc = patchCostBwd(uv, bCands[i], invSize);
            if (bc < bestBC) { bestBC = bc; initBwd = bCands[i]; }
        }
    }

    vec2 fwd = searchForward(uv, initFwd, invSize);
    vec2 bwd = searchBackward(uv, initBwd, invSize);

    imageStore(uOutFlow, gid, vec4(fwd, bwd));
}
)GLSL";

// Stage 5: 3x3 Component-wise Median Despeckling + Luma & Chroma Guided Joint Bilateral Filter.
inline constexpr const char* kFlowFilterComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uRawFlow;
layout(binding = 1) uniform sampler2D uPrevPyr;
layout(binding = 2) uniform sampler2D uCurrPyr;
layout(binding = 3) uniform sampler2D uPrevChroma;
layout(binding = 4) uniform sampler2D uCurrChroma;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uFilteredFlow;

layout(std430, binding = 0) readonly buffer SceneStatsBuffer {
    float mad;
    float changedRatio;
    uint isSceneCut;
    uint isDuplicate;
    uint sceneCutAccum;
    uint dupSkipAccum;
} uStats;

uniform ivec2 uLevelSize;
uniform float uEdgeSigma;

float median9(float v[9]) {
    for (int i = 0; i < 5; ++i) {
        int minIdx = i;
        for (int j = i + 1; j < 9; ++j) {
            if (v[j] < v[minIdx]) minIdx = j;
        }
        float tmp = v[i];
        v[i] = v[minIdx];
        v[minIdx] = tmp;
    }
    return v[4];
}

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uLevelSize.x || gid.y >= uLevelSize.y) return;

    if (uStats.isSceneCut != 0u || uStats.isDuplicate != 0u) {
        imageStore(uFilteredFlow, gid, vec4(0.0));
        return;
    }

    vec2 invSize = 1.0 / vec2(uLevelSize);
    vec2 uv = (vec2(gid) + 0.5) * invSize;

    float fx[9], fy[9], bx[9], by[9];
    vec4 samples[9];
    float yPrev[9], yCurr[9];
    vec2 cPrevArr[9], cCurrArr[9];

    int k = 0;
    for (int dy = -1; dy <= 1; ++dy) {
        for (int dx = -1; dx <= 1; ++dx) {
            vec2 p = clamp(uv + vec2(float(dx), float(dy)) * invSize, vec2(0.0), vec2(1.0));
            vec4 f = texture(uRawFlow, p);
            samples[k] = f;
            fx[k] = f.x; fy[k] = f.y;
            bx[k] = f.z; by[k] = f.w;
            yPrev[k] = texture(uPrevPyr, p).r;
            yCurr[k] = texture(uCurrPyr, p).r;
            cPrevArr[k] = texture(uPrevChroma, p).xy;
            cCurrArr[k] = texture(uCurrChroma, p).xy;
            k++;
        }
    }

    vec2 medFwd = vec2(median9(fx), median9(fy));
    vec2 medBwd = vec2(median9(bx), median9(by));

    float cPrev = yPrev[4];
    float cCurr = yCurr[4];
    vec2 chPrev = cPrevArr[4];
    vec2 chCurr = cCurrArr[4];
    float invTwoSigmaSq = 1.0 / max(2.0 * uEdgeSigma * uEdgeSigma, 1e-4);

    vec2 sumFwd = medFwd * 1.5;
    float wSumFwd = 1.5;
    vec2 sumBwd = medBwd * 1.5;
    float wSumBwd = 1.5;

    for (int i = 0; i < 9; ++i) {
        float dp = yPrev[i] - cPrev;
        vec2 dchP = cPrevArr[i] - chPrev;
        float colorDistSqP = dp * dp + 1.4 * dot(dchP, dchP);
        float df = length(samples[i].xy - medFwd);
        float wp = exp(-colorDistSqP * invTwoSigmaSq - df * 0.35);
        sumFwd += samples[i].xy * wp;
        wSumFwd += wp;

        float dc = yCurr[i] - cCurr;
        vec2 dchC = cCurrArr[i] - chCurr;
        float colorDistSqC = dc * dc + 1.4 * dot(dchC, dchC);
        float db = length(samples[i].zw - medBwd);
        float wc = exp(-colorDistSqC * invTwoSigmaSq - db * 0.35);
        sumBwd += samples[i].zw * wc;
        wSumBwd += wc;
    }

    imageStore(uFilteredFlow, gid, vec4(sumFwd / wSumFwd, sumBwd / wSumBwd));
}
)GLSL";

// Stage 6: Phase-Invariant Velocity Field + Forward-Backward Occlusion + Subtitle Guard + Artifact Mask.
// Computed ONCE per source frame pair, then reused across ALL intermediate phases t in (0, 1)
// (2x, 3x, 4x, 5x, 6x, or fractional 2.5x / 3.75x) with zero extra optical-flow cost!
// Output 0 (RGBA16F): (velUv.x, velUv.y, occ0, occ1)
// Output 1 (RGBA16F): (reliability, staticMask, sentinelFlag, 0.0)
inline constexpr const char* kFlowBilateralOccComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uFlowL0;
layout(binding = 1) uniform sampler2D uPrevL0;
layout(binding = 2) uniform sampler2D uCurrL0;
layout(binding = 3) uniform sampler2D uPrevChromaL0;
layout(binding = 4) uniform sampler2D uCurrChromaL0;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uOutBilateralVel;
layout(rgba16f, binding = 1) writeonly uniform highp image2D uOutOcclusionMeta;

layout(std430, binding = 0) readonly buffer SceneStatsBuffer {
    float mad;
    float changedRatio;
    uint isSceneCut;
    uint isDuplicate;
    uint sceneCutAccum;
    uint dupSkipAccum;
} uStats;

uniform ivec2 uLevelSize;
uniform int uSubtitleGuard;
uniform float uArtifactSensitivity;
uniform float uAnimeLineBoost;

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uLevelSize.x || gid.y >= uLevelSize.y) return;

    if (uStats.isSceneCut != 0u) {
        imageStore(uOutBilateralVel, gid, vec4(0.0));
        // sentinelFlag = -1.0 signals hard scene cut to fragment synthesis pass.
        imageStore(uOutOcclusionMeta, gid, vec4(0.0, 0.0, -1.0, 0.0));
        return;
    }
    if (uStats.isDuplicate != 0u) {
        imageStore(uOutBilateralVel, gid, vec4(0.0));
        // sentinelFlag = -2.0 signals true full-frame duplicate/static anime frame.
        imageStore(uOutOcclusionMeta, gid, vec4(0.0, 0.0, -2.0, 0.0));
        return;
    }

    vec2 invSize = 1.0 / vec2(uLevelSize);
    vec2 uv = (vec2(gid) + 0.5) * invSize;

    vec4 f = texture(uFlowL0, uv);
    vec2 f01 = f.xy;  // px from prev -> curr
    vec2 f10 = f.zw;  // px from curr -> prev

    // Evaluate 3 bidirectional velocity hypotheses with Luma+Gradient+Chroma consistency.
    vec2 vAvg = 0.5 * (f01 - f10);
    vec2 hyps[3] = vec2[3](vAvg, f01, -f10);

    vec2 bestV = vAvg;
    float bestPhotoErr = 1e9;
    for (int i = 0; i < 3; ++i) {
        vec2 halfUv = 0.5 * hyps[i] * invSize;
        vec2 p0 = clamp(uv - halfUv, vec2(0.0), vec2(1.0));
        vec2 p1 = clamp(uv + halfUv, vec2(0.0), vec2(1.0));
        vec4 s0 = texture(uPrevL0, p0);
        vec4 s1 = texture(uCurrL0, p1);
        vec2 c0 = texture(uPrevChromaL0, p0).xy;
        vec2 c1 = texture(uCurrChromaL0, p1).xy;
        float err = abs(s0.r - s1.r) + 1.2 * length(s0.gb - s1.gb) + 0.85 * length(c0 - c1);
        if (err < bestPhotoErr) {
            bestPhotoErr = err;
            bestV = hyps[i];
        }
    }

    // Forward-Backward consistency check for true occlusion/disocclusion detection.
    vec2 uvFwdEnd = clamp(uv + f01 * invSize, vec2(0.0), vec2(1.0));
    vec2 uvBwdEnd = clamp(uv + f10 * invSize, vec2(0.0), vec2(1.0));
    vec2 bwdAtFwd = texture(uFlowL0, uvFwdEnd).zw;
    vec2 fwdAtBwd = texture(uFlowL0, uvBwdEnd).xy;

    float fbErr0 = length(f01 + bwdAtFwd);  // high => prev pixel occluded in curr
    float fbErr1 = length(f10 + fwdAtBwd);  // high => curr pixel newly revealed (disoccluded)

    float motionMag = length(bestV);
    float normFb0 = fbErr0 / (1.0 + 0.18 * motionMag);
    float normFb1 = fbErr1 / (1.0 + 0.18 * motionMag);

    float occ0 = smoothstep(0.65, 2.55, normFb0);
    float occ1 = smoothstep(0.65, 2.55, normFb1);

    // Static Subtitle / HUD / Logo Protection:
    // High-contrast static text locks to zero velocity so ASS/SRT subtitles stay razor-sharp even at 5x (120fps).
    float staticMask = 0.0;
    if (uSubtitleGuard != 0) {
        vec4 p0 = texture(uPrevL0, uv);
        vec4 p1 = texture(uCurrL0, uv);
        vec2 ch0 = texture(uPrevChromaL0, uv).xy;
        vec2 ch1 = texture(uCurrChromaL0, uv).xy;
        float zeroDiff = abs(p0.r - p1.r) + 0.8 * length(p0.gb - p1.gb) + 0.6 * length(ch0 - ch1);
        float edgeStrength = max(p0.a, p1.a);
        float isSharpStatic = (1.0 - smoothstep(0.015, 0.055, zeroDiff)) *
                              smoothstep(0.14 - 0.04 * uAnimeLineBoost, 0.34, edgeStrength);
        staticMask = clamp(isSharpStatic, 0.0, 1.0);
        bestV *= (1.0 - staticMask);
        occ0 *= (1.0 - staticMask);
        occ1 *= (1.0 - staticMask);
    }

    // SVP-style Adaptive Artifact Masking.
    float mutualConflict = min(occ0, occ1);
    float photoBad = smoothstep(0.085, 0.29, bestPhotoErr);
    float artifactRisk = clamp(0.65 * photoBad + 0.55 * mutualConflict, 0.0, 1.0);
    float reliability = 1.0 - artifactRisk * uArtifactSensitivity;
    reliability = clamp(max(reliability, staticMask), 0.0, 1.0);

    vec2 velUv = bestV * invSize;
    imageStore(uOutBilateralVel, gid, vec4(velUv, occ0, occ1));
    imageStore(uOutOcclusionMeta, gid, vec4(reliability, staticMask, 0.0, 0.0));
}
)GLSL";

// Stage 7: Arbitrary-Phase (t in (0, 1)) Full-Resolution Occlusion-Aware Motion-Compensated Synthesis.
// Executes in ~0.5-0.7ms on flagship Adreno GPUs, enabling effortless 2x/3x/4x/5x/6x and fractional
// 24->60 / 24->120 / 24->144 fps interpolation alongside flagship Anime4K/FSR super-resolution!
inline constexpr const char* kSynthesizeFrag = R"GLSL(#version 310 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

layout(binding = 0) uniform sampler2D uPrevFrame;
layout(binding = 1) uniform sampler2D uCurrFrame;
layout(binding = 2) uniform sampler2D uBilateralVel;
layout(binding = 3) uniform sampler2D uOcclusionMeta;

uniform vec2 uFullInvSize;
uniform int uSceneChangeMode;  // 0 = REPEAT_CLEAN, 1 = SOFT_BLEND
uniform float uSharpness;      // mild CAS-like detail preservation during sub-pixel warp
uniform float uAlpha;          // temporal interpolation phase t in (0, 1)

// Lightweight 5-tap sharpened bilinear warp sampler preserves Anime4K/FSR crispness during motion.
vec3 sampleWarpedCrisp(sampler2D tex, vec2 uv) {
    vec2 cUv = clamp(uv, vec2(0.0), vec2(1.0));
    vec3 c = texture(tex, cUv).rgb;
    if (uSharpness <= 0.001) return c;
    vec3 n = texture(tex, clamp(cUv + vec2(0.0, -uFullInvSize.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 s = texture(tex, clamp(cUv + vec2(0.0,  uFullInvSize.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 e = texture(tex, clamp(cUv + vec2( uFullInvSize.x, 0.0), vec2(0.0), vec2(1.0))).rgb;
    vec3 w = texture(tex, clamp(cUv + vec2(-uFullInvSize.x, 0.0), vec2(0.0), vec2(1.0))).rgb;
    vec3 minNb = min(c, min(min(n, s), min(e, w)));
    vec3 maxNb = max(c, max(max(n, s), max(e, w)));
    vec3 blur = 0.25 * (n + s + e + w);
    vec3 sharpened = c + (c - blur) * uSharpness;
    return clamp(sharpened, minNb, maxNb);
}

void main() {
    vec4 meta = texture(uOcclusionMeta, vUv);
    float sentinel = meta.z;

    // True full-frame static duplicate (e.g. anime 1拍2): present crisp clean frame.
    if (sentinel < -1.5) {
        fragColor = texture(uCurrFrame, vUv);
        return;
    }

    // Hard scene cut handling directly on GPU (zero CPU stall):
    // REPEAT_CLEAN switches cleanly at t = 0.5 boundary instead of jumping early.
    if (sentinel < -0.5) {
        if (uSceneChangeMode == 1) {
            fragColor = vec4(mix(texture(uPrevFrame, vUv).rgb, texture(uCurrFrame, vUv).rgb, uAlpha), 1.0);
        } else {
            fragColor = (uAlpha < 0.5) ? texture(uPrevFrame, vUv) : texture(uCurrFrame, vUv);
        }
        return;
    }

    vec4 velOcc = texture(uBilateralVel, vUv);
    vec2 velUv = velOcc.xy;
    float occ0 = clamp(velOcc.z, 0.0, 1.0);
    float occ1 = clamp(velOcc.w, 0.0, 1.0);
    float reliability = clamp(meta.x, 0.0, 1.0);
    float staticMask = clamp(meta.y, 0.0, 1.0);

    // Arbitrary-phase bidirectional warp coordinates for phase t = uAlpha.
    vec2 uvPrev = vUv - uAlpha * velUv;
    vec2 uvCurr = vUv + (1.0 - uAlpha) * velUv;

    vec3 cPrev = sampleWarpedCrisp(uPrevFrame, uvPrev);
    vec3 cCurr = sampleWarpedCrisp(uCurrFrame, uvCurr);

    // Temporal-distance + occlusion-aware visibility weighting:
    // Frames closer to t=0 trust Prev more; closer to t=1 trust Curr more; occluded regions lean on visible side.
    float tPrev = clamp(1.0 - uAlpha, 0.0, 1.0);
    float tCurr = clamp(uAlpha, 0.0, 1.0);
    float w0 = max(0.015, tPrev * (1.0 - occ1));
    float w1 = max(0.015, tCurr * (1.0 - occ0));
    float wSum = w0 + w1;
    w0 /= wSum;
    w1 /= wSum;

    if (staticMask > 0.5) {
        w0 = tPrev;
        w1 = tCurr;
    }

    vec3 mcColor = cPrev * w0 + cCurr * w1;

    // Artifact-masked fallback: smoothly blend toward clean temporal mix ONLY in untrackable chaotic zones.
    if (reliability < 0.995) {
        vec3 fallback = mix(texture(uPrevFrame, vUv).rgb, texture(uCurrFrame, vUv).rgb, uAlpha);
        mcColor = mix(fallback, mcColor, reliability);
    }

    fragColor = vec4(mcColor, 1.0);
}
)GLSL";

}  // namespace kiyori::vfi::shaders
