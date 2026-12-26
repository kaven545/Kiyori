package io.legado.app.embedded

import android.app.Application
import androidx.annotation.MainThread
import io.legado.app.App
import io.legado.app.help.config.AppConfigStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import splitties.init.injectAsAppCtx

/** 阅读子进程启动阶段状态机，禁止将偏好原文写入失败码。 */
internal sealed interface ReaderBootState {
    data object Idle : ReaderBootState
    data class Reading(val epoch: Long) : ReaderBootState
    data object Installing : ReaderBootState
    data object Ready : ReaderBootState
    data class Failed(val stage: String, val code: String) : ReaderBootState
}

/** 宿主仅在 :reader 进程的 Application 启动时调用。 */
object LegadoReaderRuntime {
    private val _bootState = MutableStateFlow<ReaderBootState>(ReaderBootState.Idle)
    internal val bootState: StateFlow<ReaderBootState> = _bootState.asStateFlow()

    /** 主进程文件窗口只解析目录，不初始化阅读数据库、偏好或 WebView。 */
    fun fileManagerRoot(host: android.content.Context): java.io.File =
        java.io.File(host.getExternalFilesDir(null) ?: host.filesDir, "legado-md3")

    @MainThread
    fun initialize(application: Application, processName: String, design: ReaderDesign) {
        check(processName == "${application.packageName}:reader") { "阅读初始化只能在 :reader 进程运行" }
        ReaderProxyBridge.install(application)
        ReaderDesignOwner.install(design)
        ReaderDesignOwner.registerLiveReceiver(application)
        // 配置必须早于任何 CookieManager、浏览器或书源规则。
        ReaderWebView.configure(application)
        ReaderContextOwner.install(application)
        // AndroidX Startup 的 Provider 仅在主进程运行。Splitties 系统服务访问器
        // 也依赖该上下文，必须在阅读子进程显式安装，并保持阅读的存储边界。
        appCtx.injectAsAppCtx()
        val app = App(application)
        var stage = "reading"
        try {
            _bootState.value = ReaderBootState.Reading(AppConfigStore.currentGeneration)
            AppConfigStore.init(app)
            stage = "installing"
            _bootState.value = ReaderBootState.Installing
            app.finishInitialization()
            _bootState.value = ReaderBootState.Ready
        } catch (t: Throwable) {
            _bootState.value = ReaderBootState.Failed(stage, t.javaClass.simpleName)
            throw t
        }
    }
}
