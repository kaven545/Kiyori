#include "vfi_engine.h"
#include "vfi_shaders.h"

#include <android/log.h>
#include <sys/resource.h>

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstring>

#ifndef GL_TEXTURE_EXTERNAL_OES
#define GL_TEXTURE_EXTERNAL_OES 0x8D65
#endif

namespace kiyori::vfi {

namespace {

constexpr const char* kLogTag = "KiyoriVFI";
#define VFI_LOGI(...) __android_log_print(ANDROID_LOG_INFO, kLogTag, __VA_ARGS__)
#define VFI_LOGW(...) __android_log_print(ANDROID_LOG_WARN, kLogTag, __VA_ARGS__)
#define VFI_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, kLogTag, __VA_ARGS__)

struct SceneStatsLayout {
    float mad;
    float changedRatio;
    uint32_t isSceneCut;
    uint32_t isDuplicate;
    uint32_t sceneCutAccum;
    uint32_t dupSkipAccum;
};

int64_t nowMonotonicNs() {
    using namespace std::chrono;
    return duration_cast<nanoseconds>(steady_clock::now().time_since_epoch()).count();
}

GLuint compileShader(GLenum type, const char* source, std::string& errorOut) {
    GLuint shader = glCreateShader(type);
    if (shader == 0) {
        errorOut = "glCreateShader returned 0";
        return 0;
    }
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint compiled = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
    if (compiled == GL_FALSE) {
        GLint logLen = 0;
        glGetShaderiv(shader, GL_INFO_LOG_LENGTH, &logLen);
        std::string log(static_cast<size_t>(std::max(logLen, 1)), '\0');
        glGetShaderInfoLog(shader, logLen, nullptr, log.data());
        errorOut = "Shader compile failed: " + log;
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

GLuint linkGraphicsProgram(const char* vertSrc, const char* fragSrc, std::string& errorOut) {
    GLuint vs = compileShader(GL_VERTEX_SHADER, vertSrc, errorOut);
    if (!vs) return 0;
    GLuint fs = compileShader(GL_FRAGMENT_SHADER, fragSrc, errorOut);
    if (!fs) {
        glDeleteShader(vs);
        return 0;
    }
    GLuint prog = glCreateProgram();
    glAttachShader(prog, vs);
    glAttachShader(prog, fs);
    glLinkProgram(prog);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint linked = 0;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (linked == GL_FALSE) {
        GLint logLen = 0;
        glGetProgramiv(prog, GL_INFO_LOG_LENGTH, &logLen);
        std::string log(static_cast<size_t>(std::max(logLen, 1)), '\0');
        glGetProgramInfoLog(prog, logLen, nullptr, log.data());
        errorOut = "Graphics program link failed: " + log;
        glDeleteProgram(prog);
        return 0;
    }
    return prog;
}

GLuint linkComputeProgram(const char* compSrc, std::string& errorOut) {
    GLuint cs = compileShader(GL_COMPUTE_SHADER, compSrc, errorOut);
    if (!cs) return 0;
    GLuint prog = glCreateProgram();
    glAttachShader(prog, cs);
    glLinkProgram(prog);
    glDeleteShader(cs);
    GLint linked = 0;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (linked == GL_FALSE) {
        GLint logLen = 0;
        glGetProgramiv(prog, GL_INFO_LOG_LENGTH, &logLen);
        std::string log(static_cast<size_t>(std::max(logLen, 1)), '\0');
        glGetProgramInfoLog(prog, logLen, nullptr, log.data());
        errorOut = "Compute program link failed: " + log;
        glDeleteProgram(prog);
        return 0;
    }
    return prog;
}

GLuint createStorageTexture2D(GLenum internalFormat, int width, int height, GLint filter) {
    GLuint tex = 0;
    glGenTextures(1, &tex);
    glBindTexture(GL_TEXTURE_2D, tex);
    glTexStorage2D(GL_TEXTURE_2D, 1, internalFormat, width, height);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    return tex;
}

void deleteTexIfNonZero(GLuint& tex) {
    if (tex != 0) {
        glDeleteTextures(1, &tex);
        tex = 0;
    }
}

void deleteFboIfNonZero(GLuint& fbo) {
    if (fbo != 0) {
        glDeleteFramebuffers(1, &fbo);
        fbo = 0;
    }
}

void deleteProgIfNonZero(GLuint& prog) {
    if (prog != 0) {
        glDeleteProgram(prog);
        prog = 0;
    }
}

float artifactSensitivityFor(VfiArtifactMasking masking, VfiProfile profile) {
    float base = 0.58f;
    switch (masking) {
        case VfiArtifactMasking::OFF:    base = 0.0f; break;
        case VfiArtifactMasking::WEAK:   base = 0.30f; break;
        case VfiArtifactMasking::MEDIUM: base = 0.60f; break;
        case VfiArtifactMasking::STRONG: base = 0.90f; break;
    }
    if (profile == VfiProfile::CINEMA && base > 0.0f) {
        base = std::min(1.0f, base + 0.12f);
    } else if (profile == VfiProfile::ANIME && base > 0.0f) {
        // Anime sharp ink edges benefit from slightly tighter artifact suppression in chaotic bursts.
        base = std::min(1.0f, base + 0.06f);
    }
    return base;
}

// Softly snaps jittery OS SurfaceTexture arrival intervals to canonical video rates when within 2.8%.
double snapCanonicalIntervalNs(double intervalNs) {
    static constexpr double kStandardRates[] = {
        23.976023976, 24.0, 25.0, 29.97002997, 30.0, 48.0, 50.0, 59.94005994, 60.0
    };
    double fps = 1e9 / std::max(intervalNs, 1e6);
    for (double rate : kStandardRates) {
        if (std::abs(fps - rate) / rate < 0.028) {
            return 1e9 / rate;
        }
    }
    return intervalNs;
}

}  // namespace

VfiEngine::VfiEngine(JavaVM* vm, ANativeWindow* outputWindow, int width, int height, const VfiConfig& config)
    : jvm_(vm),
      outputWindow_(outputWindow),
      pendingWidth_(std::max(width, 2)),
      pendingHeight_(std::max(height, 2)),
      config_(config) {
    if (outputWindow_ != nullptr) {
        ANativeWindow_acquire(outputWindow_);
    }
}

VfiEngine::~VfiEngine() {
    stop();
    if (outputWindow_ != nullptr) {
        ANativeWindow_release(outputWindow_);
        outputWindow_ = nullptr;
    }
}

bool VfiEngine::start(std::string& errorOut) {
    renderThread_ = std::thread(&VfiEngine::renderLoop, this);
    std::unique_lock<std::mutex> lock(mutex_);
    cv_.wait(lock, [this]() { return initDone_; });
    if (!initOk_) {
        errorOut = initError_;
        lock.unlock();
        if (renderThread_.joinable()) {
            renderThread_.join();
        }
        return false;
    }
    return true;
}

void VfiEngine::stop() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stopRequested_ = true;
    }
    cv_.notify_all();
    if (renderThread_.joinable()) {
        renderThread_.join();
    }
}

void VfiEngine::bindSurfaceTexture(
    jobject surfaceTextureGlobalRef,
    jmethodID updateTexImageMid,
    jmethodID getTransformMatrixMid,
    jmethodID getTimestampMid) {
    std::lock_guard<std::mutex> lock(mutex_);
    surfaceTextureRef_ = surfaceTextureGlobalRef;
    updateTexImageMid_ = updateTexImageMid;
    getTransformMatrixMid_ = getTransformMatrixMid;
    getTimestampMid_ = getTimestampMid;
    cv_.notify_all();
}

void VfiEngine::notifyFrameAvailable() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        pendingFrameCount_ += 1;
    }
    cv_.notify_one();
}

void VfiEngine::resize(int width, int height) {
    if (width < 2 || height < 2) return;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (width == pendingWidth_ && height == pendingHeight_ && !pendingResize_) {
            return;
        }
        pendingWidth_ = width;
        pendingHeight_ = height;
        pendingResize_ = true;
    }
    cv_.notify_all();
}

void VfiEngine::updateConfig(const VfiConfig& config) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        bool analysisChanged =
            (config.profile != config_.profile) ||
            (config.superResActive != config_.superResActive) ||
            (config.maxOutputFps != config_.maxOutputFps);
        config_ = config;
        if (analysisChanged) {
            pendingAnalysisRealloc_ = true;
        }
    }
    cv_.notify_all();
}

