package com.kiyori.feature.token.webview

import android.webkit.JavascriptInterface
import com.kiyori.platform.util.AppLogger

/** JavaScript接口，用于从WebView中接收回调 */
class DeepseekJsInterface(
        private val onKeysReceived: (String) -> Unit,
        private val onKeyCreated: (String) -> Unit,
        private val onKeyDeleted: (Boolean) -> Unit,
        private val onError: (String) -> Unit
) {
    private val TAG = "DeepseekJsInterface"

    @JavascriptInterface
    fun onKeysReceived(json: String) {
        try {
            AppLogger.d(TAG, "keys received")
            onKeysReceived.invoke(json)
        } catch (e: Exception) {
            AppLogger.e(TAG, "bridge callback failed type=${e.javaClass.simpleName}")
            onError.invoke("Error processing keys: ${e.message}")
        }
    }

    @JavascriptInterface
    fun onKeyCreated(key: String) {
        try {
            AppLogger.d(TAG, "key created")
            onKeyCreated.invoke(key)
        } catch (e: Exception) {
            AppLogger.e(TAG, "bridge callback failed type=${e.javaClass.simpleName}")
            onError.invoke("Error processing created key: ${e.message}")
        }
    }

    @JavascriptInterface
    fun onKeyDeleted(success: Boolean) {
        try {
            AppLogger.d(TAG, "Key deleted: $success")
            onKeyDeleted.invoke(success)
        } catch (e: Exception) {
            AppLogger.e(TAG, "bridge callback failed type=${e.javaClass.simpleName}")
            onError.invoke("Error processing key deletion: ${e.message}")
        }
    }

    @JavascriptInterface
    fun onError(error: String) {
        try {
            AppLogger.e(TAG, "bridge failure")
            onError.invoke(error)
        } catch (e: Exception) {
            AppLogger.e(TAG, "bridge callback failed type=${e.javaClass.simpleName}")
        }
    }
}
