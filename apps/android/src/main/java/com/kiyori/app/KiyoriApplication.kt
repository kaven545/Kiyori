package com.kiyori.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.os.Process
import android.system.Os
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.work.Configuration as WorkConfiguration
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import coil.disk.DiskCache
import coil.request.CachePolicy
import com.ai.assistance.operit.BuildConfig
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.AIForegroundService
import com.ai.assistance.operit.core.application.ActivityLifecycleManager
import com.ai.assistance.operit.core.config.SystemPromptConfig
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.preferences.WakeWordPreferences
import com.ai.assistance.operit.ui.features.chat.webview.LocalWebServer
import com.ai.assistance.operit.util.WaifuMessageProcessor
import com.ai.assistance.showerclient.ShowerEnvironment
import com.ai.assistance.showerclient.ShowerLogSink
import com.kiyori.data.backup.RoomDatabaseBackupPreferences
import com.kiyori.data.preferences.CharacterCardManager
import com.kiyori.data.preferences.ExternalHttpApiPreferences
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.data.preferences.initAndroidPermissionPreferences
import com.kiyori.data.preferences.initUserPreferencesManager
import com.kiyori.data.preferences.preferencesManager
import com.kiyori.data.repository.CustomEmojiRepository
import com.kiyori.feature.chat.webview.workspace.editor.language.LanguageFactory
import com.kiyori.platform.android.ApplicationContextAccess
import com.kiyori.platform.lifecycle.ApplicationStartupTime
import com.kiyori.platform.lifecycle.MainApplicationInitialization
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.platform.network.KiyoriNetworkModule
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.applyKiyoriNetworkProxy
import com.kiyori.platform.serialization.ApplicationJson
import com.kiyori.platform.storage.KiyoriPaths
import com.kiyori.platform.util.GlobalExceptionHandler
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.util.MediaPoolManager
import com.kiyori.platform.util.SerializationSetup
import com.kiyori.platform.util.SkillRepoZipPoolManager
import com.kiyori.platform.util.TextSegmenter
import com.kiyori.platform.util.crash.CrashProcessIdentity
import com.kiyori.platform.util.crash.CrashReportStore
import com.kiyori.runtime.browser.browser.WebSessionBrowserSettingsStore
import com.kiyori.runtime.browser.browser.WebSessionSiteFeature
import com.kiyori.runtime.browser.browser.isNetworkProxyDisabledForSite
import com.kiyori.runtime.chat.AIMessageManager
import com.kiyori.runtime.extensions.plugins.PluginRegistry
import com.kiyori.runtime.extensions.plugins.lifecycle.AppLifecycleEvent
import com.kiyori.runtime.extensions.plugins.lifecycle.AppLifecycleHookParams
import com.kiyori.runtime.extensions.plugins.lifecycle.AppLifecycleHookPluginRegistry
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.agent.ShowerController
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import com.kiyori.runtime.tools.system.Terminal
import com.kiyori.runtime.tools.system.shower.KiyoriShowerShellRunner
import com.kiyori.runtime.workflows.WorkflowSchedulerInitializer
import com.kiyori.ui.common.displays.VirtualDisplayOverlay
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

internal const val KIYORI_WORK_MANAGER_JOB_ID_MIN = 0x5000
internal const val KIYORI_WORK_MANAGER_JOB_ID_MAX = 0x53E8

/**
 * WorkManager validates max - min >= 1,000 rather than the inclusive element count.
 */
internal fun WorkConfiguration.Builder.applyKiyoriJobSchedulerIdRange():
    WorkConfiguration.Builder =
    setJobSchedulerJobIdRange(
        KIYORI_WORK_MANAGER_JOB_ID_MIN,
        KIYORI_WORK_MANAGER_JOB_ID_MAX,
    )

