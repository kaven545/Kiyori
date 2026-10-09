package com.kiyori.embedding

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.provider.OpenableColumns
import android.util.Log
import com.kiyori.platform.files.KIYORI_TEXT_DOCUMENT_LIMIT
import com.kiyori.platform.files.KiyoriFilePickerRequests
import com.kiyori.platform.files.readKiyoriUtf8Document
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.InputStream
import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 系统选择器与临时 URI 句柄适配；OS 持有真实权限，不创建文件/工作区或持久授权副本。 */
internal class KiyoriFileAccessChannel(
    private val activity: Activity,
    messenger: BinaryMessenger,
) : AutoCloseable {
    companion object {
        // 不复用已发出的 requestCode，旧 Activity 回调不能把 URI 交给新绑定。
        val pickerRequests = KiyoriFilePickerRequests()
        // 已取消但 provider 尚未退出的工作仍占容量；跨 Activity 重建共享实际 IO 上限。
        private val ioCapacity = Semaphore(32)
    }

    private class Binding(val generation: String) {
        val resources = LinkedHashMap<String, Uri>()
        val operations = LinkedHashMap<String, Operation>()
    }

    private class Operation(val id: String, val result: MethodChannel.Result, val resourceId: String?) {
        val signal = CancellationSignal()
        val input = AtomicReference<InputStream?>()
        var job: Job? = null
    }

    private data class Picker(val binding: Binding, val operation: Operation, val requestCode: Int)
    private val channel = MethodChannel(messenger, "kiyori/file_access/v1")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // 表只保存绑定/临时句柄；授权每次由 resolver 实际打开验证，不缓存“已允许”。
    private val bindings = LinkedHashMap<String, Binding>()
    private var picker: Picker? = null
    private var closed = false

    init { channel.setMethodCallHandler(::handle) }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        if (closed) { result.error("bridge_closed", "File access binding is closed", null); return }
        val fields = call.arguments as? Map<*, *>
        val extra = when (call.method) {
            "openBinding" -> emptySet()
            "closeBinding" -> setOf("bindingGeneration")
            "selectTextFile" -> setOf("bindingGeneration", "requestId")
            "readText", "release" -> setOf("bindingGeneration", "requestId", "resourceId")
            else -> { result.notImplemented(); return }
        }
        if (fields?.get("protocolVersion") != 1 || fields.keys != extra + "protocolVersion") {
            result.error("protocol_mismatch", "File access requires protocol version 1 and exact fields", null)
            return
        }
        if (call.method == "openBinding") {
            if (bindings.size >= 8) { result.error("resource_limit", "Too many file bindings", null); return }
            val binding = Binding(UUID.randomUUID().toString())
            bindings[binding.generation] = binding
            result.success(base(binding)); return
        }
        val binding = bindings[fields["bindingGeneration"] as? String]
        if (binding == null) { result.error("stale_binding", "File binding is no longer active", null); return }
        if (call.method == "closeBinding") {
            if (closeBinding(binding)) result.success(null)
            else result.error("cleanup_failed", "File binding cleanup could not be confirmed", null)
            return
        }
        val request = fields["requestId"] as? String
        if (request.isNullOrBlank() || request.length > 64 || binding.operations.containsKey(request)) {
            result.error("invalid_request", "Invalid or duplicate file request identity", null); return
        }
        val resourceId = fields["resourceId"] as? String
        if (call.method != "selectTextFile" && !binding.resources.containsKey(resourceId)) {
            result.error("stale_resource", "File resource is released or belongs to another binding", null); return
        }
        // 控制请求必须能在读取满载时进入，否则调用方无法取消这些读取。
        if (call.method != "release" && binding.operations.size >= 4) {
            result.error("resource_limit", "Too many active file operations", null); return
        }
        val operation = Operation(request, result, resourceId)
        binding.operations[request] = operation
        when (call.method) {
            "selectTextFile" -> select(binding, operation)
            "readText" -> read(binding, operation, binding.resources.getValue(resourceId!!))
            "release" -> {
                binding.resources.remove(resourceId)
                val stopped = binding.operations.values.filter { it !== operation && it.resourceId == resourceId }.toList()
                    .map { stop(binding, it, "resource_released") }.all { it }
                if (stopped) succeed(binding, operation, emptyMap())
                else fail(binding, operation, "cleanup_failed", "File resource cleanup could not be confirmed")
            }
        }
    }

    private fun select(binding: Binding, operation: Operation) {
        if (picker != null) { fail(binding, operation, "picker_busy", "A system file selection is already active"); return }
        if (binding.resources.size >= 16) { fail(binding, operation, "resource_limit", "Release unused file resources first"); return }
        val requestCode = try { pickerRequests.allocate() } catch (_: IllegalStateException) {
            fail(binding, operation, "resource_limit", "File picker request identities exhausted"); return
        }
        picker = Picker(binding, operation, requestCode)
        try {
            // 不请求写入/持久授权；用户选中的 URI 只供本绑定只读消费。
            activity.startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, requestCode)
        } catch (_: ActivityNotFoundException) {
            picker = null
            fail(binding, operation, "unsupported", "No system document picker is available")
        } catch (_: SecurityException) {
            picker = null
            fail(binding, operation, "permission_denied", "System denied document selection")
        }
    }

    fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?): Boolean {
        if (requestCode !in KiyoriFilePickerRequests.FIRST..KiyoriFilePickerRequests.LAST) return false
        val pending = picker?.takeIf { it.requestCode == requestCode } ?: return true
        picker = null
        val (binding, operation) = pending
        if (!active(binding, operation)) return true
        if (resultCode != Activity.RESULT_OK) { succeed(binding, operation, mapOf("cancelled" to true)); return true }
        val uri = data?.data
        if (uri?.scheme != "content") { fail(binding, operation, "invalid_resource", "Picker did not return a document URI"); return true }
        launch(binding, operation, work = {
            val cursor = activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
                null, null, null, operation.signal)
            val name = cursor?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: "Document"
            mapOf("displayName" to name)
        }, publish = { metadata ->
            // 查询在 IO 线程进行，期间其他选择可以完成；发布时重新核对实际资源数。
            if (binding.resources.size >= 16) {
                throw ResourceLimitException()
            }
            val resourceId = UUID.randomUUID().toString()
            binding.resources[resourceId] = uri
            metadata + mapOf("cancelled" to false, "resourceId" to resourceId)
        })
        return true
    }

    private fun read(binding: Binding, operation: Operation, uri: Uri) {
        launch(binding, operation, work = {
            val context = currentCoroutineContext()
            // AssetFileDescriptor 保留 provider 的 offset/length，不能把内容 URI 转为磁盘路径。
            val descriptor = activity.contentResolver.openAssetFileDescriptor(uri, "r", operation.signal)
                ?: throw IOException("Document provider returned no descriptor")
            descriptor.use {
                require(it.declaredLength <= KIYORI_TEXT_DOCUMENT_LIMIT) { "Document exceeds supported size" }
                it.createInputStream().use { input ->
                    operation.input.set(input)
                    try {
                        context.ensureActive()
                        operation.signal.throwIfCanceled()
                        val document = readKiyoriUtf8Document(input) {
                            context.ensureActive()
                            operation.signal.throwIfCanceled()
                        }
                        mapOf("resourceId" to operation.resourceId!!,
                            "textBytes" to document.content.toByteArray(Charsets.UTF_8), "byteCount" to document.byteCount)
                    } finally { operation.input.compareAndSet(input, null) }
                }
            }
        })
    }

    private fun launch(binding: Binding, operation: Operation,
                       work: suspend () -> Map<String, Any>,
                       publish: (Map<String, Any>) -> Map<String, Any> = { it }) {
        operation.job = scope.launch {
            try {
                val value = withContext(Dispatchers.IO) {
                    if (!ioCapacity.tryAcquire()) throw ResourceLimitException()
                    try { work() } finally { ioCapacity.release() }
                }
                if (active(binding, operation)) succeed(binding, operation, publish(value))
            } catch (_: ResourceLimitException) { fail(binding, operation, "resource_limit", "Release unused file resources first")
            } catch (_: CancellationException) { fail(binding, operation, "operation_cancelled", "File operation was cancelled")
            } catch (_: OperationCanceledException) { fail(binding, operation, "operation_cancelled", "File operation was cancelled")
            } catch (_: SecurityException) { fail(binding, operation, "permission_denied", "Document access is denied or revoked")
            } catch (_: CharacterCodingException) { fail(binding, operation, "invalid_encoding", "Document is not valid UTF-8")
            } catch (_: IllegalArgumentException) { fail(binding, operation, "invalid_document", "Document exceeds limits or contains binary content")
            } catch (_: IOException) { fail(binding, operation, "read_failed", "Document provider could not complete the read")
            } catch (_: Exception) { fail(binding, operation, "provider_failed", "Document provider operation failed") }
        }
    }

    private fun base(binding: Binding) = mapOf<String, Any>("protocolVersion" to 1,
        "bindingGeneration" to binding.generation)
    private fun active(binding: Binding, operation: Operation) =
        !closed && bindings[binding.generation] === binding && binding.operations[operation.id] === operation
    private fun succeed(binding: Binding, operation: Operation, value: Map<String, Any>) {
        if (!active(binding, operation)) return
        binding.operations.remove(operation.id)
        operation.result.success(base(binding) + mapOf("requestId" to operation.id) + value)
    }
    private fun fail(binding: Binding, operation: Operation, code: String, message: String) {
        if (!active(binding, operation)) return
        binding.operations.remove(operation.id)
        operation.result.error(code, message, null)
    }
    private fun stop(binding: Binding, operation: Operation, code: String): Boolean {
        fail(binding, operation, code, "File resource binding was released")
        // 取消阻塞读取时关闭本操作句柄；不关闭其他资源或撤销全局 URI 权限。
        return cleanup(
            { operation.signal.cancel() },
            { operation.job?.cancel() },
            { operation.input.getAndSet(null)?.close() },
        )
    }
    private fun closeBinding(binding: Binding): Boolean {
        val selection = picker?.takeIf { it.binding === binding }
        var pickerStopped = true
        if (selection != null) {
            picker = null
            pickerStopped = cleanup({ activity.finishActivity(selection.requestCode) })
        }
        val stopped = binding.operations.values.toList().map { stop(binding, it, "binding_closed") }.all { it }
        binding.resources.clear()
        bindings.remove(binding.generation)
        return stopped && pickerStopped
    }
    // Provider 的 cancel listener 和 Activity 清理都可能抛错；独立尝试所有步骤。
    private fun cleanup(vararg actions: () -> Unit): Boolean {
        var completed = true
        actions.forEach { action ->
            try { action() } catch (_: Exception) {
                completed = false
                Log.w("KiyoriFileAccess", "File operation cleanup could not be confirmed")
            }
        }
        return completed
    }
    private class ResourceLimitException : Exception()
    override fun close() {
        if (closed) return
        bindings.values.toList().forEach { binding ->
            if (!closeBinding(binding)) Log.w("KiyoriFileAccess", "File binding teardown cleanup could not be confirmed")
        }
        closed = true
        channel.setMethodCallHandler(null)
        scope.cancel()
    }
}