void VfiEngine::setPaused(bool paused) {
    // Only mutate mutex-protected paused_ flag; render thread owns and clears its own subframe queue
    // to eliminate cross-thread data races.
    {
        std::lock_guard<std::mutex> lock(mutex_);
        paused_ = paused;
    }
    cv_.notify_all();
}

void VfiEngine::resetTemporalState() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        pendingReset_ = true;
    }
    cv_.notify_all();
}

VfiTelemetry VfiEngine::readTelemetry() const {
    std::lock_guard<std::mutex> lock(telemetryMutex_);
    return telemetry_;
}

void VfiEngine::computeAnalysisSize(
    int displayW,
    int displayH,
    const VfiConfig& cfg,
    int& outW,
    int& outH,
    int& outLevels) const {
    int maxLongEdge = 960;
    int levels = 4;
    // Smart SR + VFI Synergy Sizing:
    // When Super-Resolution shaders (e.g. 9-pass Anime4K Ultra) are simultaneously running in mpv
    // at high refresh caps, keeping 5 full pyramid scales while trimming L0 bandwidth by ~30% prevents
    // GPU queue overrun and frame-pacing collapse with zero perceptible flow accuracy loss (thanks to
    // VFI v3 edge-snapped full-res flow upsampling in Stage 7).
    bool highLoadSynergy = cfg.superResActive && cfg.maxOutputFps >= 90;
    switch (cfg.profile) {
        case VfiProfile::ULTRA:
            maxLongEdge = highLoadSynergy ? 1088 : 1280;
            levels = 5;
            break;
        case VfiProfile::ANIME:
            maxLongEdge = highLoadSynergy ? 960 : 1152;
            levels = 5;
            break;
        case VfiProfile::BALANCED:
            maxLongEdge = highLoadSynergy ? 832 : 960;
            levels = 4;
            break;
        case VfiProfile::CINEMA:
        case VfiProfile::OFF:
            maxLongEdge = highLoadSynergy ? 896 : 960;
            levels = 4;
            break;
    }
    int longEdge = std::max(displayW, displayH);
    float scale = (longEdge > maxLongEdge) ? (static_cast<float>(maxLongEdge) / static_cast<float>(longEdge)) : 1.0f;
    outW = std::max(64, (static_cast<int>(std::round(displayW * scale)) / 16) * 16);
    outH = std::max(64, (static_cast<int>(std::round(displayH * scale)) / 16) * 16);
    outLevels = std::min(levels, kMaxPyramidLevels);
}

bool VfiEngine::initEglAndGl(std::string& errorOut) {
    eglDisplay_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (eglDisplay_ == EGL_NO_DISPLAY) {
        errorOut = "eglGetDisplay failed";
        return false;
    }
    EGLint major = 0, minor = 0;
    if (!eglInitialize(eglDisplay_, &major, &minor)) {
        errorOut = "eglInitialize failed";
        return false;
    }

    const EGLint configAttribs[] = {
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8,
        EGL_NONE,
    };
    EGLConfig eglConfig = nullptr;
    EGLint numConfigs = 0;
    if (!eglChooseConfig(eglDisplay_, configAttribs, &eglConfig, 1, &numConfigs) || numConfigs < 1) {
        errorOut = "eglChooseConfig failed for OpenGL ES 3";
        return false;
    }

    const EGLint ctxAttribs32[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 2, EGL_NONE};
    const EGLint ctxAttribs31[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 1, EGL_NONE};
    eglContext_ = eglCreateContext(eglDisplay_, eglConfig, EGL_NO_CONTEXT, ctxAttribs32);
    if (eglContext_ == EGL_NO_CONTEXT) {
        eglContext_ = eglCreateContext(eglDisplay_, eglConfig, EGL_NO_CONTEXT, ctxAttribs31);
    }
    if (eglContext_ == EGL_NO_CONTEXT) {
        errorOut = "eglCreateContext failed (OpenGL ES 3.1+ required)";
        return false;
    }

    eglSurface_ = eglCreateWindowSurface(eglDisplay_, eglConfig, outputWindow_, nullptr);
    if (eglSurface_ == EGL_NO_SURFACE) {
        errorOut = "eglCreateWindowSurface failed";
        return false;
    }

    if (!eglMakeCurrent(eglDisplay_, eglSurface_, eglSurface_, eglContext_)) {
        errorOut = "eglMakeCurrent failed";
        return false;
    }

    // Disable blocking swap interval so eglPresentationTimeANDROID controls exact multi-phase pacing.
    eglSwapInterval(eglDisplay_, 0);
    eglPresentationTimeANDROID_ = reinterpret_cast<PFNEGLPRESENTATIONTIMEANDROIDPROC>(
        eglGetProcAddress("eglPresentationTimeANDROID"));

    const char* glRenderer = reinterpret_cast<const char*>(glGetString(GL_RENDERER));
    const char* glVersion = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    VFI_LOGI("EGL/GLES v3 phase-exact anti-tear VFI initialized: %s | %s | eglPresentationTime=%d",
             glRenderer ? glRenderer : "unknown",
             glVersion ? glVersion : "unknown",
             eglPresentationTimeANDROID_ != nullptr ? 1 : 0);

    if (!compilePrograms(errorOut)) {
        return false;
    }
    cacheUniformLocations();

    glGenVertexArrays(1, &emptyVao_);
    glBindVertexArray(emptyVao_);

    GLuint oesTex = 0;
    glGenTextures(1, &oesTex);
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, oesTex);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    oesTextureId_.store(oesTex, std::memory_order_release);

    glGenBuffers(1, &sceneStatsSsbo_);
    glBindBuffer(GL_SHADER_STORAGE_BUFFER, sceneStatsSsbo_);
    SceneStatsLayout initialStats{};
    glBufferData(GL_SHADER_STORAGE_BUFFER, sizeof(SceneStatsLayout), &initialStats, GL_DYNAMIC_COPY);
    glBindBuffer(GL_SHADER_STORAGE_BUFFER, 0);

    glGenBuffers(1, &statsReadbackBuf_);
    glBindBuffer(GL_COPY_WRITE_BUFFER, statsReadbackBuf_);
    glBufferData(GL_COPY_WRITE_BUFFER, sizeof(SceneStatsLayout), &initialStats, GL_STREAM_READ);
    glBindBuffer(GL_COPY_WRITE_BUFFER, 0);

    allocateFrameBuffers(pendingWidth_, pendingHeight_);
    allocateAnalysisResources(config_);
    return true;
}

bool VfiEngine::compilePrograms(std::string& errorOut) {
    progOesImport_ = linkGraphicsProgram(shaders::kFullscreenVert, shaders::kOesImportFrag, errorOut);
    if (!progOesImport_) return false;
    progBlitDirect_ = linkGraphicsProgram(shaders::kFullscreenVert, shaders::kBlitDirectFrag, errorOut);
    if (!progBlitDirect_) return false;
    progSynthesize_ = linkGraphicsProgram(shaders::kFullscreenVert, shaders::kSynthesizeFrag, errorOut);
    if (!progSynthesize_) return false;

    progLumaGrad_ = linkComputeProgram(shaders::kLumaGradComp, errorOut);
    if (!progLumaGrad_) return false;
    progPyramidDown_ = linkComputeProgram(shaders::kPyramidDownComp, errorOut);
    if (!progPyramidDown_) return false;
    progSceneDiff_ = linkComputeProgram(shaders::kSceneDiffComp, errorOut);
    if (!progSceneDiff_) return false;
    progFlowEst_ = linkComputeProgram(shaders::kFlowEstComp, errorOut);
    if (!progFlowEst_) return false;
    progFlowFilter_ = linkComputeProgram(shaders::kFlowFilterComp, errorOut);
    if (!progFlowFilter_) return false;
    progFlowOccMap_ = linkComputeProgram(shaders::kFlowOccMapComp, errorOut);
    if (!progFlowOccMap_) return false;
    progFlowPhaseProject_ = linkComputeProgram(shaders::kFlowPhaseProjectComp, errorOut);
    if (!progFlowPhaseProject_) return false;

    return true;
}

