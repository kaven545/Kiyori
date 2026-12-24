package com.kiyori.integration.ai.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import com.kiyori.capability.engines.WorkspaceAction
import com.kiyori.capability.engines.WorkspaceOpenRequest
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface WorkspaceOpenResult {
    data class Accepted(val requestId: Long) : WorkspaceOpenResult
    data object Busy : WorkspaceOpenResult
    data class Unavailable(val reason: String) : WorkspaceOpenResult
    data object Stale : WorkspaceOpenResult
}

data class PendingWorkspaceReveal(
    val requestId: Long,
    val request: WorkspaceOpenRequest,
    val targetDirectoryPath: String,
    val highlightFileName: String?,
    val environment: String,
    val claimedByOwner: String? = null,
    val isGalleryArtifact: Boolean = false,
)

/**
 * Single-consumption, request-ID-tracked coordinator for opening/revealing/viewing/editing
 * workspace files across message delivery rows, Workbench, Changes tab, and FileManager (F06 / B05-03..04 / B05-10).
 *
 * Guarantees:
 * - Resolves stable `rootKey` via [rootPathResolver] instead of blindly concatenating logical IDs.
 * - Routes `chat_gallery` artifacts separately (`isGalleryArtifact = true`) so gallery images NEVER
 *   collide with workspace paths (B05-10).
 * - Rejects legacy `root_N` keys that lack a verified root mapping with `ROOT_RELOCATE_REQUIRED` (B05-04).
 * - Prevents A-then-B race overwrites by assigning monotonic request IDs and checking ownership.
 * - Rejects traversal or unavailable paths honestly with [WorkspaceOpenResult.Unavailable].
 */
class WorkspaceOpenCoordinator(
    private val rootPathResolver: ((rootKey: String, environmentKey: String) -> String?)? = null,
) {
    private val idSeq = AtomicLong(0L)
    private val lock = Any()

    private val _pendingReveal = MutableStateFlow<PendingWorkspaceReveal?>(null)
    val pendingReveal: StateFlow<PendingWorkspaceReveal?> = _pendingReveal.asStateFlow()

    fun submit(request: WorkspaceOpenRequest): WorkspaceOpenResult {
        val rawRootKey = request.ref.rootKey.trim()
        val env = request.ref.environmentKey.ifBlank { "android" }

        // B05-10: Gallery receipts go to gallery viewer, NEVER concatenated as workspace paths!
        if (rawRootKey == "chat_gallery" || env == "chat_gallery") {
            val galleryName = request.ref.relativePath.trim().replace('\\', '/').trimStart('/')
            if (galleryName.isEmpty() || galleryName.split('/').any { it == ".." }) {
                return WorkspaceOpenResult.Unavailable("INVALID_GALLERY_ARTIFACT")
            }
            val reqId = idSeq.incrementAndGet()
            val entry = PendingWorkspaceReveal(
                requestId = reqId,
                request = request,
                targetDirectoryPath = "chat_gallery",
                highlightFileName = galleryName.substringAfterLast('/'),
                environment = "chat_gallery",
                claimedByOwner = null,
                isGalleryArtifact = true,
            )
            synchronized(lock) { _pendingReveal.value = entry }
            return WorkspaceOpenResult.Accepted(reqId)
        }

        // B05-03 / B05-04: Resolve logical rootKey via authoritative root repository when non-absolute.
        val resolvedRoot = if (rawRootKey.startsWith("/")) {
            rawRootKey
        } else if (rawRootKey.isNotEmpty()) {
            val mapped = rootPathResolver?.invoke(rawRootKey, env)
            if (mapped.isNullOrBlank()) {
                return WorkspaceOpenResult.Unavailable("ROOT_RELOCATE_REQUIRED")
            }
            mapped
        } else {
            ""
        }

        val rootPath = resolvedRoot.trim().replace('\\', '/').trimEnd('/')
        val rawRel = request.ref.relativePath.trim().replace('\\', '/')
        val normalizedRawRel = if (rawRel.startsWith("file://", ignoreCase = true)) {
            runCatching { java.net.URI(rawRel.replace(" ", "%20")).path }.getOrNull() ?: rawRel.removePrefix("file://")
        } else {
            rawRel
        }
        val relWasAbsolute = normalizedRawRel.startsWith("/")
        val relPath = normalizedRawRel.trimStart('/')
        if (rootPath.isEmpty() && relPath.isEmpty()) {
            return WorkspaceOpenResult.Unavailable("EMPTY_PATH")
        }
        val combined = when {
            rootPath.isEmpty() -> if (relWasAbsolute || relPath.startsWith("storage/") || relPath.startsWith("sdcard/")) "/$relPath" else "/$relPath"
            relPath.isEmpty() -> rootPath
            else -> "$rootPath/$relPath"
        }
        if (combined.split('/').any { it == ".." }) {
            return WorkspaceOpenResult.Unavailable("PATH_TRAVERSAL_REJECTED")
        }

        val isDirectoryTarget = request.action == WorkspaceAction.BROWSE ||
            relPath.isEmpty() ||
            (env == "android" && runCatching { File(combined).isDirectory }.getOrDefault(false))

        val targetDir: String
        val highlightName: String?
        if (isDirectoryTarget) {
            targetDir = combined
            highlightName = null
        } else {
            val idx = combined.lastIndexOf('/')
            targetDir = if (idx > 0) combined.substring(0, idx) else "/"
            highlightName = if (idx >= 0) combined.substring(idx + 1).takeIf { it.isNotBlank() } else null
        }

        val reqId = idSeq.incrementAndGet()
        val entry = PendingWorkspaceReveal(
            requestId = reqId,
            request = request,
            targetDirectoryPath = targetDir,
            highlightFileName = highlightName,
            environment = env,
            claimedByOwner = null,
            isGalleryArtifact = false,
        )
        synchronized(lock) {
            _pendingReveal.value = entry
        }
        return WorkspaceOpenResult.Accepted(reqId)
    }

    fun tryClaim(requestId: Long, ownerId: String): PendingWorkspaceReveal? = synchronized(lock) {
        val current = _pendingReveal.value ?: return null
        if (current.requestId != requestId) return null
        if (current.claimedByOwner != null && current.claimedByOwner != ownerId) return null
        val claimed = current.copy(claimedByOwner = ownerId)
        _pendingReveal.value = claimed
        claimed
    }

    fun owns(requestId: Long, ownerId: String): Boolean = synchronized(lock) {
        val current = _pendingReveal.value
        current != null && current.requestId == requestId && current.claimedByOwner == ownerId
    }

    fun releaseIfOwner(requestId: Long, ownerId: String): Boolean = synchronized(lock) {
        val current = _pendingReveal.value ?: return false
        if (current.requestId != requestId || current.claimedByOwner != ownerId) return false
        _pendingReveal.value = null
        true
    }

    fun clearAll() = synchronized(lock) {
        _pendingReveal.value = null
    }
}

internal val LocalWorkspaceOpenCoordinator = staticCompositionLocalOf<WorkspaceOpenCoordinator?> { null }
internal val LocalWorkspaceOpenRequestHandler = staticCompositionLocalOf<((WorkspaceOpenRequest) -> WorkspaceOpenResult)?> { null }
