package com.kiyori.embedding

import android.content.Context
import android.webkit.WebView
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.browser.KiyoriBrowserNavigationPolicy
import com.kiyori.platform.protocol.KiyoriRequestSequence
import com.kiyori.runtime.browser.browser.buildPageRegistry
import com.kiyori.runtime.browser.browser.navigateSessionOnMain
import com.kiyori.runtime.browser.browser.sessionById
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 仅引用现有网页；桥关闭不销毁、切换或停止用户 WebView。所有访问与提交均在主线程。 */
internal class KiyoriBrowserChannel(context: Context, messenger: BinaryMessenger) : AutoCloseable {
    private val application = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val channel = MethodChannel(messenger, "kiyori/browser/v1")
    private val bindings = mutableMapOf<String, Binding>()
    private var closed = false

    private class Binding(val generation: String) {
        val sequence = KiyoriRequestSequence()
        val resources = mutableMapOf<String, Resource>()
        val pending = mutableMapOf<String, Pending>()
    }
    private class Resource(val owner: StandardBrowserSessionTools,
        val session: StandardBrowserSessionTools.WebSession, val view: WebView)
    private class Pending(val resourceId: String, val result: MethodChannel.Result) {
        lateinit var job: Job
        var replied = false
        fun fail(code: String) {
            if (replied) return
            replied = true
            result.error(code, "Browser operation could not be completed", null)
        }
    }

