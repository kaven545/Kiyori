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
    {
        std::lock_guard<std::mutex> lock(mutex_);
        if (paused_ != paused) {
            paused_ = paused;
            if (paused_) {
                hasPendingOriginal_ = false;
            }
        }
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
            // Snapdragon 8e6 flagship tier: high-res 720p optical flow + 5 pyramid scales.
            maxLongEdge = 1280;
            levels = 5;
            break;
        case VfiProfile::ANIME:
            maxLongEdge = 1024;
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
    // Align to multiple of 16 so pyramid halving stays crisp down to L4.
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

    // Request ES 3.2 first, fallback to ES 3.1 (both support compute shaders + SSBO + imageStore).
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

    // Disable blocking swap interval so eglPresentationTimeANDROID controls exact 2x pacing without stalling.
    eglSwapInterval(eglDisplay_, 0);
    eglPresentationTimeANDROID_ = reinterpret_cast<PFNEGLPRESENTATIONTIMEANDROIDPROC>(
        eglGetProcAddress("eglPresentationTimeANDROID"));

    const char* glRenderer = reinterpret_cast<const char*>(glGetString(GL_RENDERER));
    const char* glVersion = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    VFI_LOGI("EGL/GLES initialized: %s | %s | eglPresentationTime=%d",
             glRenderer ? glRenderer : "unknown",
             glVersion ? glVersion : "unknown",
             eglPresentationTimeANDROID_ != nullptr ? 1 : 0);

    if (!compilePrograms(errorOut)) {
        return false;
    }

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
        pyramid_[lvl].rawFlowTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        pyramid_[lvl].filteredFlowTex = createStorageTexture2D(GL_RGBA16F, lw, lh, GL_LINEAR);
        lw = std::max(16, (lw + 1) / 2);
        lh = std::max(16, (lh + 1) / 2);
    }

    bilateralUvTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);
    occlusionTex_ = createStorageTexture2D(GL_RGBA16F, analysisWidth_, analysisHeight_, GL_LINEAR);

    resourcesReady_ = true;
    ingestedFrames_ = 0;
    hasPendingOriginal_ = false;
    VFI_LOGI("Allocated VFI GPU resources: display=%dx%d analysis=%dx%d levels=%d",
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
        deleteTexIfNonZero(pyramid_[lvl].rawFlowTex);
        deleteTexIfNonZero(pyramid_[lvl].filteredFlowTex);
        pyramid_[lvl].width = 0;
        pyramid_[lvl].height = 0;
    }
    deleteTexIfNonZero(bilateralUvTex_);
    deleteTexIfNonZero(occlusionTex_);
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
    glUniform1i(glGetUniformLocation(progOesImport_, "uOesTex"), 0);
    glUniformMatrix4fv(glGetUniformLocation(progOesImport_, "uTexMatrix"), 1, GL_FALSE, texMatrix_);
    glBindVertexArray(emptyVao_);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);

    currentSlot_ = writeSlot;
    ingestedFrames_ += 1;
    return true;
}

