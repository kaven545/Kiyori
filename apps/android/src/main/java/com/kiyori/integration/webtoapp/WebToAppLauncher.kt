package com.kiyori.integration.webtoapp

import android.content.Context
import android.content.Intent
import com.kiyori.platform.util.LocaleUtils
import com.webtoapp.embedded.WebToAppDesign
import com.webtoapp.ui.MainActivity

/** 保留工具来源栈；独立进程工具不增加系统 Activity 侧滑，并同步外观与语言快照。 */
internal object WebToAppLauncher {
    fun intent(context: Context, initialRoute: String? = null): Intent =
        Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            com.kiyori.integration.imagegeneration.KiyoriImageGenerationAppearance.applyTo(this)
            putExtra(WebToAppDesign.EXTRA_HOST_LANGUAGE, LocaleUtils.getCurrentLanguage(context))
            if (!initialRoute.isNullOrBlank()) {
                putExtra(WebToAppDesign.EXTRA_INITIAL_ROUTE, initialRoute)
            }
        }

    fun open(context: Context, initialRoute: String? = null) {
        var host = context
        while (host is android.content.ContextWrapper && host !is android.app.Activity) {
            host = host.baseContext
        }
        context.startActivity(
            intent(context, initialRoute).apply {
                if (host !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}
