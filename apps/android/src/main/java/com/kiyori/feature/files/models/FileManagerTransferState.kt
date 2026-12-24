package com.kiyori.feature.files.models



enum class FileManagerTransferOutcome { COMPLETED, FAILED, COPIED_SOURCE_RETAINED, SKIPPED, NOT_STARTED, UNKNOWN }

@kotlinx.serialization.Serializable
data class FileManagerTransferItemResult(
    val name: String,
    val outcome: FileManagerTransferOutcome,
    val message: String? = null,
    val destination: String? = null,
    val stagingPath: String? = null,
)

/** 本次会话的传输投影；目录读取状态不兼任写任务进度。 */
data class FileManagerTransferState(
    val total: Int = 0,
    val running: Boolean = false,
    val results: List<FileManagerTransferItemResult> = emptyList(),
    val source: FileManagerLocation? = null,
    val destination: FileManagerLocation? = null,
    val currentName: String? = null,
    val stopRequested: Boolean = false,
    val move: Boolean = false,
)

data class FileManagerCopyRequest(
    val files: List<FileItem>,
    val source: FileManagerLocation,
    val destination: FileManagerLocation,
    val moveRequested: Boolean = false,
    val clipboardVersion: Long? = null,
    /** 分类或历史批次的 name 是根内相对身份，displayName 是独立目标名称。 */
    val indexedFiles: Boolean = false,
)

fun fileManagerIsLocal(environment: String?): Boolean = environment.isNullOrBlank() || environment == "android"

fun fileManagerIsSandbox(environment: String?): Boolean =
    environment.equals("sandbox:codex", ignoreCase = true) ||
        environment.equals("sandbox:antigravity", ignoreCase = true)

fun fileManagerSupportsManagedFiles(environment: String?): Boolean =
    fileManagerIsLocal(environment) || environment == "linux" || fileManagerIsSandbox(environment)

fun fileManagerLocationLabel(location: FileManagerLocation): String =
    "${when {
        fileManagerIsLocal(location.environment) -> "手机存储"
        location.environment == "recycle" -> "回收站"
        location.environment == "archive" -> "压缩包"
        location.environment == "linux" -> "Linux"
        location.environment.equals("sandbox:codex", ignoreCase = true) -> "Codex"
        location.environment.equals("sandbox:antigravity", ignoreCase = true) -> "Antigravity"
        location.environment?.startsWith("network:") == true -> "网络存储"
        else -> "授权存储"
    }} · ${location.path}"

/** 文件工具路径属于 Android，不能用运行测试的 Windows Path 去解释绝对路径或反斜杠。 */
internal fun fileManagerNormalizePath(path: String): String {
    val segments = mutableListOf<String>()
    path.split('/').forEach { part -> when (part) {
        "", "." -> Unit
        ".." -> if (segments.isNotEmpty()) segments.removeAt(segments.lastIndex)
        else -> segments.add(part)
    } }
    return "/" + segments.joinToString("/")
}

/** 批量传输前预检结果：在首次写入前识别跨目录同名碰撞与“目标即本次所选源”的重叠。 */
internal data class FileManagerBatchTransferPlan(
    val duplicateDestinationNames: Set<String> = emptySet(),
    val targetOccupiedBySelectedSources: Set<String> = emptySet(),
)

