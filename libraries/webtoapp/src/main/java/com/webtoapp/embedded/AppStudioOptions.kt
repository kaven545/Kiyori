package com.webtoapp.embedded

import com.webtoapp.data.model.*
import org.json.JSONObject

/** 一次解析项目选项；创建、更新与 HTML 运行配置使用同一结果。 */
internal object AppStudioOptions {
    fun apply(app: WebApp, request: JSONObject): WebApp {
        val old = app.webViewConfig
        fun flag(key: String, previous: Boolean) = if (request.has(key)) request.getBoolean(key) else previous
        val orientation = when {
            request.has("orientation") -> OrientationMode.valueOf(request.getString("orientation"))
            request.has("landscape") -> if (request.getBoolean("landscape")) OrientationMode.LANDSCAPE else OrientationMode.PORTRAIT
            else -> old.orientationMode
        }
        val ua = if (request.has("user_agent")) request.getString("user_agent").trim().takeIf(String::isNotEmpty) else old.customUserAgent
        val view = old.copy(
            fullscreenEnabled = flag("fullscreen", old.fullscreenEnabled),
            hideToolbar = flag("fullscreen", old.hideToolbar),
            browserToolbarEnabled = when {
                request.has("browser_toolbar_enabled") -> request.getBoolean("browser_toolbar_enabled")
                request.has("hide_toolbar") -> !request.getBoolean("hide_toolbar")
                else -> old.browserToolbarEnabled
            },
            desktopMode = flag("desktop_mode", old.desktopMode),
            orientationMode = orientation, landscapeMode = orientation == OrientationMode.LANDSCAPE,
            javaScriptEnabled = flag("enable_javascript", old.javaScriptEnabled),
            domStorageEnabled = flag("enable_local_storage", old.domStorageEnabled),
            customUserAgent = ua,
            userAgentMode = if (request.has("user_agent")) { if (ua == null) UserAgentMode.DEFAULT else UserAgentMode.CUSTOM } else old.userAgentMode,
        )
        val cfg = app.apkExportConfig ?: ApkExportConfig()
        fun rules(key: String, previous: List<String>): List<String> = if (!request.has(key)) previous else {
            val values = request.getJSONArray(key)
            (0 until values.length()).map { values.getString(it).trim() }.filter(String::isNotEmpty).distinct()
        }
        return app.copy(
            webViewConfig = view,
            htmlConfig = app.htmlConfig?.copy(enableJavaScript = view.javaScriptEnabled, enableLocalStorage = view.domStorageEnabled),
            adBlockEnabled = flag("ad_block_enabled", app.adBlockEnabled),
            adBlockRules = rules("ad_block_rules", app.adBlockRules),
            adBlockSubscriptions = rules("ad_block_subscriptions", app.adBlockSubscriptions),
            apkExportConfig = cfg.copy(
                customVersionName = if (request.has("version_name")) request.getString("version_name").trim() else cfg.customVersionName,
                customVersionCode = if (request.has("version_code")) request.getInt("version_code") else cfg.customVersionCode,
                engineType = if (request.has("engine_type")) request.getString("engine_type") else cfg.engineType,
                androidTvMode = flag("android_tv_mode", cfg.androidTvMode),
                perAppSigningEnabled = flag("per_app_signing", cfg.perAppSigningEnabled),
                backgroundRunEnabled = flag("background_run_enabled", cfg.backgroundRunEnabled),
                notificationEnabled = flag("notification_enabled", cfg.notificationEnabled),
                forceFullRebuild = flag("force_full_rebuild", cfg.forceFullRebuild),
                autoVersionBump = flag("auto_version_bump", cfg.autoVersionBump),
            ),
        )
    }
}
