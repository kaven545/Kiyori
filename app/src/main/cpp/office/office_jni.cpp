#include "office_session.h"
#include <jni.h>
#include <dlfcn.h>
#include <sys/stat.h>
#include <climits>
#include <cstring>
#include <memory>
#include <mutex>
#include <stdexcept>

namespace {
using kiyori::office::Session;
// 进程级实例只初始化一次。LOK 会保留线程、资源及全局配置，不能通过 dlclose/retry 假装撤销。
std::mutex lane;
bool initializationAttempted = false;
Session* session = nullptr;
void* library = nullptr;
// 固定阶段号仅用于启动失败定位，不记录安装路径、文档内容或 linker 原文。
int startupPhase = 0;

std::string bytes(JNIEnv* env, jbyteArray value, std::size_t limit = 4095) {
    if (!value) throw std::invalid_argument("Missing office path");
    const auto length = env->GetArrayLength(value);
    if (length < 1 || static_cast<std::size_t>(length) > limit) throw std::invalid_argument("Invalid office path length");
    std::string result(static_cast<std::size_t>(length), '\0');
    env->GetByteArrayRegion(value, 0, length, reinterpret_cast<jbyte*>(result.data()));
    if (env->ExceptionCheck()) throw std::runtime_error("Office path transfer failed");
    if (result.find('\0') != std::string::npos) throw std::invalid_argument("Office path contains NUL");
    return result;
}
std::string asciiPath(JNIEnv* env, jbyteArray value) {
    auto result = bytes(env, value);
    kiyori::office::fileUrl(result);
    for (unsigned char ch : result) if (ch < 32 || ch >= 127) throw std::invalid_argument("Office runtime path must be ASCII");
    return result;
}
void directory(const std::string& path) {
    struct stat status{};
    if (lstat(path.c_str(), &status) != 0 || !S_ISDIR(status.st_mode))
        throw std::runtime_error("Office runtime directory is not prepared");
}
void failure(JNIEnv* env, const char* message) {
    if (env->ExceptionCheck()) return;
    const auto type = env->FindClass("java/lang/IllegalStateException");
    if (type) env->ThrowNew(type, message);
}
template<class Result, class Action> Result invoke(JNIEnv* env, Result failed, Action action) {
    try { std::lock_guard<std::mutex> guard(lane); return action(); }
    catch (const std::exception& error) { failure(env, error.what()); }
    catch (...) { failure(env, "Unknown native office failure"); }
    return failed;
}
Session& current() {
    if (!session) throw std::runtime_error("Office native runtime is not initialized");
    return *session;
}
jlongArray description(JNIEnv* env, const kiyori::office::Description& value) {
    std::vector<jlong> result{value.type, value.parts, value.currentPart, value.widthTwips, value.heightTwips, value.pageCount};
    for (const auto& page : value.pages) result.insert(result.end(), {page.left, page.top, page.width, page.height});
    const auto array = env->NewLongArray(static_cast<jsize>(result.size()));
    if (array) env->SetLongArrayRegion(array, 0, static_cast<jsize>(result.size()), result.data());
    return array;
}
jobjectArray byteStrings(JNIEnv* env, const std::vector<std::string>& values) {
    const auto bytesClass = env->FindClass("[B");
    if (!bytesClass) throw std::runtime_error("Office text allocation failed");
    const auto result = env->NewObjectArray(static_cast<jsize>(values.size()), bytesClass, nullptr);
    env->DeleteLocalRef(bytesClass);
    if (!result) throw std::runtime_error("Office text allocation failed");
    for (std::size_t index = 0; index < values.size(); ++index) {
        const auto& text = values[index];
        const auto value = env->NewByteArray(static_cast<jsize>(text.size()));
        if (!value) throw std::runtime_error("Office text allocation failed");
        env->SetByteArrayRegion(value, 0, static_cast<jsize>(text.size()), reinterpret_cast<const jbyte*>(text.data()));
        env->SetObjectArrayElement(result, static_cast<jsize>(index), value);
        env->DeleteLocalRef(value);
        if (env->ExceptionCheck()) throw std::runtime_error("Office text transfer failed");
    }
    return result;
}
}

#define JNI_OFFICE(name) Java_com_ai_assistance_operit_ui_features_documents_DocumentOfficeNativeBridge_##name