void VfiEngine::cacheUniformLocations() {
    u_.oesTex = glGetUniformLocation(progOesImport_, "uOesTex");
    u_.oesMatrix = glGetUniformLocation(progOesImport_, "uTexMatrix");

    u_.blitFrame = glGetUniformLocation(progBlitDirect_, "uFrame");

    u_.lumaSrc = glGetUniformLocation(progLumaGrad_, "uSrcFrame");
    u_.lumaOutSize = glGetUniformLocation(progLumaGrad_, "uOutSize");

    u_.pyrSrcLevel = glGetUniformLocation(progPyramidDown_, "uSrcLevel");
    u_.pyrSrcChroma = glGetUniformLocation(progPyramidDown_, "uSrcChroma");
    u_.pyrDstSize = glGetUniformLocation(progPyramidDown_, "uDstSize");

    u_.diffPrevCoarse = glGetUniformLocation(progSceneDiff_, "uPrevCoarse");
    u_.diffCurrCoarse = glGetUniformLocation(progSceneDiff_, "uCurrCoarse");
    u_.diffPrevChroma = glGetUniformLocation(progSceneDiff_, "uPrevChromaCoarse");
    u_.diffCurrChroma = glGetUniformLocation(progSceneDiff_, "uCurrChromaCoarse");
    u_.diffSceneMadTh = glGetUniformLocation(progSceneDiff_, "uSceneCutMadThreshold");
    u_.diffSceneRatioTh = glGetUniformLocation(progSceneDiff_, "uSceneCutRatioThreshold");
    u_.diffDupMadTh = glGetUniformLocation(progSceneDiff_, "uDuplicateMadThreshold");
    u_.diffDupMaxTh = glGetUniformLocation(progSceneDiff_, "uDuplicateMaxThreshold");

    u_.flowPrevPyr = glGetUniformLocation(progFlowEst_, "uPrevPyr");
    u_.flowCurrPyr = glGetUniformLocation(progFlowEst_, "uCurrPyr");
    u_.flowCoarse = glGetUniformLocation(progFlowEst_, "uCoarseFlow");
    u_.flowPrevChroma = glGetUniformLocation(progFlowEst_, "uPrevChroma");
    u_.flowCurrChroma = glGetUniformLocation(progFlowEst_, "uCurrChroma");
    u_.flowLevelSize = glGetUniformLocation(progFlowEst_, "uLevelSize");
    u_.flowIsCoarsest = glGetUniformLocation(progFlowEst_, "uIsCoarsest");
    u_.flowHasTemporalPrior = glGetUniformLocation(progFlowEst_, "uHasTemporalPrior");
    u_.flowSearchRadius = glGetUniformLocation(progFlowEst_, "uSearchRadius");
    u_.flowRefineIters = glGetUniformLocation(progFlowEst_, "uRefineIters");
    u_.flowZeroPrior = glGetUniformLocation(progFlowEst_, "uZeroPriorPenalty");
    u_.flowFullPatch = glGetUniformLocation(progFlowEst_, "uFullPatch");

    u_.filtRawFlow = glGetUniformLocation(progFlowFilter_, "uRawFlow");
    u_.filtPrevPyr = glGetUniformLocation(progFlowFilter_, "uPrevPyr");
    u_.filtCurrPyr = glGetUniformLocation(progFlowFilter_, "uCurrPyr");
    u_.filtPrevChroma = glGetUniformLocation(progFlowFilter_, "uPrevChroma");
    u_.filtCurrChroma = glGetUniformLocation(progFlowFilter_, "uCurrChroma");
    u_.filtLevelSize = glGetUniformLocation(progFlowFilter_, "uLevelSize");
    u_.filtEdgeSigma = glGetUniformLocation(progFlowFilter_, "uEdgeSigma");
    u_.filtStride = glGetUniformLocation(progFlowFilter_, "uStride");
    u_.filtEdgeBarrier = glGetUniformLocation(progFlowFilter_, "uEdgeBarrier");

    u_.occFlowL0 = glGetUniformLocation(progFlowOccMap_, "uFlowL0");
    u_.occPrevL0 = glGetUniformLocation(progFlowOccMap_, "uPrevL0");
    u_.occCurrL0 = glGetUniformLocation(progFlowOccMap_, "uCurrL0");
    u_.occPrevChromaL0 = glGetUniformLocation(progFlowOccMap_, "uPrevChromaL0");
    u_.occCurrChromaL0 = glGetUniformLocation(progFlowOccMap_, "uCurrChromaL0");
    u_.occLevelSize = glGetUniformLocation(progFlowOccMap_, "uLevelSize");
    u_.occSubtitleGuard = glGetUniformLocation(progFlowOccMap_, "uSubtitleGuard");
    u_.occAnimeLineBoost = glGetUniformLocation(progFlowOccMap_, "uAnimeLineBoost");

    u_.phaseFlowL0 = glGetUniformLocation(progFlowPhaseProject_, "uFlowL0");
    u_.phasePrevL0 = glGetUniformLocation(progFlowPhaseProject_, "uPrevL0");
    u_.phaseCurrL0 = glGetUniformLocation(progFlowPhaseProject_, "uCurrL0");
    u_.phasePrevChromaL0 = glGetUniformLocation(progFlowPhaseProject_, "uPrevChromaL0");
    u_.phaseCurrChromaL0 = glGetUniformLocation(progFlowPhaseProject_, "uCurrChromaL0");
    u_.phaseNativeMeta = glGetUniformLocation(progFlowPhaseProject_, "uNativeMeta");
    u_.phaseLevelSize = glGetUniformLocation(progFlowPhaseProject_, "uLevelSize");
    u_.phaseAlpha = glGetUniformLocation(progFlowPhaseProject_, "uAlpha");
    u_.phaseArtifactSens = glGetUniformLocation(progFlowPhaseProject_, "uArtifactSensitivity");
    u_.phaseAnimeMode = glGetUniformLocation(progFlowPhaseProject_, "uAnimeMode");

    u_.synPrevFrame = glGetUniformLocation(progSynthesize_, "uPrevFrame");
    u_.synCurrFrame = glGetUniformLocation(progSynthesize_, "uCurrFrame");
    u_.synPhaseVel = glGetUniformLocation(progSynthesize_, "uPhaseVel");
    u_.synPhaseMeta = glGetUniformLocation(progSynthesize_, "uPhaseMeta");
    u_.synFullInvSize = glGetUniformLocation(progSynthesize_, "uFullInvSize");
    u_.synAnalysisSize = glGetUniformLocation(progSynthesize_, "uAnalysisSize");
    u_.synSceneChangeMode = glGetUniformLocation(progSynthesize_, "uSceneChangeMode");
    u_.synSharpness = glGetUniformLocation(progSynthesize_, "uSharpness");
    u_.synAlpha = glGetUniformLocation(progSynthesize_, "uAlpha");
    u_.synAntiGhostHold = glGetUniformLocation(progSynthesize_, "uAntiGhostHold");
}

void VfiEngine::allocateFrameBuffers(int width, int height) {
    int safeW = std::max(width, 2);
    int safeH = std::max(height, 2);
    if (frameBuffersReady_ && safeW == surfaceWidth_ && safeH == surfaceHeight_) {
        return;
    }
    releaseFrameBuffers();
    surfaceWidth_ = safeW;
    surfaceHeight_ = safeH;

    for (int i = 0; i < 2; ++i) {
        frameTex_[i] = createStorageTexture2D(GL_RGBA8, surfaceWidth_, surfaceHeight_, GL_LINEAR);
        glGenFramebuffers(1, &frameFbo_[i]);
        glBindFramebuffer(GL_FRAMEBUFFER, frameFbo_[i]);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, frameTex_[i], 0);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);

    frameBuffersReady_ = true;
    ingestedFrames_ = 0;
    pyramidValidForSlot_[0] = false;
    pyramidValidForSlot_[1] = false;
    hasTemporalPrior_ = false;
    clearPendingQueue();
    phaseAccum_ = 0.0;
    lastRatio_ = 0.0;
    VFI_LOGI("Allocated VFI v3 frame ring: display=%dx%d", surfaceWidth_, surfaceHeight_);
}

void VfiEngine::releaseFrameBuffers() {
    for (int i = 0; i < 2; ++i) {
        deleteFboIfNonZero(frameFbo_[i]);
        deleteTexIfNonZero(frameTex_[i]);
    }
    frameBuffersReady_ = false;
}

