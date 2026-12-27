package com.kiyori.runtime.tools.javascript

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.webkit.JavascriptInterface
import androidx.annotation.Keep
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.core.application.ActivityLifecycleManager
import com.ai.assistance.operit.core.tools.javascript.KiyoriQuickJsEngine
import com.ai.assistance.operit.terminal.TerminalManager
import com.ai.assistance.operit.terminal.provider.type.TerminalType
import com.ai.assistance.operit.terminal.utils.SSHConfigManager
import com.kiyori.app.ai.navigation.AppRouteDiscoveryGateway
import com.kiyori.app.ai.navigation.AppRouterGateway
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.navigation.RouteRuntime
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.feature.extensions.screens.ToolPkgHostEnvironmentEditRequestStore
import com.kiyori.platform.network.KiyoriScriptNetworkCallIdentity
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchBridgePolicy
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchErrorCode
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchException
import com.kiyori.runtime.api.chat.llmprovider.OpenAIHostedWebSearchToolResultMarkupCodec
import com.kiyori.runtime.api.chat.llmprovider.ToolPkgOpenAIWebSearchBridge
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchContract
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchErrorCode
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchException
import com.kiyori.runtime.api.chat.llmprovider.DeepSeekWebSearchToolResultMarkupCodec
import com.kiyori.runtime.api.chat.llmprovider.ToolPkgDeepSeekWebSearchBridge
import com.kiyori.runtime.api.chat.llmprovider.ToolPkgDeepSeekWebSearchBridgePolicy
import com.kiyori.runtime.chat.logMessageTiming
import com.kiyori.runtime.chat.messageTimingNow
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.extensions.toolpkg.TOOLPKG_EVENT_MESSAGE_PROCESSING
import com.kiyori.runtime.extensions.toolpkg.ToolPkgApiCompatibility
import com.kiyori.runtime.extensions.toolpkg.ToolPkgApiVersion
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.ArtifactStorageAccess
import com.kiyori.ui.common.composedsl.ComposeDslFilePickerHostRegistry
import com.kiyori.ui.common.composedsl.ComposeDslWebViewHostRegistry
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import com.kiyori.platform.services.floating.ToolPkgFloatingWindowRuntime
import org.json.JSONTokener

/**
 * 一个脚本 ID 持有一个引用，读写像素期间再借一个。全幅裁切可能返回原对象，
 * 因而记账和最后一次回收都按对象身份进行。锁内只交接所有权，不执行绘制或编码。
 */
internal class JsBitmapRegistry<T : Any>(
    private val allocationBytes: (T) -> Int,
    private val recycle: (T) -> Unit,
) {
    class Generation

    private class Pixels<T>(val bitmap: T, val bytes: Long) {
        var handles = 0
        var loans = 0
    }

    private val handles = mutableMapOf<String, Pixels<T>>()
    private val pixels = IdentityHashMap<T, Pixels<T>>()
    private var active: Generation? = Generation()

    @get:Synchronized
    var allocatedBytes = 0L
        private set

    @Synchronized
    fun generation(): Generation? = active

    @Synchronized
    fun isCurrent(owner: Generation): Boolean = owner === active

    /** 接收解码或裁切结果。若结果已过期，只能回收没有其他所有者的新图。 */
    @Synchronized
    fun register(owner: Generation, bitmap: T): String {
        val existing = pixels[bitmap]
        if (owner !== active) {
            if (existing == null) recycle(bitmap)
            throw CancellationException("Image operation expired")
        }
        val id = UUID.randomUUID().toString()
        val entry = existing ?: Pixels(bitmap, allocationBytes(bitmap).toLong().coerceAtLeast(1L)).also {
            pixels[bitmap] = it
            allocatedBytes += it.bytes
        }
        entry.handles++
        handles[id] = entry
        return id
    }

    fun <R> withBitmap(owner: Generation, id: String, block: (T) -> R): R {
        val entry = synchronized(this) {
            if (owner !== active) throw CancellationException("Image operation expired")
            val current = handles[id] ?: throw IllegalArgumentException("Bitmap not found (ID: $id)")
            current.loans++
            current
        }
        return try {
            block(entry.bitmap)
        } finally {
            synchronized(this) {
                entry.loans--
                recycleIfUnused(entry)
            }
        }
    }

    @Synchronized
    fun release(owner: Generation, id: String) {
        if (owner !== active) return
        val entry = handles.remove(id) ?: return
        entry.handles--
        recycleIfUnused(entry)
    }

    /** 立即拒绝旧请求，仍被原生编码器借用的像素在 finally 归还时释放。销毁后不可重开。 */
    @Synchronized
    fun reset(destroy: Boolean = false) {
        if (active == null) return
        active = if (destroy) null else Generation()
        for (entry in handles.values) {
            entry.handles--
            recycleIfUnused(entry)
        }
        handles.clear()
    }

    private fun recycleIfUnused(entry: Pixels<T>) {
        if (entry.handles != 0 || entry.loans != 0) return
        pixels.remove(entry.bitmap)
        allocatedBytes -= entry.bytes
        recycle(entry.bitmap)
    }
}

/**
 * JavaScript 引擎 - 通过 QuickJS 执行 JavaScript 脚本并提供与 Android 原生代码的交互机制
 */
