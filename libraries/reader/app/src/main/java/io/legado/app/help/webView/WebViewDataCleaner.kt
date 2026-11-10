package io.legado.app.help.webView

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebViewDatabase
import io.legado.app.embedded.ReaderWebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

object WebViewDataCleaner {

    suspend fun clear(context: Context) {
        ReaderWebView.requireConfigured()
        withContext(Dispatchers.Main.immediate) {
            clearPlatformData(context.applicationContext)
        }

        withContext(Dispatchers.IO) {
            ReaderWebView.clearDataDirectories(context)
        }
    }

    private suspend fun clearPlatformData(context: Context) {
        val cookieManager = CookieManager.getInstance()
        suspendCancellableCoroutine { continuation ->
            cookieManager.removeAllCookies {
                if (continuation.isActive) {
                    continuation.resume(Unit)
                }
            }
        }
        cookieManager.flush()
        WebStorage.getInstance().deleteAllData()
        WebViewDatabase.getInstance(context).apply {
            clearFormData()
            clearHttpAuthUsernamePassword()
        }
    }
}