void VfiEngine::runOpticalFlowPipeline(int prevSlot, int currSlot) {
    VfiConfig cfg;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        cfg = config_;
    }

    auto dispatch2D = [](int w, int h) {
        glDispatchCompute(static_cast<GLuint>((w + 15) / 16), static_cast<GLuint>((h + 15) / 16), 1u);
    };

    // 1. Extract illumination-robust Luma + Scharr gradients for prev & curr at L0.
    glUseProgram(progLumaGrad_);
    glUniform2i(glGetUniformLocation(progLumaGrad_, "uOutSize"), analysisWidth_, analysisHeight_);
    glUniform1i(glGetUniformLocation(progLumaGrad_, "uSrcFrame"), 0);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, frameTex_[prevSlot]);
    glBindImageTexture(0, pyramid_[0].prevTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    dispatch2D(analysisWidth_, analysisHeight_);

    glBindTexture(GL_TEXTURE_2D, frameTex_[currSlot]);
    glBindImageTexture(0, pyramid_[0].currTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    dispatch2D(analysisWidth_, analysisHeight_);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

    // 2. Build multi-scale Gaussian image pyramid (L1 .. L_{levels-1}).
    glUseProgram(progPyramidDown_);
    glUniform1i(glGetUniformLocation(progPyramidDown_, "uSrcLevel"), 0);
    for (int lvl = 1; lvl < pyramidLevels_; ++lvl) {
        glUniform2i(glGetUniformLocation(progPyramidDown_, "uDstSize"), pyramid_[lvl].width, pyramid_[lvl].height);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].prevTex);
        glBindImageTexture(0, pyramid_[lvl].prevTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);

        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl - 1].currTex);
        glBindImageTexture(0, pyramid_[lvl].currTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
    }

    // 3. GPU-side Scene-Cut & Anime Duplicate-Frame detection on coarsest level.
    int coarsest = pyramidLevels_ - 1;
    glUseProgram(progSceneDiff_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].prevTex);
    glUniform1i(glGetUniformLocation(progSceneDiff_, "uPrevCoarse"), 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[coarsest].currTex);
    glUniform1i(glGetUniformLocation(progSceneDiff_, "uCurrCoarse"), 1);

    float sceneMadTh = (cfg.profile == VfiProfile::ANIME) ? 0.145f : 0.185f;
    float sceneRatioTh = (cfg.profile == VfiProfile::ANIME) ? 0.48f : 0.56f;
    float dupMadTh = (cfg.profile == VfiProfile::ANIME) ? 0.0045f : 0.0022f;
    glUniform1f(glGetUniformLocation(progSceneDiff_, "uSceneCutMadThreshold"), sceneMadTh);
    glUniform1f(glGetUniformLocation(progSceneDiff_, "uSceneCutRatioThreshold"), sceneRatioTh);
    glUniform1f(glGetUniformLocation(progSceneDiff_, "uDuplicateMadThreshold"), dupMadTh);
    glDispatchCompute(1, 1, 1);
    glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);

    // 4. Coarse-to-Fine Bidirectional Optical Flow + Median & Edge-Preserving Bilateral Filtering.
    int refineIters = (cfg.profile == VfiProfile::ULTRA) ? 3 : 2;
    float zeroPenalty = (cfg.profile == VfiProfile::ANIME) ? 0.0055f : 0.0032f;
    float edgeSigma = (cfg.profile == VfiProfile::ANIME) ? 0.065f : 0.095f;

    for (int lvl = coarsest; lvl >= 0; --lvl) {
        int searchRadius = (lvl == coarsest) ? 4 : ((lvl >= 2) ? 2 : 1);

        glUseProgram(progFlowEst_);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].prevTex);
        glUniform1i(glGetUniformLocation(progFlowEst_, "uPrevPyr"), 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].currTex);
        glUniform1i(glGetUniformLocation(progFlowEst_, "uCurrPyr"), 1);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, (lvl == coarsest) ? pyramid_[lvl].filteredFlowTex : pyramid_[lvl + 1].filteredFlowTex);
        glUniform1i(glGetUniformLocation(progFlowEst_, "uCoarseFlow"), 2);
        glBindImageTexture(0, pyramid_[lvl].rawFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);

        glUniform2i(glGetUniformLocation(progFlowEst_, "uLevelSize"), pyramid_[lvl].width, pyramid_[lvl].height);
        glUniform1i(glGetUniformLocation(progFlowEst_, "uIsCoarsest"), (lvl == coarsest) ? 1 : 0);
        glUniform1i(glGetUniformLocation(progFlowEst_, "uSearchRadius"), searchRadius);
        glUniform1i(glGetUniformLocation(progFlowEst_, "uRefineIters"), refineIters);
        glUniform1f(glGetUniformLocation(progFlowEst_, "uZeroPriorPenalty"), zeroPenalty);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);

        glUseProgram(progFlowFilter_);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].rawFlowTex);
        glUniform1i(glGetUniformLocation(progFlowFilter_, "uRawFlow"), 0);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].prevTex);
        glUniform1i(glGetUniformLocation(progFlowFilter_, "uPrevPyr"), 1);
        glActiveTexture(GL_TEXTURE2);
        glBindTexture(GL_TEXTURE_2D, pyramid_[lvl].currTex);
        glUniform1i(glGetUniformLocation(progFlowFilter_, "uCurrPyr"), 2);
        glBindImageTexture(0, pyramid_[lvl].filteredFlowTex, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
        glUniform2i(glGetUniformLocation(progFlowFilter_, "uLevelSize"), pyramid_[lvl].width, pyramid_[lvl].height);
        glUniform1f(glGetUniformLocation(progFlowFilter_, "uEdgeSigma"), edgeSigma);
        dispatch2D(pyramid_[lvl].width, pyramid_[lvl].height);
        glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
    }

    // 5. Bilateral Midpoint Projection + Forward-Backward Occlusion + Subtitle Guard + Artifact Mask.
    glUseProgram(progFlowBilateralOcc_);
    glBindBufferBase(GL_SHADER_STORAGE_BUFFER, 0, sceneStatsSsbo_);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].filteredFlowTex);
    glUniform1i(glGetUniformLocation(progFlowBilateralOcc_, "uFlowL0"), 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].prevTex);
    glUniform1i(glGetUniformLocation(progFlowBilateralOcc_, "uPrevL0"), 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, pyramid_[0].currTex);
    glUniform1i(glGetUniformLocation(progFlowBilateralOcc_, "uCurrL0"), 2);
    glBindImageTexture(0, bilateralUvTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glBindImageTexture(1, occlusionTex_, 0, GL_FALSE, 0, GL_WRITE_ONLY, GL_RGBA16F);
    glUniform2i(glGetUniformLocation(progFlowBilateralOcc_, "uLevelSize"), analysisWidth_, analysisHeight_);
    glUniform1i(glGetUniformLocation(progFlowBilateralOcc_, "uSubtitleGuard"), cfg.subtitleGuard ? 1 : 0);
    glUniform1f(glGetUniformLocation(progFlowBilateralOcc_, "uArtifactSensitivity"),
                artifactSensitivityFor(cfg.artifactMasking, cfg.profile));
    glUniform1f(glGetUniformLocation(progFlowBilateralOcc_, "uAnimeLineBoost"),
                (cfg.profile == VfiProfile::ANIME) ? 1.0f : 0.0f);
    dispatch2D(analysisWidth_, analysisHeight_);
    glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
}

