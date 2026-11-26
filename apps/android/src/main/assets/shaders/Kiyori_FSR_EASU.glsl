// Kiyori Built-in Super-Resolution Shader Suite (MIT License)
// Edge-Adaptive Directional Lanczos Spatial Upscaler (FSR EASU-inspired, portable GLES/Vulkan mpv hook).
// Designed for live-action movies, dramas, documentaries, and games with zero oil-painting artifacts.

//!DESC Kiyori-FSR-EASU-Directional-Upscaler
//!HOOK MAIN
//!BIND HOOKED
//!WIDTH OUTPUT.w
//!HEIGHT OUTPUT.h
//!WHEN OUTPUT.w MAIN.w / 1.04 > OUTPUT.h MAIN.h / 1.04 > +

float fsrLuma(vec3 c) {
    return c.g * 0.5 + (c.r + c.b) * 0.25;
}

void fsrAccumulateDir(
    inout vec2 dir,
    inout float len,
    float w,
    float lA,
    float lB,
    float lC,
    float lD,
    float lE
) {
    float dc = lD - lC;
    float cb = lC - lB;
    float lenX = max(abs(dc), abs(cb));
    lenX = (lenX > 1e-5) ? (1.0 / lenX) : 0.0;
    float dirX = lD - lB;
    dir.x += dirX * w;
    lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);
    lenX *= lenX;
    len += lenX * w;

    float ec = lE - lC;
    float ca = lC - lA;
    float lenY = max(abs(ec), abs(ca));
    lenY = (lenY > 1e-5) ? (1.0 / lenY) : 0.0;
    float dirY = lE - lA;
    dir.y += dirY * w;
    lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);
    lenY *= lenY;
    len += lenY * w;
}

void fsrTap(
    inout vec3 aC,
    inout float aW,
    vec2 off,
    vec2 dir,
    vec2 len2,
    float lob,
    float clp,
    vec3 c
) {
    // Rotate sample offset into local edge coordinate frame and apply anisotropic stretch.
    vec2 v;
    v.x = (off.x * dir.x) + (off.y * dir.y);
    v.y = (off.x * (-dir.y)) + (off.y * dir.x);
    v *= len2;
    float d2 = min(dot(v, v), clp);
    // Fast negative-lobe Lanczos2 approximation.
    float wB = (0.4 * d2) - 1.0;
    float wA = (lob * d2) - 1.0;
    wB *= wB;
    wA *= wA;
    wB = (1.5625 * wB) - 0.5625;
    float w = wB * wA;
    aC += c * w;
    aW += w;
}

