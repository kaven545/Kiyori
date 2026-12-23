package com.kiyori.capability.engines

import java.security.SecureRandom

/**
 * Storage/execution backend kind for a bound workspace root (Chapter 05.1).
 */
enum class WorkspaceBackendKind {
    ANDROID_DIRECT,
    UBUNTU_PROOT,
    SAF_TREE,
    SSH_REMOTE,
    CHAT_GALLERY,
}

/**
 * Granular filesystem/execution permission actions (Chapter 05.2).
 * READ never implies EXPORT_OUT; WRITE (CREATE/REPLACE) never implies DELETE;
 * file access never implies EXEC.
 */
enum class WorkspacePermissionAction {
    LIST,
    READ,
    CREATE,
    REPLACE,
    DELETE,
    MOVE,
    EXEC,
    SHARE,
    EXPORT_IN,
    EXPORT_OUT,
}

/**
 * Maps UX-level [WorkspaceAction] intents to minimum required kernel permissions
 * so UI enums never silently grant elevated access.
 */
fun WorkspaceAction.requiredPermission(): WorkspacePermissionAction = when (this) {
    WorkspaceAction.BROWSE, WorkspaceAction.REVEAL -> WorkspacePermissionAction.LIST
    WorkspaceAction.VIEW, WorkspaceAction.REVIEW_DIFF -> WorkspacePermissionAction.READ
    WorkspaceAction.EDIT_SOURCE -> WorkspacePermissionAction.REPLACE
}

data class WorkspaceRootRecord(
    val rootKey: String,
    val alias: String,
    val ownerScopeRef: String,
    val backendKind: WorkspaceBackendKind,
    val volumeOrHostRef: String,
    val revision: Long = 1L,
    val readOnly: Boolean = false,
    val active: Boolean = true,
)

data class WorkspaceRootMount(
    val rootKey: String,
    val environmentKey: String,
    val mountRevision: Long,
    val verifiedDisplayPath: String,
    val hostPhysicalPath: String?,
    val writable: Boolean,
    val hostFingerprint: String? = null,
)

data class WorkspaceSnapshot(
    val chatId: String,
    val roots: List<WorkspaceRootRecord>,
    val activeRootKey: String?,
    val legacyAliasMap: Map<String, String> = emptyMap(), // frozen "root_0" -> stable rootKey
    val explicitlyEmpty: Boolean = false,
    val fingerprint: String,
    val frozenAtMillis: Long,
)

data class WorkspaceAccessGrant(
    val grantId: String,
    val subjectRef: String,
    val chatId: String,
    val bindingId: String?,
    val runId: String?,
    val rootKey: String,
    val allowedActions: Set<WorkspacePermissionAction>,
    val subpathPrefix: String? = null,
    val epoch: Long,
    val expiresAtMillis: Long,
    val revoked: Boolean = false,
) {
    fun permits(
        subjectRef: String,
        chatId: String,
        rootKey: String,
        action: WorkspacePermissionAction,
        relativePath: String,
        nowMillis: Long,
    ): Boolean {
        if (revoked || nowMillis > expiresAtMillis) return false
        if (this.subjectRef != subjectRef || this.chatId != chatId || this.rootKey != rootKey) return false
        if (action !in allowedActions) return false
        val prefix = subpathPrefix?.trim('/')?.takeIf { it.isNotEmpty() } ?: return true
        val norm = relativePath.trimStart('/')
        return norm == prefix || norm.startsWith("$prefix/")
    }
}

sealed interface PathValidationResult {
    data class Valid(val relativePath: String) : PathValidationResult
    data class Rejected(val code: String, val safeReason: String) : PathValidationResult
}

/**
 * Strict relative-path validator implementing Chapter 05.3 #2-#5 & B05-06.
 *
 * - Never trims valid filenames (preserves spaces, Chinese, emoji, literal `%`).
 * - Rejects NUL, ASCII control chars (0x00..0x1F), empty segments (`a//b`), `.`, `..`,
 *   absolute paths (`/etc/a`), backslashes, newlines, or root-self on mutating operations.
 * - Does NOT split structured `{rootId, path}` on `:` (preserves literal filenames starting with `root_`).
 */