void VfiEngine::allocateAnalysisResources(const VfiConfig& cfg) {
    int targetW = 0, targetH = 0, targetLevels = 4;
    computeAnalysisSize(surfaceWidth_, surfaceHeight_, cfg, targetW, targetH, targetLevels);
    if (analysisReady_ && targetW == analysisWidth_ && targetH == analysisHeight_ && targetLevels == pyramidLevels_) {
        return;
    }
    releaseAnalysisResources();
    analysisWidth_ = targetW;
    analysisHeight_ = targetH;
    pyramidLevels_ = targetLevels;

    int lw = analysisWidth_;
    int lh = analysisHeight_;
    for (int lvl = 0; lvl < pyramidLevels_; ++lvl) {
        pyramid_[lvl].width = lw;
        pyramid_[lvl].height = lh;
        pyramid_[lvl].lumaTex[0] = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].lumaTex[1] = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].chromaTex[0] = createStorageTexture2D(GL_RGBA8, lw, lh, GL_LINEAR);
        pyramid_[lvl].chromaTex[1] = createStorageTexture2D(GL_RGBA8, lw, lh, GL_LINEAR);
        pyramid_[lvl].rawFlowTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].filteredFlowTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        lw = std::max(16, (lw + 1) / 2);
        lh = std::max(16, (lh + 1) / 2);
    }

    int coarsest = pyramidLevels_ - 1;
    temporalCoarseFlowTex_ = createStorageTexture2D(
        GL_RGBA16F, pyramid_[coarsest].width, pyramid_[coarsest].height, GL_LINEAR);
    nativeMetaTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);
    phaseVelTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);
    phaseMetaTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);

    analysisReady_ = true;
    // Preserve frameTex_[2] and ingestedFrames_ so profile hot-switch NEVER blacks out paused video!
    pyramidValidForSlot_[0] = false;
    pyramidValidForSlot_[1] = false;
    hasTemporalPrior_ = false;
    clearPendingQueue();
    VFI_LOGI("Allocated VFI v3 analysis pyramid: analysis=%dx%d levels=%d srSynergy=%d",
             analysisWidth_, analysisHeight_, pyramidLevels_, cfg.superResActive ? 1 : 0);
}

void VfiEngine::releaseAnalysisResources() {
    for (int lvl = 0; lvl < kMaxPyramidLevels; ++lvl) {
        deleteTexIfNonZero(pyramid_[lvl].lumaTex[0]);
        deleteTexIfNonZero(pyramid_[lvl].lumaTex[1]);
        deleteTexIfNonZero(pyramid_[lvl].chromaTex[0]);
        deleteTexIfNonZero(pyramid_[lvl].chromaTex[1]);
        deleteTexIfNonZero(pyramid_[lvl].rawFlowTex);
        deleteTexIfNonZero(pyramid_[lvl].filteredFlowTex);
        pyramid_[lvl].width = 0;
        pyramid_[lvl].height = 0;
    }
    deleteTexIfNonZero(temporalCoarseFlowTex_);
    deleteTexIfNonZero(nativeMetaTex_);
    deleteTexIfNonZero(phaseVelTex_);
    deleteTexIfNonZero(phaseMetaTex_);
    analysisReady_ = false;
    hasTemporalPrior_ = false;
}

void VfiEngine::shutdownEglAndGl() {
    if (statsReadbackFence_ != nullptr) {
        glDeleteSync(statsReadbackFence_);
        statsReadbackFence_ = nullptr;
    }
    releaseAnalysisResources();
    releaseFrameBuffers();
    GLuint oes = oesTextureId_.exchange(0, std::memory_order_acq_rel);
    if (oes != 0) {
        glDeleteTextures(1, &oes);
    }
    if (sceneStatsSsbo_ != 0) {
        glDeleteBuffers(1, &sceneStatsSsbo_);
        sceneStatsSsbo_ = 0;
    }
    if (statsReadbackBuf_ != 0) {
        glDeleteBuffers(1, &statsReadbackBuf_);
        statsReadbackBuf_ = 0;
    }
    if (emptyVao_ != 0) {
        glDeleteVertexArrays(1, &emptyVao_);
        emptyVao_ = 0;
    }
    deleteProgIfNonZero(progOesImport_);
    deleteProgIfNonZero(progBlitDirect_);
    deleteProgIfNonZero(progSynthesize_);
    deleteProgIfNonZero(progLumaGrad_);
    deleteProgIfNonZero(progPyramidDown_);
    deleteProgIfNonZero(progSceneDiff_);
    deleteProgIfNonZero(progFlowEst_);
    deleteProgIfNonZero(progFlowFilter_);
    deleteProgIfNonZero(progFlowOccMap_);
    deleteProgIfNonZero(progFlowPhaseProject_);

    if (eglDisplay_ != EGL_NO_DISPLAY) {
        eglMakeCurrent(eglDisplay_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (eglSurface_ != EGL_NO_SURFACE) {
            eglDestroySurface(eglDisplay_, eglSurface_);
            eglSurface_ = EGL_NO_SURFACE;
        }
        if (eglContext_ != EGL_NO_CONTEXT) {
            eglDestroyContext(eglDisplay_, eglContext_);
            eglContext_ = EGL_NO_CONTEXT;
        }
        eglTerminate(eglDisplay_);
        eglDisplay_ = EGL_NO_DISPLAY;
    }
}

void VfiEngine::clearPendingQueue() {
    queueHead_ = 0;
    queueCount_ = 0;
}

bool VfiEngine::ingestNextOesFrame(JNIEnv* env, int64_t& outArrivalNs, int64_t& outFrameTimestampNs) {
    jobject stRef = nullptr;
    jmethodID updateMid = nullptr;
    jmethodID matrixMid = nullptr;
    jmethodID timestampMid = nullptr;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stRef = surfaceTextureRef_;
        updateMid = updateTexImageMid_;
        matrixMid = getTransformMatrixMid_;
        timestampMid = getTimestampMid_;
    }
    if (stRef == nullptr || updateMid == nullptr || matrixMid == nullptr) {
        return false;
    }

    env->CallVoidMethod(stRef, updateMid);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    if (texMatrixArray_ == nullptr) {
        jfloatArray local = env->NewFloatArray(16);
        texMatrixArray_ = reinterpret_cast<jfloatArray>(env->NewGlobalRef(local));
        env->DeleteLocalRef(local);
    }
    env->CallVoidMethod(stRef, matrixMid, texMatrixArray_);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return false;
    }
    env->GetFloatArrayRegion(texMatrixArray_, 0, 16, texMatrix_);

    int64_t surfaceTs = 0;
    if (timestampMid != nullptr) {
        surfaceTs = static_cast<int64_t>(env->CallLongMethod(stRef, timestampMid));
        if (env->ExceptionCheck()) {
            env->ExceptionClear();
            surfaceTs = 0;
        }
    }
    outArrivalNs = nowMonotonicNs();
    outFrameTimestampNs = surfaceTs;

    int writeSlot = (ingestedFrames_ == 0) ? 0 : (1 - currentSlot_);
    glBindFramebuffer(GL_FRAMEBUFFER, frameFbo_[writeSlot]);
    glViewport(0, 0, surfaceWidth_, surfaceHeight_);
    glDisable(GL_BLEND);
    glDisable(GL_DEPTH_TEST);
    glUseProgram(progOesImport_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_EXTERNAL_OES, oesTextureId_.load(std::memory_order_relaxed));
    glUniform1i(u_.oesTex, 0);
    glUniformMatrix4fv(u_.oesMatrix, 1, GL_FALSE, texMatrix_);
    glBindVertexArray(emptyVao_);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);

    currentSlot_ = writeSlot;
    pyramidValidForSlot_[writeSlot] = false;
    ingestedFrames_ += 1;
    return true;
}

void VfiEngine::buildPyramidForSlot(int frameSlot, int pyrBank) {
    auto dispatch2D = [](int w, int h) {
        glDispatchCompute(static_cast<GLuint>((w + 15) / 16), static_cast<GLuint>((h + 15) / 16), 1u);
    };

    // 1. Anti-aliased 4x4 box/tent Luma + Shared-Memory 3x3 Scharr Grad + Chroma at L0.
    glUseProgram(progLumaGrad_);
    glUniform2i(u_.lumaOutSize, analysisWidth_, analysisHeight_);
    glUniform1i(u_.lumaSrc, 0);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, frameTex_[frameSlot]);
    glBindImageTexture(0, pyramid_[0].lumaTex[pyrBank], 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glBindImageTexture(1, pyramid_[0].chromaTex[pyrBank], 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA8);
    dispatch2D(analysisWidth_, analysisHeight_);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

    // 2. Gaussian-tent downsampling L1 .. L_{levels-1}.
    glUseProgram(progPyramidDown_);
    glUniform1i(u_.pyrSrcLevel, 0);
    glUniform1i(u_.pyrSrcChroma, 1);
    for (int lvl = 1; lvl < pyramidLevels_; ++lvl) {
        glUniform2i(u_.pyrDstSize, pyramid_[lvl].width, pyramid_[lvl].height);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].lumaTex[pyrBank]);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].chromaTex[pyrBank]);
        glBindImageTexture(0, pyramid_[lvl].lumaTex[pyrBank], 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        glBindImageTexture(1, pyramid_[lvl].chromaTex[pyrBank], 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA8);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
    }

    pyramidValidForSlot_[frameSlot] = true;
}

