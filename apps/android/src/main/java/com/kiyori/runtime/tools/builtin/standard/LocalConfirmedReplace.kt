package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.core.tools.FileOperationData
import com.ai.assistance.operit.core.tools.defaultTool.standard.NativeNoReplaceCommit
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.PathValidator
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.Paths

/** 确认后的整项替换。新内容就绪前不动旧目标；发布失败仅以不覆盖方式恢复，绝不删除竞争写入。 */
internal fun replaceLocalConfirmed(
    source: Path, destination: Path, sourceFingerprint: String, destinationFingerprint: String,
    move: Boolean, commit: (Path, Path) -> Unit,
) {
    require(sourceFingerprint.isNotBlank() && destinationFingerprint.isNotBlank()) { "替换需要重新读取并确认来源与目标" }
    require(!Files.isSymbolicLink(source) && !Files.isSymbolicLink(destination)) { "不能替换符号链接" }
    val from = source.toRealPath()
    val target = destination.toRealPath()
    require(!Files.isSameFile(from, target) && !target.startsWith(from) && !from.startsWith(target)) {
        "来源与目标不能是同一项目或互为父子目录"
    }
    val before = inspectManagedTree(from)
    val existing = inspectManagedTree(target)
    check(before.fingerprint == sourceFingerprint && existing.fingerprint == destinationFingerprint) { "项目在确认后发生变化，请重新操作" }
    require(before.entries.first().attributes.isDirectory == existing.entries.first().attributes.isDirectory) {
        "文件与文件夹类型不同，请跳过或保留两份"
    }
    val staging = Files.createTempDirectory(target.parent, ".kiyori-replace-")
    val incoming = staging.resolve("incoming")
    val backup = staging.resolve("previous")
    var published = false
    try {
        val receipt = copyLocalNoReplace(from, incoming, true, commit)
        check(receipt.stagingPath == null) { "新副本暂存清理未完成：${receipt.stagingPath}" }
        val incomingSnapshot = inspectManagedTree(incoming)
        check(inspectManagedTree(from).fingerprint == sourceFingerprint &&
            inspectManagedTree(target).fingerprint == destinationFingerprint) { "项目在准备替换期间发生变化" }
        commit(target, backup)
        try {
            managedTreeChangeAfterMove(existing, inspectManagedTree(backup))?.let { error("旧目标已变化：$it") }
            commit(incoming, target)
            published = true
        } catch (failure: Exception) {
            // 如果另一写入者抢占目标名称，恢复必须失败并保留 previous，不能覆盖它。
            try { commit(backup, target) } catch (restore: Exception) {
                throw LocalCopyException(FileCopyErrorCode.FAILED, "替换未完成，旧项目保留在 previous；请检查目标与暂存位置", staging.toString(), restore)
            }
            throw failure
        }
        // 发布后目标可能被外部修改。旧目标清理及移动删源前均复核新目标，不能只校验来源。
        managedTreeChangeAfterMove(incomingSnapshot, inspectManagedTree(target))?.let { error("新目标在发布后变化：$it") }
        val old = inspectManagedTree(backup)
        managedTreeChangeAfterMove(existing, old)?.let { error("旧目标在清理前变化：$it") }
        deleteManagedEntry(backup, old.fingerprint, commit)
        Files.delete(staging)
        if (move) {
            // 跨环境别名已按真实路径排除；只有目标完整发布后才能按原指纹隔离删源。
            managedTreeChangeAfterMove(incomingSnapshot, inspectManagedTree(target))?.let { error("新目标在删源前变化：$it") }
            deleteManagedEntry(from, sourceFingerprint, commit)
        }
    } catch (failure: Exception) {
        // 失败后不递归清除未核验内容，保留可检查的路径；空暂存目录可以安全移除。
        runCatching { Files.delete(staging) }
        throw LocalCopyException(if (published && move) FileCopyErrorCode.SOURCE_RETAINED else FileCopyErrorCode.FAILED,
            (if (published) "新目标已完成；后续清理未完成" else "替换未完成，源项目保留") + "：${failure.message}",
            (failure as? LocalCopyException)?.stagingPath ?: staging.takeIf { Files.exists(it, NOFOLLOW_LINKS) }?.toString(), failure)
    }
}

internal fun executeConfirmedReplaceTool(tool: AITool): ToolResult {
    fun value(name: String) = tool.parameters.firstOrNull { it.name == name }?.value.orEmpty()
    val source = value("source")
    val destination = value("destination")
    PathValidator.validateAndroidPath(source, tool.name, "source")?.let { return it }
    PathValidator.validateAndroidPath(destination, tool.name, "destination")?.let { return it }
    return try {
        replaceLocalConfirmed(Paths.get(source), Paths.get(destination), value("source_fingerprint"),
            value("destination_fingerprint"), tool.name == "move_file", NativeNoReplaceCommit::commit)
        ToolResult(tool.name, true, FileOperationData(tool.name, "android", source, true, "替换完成", destination = destination))
    } catch (error: Exception) {
        ToolResult(tool.name, false, FileOperationData(tool.name, "android", source, false, error.message.orEmpty(),
            (error as? LocalCopyException)?.code ?: FileCopyErrorCode.FAILED, destination,
            (error as? LocalCopyException)?.stagingPath), error.message)
    }
}
