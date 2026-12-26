package com.webtoapp.embedded

import android.app.Application
import android.content.Context
import android.webkit.WebView
import com.webtoapp.WebToAppApplication

/** 由宿主在任何上游组件启动前建立；主进程不会加载上游数据库或 Koin。 */
object WebToAppRuntime {
    private var delegate: WebToAppApplication? = null
    val initialized: Boolean get() = delegate != null
    fun imageLoader(): coil.ImageLoader = checkNotNull(delegate).newImageLoader()
    fun ownsProcess(process: String, packageName: String): Boolean =
        process.startsWith("$packageName:webtoapp") ||
            com.webtoapp.core.engine.GeckoRuntimeProvisioner.isGeckoChildProcess()

    fun initialize(application: Application, process: String) {
        check(ownsProcess(process, application.packageName))
        if (delegate != null) return
        WebToAppProxyBridge.install(application)
        val isStudioProcess = process == "${application.packageName}:webtoapp"
        if (isStudioProcess && android.os.Build.VERSION.SDK_INT >= 28) {
            WebView.setDataDirectorySuffix("webtoapp")
        }
        val runtime = WebToAppApplication()
        delegate = runtime
        runtime.initializeEmbedded(application, isStudioProcess)
    }
    @Synchronized
    fun createSigner(application: Context): com.webtoapp.core.apkbuilder.JarSigner {
        val signer = com.webtoapp.core.apkbuilder.JarSigner(application)
        val prefs = application.getSharedPreferences("integration_migration", Context.MODE_PRIVATE)
        if (prefs.getBoolean("legacy_signing_checked", false)) return signer
        val hostFiles = java.io.File(application.applicationInfo.dataDir, "files")
        val existing = listOf("pkcs12.keystore", "jks.jks").map { java.io.File(hostFiles, it) }.filter { it.isFile }
        if (existing.isNotEmpty()) {
            // 沿用旧 owner 的 PKCS12 → JKS 选择顺序；所有旧输入无效时不得改用新签名。
            val imported = existing.firstOrNull {
                signer.importKeystore(it, "android") is com.webtoapp.core.apkbuilder.JarSigner.KeystoreImportResult.Success
            }
            check(imported != null) { "Cannot migrate existing webpage signing identity" }
        }
        check(prefs.edit().putBoolean("legacy_signing_checked", true).commit()) { "Cannot persist signing migration" }
        return signer
    }
}

class WebToAppFileProvider : androidx.core.content.FileProvider() {
    override fun attachInfo(context: Context, info: android.content.pm.ProviderInfo) {
        super.attachInfo(WebToAppContext.wrap(context), info)
    }
}

abstract class WebToAppDocumentsProvider : android.provider.DocumentsProvider() {
    override fun attachInfo(context: Context, info: android.content.pm.ProviderInfo) {
        super.attachInfo(WebToAppContext.wrap(context), info)
    }
}

open class WebToAppComponentActivity : androidx.activity.ComponentActivity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(WebToAppContext.wrap(base)) }
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        // MainActivity 自行接宿主快照与首读，其他同进程直接入口沿用原同步语言契约。
        if (this !is com.webtoapp.ui.MainActivity) {
            StudioStartupLanguage.requireSavedForDirectEntry(this)
        }
        super.onCreate(savedInstanceState)
    }
}

open class WebToAppCompatActivity : androidx.appcompat.app.AppCompatActivity() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(WebToAppContext.wrap(base)) }
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        StudioStartupLanguage.requireSavedForDirectEntry(this)
        super.onCreate(savedInstanceState)
    }
}

abstract class WebToAppService : android.app.Service() {
    override fun attachBaseContext(base: Context) { super.attachBaseContext(WebToAppContext.wrap(base)) }
    override fun onCreate() {
        StudioStartupLanguage.requireSavedForDirectEntry(this)
        super.onCreate()
    }
}
