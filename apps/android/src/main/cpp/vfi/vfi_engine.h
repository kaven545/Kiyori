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

struct PyramidLevel {
    int width = 0;
    int height = 0;
    GLuint prevTex = 0;
    GLuint currTex = 0;
    GLuint rawFlowTex = 0;
    GLuint filteredFlowTex = 0;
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
    void bindSurfaceTexture(jobject surfaceTextureGlobalRef, jmethodID updateTexImageMid, jmethodID getTransformMatrixMid);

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
    void allocateResources(int width, int height);
    void releaseResources();
    void computeAnalysisSize(int displayW, int displayH, int& outW, int& outH, int& outLevels) const;

    bool ingestNextOesFrame(JNIEnv* env, int64_t& outArrivalNs);
    void runOpticalFlowPipeline(int prevSlot, int currSlot);
    void renderSynthesizedMidFrame(int prevSlot, int currSlot, int64_t presentNs);
    void renderDirectFrame(int slot, int64_t presentNs);
    void setPresentationTime(int64_t presentNs);
    void pollGpuStatsIfDue();
    int64_t updateFrameIntervalEstimate(int64_t deltaNs);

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
    bool pendingConfigDirty_ = false;
    int pendingWidth_ = 0;
    int pendingHeight_ = 0;
    int pendingFrameCount_ = 0;
    VfiConfig config_{};

    // SurfaceTexture JNI binding (only called from render thread)
    jobject surfaceTextureRef_ = nullptr;
    jmethodID updateTexImageMid_ = nullptr;
    jmethodID getTransformMatrixMid_ = nullptr;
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
    bool resourcesReady_ = false;

    GLuint frameTex_[2] = {0, 0};
    GLuint frameFbo_[2] = {0, 0};
    PyramidLevel pyramid_[kMaxPyramidLevels]{};
    GLuint bilateralUvTex_ = 0;
    GLuint occlusionTex_ = 0;
    GLuint sceneStatsSsbo_ = 0;
    GLuint emptyVao_ = 0;

    GLuint progOesImport_ = 0;
    GLuint progBlitDirect_ = 0;
    GLuint progSynthesize_ = 0;
    GLuint progLumaGrad_ = 0;
    GLuint progPyramidDown_ = 0;
    GLuint progSceneDiff_ = 0;
    GLuint progFlowEst_ = 0;
    GLuint progFlowFilter_ = 0;
    GLuint progFlowBilateralOcc_ = 0;

    // Temporal ring buffer & 2x pacing state (render thread only)
    int currentSlot_ = 0;
    int ingestedFrames_ = 0;
    bool hasPendingOriginal_ = false;
    int pendingOriginalSlot_ = 0;
    int64_t pendingOriginalPresentNs_ = 0;
    int64_t lastArrivalNs_ = 0;
    int64_t lastPresentedNs_ = 0;
    int64_t recentIntervalsNs_[5] = {0, 0, 0, 0, 0};
    int intervalCursor_ = 0;
    int intervalCount_ = 0;
    double smoothedIntervalNs_ = 33333333.0;  // 30 fps initial prior
    int64_t statsPollCounter_ = 0;
    double emaGpuMs_ = 0.0;
    double emaOutputIntervalNs_ = 0.0;
    int64_t lastOutputPresentNs_ = 0;

    // Thread-safe telemetry snapshot
    mutable std::mutex telemetryMutex_;
    VfiTelemetry telemetry_{};
};

}  // namespace kiyori::vfi