extern "C" JNIEXPORT void JNICALL JNI_OFFICE(initializeNative)(JNIEnv* env, jobject,
        jbyteArray libraryDirectory, jbyteArray dataDirectory, jbyteArray cacheDirectory, jbyteArray apkPath, jobject assets) {
    invoke(env, false, [&] {
        if (initializationAttempted) throw std::runtime_error("Office initialization already attempted; restart its process");
        startupPhase = 1;
        if (!assets) throw std::invalid_argument("Office assets are missing");
        const auto libs = asciiPath(env, libraryDirectory);
        const auto data = asciiPath(env, dataDirectory);
        const auto cache = asciiPath(env, cacheDirectory);
        const auto apk = asciiPath(env, apkPath);
        startupPhase = 2;
        directory(libs); directory(data); directory(data + "/program"); directory(data + "/profile"); directory(cache);
        struct stat status{};
        const auto core = libs + "/liblo-native-code.so";
        if (lstat(core.c_str(), &status) != 0 || !S_ISREG(status.st_mode)) throw std::runtime_error("Office core is not packaged");
        initializationAttempted = true;
        startupPhase = 3;
        library = dlopen(core.c_str(), RTLD_NOW | RTLD_LOCAL);
        if (!library) {
            // linker 原文可能带应用安装路径，只跨 JNI 提供可操作的固定分类。
            const auto* error = dlerror();
            if (error && std::strstr(error, "not accessible for the namespace")) throw std::runtime_error("Office core load failed: namespace");
            if (error && std::strstr(error, "cannot locate symbol")) throw std::runtime_error("Office core load failed: symbol");
            if (error && std::strstr(error, "not found")) throw std::runtime_error("Office core load failed: dependency");
            if (error && (std::strstr(error, "ELF") || std::strstr(error, "e_machine"))) throw std::runtime_error("Office core load failed: ELF");
            throw std::runtime_error("Office core or its dependencies could not be loaded");
        }
        using Initialize = jboolean (*)(JNIEnv*, jstring, jstring, jstring, jobject);
        using Hook = LibreOfficeKit* (*)(const char*, const char*);
        using SetJavaVm = void (*)(JavaVM*);
        startupPhase = 4;
        const auto initialize = reinterpret_cast<Initialize>(dlsym(library, "libreofficekit_initialize"));
        const auto hook = reinterpret_cast<Hook>(dlsym(library, "libreofficekit_hook_2"));
        const auto setJavaVm = reinterpret_cast<SetJavaVm>(dlsym(library, "libreofficekit_set_javavm"));
        if (!initialize || !hook || !setJavaVm) throw std::runtime_error("Office bootstrap symbols are missing");
        // dlopen 不会触发上游 JNI_OnLoad；必须显式注册当前 VM，否则核心的 Android 线程无法附着 JVM。
        JavaVM* vm = nullptr;
        startupPhase = 5;
        if (env->GetJavaVM(&vm) != JNI_OK || !vm) throw std::runtime_error("Office Java VM is unavailable");
        setJavaVm(vm);
        startupPhase = 6;
        auto dataString = env->NewStringUTF(data.c_str());
        if (!dataString) throw std::runtime_error("Office bootstrap allocation failed");
        auto cacheString = env->NewStringUTF(cache.c_str());
        if (!cacheString) throw std::runtime_error("Office bootstrap allocation failed");
        auto apkString = env->NewStringUTF(apk.c_str());
        if (!apkString) throw std::runtime_error("Office bootstrap allocation failed");
        // 上游 Java wrapper 忽略返回值，这里 false/Java 异常必须阻止调用 hook。
        startupPhase = 7;
        const bool initialized = initialize(env, dataString, cacheString, apkString, assets) == JNI_TRUE;
        env->DeleteLocalRef(dataString); env->DeleteLocalRef(cacheString); env->DeleteLocalRef(apkString);
        if (env->ExceptionCheck() || !initialized) throw std::runtime_error("Office resource bootstrap failed");
        startupPhase = 8;
        // Android 的共享资源在 APK /assets，不在解包目录。固定上游 lo_initialize 在 profile
        // 非空时同时覆盖 BRAND_BASE_DIR=program/..，导致 registry/bootstraprc 查找错根。
        // UserInstallation 已由 APK bootstraprc 的 file://$APP_DATA_DIR/profile 指定。
        auto* office = hook((data + "/program").c_str(), nullptr);
        startupPhase = 9;
        session = new Session(office);
        startupPhase = 10;
        return true;
    });
}

extern "C" JNIEXPORT jint JNICALL JNI_OFFICE(startupPhaseNative)(JNIEnv* env, jobject) {
    return invoke<jint>(env, 0, [&] { return startupPhase; });
}

