package com.kiyori.integration.imagegeneration

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.abrah.nightmare.MainActivity

/** 入口仅交接来源和已解析的外观快照，不加载原生库或创建第二任务 owner。 */
internal object NightmareLauncher {
    val isAvailable: Boolean get() = Build.VERSION.SDK_INT >= 31

    fun supported(context: Context): Boolean {
        if (isAvailable) return true
        Toast.makeText(context, com.ai.assistance.operit.R.string.ks_unsupported, Toast.LENGTH_LONG).show()
        return false
    }
    fun intent(context: Context, settings: Boolean = false, initialView: String? = null): Intent = Intent(context, MainActivity::class.java).apply {
        // 工具是工具箱的直接工作区；独立进程不应额外引入系统 Activity 侧滑层级。
        addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        KiyoriImageGenerationAppearance.applyTo(this)
        val destination = initialView ?: if (settings) "settings" else null
        if (destination != null) putExtra("nightmare.initial_view", destination)
    }
    fun open(context: Context) {
        if (supported(context)) context.startActivity(intent(context))
    }
    fun openSettings(context: Context) {
        if (supported(context)) context.startActivity(intent(context, initialView = "settings"))
    }
    fun openModels(context: Context) {
        if (supported(context)) context.startActivity(intent(context, initialView = "models"))
    }
}