void VfiEngine::runOpticalFlowPipeline(int prevBank, int currBank, const VfiConfig& cfg) {
    auto dispatch2D = [](int w, int h) {
        glDispatchCompute(static_cast<GLuint>((w + 15) / 16), static_cast<GLuint>((h + 15) / 16), 1u);
    };

    // Ping-pong reuse: only build the pyramid for slots that don't already have one cached!
    if (!pyramidValidForSlot_[prevBank]) {
        buildPyramidForSlot(prevBank, prevBank);
    }
    if (!pyramidValidForSlot_[currBank]) {
        buildPyramidForSlot(currBank, currBank);
    }

    // 3. GPU-side Scene-Cut & Local-Motion-Safe Duplicate-Frame detection on coarsest level.
    int coarsest = pyramidLevels_ - 1;
    glUseProgram(progSceneDiff_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].lumaTex[prevBank]);
    glUniform1i(u_.diffPrevCoarse, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].lumaTex[currBank]);
    glUniform1i(u_.diffCurrCoarse, 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].chromaTex[prevBank]);
    glUniform1i(u_.diffPrevChroma, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].chromaTex[currBank]);
    glUniform1i(u_.diffCurrChroma, 3);

    bool isAnime = (cfg.profile == VfiProfile::ANIME);
    float sceneMadTh = isAnime ? 0.155f : 0.195f;
    float sceneRatioTh = isAnime ? 0.48f : 0.56f;
    float dupMadTh = isAnime ? 0.0040f : 0.0022f;
    float dupMaxTh = isAnime ? 0.030f : 0.022f;
    glUniform1f(u_.diffSceneMadTh, sceneMadTh);
    glUniform1f(u_.diffSceneRatioTh, sceneRatioTh);
    glUniform1f(u_.diffDupMadTh, dupMadTh);
    glUniform1f(u_.diffDupMaxTh, dupMaxTh);
    glDispatchCompute(1, 1, 1);
    glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

    // 4. Coarse-to-Fine Bidirectional Optical Flow + 2-Pass Vector-Medoid Edge-Barrier Regularization.
    int refineIters = (cfg.profile == VfiProfile::ULTRA || isAnime) ? 3 : 2;
    float zeroPenalty = isAnime ? 0.0046f : 0.0030f;
    float edgeSigma = isAnime ? 0.058f : 0.088f;
    float edgeBarrier = isAnime ? 2.4f : 1.5f;

    for (int lvl = coarsest; lvl >= 0; --lvl) {
        // Coarsest radius=8 (8->4->2->1) covers +/-240 analysis px (~25% of full screen width!).
        int searchRadius = (lvl == coarsest) ? 8 : ((lvl >= 2) ? 2 : 1);
        // 9-point 3x3 structure patch on L1..coarsest eliminates diagonal anime line sliding at minimal cost.
        int fullPatch = (lvl >= 1) ? 1 : 0;

        glUseProgram(progFlowEst_);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].lumaTex[prevBank]);
        glUniform1i(u_.flowPrevPyr, 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].lumaTex[currBank]);
        glUniform1i(u_.flowCurrPyr, 1);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D,
                      (lvl == coarsest) ? temporalCoarseFlowTex_ : pyramid_[lvl + 1].filteredFlowTex);
        glUniform1i(u_.flowCoarse, 2);
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].chromaTex[prevBank]);
        glUniform1i(u_.flowPrevChroma, 3);
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].chromaTex[currBank]);
        glUniform1i(u_.flowCurrChroma, 4);
        glBindImageTexture(0, pyramid_[lvl].rawFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);

        glUniform2i(u_.flowLevelSize, pyramid_[lvl].width, pyramid_[lvl].height);
        glUniform1i(u_.flowIsCoarsest, (lvl == coarsest) ? 1 : 0);
        glUniform1i(u_.flowHasTemporalPrior, (lvl == coarsest && hasTemporalPrior_) ? 1 : 0);
        glUniform1i(u_.flowSearchRadius, searchRadius);
        glUniform1i(u_.flowRefineIters, refineIters);
        glUniform1f(u_.flowZeroPrior, zeroPenalty);
        glUniform1i(u_.flowFullPatch, fullPatch);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

        // Pass 1: stride=1 Vector-Medoid despeckling + Edge-Barrier Joint Bilateral filter.
        glUseProgram(progFlowFilter_);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].rawFlowTex);
        glUniform1i(u_.filtRawFlow, 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].lumaTex[prevBank]);
        glUniform1i(u_.filtPrevPyr, 1);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].lumaTex[currBank]);
        glUniform1i(u_.filtCurrPyr, 2);
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].chromaTex[prevBank]);
        glUniform1i(u_.filtPrevChroma, 3);
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].chromaTex[currBank]);
        glUniform1i(u_.filtCurrChroma, 4);
        glBindImageTexture(0, pyramid_[lvl].filteredFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        glUniform2i(u_.filtLevelSize, pyramid_[lvl].width, pyramid_[lvl].height);
        glUniform1f(u_.filtEdgeSigma, edgeSigma);
        glUniform1i(u_.filtStride, 1);
        glUniform1f(u_.filtEdgeBarrier, edgeBarrier);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

        // Pass 2 (wide-stride=2 color-guided propagation) fills flat anime color blocks cleanly
        // without crossing ink lines, using rawFlowTex as scratch and swapping handles (zero extra VRAM).
        bool runSecondPass = (lvl == 0 && (isAnime || cfg.profile == VfiProfile::ULTRA)) ||
                             (lvl == 1) ||
                             (lvl == coarsest);
        if (runSecondPass) {
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].filteredFlowTex);
            glBindImageTexture(0, pyramid_[lvl].rawFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
            glUniform1i(u_.filtStride, 2);
            dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
            glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
            std::swap(pyramid_[lvl].rawFlowTex, pyramid_[lvl].filteredFlowTex);
        }

        // Save coarsest filtered flow into temporalCoarseFlowTex_ by swapping textures (zero copy!).
        if (lvl == coarsest) {
            // Copy coarsest filtered flow to temporalCoarseFlowTex_ via reuse? No, lvl+1 reads filteredFlowTex
            // right on the next iteration (lvl = coarsest - 1)! So keep filteredFlowTex intact and copy
            // after loop OR use glCopyImageSubData (core ES 3.2, fallback skip on ES 3.1).
        }
    }

    // Preserve coarsest filtered flow as temporal prior for the next frame pair (zero stall).
    // Swap temporalCoarseFlowTex_ with coarsest filteredFlowTex after pyramid_[coarsest-1] has consumed it.
    std::swap(temporalCoarseFlowTex_, pyramid_[coarsest].filteredFlowTex);
    hasTemporalPrior_ = true;

    // 5. Stage 6A: Compute Native-Frame Occlusion Maps + Motion Discontinuity Edge + Dilated Subtitle Guard.
    glUseProgram(progFlowOccMap_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].filteredFlowTex);
    glUniform1i(u_.occFlowL0, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].lumaTex[prevBank]);
    glUniform1i(u_.occPrevL0, 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].lumaTex[currBank]);
    glUniform1i(u_.occCurrL0, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].chromaTex[prevBank]);
    glUniform1i(u_.occPrevChromaL0, 3);
    glActiveTexture(GL_TEXTURE4);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].chromaTex[currBank]);
    glUniform1i(u_.occCurrChromaL0, 4);
    glBindImageTexture(0, nativeMetaTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glUniform2i(u_.occLevelSize, analysisWidth_, analysisHeight_);
    glUniform1i(u_.occSubtitleGuard, cfg.subtitleGuard ? 1 : 0);
    glUniform1f(u_.occAnimeLineBoost, isAnime ? 1.0f : 0.0f);
    dispatch2D(analysisWidth_, analysisHeight_);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
}