/** Application class for Kiyori */
class KiyoriApplication :
    Application(),
    ImageLoaderFactory,
    WorkConfiguration.Provider,
    MainApplicationInitialization {

    companion object {
        private const val TAG = "KiyoriApplication"
    }

    // 应用级协程作用域
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainInitializationLock = Any()
    private var mainUiPrerequisitesInitialized = false
    @Volatile
    private var mainApplicationInitialized = false

    private val imageLoader: ImageLoader by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        createImageLoader()
    }

    // 懒加载数据库实例
    private val database by lazy { AppDatabase.getDatabase(this) }

    private val openMpConfigured = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun configureOpenMpEnvironment() {
        if (!openMpConfigured.compareAndSet(false, true)) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                Os.setenv("KMP_AFFINITY", "disabled", true)
                Os.setenv("OMP_PROC_BIND", "false", true)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onCreate() {
        super.onCreate()
        // UID 判定在 API 24 起可用，不向隔离进程不可访问的系统服务查询进程身份。
        if (!Process.isApplicationUid(Process.myUid())) return
        val processName = CrashProcessIdentity.currentProcessName(this)
        if (com.webtoapp.embedded.WebToAppRuntime.ownsProcess(processName, packageName)) {
            com.webtoapp.embedded.WebToAppDesign.install(com.kiyori.integration.webtoapp.KiyoriWebToAppChrome)
            com.webtoapp.embedded.WebToAppRuntime.initialize(this, processName)
            return
        }
        // 隔离进程只接入纯 UI 与跨进程代理桥；不创建宿主 DataStore、数据库、第二个 Mihomo 或任务 owner。
        if (processName == "$packageName:nightmare") {
            com.abrah.nightmare.embedded.NightmareProxyBridge.install(this)
            com.abrah.nightmare.embedded.ImageGenerationDesign.install(
                com.kiyori.integration.imagegeneration.KiyoriImageGenerationChrome)
            return
        }
        if (processName == "$packageName:reader") {
            // 必须先于浏览器、数据库、插件和全局网络初始化。阅读复用上游运行时，
            // 只使用自己的存储/WebView；不在这个进程启动第二个 Kiyori owner。
            val packLibrary = com.kiyori.design.theme.KiyoriThemePackLibrary.getInstance(this)
            val readerAppearanceCacheLock = Any()
            val readerAppearanceCache = LinkedHashMap<
                Pair<Boolean, io.legado.app.embedded.ReaderHostAppearance?>,
                com.kiyori.design.theme.KiyoriResolvedAppearance,
            >(4, 0.75f, true)
            fun resolveReaderAppearance(
                darkTheme: Boolean,
                appearance: io.legado.app.embedded.ReaderHostAppearance?,
            ): com.kiyori.design.theme.KiyoriResolvedAppearance {
                val key = darkTheme to appearance
                synchronized(readerAppearanceCacheLock) {
                    readerAppearanceCache[key]?.let { return it }
                }
                val cfg = if (appearance != null) {
                    com.kiyori.design.theme.KiyoriGlobalAppearanceConfig(
                        useSystemTheme = appearance.useSystemTheme,
                        darkTheme = appearance.darkTheme,
                        amoledPureBlack = appearance.amoledPureBlack,
                        accentSource = com.kiyori.design.theme.KiyoriAccentSource.parse(appearance.accentSource),
                        accentPresetId = appearance.accentPresetId,
                        customAccentArgb = appearance.customAccentArgb,
                        wallpaperAccentArgb = appearance.wallpaperAccentArgb.takeIf { it != 0 },
                        activeThemePackId = appearance.activeThemePackId,
                        surfacePreset = com.kiyori.design.theme.KiyoriThemeSurfacePreset.parseOrNull(appearance.surfacePreset)
                            ?: com.kiyori.design.theme.KiyoriThemeSurfacePreset.GLASS,
                        cornerScale = appearance.cornerScale,
                        reduceTransparency = appearance.reduceTransparency,
                        reduceMotion = appearance.reduceMotion,
                        hapticsEnabled = appearance.hapticsEnabled,
                        featureIconStyle = com.kiyori.design.theme.KiyoriFeatureIconStyle.parse(appearance.featureIconStyle),
                        featureIconColorMode = com.kiyori.design.theme.KiyoriFeatureIconColorMode.parse(appearance.featureIconColorMode),
                        topBarIconTintMode = com.kiyori.design.theme.KiyoriTopBarIconTintMode.parse(appearance.topBarIconTintMode),
                        liquidGlass = com.kiyori.design.theme.KiyoriLiquidGlassConfig(
                            enabled = appearance.liquidGlassEnabled,
                            presetId = appearance.liquidGlassPresetId,
                            opacityPercent = appearance.liquidGlassOpacityPercent,
                            blurDp = appearance.liquidGlassBlurDp,
                            refractionHeightDp = appearance.liquidGlassRefractionHeightDp,
                            refractionAmountDp = appearance.liquidGlassRefractionAmountDp,
                            depthEffect = appearance.liquidGlassDepthEffect,
                            chromaticAberration = appearance.liquidGlassChromaticAberration,
                            reduceInPowerSave = appearance.liquidGlassReduceInPowerSave,
                        ).normalized(),
                        compactDensity = appearance.compactDensity,
                        revision = appearance.revision,
                    )
                } else {
                    com.kiyori.design.theme.KiyoriGlobalAppearanceConfig(darkTheme = darkTheme)
                }
                val pack = cfg.activeThemePackId?.let { id ->
                    packLibrary.resolveByIdWithFingerprint(id, appearance?.themePackFingerprint)
                }
                val resolved = com.kiyori.design.theme.resolveKiyoriAppearance(cfg, darkTheme, pack)
                synchronized(readerAppearanceCacheLock) {
                    readerAppearanceCache[key] = resolved
                    while (readerAppearanceCache.size > 4) {
                        val oldest = readerAppearanceCache.keys.firstOrNull() ?: break
                        readerAppearanceCache.remove(oldest)
                    }
                }
                return resolved
            }
            fun resolveReaderShapes(
                appearance: io.legado.app.embedded.ReaderHostAppearance?,
            ): androidx.compose.material3.Shapes {
                synchronized(readerAppearanceCacheLock) {
                    readerAppearanceCache.entries.firstOrNull { it.key.second == appearance }?.value?.shapes?.let {
                        return it
                    }
                }
                return resolveReaderAppearance(appearance?.darkTheme == true, appearance).shapes
            }
            com.kiyori.integration.reading.KiyoriReaderChrome.appearanceResolver = ::resolveReaderAppearance
            io.legado.app.embedded.LegadoReaderRuntime.initialize(
                this, processName,
                io.legado.app.embedded.ReaderDesign(
                    // 全应用主题统一由「设置 - 界面定制」全局接管，阅读界面实时同步配色、材质、主题包与圆角。
                    colorScheme = { darkTheme ->
                        resolveReaderAppearance(darkTheme, null).colorScheme
                    },
                    typography = com.kiyori.design.theme.KiyoriTypography,
                    shapes = com.kiyori.design.theme.KiyoriMaterialShapes,
                    legacyTheme = R.style.KiyoriReaderTheme,
                    chrome = com.kiyori.integration.reading.KiyoriReaderChrome,
                    legacySheetTheme = R.style.KiyoriReaderBottomSheetDialog,
                    typographyFactory = { ctx, appearance ->
                        val activePack = resolveReaderAppearance(appearance.darkTheme, appearance).activePack
                        val fontSpec = com.kiyori.design.theme.resolveEffectiveFontSpec(
                            useCustomFont = appearance.useCustomFont,
                            fontType = appearance.fontType,
                            systemFontName = appearance.systemFontName,
                            customFontPath = appearance.customFontPath,
                            activePack = activePack,
                        )
                        com.kiyori.design.theme.createCustomTypography(
                            context = ctx,
                            useCustomFont = fontSpec.useCustomFont,
                            fontType = fontSpec.fontType,
                            systemFontName = fontSpec.systemFontName,
                            customFontPath = fontSpec.customFontPath,
                            fontScale = appearance.fontScale,
                        )
                    },
                    mistTokens = { darkTheme ->
                        val mist = resolveReaderAppearance(darkTheme, null).mistBackdropColors
                        io.legado.app.embedded.ReaderMistTokens(
                            backdropTop = mist.backdropTop,
                            backdropBottom = mist.backdropBottom,
                            backdropTopGlow = mist.glowPrimary,
                            backdropBottomGlow = mist.glowSecondary,
                            cardFill = mist.cardFill,
                            cardHairline = mist.cardHairline,
                            cardTopHighlight = mist.cardRim,
                            chromeFill = mist.chromeFill,
                            chromeHairline = mist.chromeHairline,
                            sheetFill = mist.sheetFill,
                            sheetHairline = mist.sheetHairline,
                            sunkenFill = mist.sunkenFill,
                            rowDivider = mist.rowDivider,
                        )
                    },
                    resolvedColorScheme = { darkTheme, appearance ->
                        resolveReaderAppearance(darkTheme, appearance).colorScheme
                    },
                    resolvedMistTokens = { darkTheme, appearance ->
                        val mist = resolveReaderAppearance(darkTheme, appearance).mistBackdropColors
                        io.legado.app.embedded.ReaderMistTokens(
                            backdropTop = mist.backdropTop,
                            backdropBottom = mist.backdropBottom,
                            backdropTopGlow = mist.glowPrimary,
                            backdropBottomGlow = mist.glowSecondary,
                            cardFill = mist.cardFill,
                            cardHairline = mist.cardHairline,
                            cardTopHighlight = mist.cardRim,
                            chromeFill = mist.chromeFill,
                            chromeHairline = mist.chromeHairline,
                            sheetFill = mist.sheetFill,
                            sheetHairline = mist.sheetHairline,
                            sunkenFill = mist.sunkenFill,
                            rowDivider = mist.rowDivider,
                        )
                    },
                    resolvedShapes = { appearance ->
                        resolveReaderShapes(appearance)
                    },
                ),
            )
            return
        }
        val startTime = System.currentTimeMillis()
        ApplicationStartupTime.recordForProcess(startTime)
        ApplicationContextAccess.installForProcess(this)
        val isMainProcess = processName == packageName
        if (isMainProcess) {
            // 在主进程打开任何数据库、ObjectBox、DataStore 或偏好设置 owner 之前，
            // 先完成任何被崩溃/回滚失败中断的恢复事务，防止陈旧或半提交数据被打开。
            val startupRecovery =
                com.kiyori.data.backup.RestoreTransactionRecovery.runStartupRecoveryIfNeeded(this)
            if (!startupRecovery.allowsNormalAccess) {
                com.kiyori.platform.logging.KiyoriLogger.e(
                    TAG,
                    "Startup data recovery did not complete cleanly ($startupRecovery); normal database/writer access remains locked in RECOVERY_REQUIRED"
                )
            }
            com.ai.assistance.operit.terminal.utils.SSHTransportPolicy.resolveProxy = { host, port ->
                val proxies = KiyoriNetworkProxyManager.getInstance(this)
                    .proxySelectorBlocking(com.kiyori.platform.network.KiyoriNetworkModule.AI_TOOLS)
                    .select(java.net.URI("socket", null, host, port, null, null, null))
                val proxy = proxies.firstOrNull { it.type() == java.net.Proxy.Type.SOCKS }
                    ?: proxies.firstOrNull { candidate ->
                        candidate.type() == java.net.Proxy.Type.HTTP &&
                            (candidate.address() as? java.net.InetSocketAddress)?.hostString in setOf("127.0.0.1", "localhost", "::1")
                    }
                    ?: java.net.Proxy.NO_PROXY
                if (proxy.type() == java.net.Proxy.Type.DIRECT) null else {
                    val address = proxy.address() as java.net.InetSocketAddress
                    com.ai.assistance.operit.terminal.utils.SSHTransportPolicy.Endpoint(address.hostString, address.port)
                }
            }
            // The main process is the sole embedded-proxy owner; secondary runtimes must not
            // create another manager or compete for the process-wide WebView proxy override.
            // 代理配置读取涉及 Android Keystore Binder IPC 与 AES-GCM 解密，放到 IO 协程与首帧并行，
            // 避免同步阻塞 Application.onCreate 主线程。
            applicationScope.launch(Dispatchers.IO) {
                val proxyManager = KiyoriNetworkProxyManager.getInstance(this@KiyoriApplication)
                // 启动阶段即注册浏览器网站直连策略，避免用户先进入番剧或播放器时漏掉网站级代理旁路。
                val browserSettingsStore = WebSessionBrowserSettingsStore.getInstance(this@KiyoriApplication)
                proxyManager.setBrowserSiteProxyPolicy(
                    disabledHostProvider = { host ->
                        browserSettingsStore.current.isNetworkProxyDisabledForSite(host)
                    },
                    disabledDomainsProvider = {
                        browserSettingsStore.current.siteSettingsRules
                            .filter { rule ->
                                WebSessionSiteFeature.DISABLE_NETWORK_PROXY in rule.disabledFeatures
                            }.mapTo(linkedSetOf()) { rule -> rule.domain }
                    },
                )
                proxyManager.scheduleStartupReconciliation()
            }
        }
        KiyoriLogger.bindContext(this, KiyoriPaths::packageLogsPath)

        configureOpenMpEnvironment()
        if (!CrashProcessIdentity.isCrashProcess(this)) {
            Thread.setDefaultUncaughtExceptionHandler(GlobalExceptionHandler(this))
        }

        ApplicationJson.installForProcess(
            Json {
                serializersModule = SerializationSetup.module
                ignoreUnknownKeys = true
                isLenient = true
                prettyPrint = false
                encodeDefaults = true
            }
        )
        if (isMainProcess) {
            // Activity 的 super.onCreate 会派发 created 回调，不能等首屏 prerequisites
            // 才注册，否则第一个 Activity 只收到 destroyed，计数和末页资源清理都会失真。
            ActivityLifecycleManager.initialize(this)
        }
    }

    /** Initializes only state that the first Compose frame can access synchronously. */
    override fun initializeMainUiPrerequisites() {
        synchronized(mainInitializationLock) {
            initializeMainUiPrerequisitesLocked()
        }
    }

    override fun initializeMainApplication() {
        synchronized(mainInitializationLock) {
            if (mainApplicationInitialized) {
                return
            }
            initializeMainUiPrerequisitesLocked()
            initializeMainApplicationLocked()
            mainApplicationInitialized = true
        }
    }

    private fun initializeMainUiPrerequisitesLocked() {
        if (mainUiPrerequisitesInitialized) {
            return
        }

        val startTime = System.currentTimeMillis()

        configureOpenMpEnvironment()

        // 每次应用冷启动时重置上一轮日志，避免日志无限增长
        val preserveLogsForCrashReport =
            try {
                CrashReportStore.hasUnresolvedReports(this)
            } catch (error: Throwable) {
                Log.e(TAG, "Unable to inspect crash report state; preserving current app log", error)
                true
            }
        if (!preserveLogsForCrashReport) {
            KiyoriLogger.resetLogFile()
        }

        if (preserveLogsForCrashReport) {
            KiyoriLogger.w(TAG, "检测到未处理的崩溃报告，保留上一轮日志供崩溃页导出")
        }

        KiyoriLogger.d(TAG, "【启动计时】首屏必需初始化开始")
        KiyoriLogger.d(TAG, "【启动计时】实例初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        val defaultProfileName = applicationContext.getString(R.string.default_profile)
        initUserPreferencesManager(applicationContext, applicationScope, defaultProfileName)
        KiyoriLogger.d(TAG, "【启动计时】用户偏好管理器初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        initAndroidPermissionPreferences(applicationContext)
        KiyoriLogger.d(TAG, "【启动计时】Android权限偏好管理器初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        // 在最早时机初始化并应用语言设置（必须在获取字符串资源之前）
        initializeAppLanguage()
        KiyoriLogger.d(TAG, "【启动计时】语言设置初始化完成 - ${System.currentTimeMillis() - startTime}ms")


        // Initialize AIMessageManager
        AIMessageManager.initialize(this)
        PluginRegistry.initializeBuiltins()
        com.kiyori.runtime.extensions.plugins.subagent.NativeSubagentPlugin.attachContext(applicationContext)
        com.kiyori.runtime.extensions.plugins.visualanswer.NativeVisualAnswerPlugin.attachContext(applicationContext)
        AppLifecycleHookPluginRegistry.dispatchAsync(
            event = AppLifecycleEvent.APPLICATION_CREATE,
            params =
                AppLifecycleHookParams(
                    context = applicationContext,
                    extras =
                        mapOf(
                            "startupTimeMs" to startTime
                        )
                )
        )
        KiyoriLogger.d(TAG, "【启动计时】AIMessageManager初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        // 初始化AndroidShellExecutor上下文
        AndroidShellExecutor.setContext(applicationContext)
        KiyoriLogger.d(TAG, "【启动计时】AndroidShellExecutor初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        configureShowerEnvironment()
        KiyoriLogger.d(TAG, "【启动计时】Shower 运行时引用配置完成 - ${System.currentTimeMillis() - startTime}ms")

        // 首帧中的 AI 输入组件可能立即访问该处理器，因此仅建立轻量单例引用。
        WaifuMessageProcessor.initialize(applicationContext)
        KiyoriLogger.d(TAG, "【启动计时】WaifuMessageProcessor初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        mainUiPrerequisitesInitialized = true
        KiyoriLogger.d(TAG, "【启动计时】首屏必需初始化完成 - 总耗时: ${System.currentTimeMillis() - startTime}ms")
    }

    private fun configureShowerEnvironment() {
        ShowerEnvironment.shellRunner = KiyoriShowerShellRunner
        ShowerEnvironment.stagingDirectoryProvider = KiyoriPaths::kiyoriRootDir
        ShowerEnvironment.logSink =
            ShowerLogSink { priority, tag, message, throwable ->
                when (priority) {
                    KiyoriLogger.VERBOSE ->
                        if (throwable != null) KiyoriLogger.v(tag, message, throwable) else KiyoriLogger.v(tag, message)
                    KiyoriLogger.DEBUG ->
                        if (throwable != null) KiyoriLogger.d(tag, message, throwable) else KiyoriLogger.d(tag, message)
                    KiyoriLogger.INFO ->
                        if (throwable != null) KiyoriLogger.i(tag, message, throwable) else KiyoriLogger.i(tag, message)
                    KiyoriLogger.WARN ->
                        if (throwable != null) KiyoriLogger.w(tag, message, throwable) else KiyoriLogger.w(tag, message)
                    KiyoriLogger.ERROR ->
                        if (throwable != null) KiyoriLogger.e(tag, message, throwable) else KiyoriLogger.e(tag, message)
                    KiyoriLogger.ASSERT ->
                        if (throwable != null) KiyoriLogger.wtf(tag, message, throwable) else KiyoriLogger.wtf(tag, message)
                    else ->
                        if (throwable != null) {
                            KiyoriLogger.println(priority, tag, "$message\n${KiyoriLogger.getStackTraceString(throwable)}")
                        } else {
                            KiyoriLogger.println(priority, tag, message)
                        }
                }
            }
        // Shower logs are already mirrored to KiyoriLogger; avoid duplicate system log entries.
        ShowerEnvironment.emitToSystemLog = false
    }

    private fun initializeMainApplicationLocked() {
        val startTime = System.currentTimeMillis()
        KiyoriLogger.d(TAG, "【启动计时】首帧后完整初始化开始")

        ensureWorkManagerInitialized()
        KiyoriLogger.d(TAG, "【启动计时】WorkManager初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        launchCleanOnExitCleanup()
        KiyoriLogger.d(TAG, "【启动计时】cleanOnExit 清理任务已提交（异步IO） - ${System.currentTimeMillis() - startTime}ms")

        applicationScope.launch { startGlobalAIForegroundServiceIfNeeded() }
        KiyoriLogger.d(TAG, "【启动计时】AIForegroundService 持久后台职责检查已提交 - ${System.currentTimeMillis() - startTime}ms")

        PluginRegistry.onApplicationReady(applicationContext, applicationScope)
        KiyoriLogger.d(TAG, "【启动计时】长期记忆自动保存轮询器启动完成 - ${System.currentTimeMillis() - startTime}ms")

        applicationScope.launch {
            val characterStartTime = System.currentTimeMillis()
            CharacterCardManager.getInstance(applicationContext).initializeIfNeeded()
            KiyoriLogger.d(TAG, "【启动计时】功能提示词管理器初始化完成（异步） - ${System.currentTimeMillis() - characterStartTime}ms")
        }

        applicationScope.launch {
            val emojiStartTime = System.currentTimeMillis()
            CustomEmojiRepository.getInstance(applicationContext).initializeBuiltinEmojis()
            KiyoriLogger.d(TAG, "【启动计时】当前角色自定义表情初始化完成（异步） - ${System.currentTimeMillis() - emojiStartTime}ms")
        }

        // 初始化PDFBox资源加载器
        PDFBoxResourceLoader.init(applicationContext)
        KiyoriLogger.d(TAG, "【启动计时】PDFBox资源加载器初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        // 初始化语言支持
        LanguageFactory.init()
        KiyoriLogger.d(TAG, "【启动计时】语言工厂初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        // 完整初始化由 MainActivity 放到首帧后执行，预热继续留在后台线程。
        applicationScope.launch {
            val segmenterStartTime = System.currentTimeMillis()
            TextSegmenter.initialize(applicationContext)
            KiyoriLogger.d(TAG, "【启动计时】TextSegmenter预热完成（异步） - ${System.currentTimeMillis() - segmenterStartTime}ms")
        }

        // 预加载数据库
        applicationScope.launch {
            val dbStartTime = System.currentTimeMillis()
            // 简单访问数据库以触发初始化
            database.openHelper.writableDatabase
            KiyoriLogger.d(TAG, "【启动计时】数据库预加载完成（异步） - ${System.currentTimeMillis() - dbStartTime}ms")
        }

        // 初始化图片池管理器，支持本地持久化缓存
        ImagePoolManager.initialize(filesDir, preloadNow = false)
        KiyoriLogger.d(TAG, "【启动计时】图片池管理器初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        // 初始化媒体池管理器（音频/视频），支持本地持久化缓存
        MediaPoolManager.initialize(filesDir, preloadNow = false)
        KiyoriLogger.d(TAG, "【启动计时】媒体池管理器初始化完成 - ${System.currentTimeMillis() - startTime}ms")

        SkillRepoZipPoolManager.initialize(filesDir)

        // 启动后重任务统一后台串行执行，避免多个大任务同时跑导致首屏掉帧
        applicationScope.launch(Dispatchers.Default) {
            // 给 UI 一个缓冲时间先完成首屏渲染
            kotlinx.coroutines.delay(800)

            val imageLoaderStartTime = System.currentTimeMillis()
            withContext(Dispatchers.IO) { imageLoader }
            KiyoriLogger.d(
                TAG,
                "【启动计时】全局图片加载器初始化完成（异步/串行） - ${System.currentTimeMillis() - imageLoaderStartTime}ms",
            )

            // 图片池与媒体池已在 initialize(preloadNow = false) 完成磁盘容量裁剪，按 ID 懒加载；
            // 启动阶段不再全量读取历史 Base64 到 JVM 堆，避免冷启 IO 与内存峰值抬升。

            val toolStartTime = System.currentTimeMillis()
            val toolHandler = AIToolHandler.getInstance(this@KiyoriApplication)
            toolHandler.registerDefaultTools()
            KiyoriLogger.d(TAG, "【启动计时】AIToolHandler初始化并注册工具完成（异步/串行） - ${System.currentTimeMillis() - toolStartTime}ms")

            // 首帧与工具注册就绪后，静默探测并预热已安装的 Codex / Antigravity 配套运行时，
            // 避免用户切入对话后再手动进设置页唤醒组件。
            runCatching {
                com.kiyori.integration.ai.engines.EngineAssembly
                    .getInstance(applicationContext)
                    .warmupInstalledCompanionRuntimes(applicationScope)
            }
        }
        
        // 初始化工作流调度器（异步）
        applicationScope.launch {
            val schedulerStartTime = System.currentTimeMillis()
            WorkflowSchedulerInitializer.initialize(applicationContext)
            KiyoriLogger.d(TAG, "【启动计时】WorkflowScheduler初始化完成（异步） - ${System.currentTimeMillis() - schedulerStartTime}ms")
        }

        applicationScope.launch {
            try {
                val prefs = RoomDatabaseBackupPreferences.getInstance(applicationContext)
                prefs.syncSchedule()
            } catch (e: Exception) {
                KiyoriLogger.e(TAG, "Room DB backup schedule init failed", e)
            }
        }

        val totalTime = System.currentTimeMillis() - startTime
        KiyoriLogger.d(TAG, "【启动计时】首帧后完整初始化已提交 - 总耗时: ${totalTime}ms")
    }

    private fun createImageLoader(): ImageLoader {
        val imageOkHttpClient = OkHttpClient.Builder()
            .applyKiyoriNetworkProxy(KiyoriNetworkModule.APP_SERVICES)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageOkHttpClient)
            .components {
                // 所有 Coil 消费者共用这一进程级 loader；缺少 SVG decoder 会让网络日志缩略图、
                // 全屏查看和二维码识别同时失败，因此必须在唯一组件表中一次注册。
                add(SvgDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .crossfade(true)
            .respectCacheHeaders(true)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .diskCache {
                DiskCache.Builder()
                    .directory(filesDir.resolve("image_cache"))
                    .maxSizeBytes(50 * 1024 * 1024)
                    .build()
            }
            .memoryCache {
                coil.memory.MemoryCache.Builder(this).maxSizePercent(0.15).build()
            }
            .build()
    }

    /**
     * 实现 ImageLoaderFactory 接口
     * 让 Coil 使用我们配置的全局 ImageLoader（带有自定义超时设置）
     */
    override fun newImageLoader(): ImageLoader {
        if (com.webtoapp.embedded.WebToAppRuntime.initialized) return com.webtoapp.embedded.WebToAppRuntime.imageLoader()
        return imageLoader
    }

    /**
     * 实现 WorkConfiguration.Provider 接口
     * 提供 WorkManager 的配置，确保 WorkManager 被正确初始化
     */
    override val workManagerConfiguration: WorkConfiguration
        get() = WorkConfiguration.Builder()
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) KiyoriLogger.DEBUG else KiyoriLogger.INFO)
            // BrowserDownloadRuntime owns JobScheduler ID 0x4B10. Reserve a separate block of
            // 1,001 inclusive IDs: WorkManager validates max - min >= 1,000.
            .applyKiyoriJobSchedulerIdRange()
            .build()

    private fun ensureWorkManagerInitialized() {
        try {
            WorkManager.getInstance(applicationContext)
        } catch (_: IllegalStateException) {
            try {
                WorkManager.initialize(applicationContext, workManagerConfiguration)
            } catch (_: IllegalStateException) {

            }
        }
    }

    private fun launchCleanOnExitCleanup() {
        applicationScope.launch {
            val cleanupStartTime = System.currentTimeMillis()
            try {
                val deletedFiles =
                    cleanDirectory(File(KiyoriPaths.cleanOnExitPathSdcard()), preserveRootNoMedia = true) +
                        cleanDirectory(
                            KiyoriPaths.cleanOnExitInternalDir(applicationContext),
                            preserveRootNoMedia = false
                        )
                KiyoriLogger.d(
                    TAG,
                    "cleanOnExit 清理完成，总计删除${deletedFiles}个文件，耗时${System.currentTimeMillis() - cleanupStartTime}ms"
                )
            } catch (e: Exception) {
                KiyoriLogger.e(TAG, "清理临时文件失败", e)
            }
        }
    }

    private fun cleanDirectory(tempDir: File, preserveRootNoMedia: Boolean): Int =
        com.kiyori.platform.storage.TemporaryDirectoryCleaner.clean(tempDir, preserveRootNoMedia)

    private suspend fun startGlobalAIForegroundServiceIfNeeded() {
        try {
            // DataStore 冷读在应用 IO 作用域挂起，不能在首屏后继续阻塞 Main。
            val alwaysListeningEnabled = WakeWordPreferences(applicationContext).alwaysListeningEnabledFlow.first()
            val externalHttpEnabled = ExternalHttpApiPreferences.getInstance(applicationContext).enabledFlow.first()
            if ((!alwaysListeningEnabled && !externalHttpEnabled) || AIForegroundService.isRunning.get()) {
                return
            }
            val intent = Intent(this, AIForegroundService::class.java).apply {
                putExtra(AIForegroundService.EXTRA_STATE, AIForegroundService.STATE_IDLE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            KiyoriLogger.e(TAG, "按持久后台职责状态启动 AIForegroundService 失败: ${e.message}", e)
        }
    }

    /** 初始化应用语言设置 */
    // Android 8-12 的 Application 资源刷新仍依赖 updateConfiguration；
    // attachBaseContext 随后用 createConfigurationContext 建立完整配置。
    @Suppress("DEPRECATION")
    private fun initializeAppLanguage() {
        try {
            // 优先复用 UserPreferencesManager 唯一 owner 内的已确认语言投影，避免冷启动重复阻塞 DataStore。
            val languageCode =
                try {
                    val manager = runCatching { preferencesManager }.getOrNull()
                    manager?.getCurrentLanguage() ?: UserPreferencesManager.DEFAULT_LANGUAGE
                } catch (e: Exception) {
                    KiyoriLogger.e(TAG, "获取语言设置失败", e)
                    UserPreferencesManager.DEFAULT_LANGUAGE
                }

            KiyoriLogger.d(TAG, "获取语言设置: $languageCode")

            // 立即应用语言设置
            val locale = LocaleUtils.getLocaleForLanguageCode(languageCode, this)
            // 设置默认语言
            Locale.setDefault(locale)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Android 13+ 使用 AppCompatDelegate API：AUTO 跟随系统时使用空 LocaleList 避免锁死为固定语言，
                // 且仅在与当前已应用语言列表不同时才提交，消除每次冷启动多余的 LocaleManagerService Binder IPC。
                val localeList = if (languageCode.isBlank() || languageCode == LocaleUtils.LanguageCodes.AUTO) {
                    LocaleListCompat.getEmptyLocaleList()
                } else {
                    LocaleListCompat.create(locale)
                }
                if (AppCompatDelegate.getApplicationLocales() != localeList) {
                    AppCompatDelegate.setApplicationLocales(localeList)
                    KiyoriLogger.d(TAG, "使用AppCompatDelegate设置语言: $languageCode")
                }
            } else {
                // 较旧版本Android - 此处使用的部分更新将在attachBaseContext中完成更完整更新
                val config = Configuration()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    val localeList = LocaleList(locale)
                    LocaleList.setDefault(localeList)
                    config.setLocales(localeList)
                } else {
                    config.locale = locale
                }

                resources.updateConfiguration(config, resources.displayMetrics)
                KiyoriLogger.d(TAG, "使用Configuration设置语言: $languageCode")
            }
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "初始化语言设置失败", e)
        }
    }

    override fun attachBaseContext(base: Context) {
        // android:isolatedProcess 无应用 UID、文件访问和 DataStore 权限；不能在这里读取
        // 用户语言，否则脚本服务会在 Application 创建前卡住，主进程最终只看到超时。
        if (!Process.isApplicationUid(Process.myUid())) {
            super.attachBaseContext(base)
            return
        }
        // 只有普通应用 UID 才能查询包与进程；脚本隔离服务连 packageName 都不可访问。
        val processName = CrashProcessIdentity.currentProcessName(base)
        if (com.webtoapp.embedded.WebToAppRuntime.ownsProcess(processName, base.packageName)) {
            super.attachBaseContext(com.webtoapp.embedded.WebToAppContext.wrap(base))
            return
        }
        if (processName == "${base.packageName}:nightmare") {
            super.attachBaseContext(com.abrah.nightmare.embedded.NightmareContext.wrap(base))
            return
        }
        if (processName == "${base.packageName}:reader") {
            // 阅读在自身设置初始化后应用语言；不能先读取宿主偏好或设置宿主默认 Locale。
            super.attachBaseContext(base)
            return
        }
        configureOpenMpEnvironment()
        // 在基础上下文附加前应用语言设置
        try {
            val code = LocaleUtils.getCurrentLanguage(base)
            val locale = LocaleUtils.getLocaleForLanguageCode(code, base)
            val config = LocaleUtils.createLocaleOverrideConfiguration(locale)

            // 设置语言配置
            val localeList = LocaleList(locale)
            LocaleList.setDefault(localeList)

            // 使用createConfigurationContext创建新的上下文
            val context = base.createConfigurationContext(config)
            super.attachBaseContext(context)
            KiyoriLogger.d(TAG, "成功应用基础上下文语言: $code")
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "应用基础上下文语言失败", e)
            super.attachBaseContext(base)
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        com.kiyori.platform.lifecycle.KiyoriActivityLifecycle.terminate(this)
        if (!mainApplicationInitialized) {
            return
        }

        AppLifecycleHookPluginRegistry.dispatchAsync(
            event = AppLifecycleEvent.APPLICATION_TERMINATE,
            params = AppLifecycleHookParams(applicationContext)
        )
        
        try {
            if (AIForegroundService.isRunning.get()) {
                val intent = Intent(applicationContext, AIForegroundService::class.java)
                stopService(intent)
                KiyoriLogger.d(TAG, "应用终止，已停止 AIForegroundService")
            }
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "终止时停止 AIForegroundService 失败: ${e.message}", e)
        }

        // 清理终端管理器和SSH连接
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Terminal.getInstance(applicationContext).destroy()
                KiyoriLogger.d(TAG, "应用终止，已清理所有终端会话和SSH连接")
            }
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "清理终端管理器失败: ${e.message}", e)
        }
        
        // 在应用终止时关闭LocalWebServer服务器
        try {
            val webServer = LocalWebServer.getInstance(applicationContext, LocalWebServer.ServerType.WORKSPACE)
            if (webServer.isRunning()) {
                webServer.stop()
                KiyoriLogger.d(TAG, "应用终止，已关闭本地Web服务器")
            }
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "关闭本地Web服务器失败: ${e.message}", e)
        }

        // 在应用终止时，关闭虚拟屏幕 Overlay 并断开 Shower WebSocket 连接
        try {
            VirtualDisplayOverlay.hideAll()
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "终止时隐藏 VirtualDisplayOverlay 失败: ${e.message}", e)
        }
        try {
            ShowerController.shutdown()
        } catch (e: Exception) {
            KiyoriLogger.e(TAG, "终止时关闭 ShowerController 失败: ${e.message}", e)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        if (!mainApplicationInitialized) {
            return
        }
        ImagePoolManager.trimMemory()
        MediaPoolManager.trimMemory()
        AppLifecycleHookPluginRegistry.dispatchAsync(
            event = AppLifecycleEvent.APPLICATION_LOW_MEMORY,
            params = AppLifecycleHookParams(applicationContext)
        )
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!mainApplicationInitialized) {
            return
        }
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            ImagePoolManager.trimMemory()
            MediaPoolManager.trimMemory()
        }
        AppLifecycleHookPluginRegistry.dispatchAsync(
            event = AppLifecycleEvent.APPLICATION_TRIM_MEMORY,
            params =
                AppLifecycleHookParams(
                    context = applicationContext,
                    extras =
                        mapOf(
                            "level" to level
                        )
                )
        )
    }
}
