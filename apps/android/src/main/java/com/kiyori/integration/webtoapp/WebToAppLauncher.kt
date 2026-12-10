package com.kiyori.integration.webtoapp

import android.content.Context
import android.content.Intent
import com.webtoapp.ui.MainActivity

/** 保留工具来源栈；独立进程工具不增加系统 Activity 侧滑。 */
internal object WebToAppLauncher {
    fun intent(context: Context) = Intent(context, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.applyTo(this)
    }
    fun open(context: Context) {
        var host = context
        while (host is android.content.ContextWrapper && host !is android.app.Activity) host = host.baseContext
        context.startActivity(intent(context).apply {
            if (host !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }
}
