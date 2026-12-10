package com.webtoapp.embedded

import android.content.Context
import com.webtoapp.core.apkbuilder.ApkBuilder
import com.webtoapp.data.model.AppType
import com.webtoapp.data.model.WebApp
import java.io.File
import java.util.UUID

object AppStudioProjects {
    fun prepare(app: WebApp, existing: List<WebApp>, creating: Boolean): WebApp {
        require(app.name.isNotBlank() && app.name.length <= 160 && app.name.none { it.isISOControl() }) { "INVALID_ARGUMENT: 应用名称为空、过长或含控制字符" }
        val custom = app.apkExportConfig?.customPackageName
        if (custom != null) AppStudioInputs.packageName(custom)
        if (app.packageName != null) AppStudioInputs.packageName(app.packageName)
        val prepared = when (app.appType) {
            AppType.WEB -> app.copy(url = AppStudioInputs.url(app.url))
            AppType.MULTI_WEB -> {
                val cfg = requireNotNull(app.multiWebConfig) { "INVALID_ARGUMENT: 多网页配置缺失" }
                require(cfg.sites.isNotEmpty() && cfg.displayMode in setOf("TABS", "CARDS", "DRAWER")) { "INVALID_ARGUMENT: 多网页站点或展示模式无效" }
                app.copy(multiWebConfig = cfg.copy(sites = cfg.sites.map { site ->
                    if (site.type == "URL") site.copy(url = AppStudioInputs.url(site.url)) else site
                }))
            }
            else -> app
        }.let { candidate ->
            if (creating && custom == null && candidate.packageName == null)
                candidate.copy(packageName = "com.w2a.a" + UUID.randomUUID().toString().replace("-", "")) else candidate
        }
        val resolved = ApkBuilder.resolvePackageName(prepared)
        require(existing.none { it.id != prepared.id && ApkBuilder.resolvePackageName(it) == resolved }) {
            "INVALID_ARGUMENT: 包名已被其他项目使用：$resolved"
        }
        prepared.apkExportConfig?.let { cfg ->
            require(cfg.customVersionCode == null || cfg.customVersionCode > 0) { "INVALID_ARGUMENT: version_code 必须为正整数" }
            require(cfg.customVersionName == null || cfg.customVersionName.isNotBlank()) { "INVALID_ARGUMENT: version_name 不能为空" }
        }
        return prepared
    }

    fun validateIcon(context: Context, app: WebApp) {
        app.iconPath?.takeIf { it.isNotBlank() }?.let { path ->
            if (path.startsWith("content://")) {
                val tmp = File.createTempFile("studio-icon-", ".img", context.cacheDir)
                try {
                    context.contentResolver.openInputStream(android.net.Uri.parse(path)).use { source ->
                        requireNotNull(source) { "INVALID_ARGUMENT: 无法读取图标" }
                        tmp.outputStream().use { target ->
                            val buffer = ByteArray(8192)
                            var total = 0L
                            while (true) {
                                val n = source.read(buffer)
                                if (n < 0) break
                                total += n
                                require(total <= 16L * 1024 * 1024) { "INVALID_ARGUMENT: 图标超过 16 MB" }
                                target.write(buffer, 0, n)
                            }
                        }
                    }
                    AppStudioInputs.icon(tmp)
                } finally { tmp.delete() }
            } else AppStudioInputs.icon(File(path))
        }
    }
}
