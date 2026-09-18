#include <jni.h>
#include <cstdlib>

extern "C" JNIEXPORT jboolean libreofficekit_initialize(JNIEnv*, jstring, jstring, jstring, jobject) {
    return JNI_FALSE;
}
extern "C" JNIEXPORT void* libreofficekit_hook_2(const char*, const char*) {
    std::abort(); // 错误 bootstrap 后调用 hook 是测试失败，不能被 Java 异常掩盖。
}
