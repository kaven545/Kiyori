package com.kiyori.embedding

import android.content.Context
import android.util.Log
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.terminal.KiyoriTerminalRequestSequence
import com.kiyori.runtime.tools.builtin.standard.NativeTerminalCommandBackend
import com.kiyori.runtime.tools.builtin.standard.TerminalCommandRunner
import com.kiyori.runtime.tools.system.Terminal
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.UUID
import java.util.concurrent.Semaphore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 真实逻辑终端会话的授权命令适配；不创建/切换/关闭 session，不复制 PTY owner。 */
internal class KiyoriTerminalChannel(context: Context, messenger: BinaryMessenger) : AutoCloseable {
    // 现有 capture 每操作最多 4 Mi UTF-16 字符，跨 channel 还会复制 UTF-8 字节。
    // 新桥全局最多四条真实执行，取消但未退出的操作仍持有名额，避免绑定重建放大内存。
    companion object { private val executionCapacity = Semaphore(4) }
    private class Resource(val owner: Terminal, val sessionId: String)
    private class Binding(val generation: String) {
        val sequence = KiyoriTerminalRequestSequence()
        val resources = LinkedHashMap<String, Resource>()
        val operations = LinkedHashMap<String, Operation>()
    }
    private class Operation(val id: String, val resourceId: String, val result: MethodChannel.Result) {
        lateinit var job: Job
        var replied = false
        var startedRunner = false
        var completed = false
        var cancellationSettled = false
        val cleanupConfirmed get() = !startedRunner || completed || cancellationSettled
    }
    private class Control(val result: MethodChannel.Result) {
        lateinit var job: Job
        var replied = false
    }
    private val application = context.applicationContext
    private val channel = MethodChannel(messenger, "kiyori/terminal/v1")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bindings = LinkedHashMap<String, Binding>()
    private val controls = LinkedHashSet<Control>()
    private var closed = false
    init { channel.setMethodCallHandler(::handle) }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        if (closed) { result.error("bridge_closed", "Terminal bridge is closed", null); return }
        val extra = when (call.method) {
            "openBinding" -> emptySet()
            "closeBinding" -> setOf("bindingGeneration")
            "listSessions" -> setOf("bindingGeneration", "requestId")
            "attachSession" -> setOf("bindingGeneration", "requestId", "sessionId")
            "executeCommand" -> setOf("bindingGeneration", "requestId", "resourceId", "command", "timeoutMs")
            "cancelCommand" -> setOf("bindingGeneration", "requestId", "operationId")
            "release" -> setOf("bindingGeneration", "requestId", "resourceId")
            else -> { result.notImplemented(); return }
        }
        val fields = call.arguments as? Map<*, *>
        if (fields?.get("protocolVersion") != 1 || fields.keys != extra + "protocolVersion") {
            result.error("protocol_mismatch", "Terminal requires protocol 1 and exact fields", null); return
        }
        if (call.method == "openBinding") {
            if (bindings.size >= 8) { result.error("resource_limit", "Too many terminal bindings", null); return }
            val binding = Binding(UUID.randomUUID().toString())
            bindings[binding.generation] = binding
            result.success(base(binding)); return
        }
        val binding = bindings[fields["bindingGeneration"] as? String]
        if (binding == null) { result.error("stale_binding", "Terminal binding is closed", null); return }
        if (call.method == "closeBinding") {
            bindings.remove(binding.generation)
            binding.resources.clear()
            val pending = binding.operations.values.toList()
            pending.forEach { stop(it, "binding_closed") }
            control(result) {
                pending.forEach { it.job.join() }
                if (pending.all { it.cleanupConfirmed }) null else throw CleanupUnconfirmed()
            }
            return
        }
        val requestId = fields["requestId"] as? String
        if (requestId == null || !binding.sequence.accept(requestId)) {
            result.error("invalid_request", "Terminal request identity is invalid or already used", null); return
        }
        when (call.method) {
            "listSessions" -> {
                // TerminalManager 构造会自动初始化默认会话；桥不能为了列举调用 getInstance。
                val owner = Terminal.existingInstance
                if (owner == null) { result.error("unavailable", "Existing terminal command owner is not attached", null); return }
                result.success(response(binding, requestId, mapOf("sessions" to owner.terminalState.value.sessions.map {
                    mapOf("sessionId" to it.id, "displayName" to it.title, "kind" to it.terminalType.name)
                })))
            }
            "attachSession" -> {
                if (binding.resources.size >= 16) { result.error("resource_limit", "Release unused terminal references", null); return }
                val owner = Terminal.existingInstance
                val id = fields["sessionId"] as? String
                val session = owner?.terminalState?.value?.sessions?.find { it.id == id }
                if (owner == null || session == null) { result.error("stale_session", "Terminal command owner or session is not attached", null); return }
                val resourceId = UUID.randomUUID().toString()
                binding.resources[resourceId] = Resource(owner, session.id)
                result.success(response(binding, requestId, mapOf("resourceId" to resourceId,
                    "sessionId" to session.id, "displayName" to session.title, "kind" to session.terminalType.name)))
            }
            "executeCommand" -> execute(binding, requestId, fields, result)
            "cancelCommand" -> {
                val operation = binding.operations[fields["operationId"] as? String]
                if (operation == null) { result.error("stale_operation", "Terminal operation is no longer active", null); return }
                stop(operation, "operation_cancelled")
                control(result) {
                    operation.job.join()
                    if (!operation.cleanupConfirmed) throw CleanupUnconfirmed()
                    response(binding, requestId, mapOf("operationId" to operation.id, "settled" to true))
                }
            }
            "release" -> {
                val resourceId = fields["resourceId"] as? String
                if (binding.resources.remove(resourceId) == null) {
                    result.error("stale_resource", "Terminal reference is released or belongs to another binding", null); return
                }
                val pending = binding.operations.values.filter { it.resourceId == resourceId }.toList()
                pending.forEach { stop(it, "resource_released") }
                control(result) {
                    pending.forEach { it.job.join() }
                    if (pending.any { !it.cleanupConfirmed }) throw CleanupUnconfirmed()
                    response(binding, requestId, emptyMap())
                }
            }
        }
    }

    private fun execute(binding: Binding, requestId: String, fields: Map<*, *>, result: MethodChannel.Result) {
        val resourceId = fields["resourceId"] as? String
        val resource = binding.resources[resourceId]
        if (resourceId == null || resource == null || !live(resource)) {
            result.error("stale_resource", "Terminal reference is no longer active", null); return
        }
        val command = fields["command"] as? String
        val timeout = when (val value = fields["timeoutMs"]) {
            is Int -> value.toLong()
            is Long -> value
            else -> null
        }
        if (command.isNullOrBlank() || command.length > 32768 || '\u0000' in command ||
            timeout == null || timeout !in 1L..1_800_000L) {
            result.error("invalid_command", "Invalid command or foreground deadline", null); return
        }
        if (binding.operations.size >= 4 || !executionCapacity.tryAcquire()) {
            result.error("resource_limit", "Too many active terminal operations", null); return
        }
        val operation = Operation(requestId, resourceId, result)
        binding.operations[requestId] = operation
        operation.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val title = resource.owner.terminalState.value.sessions.find { it.id == resource.sessionId }?.title.orEmpty()
                val tool = AITool("execute_in_terminal_session_streaming", listOf(
                    ToolParameter("session_id", resource.sessionId), ToolParameter("session_name", title),
                    ToolParameter("command", command), ToolParameter("timeout_ms", timeout.toString())))
                if (!ToolPermissionSystem.getInstance(application).checkToolPermission(tool)) {
                    error(operation, "permission_denied"); return@launch
                }
                // 批准等待可能跨会话关闭；实际提交前重新验证唯一 owner 与逻辑会话。
                if (!live(resource) || bindings[binding.generation] !== binding ||
                    binding.resources[resourceId] !== resource) { error(operation, "stale_resource"); return@launch }
                operation.startedRunner = true
                val completed = TerminalCommandRunner(NativeTerminalCommandBackend(resource.owner)).run(
                    resource.sessionId, command, timeout,
                    onCancellation = { operation.cancellationSettled = it.settled },
                    onCompletion = { operation.completed = true },
                )
                operation.completed = completed.capture.hasCompleted
                if (!operation.cleanupConfirmed) { error(operation, "cleanup_unconfirmed"); return@launch }
                if (!operation.replied && bindings[binding.generation] === binding) {
                    operation.replied = true
                    result.success(response(binding, requestId, mapOf("resourceId" to resourceId,
                        "operationId" to requestId, "outputBytes" to completed.capture.output.toByteArray(Charsets.UTF_8),
                        "originalOutputChars" to completed.capture.originalChars,
                        "outputTruncated" to completed.capture.truncated,
                        "exitCode" to completed.capture.exitCode, "completed" to completed.capture.hasCompleted,
                        "timedOut" to completed.timedOut, "sessionHealthy" to completed.sessionHealthy,
                        "sessionRecovered" to completed.sessionRecovered, "contextPreserved" to completed.contextPreserved)))
                }
            } catch (cancelled: CancellationException) {
                if (cancelled.suppressed.isNotEmpty() || !operation.cleanupConfirmed) {
                    Log.w("KiyoriTerminal", "Terminal cancellation cleanup could not be confirmed")
                }
                error(operation, "operation_cancelled")
            } catch (_: Exception) { error(operation, "execution_failed")
            } finally {
                if (operation.replied && !operation.cleanupConfirmed) {
                    Log.w("KiyoriTerminal", "Terminal operation cleanup could not be confirmed")
                }
                binding.operations.remove(requestId)
                executionCapacity.release()
            }
        }
        operation.job.start()
    }
    private fun live(resource: Resource) = Terminal.existingInstance === resource.owner &&
        resource.owner.terminalState.value.sessions.any { it.id == resource.sessionId }
    private fun base(binding: Binding) = mapOf<String, Any>("protocolVersion" to 1, "bindingGeneration" to binding.generation)
    private fun response(binding: Binding, requestId: String, data: Map<String, Any>) =
        base(binding) + mapOf("requestId" to requestId) + data
    private fun error(operation: Operation, code: String) {
        if (operation.replied) return
        operation.replied = true
        operation.result.error(code, "Terminal operation could not be completed", null)
    }
    private fun stop(operation: Operation, code: String) {
        error(operation, code)
        operation.job.cancel()
    }
    private fun control(result: MethodChannel.Result, work: suspend () -> Any?) {
        if (controls.size >= 32) {
            result.error("resource_limit", "Too many pending terminal control acknowledgements", null)
            return
        }
        val control = Control(result)
        controls.add(control)
        control.job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val response = work()
                if (!control.replied) { control.replied = true; result.success(response) }
            } catch (_: CancellationException) {
                if (!control.replied) { control.replied = true; result.error("bridge_closed", "Terminal control was closed", null) }
            } catch (_: Exception) {
                if (!control.replied) { control.replied = true; result.error("cleanup_unconfirmed", "Terminal command settlement could not be confirmed", null) }
            } finally { controls.remove(control) }
        }
        control.job.start()
    }
    private class CleanupUnconfirmed : Exception()
    override fun close() {
        if (closed) return
        closed = true
        bindings.values.toList().forEach { binding ->
            binding.operations.values.toList().forEach { stop(it, "bridge_closed") }
            binding.resources.clear()
        }
        bindings.clear()
        controls.toList().forEach {
            if (!it.replied) { it.replied = true; it.result.error("bridge_closed", "Terminal bridge was closed", null) }
            it.job.cancel()
        }
        channel.setMethodCallHandler(null)
        scope.cancel()
        // 原 session/PTY 不归 bridge 持有；每个 runner 继续有界 NonCancellable 命令清理。
    }
}