vec4 hook() {
    vec2 pp = HOOKED_pos * HOOKED_size - vec2(0.5);
    vec2 fp = floor(pp);
    vec2 f = pp - fp;
    vec2 baseUv = (fp + vec2(0.5)) * HOOKED_pt;

    // 12-tap cross footprint:
    //       b c
    //     e f g h
    //     i j k l
    //       n o
    vec3 b = HOOKED_tex(baseUv + vec2( 0.0, -1.0) * HOOKED_pt).rgb;
    vec3 c = HOOKED_tex(baseUv + vec2( 1.0, -1.0) * HOOKED_pt).rgb;
    vec3 e = HOOKED_tex(baseUv + vec2(-1.0,  0.0) * HOOKED_pt).rgb;
    vec3 fC = HOOKED_tex(baseUv + vec2( 0.0,  0.0) * HOOKED_pt).rgb;
    vec3 g = HOOKED_tex(baseUv + vec2( 1.0,  0.0) * HOOKED_pt).rgb;
    vec3 h = HOOKED_tex(baseUv + vec2( 2.0,  0.0) * HOOKED_pt).rgb;
    vec3 i = HOOKED_tex(baseUv + vec2(-1.0,  1.0) * HOOKED_pt).rgb;
    vec3 j = HOOKED_tex(baseUv + vec2( 0.0,  1.0) * HOOKED_pt).rgb;
    vec3 k = HOOKED_tex(baseUv + vec2( 1.0,  1.0) * HOOKED_pt).rgb;
    vec3 l = HOOKED_tex(baseUv + vec2( 2.0,  1.0) * HOOKED_pt).rgb;
    vec3 n = HOOKED_tex(baseUv + vec2( 0.0,  2.0) * HOOKED_pt).rgb;
    vec3 o = HOOKED_tex(baseUv + vec2( 1.0,  2.0) * HOOKED_pt).rgb;

    float lb = fsrLuma(b); float lc = fsrLuma(c);
    float le = fsrLuma(e); float lf = fsrLuma(fC); float lg = fsrLuma(g); float lh = fsrLuma(h);
    float li = fsrLuma(i); float lj = fsrLuma(j);  float lk = fsrLuma(k); float ll = fsrLuma(l);
    float ln = fsrLuma(n); float lo = fsrLuma(o);

    // Bilinearly accumulate dominant edge direction and anisotropy strength over the 4 inner pixels.
    vec2 dir = vec2(0.0);
    float len = 0.0;
    fsrAccumulateDir(dir, len, (1.0 - f.x) * (1.0 - f.y), lb, le, lf, lg, lj);
    fsrAccumulateDir(dir, len, f.x * (1.0 - f.y),         lc, lf, lg, lh, lk);
    fsrAccumulateDir(dir, len, (1.0 - f.x) * f.y,         lf, li, lj, lk, ln);
    fsrAccumulateDir(dir, len, f.x * f.y,                 lg, lj, lk, ll, lo);

    float dirLenSq = dot(dir, dir);
    if (dirLenSq < 1e-8) {
        dir = vec2(1.0, 0.0);
    } else {
        dir *= inversesqrt(dirLenSq);
    }

    len *= 0.5;
    len *= len;
    float stretch = (dir.x * dir.x + dir.y * dir.y) / max(abs(dir.x), abs(dir.y));
    vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);
    float lob = 0.5 + ((0.25 - 0.04) - 0.5) * len;
    float clp = 1.0 / lob;

    vec3 min4 = min(min(fC, g), min(j, k));
    vec3 max4 = max(max(fC, g), max(j, k));

    vec3 aC = vec3(0.0);
    float aW = 0.0;
    fsrTap(aC, aW, vec2( 0.0, -1.0) - f, dir, len2, lob, clp, b);
    fsrTap(aC, aW, vec2( 1.0, -1.0) - f, dir, len2, lob, clp, c);
    fsrTap(aC, aW, vec2(-1.0,  0.0) - f, dir, len2, lob, clp, e);
    fsrTap(aC, aW, vec2( 0.0,  0.0) - f, dir, len2, lob, clp, fC);
    fsrTap(aC, aW, vec2( 1.0,  0.0) - f, dir, len2, lob, clp, g);
    fsrTap(aC, aW, vec2( 2.0,  0.0) - f, dir, len2, lob, clp, h);
    fsrTap(aC, aW, vec2(-1.0,  1.0) - f, dir, len2, lob, clp, i);
    fsrTap(aC, aW, vec2( 0.0,  1.0) - f, dir, len2, lob, clp, j);
    fsrTap(aC, aW, vec2( 1.0,  1.0) - f, dir, len2, lob, clp, k);
    fsrTap(aC, aW, vec2( 2.0,  1.0) - f, dir, len2, lob, clp, l);
    fsrTap(aC, aW, vec2( 0.0,  2.0) - f, dir, len2, lob, clp, n);
    fsrTap(aC, aW, vec2( 1.0,  2.0) - f, dir, len2, lob, clp, o);

    // Anti-ringing clamp strictly prevents overshoot halos along sharp silhouettes.
    vec3 result = clamp(aC / max(aW, 1e-5), min4, max4);
    return vec4(result, 1.0);
}
