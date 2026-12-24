package com.kiyori.data.engines

import com.kiyori.capability.engines.WorkspaceBackendKind
import com.kiyori.capability.engines.WorkspacePathValidator
import com.kiyori.capability.engines.WorkspaceRootMount
import com.kiyori.capability.engines.WorkspaceRootRecord
import com.kiyori.capability.engines.WorkspaceSnapshot
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Authoritative owner for stable workspace root identities (`rootKey`) and verified mounts
 * (Chapter 05.2 & 08.2 / F05 / B05-03 / B05-05 / B05-09 / B05-11).
 *
 * Key guarantees:
 * - Reordering or removing root 0 NEVER alters the `rootKey` of remaining roots.
 * - Explicit empty workspace (`explicitlyEmpty = true`) NEVER falls back to a broader default root.
 * - Nested roots match the longest verified mount prefix and apply the strictest permission boundary
 *   (a writable parent root CANNOT bypass a read-only child root).
 * - SSH remote roots verify host fingerprint before reuse.
 */
class WorkspaceRootRepository(
    private val runtimeSupportDao: RuntimeSupportDao? = null,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) {
    private val recordsByKey = ConcurrentHashMap<String, WorkspaceRootRecord>()
    private val mountsByKeyAndEnv = ConcurrentHashMap<String, WorkspaceRootMount>()
    private val explicitEmptyChats = ConcurrentHashMap.newKeySet<String>()

    suspend fun registerRoot(
        ownerScopeRef: String,
        alias: String,
        backendKind: WorkspaceBackendKind,
        environmentKey: String,
        verifiedDisplayPath: String,
        hostPhysicalPath: String?,
        volumeOrHostRef: String,
        readOnly: Boolean = false,
        hostFingerprint: String? = null,
        existingRootKey: String? = null,
    ): WorkspaceRootRecord {
        val rootKey = existingRootKey?.takeIf { it.isNotBlank() } ?: WorkspacePathValidator.generateStableRootKey()
        val now = clockMillis()
        val record = WorkspaceRootRecord(
            rootKey = rootKey,
            alias = alias,
            ownerScopeRef = ownerScopeRef,
            backendKind = backendKind,
            volumeOrHostRef = volumeOrHostRef,
            revision = 1L,
            readOnly = readOnly,
            active = true,
        )
        recordsByKey[rootKey] = record
        mountsByKeyAndEnv["$rootKey|$environmentKey"] = WorkspaceRootMount(
            rootKey = rootKey,
            environmentKey = environmentKey,
            mountRevision = 1L,
            verifiedDisplayPath = verifiedDisplayPath,
            hostPhysicalPath = hostPhysicalPath,
            writable = !readOnly,
            hostFingerprint = hostFingerprint,
        )
        runtimeSupportDao?.let { dao ->
            if (dao.getWorkspaceRoot(rootKey) == null) {
                dao.insertWorkspaceRoot(
                    WorkspaceRootEntity(
                        rootKey = rootKey,
                        ownerScopeRef = ownerScopeRef,
                        backendKind = backendKind.name,
                        locatorRef = "loc_$rootKey",
                        volumeOrHostRef = volumeOrHostRef,
                        revision = 1L,
                        state = "ACTIVE",
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
            }
        }
        return record
    }

    fun getRoot(rootKey: String): WorkspaceRootRecord? = recordsByKey[rootKey]?.takeIf { it.active }

    fun getMount(rootKey: String, environmentKey: String): WorkspaceRootMount? =
        mountsByKeyAndEnv["$rootKey|$environmentKey"]

    fun getAnyMount(rootKey: String): WorkspaceRootMount? =
        mountsByKeyAndEnv.values.firstOrNull { it.rootKey == rootKey }

    /**
     * Returns an existing active root registered for the same `(environmentKey, canonicalPhysicalPath)`,
     * or registers a new stable random `rootKey` if none exists yet. Guarantees stable IDs across
     * multiple tool calls and root list reorderings (F06).
     */
    @Synchronized
    fun getOrRegisterLocalRootSync(
        ownerScopeRef: String,
        alias: String,
        backendKind: WorkspaceBackendKind,
        environmentKey: String,
        verifiedDisplayPath: String,
        hostPhysicalPath: String,
        volumeOrHostRef: String = "primary",
        readOnly: Boolean = false,
    ): WorkspaceRootRecord {
        val normPhysical = normalizePosix(hostPhysicalPath)
        val existingMount = mountsByKeyAndEnv.values.firstOrNull { mount ->
            mount.environmentKey == environmentKey &&
                normalizePosix(mount.hostPhysicalPath ?: mount.verifiedDisplayPath) == normPhysical &&
                getRoot(mount.rootKey) != null
        }
        if (existingMount != null) {
            getRoot(existingMount.rootKey)?.let { return it }
        }
        val rootKey = WorkspacePathValidator.generateStableRootKey()
        val record = WorkspaceRootRecord(
            rootKey = rootKey,
            alias = alias,
            ownerScopeRef = ownerScopeRef,
            backendKind = backendKind,
            volumeOrHostRef = volumeOrHostRef,
            revision = 1L,
            readOnly = readOnly,
            active = true,
        )
        recordsByKey[rootKey] = record
        mountsByKeyAndEnv["$rootKey|$environmentKey"] = WorkspaceRootMount(
            rootKey = rootKey,
            environmentKey = environmentKey,
            mountRevision = 1L,
            verifiedDisplayPath = verifiedDisplayPath,
            hostPhysicalPath = normPhysical,
            writable = !readOnly,
            hostFingerprint = null,
        )
        return record
    }

    /**
     * Resolves an authoritative host absolute path for [WorkspaceOpenCoordinator] by `rootKey`.
     */
    fun resolveHostAbsolutePath(rootKey: String): String? {
        if (getRoot(rootKey) == null) return null
        val mount = getAnyMount(rootKey) ?: return null
        return mount.hostPhysicalPath?.takeIf { it.isNotBlank() }
            ?: mount.verifiedDisplayPath.takeIf { it.startsWith("/") }
    }

    suspend fun revokeRoot(rootKey: String) {
        val prev = recordsByKey[rootKey] ?: return
        recordsByKey[rootKey] = prev.copy(active = false, revision = prev.revision + 1L)
        mountsByKeyAndEnv.keys.removeIf { it.startsWith("$rootKey|") }
        runtimeSupportDao?.updateWorkspaceRootStateCas(
            rootKey = rootKey,
            expectedRevision = prev.revision,
            nextState = "REVOKED",
            updatedAt = clockMillis(),
        )
    }

    /** Marks a chat as explicitly configured with ZERO workspace roots (B05-11). */
    fun setExplicitlyEmpty(chatId: String, empty: Boolean) {
        if (empty) explicitEmptyChats.add(chatId) else explicitEmptyChats.remove(chatId)
    }

    fun isExplicitlyEmpty(chatId: String): Boolean = chatId in explicitEmptyChats

    /**
     * Verifies SSH remote host fingerprint before reusing a remote root (B05-09).
     */
    fun verifyRemoteHostFingerprint(rootKey: String, environmentKey: String, currentFingerprint: String): Boolean {
        val record = getRoot(rootKey) ?: return false
        if (record.backendKind != WorkspaceBackendKind.SSH_REMOTE) return true
        val mount = getMount(rootKey, environmentKey) ?: return false
        val expected = mount.hostFingerprint?.takeIf { it.isNotBlank() } ?: return false
        return expected == currentFingerprint
    }

    /**
     * Resolves an absolute path inside [environmentKey] by longest verified mount prefix,
     * enforcing nested-root strictest-boundary semantics (B05-05): if a child root is read-only
     * inside a writable parent root, the child root wins!
     */
    fun matchLongestVerifiedMount(
        absolutePath: String,
        environmentKey: String,
    ): Pair<WorkspaceRootRecord, String>? {
        val normTarget = normalizePosix(absolutePath)
        val candidates = mountsByKeyAndEnv.values
            .filter { it.environmentKey == environmentKey }
            .mapNotNull { mount ->
                val record = getRoot(mount.rootKey) ?: return@mapNotNull null
                val base = normalizePosix(mount.hostPhysicalPath ?: mount.verifiedDisplayPath)
                when {
                    normTarget == base -> Triple(record, base.length, "")
                    normTarget.startsWith("$base/") -> Triple(record, base.length, normTarget.removePrefix("$base/"))
                    else -> null
                }
            }
        if (candidates.isEmpty()) return null
        val maxLen = candidates.maxOf { it.second }
        val deepest = candidates.filter { it.second == maxLen }
        // If two distinct root identities claim the exact same path -> ambiguous, refuse!
        if (deepest.map { it.first.rootKey }.distinct().size > 1) return null
        val winner = deepest.first()
        return winner.first to winner.third
    }

    /**
     * Checks whether a relative path under [parentRootKey] enters a more-specific nested root
     * whose policy is stricter (e.g. read-only child under writable parent, B05-05).
     */
    fun findMostSpecificBoundaryFor(
        rootKey: String,
        environmentKey: String,
        relativePath: String,
    ): WorkspaceRootRecord? {
        val parentMount = getMount(rootKey, environmentKey) ?: return getRoot(rootKey)
        val base = normalizePosix(parentMount.hostPhysicalPath ?: parentMount.verifiedDisplayPath)
        val combined = if (relativePath.isEmpty()) base else "$base/$relativePath"
        return matchLongestVerifiedMount(combined, environmentKey)?.first ?: getRoot(rootKey)
    }

    fun freezeSnapshot(
        chatId: String,
        orderedRootKeys: List<String>,
        activeRootKey: String? = orderedRootKeys.firstOrNull(),
    ): WorkspaceSnapshot {
        if (isExplicitlyEmpty(chatId)) {
            return WorkspaceSnapshot(
                chatId = chatId,
                roots = emptyList(),
                activeRootKey = null,
                legacyAliasMap = emptyMap(),
                explicitlyEmpty = true,
                fingerprint = "empty:$chatId",
                frozenAtMillis = clockMillis(),
            )
        }
        val activeRoots = orderedRootKeys.mapNotNull { getRoot(it) }
        val legacyAliases = activeRoots.mapIndexed { index, r -> "root_$index" to r.rootKey }.toMap()
        val fpRaw = activeRoots.joinToString("|") { "${it.rootKey}@${it.revision}:${it.readOnly}" }
        val fp = MessageDigest.getInstance("SHA-256")
            .digest(fpRaw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return WorkspaceSnapshot(
            chatId = chatId,
            roots = activeRoots,
            activeRootKey = activeRootKey?.takeIf { key -> activeRoots.any { it.rootKey == key } },
            legacyAliasMap = legacyAliases,
            explicitlyEmpty = false,
            fingerprint = fp,
            frozenAtMillis = clockMillis(),
        )
    }

    private fun normalizePosix(raw: String): String {
        val cleaned = raw.trim().replace('\\', '/').replace(Regex("/+"), "/")
        return if (cleaned.length > 1) cleaned.trimEnd('/') else cleaned
    }
}
