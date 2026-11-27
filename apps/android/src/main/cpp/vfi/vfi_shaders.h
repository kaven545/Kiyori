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

// Stage 1 (VFI v3): Anti-Aliased 4x4 Supersampled Box/Tent Luma + Shared-Memory 3x3 Scharr
// Gradient + Edge Energy + Chroma (Cb, Cr) at L0.
// Prevents 1px sharpened Anime4K/FSR ink lines from aliasing or vanishing when downsampling
// high-DPI display frames (2400p-3200p) into the optical-flow analysis pyramid.
// Output 0 (RGBA16F): (Y, gradX, gradY, edgeEnergy)
// Output 1 (RGBA8):   (Cb, Cr, 0, 1)
inline constexpr const char* kLumaGradComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uSrcFrame;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uOutL0;
layout(rgba8, binding = 1) writeonly uniform mediump image2D uOutChromaL0;

uniform ivec2 uOutSize;

shared float sY[18][18];

vec3 sampleAreaYCbCr(ivec2 pix, vec2 invOut) {
    vec2 uv = (vec2(clamp(pix, ivec2(0), uOutSize - ivec2(1))) + 0.5) * invOut;
    vec2 q = invOut * 0.25;
    // 4 bilinear taps over the analysis texel footprint form an anti-aliased 4x4 tent filter,
    // keeping razor-thin super-resolved anime outlines stable across sub-pixel motion.
    vec3 c0 = texture(uSrcFrame, clamp(uv + vec2(-q.x, -q.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c1 = texture(uSrcFrame, clamp(uv + vec2( q.x, -q.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c2 = texture(uSrcFrame, clamp(uv + vec2(-q.x,  q.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c3 = texture(uSrcFrame, clamp(uv + vec2( q.x,  q.y), vec2(0.0), vec2(1.0))).rgb;
    vec3 c = 0.25 * (c0 + c1 + c2 + c3);
    float y  = dot(c, vec3(0.2126, 0.7152, 0.0722));
    float cb = clamp(0.5 + (c.b - y) * 0.5389, 0.0, 1.0);
    float cr = clamp(0.5 + (c.r - y) * 0.6350, 0.0, 1.0);
    return vec3(y, cb, cr);
}

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    int lx = int(gl_LocalInvocationID.x);
    int ly = int(gl_LocalInvocationID.y);
    uint lid = gl_LocalInvocationID.y * 16u + gl_LocalInvocationID.x;
    ivec2 groupOrigin = ivec2(gl_WorkGroupID.xy) * 16;
    vec2 invOut = 1.0 / vec2(uOutSize);

    // Every thread loads its own interior tile pixel (all 256 threads participate before barrier).
    vec3 mc = sampleAreaYCbCr(gid, invOut);
    sY[ly + 1][lx + 1] = mc.x;

    // First 68 threads load the 1-pixel halo around the 16x16 workgroup (18 + 18 + 16 + 16 = 68).
    if (lid < 68u) {
        int tx = 0;
        int ty = 0;
        if (lid < 18u) {
            tx = int(lid);
            ty = 0;
        } else if (lid < 36u) {
            tx = int(lid - 18u);
            ty = 17;
        } else if (lid < 52u) {
            tx = 0;
            ty = int(lid - 36u) + 1;
        } else {
            tx = 17;
            ty = int(lid - 52u) + 1;
        }
        ivec2 haloPix = groupOrigin + ivec2(tx - 1, ty - 1);
        sY[ty][tx] = sampleAreaYCbCr(haloPix, invOut).x;
    }

    barrier();

    if (gid.x >= uOutSize.x || gid.y >= uOutSize.y) return;

    // 3x3 Scharr operator evaluated directly from shared memory (zero extra texture fetches).
    float tl = sY[ly    ][lx    ];
    float tc = sY[ly    ][lx + 1];
    float tr = sY[ly    ][lx + 2];
    float ml = sY[ly + 1][lx    ];
    float mr = sY[ly + 1][lx + 2];
    float bl = sY[ly + 2][lx    ];
    float bc = sY[ly + 2][lx + 1];
    float br = sY[ly + 2][lx + 2];

    float gx = (3.0 * (tr - tl) + 10.0 * (mr - ml) + 3.0 * (br - bl)) * (1.0 / 32.0);
    float gy = (3.0 * (bl - tl) + 10.0 * (bc - tc) + 3.0 * (br - tr)) * (1.0 / 32.0);
    float edge = clamp(sqrt(gx * gx + gy * gy) * 4.2, 0.0, 1.0);

    imageStore(uOutL0, gid, vec4(mc.x, gx, gy, edge));
    imageStore(uOutChromaL0, gid, vec4(mc.y, mc.z, 0.0, 1.0));
}
)GLSL";

// Stage 2: 2x Gaussian-tent pyramid downsampling for Luma+Gradients AND Chroma.
// Ping-ponged per frame so only the newly arriving frame runs this stage (50% faster).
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

    float yL = texture(uSrcLevel, clamp(uv - vec2(invDst.x, 0.0), vec2(0.0), vec2(1.0))).r;
    float yR = texture(uSrcLevel, clamp(uv + vec2(invDst.x, 0.0), vec2(0.0), vec2(1.0))).r;
    float yT = texture(uSrcLevel, clamp(uv - vec2(0.0, invDst.y), vec2(0.0), vec2(1.0))).r;
    float yB = texture(uSrcLevel, clamp(uv + vec2(0.0, invDst.y), vec2(0.0), vec2(1.0))).r;

    float gx = 0.5 * (yR - yL);
    float gy = 0.5 * (yB - yT);
    float edge = clamp(max(avg.a * 0.88, sqrt(gx * gx + gy * gy) * 3.2), 0.0, 1.0);

    imageStore(uDstLevel, gid, vec4(avg.r, gx, gy, edge));
    imageStore(uDstChroma, gid, vec4(avgC, 0.0, 1.0));
}
)GLSL";

// Stage 3: Single-workgroup GPU Scene-Cut & Local-Motion-Safe Duplicate-Frame detector.
// Tracks global MAD, changed patch ratio, AND peak local diff so anime mouth/eye/small
// character motions are never falsely skipped while true anime 1-on-2 static holds stay crisp.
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

    float dy = abs(a.r - b.r);
    float dg = length(a.gb - b.gb);
    float dc = length(ca - cb);
    float diff = dy + 0.65 * dg + 0.60 * dc;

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

// Stage 4 (VFI v3): Wide-Range 9-Point Structure-Aware Bidirectional Optical Flow + Temporal Prior.
//   - Temporal inertial predictor at coarsest level keeps fast-moving objects locked across frames.
//   - 9-point 3x3 patch cost on L1..L4 removes diagonal-line aperture sliding on anime lineart.
//   - Up to radius-8 coarsest hex search reaches +/-240 analysis px (~25% of screen width!).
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
uniform int uHasTemporalPrior;
uniform int uSearchRadius;
uniform int uRefineIters;
uniform float uZeroPriorPenalty;
uniform int uFullPatch;

float patchCostFwd(vec2 uv, vec2 mvPx, vec2 invSize) {
    vec2 mvUv = mvPx * invSize;
    vec2 c0Uv = clamp(uv, vec2(0.0), vec2(1.0));
    vec2 c1Uv = clamp(uv + mvUv, vec2(0.0), vec2(1.0));
    vec4 aC = texture(uPrevPyr, c0Uv);
    vec4 bC = texture(uCurrPyr, c1Uv);
    vec2 caC = texture(uPrevChroma, c0Uv).xy;
    vec2 cbC = texture(uCurrChroma, c1Uv).xy;

    vec3 dC = abs(aC.rgb - bC.rgb);
    float cost = 0.70 * dC.r + 1.45 * (dC.g + dC.b) + 1.05 * length(caC - cbC);

    vec2 card[4] = vec2[4](
        vec2(-1.0,  0.0),
        vec2( 1.0,  0.0),
        vec2( 0.0, -1.0),
        vec2( 0.0,  1.0)
    );
    for (int i = 0; i < 4; ++i) {
        vec2 p0 = clamp(uv + card[i] * invSize, vec2(0.0), vec2(1.0));
        vec2 p1 = clamp(p0 + mvUv, vec2(0.0), vec2(1.0));
        vec4 a = texture(uPrevPyr, p0);
        vec4 b = texture(uCurrPyr, p1);
        vec2 ca = texture(uPrevChroma, p0).xy;
        vec2 cb = texture(uCurrChroma, p1).xy;
        float relY = abs((a.r - aC.r) - (b.r - bC.r));
        float absY = abs(a.r - b.r);
        vec2 dG = abs(a.gb - b.gb);
        cost += 0.55 * relY + 0.45 * absY + 1.30 * (dG.x + dG.y) + 0.90 * length(ca - cb);
    }

    if (uFullPatch != 0) {
        vec2 diag[4] = vec2[4](
            vec2(-1.25, -1.25),
            vec2( 1.25, -1.25),
            vec2(-1.25,  1.25),
            vec2( 1.25,  1.25)
        );
        for (int i = 0; i < 4; ++i) {
            vec2 p0 = clamp(uv + diag[i] * invSize, vec2(0.0), vec2(1.0));
            vec2 p1 = clamp(p0 + mvUv, vec2(0.0), vec2(1.0));
            vec4 a = texture(uPrevPyr, p0);
            vec4 b = texture(uCurrPyr, p1);
            vec2 ca = texture(uPrevChroma, p0).xy;
            vec2 cb = texture(uCurrChroma, p1).xy;
            float relY = abs((a.r - aC.r) - (b.r - bC.r));
            float absY = abs(a.r - b.r);
            vec2 dG = abs(a.gb - b.gb);
            cost += 0.65 * (0.55 * relY + 0.45 * absY + 1.25 * (dG.x + dG.y) + 0.85 * length(ca - cb));
        }
    }

    // Softly penalize out-of-frame wild jumps and zero-bias flat noise.
    vec2 outOfBounds = max(vec2(0.0) - (uv + mvUv), (uv + mvUv) - vec2(1.0));
    cost += 3.5 * (max(outOfBounds.x, 0.0) + max(outOfBounds.y, 0.0));
    cost += uZeroPriorPenalty * min(length(mvPx), 12.0);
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
    float cost = 0.70 * dC.r + 1.45 * (dC.g + dC.b) + 1.05 * length(caC - cbC);

    vec2 card[4] = vec2[4](
        vec2(-1.0,  0.0),
        vec2( 1.0,  0.0),
        vec2( 0.0, -1.0),
        vec2( 0.0,  1.0)
    );
    for (int i = 0; i < 4; ++i) {
        vec2 p1 = clamp(uv + card[i] * invSize, vec2(0.0), vec2(1.0));
        vec2 p0 = clamp(p1 + mvUv, vec2(0.0), vec2(1.0));
        vec4 a = texture(uCurrPyr, p1);
        vec4 b = texture(uPrevPyr, p0);
        vec2 ca = texture(uCurrChroma, p1).xy;
        vec2 cb = texture(uPrevChroma, p0).xy;
        float relY = abs((a.r - aC.r) - (b.r - bC.r));
        float absY = abs(a.r - b.r);
        vec2 dG = abs(a.gb - b.gb);
        cost += 0.55 * relY + 0.45 * absY + 1.30 * (dG.x + dG.y) + 0.90 * length(ca - cb);
    }

    if (uFullPatch != 0) {
        vec2 diag[4] = vec2[4](
            vec2(-1.25, -1.25),
            vec2( 1.25, -1.25),
            vec2(-1.25,  1.25),
            vec2( 1.25,  1.25)
        );
        for (int i = 0; i < 4; ++i) {
            vec2 p1 = clamp(uv + diag[i] * invSize, vec2(0.0), vec2(1.0));
            vec2 p0 = clamp(p1 + mvUv, vec2(0.0), vec2(1.0));
            vec4 a = texture(uCurrPyr, p1);
            vec4 b = texture(uPrevPyr, p0);
            vec2 ca = texture(uCurrChroma, p1).xy;
            vec2 cb = texture(uPrevChroma, p0).xy;
            float relY = abs((a.r - aC.r) - (b.r - bC.r));
            float absY = abs(a.r - b.r);
            vec2 dG = abs(a.gb - b.gb);
            cost += 0.65 * (0.55 * relY + 0.45 * absY + 1.25 * (dG.x + dG.y) + 0.85 * length(ca - cb));
        }
    }

    vec2 outOfBounds = max(vec2(0.0) - (uv + mvUv), (uv + mvUv) - vec2(1.0));
    cost += 3.5 * (max(outOfBounds.x, 0.0) + max(outOfBounds.y, 0.0));
    cost += uZeroPriorPenalty * min(length(mvPx), 12.0);
    return cost;
}

vec2 searchForward(vec2 uv, vec2 initMv, vec2 invSize) {
    vec2 bestMv = initMv;
    float bestCost = patchCostFwd(uv, bestMv, invSize);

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
        float hxx = 0.0028;
        float hyy = 0.0028;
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
        float hxx = 0.0028;
        float hyy = 0.0028;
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

    if (uIsCoarsest != 0) {
        if (uHasTemporalPrior != 0) {
            // Evaluate temporal inertial velocity predictor (previous pair's coarsest filtered flow).
            vec4 prevFlow = texture(uCoarseFlow, uv);
            vec2 fCands[3] = vec2[3](vec2(0.0), prevFlow.xy, prevFlow.xy * 0.80);
            vec2 bCands[3] = vec2[3](vec2(0.0), prevFlow.zw, prevFlow.zw * 0.80);
            float bestFC = 1e9;
            float bestBC = 1e9;
            for (int i = 0; i < 3; ++i) {
                float fc = patchCostFwd(uv, fCands[i], invSize);
                if (fc < bestFC) { bestFC = fc; initFwd = fCands[i]; }
                float bc = patchCostBwd(uv, bCands[i], invSize);
                if (bc < bestBC) { bestBC = bc; initBwd = bCands[i]; }
            }
        }
    } else {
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

// Stage 5 (VFI v3): True 2D Vector-Medoid Despeckling + Edge-Barrier YCbCr Joint Bilateral Filter.
// Runs at stride=1 (outlier despeckling) and stride=2 (coherent flat-color-block propagation)
// while strictly respecting Scharr edge barriers (anime black ink outlines).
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
uniform int uStride;
uniform float uEdgeBarrier;

// True 2D L1 Vector Medoid: selects an actual observed 2D motion vector from the 3x3 window,
// preventing component-wise scalar median from fabricating diagonal hybrid vectors at corners.
vec2 vectorMedoid9(vec2 v[9]) {
    int bestIdx = 4;
    float bestDist = 1e9;
    for (int i = 0; i < 9; ++i) {
        float sum = 0.0;
        vec2 vi = v[i];
        for (int j = 0; j < 9; ++j) {
            vec2 d = vi - v[j];
            sum += abs(d.x) + abs(d.y);
        }
        if (sum < bestDist) {
            bestDist = sum;
            bestIdx = i;
        }
    }
    return v[bestIdx];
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
    float strideF = float(max(uStride, 1));

    vec2 fwdArr[9];
    vec2 bwdArr[9];
    float yPrev[9], yCurr[9];
    float ePrev[9], eCurr[9];
    vec2 cPrevArr[9], cCurrArr[9];

    int k = 0;
    for (int dy = -1; dy <= 1; ++dy) {
        for (int dx = -1; dx <= 1; ++dx) {
            vec2 p = clamp(uv + vec2(float(dx), float(dy)) * strideF * invSize, vec2(0.0), vec2(1.0));
            vec4 f = texture(uRawFlow, p);
            fwdArr[k] = f.xy;
            bwdArr[k] = f.zw;
            vec4 sp = texture(uPrevPyr, p);
            vec4 sc = texture(uCurrPyr, p);
            yPrev[k] = sp.r;
            ePrev[k] = sp.a;
            yCurr[k] = sc.r;
            eCurr[k] = sc.a;
            cPrevArr[k] = texture(uPrevChroma, p).xy;
            cCurrArr[k] = texture(uCurrChroma, p).xy;
            k++;
        }
    }

    vec2 medFwd = vectorMedoid9(fwdArr);
    vec2 medBwd = vectorMedoid9(bwdArr);

    float cPrev = yPrev[4];
    float cCurr = yCurr[4];
    float cePrev = ePrev[4];
    float ceCurr = eCurr[4];
    vec2 chPrev = cPrevArr[4];
    vec2 chCurr = cCurrArr[4];
    float invTwoSigmaSq = 1.0 / max(2.0 * uEdgeSigma * uEdgeSigma, 1e-4);

    vec2 sumFwd = medFwd * 1.4;
    float wSumFwd = 1.4;
    vec2 sumBwd = medBwd * 1.4;
    float wSumBwd = 1.4;

    for (int i = 0; i < 9; ++i) {
        float dp = yPrev[i] - cPrev;
        vec2 dchP = cPrevArr[i] - chPrev;
        float colorDistSqP = dp * dp + 1.5 * dot(dchP, dchP);
        // Edge-barrier penalty blocks flow from bleeding across sharp anime black ink outlines.
        float barrierP = abs(ePrev[i] - cePrev) * uEdgeBarrier;
        float df = length(fwdArr[i] - medFwd);
        float wp = exp(-colorDistSqP * invTwoSigmaSq - barrierP - df * 0.30);
        sumFwd += fwdArr[i] * wp;
        wSumFwd += wp;

        float dc = yCurr[i] - cCurr;
        vec2 dchC = cCurrArr[i] - chCurr;
        float colorDistSqC = dc * dc + 1.5 * dot(dchC, dchC);
        float barrierC = abs(eCurr[i] - ceCurr) * uEdgeBarrier;
        float db = length(bwdArr[i] - medBwd);
        float wc = exp(-colorDistSqC * invTwoSigmaSq - barrierC - db * 0.30);
        sumBwd += bwdArr[i] * wc;
        wSumBwd += wc;
    }

    imageStore(uFilteredFlow, gid, vec4(sumFwd / wSumFwd, sumBwd / wSumBwd));
}
)GLSL";

// Stage 6A (VFI v3 — runs ONCE per source frame pair):
// Computes true native-frame occlusion maps (occ0 in Frame 0 coords, occ1 in Frame 1 coords),
// spatial motion-discontinuity edge map (for full-res edge-snapped flow upsampling), and
// 3x3-dilated static subtitle/HUD protection mask.
// Output (RGBA16F): (occ0, occ1, motionEdge, staticMask)
inline constexpr const char* kFlowOccMapComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uFlowL0;
layout(binding = 1) uniform sampler2D uPrevL0;
layout(binding = 2) uniform sampler2D uCurrL0;
layout(binding = 3) uniform sampler2D uPrevChromaL0;
layout(binding = 4) uniform sampler2D uCurrChromaL0;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uOutNativeMeta;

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
uniform float uAnimeLineBoost;

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uLevelSize.x || gid.y >= uLevelSize.y) return;

    if (uStats.isSceneCut != 0u || uStats.isDuplicate != 0u) {
        imageStore(uOutNativeMeta, gid, vec4(0.0));
        return;
    }

    vec2 invSize = 1.0 / vec2(uLevelSize);
    vec2 uv = (vec2(gid) + 0.5) * invSize;

    vec4 f = texture(uFlowL0, uv);
    vec2 f01 = f.xy;
    vec2 f10 = f.zw;

    // 1. Native Frame-0 occlusion: does prev(uv) match its forward target curr(uv + f01)?
    vec2 uvFwdEnd = clamp(uv + f01 * invSize, vec2(0.0), vec2(1.0));
    vec2 bwdAtFwd = texture(uFlowL0, uvFwdEnd).zw;
    float fbErr0 = length(f01 + bwdAtFwd);
    float mag0 = length(f01);
    float normFb0 = fbErr0 / (1.0 + 0.16 * mag0);

    vec4 p0 = texture(uPrevL0, uv);
    vec4 p1AtFwd = texture(uCurrL0, uvFwdEnd);
    vec2 ch0 = texture(uPrevChromaL0, uv).xy;
    vec2 ch1AtFwd = texture(uCurrChromaL0, uvFwdEnd).xy;
    float warpErr0 = abs(p0.r - p1AtFwd.r) + 0.9 * length(p0.gb - p1AtFwd.gb) + 0.7 * length(ch0 - ch1AtFwd);
    float occ0 = clamp(max(smoothstep(0.60, 2.35, normFb0), smoothstep(0.14, 0.36, warpErr0)), 0.0, 1.0);

    // 2. Native Frame-1 disocclusion: does curr(uv) match its backward target prev(uv + f10)?
    vec2 uvBwdEnd = clamp(uv + f10 * invSize, vec2(0.0), vec2(1.0));
    vec2 fwdAtBwd = texture(uFlowL0, uvBwdEnd).xy;
    float fbErr1 = length(f10 + fwdAtBwd);
    float mag1 = length(f10);
    float normFb1 = fbErr1 / (1.0 + 0.16 * mag1);

    vec4 p1 = texture(uCurrL0, uv);
    vec4 p0AtBwd = texture(uPrevL0, uvBwdEnd);
    vec2 ch1 = texture(uCurrChromaL0, uv).xy;
    vec2 ch0AtBwd = texture(uPrevChromaL0, uvBwdEnd).xy;
    float warpErr1 = abs(p1.r - p0AtBwd.r) + 0.9 * length(p1.gb - p0AtBwd.gb) + 0.7 * length(ch1 - ch0AtBwd);
    float occ1 = clamp(max(smoothstep(0.60, 2.35, normFb1), smoothstep(0.14, 0.36, warpErr1)), 0.0, 1.0);

    // 3. Spatial motion discontinuity edge detector (triggers edge-snapped full-res upsampling).
    vec4 fL = texture(uFlowL0, clamp(uv - vec2(invSize.x, 0.0), vec2(0.0), vec2(1.0)));
    vec4 fR = texture(uFlowL0, clamp(uv + vec2(invSize.x, 0.0), vec2(0.0), vec2(1.0)));
    vec4 fU = texture(uFlowL0, clamp(uv - vec2(0.0, invSize.y), vec2(0.0), vec2(1.0)));
    vec4 fD = texture(uFlowL0, clamp(uv + vec2(0.0, invSize.y), vec2(0.0), vec2(1.0)));
    float jumpF = max(max(length(f01 - fL.xy), length(f01 - fR.xy)),
                      max(length(f01 - fU.xy), length(f01 - fD.xy)));
    float jumpB = max(max(length(f10 - fL.zw), length(f10 - fR.zw)),
                      max(length(f10 - fU.zw), length(f10 - fD.zw)));
    float motionEdge = smoothstep(0.85, 3.2, max(jumpF, jumpB));

    // 4. 3x3-dilated static Subtitle / HUD / Logo Protection:
    // Checks local neighborhood so anti-aliased outlines of ASS/SRT text lock completely still.
    float staticMask = 0.0;
    if (uSubtitleGuard != 0) {
        float zeroDiff = abs(p0.r - p1.r) + 0.85 * length(p0.gb - p1.gb) + 0.65 * length(ch0 - ch1);
        float localStill = 1.0 - smoothstep(0.015, 0.052, zeroDiff);
        if (localStill > 0.05) {
            float maxEdge = max(p0.a, p1.a);
            vec2 nbOff[4] = vec2[4](
                vec2(-invSize.x, 0.0),
                vec2( invSize.x, 0.0),
                vec2(0.0, -invSize.y),
                vec2(0.0,  invSize.y)
            );
            for (int i = 0; i < 4; ++i) {
                vec2 np = clamp(uv + nbOff[i], vec2(0.0), vec2(1.0));
                vec4 np0 = texture(uPrevL0, np);
                vec4 np1 = texture(uCurrL0, np);
                float nd = abs(np0.r - np1.r) + 0.8 * length(np0.gb - np1.gb);
                if (nd < 0.045) {
                    maxEdge = max(maxEdge, max(np0.a, np1.a));
                }
            }
            float edgeGate = smoothstep(0.14 - 0.03 * uAnimeLineBoost, 0.34, maxEdge);
            staticMask = clamp(localStill * edgeGate, 0.0, 1.0);
        }
    }

    imageStore(uOutNativeMeta, gid, vec4(occ0, occ1, motionEdge, staticMask));
}
)GLSL";

// Stage 6B (VFI v3 — Phase-Exact Bidirectional Flow Projection at actual phase t = uAlpha!):
// Eliminates the classic t=0.5 silhouette slicing bug on 3x/4x/5x/6x (e.g. 24->120fps) by:
//   (1) Testing semi-Lagrangian advected + neighbor-dilated velocity candidates at EXACT phase t;
//   (2) Sampling native occlusion maps at WARPED coordinates p0 = uv - t*v, p1 = uv + (1-t)*v;
//   (3) Separating one-sided occlusion from mutual artifacts so occluded edges never double-ghost.
// Output 0 (RGBA16F): (velUv.x, velUv.y, w0_vis, w1_vis)
// Output 1 (RGBA16F): (reliability, staticMask, sentinelFlag, motionEdge)
inline constexpr const char* kFlowPhaseProjectComp = R"GLSL(#version 310 es
layout(local_size_x = 16, local_size_y = 16, local_size_z = 1) in;

layout(binding = 0) uniform sampler2D uFlowL0;
layout(binding = 1) uniform sampler2D uPrevL0;
layout(binding = 2) uniform sampler2D uCurrL0;
layout(binding = 3) uniform sampler2D uPrevChromaL0;
layout(binding = 4) uniform sampler2D uCurrChromaL0;
layout(binding = 5) uniform sampler2D uNativeMeta;
layout(rgba16f, binding = 0) writeonly uniform highp image2D uOutPhaseVel;
layout(rgba16f, binding = 1) writeonly uniform highp image2D uOutPhaseMeta;

layout(std430, binding = 0) readonly buffer SceneStatsBuffer {
    float mad;
    float changedRatio;
    uint isSceneCut;
    uint isDuplicate;
    uint sceneCutAccum;
    uint dupSkipAccum;
} uStats;

uniform ivec2 uLevelSize;
uniform float uAlpha;
uniform float uArtifactSensitivity;
uniform int uAnimeMode;

void main() {
    ivec2 gid = ivec2(gl_GlobalInvocationID.xy);
    if (gid.x >= uLevelSize.x || gid.y >= uLevelSize.y) return;

    if (uStats.isSceneCut != 0u) {
        imageStore(uOutPhaseVel, gid, vec4(0.0, 0.0, 1.0 - uAlpha, uAlpha));
        imageStore(uOutPhaseMeta, gid, vec4(0.0, 0.0, -1.0, 0.0));
        return;
    }
    if (uStats.isDuplicate != 0u) {
        imageStore(uOutPhaseVel, gid, vec4(0.0, 0.0, 0.0, 1.0));
        imageStore(uOutPhaseMeta, gid, vec4(1.0, 1.0, -2.0, 0.0));
        return;
    }

    vec2 invSize = 1.0 / vec2(uLevelSize);
    vec2 uv = (vec2(gid) + 0.5) * invSize;
    float t = clamp(uAlpha, 0.01, 0.99);
    float oneMinusT = 1.0 - t;

    vec4 f = texture(uFlowL0, uv);
    vec2 f01 = f.xy;
    vec2 f10 = f.zw;
    vec4 nativeM = texture(uNativeMeta, uv);
    float motionEdge = nativeM.z;
    float staticMask = nativeM.w;

    // Fast path for locked static subtitle/HUD pixels.
    if (staticMask > 0.92) {
        imageStore(uOutPhaseVel, gid, vec4(0.0, 0.0, oneMinusT, t));
        imageStore(uOutPhaseMeta, gid, vec4(1.0, staticMask, 0.0, motionEdge));
        return;
    }

    // Semi-Lagrangian phase-exact advected candidates:
    // Trace back to where a moving object at (uv, t) came from in Frame 0 / goes to in Frame 1!
    vec2 f01Adv = texture(uFlowL0, clamp(uv - t * f01 * invSize, vec2(0.0), vec2(1.0))).xy;
    vec2 f10Adv = -texture(uFlowL0, clamp(uv + oneMinusT * (-f10) * invSize, vec2(0.0), vec2(1.0))).zw;

    // 4-way neighbor dilation catches fast thin moving edges (anime swords, hair, limbs).
    vec2 step2 = invSize * 2.0;
    vec4 nL = texture(uFlowL0, clamp(uv - vec2(step2.x, 0.0), vec2(0.0), vec2(1.0)));
    vec4 nR = texture(uFlowL0, clamp(uv + vec2(step2.x, 0.0), vec2(0.0), vec2(1.0)));
    vec4 nU = texture(uFlowL0, clamp(uv - vec2(0.0, step2.y), vec2(0.0), vec2(1.0)));
    vec4 nD = texture(uFlowL0, clamp(uv + vec2(0.0, step2.y), vec2(0.0), vec2(1.0)));

    // Pick fastest horizontal and vertical neighbor flows to avoid losing thin foreground objects.
    vec2 fastH = (dot(nL.xy, nL.xy) > dot(nR.xy, nR.xy)) ? nL.xy : nR.xy;
    vec2 fastV = (dot(nU.xy, nU.xy) > dot(nD.xy, nD.xy)) ? nU.xy : nD.xy;
    vec2 fastHB = (dot(nL.zw, nL.zw) > dot(nR.zw, nR.zw)) ? -nL.zw : -nR.zw;

    vec2 cands[9] = vec2[9](
        0.5 * (f01 - f10),
        f01,
        -f10,
        f01Adv,
        f10Adv,
        fastH,
        fastV,
        fastHB,
        vec2(0.0)
    );

    vec2 bestV = cands[0];
    float bestScore = 1e9;
    float bestPhotoErr = 1e9;
    float bestOcc0 = 0.0;
    float bestOcc1 = 0.0;

    for (int i = 0; i < 9; ++i) {
        vec2 v = cands[i];
        vec2 p0 = clamp(uv - t * v * invSize, vec2(0.0), vec2(1.0));
        vec2 p1 = clamp(uv + oneMinusT * v * invSize, vec2(0.0), vec2(1.0));

        vec4 s0 = texture(uPrevL0, p0);
        vec4 s1 = texture(uCurrL0, p1);
        vec2 c0 = texture(uPrevChromaL0, p0).xy;
        vec2 c1 = texture(uCurrChromaL0, p1).xy;
        float photoErr = abs(s0.r - s1.r) + 1.25 * length(s0.gb - s1.gb) + 0.90 * length(c0 - c1);

        // Evaluate occlusion at the TRUE warped coordinates p0 (Frame 0) and p1 (Frame 1)!
        float occ0W = texture(uNativeMeta, p0).x;
        float occ1W = texture(uNativeMeta, p1).y;

        // Slight spatial smoothness preference for local candidates over dilated neighbors.
        float priorPenalty = (i >= 5 && i <= 7) ? 0.012 : 0.0;
        // Prefer hypotheses that have low mutual occlusion conflict.
        float occPenalty = 0.14 * min(occ0W, occ1W);
        float score = photoErr + priorPenalty + occPenalty;

        if (score < bestScore) {
            bestScore = score;
            bestPhotoErr = photoErr;
            bestV = v;
            bestOcc0 = occ0W;
            bestOcc1 = occ1W;
        }
    }

    // Apply partial static subtitle guard smoothly.
    bestV *= (1.0 - staticMask);
    bestOcc0 *= (1.0 - staticMask);
    bestOcc1 *= (1.0 - staticMask);

    // Phase-exact visibility weighting:
    // If p1 is disoccluded (occ1 high => newly revealed in Curr, hidden in Prev), trust Curr!
    // If p0 is occluded (occ0 high => visible in Prev, covered in Curr), trust Prev!
    float vis0 = pow(clamp(1.0 - bestOcc1, 0.0, 1.0), 1.75);
    float vis1 = pow(clamp(1.0 - bestOcc0, 0.0, 1.0), 1.75);
    float w0 = max(0.008, oneMinusT * vis0);
    float w1 = max(0.008, t * vis1);
    float wSum = w0 + w1;
    w0 /= wSum;
    w1 /= wSum;

    if (staticMask > 0.5) {
        w0 = oneMinusT;
        w1 = t;
    }

    // Occlusion-safe artifact reliability:
    // A clean one-sided occlusion (where foreground uncovers background) has high photoErr by nature;
    // discounting one-sided occlusion prevents false artifact fallback that causes double-ghosting!
    float oneSidedOcc = abs(bestOcc0 - bestOcc1);
    float mutualConflict = min(bestOcc0, bestOcc1);
    float effectiveErr = bestPhotoErr * (1.0 - 0.72 * oneSidedOcc);
    float errLow = (uAnimeMode != 0) ? 0.095 : 0.105;
    float errHigh = (uAnimeMode != 0) ? 0.30 : 0.34;
    float photoBad = smoothstep(errLow, errHigh, effectiveErr);
    float artifactRisk = clamp(0.64 * photoBad + 0.58 * mutualConflict, 0.0, 1.0);
    float reliability = clamp(max(1.0 - artifactRisk * uArtifactSensitivity, staticMask), 0.0, 1.0);

    // Propagate motionEdge flag also to the exact projected phase-t silhouette edge.
    float warpedEdge = max(motionEdge, max(texture(uNativeMeta, clamp(uv - t * bestV * invSize, vec2(0.0), vec2(1.0))).z,
                                           texture(uNativeMeta, clamp(uv + oneMinusT * bestV * invSize, vec2(0.0), vec2(1.0))).z));

    vec2 velUv = bestV * invSize;
    imageStore(uOutPhaseVel, gid, vec4(velUv, w0, w1));
    imageStore(uOutPhaseMeta, gid, vec4(reliability, staticMask, 0.0, warpedEdge));
}
)GLSL";

// Stage 7 (VFI v3): Edge-Snapped Joint-Bilateral Full-Resolution Motion-Compensated Synthesis.
//   - On sharp motion boundaries, snaps to the best of the 4 exact surrounding analysis flow texels
//     validated at FULL display resolution — preventing bilinear flow blurring from tearing razor-sharp
//     Anime4K / FSR silhouettes into stretched halos!
//   - Super-Resolution-aware adaptive warp sharpness eliminates double-CAS ringing.
//   - Anti-ghosting fallback keeps anime explosions/flashes crisp instead of double-exposed.
inline constexpr const char* kSynthesizeFrag = R"GLSL(#version 310 es
precision highp float;

in vec2 vUv;
out vec4 fragColor;

layout(binding = 0) uniform sampler2D uPrevFrame;
layout(binding = 1) uniform sampler2D uCurrFrame;
layout(binding = 2) uniform sampler2D uPhaseVel;
layout(binding = 3) uniform sampler2D uPhaseMeta;

uniform vec2 uFullInvSize;
uniform ivec2 uAnalysisSize;
uniform int uSceneChangeMode;  // 0 = REPEAT_CLEAN, 1 = SOFT_BLEND
uniform float uSharpness;      // automatically dialed down when Super-Resolution is active
uniform float uAlpha;          // temporal interpolation phase t in (0, 1)
uniform int uAntiGhostHold;    // 1 = crisp phase hold fallback in chaotic anime zones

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
    vec4 meta = texture(uPhaseMeta, vUv);
    float sentinel = meta.z;

    // True full-frame static duplicate (e.g. anime 1-on-2 hold): present crisp clean frame.
    if (sentinel < -1.5) {
        fragColor = texture(uCurrFrame, vUv);
        return;
    }

    // Hard scene cut handling directly on GPU (zero CPU stall):
    if (sentinel < -0.5) {
        if (uSceneChangeMode == 1) {
            fragColor = vec4(mix(texture(uPrevFrame, vUv).rgb, texture(uCurrFrame, vUv).rgb, uAlpha), 1.0);
        } else {
            fragColor = (uAlpha < 0.5) ? texture(uPrevFrame, vUv) : texture(uCurrFrame, vUv);
        }
        return;
    }

    float reliability = clamp(meta.x, 0.0, 1.0);
    float motionEdge = clamp(meta.w, 0.0, 1.0);

    vec4 velVis = texture(uPhaseVel, vUv);

    // Edge-Snapped Joint-Bilateral Flow Upsampling:
    // Near moving silhouettes, never average foreground and background velocities into a fake half-speed vector!
    if (motionEdge > 0.06) {
        vec2 aPos = vUv * vec2(uAnalysisSize) - vec2(0.5);
        ivec2 p00 = ivec2(floor(aPos));
        ivec2 maxIdx = uAnalysisSize - ivec2(1);

        vec4 c0 = texelFetch(uPhaseVel, clamp(p00, ivec2(0), maxIdx), 0);
        vec4 c1 = texelFetch(uPhaseVel, clamp(p00 + ivec2(1, 0), ivec2(0), maxIdx), 0);
        vec4 c2 = texelFetch(uPhaseVel, clamp(p00 + ivec2(0, 1), ivec2(0), maxIdx), 0);
        vec4 c3 = texelFetch(uPhaseVel, clamp(p00 + ivec2(1, 1), ivec2(0), maxIdx), 0);

        float spread = max(max(length(c0.xy - c1.xy), length(c0.xy - c2.xy)),
                           max(length(c0.xy - c3.xy), length(c1.xy - c2.xy)));
        if (spread > 0.0014) {
            vec4 corners[4] = vec4[4](c0, c1, c2, c3);
            vec4 bestC = velVis;
            float bestErr = 1e9;
            for (int i = 0; i < 4; ++i) {
                vec2 uv0 = clamp(vUv - uAlpha * corners[i].xy, vec2(0.0), vec2(1.0));
                vec2 uv1 = clamp(vUv + (1.0 - uAlpha) * corners[i].xy, vec2(0.0), vec2(1.0));
                vec3 a = texture(uPrevFrame, uv0).rgb;
                vec3 b = texture(uCurrFrame, uv1).rgb;
                vec3 diff = abs(a - b);
                // Perceptual luma + chroma full-res consistency at the exact display pixel!
                float err = diff.r * 0.299 + diff.g * 0.587 + diff.b * 0.114 +
                            0.35 * max(max(diff.r, diff.g), diff.b);
                if (err < bestErr) {
                    bestErr = err;
                    bestC = corners[i];
                }
            }
            velVis = bestC;
        }
    }

    vec2 velUv = velVis.xy;
    float w0 = velVis.z;
    float w1 = velVis.w;
    float wSum = max(w0 + w1, 1e-4);
    w0 /= wSum;
    w1 /= wSum;

    vec2 uvPrev = vUv - uAlpha * velUv;
    vec2 uvCurr = vUv + (1.0 - uAlpha) * velUv;

    vec3 cPrev = sampleWarpedCrisp(uPrevFrame, uvPrev);
    vec3 cCurr = sampleWarpedCrisp(uCurrFrame, uvCurr);
    vec3 mcColor = cPrev * w0 + cCurr * w1;

    // Artifact-masked fallback in chaotic untrackable zones (explosions, rapid strobes, heavy particles).
    if (reliability < 0.995) {
        vec3 fallback;
        if (uAntiGhostHold != 0) {
            // Crisp narrow-band temporal hold eliminates double-exposure ghosting on anime ink lines.
            float holdT = smoothstep(0.36, 0.64, uAlpha);
            fallback = mix(texture(uPrevFrame, vUv).rgb, texture(uCurrFrame, vUv).rgb, holdT);
        } else {
            // Motion-damped gentle warp preserves smoothness in chaotic live-action water/foliage.
            vec3 dPrev = texture(uPrevFrame, clamp(vUv - uAlpha * velUv * 0.30, vec2(0.0), vec2(1.0))).rgb;
            vec3 dCurr = texture(uCurrFrame, clamp(vUv + (1.0 - uAlpha) * velUv * 0.30, vec2(0.0), vec2(1.0))).rgb;
            fallback = mix(dPrev, dCurr, uAlpha);
        }
        mcColor = mix(fallback, mcColor, reliability);
    }

    fragColor = vec4(mcColor, 1.0);
}
)GLSL";

}  // namespace kiyori::vfi::shaders
