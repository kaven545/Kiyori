package com.kiyori.platform.ai

/**
 * Android 与 Dart 共用同一 Rust 请求编译器。JNI 只接收已装配的请求，不取得 API key、
 * HTTP client 或 Room；编译失败明确终止，禁止通过旧实现静默改变请求语义。
 */
internal object KiyoriResponsesCore {
    init {
        System.loadLibrary("kiyori_runtime_jni")
    }

    @JvmStatic
    external fun compileRequest(source: String, plainReasoningReplay: Boolean): String

    @JvmStatic
    external fun compileModelRequest(source: String, configuration: String): String

    @JvmStatic
    external fun applyRequestFeatures(source: String): String

    @JvmStatic
    external fun resolveModelProfile(source: String): String

    @JvmStatic
    external fun projectUsage(source: String): String

    @JvmStatic
    external fun observeUsage(previous: String, update: String): String

    /** wire 编码只在薄适配中解释，不依赖 Kotlin/Rust enum 的 ordinal。 */
    @JvmStatic
    external fun classifyHttpFailure(status: Int, resume: Boolean): Int

    @JvmStatic
    external fun compileToolDiscovery(source: String, enabled: Boolean): String

    @JvmStatic
    external fun compilePromptCacheKey(source: String): String

    @JvmStatic
    external fun coordinateToolInvocation(source: String): String

    @JvmStatic
    external fun classifyCancellationReceipt(source: String): String

    @JvmStatic
    external fun openCommittedStream(localExecutionId: String): Long

    @JvmStatic
    external fun committedStreamAction(handle: Long, operation: Int, payload: String): String

    @JvmStatic
    external fun closeCommittedStream(handle: Long)
}
