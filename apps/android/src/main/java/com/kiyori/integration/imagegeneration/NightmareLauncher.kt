package com.kiyori.integration.imagegeneration

import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.abrah.nightmare.MainActivity

/** 入口兼容层不加载原生库，不创建第二任务 owner，不改变原版主题。 */
internal object NightmareLauncher {
    fun supported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 31) return true
        Toast.makeText(context, "图片生成需要 Android 12 或更高版本", Toast.LENGTH_LONG).show()
        return false
    }
    fun intent(context: Context, settings: Boolean = false): Intent = Intent(context, MainActivity::class.java).apply {
        if (settings) putExtra("nightmare.initial_view", "settings")
    }
    fun open(context: Context) {
        if (supported(context)) context.startActivity(intent(context))
    }
}
