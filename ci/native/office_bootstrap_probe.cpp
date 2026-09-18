#include <jni.h>
#include <cstdlib>

static JavaVM* registeredVm = nullptr;
extern "C" JNIEXPORT void libreofficekit_set_javavm(JavaVM* vm) {
    if (!vm || registeredVm) std::abort();
    registeredVm = vm;
}
extern "C" JNIEXPORT jboolean libreofficekit_initialize(JNIEnv* env, jstring, jstring, jstring, jobject) {
    JavaVM* actualVm = nullptr;
    // 真实 JVM 检查注册顺序和身份，缺失注册不能被后续 bootstrap=false 掩盖。
    if (env->GetJavaVM(&actualVm) != JNI_OK || !registeredVm || registeredVm != actualVm) std::abort();
    return JNI_FALSE;
}
extern "C" JNIEXPORT void* libreofficekit_hook_2(const char*, const char*) {
    std::abort(); // 错误 bootstrap 后调用 hook 是测试失败，不能被 Java 异常掩盖。
}
