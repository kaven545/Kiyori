package com.kiyori.platform.search

/** Stateless 搜索的唯一 JNI 入口；授权和路径映射由现有文件工具 owner 处理。 */
internal object KiyoriNativeSearch {
    init {
        System.loadLibrary("kiyori_search_jni")
    }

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
}