void VfiEngine::runPhaseProjection(int prevBank, int currBank, float alpha, const VfiConfig& cfg) {
    glUseProgram(progFlowPhaseProject_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].filteredFlowTex);
    glUniform1i(u_.phaseFlowL0, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].lumaTex[prevBank]);
    glUniform1i(u_.phasePrevL0, 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].lumaTex[currBank]);
    glUniform1i(u_.phaseCurrL0, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].chromaTex[prevBank]);
    glUniform1i(u_.phasePrevChromaL0, 3);
    glActiveTexture(GL_TEXTURE4);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].chromaTex[currBank]);
    glUniform1i(u_.phaseCurrChromaL0, 4);
    glActiveTexture(GL_TEXTURE5);
    glBindTexture(GL_TEXTURE_2D, nativeMetaTex_);
    glUniform1i(u_.phaseNativeMeta, 5);
    glBindImageTexture(0, phaseVelTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glBindImageTexture(1, phaseMetaTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);

    glUniform2i(u_.phaseLevelSize, analysisWidth_, analysisHeight_);
    glUniform1f(u_.phaseAlpha, std::clamp(alpha, 0.01f, 0.99f));
    glUniform1f(u_.phaseArtifactSens, artifactSensitivityFor(cfg.artifactMasking, cfg.profile));
    glUniform1i(u_.phaseAnimeMode, (cfg.profile == VfiProfile::ANIME) ? 1 : 0);

    glDispatchCompute(
        static_cast<GLuint>((analysisWidth_ + 15) / 16),
        static_cast<GLuint>((analysisHeight_ + 15) / 16),
        1u);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
}

void VfiEngine::renderSynthesizedFrame(
    int prevSlot,
    int currSlot,
    int prevBank,
    int currBank,
    float alpha,
    const VfiConfig& cfg,
    int64_t presentNs) {
    // Stage 6B: Exact phase-t bidirectional flow & warped-coordinate occlusion projection!
    runPhaseProjection(prevBank, currBank, alpha, cfg);

    // Stage 7: Edge-Snapped Full-Resolution Motion-Compensated Synthesis.
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, surfaceWidth_, surfaceHeight_);
    glUseProgram(progSynthesize_);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, frameTex_[prevSlot]);
    glUniform1i(u_.synPrevFrame, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, frameTex_[currSlot]);
    glUniform1i(u_.synCurrFrame, 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, phaseVelTex_);
    glUniform1i(u_.synPhaseVel, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, phaseMetaTex_);
    glUniform1i(u_.synPhaseMeta, 3);

    glUniform2f(u_.synFullInvSize,
                1.0f / static_cast<float>(surfaceWidth_),
                1.0f / static_cast<float>(surfaceHeight_));
    glUniform2i(u_.synAnalysisSize, analysisWidth_, analysisHeight_);
    glUniform1i(u_.synSceneChangeMode, static_cast<int>(cfg.sceneChangeMode));

    // Anti-double-sharpening: when Anime4K/FSR/CAS Super-Resolution is already active in mpv,
    // keep warp sharpening very gentle so sharp ink outlines never ring or buzz!
    float sharpness = 0.0f;
    if (cfg.superResActive) {
        sharpness = (cfg.profile == VfiProfile::ANIME) ? 0.08f :
                    (cfg.profile == VfiProfile::ULTRA) ? 0.06f : 0.04f;
    } else {
        sharpness = (cfg.profile == VfiProfile::ANIME) ? 0.24f :
                    (cfg.profile == VfiProfile::ULTRA) ? 0.18f : 0.10f;
    }
    glUniform1f(u_.synSharpness, sharpness);
    glUniform1f(u_.synAlpha, std::clamp(alpha, 0.01f, 0.99f));

    bool antiGhostHold = (cfg.profile == VfiProfile::ANIME) ||
                         (cfg.artifactMasking == VfiArtifactMasking::STRONG);
    glUniform1i(u_.synAntiGhostHold, antiGhostHold ? 1 : 0);

    glBindVertexArray(emptyVao_);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    setPresentationTime(presentNs);
    eglSwapBuffers(eglDisplay_, eglSurface_);

    int64_t nowNs = nowMonotonicNs();
    if (lastOutputPresentNs_ > 0) {
        double dt = static_cast<double>(nowNs - lastOutputPresentNs_);
        if (dt > 2e6 && dt < 250e6) {
            emaOutputIntervalNs_ = (emaOutputIntervalNs_ <= 0.0) ? dt : (0.85 * emaOutputIntervalNs_ + 0.15 * dt);
        }
    }
    lastOutputPresentNs_ = nowNs;
    lastPresentedNs_ = presentNs;
}

void VfiEngine::renderDirectFrame(int slot, int64_t presentNs) {
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, surfaceWidth_, surfaceHeight_);
    glUseProgram(progBlitDirect_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, frameTex_[slot]);
    glUniform1i(u_.blitFrame, 0);
    glBindVertexArray(emptyVao_);
    glDrawArrays(GL_TRIANGLES, 0, 3);

    setPresentationTime(presentNs);
    eglSwapBuffers(eglDisplay_, eglSurface_);

    int64_t nowNs = nowMonotonicNs();
    if (lastOutputPresentNs_ > 0) {
        double dt = static_cast<double>(nowNs - lastOutputPresentNs_);
        if (dt > 2e6 && dt < 250e6) {
            emaOutputIntervalNs_ = (emaOutputIntervalNs_ <= 0.0) ? dt : (0.85 * emaOutputIntervalNs_ + 0.15 * dt);
        }
    }
    lastOutputPresentNs_ = nowNs;
    lastPresentedNs_ = presentNs;
}

void VfiEngine::setPresentationTime(int64_t presentNs) {
    if (eglPresentationTimeANDROID_ != nullptr && presentNs > 0) {
        eglPresentationTimeANDROID_(eglDisplay_, eglSurface_, static_cast<EGLnsecsANDROID>(presentNs));
    }
}

int64_t VfiEngine::updateFrameIntervalEstimate(int64_t deltaNs) {
    // Valid source frame intervals: 10 fps (100ms) .. 165 fps (6ms).
    if (deltaNs < 6'000'000LL || deltaNs > 100'000'000LL) {
        return static_cast<int64_t>(smoothedIntervalNs_);
    }
    recentIntervalsNs_[intervalCursor_] = deltaNs;
    intervalCursor_ = (intervalCursor_ + 1) % 5;
    intervalCount_ = std::min(intervalCount_ + 1, 5);

    std::array<int64_t, 5> sorted{};
    for (int i = 0; i < intervalCount_; ++i) sorted[i] = recentIntervalsNs_[i];
    std::sort(sorted.begin(), sorted.begin() + intervalCount_);
    double medianNs = static_cast<double>(sorted[intervalCount_ / 2]);
    double snappedNs = snapCanonicalIntervalNs(medianNs);

    if (intervalCount_ <= 2) {
        smoothedIntervalNs_ = snappedNs;
    } else {
        smoothedIntervalNs_ = 0.72 * smoothedIntervalNs_ + 0.28 * snappedNs;
    }
    return static_cast<int64_t>(smoothedIntervalNs_);
}

double VfiEngine::computeTargetFps(double sourceFps, const VfiConfig& cfg, VfiBypassReason& outBypass) const {
    outBypass = VfiBypassReason::NONE;
    if (sourceFps < 8.0) {
        outBypass = VfiBypassReason::WARMUP;
        return sourceFps;
    }
    if (cfg.playbackSpeed > 2.25f) {
        outBypass = VfiBypassReason::HIGH_SPEED;
        return sourceFps;
    }
    double cap = static_cast<double>(std::clamp(cfg.maxOutputFps, 60, 144));
    if (sourceFps >= cap * 0.92) {
        outBypass = VfiBypassReason::FPS_CAP;
        return sourceFps;
    }

    if (cfg.multiplier == VfiMultiplier::AUTO_TARGET) {
        double ratio = cap / sourceFps;
        if (ratio < 1.35) {
            outBypass = VfiBypassReason::FPS_CAP;
            return sourceFps;
        }
        double clampedRatio = std::min(ratio, 6.0);
        double nearestInt = std::round(clampedRatio);
        if (nearestInt >= 2.0 && std::abs(clampedRatio - nearestInt) / nearestInt < 0.04) {
            return sourceFps * nearestInt;
        }
        return sourceFps * clampedRatio;
    }

    int requestedFactor = std::clamp(static_cast<int>(cfg.multiplier), 2, 5);
    int maxFittingFactor = static_cast<int>(std::floor((cap * 1.04) / sourceFps));
    if (maxFittingFactor < 2) {
        outBypass = VfiBypassReason::FPS_CAP;
        return sourceFps;
    }
    int effectiveFactor = std::min(requestedFactor, maxFittingFactor);
    return sourceFps * static_cast<double>(effectiveFactor);
}