internal fun planFileManagerTransfer(request: FileManagerCopyRequest): FileManagerBatchTransferPlan {
    val batch = request.files.filter { it.name != ".." }.distinctBy { it.name }
    val sameEnvironment = (request.source.environment ?: "android") == (request.destination.environment ?: "android")
    val sourceBase = fileManagerNormalizePath(request.source.path)
    val destBase = fileManagerNormalizePath(request.destination.path)
    val nameCounts = LinkedHashMap<String, Int>()
    val normalizedSources = HashSet<String>()
    batch.forEach { file ->
        val targetName = if (request.indexedFiles) file.displayName else file.name
        nameCounts[targetName] = (nameCounts[targetName] ?: 0) + 1
        if (sameEnvironment) {
            normalizedSources += fileManagerNormalizePath(fileManagerJoinPath(sourceBase, file.name))
        }
    }
    val duplicates = nameCounts.filterValues { it > 1 }.keys
    val occupied = if (!sameEnvironment) emptySet() else batch.mapNotNull { file ->
        val sourceNorm = fileManagerNormalizePath(fileManagerJoinPath(sourceBase, file.name))
        val targetName = if (request.indexedFiles) file.displayName else file.name
        val targetNorm = fileManagerNormalizePath(fileManagerJoinPath(destBase, targetName))
        targetNorm.takeIf { it in normalizedSources && it != sourceNorm }
    }.toSet()
    return FileManagerBatchTransferPlan(duplicates, occupied)
}

/** UI 与提交入口共用能力判断，不能把浏览能力误当作安全写入能力。 */
fun fileManagerTransferError(request: FileManagerCopyRequest): String? {
    if (request.indexedFiles && (!fileManagerSupportsManagedFiles(request.source.environment) ||
            request.files.any { !fileManagerIndexedNameValid(it) })) return "分类来源路径无效。请刷新后重新选择。"
    if (!fileManagerSupportsManagedFiles(request.source.environment) || !fileManagerSupportsManagedFiles(request.destination.environment))
        return "此操作支持 Android 与本地 Linux；网络和授权存储尚未接入安全操作。"
    if (!request.source.path.startsWith('/') || !request.destination.path.startsWith('/') ||
        '\u0000' in request.source.path || '\u0000' in request.destination.path) return "来源和目标必须是完整目录路径。"
    val source = fileManagerNormalizePath(request.source.path)
    val destination = fileManagerNormalizePath(request.destination.path)
    val sameEnvironment = (request.source.environment ?: "android") == (request.destination.environment ?: "android")
    if (!request.indexedFiles && sameEnvironment && request.moveRequested && source == destination) return "项目已在此目录，无需移动。请选择其他目录。"
    if (sameEnvironment && request.files.any { file ->
        val child = fileManagerNormalizePath(fileManagerJoinPath(source, file.name))
        file.isDirectory && (destination == child || destination.startsWith("$child/"))
    })
        return "不能把文件夹放入自身或其子目录。请选择其他目录。"
    return null
}

enum class FileManagerConflictAction { REPLACE, SKIP, KEEP_BOTH }

data class FileManagerConflictDecision(
    val action: FileManagerConflictAction,
    val applyToFollowing: Boolean = false,
    val newName: String? = null,
)

data class FileManagerCopyConflict(
    val sourceName: String, val destinationName: String, val directory: Boolean,
    val id: Long = 0,
    val index: Int = 1,
    val total: Int = 1,
    val source: com.ai.assistance.operit.core.tools.FileInspectionData? = null,
    val existing: com.ai.assistance.operit.core.tools.FileInspectionData? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val sameLocation: Boolean = false,
    val sourceDisplayPath: String = sourceName,
    val batchPublishedTarget: Boolean = false,
    val targetIsSelectedSource: Boolean = false,
) {
    // 本批刚发布的新成果与尚未处理的其他所选源文件，均禁止通过“替换”被覆盖。
    val canReplace: Boolean get() = !loading && error == null && !sameLocation &&
        !batchPublishedTarget && !targetIsSelectedSource &&
        source != null && existing != null &&
        source.fingerprint.isNotBlank() && existing.fingerprint.isNotBlank() &&
        source.directory == directory && source.directory == existing.directory
}

/** 保留扩展名、点文件语义；数字是建议，提交时仍必须原子检查冲突。 */
fun fileManagerCopyName(name: String, directory: Boolean, number: Int = 1): String {
    val dot = name.lastIndexOf('.').takeIf { !directory && it > 0 } ?: name.length
    return name.substring(0, dot) + " (副本${if (number == 1) "" else " $number"})" + name.substring(dot)
}