extern "C" JNIEXPORT jlongArray JNICALL JNI_OFFICE(openNative)(JNIEnv* env, jobject, jbyteArray path, jint type) {
    return invoke<jlongArray>(env, nullptr, [&] { return description(env, current().open(bytes(env, path), type)); });
}
extern "C" JNIEXPORT jlongArray JNICALL JNI_OFFICE(describeNative)(JNIEnv* env, jobject) {
    return invoke<jlongArray>(env, nullptr, [&] { return description(env, current().describe()); });
}
extern "C" JNIEXPORT jlongArray JNICALL JNI_OFFICE(setPartNative)(JNIEnv* env, jobject, jint part) {
    return invoke<jlongArray>(env, nullptr, [&] { return description(env, current().setPart(part)); });
}
extern "C" JNIEXPORT jobjectArray JNICALL JNI_OFFICE(partNamesNative)(JNIEnv* env, jobject) {
    return invoke<jobjectArray>(env, nullptr, [&] { return byteStrings(env, current().partNames()); });
}
extern "C" JNIEXPORT jobjectArray JNICALL JNI_OFFICE(sheetGeometryNative)(JNIEnv* env, jobject) {
    return invoke<jobjectArray>(env, nullptr, [&] { return byteStrings(env, current().sheetGeometry()); });
}
extern "C" JNIEXPORT void JNICALL JNI_OFFICE(postCommandNative)(JNIEnv* env, jobject, jbyteArray command, jbyteArray arguments) {
    invoke(env, false, [&] { current().postCommand(bytes(env, command, 256), bytes(env, arguments, 65536)); return true; });
}
extern "C" JNIEXPORT jobjectArray JNICALL JNI_OFFICE(takeCommandResultsNative)(JNIEnv* env, jobject) {
    return invoke<jobjectArray>(env, nullptr, [&] { return byteStrings(env, current().takeCommandResults()); });
}
extern "C" JNIEXPORT jobjectArray JNICALL JNI_OFFICE(interactionNative)(JNIEnv* env, jobject) {
    return invoke<jobjectArray>(env, nullptr, [&] { return byteStrings(env, current().interaction()); });
}
extern "C" JNIEXPORT void JNICALL JNI_OFFICE(selectTextNative)(JNIEnv* env, jobject, jint type, jint x, jint y) {
    invoke(env, false, [&] { current().selectText(type, x, y); return true; });
}
extern "C" JNIEXPORT void JNICALL JNI_OFFICE(commitTextNative)(JNIEnv* env, jobject, jbyteArray command, jbyteArray text) {
    invoke(env, false, [&] { current().commitText(bytes(env, command, 256), bytes(env, text, 65536)); return true; });
}
extern "C" JNIEXPORT jlongArray JNICALL JNI_OFFICE(inspectNative)(JNIEnv* env, jobject, jbyteArray path, jint type) {
    return invoke<jlongArray>(env, nullptr, [&] { return description(env, current().inspect(bytes(env, path), type)); });
}
extern "C" JNIEXPORT jboolean JNICALL JNI_OFFICE(saveNative)(JNIEnv* env, jobject, jbyteArray path, jbyteArray format) {
    return invoke<jboolean>(env, JNI_FALSE, [&] { return current().save(bytes(env, path), bytes(env, format, 4)) ? JNI_TRUE : JNI_FALSE; });
}
extern "C" JNIEXPORT jbyteArray JNICALL JNI_OFFICE(paintNative)(JNIEnv* env, jobject,
        jint part, jint left, jint top, jint width, jint height, jint pixelWidth, jint pixelHeight, jlongArray metadata) {
    return invoke<jbyteArray>(env, nullptr, [&] {
        if (!metadata || env->GetArrayLength(metadata) != 2) throw std::invalid_argument("Office tile metadata must contain mode and revision");
        auto tile = current().paint({part, left, top, width, height, pixelWidth, pixelHeight});
        if (tile.revision > LLONG_MAX) throw std::runtime_error("Office render revision overflow");
        const jlong values[] = {tile.mode, static_cast<jlong>(tile.revision)};
        env->SetLongArrayRegion(metadata, 0, 2, values);
        if (env->ExceptionCheck()) return static_cast<jbyteArray>(nullptr);
        const auto output = env->NewByteArray(static_cast<jsize>(tile.pixels.size()));
        if (output) env->SetByteArrayRegion(output, 0, static_cast<jsize>(tile.pixels.size()), reinterpret_cast<const jbyte*>(tile.pixels.data()));
        return output;
    });
}
extern "C" JNIEXPORT jlong JNICALL JNI_OFFICE(revisionNative)(JNIEnv* env, jobject) {
    return invoke<jlong>(env, -1, [&] {
        const auto value = current().revision();
        if (value > LLONG_MAX) throw std::runtime_error("Office render revision overflow");
        return static_cast<jlong>(value);
    });
}
extern "C" JNIEXPORT void JNICALL JNI_OFFICE(closeNative)(JNIEnv* env, jobject) {
    invoke(env, false, [&] { current().close(); return true; });
}
