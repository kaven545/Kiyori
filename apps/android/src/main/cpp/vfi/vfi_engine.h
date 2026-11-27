#pragma once

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl32.h>
#include <android/native_window.h>
#include <jni.h>

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>

#include "vfi_types.h"

namespace kiyori::vfi {

constexpr int kMaxPyramidLevels = 5;
constexpr int kMaxScheduledSubFrames = 8;

// Ping-pong image pyramid bank: each bank stores one frame's full multi-scale Luma+Grad+Edge and Chroma.
// Only the newly arriving frame's pyramid is computed, cutting pyramid GPU bandwidth in half.
struct PyramidLevel {
    int width = 0;
    int height = 0;
    GLuint lumaTex[2] = {0, 0};
    GLuint chromaTex[2] = {0, 0};
    GLuint rawFlowTex = 0;
    GLuint filteredFlowTex = 0;
};

struct ScheduledSubFrame {
    float alpha = 1.0f;
    bool isOriginal = true;
    int prevSlot = 0;
    int currSlot = 0;
    int64_t presentNs = 0;
};

struct CachedUniforms {
    // OES import
    GLint oesTex = -1;
    GLint oesMatrix = -1;
    // Direct blit
    GLint blitFrame = -1;
    // Anti-aliased Luma + Chroma + Scharr Grad
    GLint lumaSrc = -1;
    GLint lumaOutSize = -1;
    // Pyramid down
    GLint pyrSrcLevel = -1;
    GLint pyrSrcChroma = -1;
    GLint pyrDstSize = -1;
    // Scene diff
    GLint diffPrevCoarse = -1;
    GLint diffCurrCoarse = -1;
    GLint diffPrevChroma = -1;
    GLint diffCurrChroma = -1;
    GLint diffSceneMadTh = -1;
    GLint diffSceneRatioTh = -1;
    GLint diffDupMadTh = -1;
    GLint diffDupMaxTh = -1;
    // Flow est
    GLint flowPrevPyr = -1;
    GLint flowCurrPyr = -1;
    GLint flowCoarse = -1;
    GLint flowPrevChroma = -1;
    GLint flowCurrChroma = -1;
    GLint flowLevelSize = -1;
    GLint flowIsCoarsest = -1;
    GLint flowHasTemporalPrior = -1;
    GLint flowSearchRadius = -1;
    GLint flowRefineIters = -1;
    GLint flowZeroPrior = -1;
    GLint flowFullPatch = -1;
    // Flow filter (2-pass Vector Medoid + Edge-Barrier Joint Bilateral)
    GLint filtRawFlow = -1;
    GLint filtPrevPyr = -1;
    GLint filtCurrPyr = -1;
    GLint filtPrevChroma = -1;
    GLint filtCurrChroma = -1;
    GLint filtLevelSize = -1;
    GLint filtEdgeSigma = -1;
    GLint filtStride = -1;
    GLint filtEdgeBarrier = -1;
    // Native Occlusion + Motion-Edge + Dilated Subtitle Guard
    GLint occFlowL0 = -1;
    GLint occPrevL0 = -1;
    GLint occCurrL0 = -1;
    GLint occPrevChromaL0 = -1;
    GLint occCurrChromaL0 = -1;
    GLint occLevelSize = -1;
    GLint occSubtitleGuard = -1;
    GLint occAnimeLineBoost = -1;
    // Phase-Exact Bidirectional Flow Projection (per sub-frame phase t)
    GLint phaseFlowL0 = -1;
    GLint phasePrevL0 = -1;
    GLint phaseCurrL0 = -1;
    GLint phasePrevChromaL0 = -1;
    GLint phaseCurrChromaL0 = -1;
    GLint phaseNativeMeta = -1;
    GLint phaseLevelSize = -1;
    GLint phaseAlpha = -1;
    GLint phaseArtifactSens = -1;
    GLint phaseAnimeMode = -1;
    // Edge-Snapped Full-Res Synthesis
    GLint synPrevFrame = -1;
    GLint synCurrFrame = -1;
    GLint synPhaseVel = -1;
    GLint synPhaseMeta = -1;
    GLint synFullInvSize = -1;
    GLint synAnalysisSize = -1;
    GLint synSceneChangeMode = -1;
    GLint synSharpness = -1;
    GLint synAlpha = -1;
    GLint synAntiGhostHold = -1;
};

class VfiEngine {
public:
    VfiEngine(JavaVM* vm, ANativeWindow* outputWindow, int width, int height, const VfiConfig& config);
    ~VfiEngine();

    VfiEngine(const VfiEngine&) = delete;
    VfiEngine& operator=(const VfiEngine&) = delete;

    // Starts the EGL/GLES 3.2 render thread and waits until OES texture & shaders are ready.
    bool start(std::string& errorOut);
    void stop();

    GLuint oesTextureId() const { return oesTextureId_.load(std::memory_order_acquire); }
    void bindSurfaceTexture(
        jobject surfaceTextureGlobalRef,
        jmethodID updateTexImageMid,
        jmethodID getTransformMatrixMid,
        jmethodID getTimestampMid);

    void notifyFrameAvailable();
    void resize(int width, int height);
    void updateConfig(const VfiConfig& config);
    void setPaused(bool paused);
    void resetTemporalState();
    VfiTelemetry readTelemetry() const;

private:
    void renderLoop();
    bool initEglAndGl(std::string& errorOut);
    void shutdownEglAndGl();
    bool compilePrograms(std::string& errorOut);
    void cacheUniformLocations();
    void allocateFrameBuffers(int width, int height);
    void releaseFrameBuffers();
    void allocateAnalysisResources(const VfiConfig& cfg);
    void releaseAnalysisResources();
    void computeAnalysisSize(int displayW, int displayH, const VfiConfig& cfg, int& outW, int& outH, int& outLevels) const;

