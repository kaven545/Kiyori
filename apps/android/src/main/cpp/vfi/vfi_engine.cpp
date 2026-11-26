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
    float base = 0.55f;
    switch (masking) {
        case VfiArtifactMasking::OFF:    base = 0.0f; break;
        case VfiArtifactMasking::WEAK:   base = 0.30f; break;
        case VfiArtifactMasking::MEDIUM: base = 0.58f; break;
        case VfiArtifactMasking::STRONG: base = 0.88f; break;
    }
    if (profile == VfiProfile::CINEMA && base > 0.0f) {
        base = std::min(1.0f, base + 0.12f);
    }
    return base;
}

// Softly snaps jittery OS SurfaceTexture arrival intervals to canonical video rates when within 2.5%.
double snapCanonicalIntervalNs(double intervalNs) {
    static constexpr double kStandardRates[] = {
        23.976023976, 24.0, 25.0, 29.97002997, 30.0, 48.0, 50.0, 59.94005994, 60.0
    };
    double fps = 1e9 / std::max(intervalNs, 1e6);
    for (double rate : kStandardRates) {
        if (std::abs(fps - rate) / rate < 0.025) {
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
    jmethodID getTransformMatrixMid) {
    std::lock_guard<std::mutex> lock(mutex_);
    surfaceTextureRef_ = surfaceTextureGlobalRef;
    updateTexImageMid_ = updateTexImageMid;
    getTransformMatrixMid_ = getTransformMatrixMid;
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
        pendingWidth_ = width;
        pendingHeight_ = height;
        pendingResize_ = true;
    }
    cv_.notify_all();
}

void VfiEngine::updateConfig(const VfiConfig& config) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        bool profileChanged = (config.profile != config_.profile);
        config_ = config;
        if (profileChanged) {
            pendingConfigDirty_ = true;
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

void VfiEngine::computeAnalysisSize(int displayW, int displayH, int& outW, int& outH, int& outLevels) const {
    int maxLongEdge = 960;
    int levels = 4;
    switch (config_.profile) {
        case VfiProfile::ULTRA:
            // Snapdragon 8e6 flagship tier: high-res 720p YCbCr+Gradient optical flow + 5 pyramid scales.
            maxLongEdge = 1280;
            levels = 5;
            break;
        case VfiProfile::ANIME:
            maxLongEdge = 1152;
            levels = 5;
            break;
        case VfiProfile::BALANCED:
        case VfiProfile::CINEMA:
        case VfiProfile::OFF:
            maxLongEdge = 960;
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
    VFI_LOGI("EGL/GLES v2 multi-phase VFI initialized: %s | %s | eglPresentationTime=%d",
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

    allocateResources(pendingWidth_, pendingHeight_);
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
    progFlowBilateralOcc_ = linkComputeProgram(shaders::kFlowBilateralOccComp, errorOut);
    if (!progFlowBilateralOcc_) return false;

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
    u_.flowSearchRadius = glGetUniformLocation(progFlowEst_, "uSearchRadius");
    u_.flowRefineIters = glGetUniformLocation(progFlowEst_, "uRefineIters");
    u_.flowZeroPrior = glGetUniformLocation(progFlowEst_, "uZeroPriorPenalty");

    u_.filtRawFlow = glGetUniformLocation(progFlowFilter_, "uRawFlow");
    u_.filtPrevPyr = glGetUniformLocation(progFlowFilter_, "uPrevPyr");
    u_.filtCurrPyr = glGetUniformLocation(progFlowFilter_, "uCurrPyr");
    u_.filtPrevChroma = glGetUniformLocation(progFlowFilter_, "uPrevChroma");
    u_.filtCurrChroma = glGetUniformLocation(progFlowFilter_, "uCurrChroma");
    u_.filtLevelSize = glGetUniformLocation(progFlowFilter_, "uLevelSize");
    u_.filtEdgeSigma = glGetUniformLocation(progFlowFilter_, "uEdgeSigma");

    u_.occFlowL0 = glGetUniformLocation(progFlowBilateralOcc_, "uFlowL0");
    u_.occPrevL0 = glGetUniformLocation(progFlowBilateralOcc_, "uPrevL0");
    u_.occCurrL0 = glGetUniformLocation(progFlowBilateralOcc_, "uCurrL0");
    u_.occPrevChromaL0 = glGetUniformLocation(progFlowBilateralOcc_, "uPrevChromaL0");
    u_.occCurrChromaL0 = glGetUniformLocation(progFlowBilateralOcc_, "uCurrChromaL0");
    u_.occLevelSize = glGetUniformLocation(progFlowBilateralOcc_, "uLevelSize");
    u_.occSubtitleGuard = glGetUniformLocation(progFlowBilateralOcc_, "uSubtitleGuard");
    u_.occArtifactSens = glGetUniformLocation(progFlowBilateralOcc_, "uArtifactSensitivity");
    u_.occAnimeLineBoost = glGetUniformLocation(progFlowBilateralOcc_, "uAnimeLineBoost");

    u_.synPrevFrame = glGetUniformLocation(progSynthesize_, "uPrevFrame");
    u_.synCurrFrame = glGetUniformLocation(progSynthesize_, "uCurrFrame");
    u_.synBilateralVel = glGetUniformLocation(progSynthesize_, "uBilateralVel");
    u_.synOcclusionMeta = glGetUniformLocation(progSynthesize_, "uOcclusionMeta");
    u_.synFullInvSize = glGetUniformLocation(progSynthesize_, "uFullInvSize");
    u_.synSceneChangeMode = glGetUniformLocation(progSynthesize_, "uSceneChangeMode");
    u_.synSharpness = glGetUniformLocation(progSynthesize_, "uSharpness");
    u_.synAlpha = glGetUniformLocation(progSynthesize_, "uAlpha");
}

void VfiEngine::allocateResources(int width, int height) {
    releaseResources();
    surfaceWidth_ = std::max(width, 2);
    surfaceHeight_ = std::max(height, 2);
    computeAnalysisSize(surfaceWidth_, surfaceHeight_, analysisWidth_, analysisHeight_, pyramidLevels_);

    for (int i = 0; i < 2; ++i) {
        frameTex_[i] = createStorageTexture2D(GL_RGBA8, surfaceWidth_, surfaceHeight_, GL_LINEAR);
        glGenFramebuffers(1, &frameFbo_[i]);
        glBindFramebuffer(GL_FRAMEBUFFER, frameFbo_[i]);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, frameTex_[i], 0);
    }
    glBindFramebuffer(GL_FRAMEBUFFER, 0);

    int lw = analysisWidth_;
    int lh = analysisHeight_;
    for (int lvl = 0; lvl < pyramidLevels_; ++lvl) {
        pyramid_[lvl].width = lw;
        pyramid_[lvl].height = lh;
        pyramid_[lvl].prevTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].currTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].prevChromaTex = createStorageTexture2D(GL_RGBA8, lw, lh, GL_LINEAR);
        pyramid_[lvl].currChromaTex = createStorageTexture2D(GL_RGBA8, lw, lh, GL_LINEAR);
        pyramid_[lvl].rawFlowTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].filteredFlowTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        lw = std::max(16, (lw + 1) / 2);
        lh = std::max(16, (lh + 1) / 2);
    }

    bilateralVelTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);
    occlusionMetaTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);

    resourcesReady_ = true;
    ingestedFrames_ = 0;
    clearPendingQueue();
    phaseAccum_ = 0.0;
    lastRatio_ = 0.0;
    VFI_LOGI("Allocated VFI v2 GPU resources: display=%dx%d analysis=%dx%d levels=%d",
             surfaceWidth_, surfaceHeight_, analysisWidth_, analysisHeight_, pyramidLevels_);
}

