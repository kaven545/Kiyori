package com.kiyori.data.anima

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import java.util.UUID
import java.util.concurrent.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class AnimaOutputSettings(val directoryUri: String? = null, val directoryName: String = "应用作品库")

/** 主进程唯一输出设置owner。worker通过任务快照接收目录，避免跨进程SharedPreferences缓存漂移。 */
internal class AnimaOutputSettingsStore private constructor(context: Context) {
    private val app = context.applicationContext
    private val preferences = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    // 仅为共享授权生命周期保存引用；生成状态仍由coordinator持有。
    private val taskDirectories = mutableMapOf<String, String>()
    private val mutableState = MutableStateFlow(AnimaOutputSettings(
        configuredDirectory(app), preferences.getString("directory_name", null) ?: "已选择的文件夹"))
    val state: StateFlow<AnimaOutputSettings> = mutableState.asStateFlow()

    /** 调用方在IO执行。验证失败不替换原设置，也不删除其他功能可能共用的授权。 */
    fun selectDirectory(uri: Uri) {
        AnimaOutputCopies.validateUri(uri)
        app.contentResolver.takePersistableUriPermission(uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val directory = AnimaOutputCopies.directory(app, uri.toString())
        val name = directory.name?.take(160)?.takeIf(String::isNotBlank) ?: "已选择的文件夹"
        synchronized(this) {
            check(preferences.edit().putString("directory_uri", uri.toString()).putString("directory_name", name).commit()) {
                "ANIMA_OUTPUT_SETTINGS_FAILED"
            }
            mutableState.value = AnimaOutputSettings(uri.toString(), name)
        }
    }

    @Synchronized fun reserveForTask(id: String): String? = mutableState.value.directoryUri.also { address ->
        check(id !in taskDirectories) { "ANIMA_OUTPUT_RESERVATION_INVALID" }
        if (address != null) taskDirectories[id] = address
    }

    @Synchronized fun finishTask(id: String): String? = taskDirectories.remove(id)

    @Synchronized private fun activeDirectories(): List<String> = taskDirectories.values.toList()

    @Synchronized fun useLibraryOnly() {
        check(preferences.edit().remove("directory_uri").remove("directory_name").commit()) { "ANIMA_OUTPUT_SETTINGS_FAILED" }
        mutableState.value = AnimaOutputSettings()
    }

    companion object {
        private const val PREFERENCES = "anima_output"
        @Volatile private var instance: AnimaOutputSettingsStore? = null
        fun get(context: Context): AnimaOutputSettingsStore = instance ?: synchronized(this) {
            instance ?: AnimaOutputSettingsStore(context).also { instance = it }
        }
        // 共享授权释放判断只读取设置，不初始化生成、下载或数据库状态。
        fun configuredDirectory(context: Context): String? = context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString("directory_uri", null)
        fun protectedDirectories(context: Context): Collection<String> =
            listOfNotNull(configuredDirectory(context)) + instance?.activeDirectories().orEmpty()
    }
}

/** 外部副本不是作品owner；直接复制原PNG，不重编码、不覆盖、不移动作品或参数。 */
internal object AnimaOutputCopies {
    fun validateUri(uri: Uri) {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank() && uri.query == null && uri.fragment == null &&
            DocumentsContract.isTreeUri(uri)) { "ANIMA_OUTPUT_DIRECTORY_INVALID" }
    }

    fun directory(context: Context, address: String): DocumentFile {
        val uri = Uri.parse(address)
        validateUri(uri)
        require(context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }) {
            "ANIMA_OUTPUT_PERMISSION_REQUIRED"
        }
        return requireNotNull(DocumentFile.fromTreeUri(context, uri)).also {
            require(it.isDirectory && it.canWrite()) { "ANIMA_OUTPUT_DIRECTORY_UNAVAILABLE" }
        }
    }

    fun write(context: Context, address: String, image: AnimaSavedImage, cancelled: () -> Boolean = { false }) {
        fun checkCancelled() { if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("ANIMA_OUTPUT_CANCELLED") }
        checkCancelled()
        val destination = directory(context, address)
        // 每次显式补存也创建独立文件；绝不按名称打开一个既有文档进行覆盖。
        val name = "Anima_${image.id}_${UUID.randomUUID().toString().take(8)}.png"
        val target = requireNotNull(destination.createFile("image/png", name)) { "ANIMA_OUTPUT_CREATE_FAILED" }
        try {
            context.contentResolver.openOutputStream(target.uri, "w").use { output ->
                requireNotNull(output) { "ANIMA_OUTPUT_WRITE_FAILED" }
                image.image.inputStream().buffered().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        checkCancelled()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                    checkCancelled()
                    output.flush()
                }
            }
        } catch (failure: Exception) {
            // 仅清理由本次创建的文档，绝不删除原图或用户目录中的其他文件。
            val removed = try { target.delete() } catch (_: Exception) { false }
            if (!removed) throw IllegalStateException("ANIMA_OUTPUT_CLEANUP_FAILED", failure)
            throw failure
        }
    }

    fun failureCode(failure: Exception): String = failure.message
        ?.takeIf { it.matches(Regex("ANIMA_OUTPUT_[A-Z0-9_]+")) }
        ?: if (failure is SecurityException) "ANIMA_OUTPUT_PERMISSION_REQUIRED" else "ANIMA_OUTPUT_WRITE_FAILED"
}