class JsEngine(
    private val context: Context,
    private val boundToolPkgContainerName: String? = null,
) {
    companion object {
        private const val TAG = "JsEngine"
        private const val TOOLPKG_TAG = "ToolPkg"
        private const val BINARY_DATA_THRESHOLD = 32 * 1024
        private const val BINARY_HANDLE_PREFIX = "@binary_handle:"
        private const val DIRECT_SCRIPT_EXECUTION_FUNCTION = "__operit_run_inline_code__"
    }

    private val bitmapRegistry = JsBitmapRegistry<Bitmap>({ it.allocationByteCount }, { it.recycle() })
    private val binaryDataRegistry = ConcurrentHashMap<String, ByteArray>()
    private val javaObjectRegistry = ConcurrentHashMap<String, Any>()
    private val externalJavaCodeLoader = JsExternalJavaCodeLoader(context)

    private val toolHandler = AIToolHandler.getInstance(context)
    private val packageManager by lazy { PackageManager.getInstance(context, toolHandler) }
    private val toolCallInterface = JsToolCallInterface()
    private val ownsOpenAIWebSearchBridge =
        OpenAIHostedWebSearchBridgePolicy.ownsBridge(boundToolPkgContainerName)
    private val openAIWebSearchBridgeDelegate = lazy {
        ToolPkgOpenAIWebSearchBridge(
            context = context.applicationContext,
            boundToolPkgContainerName = boundToolPkgContainerName,
            isExecutionCallActive = { callId -> resolveExecutionSession(callId) != null },
            resolveExecutionRuntimeKind = { callId ->
                resolveExecutionSession(callId)?.toolPkgRuntimeKind
            },
            openConfigurationAction = {
                ToolPkgHostEnvironmentEditRequestStore.request(
                    OpenAIHostedWebSearchContract.TOOLPKG_ID
                )
                AppRouterGateway.navigate(
                    routeId = ScreenRouteRegistry.routeIdOf(Screen.Packages),
                    source = RouteEntrySource.SCRIPT,
                )
            },
        )
    }
    private val openAIWebSearchBridge by openAIWebSearchBridgeDelegate
    private val ownsDeepSeekWebSearchBridge =
        ToolPkgDeepSeekWebSearchBridgePolicy.ownsBridge(boundToolPkgContainerName)
    private val deepSeekWebSearchBridgeDelegate = lazy {
        ToolPkgDeepSeekWebSearchBridge(
            context = context.applicationContext,
            boundToolPkgContainerName = boundToolPkgContainerName,
            isExecutionCallActive = { callId -> resolveExecutionSession(callId) != null },
            resolveExecutionRuntimeKind = { callId ->
                resolveExecutionSession(callId)?.toolPkgRuntimeKind
            },
            openConfigurationAction = {
                ToolPkgHostEnvironmentEditRequestStore.request(
                    DeepSeekWebSearchContract.TOOLPKG_ID
                )
                AppRouterGateway.navigate(
                    routeId = ScreenRouteRegistry.routeIdOf(Screen.Packages),
                    source = RouteEntrySource.SCRIPT,
                )
            },
        )
    }
    private val deepSeekWebSearchBridge by deepSeekWebSearchBridgeDelegate
    private val ownsBilibiliBridge =
        BilibiliToolPkgContract.ownsBridge(boundToolPkgContainerName)
    private val bilibiliBridgeDelegate = lazy {
        ToolPkgBilibiliBridge(
            context = context.applicationContext,
            boundToolPkgContainerName = boundToolPkgContainerName,
            isExecutionCallActive = { callId -> resolveExecutionSession(callId) != null },
        )
    }
    private val bilibiliBridge by bilibiliBridgeDelegate

    @Volatile
    private var quickJsThread: Thread? = null

    private val quickJsExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "OperitQuickJsEngine").apply {
            isDaemon = true
            quickJsThread = this
        }
    }
    private val quickJsDispatcher = quickJsExecutor.asCoroutineDispatcher()
    private val engineScope = CoroutineScope(SupervisorJob() + quickJsDispatcher)
    private val suspendBridgeRootJob = SupervisorJob()
    private val quickJsInitLock = Any()
    private val destroyed = AtomicBoolean(false)

    @Volatile
    private var quickJs: KiyoriQuickJsEngine? = null

    private data class ExecutionSession(
        val callId: String,
        val future: CompletableFuture<Any?>,
        val intermediateResultCallback: ((Any?) -> Unit)?,
        val dispatchIntermediateOnMain: Boolean,
        val envOverrides: Map<String, String>,
        val packageName: String?,
        val scriptProxyEligible: Boolean,
        val packageChatId: String?,
        val toolRuntimeContext: ToolExecutionManager.ToolRuntimeContext,
        val toolPkgRuntimeKind: String?,
        val toolPkgApiVersion: ToolPkgApiVersion?,
        val toolPkgLogSnapshot: JsToolPkgExecutionContext.LogSnapshot,
        val executionListener: JsExecutionListener?,
        val pendingErrorDiagnostic: AtomicReference<PendingJsErrorDiagnostic?> =
            AtomicReference(null),
        val suspendBridgeJob: CompletableJob,
    )

    private data class PendingJsBridgeCallback(
        val requestId: String,
        val jsObjectId: String,
        val methodName: String,
        val argsJson: String,
        val future: CompletableFuture<String>
    )

    private val activeExecutionSessions = ConcurrentHashMap<String, ExecutionSession>()
    private val pendingJsBridgeCallbacks = ConcurrentLinkedQueue<PendingJsBridgeCallback>()
    private val pendingJsBridgeCallbackMap = ConcurrentHashMap<String, PendingJsBridgeCallback>()
    private var jsEnvironmentInitialized = false

    private val toolPkgExecutionContext = JsToolPkgExecutionContext()
    private val toolPkgRegistrationSession = JsToolPkgRegistrationSession()

    private fun canScheduleQuickJsWork(): Boolean {
        return !destroyed.get() && !quickJsExecutor.isShutdown && !quickJsExecutor.isTerminated
    }

    fun <T> withTemporaryToolPkgTextResourceResolver(
        resolver: (String, String) -> String?,
        block: () -> T
    ): T {
        return toolPkgExecutionContext.withTemporaryTextResourceResolver(resolver, block)
    }

    private fun resolveTemporaryToolPkgTextResource(
        packageNameOrSubpackageId: String,
        resourcePath: String
    ): String? {
        return toolPkgExecutionContext.resolveTemporaryTextResource(
            packageNameOrSubpackageId = packageNameOrSubpackageId,
            resourcePath = resourcePath,
            onResolverFailure = { e ->
                AppLogger.e(
                    TAG,
                    "Temporary toolpkg text resource resolver failed: package/subpackage=$packageNameOrSubpackageId, path=$resourcePath",
                    e
                )
            }
        )
    }

    private fun hasTemporaryToolPkgTextResourceResolver(): Boolean {
        return toolPkgExecutionContext.hasTemporaryTextResourceResolver()
    }

    private fun getJavaBridgeBaseClassLoader(): ClassLoader {
        return context.classLoader
            ?: this::class.java.classLoader
            ?: ClassLoader.getSystemClassLoader()
    }

    private fun getJavaBridgeClassLoader(): ClassLoader {
        return externalJavaCodeLoader.getEffectiveClassLoader(getJavaBridgeBaseClassLoader())
    }

    private fun <T> runOnQuickJsThreadBlocking(
        allowWhenDestroyed: Boolean = false,
        block: () -> T
    ): T {
        check(allowWhenDestroyed || !destroyed.get()) { "JsEngine already destroyed" }
        return if (Thread.currentThread() === quickJsThread) {
            block()
        } else {
            runBlocking(quickJsDispatcher) {
                block()
            }
        }
    }

    private fun ensureQuickJs() {
        check(!destroyed.get()) { "JsEngine already destroyed" }
        if (quickJs != null) {
            return
        }
        synchronized(quickJsInitLock) {
            check(!destroyed.get()) { "JsEngine already destroyed" }
            if (quickJs != null) {
                return
            }
            try {
                val engine = runOnQuickJsThreadBlocking {
                    KiyoriQuickJsEngine().also {
                        it.bindNativeInterface(toolCallInterface)
                    }
                }
                quickJs = engine
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error initializing QuickJS: ${e.message}", e)
                throw e
            }
        }
    }

    private fun interruptQuickJs(reason: String) {
        val engine = quickJs ?: return
        try {
            engine.interrupt()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error interrupting QuickJS: $reason, ${e.message}", e)
        }
    }

    private fun disposeQuickJsForReinit(reason: String) {
        synchronized(quickJsInitLock) {
            val engine = quickJs
            if (engine == null) {
                jsEnvironmentInitialized = false
                return
            }
            // Closing is queued behind current QuickJS work, so a synchronous loop must be
            // interrupted first or reinitialization can wait forever.
            interruptQuickJs("reinitialize: $reason")
            try {
                runOnQuickJsThreadBlocking {
                    engine.close()
                }
            } catch (closeError: Exception) {
                AppLogger.e(TAG, "Error closing QuickJS for reinit: $reason, ${closeError.message}", closeError)
            } finally {
                quickJs = null
                jsEnvironmentInitialized = false
            }
        }
    }

    private fun <T> evaluateQuickJsBlocking(script: String, fileName: String = "<eval>"): T? {
        ensureQuickJs()
        val engine = quickJs ?: return null
        return if (Thread.currentThread() === quickJsThread) {
            runBlocking {
                engine.evaluate<T>(script, fileName)
            }
        } else {
            runBlocking(quickJsDispatcher) {
                engine.evaluate<T>(script, fileName)
            }
        }
    }

    private fun launchQuickJsEvaluation(
        script: String,
        fileName: String = "<eval>",
        canDeliver: () -> Boolean = { true },
        onError: ((Exception) -> Unit)? = null
    ) {
        if (!canScheduleQuickJsWork()) {
            return
        }
        val engine = quickJs ?: return
        try {
            engineScope.launch {
                try {
                    if (!canScheduleQuickJsWork() || !canDeliver()) {
                        return@launch
                    }
                    engine.evaluate<Any?>(script, fileName)
                } catch (e: Exception) {
                    if (onError != null) {
                        onError(e)
                    } else {
                        AppLogger.e(TAG, "QuickJS evaluation failed: ${e.message}", e)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }

    private fun launchQuickJsFunctionCall(
        functionName: String,
        argsJson: String,
        callSite: String = "<call:$functionName>",
        onError: ((Exception) -> Unit)? = null
    ) {
        if (!canScheduleQuickJsWork()) {
            return
        }
        val engine = quickJs ?: return
        try {
            engineScope.launch {
                try {
                    if (!canScheduleQuickJsWork()) {
                        return@launch
                    }
                    engine.callFunction<Any?>(functionName, argsJson, callSite)
                } catch (e: Exception) {
                    if (onError != null) {
                        onError(e)
                    } else {
                        AppLogger.e(TAG, "QuickJS function call failed: ${e.message}", e)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
        }
    }


    private fun nextExecutionCallId(): String {
        return "operit_call_${UUID.randomUUID().toString().replace("-", "")}" 
    }

    private fun createExecutionSession(
        callId: String,
        script: String,
        functionName: String,
        params: Map<String, Any?>,
        envOverrides: Map<String, String>,
        onIntermediateResult: ((Any?) -> Unit)?,
        dispatchIntermediateOnMain: Boolean,
        toolPkgApiVersion: ToolPkgApiVersion?,
        executionListener: JsExecutionListener?
    ): ExecutionSession {
        val callerContext = ToolExecutionManager.currentToolRuntimeContext()
        val callerChatId = callerContext?.callerChatId
            ?: params["__operit_package_chat_id"]?.toString()?.trim()?.ifBlank { null }
        return ExecutionSession(
            callId = callId,
            future = CompletableFuture(),
            intermediateResultCallback = onIntermediateResult,
            dispatchIntermediateOnMain = dispatchIntermediateOnMain,
            envOverrides = envOverrides,
            packageName =
                params["__operit_package_name"]
                    ?.toString()
                    ?.trim()
                    ?.ifBlank { null },
            scriptProxyEligible =
                params[KiyoriScriptNetworkCallIdentity.RUNTIME_ELIGIBLE_PARAMETER]
                    ?.toString()
                    ?.equals("true", ignoreCase = true) == true,
            packageChatId = callerChatId,
            toolRuntimeContext = (callerContext
                ?: ToolExecutionManager.ToolRuntimeContext(
                    callerCardId = params["__operit_package_caller_card_id"]?.toString()?.takeIf { it.isNotBlank() },
                )).copy(callerChatId = callerChatId),
            toolPkgRuntimeKind =
                params["__operit_toolpkg_runtime_kind"]
                    ?.toString()
                    ?.trim()
                    ?.lowercase()
                    ?.ifBlank { null },
            toolPkgApiVersion = toolPkgApiVersion,
            toolPkgLogSnapshot = toolPkgExecutionContext.capture(script, functionName, params),
            executionListener = executionListener,
            suspendBridgeJob = SupervisorJob(suspendBridgeRootJob),
        )
    }

    private fun resolveToolPkgApiVersionForExecution(
        params: Map<String, Any?>,
        explicitApiVersion: String?
    ): ToolPkgApiVersion? {
        val explicitVersion = explicitApiVersion?.trim().orEmpty()
        if (explicitVersion.isNotBlank()) {
            return ToolPkgApiCompatibility.requireSupported(explicitVersion)
        }

        val containerPackageName =
            params["__operit_ui_package_name"]
                ?.toString()
                ?.trim()
                ?.ifBlank { null }
                ?: return null
        val declaredVersion =
            packageManager.getToolPkgContainerDetails(containerPackageName, context)
                ?.apiVersion
                ?: return null
        return ToolPkgApiCompatibility.requireSupported(declaredVersion)
    }

    private fun buildToolPkgApiContextJson(apiVersion: ToolPkgApiVersion?): Any {
        return if (apiVersion == null) {
            JSONObject.NULL
        } else {
            JSONObject()
                .put("apiVersion", apiVersion.toString())
        }
    }

    private fun resolveExecutionSession(callId: String): ExecutionSession? {
        return activeExecutionSessions[callId.trim()]
    }

    private fun openAIWebSearchBridgeForHostCall(): ToolPkgOpenAIWebSearchBridge? =
        if (ownsOpenAIWebSearchBridge) {
            openAIWebSearchBridge
        } else {
            null
        }

    private fun initializedOpenAIWebSearchBridge(): ToolPkgOpenAIWebSearchBridge? =
        if (openAIWebSearchBridgeDelegate.isInitialized()) {
            openAIWebSearchBridge
        } else {
            null
        }

    private fun openAIWebSearchCallerNotAuthorizedEnvelope(): String =
        OpenAIHostedWebSearchException(
            code = OpenAIHostedWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
            message = "OpenAI Web Search is only available to its bound ToolPkg container.",
        ).toJson(requestId = null).toString()

    private fun deepSeekWebSearchBridgeForHostCall(): ToolPkgDeepSeekWebSearchBridge? =
        if (ownsDeepSeekWebSearchBridge) {
            deepSeekWebSearchBridge
        } else {
            null
        }

    private fun initializedDeepSeekWebSearchBridge(): ToolPkgDeepSeekWebSearchBridge? =
        if (deepSeekWebSearchBridgeDelegate.isInitialized()) {
            deepSeekWebSearchBridge
        } else {
            null
        }

    private fun deepSeekWebSearchCallerNotAuthorizedEnvelope(): String =
        DeepSeekWebSearchException(
            code = DeepSeekWebSearchErrorCode.CALLER_NOT_AUTHORIZED,
            message = "DeepSeek Search is only available to its bound ToolPkg container.",
        ).toJson(requestId = null).toString()

    private fun bilibiliBridgeForHostCall(): ToolPkgBilibiliBridge? =
        if (ownsBilibiliBridge) {
            bilibiliBridge
        } else {
            null
        }

    private fun initializedBilibiliBridge(): ToolPkgBilibiliBridge? =
        if (bilibiliBridgeDelegate.isInitialized()) {
            bilibiliBridge
        } else {
            null
        }

    private fun bilibiliCallerNotAuthorizedEnvelope(): String =
        BilibiliToolPkgException(
            code = BilibiliToolPkgErrorCode.CALLER_NOT_AUTHORIZED,
            message = "Bilibili host service is only available to its bound ToolPkg container.",
        ).toJson(requestId = null).toString()

    private fun removeExecutionSession(callId: String): ExecutionSession? {
        val normalizedCallId = callId.trim()
        val removed = activeExecutionSessions.remove(normalizedCallId)
        if (removed != null) {
            removed.suspendBridgeJob.cancel(CancellationException("JavaScript execution session ended"))
            // A hosted search must never outlive the ToolPkg execution that created it. An
            // un-awaited Promise would otherwise leave its network Call detached from chat stop,
            // timeout, and normal tool completion.
            initializedOpenAIWebSearchBridge()?.cancelForCall(
                callId = normalizedCallId,
                reason = "OpenAI Web Search execution owner completed.",
            )
            initializedDeepSeekWebSearchBridge()?.cancelForCall(
                callId = normalizedCallId,
                reason = "DeepSeek Search execution owner completed.",
            )
            // Bilibili HTTP work is owned by the invoking script call. Cancelling here prevents an
            // un-awaited Promise from retaining the user's private Cookie or network request.
            initializedBilibiliBridge()?.cancelForCall(
                callId = normalizedCallId,
                reason = "Bilibili execution owner completed.",
            )
        }
        return removed
    }

    private fun clearPendingJsBridgeCallbacks(reason: String) {
        val pending = pendingJsBridgeCallbackMap.values.toList()
        pendingJsBridgeCallbackMap.clear()
        pendingJsBridgeCallbacks.clear()
        pending.forEach { request ->
            if (!request.future.isDone) {
                request.future.complete(
                    JSONObject()
                        .put("success", false)
                        .put("message", reason)
                        .toString()
                )
            }
        }
    }

    private fun requestPendingJsBridgeCallbackPump() {
        if (!canScheduleQuickJsWork() || quickJs == null || !jsEnvironmentInitialized) {
            return
        }
        launchQuickJsEvaluation(
            script =
                """
                (function() {
                    var processPending =
                        (typeof globalThis !== 'undefined' &&
                         typeof globalThis.__operitProcessPendingJavaBridgeCallbacks === 'function')
                            ? globalThis.__operitProcessPendingJavaBridgeCallbacks
                            : (typeof processPendingJavaBridgeCallbacks === 'function'
                                ? processPendingJavaBridgeCallbacks
                                : null);
                    if (typeof processPending !== 'function') {
                        return 0;
                    }

                    var total = 0;
                    while (total < 256) {
                        var processed = Number(processPending(32)) || 0;
                        if (processed <= 0) {
                            break;
                        }
                        total += processed;
                    }
                    return total;
                })();
                """.trimIndent(),
            fileName = "quickjs/runtime/java-bridge-pending-callback-pump.js",
            onError = { error ->
                AppLogger.e(
                    TAG,
                    "Error pumping pending Java bridge callbacks: ${error.message}",
                    error
                )
            }
        )
    }

    private fun pollPendingJsBridgeCallbackPayload(): String? {
        while (true) {
            val request = pendingJsBridgeCallbacks.poll() ?: return null
            val active = pendingJsBridgeCallbackMap[request.requestId]
            if (active == null || active.future.isDone) {
                pendingJsBridgeCallbackMap.remove(request.requestId, request)
                continue
            }
            return JSONObject()
                .put("id", request.requestId)
                .put("jsObjectId", request.jsObjectId)
                .put("methodName", request.methodName)
                .put("argsJson", request.argsJson)
                .toString()
        }
    }

    private fun resolvePendingJsBridgeCallback(requestId: String, responseJson: String) {
        val normalizedId = requestId.trim()
        if (normalizedId.isEmpty()) {
            return
        }
        val request = pendingJsBridgeCallbackMap.remove(normalizedId) ?: return
        if (!request.future.isDone) {
            request.future.complete(responseJson)
        }
    }

    private fun drainExecutionSessions(reason: String): List<ExecutionSession> {
        val sessions = activeExecutionSessions.values.toList()
        activeExecutionSessions.clear()
        sessions.forEach { session ->
            session.suspendBridgeJob.cancel(CancellationException(reason))
            if (!session.future.isDone) {
                session.future.complete(buildJsExecutionErrorPayload(reason))
            }
        }
        return sessions
    }

    private fun cancelAllExecutionSessions(reason: String) {
        drainExecutionSessions(reason).forEach { session ->
            cancelExecutionSessionInJs(
                callId = session.callId,
                reason = reason
            )
        }
    }

    private fun cancelExecutionSessionInJs(callId: String, reason: String) {
        initializedOpenAIWebSearchBridge()?.cancelForCall(callId = callId, reason = reason)
        initializedDeepSeekWebSearchBridge()?.cancelForCall(callId = callId, reason = reason)
        if (!canScheduleQuickJsWork() || quickJs == null || !jsEnvironmentInitialized) return
        val safeCallId = JSONObject.quote(callId)
        val safeReason = JSONObject.quote(reason)
        launchQuickJsEvaluation(
            script =
                """
                    (function() {
                        var root = typeof globalThis !== 'undefined'
                            ? globalThis
                            : (typeof window !== 'undefined' ? window : this);
                        if (typeof root.__operitCancelCallSession === 'function') {
                            root.__operitCancelCallSession($safeCallId, $safeReason);
                        }
                        if (typeof root.__operitJavaBridgeReleaseCallObjects === 'function') {
                            root.__operitJavaBridgeReleaseCallObjects($safeCallId);
                        }
                    })();
                """.trimIndent(),
            fileName = "quickjs/runtime/cancel-call-session.js",
            onError = { e ->
                AppLogger.e(TAG, "Error canceling JS execution session $callId: ${e.message}", e)
            }
        )
    }

    private fun withToolPkgPluginTag(message: String): String {
        return toolPkgExecutionContext.withPluginTag(null, message)
    }

    private fun withToolPkgPluginTag(session: ExecutionSession?, message: String): String {
        return toolPkgExecutionContext.withPluginTag(session?.toolPkgLogSnapshot, message)
    }

    private fun runtimeBootstrapModules(): List<JsBootstrapModule> {
        return buildRuntimeBootstrapModules(
            context = context,
            kiyoriDownloadDir = OperitPaths.kiyoriRootPathSdcard(),
            kiyoriCleanOnExitDir = OperitPaths.cleanOnExitPathSdcard()
        )
    }

    private fun evaluateBootstrapModule(module: JsBootstrapModule) {
        if (module.source.isBlank()) {
            return
        }
        try {
            evaluateQuickJsBlocking<Any?>(module.source, module.fileName)
            exposeBootstrapGlobals(module)
        } catch (e: Exception) {
            val globalsSummary = module.globals.joinToString(prefix = "[", postfix = "]")
            AppLogger.e(
                TAG,
                "Bootstrap module failed: file=${module.fileName}, scriptLength=${module.source.length}, globals=$globalsSummary, preview=${summarizeJavaScriptForLog(module.source)}",
                e
            )
            throw IllegalStateException("Bootstrap failed for ${module.fileName}: ${e.message}", e)
        }
    }

    private fun summarizeJavaScriptForLog(source: String, maxLength: Int = 320): String {
        if (source.isBlank()) {
            return ""
        }
        val normalized =
            buildString(source.length) {
                source.forEach { ch ->
                    append(
                        when (ch) {
                            '\n', '\r', '\t' -> ' '
                            else -> ch
                        }
                    )
                }
            }.trim()
        return if (normalized.length <= maxLength) {
            normalized
        } else {
            normalized.take(maxLength - 3) + "..."
        }
    }

    private fun exposeBootstrapGlobals(module: JsBootstrapModule) {
        if (module.globals.isEmpty()) {
            return
        }
        evaluateQuickJsBlocking<Any?>(
            buildBootstrapGlobalExposureScript(module.globals),
            "${module.fileName}#globals"
        )
    }

    private fun buildBootstrapGlobalExposureScript(globalNames: List<String>): String {
        val exposeStatements =
            globalNames.joinToString("\n") { name ->
                val quotedName = JSONObject.quote(name)
                "expose($quotedName, typeof $name !== 'undefined' ? $name : undefined);"
            }

        return """
            (function() {
                var root = typeof globalThis !== 'undefined'
                    ? globalThis
                    : (typeof window !== 'undefined' ? window : this);
                var expose = typeof root.__operitExpose === 'function'
                    ? root.__operitExpose
                    : function(name, value) {
                        var key = String(name || '').trim();
                        if (!key || value === undefined) {
                            return;
                        }
                        try { root[key] = value; } catch (_error) {}
                        try { window[key] = value; } catch (_error2) {}
                    };
                $exposeStatements
            })();
        """.trimIndent()
    }

    private fun invokeJavaBridgeJsObjectCallbackSync(
        jsObjectId: String,
        methodName: String,
        argsJson: String
    ): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return JSONObject()
                .put("success", false)
                .put("message", "java bridge callback cannot synchronously invoke JS on main thread")
                .toString()
        }

        if (Thread.currentThread() === quickJsThread) {
            return JSONObject()
                .put("success", false)
                .put("message", "java bridge callback cannot synchronously invoke JS from quickjs thread")
                .toString()
        }

        if (!canScheduleQuickJsWork() || quickJs == null || !jsEnvironmentInitialized) {
            return JSONObject()
                .put("success", false)
                .put("message", "java bridge callback runtime unavailable")
                .toString()
        }

        val request =
            PendingJsBridgeCallback(
                requestId = UUID.randomUUID().toString(),
                jsObjectId = jsObjectId.trim(),
                methodName = methodName.trim(),
                argsJson = argsJson.trim().ifEmpty { "[]" },
                future = CompletableFuture()
            )
        pendingJsBridgeCallbackMap[request.requestId] = request
        pendingJsBridgeCallbacks.add(request)
        requestPendingJsBridgeCallbackPump()

        return try {
            request.future.get(30, TimeUnit.SECONDS)
        } catch (e: Exception) {
            JSONObject()
                .put("success", false)
                .put("message", "java bridge callback wait failed: ${e.message ?: e.javaClass.simpleName}")
                .toString()
        } finally {
            pendingJsBridgeCallbackMap.remove(request.requestId)
            pendingJsBridgeCallbacks.remove(request)
        }
    }

    private fun releaseJavaBridgeJsObjectSync(jsObjectId: String): Boolean {
        val normalizedId = jsObjectId.trim()
        if (normalizedId.isEmpty() || !jsEnvironmentInitialized) {
            return false
        }

        if (!canScheduleQuickJsWork()) {
            return false
        }
        val engine = quickJs ?: return false

        val releaseScript =
            """
            (function() {
                try {
                    var __release =
                        (typeof globalThis !== 'undefined' && typeof globalThis.__operitJavaBridgeReleaseJsObject === 'function')
                            ? globalThis.__operitJavaBridgeReleaseJsObject
                            : undefined;
                    if (!__release) {
                        return false;
                    }
                    return !!__release(${JSONObject.quote(normalizedId)});
                } catch (_error) {
                    return false;
                }
            })();
            """.trimIndent()

        return try {
            when (
                val result =
                    runOnQuickJsThreadBlocking {
                        engine.evaluate<Any?>(releaseScript, "quickjs/runtime/java-bridge-release.js")
                    }
            ) {
                is Boolean -> result
                is String -> result.equals("true", ignoreCase = true)
                is Number -> result.toInt() != 0
                else -> false
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to auto-release JS interface object $normalizedId: ${e.message}", e)
            false
        }
    }

    private fun splitBridgeResult(raw: String): Pair<String?, Any?> {
        if (raw.isBlank()) {
            return Pair("empty bridge response", null)
        }
        return try {
            val token = JSONTokener(raw).nextValue()
            if (token is JSONObject) {
                val success = token.optBoolean("success", false)
                val data = token.opt("data")
                val error = token.optString("message").ifBlank { null }
                if (success) {
                    Pair(null, data)
                } else {
                    Pair(error ?: "bridge call failed", null)
                }
            } else {
                Pair("invalid bridge response format", null)
            }
        } catch (e: Exception) {
            Pair("failed to parse bridge response: ${e.message}", null)
        }
    }

    /** 初始化 JavaScript 环境，加上 QuickJS 兼容层、核心运行时与工具桥 */
    private fun initJavaScriptEnvironment() {
        synchronized(quickJsInitLock) {
            if (jsEnvironmentInitialized) {
                return
            }

            ensureQuickJs()
            try {
                runtimeBootstrapModules().forEach(::evaluateBootstrapModule)
                jsEnvironmentInitialized = true
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to initialize JS environment: ${e.message}", e)
                disposeQuickJsForReinit("bootstrap initialization failure")
            }
            if (!jsEnvironmentInitialized) {
                AppLogger.e(TAG, "QuickJS init script failed to produce runtime bridge")
            }
        }
    }

    /**
     * 执行 JavaScript 脚本并调用其中的特定函数
     * @param script 完整的JavaScript脚本内容
     * @param functionName 要调用的函数名称
     * @param params 要传递给函数的参数
     * @param timeoutSec 最长等待秒数；null 表示等待实际完成或主动取消
     * @param timeoutMillis 精确的最长等待毫秒数；指定后优先于 timeoutSec
     * @return 函数执行结果
     */
    internal fun executeScriptFunction(
            script: String,
            functionName: String,
            params: Map<String, Any?>,
            envOverrides: Map<String, String> = emptyMap(),
            onIntermediateResult: ((Any?) -> Unit)? = null,
            dispatchIntermediateOnMain: Boolean = true,
            timeoutSec: Long? = JsTimeoutConfig.MAIN_TIMEOUT_SECONDS,
            timeoutMillis: Long? = null,
            toolPkgApiVersion: String? = null,
            executionListener: JsExecutionListener? = null
    ): Any? {
        val effectiveParams = params.toMutableMap()
        val explicitLanguage = effectiveParams["__operit_package_lang"]?.toString()?.trim().orEmpty()
        if (explicitLanguage.isBlank()) {
            effectiveParams["__operit_package_lang"] =
                LocaleUtils.getCurrentLanguage(context).trim().ifBlank { "en" }
        }

        val timingEvent = effectiveParams["event"]?.toString()?.trim().orEmpty()
        val timingPluginId =
            effectiveParams["pluginId"]?.toString()?.trim().orEmpty()
                .ifBlank {
                    effectiveParams["__operit_plugin_id"]?.toString()?.trim().orEmpty()
                }
                .ifBlank { "none" }
        val shouldLogTiming = timingEvent.equals(TOOLPKG_EVENT_MESSAGE_PROCESSING, ignoreCase = true)
        val totalStartTime = if (shouldLogTiming) messageTimingNow() else 0L

        val initQuickJsStartTime = if (shouldLogTiming) messageTimingNow() else 0L
        ensureQuickJs()
        if (shouldLogTiming) {
            logMessageTiming(
                stage = "toolpkg.jsEngine.initQuickJs",
                startTimeMs = initQuickJsStartTime,
                details = "function=$functionName, plugin=$timingPluginId"
            )
        }

        if (!jsEnvironmentInitialized) {
            val initJavaScriptEnvironmentStartTime = if (shouldLogTiming) messageTimingNow() else 0L
            initJavaScriptEnvironment()
            if (shouldLogTiming) {
                logMessageTiming(
                    stage = "toolpkg.jsEngine.initJavaScriptEnvironment",
                    startTimeMs = initJavaScriptEnvironmentStartTime,
                    details = "function=$functionName, plugin=$timingPluginId"
                )
            }
            if (!jsEnvironmentInitialized) {
                val failureReason = "QuickJS runtime initialization failed"
                if (shouldLogTiming) {
                    logMessageTiming(
                        stage = "toolpkg.jsEngine.total",
                        startTimeMs = totalStartTime,
                        details = "function=$functionName, plugin=$timingPluginId, success=false, reason=$failureReason"
                    )
                }
                return buildJsExecutionErrorPayload(failureReason)
            }
        }

        val executionApiVersion = resolveToolPkgApiVersionForExecution(effectiveParams, toolPkgApiVersion)
        val callId = nextExecutionCallId()
        val session =
            createExecutionSession(
                callId = callId,
                script = script,
                functionName = functionName,
                params = effectiveParams,
                envOverrides = envOverrides,
                onIntermediateResult = onIntermediateResult,
                dispatchIntermediateOnMain = dispatchIntermediateOnMain,
                toolPkgApiVersion = executionApiVersion,
                executionListener = executionListener
            )
        activeExecutionSessions[callId] = session

        val buildExecutionScriptStartTime = if (shouldLogTiming) messageTimingNow() else 0L
        val paramsObject = JSONObject(effectiveParams)
        val paramsJson = paramsObject.toString()
        val safeTimeoutMillis = timeoutMillis?.let { if (it <= 0L) 1L else it }
        val safeTimeoutSec =
            safeTimeoutMillis?.let { milliseconds ->
                (milliseconds + 999L) / 1000L
            } ?: timeoutSec?.let { if (it <= 0L) 1L else it }
        val preTimeoutMs =
            if (safeTimeoutMillis != null) {
                (safeTimeoutMillis - JsTimeoutConfig.PRE_TIMEOUT_LEAD_SECONDS * 1000L)
                    .coerceAtLeast(1_000L)
            } else if (safeTimeoutSec == null) {
                null
            } else {
                (safeTimeoutSec - JsTimeoutConfig.PRE_TIMEOUT_LEAD_SECONDS)
                    .coerceAtLeast(1L) * 1000L
            }
        val executionArgsJson =
            JSONArray()
                .put(callId)
                .put(paramsObject)
                .put(script)
                .put(functionName)
                .put(safeTimeoutSec ?: JSONObject.NULL)
                .put(preTimeoutMs ?: JSONObject.NULL)
                .put(buildToolPkgApiContextJson(session.toolPkgApiVersion))
                .toString()
        if (shouldLogTiming) {
            logMessageTiming(
                stage = "toolpkg.jsEngine.buildExecutionScript",
                startTimeMs = buildExecutionScriptStartTime,
                details = "function=$functionName, plugin=$timingPluginId, scriptLength=${script.length}, paramsLength=${paramsJson.length}, argsLength=${executionArgsJson.length}, directInvoke=true"
            )
        }

        launchQuickJsFunctionCall(
            functionName = TOOLPKG_EXECUTION_ENTRY_FUNCTION,
            argsJson = executionArgsJson,
            callSite = "quickjs/runtime/execute-script.call",
            onError = { e ->
                AppLogger.e(
                    TAG,
                    "Failed to dispatch script execution: callId=$callId, function=$functionName, reason=${e.message}",
                    e
                )
                removeExecutionSession(callId)
                session.executionListener?.onFailed(callId, e.message ?: "dispatch failed")
                if (!session.future.isDone) {
                    session.future.complete(buildJsExecutionErrorPayload(e.message ?: "dispatch failed"))
                }
            }
        )

        val waitResultStartTime = if (shouldLogTiming) messageTimingNow() else 0L
        return try {
            val result =
                if (safeTimeoutMillis != null) {
                    session.future.get(safeTimeoutMillis, TimeUnit.MILLISECONDS)
                } else if (safeTimeoutSec == null) {
                    session.future.get()
                } else {
                    session.future.get(safeTimeoutSec, TimeUnit.SECONDS)
                }
            removeExecutionSession(callId)
            if (shouldLogTiming) {
                logMessageTiming(
                    stage = "toolpkg.jsEngine.waitResult",
                    startTimeMs = waitResultStartTime,
                    details = "function=$functionName, plugin=$timingPluginId, callId=$callId, success=true, resultType=${result?.javaClass?.simpleName ?: "null"}"
                )
                logMessageTiming(
                    stage = "toolpkg.jsEngine.total",
                    startTimeMs = totalStartTime,
                    details = "function=$functionName, plugin=$timingPluginId, callId=$callId, success=true"
                )
            }
            result
        } catch (e: Exception) {
            if (
                e is java.util.concurrent.TimeoutException ||
                    e is InterruptedException
            ) {
                // JS-side cancellation uses this engine's executor. Native interruption must
                // happen first because a synchronous loop prevents the queued cancellation.
                interruptQuickJs("callId=$callId, function=$functionName")
            }
            if (e is InterruptedException) {
                Thread.currentThread().interrupt()
            }
            val failureReason =
                when (e) {
                    is java.util.concurrent.TimeoutException -> {
                        if (safeTimeoutMillis != null) {
                            "Script execution timed out after $safeTimeoutMillis milliseconds"
                        } else {
                            "Script execution timed out after ${safeTimeoutSec ?: 1L} seconds"
                        }
                    }
                    else -> e.message ?: e.javaClass.simpleName
                }
            AppLogger.e(
                TAG,
                "Script execution timed out or failed: callId=$callId, function=$functionName, reason=$failureReason",
                e
            )
            removeExecutionSession(callId)
            cancelExecutionSessionInJs(callId, failureReason)
            session.executionListener?.onFailed(callId, failureReason)
            if (shouldLogTiming) {
                logMessageTiming(
                    stage = "toolpkg.jsEngine.waitResult",
                    startTimeMs = waitResultStartTime,
                    details = "function=$functionName, plugin=$timingPluginId, callId=$callId, success=false, reason=$failureReason"
                )
                logMessageTiming(
                    stage = "toolpkg.jsEngine.total",
                    startTimeMs = totalStartTime,
                    details = "function=$functionName, plugin=$timingPluginId, callId=$callId, success=false, reason=$failureReason"
                )
            }
            buildJsExecutionErrorPayload(failureReason)
        }
    }

    internal fun executeScriptCode(
            script: String,
            params: Map<String, Any?> = emptyMap(),
            envOverrides: Map<String, String> = emptyMap(),
            onIntermediateResult: ((Any?) -> Unit)? = null,
            dispatchIntermediateOnMain: Boolean = true,
            timeoutSec: Long = JsTimeoutConfig.MAIN_TIMEOUT_SECONDS,
            executionListener: JsExecutionListener? = null
    ): Any? {
        val directParams = params.toMutableMap()
        directParams["__operit_inline_function_name"] = DIRECT_SCRIPT_EXECUTION_FUNCTION
        directParams["__operit_inline_function_source"] = buildDirectScriptExecutionSource(script)
        return executeScriptFunction(
            script = "",
            functionName = DIRECT_SCRIPT_EXECUTION_FUNCTION,
            params = directParams,
            envOverrides = envOverrides,
            onIntermediateResult = onIntermediateResult,
            dispatchIntermediateOnMain = dispatchIntermediateOnMain,
            timeoutSec = timeoutSec,
            executionListener = executionListener
        )
    }

    private fun buildDirectScriptExecutionSource(script: String): String {
        val waitsForExplicitComplete =
            Regex("""(^|[^\w$.])complete\s*\(""")
                .containsMatchIn(script)
        return buildString {
            append("async function(params) {\n")
            append("  var __operitWaitForExplicitComplete = ")
            append(if (waitsForExplicitComplete) "true" else "false")
            append(";\n")
            append("  var __operitOriginalComplete = complete;\n")
            append("  var __operitCompleteResolved = false;\n")
            append("  var __operitResolveCompleteWait;\n")
            append("  var __operitCompleteWait = new Promise(function(resolve) {\n")
            append("    __operitResolveCompleteWait = resolve;\n")
            append("  });\n")
            append("  complete = function(value) {\n")
            append("    try {\n")
            append("      return __operitOriginalComplete(value);\n")
            append("    } finally {\n")
            append("      if (!__operitCompleteResolved) {\n")
            append("        __operitCompleteResolved = true;\n")
            append("        __operitResolveCompleteWait();\n")
            append("      }\n")
            append("    }\n")
            append("  };\n")
            append("  try {\n")
            append(script)
            if (!script.endsWith("\n")) {
                append('\n')
            }
            append("    if (__operitWaitForExplicitComplete) {\n")
            append("      await __operitCompleteWait;\n")
            append("    }\n")
            append("  } finally {\n")
            append("    complete = __operitOriginalComplete;\n")
            append("  }\n")
            append("}")
        }
    }

    private fun normalizeToolPkgModulePath(modulePath: String): String? {
        return modulePath
            .trim()
            .replace('\\', '/')
            .trimStart('/')
            .ifBlank { null }
    }

    fun executeToolPkgMainRegistrationFunction(
        script: String,
        functionName: String,
        apiVersion: String = ToolPkgApiCompatibility.LEGACY_API_VERSION,
        params: Map<String, Any?> = emptyMap()
    ): ToolPkgMainRegistrationCapture {
        synchronized(toolPkgRegistrationSession) {
            toolPkgRegistrationSession.begin()
            try {
                val executionResult =
                    executeScriptFunction(
                        script = script,
                        functionName = functionName,
                        params = params,
                        toolPkgApiVersion = apiVersion,
                        timeoutSec = 12L
                    )
                return toolPkgRegistrationSession.finish(executionResult)
            } finally {
                toolPkgRegistrationSession.end()
            }
        }
    }

    fun executeComposeDslScript(
            script: String,
            runtimeOptions: Map<String, Any?> = emptyMap(),
            envOverrides: Map<String, String> = emptyMap()
    ): Any? {
        return executeScriptFunction(
                script = buildComposeDslRuntimeWrappedScript(script),
                functionName = "__operit_render_compose_dsl",
                params = runtimeOptions,
                envOverrides = envOverrides,
                timeoutSec = null
        )
    }

    fun executeComposeDslAction(
            actionId: String,
            payload: Any? = null,
            runtimeOptions: Map<String, Any?> = emptyMap(),
            envOverrides: Map<String, String> = emptyMap(),
            onIntermediateResult: ((Any?) -> Unit)? = null
    ): Any? {
        val normalizedActionId = actionId.trim()
        if (normalizedActionId.isBlank()) {
            return buildJsExecutionErrorPayload("compose action id is required")
        }
        val params = runtimeOptions.toMutableMap()
        params["__action_id"] = normalizedActionId
        if (payload != null) {
            params["__action_payload"] = payload
        }
        return executeScriptFunction(
                script = "",
                functionName = "__operit_dispatch_compose_dsl_action",
                params = params,
                envOverrides = envOverrides,
                onIntermediateResult = onIntermediateResult,
                timeoutSec = null
        )
    }

    fun rerenderComposeDslTree(
            runtimeOptions: Map<String, Any?> = emptyMap(),
            envOverrides: Map<String, String> = emptyMap()
    ): Any? {
        return executeScriptFunction(
                script = "",
                functionName = "__operit_rerender_compose_dsl",
                params = runtimeOptions,
                envOverrides = envOverrides,
                timeoutSec = null
        )
    }

    fun dispatchComposeDslActionAsync(
            actionId: String,
            payload: Any? = null,
            runtimeOptions: Map<String, Any?> = emptyMap(),
            envOverrides: Map<String, String> = emptyMap(),
            onIntermediateResult: ((Any?) -> Unit)? = null,
            onFinalResult: ((Any?) -> Unit)? = null,
            onComplete: (() -> Unit)? = null,
            onError: ((String) -> Unit)? = null
    ): Boolean {
        val normalizedActionId = actionId.trim()
        if (normalizedActionId.isBlank()) {
            onError?.invoke("compose action id is required")
            onComplete?.invoke()
            return false
        }

        Thread {
            val result =
                try {
                    executeComposeDslAction(
                        actionId = normalizedActionId,
                        payload = payload,
                        runtimeOptions = runtimeOptions,
                        envOverrides = envOverrides,
                        onIntermediateResult = onIntermediateResult
                    )
                } catch (e: Exception) {
                    val errorText = e.message?.trim().orEmpty().ifBlank { "compose action dispatch failed" }
                    AppLogger.e(TAG, "dispatch compose action failed: actionId=$normalizedActionId, error=$errorText", e)
                    ContextCompat.getMainExecutor(context).execute {
                        onError?.invoke(errorText)
                        onComplete?.invoke()
                    }
                    return@Thread
                }

            val errorText = extractJsExecutionErrorMessage(result)
            ContextCompat.getMainExecutor(context).execute {
                if (errorText != null) {
                    AppLogger.e(
                        TAG,
                        "dispatch compose action failed: actionId=$normalizedActionId, error=$errorText"
                    )
                    onError?.invoke(errorText)
                } else if (result != null) {
                    onFinalResult?.invoke(result)
                }
                onComplete?.invoke()
            }
        }.start()

        return true
    }

    internal fun exposeNativeInterfaceBridgeObject(): String {
        val handle = UUID.randomUUID().toString()
        return runCatching {
            javaObjectRegistry[handle] = toolCallInterface
            JSONObject()
                .put("success", true)
                .put(
                    "data",
                    JSONObject()
                        .put("__javaHandle", handle)
                        .put("__javaClass", toolCallInterface.javaClass.name)
                )
                .toString()
        }.getOrElse { error ->
            AppLogger.e(TAG, "Failed to expose NativeInterface bridge object: ${error.message}", error)
            JSONObject()
                .put("success", false)
                .put("message", error.message ?: "failed to expose NativeInterface bridge object")
                .toString()
        }
    }

    internal fun callExposedBridgeObject(
        instanceHandle: String,
        methodName: String,
        argsJson: String
    ): String {
        return JsJavaBridgeDelegates.callInstance(
            instanceHandle = instanceHandle,
            methodName = methodName,
            argsJson = argsJson,
            objectRegistry = javaObjectRegistry,
            jsCallbackInvoker = { jsObjectId, callbackMethodName, callbackArgsJson ->
                invokeJavaBridgeJsObjectCallbackSync(
                    jsObjectId = jsObjectId,
                    methodName = callbackMethodName,
                    argsJson = callbackArgsJson
                )
            },
            bridgeClassLoader = getJavaBridgeClassLoader()
        )
    }

    internal fun releaseExposedBridgeObject(instanceHandle: String): String {
        return JsJavaBridgeDelegates.releaseInstance(
            instanceHandle = instanceHandle,
            objectRegistry = javaObjectRegistry
        )
    }

    private fun buildToolPkgIpcFailure(message: String): String =
        JSONObject()
            .put("success", false)
            .put("message", message)
            .toString()

    private fun inferToolPkgIpcRuntimeFromContextKey(contextKey: String): String {
        val normalized = contextKey.trim().lowercase()
        return when {
            normalized.startsWith("toolpkg_main:") -> "main"
            normalized.startsWith("toolpkg_provider:") -> "provider"
            normalized.startsWith("toolpkg_compose_dsl:") -> "ui"
            normalized.startsWith("toolpkg_xml_render:") -> "ui"
            else -> ""
        }
    }

    private fun invokeToolPkgIpc(
        packageTarget: String,
        callerContextKey: String,
        targetContextKey: String,
        targetRuntime: String,
        channel: String,
        payloadJson: String
    ): String {
        val normalizedTarget = packageTarget.trim()
        if (normalizedTarget.isEmpty()) {
            return buildToolPkgIpcFailure("ToolPkg.ipc package target is empty")
        }
        val normalizedChannel = channel.trim()
        if (normalizedChannel.isEmpty()) {
            return buildToolPkgIpcFailure("ToolPkg.ipc channel is required")
        }
        val requestedRuntime = targetRuntime.trim().lowercase()
        if (
            requestedRuntime.isNotEmpty() &&
                requestedRuntime != "main" &&
                requestedRuntime != "ui" &&
                requestedRuntime != "sandbox" &&
                requestedRuntime != "provider"
        ) {
            return buildToolPkgIpcFailure("ToolPkg.ipc targetRuntime is invalid: $requestedRuntime")
        }
        packageManager.ensureInitialized()
        val containerRuntime =
            packageManager.toolPkgContainersInternal[normalizedTarget]
                ?: return buildToolPkgIpcFailure("ToolPkg container not found: $normalizedTarget")
        val explicitTargetContextKey = targetContextKey.trim()
        val resolvedTargetContextKey =
            if (explicitTargetContextKey.isNotEmpty()) {
                explicitTargetContextKey
            } else if (requestedRuntime.isEmpty() || requestedRuntime == "main") {
                "toolpkg_main:$normalizedTarget"
            } else {
                return buildToolPkgIpcFailure(
                    "ToolPkg.ipc targetContextKey is required for targetRuntime=$requestedRuntime"
                )
            }
        val inferredRuntime = inferToolPkgIpcRuntimeFromContextKey(resolvedTargetContextKey)
        if (
            requestedRuntime.isNotEmpty() &&
                inferredRuntime.isNotEmpty() &&
                requestedRuntime != inferredRuntime
        ) {
            return buildToolPkgIpcFailure(
                "ToolPkg.ipc targetRuntime does not match targetContextKey: $requestedRuntime != $inferredRuntime"
            )
        }
        val resolvedTargetRuntime =
            if (requestedRuntime.isNotEmpty()) {
                requestedRuntime
            } else if (inferredRuntime.isNotEmpty()) {
                inferredRuntime
            } else {
                return buildToolPkgIpcFailure(
                    "ToolPkg.ipc targetRuntime is required for targetContextKey=$resolvedTargetContextKey"
                )
            }
        val isMainTarget = resolvedTargetRuntime == "main"
        if (isMainTarget && !resolvedTargetContextKey.equals("toolpkg_main:$normalizedTarget", ignoreCase = true)) {
            return buildToolPkgIpcFailure(
                "ToolPkg.ipc main targetContextKey is invalid: $resolvedTargetContextKey"
            )
        }
        if (!isMainTarget && explicitTargetContextKey.isEmpty()) {
            return buildToolPkgIpcFailure(
                "ToolPkg.ipc targetContextKey is required for targetRuntime=$resolvedTargetRuntime"
            )
        }
        val engine =
            if (isMainTarget) {
                packageManager.getToolPkgExecutionEngine(
                    contextKey = resolvedTargetContextKey,
                    containerPackageName = normalizedTarget
                )
            } else {
                packageManager.findToolPkgExecutionEngine(resolvedTargetContextKey)
                    ?: return buildToolPkgIpcFailure(
                        "ToolPkg.ipc target runtime is not active: $resolvedTargetContextKey"
                    )
            }
        var scriptPath = ""
        var script = ""
        if (isMainTarget) {
            scriptPath = containerRuntime.mainEntry.trim()
            if (scriptPath.isEmpty()) {
                return buildToolPkgIpcFailure("ToolPkg main entry is unavailable: $normalizedTarget")
            }
            script =
                packageManager.getToolPkgMainScriptInternal(normalizedTarget)
                    ?: return buildToolPkgIpcFailure(
                        "ToolPkg main script is unavailable: $normalizedTarget"
                    )
        }
        val dispatchFunctionName = "__operit_toolpkg_runtime_dispatch__"
        val dispatchFunctionSource =
            """
                async function(params) {
                    var dispatch = globalThis.__operitInvokeToolPkgIpcLocal;
                    if (typeof dispatch !== 'function') {
                        throw new Error('ToolPkg.ipc runtime is unavailable in target context');
                    }
                    var payloadJson =
                        params && typeof params.__operit_toolpkg_ipc_payload_json === 'string'
                            ? params.__operit_toolpkg_ipc_payload_json
                            : 'null';
                    var payload;
                    try {
                        payload = JSON.parse(payloadJson);
                    } catch (error) {
                        throw new Error(
                            'ToolPkg.ipc payload JSON is invalid: ' +
                            String(error && error.message ? error.message : error)
                        );
                    }
                    var channel =
                        params && typeof params.__operit_toolpkg_ipc_channel === 'string'
                            ? params.__operit_toolpkg_ipc_channel.trim()
                            : '';
                    if (!channel) {
                        throw new Error('ToolPkg.ipc channel is required');
                    }
                    var callerContextKey =
                        params && typeof params.__operit_toolpkg_ipc_caller_context_key === 'string'
                            ? params.__operit_toolpkg_ipc_caller_context_key
                            : '';
                    var currentContextKey =
                        params && typeof params.__operit_execution_context_key === 'string'
                            ? params.__operit_execution_context_key
                            : '';
                    var packageTarget =
                        params && typeof params.__operit_ui_package_name === 'string'
                            ? params.__operit_ui_package_name
                            : '';
                    var currentRuntime =
                        params && typeof params.__operit_toolpkg_runtime_kind === 'string'
                            ? params.__operit_toolpkg_runtime_kind.trim()
                            : '';
                    return await dispatch(channel, payload, {
                        channel: channel,
                        callerContextKey: callerContextKey,
                        currentContextKey: currentContextKey,
                        currentRuntime: currentRuntime,
                        packageTarget: packageTarget
                    });
                }
            """.trimIndent()
        return try {
            val result =
                engine.executeScriptFunction(
                    script = script,
                    functionName = dispatchFunctionName,
                    params =
                        mapOf(
                            "__operit_ui_package_name" to normalizedTarget,
                            "toolPkgId" to normalizedTarget,
                            "containerPackageName" to normalizedTarget,
                            "__operit_execution_context_key" to resolvedTargetContextKey,
                            "__operit_toolpkg_runtime_kind" to resolvedTargetRuntime,
                            "__operit_script_screen" to scriptPath,
                            "__operit_inline_function_name" to dispatchFunctionName,
                            "__operit_inline_function_source" to dispatchFunctionSource,
                            "__operit_toolpkg_ipc_channel" to normalizedChannel,
                            "__operit_toolpkg_ipc_payload_json" to payloadJson.trim().ifEmpty { "null" },
                            "__operit_toolpkg_ipc_caller_context_key" to callerContextKey.trim()
                        ),
                    timeoutSec = 15L
                )
            val errorMessage = extractJsExecutionErrorMessage(result)
            if (errorMessage != null) {
                JSONObject()
                    .put("success", false)
                    .put("message", errorMessage)
                    .toString()
            } else {
                val decodedResult = decodeJsExecutionResultValue(result)
                JSONObject()
                    .put("success", true)
                    .put("value", decodedResult ?: JSONObject.NULL)
                    .toString()
            }
        } catch (error: Exception) {
            AppLogger.e(TAG, "ToolPkg.ipc runtime invoke failed: ${error.message}", error)
            JSONObject()
                .put("success", false)
                .put("message", error.message ?: "ToolPkg.ipc runtime invoke failed")
                .toString()
        }
    }

    fun cancelCurrentExecution(reason: String = "Execution canceled: requested by caller") {
        resetState(cancellationMessage = reason)
    }

    fun cancelExecutionsForChat(
        chatId: String,
        reason: String = "Execution canceled: requested by caller"
    ): Boolean {
        val normalizedChatId = chatId.trim()
        if (normalizedChatId.isEmpty()) {
            return false
        }

        val matchingSessions =
            activeExecutionSessions.values
                .filter { session -> session.packageChatId == normalizedChatId }
        if (matchingSessions.isEmpty()) {
            return false
        }

        matchingSessions.forEach { session ->
            removeExecutionSession(session.callId)
            if (!session.future.isDone) {
                session.future.complete(buildJsExecutionErrorPayload(reason))
            }
            cancelExecutionSessionInJs(
                callId = session.callId,
                reason = reason
            )
        }
        return true
    }

    /** 重置引擎状态，避免多次调用时的状态干扰 */
    private fun resetState(cancellationMessage: String = "Execution canceled: new execution started") {
        bitmapRegistry.reset()
        cancelAllExecutionSessions(cancellationMessage)
        clearPendingJsBridgeCallbacks("java bridge callback canceled: $cancellationMessage")

        binaryDataRegistry.clear()
        javaObjectRegistry.clear()
        if (quickJs != null) {
            launchQuickJsEvaluation(
                script =
                    """
                        (function() {
                            var root = typeof globalThis !== 'undefined'
                                ? globalThis
                                : (typeof window !== 'undefined' ? window : this);
                            if (typeof root.__operitClearAllTimers === 'function') {
                                root.__operitClearAllTimers();
                            }
                        })();
                    """.trimIndent(),
                fileName = "quickjs/runtime/reset-state.js",
                onError = { e ->
                    AppLogger.e(TAG, "Error in QuickJS cleanup: ${e.message}", e)
                }
            )
        }
    }

    /** JavaScript 接口，提供 Native 调用方法 */
    @Keep
    inner class JsToolCallInterface {

        private val jsBridgeCallbackInvoker: (String, String, String) -> String =
            { jsObjectId, methodName, callbackArgsJson ->
                invokeJavaBridgeJsObjectCallbackSync(
                    jsObjectId = jsObjectId,
                    methodName = methodName,
                    argsJson = callbackArgsJson
                )
            }

        init {
            JsJavaBridgeDelegates.registerJsInterfaceReleaseInvoker(
                callbackInvoker = jsBridgeCallbackInvoker,
                releaseInvoker = ::releaseJavaBridgeJsObjectSync
            )
        }

        fun detachJavaBridgeLifecycle() {
            JsJavaBridgeDelegates.unregisterJsInterfaceReleaseInvoker(jsBridgeCallbackInvoker)
        }

        @JavascriptInterface
        fun decompress(data: String, algorithm: String): String {
            return JsNativeInterfaceDelegates.decompress(
                data = data,
                algorithm = algorithm,
                binaryDataRegistry = binaryDataRegistry,
                binaryHandlePrefix = BINARY_HANDLE_PREFIX
            )
        }

        @JavascriptInterface
        fun getArtifactPathsForCall(callId: String): String {
            val session = requireNotNull(resolveExecutionSession(callId)) { "Artifact paths require an active call" }
            val paths = ArtifactStorageAccess.paths(context, session.packageChatId)
            return ArtifactStorageAccess.discovery(context).put("android", paths.android).put("linux", paths.linux).toString()
        }

        @JavascriptInterface
        fun getArtifactPathForCall(callId: String, environment: String): String {
            val session = requireNotNull(resolveExecutionSession(callId)) { "Artifact paths require an active call" }
            require(environment != "linux" || ArtifactStorageAccess.linuxIsLocal(context)) {
                "Default artifact directory is local to Ubuntu; specify an explicit remote destination for SSH"
            }
            return ArtifactStorageAccess.root(context, environment, session.packageChatId)
        }

        @JavascriptInterface
        fun getEnvForCall(callId: String, key: String): String? {
            val session = resolveExecutionSession(callId)
            return JsNativeInterfaceDelegates.getEnv(
                context = context,
                key = key,
                envOverrides = session?.envOverrides ?: emptyMap()
            )
        }

        @JavascriptInterface
        fun setEnv(key: String, value: String?) {
            JsNativeInterfaceDelegates.setEnv(context = context, key = key, value = value)
        }

        @JavascriptInterface
        fun setEnvs(valuesJson: String) {
            JsNativeInterfaceDelegates.setEnvs(context = context, valuesJson = valuesJson)
        }

        @JavascriptInterface
        fun isPackageImported(packageName: String): Boolean {
            return JsNativeInterfaceDelegates.isPackageImported(
                    packageManager = packageManager,
                    packageName = packageName
            )
        }

        @JavascriptInterface
        fun importPackage(packageName: String): String {
            return JsNativeInterfaceDelegates.importPackage(
                    packageManager = packageManager,
                    packageName = packageName
            )
        }

        @JavascriptInterface
        fun removePackage(packageName: String): String {
            return JsNativeInterfaceDelegates.removePackage(
                    packageManager = packageManager,
                    packageName = packageName
            )
        }

        @JavascriptInterface
        fun usePackage(packageName: String): String {
            return JsNativeInterfaceDelegates.usePackage(
                    packageManager = packageManager,
                    packageName = packageName
            )
        }

        @JavascriptInterface
        fun listImportedPackagesJson(): String {
            return JsNativeInterfaceDelegates.listImportedPackagesJson(
                    packageManager = packageManager
            )
        }

        @JavascriptInterface
        fun resolveToolName(
                packageName: String,
                subpackageId: String,
                toolName: String,
                preferImported: String
        ): String {
            return JsNativeInterfaceDelegates.resolveToolName(
                    packageManager = packageManager,
                    packageName = packageName,
                    subpackageId = subpackageId,
                    toolName = toolName,
                    preferImported = preferImported
            )
        }

        @JavascriptInterface
        fun readToolPkgResource(
                packageNameOrSubpackageId: String,
                resourceKey: String,
                outputFileName: String,
                internal: String
        ): String {
            return JsNativeInterfaceDelegates.readToolPkgResource(
                    context = context,
                    packageManager = packageManager,
                    packageNameOrSubpackageId = packageNameOrSubpackageId,
                    resourceKey = resourceKey,
                    outputFileName = outputFileName,
                    internal = internal
            )
        }

        @JavascriptInterface
        fun readToolPkgTextResource(
                packageNameOrSubpackageId: String,
                resourcePath: String
        ): String {
            val temporaryResolverActive = hasTemporaryToolPkgTextResourceResolver()
            resolveTemporaryToolPkgTextResource(
                packageNameOrSubpackageId = packageNameOrSubpackageId,
                resourcePath = resourcePath
            )?.let { resolved -> return resolved }
            if (temporaryResolverActive) {
                // During toolpkg parsing, PackageManager access can wait on initialization
                // and deadlock JavaBridge thread.
                return ""
            }
            return JsNativeInterfaceDelegates.readToolPkgTextResource(
                    packageManager = packageManager,
                    packageNameOrSubpackageId = packageNameOrSubpackageId,
                    resourcePath = resourcePath
            )
        }

        @JavascriptInterface
        fun callToolPkgWasm(
            packageNameOrSubpackageId: String,
            moduleId: String,
            exportName: String,
            argsJson: String
        ): String {
            return JsNativeInterfaceDelegates.callToolPkgWasm(
                packageManager = packageManager,
                packageNameOrSubpackageId = packageNameOrSubpackageId,
                moduleId = moduleId,
                exportName = exportName,
                argsJson = argsJson
            )
        }

        @JavascriptInterface
        fun getPluginConfigDir(pluginId: String): String {
            return JsNativeInterfaceDelegates.getPluginConfigDir(
                packageManager = packageManager,
                pluginId = pluginId
            )
        }

        @JavascriptInterface
        fun readToolPkgStorageText(namespace: String, relativePath: String): String {
            return JsNativeInterfaceDelegates.readToolPkgStorageText(
                context = context,
                boundToolPkgContainerName = boundToolPkgContainerName,
                namespace = namespace,
                relativePath = relativePath,
            )
        }

        @JavascriptInterface
        fun writeToolPkgStorageText(
            namespace: String,
            relativePath: String,
            text: String,
        ): String {
            return JsNativeInterfaceDelegates.writeToolPkgStorageText(
                context = context,
                boundToolPkgContainerName = boundToolPkgContainerName,
                namespace = namespace,
                relativePath = relativePath,
                text = text,
            )
        }

        @JavascriptInterface
        fun toolPkgStorageFileExists(namespace: String, relativePath: String): String {
            return JsNativeInterfaceDelegates.toolPkgStorageFileExists(
                context = context,
                boundToolPkgContainerName = boundToolPkgContainerName,
                namespace = namespace,
                relativePath = relativePath,
            )
        }

        @JavascriptInterface
        fun deleteToolPkgStorageFile(namespace: String, relativePath: String): String {
            return JsNativeInterfaceDelegates.deleteToolPkgStorageFile(
                context = context,
                boundToolPkgContainerName = boundToolPkgContainerName,
                namespace = namespace,
                relativePath = relativePath,
            )
        }

        @JavascriptInterface
        fun buildToolPkgArtifact(sourceDirectory: String): String {
            return JsNativeInterfaceDelegates.buildToolPkgArtifact(
                context = context,
                sourceDirectory = sourceDirectory,
            )
        }

        @JavascriptInterface
        fun invokeToolPkgIpcAsync(
            callbackId: String,
            packageTarget: String,
            callerContextKey: String,
            targetContextKey: String,
            targetRuntime: String,
            channel: String,
            payloadJson: String
        ) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            Thread {
                try {
                    val resultJson =
                        invokeToolPkgIpc(
                            packageTarget = packageTarget,
                            callerContextKey = callerContextKey,
                            targetContextKey = targetContextKey,
                            targetRuntime = targetRuntime,
                            channel = channel,
                            payloadJson = payloadJson
                        )
                    sendToolPkgIpcResult(normalizedCallback, resultJson, false)
                } catch (error: Throwable) {
                    AppLogger.e(TAG, "ToolPkg.ipc async invoke failed: ${error.message}", error)
                    sendToolPkgIpcResult(
                        normalizedCallback,
                        error.message?.trim().orEmpty().ifBlank { "ToolPkg.ipc async invoke failed" },
                        true
                    )
                }
            }.start()
        }

        @JavascriptInterface
        fun openAIWebSearchGetStatus(callId: String, callbackId: String) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            val bridge = openAIWebSearchBridgeForHostCall()
            if (bridge == null) {
                sendToolPkgIpcResult(
                    normalizedCallback,
                    openAIWebSearchCallerNotAuthorizedEnvelope(),
                    false,
                )
                return
            }
            bridge.getStatus(callId) { resultJson ->
                sendToolPkgIpcResult(normalizedCallback, resultJson, false)
            }
        }

        @JavascriptInterface
        fun openAIWebSearchValidateLocalConfiguration(callId: String, callbackId: String) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            val bridge = openAIWebSearchBridgeForHostCall()
            if (bridge == null) {
                sendToolPkgIpcResult(
                    normalizedCallback,
                    openAIWebSearchCallerNotAuthorizedEnvelope(),
                    false,
                )
                return
            }
            bridge.validateLocalConfiguration(callId) { resultJson ->
                sendToolPkgIpcResult(normalizedCallback, resultJson, false)
            }
        }

        @JavascriptInterface
        fun openAIWebSearchOpenConfiguration(callId: String): String =
            openAIWebSearchBridgeForHostCall()
                ?.openConfiguration(callId)
                ?: openAIWebSearchCallerNotAuthorizedEnvelope()

        @JavascriptInterface
        fun openAIWebSearchSearch(
            callId: String,
            callbackId: String,
            requestJson: String,
        ): String {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("message", "OpenAI Web Search callback ID is required.")
                    .toString()
            }
            val bridge =
                openAIWebSearchBridgeForHostCall()
                    ?: return openAIWebSearchCallerNotAuthorizedEnvelope()
            return bridge.search(
                callId = callId,
                requestJson = requestJson,
                deliverResult = { resultJson ->
                    sendToolPkgIpcResult(normalizedCallback, resultJson, false)
                },
            )
        }

        @JavascriptInterface
        fun openAIWebSearchCancel(callId: String, requestId: String): String =
            openAIWebSearchBridgeForHostCall()
                ?.cancel(
                    callId = callId,
                    requestId = requestId,
                )
                ?: openAIWebSearchCallerNotAuthorizedEnvelope()

        @JavascriptInterface
        fun openAIWebSearchRunCompatibilityProbe(
            callId: String,
            callbackId: String,
        ): String {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("message", "OpenAI Web Search callback ID is required.")
                    .toString()
            }
            val bridge =
                openAIWebSearchBridgeForHostCall()
                    ?: return openAIWebSearchCallerNotAuthorizedEnvelope()
            return bridge.runCompatibilityProbe(
                callId = callId,
                deliverResult = { resultJson ->
                    sendToolPkgIpcResult(normalizedCallback, resultJson, false)
                },
            )
        }

        @JavascriptInterface
        fun deepSeekWebSearchGetStatus(callId: String, callbackId: String) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            val bridge = deepSeekWebSearchBridgeForHostCall()
            if (bridge == null) {
                sendToolPkgIpcResult(
                    normalizedCallback,
                    deepSeekWebSearchCallerNotAuthorizedEnvelope(),
                    false,
                )
                return
            }
            bridge.getStatus(callId) { resultJson ->
                sendToolPkgIpcResult(normalizedCallback, resultJson, false)
            }
        }

        @JavascriptInterface
        fun deepSeekWebSearchValidateLocalConfiguration(callId: String, callbackId: String) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            val bridge = deepSeekWebSearchBridgeForHostCall()
            if (bridge == null) {
                sendToolPkgIpcResult(
                    normalizedCallback,
                    deepSeekWebSearchCallerNotAuthorizedEnvelope(),
                    false,
                )
                return
            }
            bridge.validateLocalConfiguration(callId) { resultJson ->
                sendToolPkgIpcResult(normalizedCallback, resultJson, false)
            }
        }

        @JavascriptInterface
        fun deepSeekWebSearchOpenConfiguration(callId: String): String =
            deepSeekWebSearchBridgeForHostCall()
                ?.openConfiguration(callId)
                ?: deepSeekWebSearchCallerNotAuthorizedEnvelope()

        @JavascriptInterface
        fun deepSeekWebSearchSearch(
            callId: String,
            callbackId: String,
            requestJson: String,
        ): String {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return JSONObject()
                    .put("success", false)
                    .put("message", "DeepSeek Search callback ID is required.")
                    .toString()
            }
            val bridge =
                deepSeekWebSearchBridgeForHostCall()
                    ?: return deepSeekWebSearchCallerNotAuthorizedEnvelope()
            return bridge.search(
                callId = callId,
                requestJson = requestJson,
                deliverResult = { resultJson ->
                    sendToolPkgIpcResult(normalizedCallback, resultJson, false)
                },
            )
        }

        @JavascriptInterface
        fun deepSeekWebSearchCancel(callId: String, requestId: String): String =
            deepSeekWebSearchBridgeForHostCall()
                ?.cancel(
                    callId = callId,
                    requestId = requestId,
                )
                ?: deepSeekWebSearchCallerNotAuthorizedEnvelope()

        @JavascriptInterface
        fun bilibiliRequest(
            callId: String,
            callbackId: String,
            requestJson: String,
        ) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            val bridge = bilibiliBridgeForHostCall()
            if (bridge == null) {
                sendToolPkgIpcResult(
                    normalizedCallback,
                    bilibiliCallerNotAuthorizedEnvelope(),
                    false,
                )
                return
            }
            bridge.request(
                callId = callId,
                requestJson = requestJson,
                deliverResult = { resultJson ->
                    sendToolPkgIpcResult(normalizedCallback, resultJson, false)
                },
            )
        }

        @JavascriptInterface
        fun invokeToolPkgFloatingWindowCommand(
            callbackId: String,
            owner: String,
            operation: String,
            argsJson: String
        ) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            Thread {
                try {
                    val authenticatedOwner = boundToolPkgContainerName
                    require(!authenticatedOwner.isNullOrBlank() && authenticatedOwner == owner) {
                        "Floating window caller does not match the bound ToolPkg container"
                    }
                    val resultText = ToolPkgFloatingWindowRuntime.command(
                        engineContext = context,
                        owner = authenticatedOwner,
                        operation = operation,
                        argsJson = argsJson
                    )
                    val value = JSONTokener(resultText).nextValue()
                    val envelope = JSONObject()
                        .put("success", true)
                        .put("value", value ?: JSONObject.NULL)
                    sendToolPkgFloatingWindowResult(normalizedCallback, envelope.toString(), false)
                } catch (error: Throwable) {
                    AppLogger.e(
                        TAG,
                        "ToolPkg.ui.floatingWindows invoke failed: ${error.message}",
                        error
                    )
                    sendToolPkgFloatingWindowResult(
                        normalizedCallback,
                        error.message?.trim().orEmpty()
                            .ifBlank { "ToolPkg.ui.floatingWindows call failed" },
                        true
                    )
                }
            }.start()
        }

        @JavascriptInterface
        fun measureComposeText(payloadJson: String): String {
            return JsNativeInterfaceDelegates.measureComposeText(
                context = context,
                payloadJson = payloadJson
            )
        }

        @JavascriptInterface
        fun navigateToRoute(routeId: String, argsJson: String) {
            val normalizedRouteId = routeId.trim()
            if (normalizedRouteId.isBlank()) {
                return
            }
            AppRouterGateway.navigate(
                routeId = normalizedRouteId,
                args = parseJsonObjectToMap(argsJson),
                source = RouteEntrySource.SCRIPT
            )
        }

        @JavascriptInterface
        fun listRoutes(): String {
            return buildRoutesJson(includeOnlyNative = false)
        }

        @JavascriptInterface
        fun listHostRoutes(): String {
            return buildRoutesJson(includeOnlyNative = true)
        }

        @JavascriptInterface
        fun composeWebViewControllerCommand(payloadJson: String): String {
            return ComposeDslWebViewHostRegistry.handleControllerCommand(payloadJson)
        }

        @JavascriptInterface
        fun composeWebViewControllerCommandSuspend(payloadJson: String, callbackId: String) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            Thread {
                try {
                    val result = ComposeDslWebViewHostRegistry.handleControllerCommand(payloadJson)
                    sendToolResult(normalizedCallback, result, false)
                } catch (error: Throwable) {
                    AppLogger.e(
                        TAG,
                        "compose webview controller suspend command failed: ${error.message}",
                        error
                    )
                    sendToolResult(
                        normalizedCallback,
                        buildJsExecutionErrorPayload(
                            error.message?.trim().orEmpty().ifBlank {
                                "compose webview controller command failed"
                            }
                        ),
                        true
                    )
                }
            }.start()
        }

        @JavascriptInterface
        fun composeOpenFilePickerSuspend(payloadJson: String, callbackId: String) {
            val normalizedCallback = callbackId.trim()
            if (normalizedCallback.isEmpty()) {
                return
            }
            ComposeDslFilePickerHostRegistry.openPicker(
                payloadJson = payloadJson,
                onSuccess = { result ->
                    sendToolResult(normalizedCallback, result, false)
                },
                onError = { errorMessage ->
                    sendToolResult(
                        normalizedCallback,
                        buildJsExecutionErrorPayload(
                            errorMessage.trim().ifBlank { "compose file picker failed" }
                        ),
                        true
                    )
                }
            )
        }

        private fun buildRoutesJson(includeOnlyNative: Boolean): String {
            val routes = AppRouteDiscoveryGateway.listRoutes()
            val result = JSONArray()
            routes
                .asSequence()
                .filter { route ->
                    !includeOnlyNative || route.runtime == RouteRuntime.NATIVE
                }
                .sortedBy { it.routeId }
                .forEach { route ->
                    val item =
                        JSONObject()
                            .put("routeId", route.routeId)
                            .put("runtime", route.runtime.name.lowercase())
                            .put("title", route.title ?: route.routeId)
                            .put("ownerPackageName", route.ownerPackageName ?: JSONObject.NULL)
                            .put("toolPkgUiModuleId", route.toolPkgUiModuleId ?: JSONObject.NULL)
                    result.put(item)
                }
            return result.toString()
        }

        @JavascriptInterface
        fun registerToolPkgToolboxUiModule(specJson: String) {
            toolPkgRegistrationSession.appendToolboxUiModule(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgUiRoute(specJson: String) {
            toolPkgRegistrationSession.appendUiRoute(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgNavigationEntry(specJson: String) {
            toolPkgRegistrationSession.appendNavigationEntry(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgDesktopWidget(specJson: String) {
            toolPkgRegistrationSession.appendDesktopWidget(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgAppLifecycleHook(specJson: String) {
            toolPkgRegistrationSession.appendAppLifecycleHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgMessageProcessingPlugin(specJson: String) {
            toolPkgRegistrationSession.appendMessageProcessingPlugin(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgXmlRenderPlugin(specJson: String) {
            toolPkgRegistrationSession.appendXmlRenderPlugin(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgInputMenuTogglePlugin(specJson: String) {
            toolPkgRegistrationSession.appendInputMenuTogglePlugin(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgChatInputHook(specJson: String) {
            toolPkgRegistrationSession.appendChatInputHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgChatViewHook(specJson: String) {
            toolPkgRegistrationSession.appendChatViewHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgChatMessageHook(specJson: String) {
            toolPkgRegistrationSession.appendChatMessageHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgChatMessageMenuItem(specJson: String) {
            toolPkgRegistrationSession.appendChatMessageMenuItem(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgChatRuntimeHook(specJson: String) {
            toolPkgRegistrationSession.appendChatRuntimeHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgToolLifecycleHook(specJson: String) {
            toolPkgRegistrationSession.appendToolLifecycleHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgPromptInputHook(specJson: String) {
            toolPkgRegistrationSession.appendPromptInputHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgPromptHistoryHook(specJson: String) {
            toolPkgRegistrationSession.appendPromptHistoryHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgPromptEstimateHistoryHook(specJson: String) {
            toolPkgRegistrationSession.appendPromptEstimateHistoryHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgSystemPromptComposeHook(specJson: String) {
            toolPkgRegistrationSession.appendSystemPromptComposeHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgToolPromptComposeHook(specJson: String) {
            toolPkgRegistrationSession.appendToolPromptComposeHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgPromptFinalizeHook(specJson: String) {
            toolPkgRegistrationSession.appendPromptFinalizeHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgPromptEstimateFinalizeHook(specJson: String) {
            toolPkgRegistrationSession.appendPromptEstimateFinalizeHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgSummaryGenerateHook(specJson: String) {
            toolPkgRegistrationSession.appendSummaryGenerateHook(specJson)
        }

        @JavascriptInterface
        fun registerToolPkgAiProvider(specJson: String) {
            toolPkgRegistrationSession.appendAiProvider(specJson)
        }

        private fun bridgeClassLoader(): ClassLoader = getJavaBridgeClassLoader()

        private fun parseJsonObjectToMap(raw: String): Map<String, Any?> {
            return JsJavaBridgeDelegates.parsePlainJsonObjectToMap(raw)
        }

        private fun exposeJavaObject(target: Any, failureLabel: String): String {
            return try {
                val handle = UUID.randomUUID().toString()
                javaObjectRegistry[handle] = target
                JSONObject()
                    .put("success", true)
                    .put(
                        "data",
                        JSONObject()
                            .put("__javaHandle", handle)
                            .put("__javaClass", target.javaClass.name)
                    )
                    .toString()
            } catch (e: Exception) {
                AppLogger.e(TAG, "$failureLabel: ${e.message}", e)
                JSONObject()
                    .put("success", false)
                    .put("message", e.message ?: failureLabel.lowercase())
                    .toString()
            }
        }

        private fun launchSuspendJavaBridgeCall(
            callbackId: String,
            callId: String? = null,
            block: (coroutineContext: CoroutineContext, resultCallback: (String) -> Unit) -> Unit
        ) {
            val normalizedCallback = callbackId.trim()
            require(normalizedCallback.isNotEmpty()) { "Java suspend callback id is required" }
            check(!destroyed.get()) { "JsEngine already destroyed" }
            val session = if (callId == null) {
                null
            } else {
                val normalizedCall = callId.trim()
                require(normalizedCall.isNotEmpty()) { "Java suspend execution call id is required" }
                checkNotNull(resolveExecutionSession(normalizedCall)) { "JavaScript execution session has ended" }
            }
            val ownerJob = if (session == null) suspendBridgeRootJob else session.suspendBridgeJob
            ownerJob.ensureActive()
            val invocationJob = SupervisorJob(ownerJob)
            val invocationContext = invocationJob + Dispatchers.IO
            val callback = createSuspendJavaBridgeResultCallback(normalizedCallback, session, quickJs)
            val delivered = AtomicBoolean(false)
            val complete: (String) -> Unit = { resultJson ->
                if (delivered.compareAndSet(false, true)) {
                    try {
                        callback(resultJson)
                    } finally {
                        invocationJob.complete()
                    }
                }
            }
            Thread {
                try {
                    invocationContext.ensureActive()
                    block(invocationContext, complete)
                } catch (error: Exception) {
                    AppLogger.e(TAG, "Java suspend bridge call failed: ${error.message}", error)
                    complete(
                        JSONObject()
                            .put("success", false)
                            .put("message", error.message ?: error.javaClass.name)
                            .toString()
                    )
                }
            }.start()
        }

        private fun isSuspendJavaBridgeOwnerActive(session: ExecutionSession?): Boolean {
            if (!canScheduleQuickJsWork() || !suspendBridgeRootJob.isActive) return false
            return session == null ||
                (session.suspendBridgeJob.isActive && !session.future.isDone &&
                    resolveExecutionSession(session.callId) === session)
        }

        private fun createSuspendJavaBridgeResultCallback(
            callbackId: String,
            session: ExecutionSession?,
            expectedEngine: KiyoriQuickJsEngine?,
        ): (String) -> Unit {
            return { resultJson ->
                // A late native continuation must not initialize another JS runtime or deliver
                // its result into a different execution that now happens to use this engine.
                if (isSuspendJavaBridgeOwnerActive(session) && jsEnvironmentInitialized &&
                    quickJs === expectedEngine
                ) {
                    val engine = expectedEngine
                    if (engine != null) {
                        engineScope.launch {
                            if (!isSuspendJavaBridgeOwnerActive(session) || quickJs !== engine) {
                                return@launch
                            }
                            try {
                                engine.evaluate<Any?>(
                                    buildSuspendJavaBridgeCallbackScript(callbackId, resultJson),
                                    "quickjs/runtime/java-bridge-suspend-callback.js",
                                )
                            } catch (error: Exception) {
                                AppLogger.e(
                                    TAG,
                                    "Error delivering suspend bridge callback to JavaScript: ${error.message}",
                                    error,
                                )
                            }
                        }
                    }
                }
            }
        }

        private fun buildSuspendJavaBridgeCallbackScript(
            callbackId: String,
            resultJson: String
        ): String {
            val safeCallbackId = JSONObject.quote(callbackId.trim())
            val safeResultJson = JSONObject.quote(resultJson)
            return """
                (function() {
                    var root = typeof globalThis !== 'undefined'
                        ? globalThis
                        : (typeof window !== 'undefined' ? window : this);
                    var invoke =
                        root && typeof root.__operitJavaBridgeInvokeJsObject === 'function'
                            ? root.__operitJavaBridgeInvokeJsObject
                            : undefined;
                    if (typeof invoke !== 'function') {
                        throw new Error('Java bridge callback entry is unavailable');
                    }

                    var parsed;
                    try {
                        parsed = JSON.parse($safeResultJson);
                    } catch (error) {
                        return invoke($safeCallbackId, '', [
                            'failed to parse bridge response: ' + String(error && error.message ? error.message : error),
                            null
                        ]);
                    }

                    if (parsed && parsed.success === true) {
                        return invoke($safeCallbackId, '', [null, parsed.data]);
                    }

                    var message =
                        parsed && typeof parsed.message === 'string' && parsed.message.length > 0
                            ? parsed.message
                            : '';
                    return invoke($safeCallbackId, '', [message, null]);
                })();
            """.trimIndent()
        }

        @JavascriptInterface
        fun javaClassExists(className: String): Boolean {
            return JsJavaBridgeDelegates.classExists(
                className = className,
                bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaLoadDex(path: String, optionsJson: String): String {
            return externalJavaCodeLoader.loadDex(
                path = path,
                optionsJson = optionsJson,
                baseClassLoader = getJavaBridgeBaseClassLoader()
            )
        }

        @JavascriptInterface
        fun javaLoadJar(path: String, optionsJson: String): String {
            return externalJavaCodeLoader.loadJar(
                path = path,
                optionsJson = optionsJson,
                baseClassLoader = getJavaBridgeBaseClassLoader()
            )
        }

        @JavascriptInterface
        fun javaListLoadedCodePaths(): String {
            return externalJavaCodeLoader.listLoadedArtifacts()
        }

        @JavascriptInterface
        fun javaGetApplicationContext(): String {
            return exposeJavaObject(
                target = context.applicationContext,
                failureLabel = "Failed to expose application context"
            )
        }

        @JavascriptInterface
        fun javaGetCurrentActivity(): String {
            val activity = ActivityLifecycleManager.getCurrentActivity()
                ?: return JSONObject()
                    .put("success", false)
                    .put("message", "current activity is null")
                    .toString()
            return exposeJavaObject(
                target = activity,
                failureLabel = "Failed to expose current activity"
            )
        }

        @JavascriptInterface
        fun javaNewInstance(className: String, argsJson: String): String {
            return JsJavaBridgeDelegates.newInstance(
                    className = className,
                    argsJson = argsJson,
                    objectRegistry = javaObjectRegistry,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaCallStatic(className: String, methodName: String, argsJson: String): String {
            return JsJavaBridgeDelegates.callStatic(
                    className = className,
                    methodName = methodName,
                    argsJson = argsJson,
                    objectRegistry = javaObjectRegistry,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaCallInstance(instanceHandle: String, methodName: String, argsJson: String): String {
            return JsJavaBridgeDelegates.callInstance(
                    instanceHandle = instanceHandle,
                    methodName = methodName,
                    argsJson = argsJson,
                    objectRegistry = javaObjectRegistry,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaCallStaticSuspend(
                className: String,
                methodName: String,
                argsJson: String,
                callbackId: String
        ) {
            dispatchJavaStaticSuspend(null, className, methodName, argsJson, callbackId)
        }

        @JavascriptInterface
        fun javaCallStaticSuspendForCall(
            callId: String,
            className: String,
            methodName: String,
            argsJson: String,
            callbackId: String,
        ) {
            dispatchJavaStaticSuspend(callId, className, methodName, argsJson, callbackId)
        }

        private fun dispatchJavaStaticSuspend(
            callId: String?,
            className: String,
            methodName: String,
            argsJson: String,
            callbackId: String,
        ) {
            launchSuspendJavaBridgeCall(callbackId, callId) { coroutineContext, resultCallback ->
                JsJavaBridgeDelegates.callStaticSuspend(
                    className = className,
                    methodName = methodName,
                    argsJson = argsJson,
                    objectRegistry = javaObjectRegistry,
                    callback = resultCallback,
                    coroutineContext = coroutineContext,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
                )
            }
        }

        @JavascriptInterface
        fun javaCallInstanceSuspend(
                instanceHandle: String,
                methodName: String,
                argsJson: String,
                callbackId: String
        ) {
            dispatchJavaInstanceSuspend(null, instanceHandle, methodName, argsJson, callbackId)
        }

        @JavascriptInterface
        fun javaCallInstanceSuspendForCall(
            callId: String,
            instanceHandle: String,
            methodName: String,
            argsJson: String,
            callbackId: String,
        ) {
            dispatchJavaInstanceSuspend(callId, instanceHandle, methodName, argsJson, callbackId)
        }

        private fun dispatchJavaInstanceSuspend(
            callId: String?,
            instanceHandle: String,
            methodName: String,
            argsJson: String,
            callbackId: String,
        ) {
            launchSuspendJavaBridgeCall(callbackId, callId) { coroutineContext, resultCallback ->
                JsJavaBridgeDelegates.callInstanceSuspend(
                    instanceHandle = instanceHandle,
                    methodName = methodName,
                    argsJson = argsJson,
                    objectRegistry = javaObjectRegistry,
                    callback = resultCallback,
                    coroutineContext = coroutineContext,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
                )
            }
        }

        @JavascriptInterface
        fun javaGetStaticField(className: String, fieldName: String): String {
            return JsJavaBridgeDelegates.getStaticField(
                    className = className,
                    fieldName = fieldName,
                    objectRegistry = javaObjectRegistry,
                    bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaSetStaticField(className: String, fieldName: String, valueJson: String): String {
            return JsJavaBridgeDelegates.setStaticField(
                    className = className,
                    fieldName = fieldName,
                    valueJson = valueJson,
                    objectRegistry = javaObjectRegistry,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaGetInstanceField(instanceHandle: String, fieldName: String): String {
            return JsJavaBridgeDelegates.getInstanceField(
                    instanceHandle = instanceHandle,
                    fieldName = fieldName,
                    objectRegistry = javaObjectRegistry
            )
        }

        @JavascriptInterface
        fun javaHasInstanceMethod(instanceHandle: String, methodName: String): String {
            return JsJavaBridgeDelegates.hasInstanceMethod(
                    instanceHandle = instanceHandle,
                    methodName = methodName,
                    objectRegistry = javaObjectRegistry
            )
        }

        @JavascriptInterface
        fun javaSetInstanceField(instanceHandle: String, fieldName: String, valueJson: String): String {
            return JsJavaBridgeDelegates.setInstanceField(
                    instanceHandle = instanceHandle,
                    fieldName = fieldName,
                    valueJson = valueJson,
                    objectRegistry = javaObjectRegistry,
                    jsCallbackInvoker = jsBridgeCallbackInvoker,
                    bridgeClassLoader = bridgeClassLoader()
            )
        }

        @JavascriptInterface
        fun javaPollPendingJsCallback(): String {
            return pollPendingJsBridgeCallbackPayload().orEmpty()
        }

        @JavascriptInterface
        fun javaResolvePendingJsCallback(requestId: String, responseJson: String) {
            resolvePendingJsBridgeCallback(
                requestId = requestId,
                responseJson = responseJson
            )
        }

        @JavascriptInterface
        fun javaSleepMillis(durationText: String?) {
            val durationMs =
                durationText
                    ?.trim()
                    ?.toLongOrNull()
                    ?.coerceAtLeast(0L)
                    ?.coerceAtMost(50L)
                    ?: 0L
            if (durationMs <= 0L) {
                return
            }
            Thread.sleep(durationMs)
        }

        @JavascriptInterface
        fun __javaReleaseInstanceInternal(instanceHandle: String): String {
            return JsJavaBridgeDelegates.releaseInstance(
                    instanceHandle = instanceHandle,
                    objectRegistry = javaObjectRegistry
            )
        }

        @JavascriptInterface
        fun registerImageFromBase64(base64: String, mimeType: String): String {
            return try {
                val finalMime = if (mimeType.isNotBlank()) mimeType else "image/png"
                val id = ImagePoolManager.addImageFromBase64(base64, finalMime)
                if (id != "error") {
                    "<link type=\"image\" id=\"$id\"></link>"
                } else {
                    "[image registration failed]"
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "registerImageFromBase64 failed: ${e.message}", e)
                "[image registration failed: ${e.message}]"
            }
        }

        @JavascriptInterface
        fun registerImageFromPath(path: String): String {
            return try {
                val id = ImagePoolManager.addImage(path)
                if (id != "error") {
                    "<link type=\"image\" id=\"$id\"></link>"
                } else {
                    "[image registration failed]"
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "registerImageFromPath failed: ${e.message}", e)
                "[image registration failed: ${e.message}]"
            }
        }

        @JavascriptInterface
        fun image_processing(callbackId: String, operation: String, argsJson: String) {
            // 在工作线程启动前捕获代次，投递回 QuickJS 的闭包也必须验证同一个代次。
            val owner = bitmapRegistry.generation() ?: return
            JsNativeInterfaceDelegates.imageProcessing(
                    callbackId = callbackId,
                    operation = operation,
                    argsJson = argsJson,
                    binaryDataRegistry = binaryDataRegistry,
                    bitmapRegistry = bitmapRegistry,
                    owner = owner,
                    binaryHandlePrefix = BINARY_HANDLE_PREFIX
            ) { callback, result, isError ->
                sendToolResult(callback, result, isError) { bitmapRegistry.isCurrent(owner) }
            }
        }

        @JavascriptInterface
        fun crypto(algorithm: String, operation: String, argsJson: String): String {
            return JsNativeInterfaceDelegates.crypto(
                    algorithm = algorithm,
                    operation = operation,
                    argsJson = argsJson
            )
        }

        @JavascriptInterface
        fun sendCallIntermediateResult(callId: String, result: String) {
            try {
                val session = resolveExecutionSession(callId) ?: return
                session.executionListener?.onIntermediateResult(callId, result)
                if (session.dispatchIntermediateOnMain) {
                    ContextCompat.getMainExecutor(context).execute {
                        session.intermediateResultCallback?.invoke(result)
                    }
                    return
                }
                session.intermediateResultCallback?.invoke(result)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error processing call intermediate result: callId=$callId, reason=${e.message}", e)
            }
        }

        /** 同步工具调用 */
        @JavascriptInterface
        fun callTool(toolType: String, toolName: String, paramsJson: String): String {
            return JsNativeInterfaceDelegates.callToolSync(
                toolHandler = toolHandler,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
                binaryDataRegistry = binaryDataRegistry,
                binaryHandlePrefix = BINARY_HANDLE_PREFIX,
                binaryDataThreshold = BINARY_DATA_THRESHOLD
            )
        }

        /** 异步工具调用（新版本，使用Promise） */
        @JavascriptInterface
        fun callToolAsync(
                callbackId: String,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            callToolAsyncInternal(
                callbackId = callbackId,
                executionCallId = null,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
            )
        }

        @JavascriptInterface
        fun callToolAsyncForExecution(
                callbackId: String,
                executionCallId: String,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            callToolAsyncInternal(
                callbackId = callbackId,
                executionCallId = executionCallId,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
            )
        }

        private fun callToolAsyncInternal(
                callbackId: String,
                executionCallId: String?,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            val session = executionCallId?.let(::resolveExecutionSession)
            JsNativeInterfaceDelegates.callToolAsync(
                toolHandler = toolHandler,
                callbackId = callbackId,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
                binaryDataRegistry = binaryDataRegistry,
                binaryHandlePrefix = BINARY_HANDLE_PREFIX,
                binaryDataThreshold = BINARY_DATA_THRESHOLD,
                sendToolResult = { callback, result, isError ->
                    sendToolResult(callback, result, isError)
                },
                trustedParameters = trustedScriptProxyParameters(executionCallId),
                runtimeContext = session?.toolRuntimeContext,
                parentJob = session?.suspendBridgeJob,
            )
        }

        @JavascriptInterface
        fun callToolAsyncStreaming(
                callbackId: String,
                intermediateCallbackId: String,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            callToolAsyncStreamingInternal(
                callbackId = callbackId,
                intermediateCallbackId = intermediateCallbackId,
                executionCallId = null,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
            )
        }

        @JavascriptInterface
        fun callToolAsyncStreamingForExecution(
                callbackId: String,
                intermediateCallbackId: String,
                executionCallId: String,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            callToolAsyncStreamingInternal(
                callbackId = callbackId,
                intermediateCallbackId = intermediateCallbackId,
                executionCallId = executionCallId,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
            )
        }

        private fun callToolAsyncStreamingInternal(
                callbackId: String,
                intermediateCallbackId: String,
                executionCallId: String?,
                toolType: String,
                toolName: String,
                paramsJson: String
        ) {
            val session = executionCallId?.let(::resolveExecutionSession)
            JsNativeInterfaceDelegates.callToolAsyncStreaming(
                toolHandler = toolHandler,
                callbackId = callbackId,
                intermediateCallbackId = intermediateCallbackId,
                toolType = toolType,
                toolName = toolName,
                paramsJson = paramsJson,
                binaryDataRegistry = binaryDataRegistry,
                binaryHandlePrefix = BINARY_HANDLE_PREFIX,
                binaryDataThreshold = BINARY_DATA_THRESHOLD,
                sendToolResult = { callback, result, isError ->
                    sendToolResult(callback, result, isError)
                },
                sendIntermediateResult = { callback, result, isError ->
                    sendToolResult(callback, result, isError)
                },
                trustedParameters = trustedScriptProxyParameters(executionCallId),
                runtimeContext = session?.toolRuntimeContext,
                parentJob = session?.suspendBridgeJob,
            )
        }

        private fun trustedScriptProxyParameters(executionCallId: String?): Map<String, String> {
            val session = executionCallId?.let(::resolveExecutionSession) ?: return emptyMap()
            return KiyoriScriptNetworkCallIdentity.trustedParameters(
                packageName = session.packageName,
                eligible = session.scriptProxyEligible,
            )
        }

        /** 向JavaScript发送工具调用结果 */
        private fun sendToolResult(
            callbackId: String,
            result: String,
            isError: Boolean,
            canDeliver: () -> Boolean = { true },
        ) {
            if (!canScheduleQuickJsWork() || !canDeliver()) {
                return
            }
            try {
                ensureQuickJs()
                val jsCode =
                    JsNativeInterfaceDelegates.buildToolResultCallbackScript(
                        callbackId = callbackId,
                        result = result,
                        isError = isError
                    )
                launchQuickJsEvaluation(
                    script = jsCode,
                    canDeliver = canDeliver,
                    onError = { e ->
                        AppLogger.e(TAG, "Error sending tool result to JavaScript: ${e.message}", e)
                    }
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error sending tool result to JavaScript: ${e.message}", e)
            }
        }

        /** ToolPkg.ipc uses a JSON string envelope, so its callback must receive a string. */
        private fun sendToolPkgIpcResult(callbackId: String, result: String, isError: Boolean) {
            if (!canScheduleQuickJsWork()) {
                return
            }
            try {
                ensureQuickJs()
                val jsCode =
                    JsNativeInterfaceDelegates.buildStringResultCallbackScript(
                        callbackId = callbackId,
                        result = result,
                        isError = isError
                    )
                launchQuickJsEvaluation(
                    script = jsCode,
                    onError = { e ->
                        AppLogger.e(TAG, "Error sending ToolPkg.ipc result to JavaScript: ${e.message}", e)
                    }
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error sending ToolPkg.ipc result to JavaScript: ${e.message}", e)
            }
        }

        /** ToolPkg.ui.floatingWindows 复用 ipc 的 JSON 信封与字符串回调脚本模式。 */
        private fun sendToolPkgFloatingWindowResult(callbackId: String, result: String, isError: Boolean) {
            if (!canScheduleQuickJsWork()) {
                return
            }
            try {
                ensureQuickJs()
                val jsCode =
                    JsNativeInterfaceDelegates.buildStringResultCallbackScript(
                        callbackId = callbackId,
                        result = result,
                        isError = isError
                    )
                launchQuickJsEvaluation(
                    script = jsCode,
                    onError = { e ->
                        AppLogger.e(TAG, "Error sending floating window result to JavaScript: ${e.message}", e)
                    }
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error sending floating window result to JavaScript: ${e.message}", e)
            }
        }

        @JavascriptInterface
        fun setCallResult(callId: String, result: String) {
            try {
                val session = resolveExecutionSession(callId)
                if (session == null) {
                    AppLogger.e(TAG, "Result callback is null when trying to complete: callId=$callId")
                    return
                }
                if (session.future.isDone) {
                    AppLogger.w(TAG, "Result callback is already completed when trying to set result: callId=$callId")
                    return
                }
                val completedResult =
                    when {
                        ownsOpenAIWebSearchBridge ->
                            OpenAIHostedWebSearchToolResultMarkupCodec.encodeSerializedJson(result)
                        ownsDeepSeekWebSearchBridge ->
                            DeepSeekWebSearchToolResultMarkupCodec.encodeSerializedJson(result)
                        else -> result
                    }
                session.executionListener?.onCompleted(callId, completedResult)
                completeCallFuture(
                    session = session,
                    value = completedResult,
                    failureMessage = "Error completing result callback"
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error setting result: callId=$callId, reason=${e.message}", e)
                resolveExecutionSession(callId)?.future?.completeExceptionally(e)
            }
        }

        @JavascriptInterface
        fun setCallError(callId: String, error: String) {
            try {
                val session = resolveExecutionSession(callId)
                AppLogger.d(
                    TAG,
                    "Bridge error from JavaScript: callId=$callId, length=${error.length}, callback=${session != null}, isDone=${session?.future?.isDone}"
                )
                if (session == null) {
                    AppLogger.e(TAG, "Result callback is null when trying to complete with error: callId=$callId")
                    return
                }
                if (session.future.isDone) {
                    AppLogger.w(TAG, "Result callback is already completed when trying to set error: callId=$callId")
                    return
                }

                val decision =
                    JsToolPkgTerminalErrorPolicy.decide(
                        rawError = error,
                        diagnostic = session.pendingErrorDiagnostic.getAndSet(null),
                    )
                val terminalLog = withToolPkgPluginTag(session, decision.format())
                when (decision.severity) {
                    JsToolPkgTerminalErrorSeverity.WARNING ->
                        AppLogger.w(TOOLPKG_TAG, terminalLog)

                    JsToolPkgTerminalErrorSeverity.ERROR ->
                        AppLogger.e(TOOLPKG_TAG, terminalLog)
                }
                session.executionListener?.onFailed(callId, decision.format())

                completeCallFuture(
                    session = session,
                    value = error,
                    failureMessage = "Error completing error callback"
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error setting error result: callId=$callId, reason=${e.message}", e)
                resolveExecutionSession(callId)?.future?.completeExceptionally(e)
            }
        }

        private fun completeCallFuture(
            session: ExecutionSession,
            value: String,
            failureMessage: String
        ) {
            try {
                if (!session.future.isDone) {
                    removeExecutionSession(session.callId)
                    session.future.complete(value)
                } else {
                    AppLogger.w(TAG, "Callback became complete between check and execution: callId=${session.callId}")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "$failureMessage: ${e.message}", e)
                if (!session.future.isDone) {
                    session.future.completeExceptionally(e)
                }
            }
        }

        private fun extractErrorLogMessage(error: String): String {
            return try {
                if (error.startsWith("{") && error.endsWith("}")) {
                    val errorJson = JSONObject(error)
                    if (errorJson.has("formatted")) {
                        return errorJson.getString("formatted")
                    }
                    if (errorJson.has("message")) {
                        return errorJson.getString("message")
                    }
                }
                error
            } catch (e: Exception) {
                error
            }
        }

        @JavascriptInterface
        fun logInfo(message: String) {
            AppLogger.i(TOOLPKG_TAG, withToolPkgPluginTag(message))
        }

        @JavascriptInterface
        fun logInfoForCall(callId: String, message: String) {
            val session = resolveExecutionSession(callId)
            session?.executionListener?.onCallLog(callId, "info", message)
            AppLogger.i(TOOLPKG_TAG, withToolPkgPluginTag(session, message))
        }

        @JavascriptInterface
        fun logWarnForCall(callId: String, message: String) {
            val session = resolveExecutionSession(callId)
            session?.executionListener?.onCallLog(callId, "warn", message)
            AppLogger.w(TOOLPKG_TAG, withToolPkgPluginTag(session, message))
        }

        @JavascriptInterface
        fun logError(message: String) {
            AppLogger.e(TOOLPKG_TAG, withToolPkgPluginTag(message))
        }

        @JavascriptInterface
        fun logErrorForCall(callId: String, message: String) {
            val session = resolveExecutionSession(callId)
            session?.executionListener?.onCallLog(callId, "error", message)
            AppLogger.e(TOOLPKG_TAG, withToolPkgPluginTag(session, message))
        }

        @JavascriptInterface
        fun logDebug(message: String, data: String) {
        }

        @JavascriptInterface
        fun reportError(
                errorType: String,
                errorMessage: String,
                errorLine: Int,
                errorStack: String
        ) {
            val diagnostic =
                JsToolPkgTerminalErrorPolicy.captureDiagnostic(
                    errorType = errorType,
                    errorLine = errorLine,
                    errorStack = errorStack,
                )
            AppLogger.e(
                    TOOLPKG_TAG,
                    withToolPkgPluginTag(
                        "JS diagnostic without execution owner: ${diagnostic.format()} " +
                            "message_chars=${errorMessage.length}"
                    )
            )
        }

        @JavascriptInterface
        fun reportErrorForCall(
                callId: String,
                errorType: String,
                errorMessage: String,
                errorLine: Int,
                errorStack: String
        ) {
            val session = resolveExecutionSession(callId)
            if (session != null) {
                val diagnostic =
                    JsToolPkgTerminalErrorPolicy.captureDiagnostic(
                        errorType = errorType,
                        errorLine = errorLine,
                        errorStack = errorStack,
                    )
                session.pendingErrorDiagnostic.set(diagnostic)
                session.executionListener?.onCallLog(
                    callId,
                    "debug",
                    "JS diagnostic captured: ${diagnostic.format()} " +
                        "message_chars=${errorMessage.length}",
                )
            }
        }
    }

    /** 销毁引擎资源 */
    fun destroy() {
        if (!destroyed.compareAndSet(false, true)) {
            return
        }
        bitmapRegistry.reset(destroy = true)
        suspendBridgeRootJob.cancel(CancellationException("JavaScript engine destroyed"))
        val engine =
            synchronized(quickJsInitLock) {
                quickJs.also {
                    quickJs = null
                    jsEnvironmentInitialized = false
                }
            }

        // The close task uses the same executor as script calls. Interrupt native execution
        // before waiting for that executor so synchronous package code cannot pin its threads.
        if (engine != null) {
            try {
                engine.interrupt()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error interrupting QuickJS during destruction: ${e.message}", e)
            }
        }

        try {
            // 确保任何挂起的回调被完成
            drainExecutionSessions("Engine destroyed")
            clearPendingJsBridgeCallbacks("java bridge callback canceled: Engine destroyed")
            initializedOpenAIWebSearchBridge()
                ?.close("OpenAI Web Search bridge closed: Engine destroyed")
            initializedDeepSeekWebSearchBridge()
                ?.close("DeepSeek Search bridge closed: Engine destroyed")
            initializedBilibiliBridge()
                ?.close("Bilibili bridge closed: Engine destroyed")
            toolCallInterface.detachJavaBridgeLifecycle()

            // 清理二进制数据注册表
            binaryDataRegistry.clear()
            javaObjectRegistry.clear()

        } catch (e: Exception) {
            AppLogger.e(TAG, "Error during JsEngine destruction: ${e.message}", e)
        } finally {
            try {
                if (engine != null) {
                    runOnQuickJsThreadBlocking(allowWhenDestroyed = true) {
                        engine.close()
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error closing QuickJS: ${e.message}", e)
            } finally {
                quickJsThread = null
                try {
                    quickJsDispatcher.close()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error closing QuickJS dispatcher: ${e.message}", e)
                } finally {
                    try {
                        quickJsExecutor.shutdownNow()
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error shutting down QuickJS executor: ${e.message}", e)
                    }
                }
            }
        }
    }

}