// Zero-stall asynchronous SSBO readback: copies 24-byte stats on GPU and fences, then polls
// non-blockingly on a later frame so the render thread NEVER stalls on glMapBufferRange!
void VfiEngine::scheduleAsyncStatsReadbackIfDue() {
    statsPollCounter_ += 1;
    if (statsReadbackFence_ != nullptr || (statsPollCounter_ % 16) != 0) return;
    if (sceneStatsSsbo_ == 0 || statsReadbackBuf_ == 0) return;

    glBindBuffer(GL_COPY_READ_BUFFER, sceneStatsSsbo_);
    glBindBuffer(GL_COPY_WRITE_BUFFER, statsReadbackBuf_);
    glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0, 0, sizeof(SceneStatsLayout));
    glBindBuffer(GL_COPY_READ_BUFFER, 0);
    glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
    statsReadbackFence_ = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
}

void VfiEngine::pollAsyncStatsReadback() {
    if (statsReadbackFence_ == nullptr) return;
    GLenum status = glClientWaitSync(statsReadbackFence_, 0, 0);
    if (status == GL_ALREADY_SIGNALED || status == GL_CONDITION_SATISFIED) {
        glDeleteSync(statsReadbackFence_);
        statsReadbackFence_ = nullptr;

        glBindBuffer(GL_COPY_READ_BUFFER, statsReadbackBuf_);
        const auto* mapped = reinterpret_cast<const SceneStatsLayout*>(
            glMapBufferRange(GL_COPY_READ_BUFFER, 0, sizeof(SceneStatsLayout), GL_MAP_READ_BIT));
        if (mapped != nullptr) {
            int64_t cuts = static_cast<int64_t>(mapped->sceneCutAccum);
            int64_t dups = static_cast<int64_t>(mapped->dupSkipAccum);
            glUnmapBuffer(GL_COPY_READ_BUFFER);
            std::lock_guard<std::mutex> tlock(telemetryMutex_);
            telemetry_.sceneCuts = cuts;
            telemetry_.duplicateSkips = dups;
        }
        glBindBuffer(GL_COPY_READ_BUFFER, 0);
    } else if (status == GL_WAIT_FAILED) {
        glDeleteSync(statsReadbackFence_);
        statsReadbackFence_ = nullptr;
    }
}

