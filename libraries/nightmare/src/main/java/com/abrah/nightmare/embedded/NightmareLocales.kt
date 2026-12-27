package com.abrah.nightmare.embedded

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/** 同一 APK 的 LocaleManager 属于整个宿主；原版语言控件只修改此模块的上下文。 */
class NightmareLocales(private val context: Context) {

    internal data class SyncState(
        val confirmedTags: String? = null,
        val confirmedSeq: Long = 0L,
        val dirty: Boolean = false,
    )

    private data class WriteCommand(
        val seq: Long,
        val prefs: SharedPreferences,
        val tags: String,
        val result: CompletableDeferred<Result<Long>>,
    )

    private class OwnerRegistration(
        val activityRef: WeakReference<Activity>,
        val lifecycleOwner: LifecycleOwner,
        val onRecreate: () -> Unit,
        @Volatile var appliedSeq: Long,
        val observer: LifecycleEventObserver,
    )

    internal class SerialWriter(
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
        private val persist: suspend (SharedPreferences, String) -> Boolean = { prefs, tags ->
            withContext(ioDispatcher) {
                prefs.edit().putString(TAGS, tags).commit()
            }
        },
        private val onCommittedOnMain: (seq: Long, tags: String) -> Unit = { _, _ -> },
    ) {
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        private val queue = Channel<WriteCommand>(Channel.UNLIMITED)
        private val sequence = AtomicLong(0L)
        private val lock = Any()

        @Volatile
        private var confirmedTags: String? = null

        @Volatile
        private var confirmedSeq: Long = 0L

        @Volatile
        private var dirty: Boolean = false

        private val _state = MutableStateFlow(SyncState())
        val state: StateFlow<SyncState> = _state.asStateFlow()

        init {
            scope.launch {
                for (command in queue) {
                    val outcome = try {
                        // 写前固定上次确认值；即使 SP 内存曾被失败 commit 改写，也始终真实落盘核实。
                        val saved = persist(command.prefs, command.tags)
                        if (saved) {
                            synchronized(lock) {
                                confirmedTags = command.tags
                                confirmedSeq = command.seq
                                dirty = false
                                _state.value = SyncState(
                                    confirmedTags = command.tags,
                                    confirmedSeq = command.seq,
                                    dirty = false,
                                )
                            }
                            Result.success(command.seq)
                        } else {
                            synchronized(lock) {
                                dirty = true
                                _state.value = SyncState(
                                    confirmedTags = confirmedTags,
                                    confirmedSeq = confirmedSeq,
                                    dirty = true,
                                )
                            }
                            Result.failure(IOException("Cannot commit image generation language"))
                        }
                    } catch (c: CancellationException) {
                        command.result.cancel(c)
                        throw c
                    } catch (e: Exception) {
                        synchronized(lock) {
                            dirty = true
                            _state.value = SyncState(
                                confirmedTags = confirmedTags,
                                confirmedSeq = confirmedSeq,
                                dirty = true,
                            )
                        }
                        Result.failure(e)
                    }
                    command.result.complete(outcome)
                    if (outcome.isSuccess) {
                        val committedSeq = command.seq
                        val committedTags = command.tags
                        // 过期完成不触发重建，只有最后有效序号才在主线程通知 RESUMED 宿主。
                        if (committedSeq == sequence.get()) {
                            scope.launch(mainDispatcher) {
                                if (committedSeq == sequence.get()) {
                                    onCommittedOnMain(committedSeq, committedTags)
                                }
                            }
                        }
                    }
                }
            }
        }

        fun preload(prefs: SharedPreferences): String {
            confirmedTags?.let { return it }
            val loaded = prefs.getString(TAGS, "") ?: ""
            synchronized(lock) {
                confirmedTags?.let { return it }
                confirmedTags = loaded
                _state.value = _state.value.copy(confirmedTags = loaded)
                return loaded
            }
        }

        fun confirmedTags(prefs: SharedPreferences): String =
            confirmedTags ?: preload(prefs)

        fun latestSubmittedSeq(): Long = sequence.get()

        fun isDirty(): Boolean = dirty

        fun submit(prefs: SharedPreferences, tags: String): Deferred<Result<Long>> {
            // 首次提交前固定上次确认值，防止 commit(false) 污染 SP 内存后丢失回滚真值。
            preload(prefs)
            val seq = sequence.incrementAndGet()
            val deferred = CompletableDeferred<Result<Long>>()
            val command = WriteCommand(seq = seq, prefs = prefs, tags = tags, result = deferred)
            queue.trySend(command).getOrThrow()
            return deferred
        }

        fun close() {
            queue.close()
            scope.cancel()
        }
    }