object WorkspacePathValidator {
    private val random = SecureRandom()
    const val MAX_RELATIVE_PATH_BYTES = 1024

    fun generateStableRootKey(): String {
        val bytes = ByteArray(6)
        random.nextBytes(bytes)
        return "w_" + bytes.joinToString("") { "%02x".format(it) }
    }

    fun validateRelativePath(
        rawPath: String,
        allowRootSelf: Boolean = false,
    ): PathValidationResult {
        if (rawPath.isEmpty()) {
            return if (allowRootSelf) {
                PathValidationResult.Valid("")
            } else {
                PathValidationResult.Rejected("ROOT_SELF_FORBIDDEN", "目标路径不能为空")
            }
        }
        if (rawPath == ".") {
            return if (allowRootSelf) {
                PathValidationResult.Valid("")
            } else {
                PathValidationResult.Rejected("ROOT_SELF_FORBIDDEN", "禁止对工作区根目录本身执行写入或删除")
            }
        }
        if (rawPath.toByteArray(Charsets.UTF_8).size > MAX_RELATIVE_PATH_BYTES) {
            return PathValidationResult.Rejected("PATH_TOO_LONG", "相对路径超出长度上限")
        }
        if (rawPath.startsWith("/")) {
            return PathValidationResult.Rejected("ABSOLUTE_PATH_REJECTED", "相对路径不允许以 / 开头")
        }
        if (rawPath.contains('\\')) {
            return PathValidationResult.Rejected("BACKSLASH_REJECTED", "路径分隔符必须为 /")
        }
        for (ch in rawPath) {
            val code = ch.code
            if (code == 0 || code in 1..0x1F || code == 0x7F) {
                return PathValidationResult.Rejected("CONTROL_CHAR_REJECTED", "路径包含非法控制字符")
            }
        }
        if (rawPath.startsWith("~") && (rawPath.length == 1 || rawPath[1] == '/')) {
            return PathValidationResult.Rejected("TILDE_EXPANSION_REJECTED", "不允许使用波浪号路径展开")
        }
        if (rawPath.endsWith("/")) {
            return PathValidationResult.Rejected("EMPTY_SEGMENT_REJECTED", "路径不允许包含空分段")
        }
        val segments = rawPath.split('/')
        for (seg in segments) {
            if (seg.isEmpty()) {
                return PathValidationResult.Rejected("EMPTY_SEGMENT_REJECTED", "路径不允许包含空分段")
            }
            if (seg == "." || seg == "..") {
                return PathValidationResult.Rejected("DOT_SEGMENT_REJECTED", "路径不允许包含 . 或 .. 分段")
            }
        }
        return PathValidationResult.Valid(rawPath)
    }

    /**
     * Explicit legacy syntax parser ONLY for historical `root_N:rel` inputs that carry a
     * frozen [legacyAliasMap]. Rejects conflicts when [explicitRootId] disagrees with the alias,
     * and rejects legacy `root_N:` when no frozen snapshot exists (B05-04).
     */
    fun parseLegacyPrefixedInput(
        explicitRootId: String?,
        rawPath: String,
        legacyAliasMap: Map<String, String>,
    ): Result<Pair<String?, String>> {
        val match = LEGACY_ROOT_PREFIX.matchEntire(rawPath) ?: return Result.success(explicitRootId to rawPath)
        val alias = match.groupValues[1]
        val rel = match.groupValues[2]
        val resolvedRootKey = legacyAliasMap[alias]
            ?: return Result.failure(IllegalArgumentException("LEGACY_ROOT_RELOCATE_REQUIRED:$alias"))
        if (!explicitRootId.isNullOrBlank() && explicitRootId != resolvedRootKey && explicitRootId != alias) {
            return Result.failure(IllegalArgumentException("CONFLICTING_ROOT_ID"))
        }
        return Result.success(resolvedRootKey to rel)
    }

    private val LEGACY_ROOT_PREFIX = Regex("^(root_\\d+):(.*)$")
}