    init { channel.setMethodCallHandler(::handle) }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        if (closed) { result.error("bridge_closed", "Browser bridge is closed", null); return }
        val extras = when (call.method) {
            "openBinding" -> emptySet()
            "closeBinding" -> setOf("bindingGeneration")
            "listSessions" -> setOf("bindingGeneration", "requestId")
            "attachSession" -> setOf("bindingGeneration", "requestId", "sessionId")
            "observe", "release" -> setOf("bindingGeneration", "requestId", "resourceId")
            "navigate" -> setOf("bindingGeneration", "requestId", "resourceId", "documentToken", "navigationGeneration", "url")
            else -> { result.notImplemented(); return }
        }
        val fields = call.arguments as? Map<*, *>
        if (fields?.get("protocolVersion") != 1 || fields.keys != extras + "protocolVersion") {
            result.error("protocol_mismatch", "Browser requires protocol 1 and exact fields", null); return
        }
        if (call.method == "openBinding") {
            if (bindings.size >= 8) { result.error("resource_limit", "Too many browser bindings", null); return }
            val binding = Binding(UUID.randomUUID().toString())
            bindings[binding.generation] = binding
            result.success(base(binding)); return
        }
        val binding = bindings[fields["bindingGeneration"] as? String]
        if (binding == null) { result.error("stale_binding", "Browser binding is closed", null); return }
        if (call.method == "closeBinding") {
            bindings.remove(binding.generation)
            binding.resources.clear()
            binding.pending.values.toList().forEach { it.fail("binding_closed"); it.job.cancel() }
            result.success(null); return
        }
        val request = fields["requestId"] as? String
        if (request == null || !binding.sequence.accept(request)) {
            result.error("invalid_request", "Browser request is invalid or already used", null); return
        }
        if (call.method == "listSessions") {
            val owner = StandardBrowserSessionTools.existingInstance
            if (owner == null) { result.error("unavailable", "Existing browser owner is not attached", null); return }
            val ids = owner.buildPageRegistry().orderedSessionIds
            if (ids.size > 256) { result.error("resource_limit", "Browser session projection limit exceeded", null); return }
            result.success(response(binding, request, mapOf("sessions" to ids.mapNotNull { id ->
                owner.sessionById(id)?.let { mapOf("sessionId" to it.id, "profile" to it.profile.name) }
            }))); return
        }
        if (call.method == "attachSession") {
            if (binding.resources.size >= 16) { result.error("resource_limit", "Release unused browser references", null); return }
            val owner = StandardBrowserSessionTools.existingInstance
            val id = fields["sessionId"] as? String
            val session = id?.let { owner?.sessionById(it) }
            if (owner == null || session == null) { result.error("stale_session", "Existing browser session is gone", null); return }
            val resourceId = UUID.randomUUID().toString()
            binding.resources[resourceId] = Resource(owner, session, session.webView)
            result.success(response(binding, request, mapOf("resourceId" to resourceId,
                "sessionId" to session.id, "profile" to session.profile.name))); return
        }
        val resourceId = fields["resourceId"] as? String
        val resource = binding.resources[resourceId]
        if (resourceId == null || resource == null) { result.error("stale_resource", "Browser reference is released", null); return }
        if (call.method == "release") {
            binding.resources.remove(resourceId)
            binding.pending.values.filter { it.resourceId == resourceId }.forEach { it.fail("resource_released"); it.job.cancel() }
            result.success(response(binding, request, emptyMap())); return
        }
        if (!live(resource)) { result.error("stale_resource", "Browser session was replaced or closed", null); return }
        if (call.method == "observe") {
            val session = resource.session
            if (session.currentUrl.length > 32768 || session.pageTitle.length > 8192) {
                result.error("resource_limit", "Browser observation exceeds protocol limits", null); return
            }
            result.success(response(binding, request, mapOf("resourceId" to resourceId,
                "documentToken" to session.credentialDocumentToken,
                "navigationGeneration" to session.networkReadyNavigationGeneration,
                "url" to session.currentUrl, "title" to session.pageTitle, "loading" to session.isLoading,
                "pageLoaded" to session.pageLoaded, "hasSslError" to session.hasSslError))); return
        }
        val token = fields["documentToken"] as? String
        val generation = when (val raw = fields["navigationGeneration"]) { is Long -> raw; is Int -> raw.toLong(); else -> null }
        val url = fields["url"] as? String
        if (url == null || !KiyoriBrowserNavigationPolicy.accepts(url) || token == null || generation == null) {
            result.error("invalid_navigation", "Expected observed document and an explicit HTTP(S) or blank URL", null); return
        }
        fun sameDocument() = KiyoriBrowserNavigationPolicy.sameDocument(token, generation,
            resource.session.credentialDocumentToken, resource.session.networkReadyNavigationGeneration)
        if (!sameDocument()) { result.error("stale_document", "Observe the current browser document again", null); return }
        // 同一引用一次只批准一个导航；批准期间仍允许 release/close，不抢占原人工导航。
        if (binding.pending.size >= 4 || binding.pending.values.any { it.resourceId == resourceId }) {
            result.error("resource_limit", "Browser navigation approval already pending", null); return
        }
        val pending = Pending(resourceId, result)
        binding.pending[request] = pending
        pending.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val tool = AITool("browser_navigate", listOf(ToolParameter("url", url), ToolParameter("session_id", resource.session.id)))
                if (!ToolPermissionSystem.getInstance(application).checkToolPermission(tool)) {
                    pending.fail("permission_denied"); return@launch
                }
                if (bindings[binding.generation] !== binding || binding.resources[resourceId] !== resource || !live(resource)) {
                    pending.fail("stale_resource"); return@launch
                }
                if (!sameDocument()) { pending.fail("stale_document"); return@launch }
                resource.owner.navigateSessionOnMain(resource.session, url)
                // 原 owner 可能等待代理启动；受理并不证明新文档、网络响应或页面就绪。
                pending.replied = true
                result.success(response(binding, request, mapOf("resourceId" to resourceId, "accepted" to true)))
            } catch (cancelled: CancellationException) {
                pending.fail("operation_cancelled"); throw cancelled
            } catch (_: Exception) { pending.fail("navigation_failed")
            } finally { binding.pending.remove(request) }
        }
        pending.job.start()
    }

    private fun live(resource: Resource) = StandardBrowserSessionTools.existingInstance === resource.owner &&
        resource.owner.sessionById(resource.session.id) === resource.session && resource.session.webView === resource.view
    private fun base(binding: Binding) = mapOf<String, Any>("protocolVersion" to 1, "bindingGeneration" to binding.generation)
    private fun response(binding: Binding, request: String, fields: Map<String, Any>) = base(binding) + mapOf("requestId" to request) + fields

    override fun close() {
        if (closed) return
        closed = true
        channel.setMethodCallHandler(null)
        bindings.values.forEach { binding ->
            binding.resources.clear()
            binding.pending.values.toList().forEach { it.fail("bridge_closed"); it.job.cancel() }
        }
        bindings.clear()
        scope.cancel()
    }
}
