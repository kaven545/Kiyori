package com.webtoapp.embedded

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import android.util.Log
import androidx.annotation.StringRes
import com.webtoapp.core.i18n.AppLanguage
import com.webtoapp.core.i18n.HostLanguage
import com.webtoapp.core.i18n.LanguageManager
import com.webtoapp.core.onboarding.OnboardingPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * `:webtoapp` 工作台进程的语言与首启持久化仲裁者。
 *
 * 原则：
 * - Application 委托仅在 IO 发起异步首读 [begin]，不阻塞主线程等 DataStore；
 * - Activity 收到宿主 Intent 快照时在 super.onCreate 前经 [acceptHost] 立即同步内存生效并异步去重落盘；
 * - 迟到的首读不得覆盖已准入的宿主快照；非主入口经 [requireSavedForDirectEntry] 复用同一首读。
 */
object StudioStartupLanguage {
    private const val TAG = "StudioStartupLanguage"

    // 启动前捕获原始系统 Locale，避免 HostLanguage 改写 Locale.setDefault 后 auto 解析自我污染。
    private val initialSystemLocale: Locale = Locale.getDefault()

    internal interface StorageAdapter {
        suspend fun readCurrentLanguage(app: Application): AppLanguage
        suspend fun readSelectedLanguage(app: Application): AppLanguage?
        suspend fun setLanguage(app: Application, language: AppLanguage)
        suspend fun readOnboardingCompleted(app: Application): Boolean
        suspend fun setOnboardingCompleted(app: Application, completed: Boolean)
        fun applyLanguage(app: Application, language: AppLanguage)
    }

    private object DefaultStorageAdapter : StorageAdapter {
        override suspend fun readCurrentLanguage(app: Application): AppLanguage =
            LanguageManager.getInstance(app).getCurrentLanguage()

        override suspend fun readSelectedLanguage(app: Application): AppLanguage? =
            LanguageManager.getInstance(app).selectedLanguageFlow.first()

        override suspend fun setLanguage(app: Application, language: AppLanguage) {
            LanguageManager.getInstance(app).setLanguage(language)
        }

        override suspend fun readOnboardingCompleted(app: Application): Boolean =
            OnboardingPrefs.getInstance(app).completedFlow.first()

        override suspend fun setOnboardingCompleted(app: Application, completed: Boolean) {
            OnboardingPrefs.getInstance(app).setCompleted(completed)
        }

        override fun applyLanguage(app: Application, language: AppLanguage) {
            // 始终传 applicationContext，绝不把 Activity 引用缓存在全局 Strings 对象中。
            HostLanguage.apply(app.applicationContext, language)
        }
    }

    private data class WriteCommand(
        val epoch: Long,
        val app: Application,
        val language: AppLanguage,
        val done: CompletableDeferred<Result<Unit>> = CompletableDeferred(),
    )

    private val lock = Any()

    @Volatile
    private var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    @Volatile
    private var mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate

    @Volatile
    private var storage: StorageAdapter = DefaultStorageAdapter

    @Volatile
    private var ioScope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    @Volatile
    private var mainScope: CoroutineScope = CoroutineScope(SupervisorJob() + mainDispatcher)

    @Volatile
    private var commits: Channel<WriteCommand> = Channel(Channel.UNLIMITED)

    private var epoch: Long = 0L
    private var owner: AppLanguage? = null
    private var firstRead: Deferred<AppLanguage>? = null
    private var writeFailed: Boolean = false
    private var pendingRetryLanguage: AppLanguage? = null
    private var startupReadyStarted: Boolean = false

    private val _ready = MutableStateFlow<AppLanguage?>(null)
    val ready: StateFlow<AppLanguage?> = _ready.asStateFlow()

    private val _readError = MutableStateFlow<String?>(null)
    val readError: StateFlow<String?> = _readError.asStateFlow()

    private val _writeError = MutableStateFlow<String?>(null)
    val writeError: StateFlow<String?> = _writeError.asStateFlow()

    init {
        startCommitConsumer(ioScope, commits)
    }

