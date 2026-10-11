package com.kiyori.runtime.browser.browser

import android.webkit.JavascriptInterface
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import org.json.JSONObject

internal fun StandardBrowserSessionTools.installBrowserPageDiagnostics(session: BrowserToolSession) {
    session.webView.addJavascriptInterface(BrowserPageDiagnosticBridge(this, session), "KiyoriPageDiagnosticBridge")
    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
        session.diagnosticDocumentStartHandler = WebViewCompat.addDocumentStartJavaScript(
            session.webView, browserPageDiagnosticScript(), setOf("*"),
        )
    }
}

/** 只记录异常，不修改页面 API、事件传播、网络或媒体状态；所有 frame 共用原日志 owner。 */
internal fun browserPageDiagnosticScript(): String = """
    (function() {
        if (window.__kiyoriPageDiagnostics) return;
        const bridge = window.KiyoriPageDiagnosticBridge;
        if (!bridge || typeof bridge.report !== 'function') return;
        window.__kiyoriPageDiagnostics = true;
        const post = function(event, message, details) {
            try {
                bridge.report(JSON.stringify({event: event, message: message,
                    frameUrl: String(location.href), mainFrame: window === window.top, details: details || {}}));
            } catch (_) { /* 诊断失败不得向页面抛出第二个异常或形成 console 递归。 */ }
        };
        const errorText = function(value) {
            if (value instanceof Error) return value.stack || (value.name + ': ' + value.message);
            if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') return String(value);
            // 未处理 Promise 的任意对象可能包含表单或凭据，不遍历对象/执行其自定义 getter。
            return value == null ? String(value) : '[non-Error rejection object]';
        };
        window.addEventListener('error', function(event) {
            if (event.target && event.target !== window) {
                const target = event.target;
                const mediaError = (target.tagName === 'VIDEO' || target.tagName === 'AUDIO') ? target.error : null;
                post('JS_RESOURCE_ERROR', 'Resource failed to load', {
                    resourceUrl: target.currentSrc || target.src || target.href || '', element: target.tagName || '',
                    mediaErrorCode: mediaError ? String(mediaError.code) : '',
                    mediaErrorMessage: mediaError ? String(mediaError.message || '') : ''});
            } else {
                post('JS_UNCAUGHT_ERROR', event.error ? errorText(event.error) : String(event.message || ''), {
                    sourceUrl: event.filename || '', lineNumber: String(event.lineno || 0),
                    columnNumber: String(event.colno || 0)});
            }
        }, true);
        window.addEventListener('unhandledrejection', function(event) {
            post('JS_UNHANDLED_REJECTION', errorText(event.reason));
        });
        window.addEventListener('securitypolicyviolation', function(event) {
            post('CSP_VIOLATION', 'Content Security Policy violation', {
                resourceUrl: event.blockedURI || '', directive: event.effectiveDirective || '',
                disposition: event.disposition || '', sourceUrl: event.sourceFile || '',
                lineNumber: String(event.lineNumber || 0)});
        });
    })();
""".trimIndent()

private class BrowserPageDiagnosticBridge(
    private val tools: StandardBrowserSessionTools,
    private val session: BrowserToolSession,
) {
    @JavascriptInterface
    fun report(payload: String?) {
        if (payload == null) return
        try {
            val item = JSONObject(payload)
            val event = item.optString("event")
            if (event !in setOf("JS_RESOURCE_ERROR", "JS_UNCAUGHT_ERROR", "JS_UNHANDLED_REJECTION", "CSP_VIOLATION")) return
            val details = linkedMapOf("frameUrl" to item.optString("frameUrl"), "mainFrame" to item.optBoolean("mainFrame").toString())
            val supplied = item.optJSONObject("details")
            // 桥只接受已声明的元信息，不接受网页通过任意字段注入正文、请求头或凭据。
            listOf("resourceUrl", "sourceUrl", "element", "lineNumber", "columnNumber", "directive", "disposition", "mediaErrorCode", "mediaErrorMessage").forEach { key ->
                if (supplied?.has(key) == true) details[key] = supplied.optString(key)
            }
            tools.recordBrowserDiagnostic(
                level = BrowserDiagnosticLevel.ERROR, category = BrowserDiagnosticCategory.WEBVIEW,
                event = event, session = session, message = item.optString("message"), details = details,
            )
        } catch (error: Exception) {
            tools.recordBrowserDiagnostic(
                level = BrowserDiagnosticLevel.WARNING, category = BrowserDiagnosticCategory.WEBVIEW,
                event = "PAGE_DIAGNOSTIC_INVALID_PAYLOAD", session = session,
                message = "Unable to decode page diagnostic", details = mapOf("errorType" to error.javaClass.simpleName),
            )
        }
    }
}
