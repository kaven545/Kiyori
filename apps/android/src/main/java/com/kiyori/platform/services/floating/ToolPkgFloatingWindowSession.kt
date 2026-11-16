package com.kiyori.platform.services.floating

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.kiyori.ui.common.composedsl.LocalComposeDslScrollStateStore
import com.kiyori.ui.common.composedsl.rememberComposeDslScrollStateStore
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.kiyori.runtime.tools.javascript.JsEngine
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.extensions.toolpkg.ToolPkgComposeDslParser
import com.kiyori.runtime.extensions.toolpkg.ToolPkgComposeDslRenderResult
import com.kiyori.runtime.extensions.toolpkg.floating.ToolPkgFloatingWindowOptions
import com.kiyori.runtime.extensions.toolpkg.floating.ToolPkgFloatingWindowSurface
import com.kiyori.ui.common.composedsl.RenderToolPkgComposeDslNode
import com.kiyori.platform.logging.KiyoriLogger
import org.json.JSONObject

/**
 * 插件悬浮窗的渲染会话：解析插件注册的 UiRoute，持有专用 JS 引擎租约，
 * 首次渲染建立 compose_dsl 会话，后续 state 更新走 rerenderComposeDslTree，
 * 动作分发走 dispatchComposeDslActionAsync。
 *
 * 渲染链对齐 ToolPkgDesktopWidgetDslRenderer（脚本/state 经 runtimeOptions 注入）
 * 与 XmlRenderPluginRegistry（引擎租约 + 节点渲染复用）。
 */
