package com.kiyori.feature.toolbox.screens.performance

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kiyori.app.theme.KiyoriTheme
import com.kiyori.runtime.performance.monitor.PerformanceMonitor

/** 同 APK 独立工作台；主进程共享权限/采样 owner，不另启第二套应用运行时。 */
class PerformanceMonitorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KiyoriTheme { PerformanceMonitorScreen { finish() } } }
    }
    override fun onStart() { super.onStart(); PerformanceMonitor.get(this).attach() }
    override fun onStop() { PerformanceMonitor.get(this).detach(); super.onStop() }

    companion object {
        fun intent(context: Context) = Intent(context, PerformanceMonitorActivity::class.java)
        fun open(context: Context) {
            var host = context
            while (host is ContextWrapper && host !is Activity) host = host.baseContext
            context.startActivity(intent(context).apply { if (host !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }
    }
}