void VfiEngine::releaseResources() {
    for (int i = 0; i < 2; ++i) {
        deleteFboIfNonZero(frameFbo_[i]);
        deleteTexIfNonZero(frameTex_[i]);
    }
    for (int lvl = 0; lvl < kMaxPyramidLevels; ++lvl) {
        deleteTexIfNonZero(pyramid_[lvl].prevTex);
        deleteTexIfNonZero(pyramid_[lvl].currTex);
        deleteTexIfNonZero(pyramid_[lvl].prevChromaTex);
        deleteTexIfNonZero(pyramid_[lvl].currChromaTex);
        deleteTexIfNonZero(pyramid_[lvl].rawFlowTex);
        deleteTexIfNonZero(pyramid_[lvl].filteredFlowTex);
        pyramid_[lvl].width = 0;
        pyramid_[lvl].height = 0;
    }
    deleteTexIfNonZero(bilateralVelTex_);
    deleteTexIfNonZero(occlusionMetaTex_);
    resourcesReady_ = false;
}

void VfiEngine::shutdownEglAndGl() {
    releaseResources();
    GLuint oes = oesTextureId_.exchange(0, std::memory_order_acq_rel);
    if (oes != 0) {
        glDeleteTextures(1, &oes);
    }
    if (sceneStatsSsbo_ != 0) {
        glDeleteBuffers(1, &sceneStatsSsbo_);
        sceneStatsSsbo_ = 0;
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
    deleteProgIfNonZero(progFlowBilateralOcc_);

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

bool VfiEngine::ingestNextOesFrame(JNIEnv* env, int64_t& outArrivalNs) {
    jobject stRef = nullptr;
    jmethodID updateMid = nullptr;
    jmethodID matrixMid = nullptr;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stRef = surfaceTextureRef_;
        updateMid = updateTexImageMid_;
        matrixMid = getTransformMatrixMid_;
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
    outArrivalNs = nowMonotonicNs();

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
    ingestedFrames_ += 1;
    return true;
}

void VfiEngine::runOpticalFlowPipeline(int prevSlot, int currSlot, const VfiConfig& cfg) {
    auto dispatch2D = [](int w, int h) {
        glDispatchCompute(static_cast<GLuint>((w + 15) / 16), static_cast<GLuint>((h + 15) / 16), 1u);
    };

    // 1. Extract illumination-robust Luma + Scharr gradients + Chroma (Cb, Cr) for prev & curr at L0.
    glUseProgram(progLumaGrad_);
    glUniform2i(u_.lumaOutSize, analysisWidth_, analysisHeight_);
    glUniform1i(u_.lumaSrc, 0);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, frameTex_[prevSlot]);
    glBindImageTexture(0, pyramid_[0].prevTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glBindImageTexture(1, pyramid_[0].prevChromaTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA8);
    dispatch2D(analysisWidth_, analysisHeight_);

    glBindTexture(GL_TEXTURE_2D, frameTex_[currSlot]);
    glBindImageTexture(0, pyramid_[0].currTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glBindImageTexture(1, pyramid_[0].currChromaTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA8);
    dispatch2D(analysisWidth_, analysisHeight_);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

    // 2. Build multi-scale Gaussian image + chroma pyramid (L1 .. L_{levels-1}).
    glUseProgram(progPyramidDown_);
    glUniform1i(u_.pyrSrcLevel, 0);
    glUniform1i(u_.pyrSrcChroma, 1);
    for (int lvl = 1; lvl < pyramidLevels_; ++lvl) {
        glUniform2i(u_.pyrDstSize, pyramid_[lvl].width, pyramid_[lvl].height);

        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].prevTex);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].prevChromaTex);
        glBindImageTexture(0, pyramid_[lvl].prevTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        glBindImageTexture(1, pyramid_[lvl].prevChromaTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA8);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);

        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].currTex);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].currChromaTex);
        glBindImageTexture(0, pyramid_[lvl].currTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        glBindImageTexture(1, pyramid_[lvl].currChromaTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA8);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
    }

    // 3. GPU-side Scene-Cut & Local-Motion-Safe Duplicate-Frame detection on coarsest level.
    int coarsest = pyramidLevels_ - 1;
    glUseProgram(progSceneDiff_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].prevTex);
    glUniform1i(u_.diffPrevCoarse, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].currTex);
    glUniform1i(u_.diffCurrCoarse, 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].prevChromaTex);
    glUniform1i(u_.diffPrevChroma, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].currChromaTex);
    glUniform1i(u_.diffCurrChroma, 3);

    float sceneMadTh = (cfg.profile == VfiProfile::ANIME) ? 0.155f : 0.195f;
    float sceneRatioTh = (cfg.profile == VfiProfile::ANIME) ? 0.48f : 0.56f;
    float dupMadTh = (cfg.profile == VfiProfile::ANIME) ? 0.0042f : 0.0022f;
    // Peak local threshold protects anime mouth/eye/small character motion on static backgrounds.
    float dupMaxTh = (cfg.profile == VfiProfile::ANIME) ? 0.032f : 0.022f;
    glUniform1f(u_.diffSceneMadTh, sceneMadTh);
    glUniform1f(u_.diffSceneRatioTh, sceneRatioTh);
    glUniform1f(u_.diffDupMadTh, dupMadTh);
    glUniform1f(u_.diffDupMaxTh, dupMaxTh);
    glDispatchCompute(1, 1, 1);
    glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

    // 4. Coarse-to-Fine Bidirectional YCbCr+Gradient Optical Flow + Median & Joint Bilateral Filtering.
    int refineIters = (cfg.profile == VfiProfile::ULTRA || cfg.profile == VfiProfile::ANIME) ? 3 : 2;
    float zeroPenalty = (cfg.profile == VfiProfile::ANIME) ? 0.0052f : 0.0032f;
    float edgeSigma = (cfg.profile == VfiProfile::ANIME) ? 0.062f : 0.092f;

    for (int lvl = coarsest; lvl >= 0; --lvl) {
        int searchRadius = (lvl == coarsest) ? 4 : ((lvl >= 2) ? 2 : 1);

        glUseProgram(progFlowEst_);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].prevTex);
        glUniform1i(u_.flowPrevPyr, 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].currTex);
        glUniform1i(u_.flowCurrPyr, 1);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, (lvl == coarsest) ? pyramid_[lvl].filteredFlowTex : pyramid_[lvl + 1].filteredFlowTex);
        glUniform1i(u_.flowCoarse, 2);
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].prevChromaTex);
        glUniform1i(u_.flowPrevChroma, 3);
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].currChromaTex);
        glUniform1i(u_.flowCurrChroma, 4);
        glBindImageTexture(0, pyramid_[lvl].rawFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);

        glUniform2i(u_.flowLevelSize, pyramid_[lvl].width, pyramid_[lvl].height);
        glUniform1i(u_.flowIsCoarsest, (lvl == coarsest) ? 1 : 0);
        glUniform1i(u_.flowSearchRadius, searchRadius);
        glUniform1i(u_.flowRefineIters, refineIters);
        glUniform1f(u_.flowZeroPrior, zeroPenalty);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

        glUseProgram(progFlowFilter_);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].rawFlowTex);
        glUniform1i(u_.filtRawFlow, 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].prevTex);
        glUniform1i(u_.filtPrevPyr, 1);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].currTex);
        glUniform1i(u_.filtCurrPyr, 2);
        glActiveTexture(GL_TEXTURE3);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].prevChromaTex);
        glUniform1i(u_.filtPrevChroma, 3);
        glActiveTexture(GL_TEXTURE4);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].currChromaTex);
        glUniform1i(u_.filtCurrChroma, 4);
        glBindImageTexture(0, pyramid_[lvl].filteredFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        glUniform2i(u_.filtLevelSize, pyramid_[lvl].width, pyramid_[lvl].height);
        glUniform1f(u_.filtEdgeSigma, edgeSigma);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
    }

    // 5. Phase-Invariant Velocity + Forward-Backward Occlusion + Subtitle Guard + Artifact Mask.
    glUseProgram(progFlowBilateralOcc_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].filteredFlowTex);
    glUniform1i(u_.occFlowL0, 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].prevTex);
    glUniform1i(u_.occPrevL0, 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].currTex);
    glUniform1i(u_.occCurrL0, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].prevChromaTex);
    glUniform1i(u_.occPrevChromaL0, 3);
    glActiveTexture(GL_TEXTURE4);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].currChromaTex);
    glUniform1i(u_.occCurrChromaL0, 4);
    glBindImageTexture(0, bilateralVelTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glBindImageTexture(1, occlusionMetaTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glUniform2i(u_.occLevelSize, analysisWidth_, analysisHeight_);
    glUniform1i(u_.occSubtitleGuard, cfg.subtitleGuard ? 1 : 0);
    glUniform1f(u_.occArtifactSens, artifactSensitivityFor(cfg.artifactMasking, cfg.profile));
    glUniform1f(u_.occAnimeLineBoost, (cfg.profile == VfiProfile::ANIME) ? 1.0f : 0.0f);
    dispatch2D(analysisWidth_, analysisHeight_);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
}

void VfiEngine::renderSynthesizedFrame(
    int prevSlot,
    int currSlot,
    float alpha,
    const VfiConfig& cfg,
    int64_t presentNs) {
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
    glBindTexture(GL_TEXTURE_2D, bilateralVelTex_);
    glUniform1i(u_.synBilateralVel, 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, occlusionMetaTex_);
    glUniform1i(u_.synOcclusionMeta, 3);

    glUniform2f(u_.synFullInvSize,
                1.0f / static_cast<float>(surfaceWidth_),
                1.0f / static_cast<float>(surfaceHeight_));
    glUniform1i(u_.synSceneChangeMode, static_cast<int>(cfg.sceneChangeMode));
    float sharpness = (cfg.profile == VfiProfile::ANIME) ? 0.36f :
                      (cfg.profile == VfiProfile::ULTRA) ? 0.24f : 0.14f;
    glUniform1f(u_.synSharpness, sharpness);
    glUniform1f(u_.synAlpha, std::clamp(alpha, 0.01f, 0.99f));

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

    // Snap rapidly on warmup (first 2 intervals) so 24fps anime locks cadence immediately.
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
    // If source is already at or above ~92% of the output cap, pass through cleanly.
    if (sourceFps >= cap * 0.92) {
        outBypass = VfiBypassReason::FPS_CAP;
        return sourceFps;
    }

    if (cfg.multiplier == VfiMultiplier::AUTO_TARGET) {
        // Smart full-FPS targeting: matches display cap cleanly (24->120 5x, 24->144 6x,
        // 24->60 2.5x fractional judder-free, 30->120 4x, 60->120 2x).
        double ratio = cap / sourceFps;
        if (ratio < 1.35) {
            outBypass = VfiBypassReason::FPS_CAP;
            return sourceFps;
        }
        double clampedRatio = std::min(ratio, 6.0);
        // If very close to an integer multiple (within 4%), lock exact integer to hit original frames cleanly.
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

void VfiEngine::pollGpuStatsIfDue() {
    statsPollCounter_ += 1;
    if ((statsPollCounter_ % 16) != 0) return;

    glBindBuffer(GL_SHADER_STORAGE_BUFFER, sceneStatsSsbo_);
    const auto* mapped = reinterpret_cast<const SceneStatsLayout*>(
        glMapBufferRange(GL_SHADER_STORAGE_BUFFER, 0, sizeof(SceneStatsLayout), GL_MAP_READ_BIT));
    if (mapped != nullptr) {
        int64_t cuts = static_cast<int64_t>(mapped->sceneCutAccum);
        int64_t dups = static_cast<int64_t>(mapped->dupSkipAccum);
        glUnmapBuffer(GL_SHADER_STORAGE_BUFFER);
        std::lock_guard<std::mutex> tlock(telemetryMutex_);
        telemetry_.sceneCuts = cuts;
        telemetry_.duplicateSkips = dups;
    }
    glBindBuffer(GL_SHADER_STORAGE_BUFFER, 0);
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
        bool doConfigRealloc = false;
        int newW = 0, newH = 0;
        bool hasNewFrame = false;
        bool isPaused = false;
        VfiConfig cfg;

        {
            std::unique_lock<std::mutex> lock(mutex_);
            auto wakePredicate = [this]() {
                return stopRequested_ || pendingReset_ || pendingResize_ || pendingConfigDirty_ ||
                       (pendingFrameCount_ > 0 && surfaceTextureRef_ != nullptr);
            };
            if (!wakePredicate()) {
                if (queueCount_ > 0 && !paused_) {
                    int64_t nextPresentNs = subFrameQueue_[queueHead_].presentNs;
                    int64_t nowNs = nowMonotonicNs();
                    // Wake ~1.2 ms ahead of target presentation time to submit smoothly without drift.
                    int64_t waitNs = nextPresentNs - nowNs - 1'200'000LL;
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
            doConfigRealloc = pendingConfigDirty_;
            pendingConfigDirty_ = false;
            isPaused = paused_;
            cfg = config_;

            if (!doStop && pendingFrameCount_ > 0 && surfaceTextureRef_ != nullptr) {
                pendingFrameCount_ = 0;
                hasNewFrame = true;
            }
        }

        if (doStop) break;

        if (doResize || doConfigRealloc) {
            int targetW = doResize ? newW : surfaceWidth_;
            int targetH = doResize ? newH : surfaceHeight_;
            allocateResources(targetW, targetH);
            lastArrivalNs_ = 0;
            intervalCount_ = 0;
            intervalCursor_ = 0;
        }

        if (doReset) {
            ingestedFrames_ = 0;
            clearPendingQueue();
            phaseAccum_ = 0.0;
            lastRatio_ = 0.0;
            lastArrivalNs_ = 0;
            intervalCount_ = 0;
            intervalCursor_ = 0;
        }

        if (isPaused) {
            clearPendingQueue();
        }

        // Present any due scheduled sub-frames from the active pair before ingesting the next source frame.
        if (queueCount_ > 0 && !isPaused) {
            if (hasNewFrame) {
                // Next source frame arrived early: if the final original frame hasn't been shown yet,
                // present it immediately so we never drop a real frame, and discard stale intermediate sub-frames.
                const ScheduledSubFrame& tail =
                    subFrameQueue_[(queueHead_ + queueCount_ - 1) % kMaxScheduledSubFrames];
                if (tail.isOriginal) {
                    int64_t nowNs = nowMonotonicNs();
                    renderDirectFrame(
                        tail.currSlot,
                        std::max<int64_t>(nowNs, lastPresentedNs_ + 2'000'000LL));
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
                        renderSynthesizedFrame(head.prevSlot, head.currSlot, head.alpha, cfg, targetPresent);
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
        if (!ingestNextOesFrame(env, arrivalNs)) {
            continue;
        }

        int64_t estIntervalNs = static_cast<int64_t>(smoothedIntervalNs_);
        if (lastArrivalNs_ > 0) {
            estIntervalNs = updateFrameIntervalEstimate(arrivalNs - lastArrivalNs_);
        }
        lastArrivalNs_ = arrivalNs;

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

        // True Arbitrary-Phase Multi-Frame Optical Flow Synthesis:
        //   1. Run optical flow + occlusion ONCE for (prevSlot, currSlot).
        //   2. Generate exact temporal phases t_0, t_1, ..., t_{K-1} using fractional phase accumulator.
        //   3. Present first sub-frame immediately and schedule remaining sub-frames at uniform ΔT/ratio intervals.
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
        int64_t firstPresentNs = std::max<int64_t>(
            nowAfterFlowNs,
            lastPresentedNs_ + std::max<int64_t>(outIntervalNs / 2, 3'500'000LL));

        // Present first sub-frame immediately.
        float firstAlpha = phases[0];
        bool firstIsOrig = (firstAlpha >= 0.97f);
        if (firstIsOrig) {
            renderDirectFrame(currSlot, firstPresentNs);
        } else {
            renderSynthesizedFrame(prevSlot, currSlot, firstAlpha, cfg, firstPresentNs);
        }
        int64_t gpuEndNs = nowMonotonicNs();

        double gpuMs = static_cast<double>(gpuEndNs - gpuStartNs) / 1e6;
        emaGpuMs_ = (emaGpuMs_ <= 0.0) ? gpuMs : (0.85 * emaGpuMs_ + 0.15 * gpuMs);

        // Enqueue remaining sub-frames (1 .. phaseCount-1) at exact output cadence.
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

        pollGpuStatsIfDue();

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