void VfiEngine::renderLoop() {
    setpriority(PRIO_PROCESS, 0, -8);

    JNIEnv* env = nullptr;
    bool attached = false;
    if (jvm_ != nullptr) {
        if (jvm_->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
            JavaVMAttachArgs args{JNI_VERSION_1_6, "KiyoriVfiRender", nullptr};
            if (jvm_->AttachCurrentThread(&env, &args) == JNI_OK) {
                attached = true;
            }
        }
    }

    std::string initErr;
    bool ok = (env != nullptr) && initEglAndGl(initErr);
    if (env == nullptr && initErr.empty()) {
        initErr = "Failed to attach VFI render thread to JVM";
    }
    {
        std::lock_guard<std::mutex> lock(mutex_);
        initOk_ = ok;
        initError_ = initErr;
        initDone_ = true;
    }
    cv_.notify_all();

    if (!ok) {
        shutdownEglAndGl();
        if (attached && jvm_ != nullptr) {
            jvm_->DetachCurrentThread();
        }
        return;
    }

    while (true) {
        bool doStop = false;
        bool doReset = false;
        bool doResize = false;
        bool doAnalysisRealloc = false;
        int newW = 0, newH = 0;
        bool hasNewFrame = false;
        int backlogCount = 0;
        bool isPaused = false;
        VfiConfig cfg;

        {
            std::unique_lock<std::mutex> lock(mutex_);
            auto wakePredicate = [this]() {
                return stopRequested_ || pendingReset_ || pendingResize_ || pendingAnalysisRealloc_ ||
                       (pendingFrameCount_ > 0 && surfaceTextureRef_ != nullptr);
            };
            if (!wakePredicate()) {
                if (queueCount_ > 0 && !paused_) {
                    int64_t nextPresentNs = subFrameQueue_[queueHead_].presentNs;
                    int64_t nowNs = nowMonotonicNs();
                    // Wake ~1.4 ms ahead of target presentation time so Phase Projection + Synthesis
                    // land right before the VSync latch window without jitter.
                    int64_t waitNs = nextPresentNs - nowNs - 1'400'000LL;
                    if (waitNs > 0) {
                        cv_.wait_for(lock, std::chrono::nanoseconds(waitNs), wakePredicate);
                    }
                } else {
                    cv_.wait(lock, wakePredicate);
                }
            }

            doStop = stopRequested_;
            doReset = pendingReset_;
            pendingReset_ = false;
            doResize = pendingResize_;
            pendingResize_ = false;
            newW = pendingWidth_;
            newH = pendingHeight_;
            doAnalysisRealloc = pendingAnalysisRealloc_;
            pendingAnalysisRealloc_ = false;
            isPaused = paused_;
            cfg = config_;

            if (!doStop && pendingFrameCount_ > 0 && surfaceTextureRef_ != nullptr) {
                backlogCount = pendingFrameCount_;
                // Consume 1 frame per iteration (if >2 queued, keep latest 2 to avoid stale lag).
                pendingFrameCount_ = std::min(pendingFrameCount_ - 1, 1);
                hasNewFrame = true;
            }
        }

        if (doStop) break;

        if (doResize) {
            allocateFrameBuffers(newW, newH);
            allocateAnalysisResources(cfg);
            lastArrivalNs_ = 0;
            lastFrameTimestampNs_ = 0;
            intervalCount_ = 0;
            intervalCursor_ = 0;
        } else if (doAnalysisRealloc) {
            // Non-destructive analysis reallocation: preserves frameTex_[2] so paused frame stays crisp!
            allocateAnalysisResources(cfg);
        }

        if (doReset) {
            ingestedFrames_ = 0;
            pyramidValidForSlot_[0] = false;
            pyramidValidForSlot_[1] = false;
            hasTemporalPrior_ = false;
            clearPendingQueue();
            phaseAccum_ = 0.0;
            lastRatio_ = 0.0;
            lastArrivalNs_ = 0;
            lastFrameTimestampNs_ = 0;
            intervalCount_ = 0;
            intervalCursor_ = 0;
        }

        if (isPaused) {
            clearPendingQueue();
        }

        // Poll any completed async stats readback (guaranteed 0ms stall).
        pollAsyncStatsReadback();

        // Present due scheduled sub-frames before ingesting the next source frame.
        if (queueCount_ > 0 && !isPaused) {
            if (hasNewFrame) {
                // If the next source frame arrived slightly early, cleanly present the final original
                // frame ONLY if enough spacing has elapsed (avoiding 2ms burst double-swaps).
                const ScheduledSubFrame& tail =
                    subFrameQueue_[(queueHead_ + queueCount_ - 1) % kMaxScheduledSubFrames];
                int64_t nowNs = nowMonotonicNs();
                if (tail.isOriginal && (nowNs - lastPresentedNs_) >= 4'000'000LL) {
                    renderDirectFrame(
                        tail.currSlot,
                        std::max<int64_t>(nowNs, lastPresentedNs_ + 4'000'000LL));
                }
                clearPendingQueue();
            } else {
                int64_t nowNs = nowMonotonicNs();
                const ScheduledSubFrame& head = subFrameQueue_[queueHead_];
                if (nowNs >= head.presentNs - 1'800'000LL) {
                    int64_t targetPresent = std::max(nowNs, head.presentNs);
                    if (head.isOriginal) {
                        renderDirectFrame(head.currSlot, targetPresent);
                    } else {
                        renderSynthesizedFrame(
                            head.prevSlot,
                            head.currSlot,
                            head.prevSlot,
                            head.currSlot,
                            head.alpha,
                            cfg,
                            targetPresent);
                        std::lock_guard<std::mutex> tlock(telemetryMutex_);
                        telemetry_.interpolatedFrames += 1;
                    }
                    queueHead_ = (queueHead_ + 1) % kMaxScheduledSubFrames;
                    queueCount_ -= 1;
                }
            }
        }

        if (!hasNewFrame) {
            if (isPaused) {
                std::lock_guard<std::mutex> tlock(telemetryMutex_);
                telemetry_.active = false;
                telemetry_.outputFps = 0.0f;
                telemetry_.bypassReason = VfiBypassReason::PAUSED;
            }
            continue;
        }

        int64_t arrivalNs = 0;
        int64_t frameTimestampNs = 0;
        if (!ingestNextOesFrame(env, arrivalNs, frameTimestampNs)) {
            continue;
        }

        // Prefer SurfaceTexture monotonic PTS delta when valid (immune to Anime4K shader jitter),
        // falling back to arrival wall clock when timestamp is unavailable or non-monotonic.
        int64_t estIntervalNs = static_cast<int64_t>(smoothedIntervalNs_);
        int64_t measuredDeltaNs = 0;
        if (frameTimestampNs > 0 && lastFrameTimestampNs_ > 0 && frameTimestampNs > lastFrameTimestampNs_) {
            int64_t tsDelta = frameTimestampNs - lastFrameTimestampNs_;
            if (tsDelta >= 6'000'000LL && tsDelta <= 100'000'000LL) {
                measuredDeltaNs = tsDelta;
            }
        }
        if (measuredDeltaNs == 0 && lastArrivalNs_ > 0) {
            measuredDeltaNs = arrivalNs - lastArrivalNs_;
        }
        if (measuredDeltaNs > 0) {
            estIntervalNs = updateFrameIntervalEstimate(measuredDeltaNs);
        }
        lastArrivalNs_ = arrivalNs;
        if (frameTimestampNs > 0) {
            lastFrameTimestampNs_ = frameTimestampNs;
        }

        double sourceFps = (estIntervalNs > 0) ? (1e9 / static_cast<double>(estIntervalNs)) : 0.0;

        VfiBypassReason bypass = VfiBypassReason::NONE;
        double targetFps = sourceFps;
        if (isPaused) {
            bypass = VfiBypassReason::PAUSED;
        } else if (ingestedFrames_ < 2) {
            bypass = VfiBypassReason::WARMUP;
        } else {
            targetFps = computeTargetFps(sourceFps, cfg, bypass);
        }

        // If a backlog of frames piled up under extreme load, pass through current frame directly
        // to stay synchronized with audio instead of lagging behind.
        if (backlogCount > 2 && bypass == VfiBypassReason::NONE) {
            renderDirectFrame(currentSlot_, arrivalNs);
            clearPendingQueue();
            continue;
        }

        if (bypass != VfiBypassReason::NONE) {
            renderDirectFrame(currentSlot_, arrivalNs);
            clearPendingQueue();
            phaseAccum_ = 0.0;
            std::lock_guard<std::mutex> tlock(telemetryMutex_);
            telemetry_.active = false;
            telemetry_.sourceFps = static_cast<float>(sourceFps);
            telemetry_.outputFps = static_cast<float>(sourceFps);
            telemetry_.targetFps = static_cast<float>(sourceFps);
            telemetry_.effectiveMultiplier = 1.0f;
            telemetry_.bypassReason = bypass;
            continue;
        }

        int prevSlot = 1 - currentSlot_;
        int currSlot = currentSlot_;

        double ratio = std::clamp(targetFps / std::max(sourceFps, 1.0), 1.35, 6.0);
        double phaseStep = 1.0 / ratio;
        double nearestInt = std::round(ratio);
        bool isIntegerRatio = (nearestInt >= 2.0 && std::abs(ratio - nearestInt) < 0.03);

        if (isIntegerRatio || std::abs(ratio - lastRatio_) > 0.05 || phaseAccum_ <= 0.0 || phaseAccum_ > 1.0) {
            phaseAccum_ = phaseStep;
        }
        lastRatio_ = ratio;

        std::array<float, kMaxScheduledSubFrames> phases{};
        int phaseCount = 0;
        if (isIntegerRatio) {
            int n = std::clamp(static_cast<int>(nearestInt), 2, 6);
            for (int k = 1; k <= n && phaseCount < kMaxScheduledSubFrames; ++k) {
                phases[phaseCount++] = static_cast<float>(k) / static_cast<float>(n);
            }
            phaseAccum_ = phaseStep;
        } else {
            while (phaseAccum_ <= 1.0 + 1e-4 && phaseCount < kMaxScheduledSubFrames) {
                phases[phaseCount++] = static_cast<float>(std::clamp(phaseAccum_, 0.01, 1.0));
                phaseAccum_ += phaseStep;
            }
            phaseAccum_ -= 1.0;
            if (phaseAccum_ < 1e-4) phaseAccum_ = phaseStep;
        }
        if (phaseCount == 0) {
            phases[phaseCount++] = 1.0f;
        }

        int64_t gpuStartNs = nowMonotonicNs();
        runOpticalFlowPipeline(prevSlot, currSlot, cfg);

        int64_t outIntervalNs = static_cast<int64_t>(std::llround(static_cast<double>(estIntervalNs) / ratio));
        int64_t nowAfterFlowNs = nowMonotonicNs();
        // Steady virtual presentation clock: anchor smoothly from lastPresentedNs_ when close,
        // preventing bursty double-swaps while staying tightly coupled to real-time playback.
        int64_t minNextPresent = lastPresentedNs_ + std::max<int64_t>((outIntervalNs * 2) / 3, 4'000'000LL);
        int64_t firstPresentNs = std::max<int64_t>(nowAfterFlowNs, minNextPresent);
        // Clamp runaway drift if virtual clock ever gets more than one full output frame ahead.
        if (firstPresentNs > nowAfterFlowNs + outIntervalNs) {
            firstPresentNs = nowAfterFlowNs + outIntervalNs / 2;
        }

        float firstAlpha = phases[0];
        bool firstIsOrig = (firstAlpha >= 0.97f);
        if (firstIsOrig) {
            renderDirectFrame(currSlot, firstPresentNs);
        } else {
            renderSynthesizedFrame(prevSlot, currSlot, prevSlot, currSlot, firstAlpha, cfg, firstPresentNs);
        }
        int64_t gpuEndNs = nowMonotonicNs();

        double gpuMs = static_cast<double>(gpuEndNs - gpuStartNs) / 1e6;
        emaGpuMs_ = (emaGpuMs_ <= 0.0) ? gpuMs : (0.85 * emaGpuMs_ + 0.15 * gpuMs);

        clearPendingQueue();
        for (int k = 1; k < phaseCount; ++k) {
            float alpha = phases[k];
            ScheduledSubFrame sub{};
            sub.alpha = alpha;
            sub.isOriginal = (alpha >= 0.97f);
            sub.prevSlot = prevSlot;
            sub.currSlot = currSlot;
            sub.presentNs = firstPresentNs + static_cast<int64_t>(k) * outIntervalNs;
            subFrameQueue_[queueCount_++] = sub;
        }

        scheduleAsyncStatsReadbackIfDue();

        {
            std::lock_guard<std::mutex> tlock(telemetryMutex_);
            telemetry_.active = true;
            telemetry_.sourceFps = static_cast<float>(sourceFps);
            telemetry_.targetFps = static_cast<float>(targetFps);
            telemetry_.effectiveMultiplier = static_cast<float>(ratio);
            telemetry_.outputFps = (emaOutputIntervalNs_ > 0.0)
                ? static_cast<float>(1e9 / emaOutputIntervalNs_)
                : static_cast<float>(targetFps);
            telemetry_.gpuTimeMs = static_cast<float>(emaGpuMs_);
            if (!firstIsOrig) {
                telemetry_.interpolatedFrames += 1;
            }
            telemetry_.bypassReason = VfiBypassReason::NONE;
        }
    }

    if (texMatrixArray_ != nullptr && env != nullptr) {
        env->DeleteGlobalRef(texMatrixArray_);
        texMatrixArray_ = nullptr;
    }
    if (surfaceTextureRef_ != nullptr && env != nullptr) {
        env->DeleteGlobalRef(surfaceTextureRef_);
        surfaceTextureRef_ = nullptr;
    }

    shutdownEglAndGl();

    if (attached && jvm_ != nullptr) {
        jvm_->DetachCurrentThread();
    }
}

}  // namespace kiyori::vfi
