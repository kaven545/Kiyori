#include "generation_pipeline.h"

#include <jni.h>

#include <limits>
#include <map>
#include <mutex>
#include <stdexcept>

namespace {
struct Task {
    std::atomic_bool cancel{false};
    std::atomic_bool running{false};
    std::atomic_bool used{false};
};
std::mutex tasksMutex;
std::map<jlong, std::shared_ptr<Task>> tasks;
jlong nextHandle = 1;
std::shared_ptr<Task> lookup(jlong handle) {
    std::lock_guard<std::mutex> guard(tasksMutex);
    const auto found = tasks.find(handle);
    if (found == tasks.end()) throw std::runtime_error("ANIMA_TASK_NOT_FOUND");
    return found->second;
}
void failure(JNIEnv* env, const char* message) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}
std::vector<uint32_t> ids(JNIEnv* env, jintArray array) {
    if (!array || env->GetArrayLength(array) < 1 || env->GetArrayLength(array) > 512)
        throw std::runtime_error("ANIMA_TOKEN_BOUNDARY_INVALID");
    std::vector<jint> raw(env->GetArrayLength(array));
    env->GetIntArrayRegion(array, 0, raw.size(), raw.data());
    if (env->ExceptionCheck()) throw std::runtime_error("ANIMA_JNI_INPUT_FAILED");
    std::vector<uint32_t> result;
    for (auto value : raw) {
        if (value < 0) throw std::runtime_error("ANIMA_NEGATIVE_TOKEN");
        result.push_back(static_cast<uint32_t>(value));
    }
    return result;
}
std::vector<float> floats(JNIEnv* env, jfloatArray array, size_t maximum) {
    if (!array || env->GetArrayLength(array) < 1 || static_cast<size_t>(env->GetArrayLength(array)) > maximum)
        throw std::runtime_error("ANIMA_FLOAT_BOUNDARY_INVALID");
    std::vector<float> result(env->GetArrayLength(array));
    env->GetFloatArrayRegion(array, 0, result.size(), result.data());
    if (env->ExceptionCheck()) throw std::runtime_error("ANIMA_JNI_INPUT_FAILED");
    return result;
}
std::string rootPath(JNIEnv* env, jstring path) {
    if (!path || env->GetStringLength(path) < 1 || env->GetStringLength(path) > 4096)
        throw std::runtime_error("ANIMA_MODEL_PATH_INVALID");
    std::vector<jchar> characters(env->GetStringLength(path));
    env->GetStringRegion(path, 0, characters.size(), characters.data());
    if (env->ExceptionCheck()) throw std::runtime_error("ANIMA_JNI_PATH_FAILED");
    std::string result;
    // Android 私有 UID 数据目录为 ASCII；不接受 JNI modified UTF-8 的 NUL/代理字符歧义。
    for (auto character : characters) {
        if (character < 32 || character > 126) throw std::runtime_error("ANIMA_MODEL_PATH_INVALID");
        result.push_back(static_cast<char>(character));
    }
    return result;
}
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_kiyori_platform_anima_AnimaGenerationBridge_createTask(JNIEnv* env, jclass) {
    try {
        std::lock_guard<std::mutex> guard(tasksMutex);
        if (!tasks.empty() || nextHandle == std::numeric_limits<jlong>::max()) throw std::runtime_error("ANIMA_TASK_BUSY");
        const auto handle = nextHandle++;
        tasks.emplace(handle, std::make_shared<Task>());
        return handle;
    } catch (const std::exception& error) { failure(env, error.what()); return 0; }
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_kiyori_platform_anima_AnimaGenerationBridge_runtimeVersion(JNIEnv* env, jclass) {
    try {
        const kiyori::anima::NeuronRuntime runtime("/system_ext/lib64/libneuronusdk_adapter.mtk.so");
        const auto version = runtime.version();
        if (runtime.deviceNames().empty()) throw std::runtime_error("ANIMA_NEURON_NO_DEVICE");
        const auto text = std::to_string(version.major) + "." + std::to_string(version.minor) + "." + std::to_string(version.patch);
        return env->NewStringUTF(text.c_str());
    } catch (const std::exception& error) { failure(env, error.what()); return nullptr; }
}
extern "C" JNIEXPORT void JNICALL
Java_com_kiyori_platform_anima_AnimaGenerationBridge_cancelTask(JNIEnv* env, jclass, jlong handle) {
    try { lookup(handle)->cancel.store(true); } catch (const std::exception& error) { failure(env, error.what()); }
}
extern "C" JNIEXPORT void JNICALL
Java_com_kiyori_platform_anima_AnimaGenerationBridge_releaseTask(JNIEnv* env, jclass, jlong handle) {
    try {
        std::lock_guard<std::mutex> guard(tasksMutex);
        const auto found = tasks.find(handle);
        if (found == tasks.end() || found->second->running.load()) throw std::runtime_error("ANIMA_TASK_RELEASE_INVALID");
        tasks.erase(found);
    } catch (const std::exception& error) { failure(env, error.what()); }
}
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_kiyori_platform_anima_AnimaGenerationBridge_generate(JNIEnv* env, jclass, jlong handle, jstring path,
    jintArray qwen, jintArray t5, jfloatArray weights, jfloatArray noise, jint steps, jint threads, jobject observer) {
    std::shared_ptr<Task> task;
    struct RunningGuard {
        std::shared_ptr<Task> task;
        ~RunningGuard() { if (task) task->running.store(false); }
    } guard;
    try {
        {
            std::lock_guard<std::mutex> registryGuard(tasksMutex);
            const auto found = tasks.find(handle);
            if (found == tasks.end()) throw std::runtime_error("ANIMA_TASK_NOT_FOUND");
            task = found->second;
            if (task->used.exchange(true)) throw std::runtime_error("ANIMA_TASK_ALREADY_USED");
            task->running.store(true);
        }
        guard.task = task;
        kiyori::anima::GenerationRequest request;
        request.qwenIds = ids(env, qwen);
        request.t5Ids = ids(env, t5);
        request.t5Weights = floats(env, weights, 512);
        request.noise = floats(env, noise, 16 * 64 * 64);
        request.steps = steps;
        request.threads = threads;
        if (!observer) throw std::runtime_error("ANIMA_OBSERVER_REQUIRED");
        const auto observerClass = env->GetObjectClass(observer);
        const auto callback = env->GetMethodID(observerClass, "onProgress", "(III)V");
        env->DeleteLocalRef(observerClass);
        if (!callback || env->ExceptionCheck()) throw std::runtime_error("ANIMA_OBSERVER_INVALID");
        const kiyori::anima::PackageAssets assets(rootPath(env, path));
        const auto result = kiyori::anima::generateImage(assets, request, "/system_ext/lib64/libneuronusdk_adapter.mtk.so",
            task->cancel, [&](kiyori::anima::GenerationPhase phase, size_t done, size_t total) {
                env->CallVoidMethod(observer, callback, static_cast<jint>(phase), static_cast<jint>(done), static_cast<jint>(total));
                if (env->ExceptionCheck()) throw std::runtime_error("ANIMA_OBSERVER_FAILED");
            });
        if (!result || task->cancel.load()) return nullptr;
        auto output = env->NewByteArray(result->rgb.size());
        if (!output) throw std::runtime_error("ANIMA_JNI_OUTPUT_ALLOCATION_FAILED");
        env->SetByteArrayRegion(output, 0, result->rgb.size(), reinterpret_cast<const jbyte*>(result->rgb.data()));
        return output;
    } catch (const std::exception& error) { failure(env, error.what()); return nullptr; }
}
