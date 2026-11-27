#include <android/native_window_jni.h>
#include <jni.h>

#include <memory>
#include <string>

#include "vfi_engine.h"

namespace {

using kiyori::vfi::VfiArtifactMasking;
using kiyori::vfi::VfiConfig;
using kiyori::vfi::VfiEngine;
using kiyori::vfi::VfiMultiplier;
using kiyori::vfi::VfiProfile;
using kiyori::vfi::VfiSceneChangeMode;

VfiConfig makeConfig(
    jint profile,
    jint multiplier,
    jint artifactMasking,
    jint sceneChangeMode,
    jint maxOutputFps,
    jboolean subtitleGuard,
    jfloat playbackSpeed,
    jboolean superResActive) {
    VfiConfig cfg;
    cfg.profile = static_cast<VfiProfile>(profile);
    cfg.multiplier = static_cast<VfiMultiplier>(multiplier);
    cfg.artifactMasking = static_cast<VfiArtifactMasking>(artifactMasking);
    cfg.sceneChangeMode = static_cast<VfiSceneChangeMode>(sceneChangeMode);
    cfg.maxOutputFps = maxOutputFps;
    cfg.subtitleGuard = (subtitleGuard == JNI_TRUE);
    cfg.playbackSpeed = playbackSpeed;
    cfg.superResActive = (superResActive == JNI_TRUE);
    return cfg;
}

VfiEngine* fromHandle(jlong handle) {
    return reinterpret_cast<VfiEngine*>(handle);
}

void throwRuntimeException(JNIEnv* env, const std::string& message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls != nullptr) {
        env->ThrowNew(cls, message.c_str());
    }
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeCreate(
    JNIEnv* env,
    jobject /*thiz*/,
    jobject outputSurface,
    jint width,
    jint height,
    jint profile,
    jint multiplier,
    jint artifactMasking,
    jint sceneChangeMode,
    jint maxOutputFps,
    jboolean subtitleGuard,
    jfloat playbackSpeed,
    jboolean superResActive) {
    if (outputSurface == nullptr) {
        throwRuntimeException(env, "VFI output Surface is null");
        return 0L;
    }
    JavaVM* vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        throwRuntimeException(env, "Unable to obtain JavaVM for VFI engine");
        return 0L;
    }
    ANativeWindow* window = ANativeWindow_fromSurface(env, outputSurface);
    if (window == nullptr) {
        throwRuntimeException(env, "ANativeWindow_fromSurface returned null");
        return 0L;
    }

    VfiConfig cfg = makeConfig(
        profile,
        multiplier,
        artifactMasking,
        sceneChangeMode,
        maxOutputFps,
        subtitleGuard,
        playbackSpeed,
        superResActive);
    auto engine = std::make_unique<VfiEngine>(vm, window, width, height, cfg);
    ANativeWindow_release(window);

    std::string error;
    if (!engine->start(error)) {
        throwRuntimeException(env, error.empty() ? "VFI GPU initialization failed" : error);
        return 0L;
    }
    return reinterpret_cast<jlong>(engine.release());
}

JNIEXPORT jint JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeGetOesTextureId(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle) {
    auto* engine = fromHandle(handle);
    return engine != nullptr ? static_cast<jint>(engine->oesTextureId()) : 0;
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeBindSurfaceTexture(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jobject surfaceTexture) {
    auto* engine = fromHandle(handle);
    if (engine == nullptr || surfaceTexture == nullptr) return;
    jclass cls = env->GetObjectClass(surfaceTexture);
    if (cls == nullptr) return;
    jmethodID updateMid = env->GetMethodID(cls, "updateTexImage", "()V");
    jmethodID matrixMid = env->GetMethodID(cls, "getTransformMatrix", "([F)V");
    jmethodID timestampMid = env->GetMethodID(cls, "getTimestamp", "()J");
    env->DeleteLocalRef(cls);
    if (updateMid == nullptr || matrixMid == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return;
    }
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        timestampMid = nullptr;
    }
    jobject globalRef = env->NewGlobalRef(surfaceTexture);
    engine->bindSurfaceTexture(globalRef, updateMid, matrixMid, timestampMid);
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeNotifyFrameAvailable(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle) {
    auto* engine = fromHandle(handle);
    if (engine != nullptr) {
        engine->notifyFrameAvailable();
    }
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeResize(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint width,
    jint height) {
    auto* engine = fromHandle(handle);
    if (engine != nullptr) {
        engine->resize(width, height);
    }
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeUpdateConfig(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jint profile,
    jint multiplier,
    jint artifactMasking,
    jint sceneChangeMode,
    jint maxOutputFps,
    jboolean subtitleGuard,
    jfloat playbackSpeed,
    jboolean superResActive) {
    auto* engine = fromHandle(handle);
    if (engine != nullptr) {
        engine->updateConfig(makeConfig(
            profile,
            multiplier,
            artifactMasking,
            sceneChangeMode,
            maxOutputFps,
            subtitleGuard,
            playbackSpeed,
            superResActive));
    }
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeSetPaused(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jboolean paused) {
    auto* engine = fromHandle(handle);
    if (engine != nullptr) {
        engine->setPaused(paused == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeResetTemporalState(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle) {
    auto* engine = fromHandle(handle);
    if (engine != nullptr) {
        engine->resetTemporalState();
    }
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeReadTelemetry(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jfloatArray outFloats,
    jlongArray outLongs) {
    auto* engine = fromHandle(handle);
    if (engine == nullptr || outFloats == nullptr || outLongs == nullptr) return;
    auto t = engine->readTelemetry();
    jfloat floats[5] = {
        t.sourceFps,
        t.outputFps,
        t.gpuTimeMs,
        t.targetFps,
        t.effectiveMultiplier,
    };
    jlong longs[5] = {
        t.active ? 1L : 0L,
        static_cast<jlong>(t.interpolatedFrames),
        static_cast<jlong>(t.sceneCuts),
        static_cast<jlong>(t.duplicateSkips),
        static_cast<jlong>(t.bypassReason),
    };
    env->SetFloatArrayRegion(outFloats, 0, 5, floats);
    env->SetLongArrayRegion(outLongs, 0, 5, longs);
}

JNIEXPORT void JNICALL
Java_com_ai_assistance_operit_core_player_runtime_KiyoriVfiNative_nativeDestroy(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle) {
    auto* engine = fromHandle(handle);
    if (engine != nullptr) {
        engine->stop();
        delete engine;
    }
}

}  // extern "C"
