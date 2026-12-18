package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.*
import com.ai.assistance.operit.core.tools.FileContentData
import com.ai.assistance.operit.core.tools.FileInspectionData
import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.defaultTool.standard.NativeNoReplaceCommit
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.terminal.provider.filesystem.PRootMountMapping
import com.kiyori.runtime.tools.*
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 只适配路径，不复制文件引擎。先确认本地 provider，防止 SSH 同名路径操作到手机文件。 */
internal class ManagedLocalFileBridge(private val context: Context, private val requireLocalLinux: () -> Unit) {
    fun resolve(path: String, environment: String): String {
        require(environment in setOf("android", "linux")) { "此位置不支持本地安全文件操作" }
        require(path.startsWith('/') && path.none { it.isISOControl() } &&
            path.split('/').none { it == ".." }) { "需要不含上级跳转的绝对路径" }
        if (environment == "android") return path
        requireLocalLinux()
        val root = File(context.filesDir, "usr/var/lib/proot-distro/installed-rootfs/ubuntu")
        check(root.isDirectory) { "本地 Linux 尚未安装，请先完成终端环境设置" }
        // 与挂载映射使用相同的路径身份；重复分隔符和当前目录不能绕过虚拟文件系统保护。
        val linuxPath = "/" + path.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")
        require(linuxPath != "/" && listOf("/proc", "/sys", "/dev").none { linuxPath == it || linuxPath.startsWith("$it/") }) {
            "请选择普通 Linux 文件或目录，不能操作根目录或虚拟文件系统"
        }
        val mapped = PRootMountMapping.mapLinuxPathToHostPath(linuxPath, root, context.filesDir.absolutePath,
            context.applicationInfo.dataDir, context.packageName,
            context.getSharedPreferences("terminal_settings", Context.MODE_PRIVATE).getBoolean("chroot_enabled", false))
        // Linux 绝对符号链接不能由 Android 内核按宿主根解释。拒绝隐式跟随，而不是误操作同名文件。
        var candidate: Path? = File(mapped).toPath()
        val boundary = requireNotNull(root.parentFile).toPath()
        while (candidate != null && candidate != boundary) {
            require(!Files.isSymbolicLink(candidate)) { "路径包含符号链接，请使用实际目录" }
            candidate = candidate.parent
        }
        return mapped
    }

    suspend fun execute(tool: AITool, backend: String): ToolResult {
        fun value(name: String) = tool.parameters.firstOrNull { it.name == name }?.value
        val environment = value("environment") ?: backend
        val sourceEnvironment = value("source_environment") ?: environment
        val destinationEnvironment = value("dest_environment") ?: environment
        val originalPath = value("path") ?: value("source").orEmpty()
        val destination = value("destination")
        return try {
            val mapped = tool.copy(parameters = tool.parameters.map { parameter ->
                when (parameter.name) {
                    "path", "source" -> parameter.copy(value = resolve(parameter.value, sourceEnvironment))
                    "destination" -> parameter.copy(value = resolve(parameter.value, destinationEnvironment))
                    "sources" -> parameter.copy(value = Json.encodeToString(Json.decodeFromString<List<String>>(parameter.value).map { resolve(it, sourceEnvironment) }))
                    "environment", "source_environment", "dest_environment" -> parameter.copy(value = "android")
                    else -> parameter
                }
            }.filterNot { it.name == "environment" } + ToolParameter("environment", "android"))
            val response = when (tool.name) {
                "copy_file" -> if (value("copy_mode") == "replace_confirmed") executeConfirmedReplaceTool(mapped) else executeNoReplaceCopyTool(mapped)
                "move_file" -> if (value("move_mode") == "replace_confirmed") executeConfirmedReplaceTool(mapped)
                    else if (value("move_mode") == "move_no_replace") executeVerifiedMoveTool(mapped)
                    else if (value("move_mode") == "restore_recycled") executeManagedFileTool(mapped, context = context) else executeNoReplaceRenameTool(mapped)
                "create_file" -> executeNoReplaceCreateTool(mapped, false)
                "make_directory" -> executeNoReplaceCreateTool(mapped, true)
                "read_file_full" -> executeBoundedTextRead(mapped)
                else -> executeManagedFileTool(mapped, context = context)
            }
            response.copy(result = when (val data = response.result) {
                is FileInspectionData -> data.copy(path = originalPath)
                is FileContentData -> data.copy(path = originalPath, env = sourceEnvironment)
                is FileOperationData -> data.copy(env = sourceEnvironment, path = originalPath, destination = destination)
                else -> data
            })
        } catch (cancelled: CancellationException) { throw cancelled
        } catch (error: Exception) {
            ToolResult(tool.name, false, FileOperationData(tool.name, sourceEnvironment, originalPath, false,
                error.message.orEmpty(), errorCode = FileCopyErrorCode.FAILED, destination = destination), error.message)
        }
    }
}