class ToolPkgFloatingWindowSession private constructor(
    private val context: android.content.Context,
    private val owner: String,
    override val id: String,
    private val route: PackageManager.ToolPkgUiRoute,
    initialOptions: ToolPkgFloatingWindowOptions,
    private val initialState: JSONObject,
    onGeometryChanged: (x: Int, y: Int) -> Unit,
) : ToolPkgFloatingWindowSurface {

    private val packageManager =
        PackageManager.getInstance(
            context,
            com.kiyori.runtime.tools.AIToolHandler.getInstance(context)
        )

    val executionContextKey = "toolpkg_floating:$owner:$id"

    private val jsEngine: JsEngine = packageManager.getToolPkgExecutionEngine(
        contextKey = executionContextKey,
        containerPackageName = route.containerPackageName
    )

    private val screenPath: String =
        packageManager.getToolPkgComposeDslScreenPath(
            containerPackageName = route.containerPackageName,
            uiModuleId = route.uiModuleId
        ).orEmpty()

    // 首渲染先于 addView；脚本失败时只需归还租约，不会留下未登记的系统窗口。
    private var renderResult by mutableStateOf<ToolPkgComposeDslRenderResult?>(renderInitial())
    private var errorMessage by mutableStateOf<String?>(null)
    private var hasDispatchedInitialOnLoad by mutableStateOf(false)

    private val host: ToolPkgFloatingWindowHost = try { ToolPkgFloatingWindowHost(
        context = context,
        id = id,
        initialOptions = initialOptions,
        content = ::Content,
        onGeometryChanged = onGeometryChanged,
    ) } catch (error: Exception) {
        releaseEngine()
        throw error
    }

    private fun renderInitial(): ToolPkgComposeDslRenderResult {
        return try {
            val raw = jsEngine.executeComposeDslScript(
                script = packageManager.getToolPkgComposeDslScript(
                    containerPackageName = route.containerPackageName,
                    uiModuleId = route.uiModuleId
                ) ?: throw IllegalStateException(
                    "Floating window render script not found: ${route.uiModuleId}"
                ),
                runtimeOptions = buildRuntimeOptions(initialState)
            )
            val parsed = ToolPkgComposeDslParser.parseRenderResult(raw)
            if (parsed == null) {
                throw IllegalStateException(
                    "Floating window route failed to render: " +
                        raw?.toString()?.trim().orEmpty().ifBlank { "invalid render result" }
                )
            }
            parsed
        } catch (error: Exception) {
            releaseEngine()
            if (error is IllegalStateException || error is IllegalArgumentException) throw error
            throw IllegalStateException("Floating window route failed to render: ${error.message}", error)
        }
    }

    companion object {
        private const val TAG = "ToolPkgFloatSession"

        /**
         * 打开一个渲染会话：route 必须是 owner 已注册的 UiRoute（routeId 大小写不敏感，
         * 对齐桌面小组件匹配规则）；任何一步失败都会释放引擎租约并抛错。
         */
        fun open(
            context: android.content.Context,
            owner: String,
            id: String,
            routeId: String,
            options: ToolPkgFloatingWindowOptions,
            state: JSONObject,
            onGeometryChanged: (x: Int, y: Int) -> Unit,
        ): ToolPkgFloatingWindowSession {
            val packageManager = PackageManager.getInstance(
                context,
                com.kiyori.runtime.tools.AIToolHandler.getInstance(context)
            )
            val route = packageManager
                .getToolPkgUiRoutes(resolveContext = context)
                .firstOrNull { candidate ->
                    candidate.containerPackageName.equals(owner, ignoreCase = true) &&
                        candidate.routeId.equals(routeId, ignoreCase = true)
                }
                ?: throw IllegalArgumentException(
                    "Floating window route not registered by this plugin: $routeId"
                )
            return ToolPkgFloatingWindowSession(
                context = context,
                owner = owner,
                id = id,
                route = route,
                initialOptions = options,
                initialState = state,
                onGeometryChanged = onGeometryChanged,
            )
        }
    }

    @Composable
    fun Content(revision: Int, windowOptions: ToolPkgFloatingWindowOptions) {
        val scrollStore = rememberComposeDslScrollStateStore(executionContextKey)
        CompositionLocalProvider(LocalComposeDslScrollStateStore provides scrollStore) {
            WindowContent()
        }
    }

    @Composable
    private fun WindowContent() {
        val rootNode = renderResult?.tree
        val rootOnLoadActionId = remember(rootNode) {
            rootNode?.let { ToolPkgComposeDslParser.extractActionId(it.props["onLoad"]) }
        }
        LaunchedEffect(rootNode, rootOnLoadActionId, hasDispatchedInitialOnLoad) {
            if (rootNode == null || rootOnLoadActionId.isNullOrBlank() || hasDispatchedInitialOnLoad) {
                return@LaunchedEffect
            }
            hasDispatchedInitialOnLoad = true
            dispatchAction(rootOnLoadActionId, null)
        }
        when {
            errorMessage != null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            rootNode == null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            else -> RenderToolPkgComposeDslNode(
                node = rootNode,
                modifier = Modifier.fillMaxSize(),
                onAction = { actionId, payload -> dispatchAction(actionId, payload) },
                onTextInputAction = { actionId, text -> dispatchAction(actionId, text) },
            )
        }
    }

    override fun applyOptions(options: ToolPkgFloatingWindowOptions) = host.applyOptions(options)

    override fun show() = host.show()

    override fun hide() = host.hide()

    override fun close() {
        host.close()
        releaseEngine()
    }

    /** 以浅合并后的完整 state 重渲染（renderResult 变更自动触发重组）。 */
    override fun updateState(state: JSONObject) {
        val raw = try {
            jsEngine.rerenderComposeDslTree(
                runtimeOptions = buildRuntimeOptions(state)
            )
        } catch (error: Exception) {
            KiyoriLogger.e(TAG, "Floating window $id rerender failed", error)
            errorMessage = "compose_dsl rerender error: ${error.message}"
            throw IllegalStateException(
                "Floating window $id state update failed: ${error.message}", error
            )
        }
        val parsed = ToolPkgComposeDslParser.parseRenderResult(raw)
        if (parsed == null) {
            errorMessage = "compose_dsl rerender error: invalid render result"
            throw IllegalStateException(
                "Floating window state update returned an invalid render result"
            )
        }
        errorMessage = null
        renderResult = parsed
    }

    override fun isAlive(): Boolean = host.isAlive()

    private fun dispatchAction(actionId: String, payload: Any?) {
        val normalizedActionId = actionId.trim()
        if (normalizedActionId.isBlank()) {
            return
        }
        jsEngine.dispatchComposeDslActionAsync(
            actionId = normalizedActionId,
            payload = payload,
            runtimeOptions = buildRuntimeOptions(currentState()),
            onIntermediateResult = { intermediate ->
                ToolPkgComposeDslParser.parseRenderResult(intermediate)?.let { parsed ->
                    renderResult = parsed
                    errorMessage = null
                }
            },
            onFinalResult = { final ->
                ToolPkgComposeDslParser.parseRenderResult(final)?.let { parsed ->
                    renderResult = parsed
                    errorMessage = null
                }
            },
            onComplete = {},
            onError = { error ->
                errorMessage = "compose_dsl runtime error: $error"
                KiyoriLogger.e(TAG, "Floating window $id action failed: $error")
            },
        )
    }

    private fun currentState(): JSONObject {
        return renderResult?.state?.let(::mapToJsonObject) ?: JSONObject()
    }

    private fun buildRuntimeOptions(state: JSONObject): Map<String, Any?> {
        return mapOf(
            "packageName" to route.containerPackageName,
            "containerPackageName" to route.containerPackageName,
            "toolPkgId" to route.toolPkgId,
            "__operit_ui_package_name" to route.containerPackageName,
            "__operit_ui_toolpkg_id" to route.toolPkgId,
            "uiModuleId" to route.uiModuleId,
            "__operit_ui_module_id" to route.uiModuleId,
            "__operit_toolpkg_runtime_kind" to "ui",
            "executionContextKey" to executionContextKey,
            "__operit_execution_context_key" to executionContextKey,
            "__operit_compose_execution_context_key" to executionContextKey,
            "__operit_script_screen" to screenPath,
            "moduleSpec" to route.moduleSpec,
            "state" to jsonObjectToMap(state),
            "memo" to emptyMap<String, Any?>(),
        )
    }

    private fun releaseEngine() {
        packageManager.releaseToolPkgExecutionEngine(executionContextKey, jsEngine)
    }

    private fun jsonObjectToMap(json: JSONObject): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>()
        for (key in json.keys()) {
            map[key] = json.opt(key)
        }
        return map
    }

    private fun mapToJsonObject(map: Map<String, Any?>): JSONObject {
        val json = JSONObject()
        for ((key, value) in map) {
            json.put(key, value ?: JSONObject.NULL)
        }
        return json
    }
}