    bool ingestNextOesFrame(JNIEnv* env, int64_t& outArrivalNs, int64_t& outFrameTimestampNs);
    void buildPyramidForSlot(int frameSlot, int pyrBank);
    void runOpticalFlowPipeline(int prevBank, int currBank, const VfiConfig& cfg);
    void runPhaseProjection(int prevBank, int currBank, float alpha, const VfiConfig& cfg);
    void renderSynthesizedFrame(int prevSlot, int currSlot, int prevBank, int currBank, float alpha, const VfiConfig& cfg, int64_t presentNs);
    void renderDirectFrame(int slot, int64_t presentNs);
    void setPresentationTime(int64_t presentNs);
    void scheduleAsyncStatsReadbackIfDue();
    void pollAsyncStatsReadback();
    int64_t updateFrameIntervalEstimate(int64_t deltaNs);
    double computeTargetFps(double sourceFps, const VfiConfig& cfg, VfiBypassReason& outBypass) const;
    void clearPendingQueue();

    JavaVM* jvm_ = nullptr;
    ANativeWindow* outputWindow_ = nullptr;

    std::thread renderThread_;
    mutable std::mutex mutex_;
    std::condition_variable cv_;

    // Initialization handshake
    bool initDone_ = false;
    bool initOk_ = false;
    std::string initError_;

    // Control flags guarded by mutex_
    bool stopRequested_ = false;
    bool paused_ = false;
    bool pendingReset_ = false;
    bool pendingResize_ = false;
    bool pendingAnalysisRealloc_ = false;
    int pendingWidth_ = 0;
    int pendingHeight_ = 0;
    int pendingFrameCount_ = 0;
    VfiConfig config_{};

    // SurfaceTexture JNI binding (only called from render thread)
    jobject surfaceTextureRef_ = nullptr;
    jmethodID updateTexImageMid_ = nullptr;
    jmethodID getTransformMatrixMid_ = nullptr;
    jmethodID getTimestampMid_ = nullptr;
    jfloatArray texMatrixArray_ = nullptr;
    float texMatrix_[16] = {
        1, 0, 0, 0,
        0, 1, 0, 0,
        0, 0, 1, 0,
        0, 0, 0, 1,
    };

    // EGL state (owned strictly by render thread)
    EGLDisplay eglDisplay_ = EGL_NO_DISPLAY;
    EGLContext eglContext_ = EGL_NO_CONTEXT;
    EGLSurface eglSurface_ = EGL_NO_SURFACE;
    PFNEGLPRESENTATIONTIMEANDROIDPROC eglPresentationTimeANDROID_ = nullptr;

    // GL state (owned strictly by render thread)
    std::atomic<GLuint> oesTextureId_{0};
    int surfaceWidth_ = 0;
    int surfaceHeight_ = 0;
    int analysisWidth_ = 0;
    int analysisHeight_ = 0;
    int pyramidLevels_ = 4;
    bool frameBuffersReady_ = false;
    bool analysisReady_ = false;

    GLuint frameTex_[2] = {0, 0};
    GLuint frameFbo_[2] = {0, 0};
    PyramidLevel pyramid_[kMaxPyramidLevels]{};
    GLuint temporalCoarseFlowTex_ = 0;
    bool hasTemporalPrior_ = false;
    GLuint nativeMetaTex_ = 0;
    GLuint phaseVelTex_ = 0;
    GLuint phaseMetaTex_ = 0;
    GLuint sceneStatsSsbo_ = 0;
    GLuint statsReadbackBuf_ = 0;
    GLsync statsReadbackFence_ = nullptr;
    GLuint emptyVao_ = 0;

    GLuint progOesImport_ = 0;
    GLuint progBlitDirect_ = 0;
    GLuint progSynthesize_ = 0;
    GLuint progLumaGrad_ = 0;
    GLuint progPyramidDown_ = 0;
    GLuint progSceneDiff_ = 0;
    GLuint progFlowEst_ = 0;
    GLuint progFlowFilter_ = 0;
    GLuint progFlowOccMap_ = 0;
    GLuint progFlowPhaseProject_ = 0;
    CachedUniforms u_{};

    // Temporal ring buffer & multi-phase pacing state (STRICTLY render thread only!)
    int currentSlot_ = 0;
    bool pyramidValidForSlot_[2] = {false, false};
    int ingestedFrames_ = 0;
    ScheduledSubFrame subFrameQueue_[kMaxScheduledSubFrames]{};
    int queueHead_ = 0;
    int queueCount_ = 0;
    double phaseAccum_ = 0.0;
    double lastRatio_ = 0.0;
    int64_t lastArrivalNs_ = 0;
    int64_t lastFrameTimestampNs_ = 0;
    int64_t lastPresentedNs_ = 0;
    int64_t recentIntervalsNs_[5] = {0, 0, 0, 0, 0};
    int intervalCursor_ = 0;
    int intervalCount_ = 0;
    double smoothedIntervalNs_ = 41666667.0;  // 24 fps prior; snaps on first 2 frames
    int64_t statsPollCounter_ = 0;
    double emaGpuMs_ = 0.0;
    double emaOutputIntervalNs_ = 0.0;
    int64_t lastOutputPresentNs_ = 0;

    // Thread-safe telemetry snapshot
    mutable std::mutex telemetryMutex_;
    VfiTelemetry telemetry_{};
};

}  // namespace kiyori::vfi
