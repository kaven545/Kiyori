package io.legado.app.embedded

import android.app.Application
import androidx.annotation.MainThread
import io.legado.app.App
import splitties.init.injectAsAppCtx

/** 宿主仅在 :reader 进程的 Application 启动时调用。 */
object LegadoReaderRuntime {
    @MainThread
    fun initialize(application: Application, processName: String) {
        check(processName == "${application.packageName}:reader") { "阅读初始化只能在 :reader 进程运行" }
        // 配置必须早于任何 CookieManager、浏览器或书源规则。
        ReaderWebView.configure(application)
        ReaderContextOwner.install(application)
        // AndroidX Startup 的 Provider 仅在主进程运行，阅读须显式初始化 Splitties。
        appCtx.injectAsAppCtx()
        App(application).initialize()
    }
}
