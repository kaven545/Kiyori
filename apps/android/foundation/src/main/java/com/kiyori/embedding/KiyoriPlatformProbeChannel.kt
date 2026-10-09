package com.kiyori.embedding

import android.content.Context
import android.os.Build
import android.os.Environment
import com.kiyori.runtime.browser.browser.buildPageRegistry
import com.kiyori.runtime.tools.builtin.standard.StandardBrowserSessionTools
import com.kiyori.runtime.tools.system.Terminal
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.util.UUID

/**
 * 只读观察真实宿主事实，不创建 WebView/PTY，不执行命令，不打开业务数据库。
 * generation 属于本次桥接绑定，sampleSequence 只是采样序号，不能冒充领域修订。
 */
internal class KiyoriPlatformProbeChannel(context: Context, messenger: BinaryMessenger) : AutoCloseable {
    private val application = context.applicationContext
    private val generation = UUID.randomUUID().toString()
    private var sampleSequence = 0L
    private var closed = false
    private val channel = MethodChannel(messenger, "kiyori/platform_probe/v1")

    init { channel.setMethodCallHandler(::handle) }

    private fun handle(call: MethodCall, result: MethodChannel.Result) {
        if (closed) {
            result.error("bridge_closed", "Platform observation binding is closed", null)
            return
        }
        if (call.method != "snapshot") {
            result.notImplemented()
            return
        }
        val arguments = call.arguments as? Map<*, *>
        if (arguments?.get("protocolVersion") != 1 || arguments.keys != setOf("protocolVersion")) {
            result.error("protocol_mismatch", "Platform observation requires protocol version 1", null)
            return
        }
        try {
            val browser = StandardBrowserSessionTools.existingInstance?.buildPageRegistry()
            val terminal = Terminal.existingInstance?.terminalState?.value
            val externalAuthorized = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                application.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            result.success(mapOf(
                "protocolVersion" to 1,
                "bindingGeneration" to generation,
                "sampleSequence" to ++sampleSequence,
                "platform" to "android",
                // 不返回 URI、路径、网页标题、命令或凭据；权限数量不授予执行权。
                "privateFilesAuthorized" to true,
                "externalReadAuthorized" to externalAuthorized,
                "persistedReadGrantCount" to application.contentResolver.persistedUriPermissions.count { it.isReadPermission },
                "browser" to mapOf(
                    "observed" to (browser != null),
                    "sessionIds" to (browser?.orderedSessionIds ?: emptyList<String>()),
                    "activeSessionId" to browser?.activeSessionId,
                ),
                "terminal" to mapOf(
                    "observed" to (terminal != null),
                    "sessionIds" to (terminal?.sessions?.map { it.id } ?: emptyList<String>()),
                    "activeSessionId" to terminal?.currentSession?.id,
                ),
            ))
        } catch (_: SecurityException) {
            result.error("permission_denied", "Host denied permission observation", null)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        channel.setMethodCallHandler(null)
        // Browser Runtime 和 Terminal 不归此绑定持有，不能在这里 destroy/cleanup。
    }
}
