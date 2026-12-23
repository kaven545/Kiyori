package com.kiyori.platform.storage

import com.kiyori.capability.engines.PathValidationResult
import com.kiyori.capability.engines.WorkspaceAccessGrant
import com.kiyori.capability.engines.WorkspaceBackendKind
import com.kiyori.capability.engines.WorkspacePathValidator
import com.kiyori.capability.engines.WorkspacePermissionAction
import com.kiyori.data.engines.WorkspaceRootRepository
import java.io.File
import java.nio.file.Files
import java.nio.file.Path

sealed interface ResolvedWorkspaceTarget {
    data class LocalFile(
        val rootKey: String,
        val rootAlias: String,
        val environmentKey: String,
        val relativePath: String,
        val file: File,
        val backendKind: WorkspaceBackendKind,
    ) : ResolvedWorkspaceTarget

    data class SafHandle(
        val rootKey: String,
        val rootAlias: String,
        val treeUriString: String,
        val relativePath: String,
    ) : ResolvedWorkspaceTarget

    data class RemoteHandle(
        val rootKey: String,
        val rootAlias: String,
        val hostRef: String,
        val relativePath: String,
    ) : ResolvedWorkspaceTarget

    data class Denied(
        val code: String,
        val safeMessage: String,
    ) : ResolvedWorkspaceTarget
}

/**
 * Enforces the 8-step workspace access & boundary resolution algorithm (Chapter 05.3 / B05-01..B05-11):
 * 1. Validates grant subject, chatId, expiry, action, and subpath scope.
 * 2. Validates relative path (no traversal, NUL, control chars, double decoding, or root-self mutation).
 * 3. Checks nested roots so a read-only child root ALWAYS overrides a writable parent root (B05-05).
 * 4. Verifies every intermediate parent segment does not escape via symlinks (`NOFOLLOW_LINKS`, B05-07).
 * 5. Handles SAF document trees and SSH remote hosts by handle (never fabricating POSIX paths, B05-08/09).
 * 6. Never echoes private host absolute paths into error messages.
 */
