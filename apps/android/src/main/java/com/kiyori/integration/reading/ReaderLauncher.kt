package com.kiyori.integration.reading

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.legado.app.embedded.DocumentReadActivity
import io.legado.app.ui.config.ConfigTag
import io.legado.app.ui.main.MainIntent

/** 只提供入口。书架、主题、正文和进度均由同一 MD3 运行时维护。 */
internal object ReaderLauncher {
    fun openShelf(context: Context) {
        launchWithoutSlide(context, MainIntent.createHomeIntent(context))
    }

    fun openSettings(context: Context, configTag: String? = null) {
        launchWithoutSlide(context, MainIntent.createIntent(context, configTag))
    }

    /** 直达阅读模块「朗读与听书」中心（供 Kiyori 设置 › 语音 › 朗读与听书 调用）。 */
    fun openReadAloudSettings(context: Context) {
        openSettings(context, ConfigTag.READ_ALOUD_CONFIG)
    }

    fun openBookSources(context: Context) {
        launchWithoutSlide(context, MainIntent.createBookSourceManageIntent(context))
    }

    fun openDocument(context: Context, uri: Uri, mime: String) {
        launchWithoutSlide(context, DocumentReadActivity.createIntent(context, uri, mime))
    }

    private fun launchWithoutSlide(context: Context, intent: Intent) {
        // 阅读是工具箱直接进入的工作区，与图片生成等独立进程工具保持一致，不触发系统右进左出侧滑。
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        val hostActivity = context.findHostActivity()
        if (hostActivity == null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // 同步主进程「设置 - 界面定制」最新全局外观快照，确保阅读进程与全应用主题完全一致。
        com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.applyTo(intent)
        context.startActivity(intent)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            hostActivity?.let { activity ->
                @Suppress("DEPRECATION")
                activity.overridePendingTransition(0, 0)
            }
        }
    }

    private tailrec fun Context.findHostActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findHostActivity()
        else -> null
    }
}
