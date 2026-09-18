#include <jni.h>
#include <cstdlib>
#include <cstring>
#include <stdexcept>
#include "upstream/LibreOfficeKit.h"

static JavaVM* registeredVm = nullptr;
extern "C" JNIEXPORT void libreofficekit_set_javavm(JavaVM* vm) {
    if (!vm || registeredVm) std::abort();
    registeredVm = vm;
}
extern "C" JNIEXPORT jboolean libreofficekit_initialize(JNIEnv* env, jstring, jstring, jstring, jobject) {
    JavaVM* actualVm = nullptr;
    // 真实 JVM 检查注册顺序和身份，缺失注册不能被后续 bootstrap=false 掩盖。
    if (env->GetJavaVM(&actualVm) != JNI_OK || !registeredVm || registeredVm != actualVm) std::abort();
    const auto* mode = std::getenv("KIYORI_OFFICE_PROBE_MODE");
    if (mode && std::strcmp(mode, "java_exception") == 0) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "probe Java bootstrap failure");
        return JNI_TRUE;
    }
    return mode && std::strcmp(mode, "resource") != 0 ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT void* libreofficekit_hook_2(const char* program, const char* profile) {
    // 固定上游遇到非空 profile 会把 BRAND_BASE_DIR 改成 program/..，破坏 APK /assets 资源根。
    // profile 已由随包 bootstraprc 的 APP_DATA_DIR 指定，Android hook 不能再次覆盖。
    if (profile || !program || std::strlen(program) < 8 ||
        std::strcmp(program + std::strlen(program) - 8, "/program") != 0)
        throw std::runtime_error("Android bootstrap resource root was overridden");
    const auto* mode = std::getenv("KIYORI_OFFICE_PROBE_MODE");
    if (mode && std::strcmp(mode, "hook_exception") == 0) throw std::runtime_error("probe hook failure");
    if (mode && std::strcmp(mode, "null_api") == 0) return nullptr;
    if (mode && (std::strcmp(mode, "short_api") == 0 || std::strcmp(mode, "success") == 0)) {
        static LibreOfficeKitClass api{};
        api.nSize = std::strcmp(mode, "success") == 0 ? sizeof(api) : 1;
        api.documentLoadWithOptions = [](LibreOfficeKit*, const char*, const char*) -> LibreOfficeKitDocument* { std::abort(); };
        api.getError = [](LibreOfficeKit*) -> char* { std::abort(); };
        api.freeError = [](char*) { std::abort(); };
        static LibreOfficeKit office{&api};
        return &office;
    }
    std::abort(); // 错误 bootstrap 后调用 hook 是测试失败，不能被 Java 异常掩盖。
}