void VfiEngine::renderSynthesizedMidFrame(int prevSlot, int currSlot, int64_t presentNs) {
    VfiConfig cfg;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        cfg = config_;
    }

    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    glViewport(0, 0, surfaceWidth_, surfaceHeight_);
    glUseProgram(progSynthesize_);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, frameTex_[prevSlot]);
    glUniform1i(glGetUniformLocation(progSynthesize_, "uPrevFrame"), 0);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, frameTex_[currSlot]);
    glUniform1i(glGetUniformLocation(progSynthesize_, "uCurrFrame"), 1);
    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, bilateralUvTex_);
    glUniform1i(glGetUniformLocation(progSynthesize_, "uBilateralUv"), 2);
    glActiveTexture(GL_TEXTURE3);
    glBindTexture(GL_TEXTURE_2D, occlusionTex_);
    glUniform1i(glGetUniformLocation(progSynthesize_, "uOcclusion"), 3);

    glUniform2f(glGetUniformLocation(progSynthesize_, "uFullInvSize"),
                1.0f / static_cast<float>(surfaceWidth_),
                1.0f / static_cast<float>(surfaceHeight_));
    glUniform1i(glGetUniformLocation(progSynthesize_, "uSceneChangeMode"),
                static_cast<int>(cfg.sceneChangeMode));
    float sharpness = (cfg.profile == VfiProfile::ANIME) ? 0.35f :
                      (cfg.profile == VfiProfile::ULTRA) ? 0.22f : 0.12f;
    glUniform1f(glGetUniformLocation(progSynthesize_, "uSharpness"), sharpness);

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
    glUniform1i(glGetUniformLocation(progBlitDirect_, "uFrame"), 0);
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
    int64_t medianNs = sorted[intervalCount_ / 2];

    smoothedIntervalNs_ = 0.80 * smoothedIntervalNs_ + 0.20 * static_cast<double>(medianNs);
    return static_cast<int64_t>(smoothedIntervalNs_);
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
    // Elevate thread priority to match Android UI/RenderThread pacing responsiveness.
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
                if (hasPendingOriginal_ && !paused_) {
                    int64_t nowNs = nowMonotonicNs();
                    // Wake ~1.5 ms ahead of target presentation time to submit the original frame smoothly.
                    int64_t waitNs = pendingOriginalPresentNs_ - nowNs - 1'500'000LL;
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
                // Drain coalesced notifications; SurfaceTexture holds the latest buffer.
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
            hasPendingOriginal_ = false;
            lastArrivalNs_ = 0;
            intervalCount_ = 0;
            intervalCursor_ = 0;
        }

        // If the scheduled original frame (t = 1.0) is due and no newer frame superseded it yet, present it!
        if (hasPendingOriginal_ && !isPaused) {
            int64_t nowNs = nowMonotonicNs();
            if (hasNewFrame || nowNs >= pendingOriginalPresentNs_ - 2'000'000LL) {
                renderDirectFrame(pendingOriginalSlot_, std::max(nowNs, pendingOriginalPresentNs_));
                hasPendingOriginal_ = false;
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

        float sourceFps = (estIntervalNs > 0) ? static_cast<float>(1e9 / static_cast<double>(estIntervalNs)) : 0.0f;

        // Decide whether to interpolate or cleanly bypass.
        VfiBypassReason bypass = VfiBypassReason::NONE;
        if (isPaused) {
            bypass = VfiBypassReason::PAUSED;
        } else if (ingestedFrames_ < 2) {
            bypass = VfiBypassReason::WARMUP;
        } else if (cfg.playbackSpeed > 1.75f) {
            bypass = VfiBypassReason::HIGH_SPEED;
        } else if (sourceFps > static_cast<float>(cfg.maxOutputFps) * 0.55f) {
            bypass = VfiBypassReason::FPS_CAP;
        }

        if (bypass != VfiBypassReason::NONE) {
            renderDirectFrame(currentSlot_, arrivalNs);
            hasPendingOriginal_ = false;
            std::lock_guard<std::mutex> tlock(telemetryMutex_);
            telemetry_.active = false;
            telemetry_.sourceFps = sourceFps;
            telemetry_.outputFps = sourceFps;
            telemetry_.bypassReason = bypass;
            continue;
        }

        // True 2x Optical Flow Synthesis:
        //   1. Synthesize and present midpoint frame F_{n-0.5} immediately.
        //   2. Schedule original frame F_{n} at exact half-interval offset (+ΔT/2).
        int prevSlot = 1 - currentSlot_;
        int currSlot = currentSlot_;

        int64_t gpuStartNs = nowMonotonicNs();
        runOpticalFlowPipeline(prevSlot, currSlot);

        int64_t halfIntervalNs = estIntervalNs / 2;
        int64_t nowAfterFlowNs = nowMonotonicNs();
        int64_t midPresentNs =
            std::max<int64_t>(nowAfterFlowNs, lastPresentedNs_ + std::max<int64_t>(halfIntervalNs / 2, 4'000'000));
        renderSynthesizedMidFrame(prevSlot, currSlot, midPresentNs);
        int64_t gpuEndNs = nowMonotonicNs();

        double gpuMs = static_cast<double>(gpuEndNs - gpuStartNs) / 1e6;
        emaGpuMs_ = (emaGpuMs_ <= 0.0) ? gpuMs : (0.85 * emaGpuMs_ + 0.15 * gpuMs);

        pendingOriginalSlot_ = currSlot;
        pendingOriginalPresentNs_ = midPresentNs + halfIntervalNs;
        hasPendingOriginal_ = true;

        pollGpuStatsIfDue();

        {
            std::lock_guard<std::mutex> tlock(telemetryMutex_);
            telemetry_.active = true;
            telemetry_.sourceFps = sourceFps;
            telemetry_.outputFps = (emaOutputIntervalNs_ > 0.0)
                ? static_cast<float>(1e9 / emaOutputIntervalNs_)
                : (sourceFps * 2.0f);
            telemetry_.gpuTimeMs = static_cast<float>(emaGpuMs_);
            telemetry_.interpolatedFrames += 1;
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