    private fun startCommitConsumer(scope: CoroutineScope, channel: Channel<WriteCommand>) {
        scope.launch {
            for (cmd in channel) {
                if (isStale(cmd.epoch)) {
                    cmd.done.complete(Result.success(Unit))
                    continue
                }
                val result = runCatching {
                    val selected = storage.readSelectedLanguage(cmd.app)
                    if (isStale(cmd.epoch)) return@runCatching
                    // 已有值相同但未标记 selected 仍须写入，保证后续直接入口读到显式选择。
                    if (selected != cmd.language) {
                        try {
                            storage.setLanguage(cmd.app, cmd.language)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (e: Exception) {
                            throw IllegalStateException("SET_LANGUAGE:${e.javaClass.simpleName}", e)
                        }
                    }
                    if (isStale(cmd.epoch)) return@runCatching
                    val completed = storage.readOnboardingCompleted(cmd.app)
                    if (isStale(cmd.epoch)) return@runCatching
                    if (!completed) {
                        try {
                            storage.setOnboardingCompleted(cmd.app, true)
                        } catch (c: CancellationException) {
                            throw c
                        } catch (e: Exception) {
                            throw IllegalStateException("SET_ONBOARDING:${e.javaClass.simpleName}", e)
                        }
                    }
                }
                synchronized(lock) {
                    if (cmd.epoch == epoch) {
                        if (result.isFailure) {
                            writeFailed = true
                            pendingRetryLanguage = cmd.language
                            val err = result.exceptionOrNull()
                            val code = err?.message?.takeIf {
                                it.startsWith("SET_LANGUAGE:") || it.startsWith("SET_ONBOARDING:")
                            } ?: (err?.javaClass?.simpleName ?: "WRITE_ERROR")
                            _writeError.value = code
                            Log.w(TAG, "Language commit failed: $code")
                        } else {
                            writeFailed = false
                            pendingRetryLanguage = null
                            _writeError.value = null
                        }
                    }
                }
                cmd.done.complete(result)
            }
        }
    }

    private fun isStale(targetEpoch: Long): Boolean = synchronized(lock) { targetEpoch != epoch }

    /**
     * 仅由 `:webtoapp` 工作台进程在 Application.onCreate 异步发起首读。
     */
    fun begin(app: Application) {
        val (e, read) = synchronized(lock) {
            if (owner != null && _ready.value != null) return
            val nextEpoch = ++epoch
            _readError.value = null
            val job = ioScope.async { storage.readCurrentLanguage(app) }
            firstRead = job
            nextEpoch to job
        }
        mainScope.launch {
            val language = try {
                read.await()
            } catch (c: CancellationException) {
                throw c
            } catch (x: Exception) {
                synchronized(lock) {
                    if (e == epoch && owner == null) {
                        _readError.value = x.javaClass.simpleName
                    }
                }
                Log.w(TAG, "Startup language read failed: type=${x.javaClass.simpleName}")
                return@launch
            }
            synchronized(lock) {
                if (e == epoch && owner == null) {
                    publishLocked(app, language)
                }
            }
        }
    }

    /**
     * 宿主快照到达时在主线程同步生效并投递异步去重持久化。
     */
    fun acceptHost(app: Application, language: AppLanguage): Deferred<Result<Unit>> {
        val cmd = synchronized(lock) {
            if (owner == language && _ready.value == language && !writeFailed) {
                return CompletableDeferred(Result.success(Unit))
            }
            val e = ++epoch
            owner = language
            _readError.value = null
            _writeError.value = null
            writeFailed = false
            pendingRetryLanguage = null
            publishLocked(app, language)
            WriteCommand(epoch = e, app = app, language = language)
        }
        commits.trySend(cmd).getOrThrow()
        return cmd.done
    }

    /** 显式重试上一次失败的语言或引导状态落盘，不改变已有内存语言。 */
    fun retryCommit(app: Application): Deferred<Result<Unit>> {
        val target = synchronized(lock) { pendingRetryLanguage ?: owner }
            ?: return CompletableDeferred(Result.success(Unit))
        return acceptHost(app, target)
    }

    /**
     * 让可能产生用户文字的启动任务在语言就绪后仅执行一次。
     */
    fun whenLanguageReady(scope: CoroutineScope, block: () -> Unit) {
        val shouldStartNow = synchronized(lock) {
            if (startupReadyStarted) return
            if (_ready.value != null) {
                startupReadyStarted = true
                true
            } else {
                false
            }
        }
        if (shouldStartNow) {
            block()
            return
        }
        scope.launch(mainDispatcher) {
            _ready.first { it != null }
            val runBlock = synchronized(lock) {
                if (startupReadyStarted) false else {
                    startupReadyStarted = true
                    true
                }
            }
            if (runBlock) block()
        }
    }

    /**
     * 非 MainActivity 的同进程直接入口（Activity/Service/Receiver 文字分支）同步衔接同一首读，
     * 避免阻塞等待 Main 发布，同时保证首个 toast/通知/插件不退回默认中文。
     */
    fun requireSavedForDirectEntry(context: Context) {
        if (_ready.value != null) return
        val app = context.applicationContext as? Application ?: return
        val existingRead = synchronized(lock) { firstRead }
        if (existingRead != null) {
            val language = try {
                runBlocking(ioDispatcher) { existingRead.await() }
            } catch (e: Exception) {
                Log.w(TAG, "Direct entry language wait failed: type=${e.javaClass.simpleName}")
                resolveSystemLanguage(app)
            }
            synchronized(lock) {
                if (owner == null) {
                    publishLocked(app, language)
                }
            }
        } else {
            // 非工作台或尚未经 Application.begin 的直接入口，保持原同步读盘契约。
            val language = try {
                runBlocking(ioDispatcher) { storage.readCurrentLanguage(app) }
            } catch (e: Exception) {
                Log.w(TAG, "Direct entry fallback read failed: type=${e.javaClass.simpleName}")
                resolveSystemLanguage(app)
            }
            synchronized(lock) {
                if (owner == null && _ready.value == null) {
                    publishLocked(app, language)
                }
            }
        }
    }

    /**
     * 解析系统真实语言，优先取系统配置而非可能被 Locale.setDefault 改写过的进程默认语言。
     */
    fun resolveSystemLanguage(context: Context? = null): AppLanguage {
        val sysLocale = runCatching {
            val list = Resources.getSystem().configuration.locales
            if (!list.isEmpty) list[0] else null
        }.getOrNull() ?: initialSystemLocale
        return mapTagToAppLanguage(sysLocale.language)
    }

    internal fun mapTagToAppLanguage(rawTag: String?): AppLanguage {
        val normalized = normalizeTag(rawTag)
        val lang = if (normalized.isBlank() || normalized == "auto") {
            val sysLocale = runCatching {
                val list = Resources.getSystem().configuration.locales
                if (!list.isEmpty) list[0] else null
            }.getOrNull() ?: initialSystemLocale
            sysLocale.language.lowercase(Locale.ROOT)
        } else {
            normalized.substringBefore('-')
        }
        return when (lang) {
            "zh" -> AppLanguage.CHINESE
            "en" -> AppLanguage.ENGLISH
            "ko" -> AppLanguage.KOREAN
            "es" -> AppLanguage.SPANISH
            "pt" -> AppLanguage.PORTUGUESE
            "ja" -> AppLanguage.JAPANESE
            "fr" -> AppLanguage.FRENCH
            "de" -> AppLanguage.GERMAN
            "ru" -> AppLanguage.RUSSIAN
            "ar" -> AppLanguage.ARABIC
            else -> AppLanguage.ENGLISH
        }
    }

    /**
     * 按宿主原始语言标签（含 ms / id / in 同义处理）创建局部资源 Context，供 8 语种 wta_studio_* 文案解析。
     */
    fun studioLocalizedContext(base: Context, rawTag: String? = WebToAppDesign.currentHostLanguageTag): Context {
        val normalized = normalizeTag(rawTag)
        val effectiveTag = when {
            normalized.isBlank() || normalized == "auto" -> {
                val current = _ready.value
                if (current != null && owner == null) current.code else return base
            }
            normalized == "in" || normalized.startsWith("in-") -> "id" + normalized.removePrefix("in")
            else -> normalized
        }
        val config = Configuration(base.resources.configuration).apply {
            setLocales(LocaleList.forLanguageTags(effectiveTag))
        }
        return base.createConfigurationContext(config)
    }

    fun studioString(context: Context, @StringRes id: Int, vararg args: Any): String {
        val localized = studioLocalizedContext(context)
        return if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
    }

    private fun normalizeTag(raw: String?): String =
        raw?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT).orEmpty()

    private fun publishLocked(app: Application, language: AppLanguage) {
        if (_ready.value != language) {
            storage.applyLanguage(app, language)
        }
        _ready.value = language
    }

    internal fun resetForTest(
        io: CoroutineDispatcher = Dispatchers.IO,
        main: CoroutineDispatcher = Dispatchers.Main.immediate,
        adapter: StorageAdapter = DefaultStorageAdapter,
    ) {
        val (oldIo, oldMain, oldCommits) = synchronized(lock) {
            val prev = Triple(ioScope, mainScope, commits)
            ioDispatcher = io
            mainDispatcher = main
            storage = adapter
            ioScope = CoroutineScope(SupervisorJob() + io)
            mainScope = CoroutineScope(SupervisorJob() + main)
            commits = Channel(Channel.UNLIMITED)
            epoch = 0L
            owner = null
            firstRead = null
            writeFailed = false
            pendingRetryLanguage = null
            startupReadyStarted = false
            _ready.value = null
            _readError.value = null
            _writeError.value = null
            startCommitConsumer(ioScope, commits)
            prev
        }
        oldCommits.close()
        oldIo.cancel()
        oldMain.cancel()
    }
}