    companion object {
        internal const val PREFS = "embedded.locale"
        internal const val TAGS = "tags"

        private val owners = CopyOnWriteArrayList<OwnerRegistration>()

        @Volatile
        private var writer: SerialWriter = createDefaultWriter()

        private fun createDefaultWriter(): SerialWriter = SerialWriter(
            onCommittedOnMain = { seq, _ -> notifyOwnersOnMain(seq) },
        )

        internal val state: StateFlow<SyncState>
            get() = writer.state

        @Composable
        fun rememberConfirmedTags(): String? {
            val current by state.collectAsState()
            return current.confirmedTags
        }

        private fun modulePrefs(context: Context): SharedPreferences {
            val app = context.applicationContext ?: context
            return NightmareContext.wrap(app).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        }

        /** 允许在启动 IO 准备阶段提前读入确认标签，避免后续主线程首次读 SP。 */
        internal fun preload(context: Context): String = writer.preload(modulePrefs(context))

        /** 无写锁只读：读取进程内最后确认标签；初次沿用原 SP。 */
        internal fun confirmedTags(context: Context): String = writer.confirmedTags(modulePrefs(context))

        internal fun latestSubmittedSeq(): Long = writer.latestSubmittedSeq()

        internal fun isDirty(): Boolean = writer.isDirty()

        /**
         * 注册当前宿主 Activity 的重建观察者；返回清理函数供 DisposableEffect 释放。
         * - 仅在 owner 处于 RESUMED 且未销毁时调用一次 recreate；
         * - 旋转后新 owner 进入 RESUMED 时若发现本地语言已落后于确认值，自动同步一次；
         * - 销毁者自动移除，避免泄露或对已销毁窗口触发重建。
         */
        internal fun observeOwner(
            context: Context,
            lifecycleOwner: LifecycleOwner,
            onRecreate: (() -> Unit)? = null,
        ): () -> Unit {
            val activity = findActivity(context)
            val recreateAction: () -> Unit = onRecreate ?: {
                activity?.recreate()
                Unit
            }
            val currentState = writer.state.value
            val currentResTags = currentModuleTags(context)
            val initialApplied = if (currentState.confirmedTags == null || currentState.confirmedTags == currentResTags) {
                currentState.confirmedSeq
            } else {
                0L
            }
            lateinit var registration: OwnerRegistration
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        val latest = writer.state.value
                        val targetTags = latest.confirmedTags
                        if (
                            latest.confirmedSeq > registration.appliedSeq &&
                            latest.confirmedSeq == writer.latestSubmittedSeq() &&
                            targetTags != null &&
                            targetTags != currentModuleTags(context) &&
                            canRecreate(activity)
                        ) {
                            registration.appliedSeq = latest.confirmedSeq
                            recreateAction()
                        }
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        owners.remove(registration)
                        lifecycleOwner.lifecycle.removeObserver(registration.observer)
                    }
                    else -> Unit
                }
            }
            registration = OwnerRegistration(
                activityRef = WeakReference(activity),
                lifecycleOwner = lifecycleOwner,
                onRecreate = recreateAction,
                appliedSeq = initialApplied,
                observer = observer,
            )
            owners.add(registration)
            lifecycleOwner.lifecycle.addObserver(observer)
            return {
                owners.remove(registration)
                lifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        private fun notifyOwnersOnMain(seq: Long) {
            for (registration in owners) {
                val activity = registration.activityRef.get()
                val lifecycleState = registration.lifecycleOwner.lifecycle.currentState
                if (lifecycleState == Lifecycle.State.DESTROYED) {
                    owners.remove(registration)
                    continue
                }
                if (
                    lifecycleState.isAtLeast(Lifecycle.State.RESUMED) &&
                    canRecreate(activity) &&
                    registration.appliedSeq < seq
                ) {
                    registration.appliedSeq = seq
                    registration.onRecreate()
                }
            }
        }

        private fun canRecreate(activity: Activity?): Boolean =
            activity == null || (!activity.isFinishing && !activity.isDestroyed)

        /** 只供文案与格式化读取。外层窗口可能仍缓存上一次的 Resources，不能用它判断已确认的语言。 */
        fun resourceContext(context: Context): Context =
            findModuleContext(context) ?: NightmareContext(context)

        private fun currentModuleTags(context: Context): String =
            findModuleContext(context)?.currentAppliedTags().orEmpty()

        private fun findModuleContext(context: Context): NightmareContext? {
            var current: Context? = context
            while (current is ContextWrapper) {
                if (current is NightmareContext) return current
                val next = current.baseContext
                if (next === current) break
                current = next
            }
            return null
        }

        private fun findActivity(context: Context): Activity? {
            var owner: Context? = context
            while (owner is ContextWrapper && owner !is Activity) {
                val next = owner.baseContext
                if (next === owner) break
                owner = next
            }
            return owner as? Activity
        }

        internal fun resetForTest(
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
            persist: (suspend (SharedPreferences, String) -> Boolean)? = null,
        ) {
            owners.clear()
            val old = writer
            writer = if (persist != null) {
                SerialWriter(
                    ioDispatcher = ioDispatcher,
                    mainDispatcher = mainDispatcher,
                    persist = persist,
                    onCommittedOnMain = { seq, _ -> notifyOwnersOnMain(seq) },
                )
            } else {
                SerialWriter(
                    ioDispatcher = ioDispatcher,
                    mainDispatcher = mainDispatcher,
                    onCommittedOnMain = { seq, _ -> notifyOwnersOnMain(seq) },
                )
            }
            old.close()
        }
    }

    private val preferences: SharedPreferences
        get() = modulePrefs(context)

    /** 只读视图：始终返回进程内最后确认的模块语言，不取写锁也不暴露失败写污染的 SP 内存。 */
    val applicationLocales: LocaleList
        get() = LocaleList.forLanguageTags(confirmedTags(context))

    /** 异步串行提交模块语言，返回本次单调序号或失败异常。 */
    suspend fun save(value: LocaleList): Result<Long> =
        writer.submit(preferences, value.toLanguageTags()).await()
}

/** 准备页、宿主工具栏和日志只观察模块确认值。格式化使用本次实参，避免不同值的哈希碰撞。 */
@Composable
fun generationString(@StringRes id: Int, vararg args: Any): String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val tags = NightmareLocales.rememberConfirmedTags()
    val resources = remember(context, configuration, tags) {
        NightmareLocales.resourceContext(context).resources
    }
    return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
}
