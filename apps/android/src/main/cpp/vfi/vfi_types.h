#pragma once

#include <cstdint>

namespace kiyori::vfi {

enum class VfiProfile : int32_t {
    OFF = 0,
    ULTRA = 1,
    BALANCED = 2,
    ANIME = 3,
    CINEMA = 4,
};

enum class VfiMultiplier : int32_t {
    AUTO_TARGET = 0,
    X2 = 2,
    X3 = 3,
    X4 = 4,
    X5 = 5,
};

enum class VfiArtifactMasking : int32_t {
    OFF = 0,
    WEAK = 1,
    MEDIUM = 2,
    STRONG = 3,
};

enum class VfiSceneChangeMode : int32_t {
    REPEAT_CLEAN = 0,
    SOFT_BLEND = 1,
};

enum class VfiBypassReason : int32_t {
    NONE = 0,
    PAUSED = 1,
    FPS_CAP = 2,
    HIGH_SPEED = 3,
    WARMUP = 4,
    UNSUPPORTED = 5,
};

struct VfiConfig {
    VfiProfile profile = VfiProfile::ULTRA;
    VfiMultiplier multiplier = VfiMultiplier::AUTO_TARGET;
    VfiArtifactMasking artifactMasking = VfiArtifactMasking::MEDIUM;
    VfiSceneChangeMode sceneChangeMode = VfiSceneChangeMode::REPEAT_CLEAN;
    int32_t maxOutputFps = 120;
    bool subtitleGuard = true;
    float playbackSpeed = 1.0f;
    // True when mpv is simultaneously executing Super-Resolution shaders (Anime4K/FSR/SSim/CAS).
    // Enables SR-synergy budget scaling and anti-double-sharpening to prevent tearing/ringing.
    bool superResActive = false;
};

struct VfiTelemetry {
    bool active = false;
    float sourceFps = 0.0f;
    float outputFps = 0.0f;
    float gpuTimeMs = 0.0f;
    float targetFps = 0.0f;
    float effectiveMultiplier = 1.0f;
    int64_t interpolatedFrames = 0;
    int64_t sceneCuts = 0;
    int64_t duplicateSkips = 0;
    VfiBypassReason bypassReason = VfiBypassReason::WARMUP;
};

}  // namespace kiyori::vfi