/** 跨卷是明确的移动算法：校验复制，复核新目标与源指纹，再隔离删源；失败保留已发布副本并报告。 */
internal fun verifiedMoveLocal(source: Path, destination: Path, commit: (Path, Path) -> Unit): LocalCopyReceipt {
    val before = inspectManagedTree(source)
    try {
        // Android libcore 的 getFileStore 直接抛 SecurityException；st_dev 也不能区分绑定挂载。
        // 以不覆盖 rename 的实际结果决定算法：成功即完成，仅明确未提交的 EXDEV 进入复制与删源。
        moveLocalNoReplace(source, destination, true, commit)
        return LocalCopyReceipt()
    } catch (_: CrossDeviceMoveException) {
        // 这是跨挂载点移动的既定分支；权限、冲突、不支持和未知结果不得进入此分支。
    }
    val copied = copyLocalNoReplace(source, destination, true, commit)
    if (copied.stagingPath != null) throw LocalCopyException(FileCopyErrorCode.SOURCE_RETAINED,
        "目标副本已完成，暂存清理失败，源项目保留", copied.stagingPath)
    // FILE-03: 删源前复核已发布目标仍然存在且树结构/大小与源快照一致，防止目标在发布后被并发移走或篡改。
    try {
        val publishedTarget = inspectManagedTree(destination)
        managedTreeMatchesCopy(before, publishedTarget)?.let { reason ->
            error("新目标在发布后发生变化：$reason")
        }
    } catch (failure: Exception) {
        throw LocalCopyException(
            FileCopyErrorCode.SOURCE_RETAINED,
            "目标已变化或不可确认，已保留源项目，请先检查目标再操作：${failure.message}",
            (failure as? LocalCopyException)?.stagingPath,
            failure,
        )
    }
    try {
        val after = inspectManagedTree(source)
        check(after.fingerprint == before.fingerprint) {
            "复制后来源变化：${managedTreeChangeAfterMove(before, after) ?: "元数据指纹变化"}"
        }
        deleteManagedEntry(source, before.fingerprint, commit)
    } catch (failure: Exception) {
        val quarantinePath = (failure as? LocalCopyException)?.stagingPath
        // FILE-04: 已隔离删源失败与原位完整保留必须明确区分，不能误报“源仍保留”。
        val message = if (quarantinePath != null) {
            "目标副本已校验；源项目已移入隔离目录但清理未完成，请检查目标与隔离位置，不要重复移动：${failure.message}"
        } else {
            "目标副本已校验；源项目保留在原位置，请检查来源与目标，不要重复移动：${failure.message}"
        }
        throw LocalCopyException(FileCopyErrorCode.SOURCE_RETAINED, message, quarantinePath, failure)
    }
    return copied
}

internal fun executeVerifiedMoveTool(tool: AITool): ToolResult {
    fun value(name: String) = tool.parameters.firstOrNull { it.name == name }?.value.orEmpty()
    val source = value("source")
    val destination = value("destination")
    return try {
        verifiedMoveLocal(File(source).toPath(), File(destination).toPath(), NativeNoReplaceCommit::commit)
        ToolResult(tool.name, true, FileOperationData("move", "android", source, true, "移动完成", destination = destination))
    } catch (error: Exception) {
        ToolResult(tool.name, false, FileOperationData("move", "android", source, false, error.message.orEmpty(),
            (error as? LocalCopyException)?.code ?: FileCopyErrorCode.FAILED, destination,
            (error as? LocalCopyException)?.stagingPath), error.message)
    }
}