class WorkspaceAccessResolver(
    private val rootRepository: WorkspaceRootRepository,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val currentEmulatedStorageRootProvider: () -> String = { "/storage/emulated/0" },
) {
    /**
     * Resolves `/sdcard` alias dynamically against the current Android user's real shared storage
     * root (never hardcodes user 0, B05-01).
     */
    fun normalizeAndroidStorageAlias(rawPath: String): String {
        val emulated = currentEmulatedStorageRootProvider().trimEnd('/')
        return when {
            rawPath == "/sdcard" -> emulated
            rawPath.startsWith("/sdcard/") -> emulated + rawPath.removePrefix("/sdcard")
            else -> rawPath
        }
    }

    fun resolve(
        subjectRef: String,
        chatId: String,
        rootKey: String,
        environmentKey: String,
        rawRelativePath: String,
        action: WorkspacePermissionAction,
        grant: WorkspaceAccessGrant?,
        remoteHostFingerprint: String? = null,
    ): ResolvedWorkspaceTarget {
        val allowRootSelf = action == WorkspacePermissionAction.LIST
        val validPath = when (val v = WorkspacePathValidator.validateRelativePath(rawRelativePath, allowRootSelf)) {
            is PathValidationResult.Rejected -> return ResolvedWorkspaceTarget.Denied(v.code, v.safeReason)
            is PathValidationResult.Valid -> v.relativePath
        }

        val root = rootRepository.getRoot(rootKey)
            ?: return ResolvedWorkspaceTarget.Denied("ROOT_UNAVAILABLE", "无法访问原目录，请重新选择或授权。")

        // Check nested child boundary (B05-05): read-only child root cannot be bypassed via writable parent!
        val effectiveBoundary = rootRepository.findMostSpecificBoundaryFor(rootKey, environmentKey, validPath) ?: root
        if (effectiveBoundary.readOnly && isMutatingAction(action)) {
            return ResolvedWorkspaceTarget.Denied(
                code = "CHILD_ROOT_READ_ONLY",
                safeMessage = "目标位于只读子目录边界内，禁止修改或写入。",
            )
        }

        val now = clockMillis()
        if (grant == null || !grant.permits(subjectRef, chatId, rootKey, action, validPath, now)) {
            return ResolvedWorkspaceTarget.Denied(
                code = "ACCESS_GRANT_DENIED",
                safeMessage = "当前操作缺少有效目录授权或授权已过期。",
            )
        }

        val mount = rootRepository.getMount(rootKey, environmentKey)
            ?: return ResolvedWorkspaceTarget.Denied("MOUNT_UNAVAILABLE", "目标目录在当前环境中不可访问。")

        if (!mount.writable && isMutatingAction(action)) {
            return ResolvedWorkspaceTarget.Denied("MOUNT_READ_ONLY", "当前目录挂载为只读。")
        }

        when (root.backendKind) {
            WorkspaceBackendKind.SAF_TREE -> {
                // B05-08: SAF document trees stay strictly on ContentResolver handle, never POSIX path!
                return ResolvedWorkspaceTarget.SafHandle(
                    rootKey = root.rootKey,
                    rootAlias = root.alias,
                    treeUriString = mount.verifiedDisplayPath,
                    relativePath = validPath,
                )
            }

            WorkspaceBackendKind.SSH_REMOTE -> {
                // B05-09: Reject host fingerprint changes immediately
                val fp = remoteHostFingerprint?.takeIf { it.isNotBlank() }
                    ?: return ResolvedWorkspaceTarget.Denied("SSH_FINGERPRINT_REQUIRED", "缺少远程主机指纹校验。")
                if (!rootRepository.verifyRemoteHostFingerprint(rootKey, environmentKey, fp)) {
                    return ResolvedWorkspaceTarget.Denied("SSH_FINGERPRINT_MISMATCH", "远程主机指纹已变化，已拒绝复用旧工作区。")
                }
                return ResolvedWorkspaceTarget.RemoteHandle(
                    rootKey = root.rootKey,
                    rootAlias = root.alias,
                    hostRef = root.volumeOrHostRef,
                    relativePath = validPath,
                )
            }

            WorkspaceBackendKind.CHAT_GALLERY -> {
                return ResolvedWorkspaceTarget.Denied("GALLERY_NOT_WORKSPACE", "聊天图库原件须通过产物接口受控访问。")
            }

            WorkspaceBackendKind.ANDROID_DIRECT, WorkspaceBackendKind.UBUNTU_PROOT -> {
                val physicalBase = mount.hostPhysicalPath
                    ?: return ResolvedWorkspaceTarget.Denied("PHYSICAL_MOUNT_MISSING", "当前环境未验证该目录映射。")
                val baseDir = File(physicalBase)
                val basePath = baseDir.toPath().toAbsolutePath().normalize()
                if (!Files.isDirectory(basePath) || Files.isSymbolicLink(basePath)) {
                    return ResolvedWorkspaceTarget.Denied("ROOT_INVALID_OR_SYMLINK", "工作区根目录无效或为符号链接。")
                }

                // Walk segment-by-segment checking EVERY existing intermediate component & target for symlinks (B05-07)
                var currentPath: Path = basePath
                if (validPath.isNotEmpty()) {
                    for (segment in validPath.split('/')) {
                        val next = currentPath.resolve(segment)
                        if (Files.exists(next, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                            if (Files.isSymbolicLink(next)) {
                                return ResolvedWorkspaceTarget.Denied(
                                    code = "SYMLINK_ESCAPE_REJECTED",
                                    safeMessage = "拒绝跟随工作区内的符号链接。",
                                )
                            }
                        }
                        currentPath = next
                    }
                }
                val canonicalBase = runCatching { baseDir.canonicalFile.toPath() }.getOrElse {
                    return ResolvedWorkspaceTarget.Denied("ROOT_CANONICAL_ERROR", "无法校验工作区根边界。")
                }
                // Verify deepest existing ancestor stays strictly inside canonicalBase
                var probe: Path? = currentPath
                while (probe != null && !Files.exists(probe, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    probe = probe.parent
                }
                val existingCanonical = runCatching { probe?.toFile()?.canonicalFile?.toPath() }.getOrNull()
                if (existingCanonical == null || !existingCanonical.startsWith(canonicalBase)) {
                    return ResolvedWorkspaceTarget.Denied("BOUNDARY_ESCAPE_REJECTED", "目标路径超出已授权的工作区边界。")
                }

                return ResolvedWorkspaceTarget.LocalFile(
                    rootKey = root.rootKey,
                    rootAlias = root.alias,
                    environmentKey = environmentKey,
                    relativePath = validPath,
                    file = currentPath.toFile(),
                    backendKind = root.backendKind,
                )
            }
        }
    }

    private fun isMutatingAction(action: WorkspacePermissionAction): Boolean = action in setOf(
        WorkspacePermissionAction.CREATE,
        WorkspacePermissionAction.REPLACE,
        WorkspacePermissionAction.DELETE,
        WorkspacePermissionAction.MOVE,
        WorkspacePermissionAction.EXPORT_IN,
    )
}
