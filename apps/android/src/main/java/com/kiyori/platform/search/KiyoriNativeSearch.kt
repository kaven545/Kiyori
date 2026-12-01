package com.kiyori.platform.search

import kotlinx.coroutines.suspendCancellableCoroutine

/** 代码搜索的 JNI 适配；授权、路径映射与 IO 调度由现有文件工具持有。 */
internal object KiyoriNativeSearch {
    init {
        System.loadLibrary("kiyori_search_jni")
    }

    /** 保留既有同步 JNI ABI。Android 文件工具使用下方支持协程取消的入口。 */
    @JvmStatic
    external fun searchJson(
        path: String,
        patterns: Array<String>,
        filePattern: String,
        caseInsensitive: Boolean,
        literal: Boolean,
        contextLines: Int,
        maxResults: Int
    ): String

    suspend fun search(
        path: String,
        patterns: Array<String>,
        filePattern: String,
        caseInsensitive: Boolean,
        literal: Boolean,
        contextLines: Int,
        maxResults: Int,
    ): String = suspendCancellableCoroutine { continuation ->
        if (!continuation.isActive) return@suspendCancellableCoroutine
        val handle = openSearchCancellation()
        check(handle > 0) { "native search cancellation handle limit reached" }
        try {
            // 回调可在另一个线程运行，取消时只发信号；本线程负责在 JNI 退出后释放。
            continuation.invokeOnCancellation { cancelSearch(handle) }
            if (continuation.isActive) {
                continuation.resumeWith(runCatching {
                    searchCancellableJson(handle, path, patterns, filePattern, caseInsensitive, literal,
                        contextLines, maxResults)
                })
            }
        } finally {
            closeSearchCancellation(handle)
        }
    }

    @JvmStatic private external fun openSearchCancellation(): Long
    @JvmStatic private external fun cancelSearch(handle: Long)
    @JvmStatic private external fun closeSearchCancellation(handle: Long)

    @JvmStatic
    private external fun searchCancellableJson(
        handle: Long,
        path: String,
        patterns: Array<String>,
        filePattern: String,
        caseInsensitive: Boolean,
        literal: Boolean,
        contextLines: Int,
        maxResults: Int,
    ): String
}
