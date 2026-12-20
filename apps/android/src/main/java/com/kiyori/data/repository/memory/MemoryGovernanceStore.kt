package com.kiyori.data.repository.memory

import android.content.Context
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.kiyori.platform.util.AppLogger
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class MemoryProposalAction {
    CREATE,
    UPDATE,
    SUPERSEDE,
    MERGE,
}

@Serializable
enum class MemoryProposalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    EXPIRED,
}

/**
 * 记忆变更提案：隔离后台提取/推断与长期事实库，确保高影响变更、冲突覆盖和推断内容经用户审阅后生效。
 */
@Serializable
data class MemoryProposal(
    val proposalId: String = UUID.randomUUID().toString(),
    val action: MemoryProposalAction = MemoryProposalAction.CREATE,
    val status: MemoryProposalStatus = MemoryProposalStatus.PENDING,
    val proposedTitle: String = "",
    val proposedContent: String = "",
    val proposedCategory: String = "other",
    val proposedFolderPath: String = "",
    val proposedTags: List<String> = emptyList(),
    val proposedLibraryKind: String = MemoryLibraryPolicy.MEMORY,
    val proposedImportance: Float = 0.6f,
    val proposedCredibility: Float = 0.8f,
    val targetUuid: String? = null,
    val targetTitle: String? = null,
    val targetContentSnapshot: String? = null,
    val targetRevision: Int? = null,
    val mergeSourceUuids: List<String> = emptyList(),
    val mergeSourceTitles: List<String> = emptyList(),
    val reason: String = "",
    val sourceRef: String = "chat_extracted",
    val evidenceFingerprint: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val resolvedAtMs: Long? = null,
    val committedMemoryUuid: String? = null,
)

@Serializable
enum class MemoryActivityType {
    CREATED,
    UPDATED,
    SUPERSEDED,
    MERGED,
    ARCHIVED,
    RESTORED,
    DELETED,
    AI_DISABLED,
    AI_ENABLED,
    PROPOSAL_CREATED,
    PROPOSAL_APPROVED,
    PROPOSAL_REJECTED,
    IMPORTED,
    UNDONE,
}

/**
 * 记忆空间活动回执：真实持久化已提交的领域事实事件，支撑活动时间线、来源回溯、撤销及崩溃对账。
 */
@Serializable
data class MemoryActivityEvent(
    val eventId: String = UUID.randomUUID().toString(),
    val operationId: String = UUID.randomUUID().toString(),
    val type: MemoryActivityType = MemoryActivityType.CREATED,
    val targetUuid: String? = null,
    val targetTitle: String = "",
    val previousUuid: String? = null,
    val summary: String = "",
    val origin: String = "user_manual",
    val sourceRef: String = "",
    val targetRevision: Int? = null,
    val proposalId: String? = null,
    val reversible: Boolean = false,
    val undone: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis(),
)

@Serializable
private data class MemoryGovernanceSnapshot(
    val schemaVersion: Int = 1,
    val proposals: List<MemoryProposal> = emptyList(),
    val activities: List<MemoryActivityEvent> = emptyList(),
    val rejectedEvidenceFingerprints: List<String> = emptyList(),
)

/**
 * 每记忆空间唯一的治理与回执存储：
 * - 零 ObjectBox / Room schema 变更，独立落盘于 `filesDir/memory_governance/<space>/governance.json`
 * - 使用原子临时文件替换和空间级锁保证并发安全
 * - 通过 StateFlow 向 UI 实时投影待确认建议与活动回执
 */
class MemoryGovernanceStore private constructor(
    private val storageFile: File,
) {
    private val lock = ReentrantLock()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    private val _proposals = MutableStateFlow<List<MemoryProposal>>(emptyList())
    val proposals: StateFlow<List<MemoryProposal>> = _proposals.asStateFlow()

    private val _activities = MutableStateFlow<List<MemoryActivityEvent>>(emptyList())
    val activities: StateFlow<List<MemoryActivityEvent>> = _activities.asStateFlow()

    private val rejectedFingerprints = LinkedHashSet<String>()

    init {
        loadFromDisk()
    }

    fun pendingProposals(): List<MemoryProposal> =
        _proposals.value.filter { it.status == MemoryProposalStatus.PENDING }

    fun findProposal(proposalId: String): MemoryProposal? =
        _proposals.value.firstOrNull { it.proposalId == proposalId }

    fun findActivityByOperationId(operationId: String): MemoryActivityEvent? =
        _activities.value.firstOrNull { it.operationId == operationId }

    fun isEvidenceRejected(fingerprint: String): Boolean {
        if (fingerprint.isBlank()) return false
        return lock.withLock { fingerprint in rejectedFingerprints }
    }

    fun enqueueProposal(proposal: MemoryProposal): MemoryProposal? = lock.withLock {
        if (proposal.evidenceFingerprint.isNotBlank() && proposal.evidenceFingerprint in rejectedFingerprints) {
            return null
        }
        val current = _proposals.value
        val existingDuplicate = current.firstOrNull {
            it.status == MemoryProposalStatus.PENDING &&
                ((proposal.evidenceFingerprint.isNotBlank() && it.evidenceFingerprint == proposal.evidenceFingerprint) ||
                    (it.action == proposal.action &&
                        it.targetUuid == proposal.targetUuid &&
                        it.proposedTitle.trim() == proposal.proposedTitle.trim() &&
                        it.proposedContent.trim() == proposal.proposedContent.trim()))
        }
        if (existingDuplicate != null) {
            return existingDuplicate
        }
        val updated = (listOf(proposal) + current).take(MAX_PROPOSALS)
        _proposals.value = updated
        persistLocked()
        proposal
    }

    fun markProposalResolved(
        proposalId: String,
        status: MemoryProposalStatus,
        committedMemoryUuid: String? = null,
        recordRejectedFingerprint: Boolean = false,
    ): MemoryProposal? = lock.withLock {
        var resolved: MemoryProposal? = null
        val now = System.currentTimeMillis()
        val updated = _proposals.value.map { item ->
            if (item.proposalId == proposalId) {
                val next = item.copy(
                    status = status,
                    resolvedAtMs = now,
                    committedMemoryUuid = committedMemoryUuid ?: item.committedMemoryUuid,
                )
                resolved = next
                next
            } else {
                item
            }
        }
        val finalResolved = resolved ?: return null
        if (recordRejectedFingerprint) {
            val fp = finalResolved.evidenceFingerprint
            if (fp.isNotBlank()) {
                rejectedFingerprints.add(fp)
                while (rejectedFingerprints.size > MAX_REJECTED_FINGERPRINTS) {
                    val first = rejectedFingerprints.first()
                    rejectedFingerprints.remove(first)
                }
            }
        }
        _proposals.value = updated
        persistLocked()
        finalResolved
    }

    fun recordActivity(event: MemoryActivityEvent): MemoryActivityEvent = lock.withLock {
        val current = _activities.value
        if (event.operationId.isNotBlank() && current.any { it.operationId == event.operationId && it.type == event.type }) {
            return current.first { it.operationId == event.operationId && it.type == event.type }
        }
        val updated = (listOf(event) + current).take(MAX_ACTIVITIES)
        _activities.value = updated
        persistLocked()
        event
    }

    fun markActivityUndone(eventId: String): MemoryActivityEvent? = lock.withLock {
        var matched: MemoryActivityEvent? = null
        val updated = _activities.value.map { event ->
            if (event.eventId == eventId) {
                val next = event.copy(undone = true, reversible = false)
                matched = next
                next
            } else {
                event
            }
        }
        if (matched == null) return null
        _activities.value = updated
        persistLocked()
        matched
    }

    fun clearRejectedEvidenceFingerprints() = lock.withLock {
        rejectedFingerprints.clear()
        persistLocked()
    }

    /** One deletion batch needs one ledger write, regardless of the number of selected entries. */
    fun purgeDeletedMemoryReferences(uuids: Set<String>, byAi: Boolean) = lock.withLock {
        val now = System.currentTimeMillis()
        _proposals.value = _proposals.value.map { p ->
            if (p.targetUuid in uuids || p.committedMemoryUuid in uuids || p.mergeSourceUuids.any { it in uuids }) {
                p.copy(
                    status = if (p.status == MemoryProposalStatus.PENDING) MemoryProposalStatus.EXPIRED else p.status,
                    resolvedAtMs = p.resolvedAtMs ?: now,
                    proposedContent = "", proposedTitle = "", targetTitle = null, targetContentSnapshot = null,
                    proposedFolderPath = "", proposedTags = emptyList(), mergeSourceTitles = emptyList(), reason = "",
                )
            } else p
        }
        val events = uuids.map { uuid ->
            MemoryActivityEvent(
                type = MemoryActivityType.DELETED,
                targetUuid = uuid,
                origin = if (byAi) "ai_created" else "user_manual",
                timestampMs = now,
            )
        }
        val previous = _activities.value.map { a ->
            if (a.targetUuid in uuids || a.previousUuid in uuids) {
                a.copy(targetTitle = "", summary = "", sourceRef = "", reversible = false)
            } else a
        }
        _activities.value = (events + previous).take(MAX_ACTIVITIES)
        persistLocked()
    }

    private fun loadFromDisk() {
        lock.withLock {
            if (!storageFile.exists()) return
            runCatching {
                val raw = storageFile.readText(Charsets.UTF_8)
                if (raw.isBlank()) return
                val snapshot = json.decodeFromString<MemoryGovernanceSnapshot>(raw)
                _proposals.value = snapshot.proposals.take(MAX_PROPOSALS)
                _activities.value = snapshot.activities.take(MAX_ACTIVITIES)
                rejectedFingerprints.clear()
                rejectedFingerprints.addAll(snapshot.rejectedEvidenceFingerprints.take(MAX_REJECTED_FINGERPRINTS))
            }.onFailure { error ->
                AppLogger.w(TAG, "Failed to load memory governance store: ${error.javaClass.simpleName}")
            }
        }
    }

    private fun persistLocked() {
        runCatching {
            val parent = storageFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val payload = json.encodeToString(
                MemoryGovernanceSnapshot(
                    schemaVersion = 1,
                    proposals = _proposals.value,
                    activities = _activities.value,
                    rejectedEvidenceFingerprints = rejectedFingerprints.toList(),
                )
            )
            val tmp = File(parent, "${storageFile.name}.tmp.${System.nanoTime()}")
            tmp.writeText(payload, Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(payload, Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { error ->
            AppLogger.w(TAG, "Failed to persist memory governance store: ${error.javaClass.simpleName}")
        }
    }

    companion object {
        private const val TAG = "MemoryGovernanceStore"
        private const val MAX_PROPOSALS = 200
        private const val MAX_ACTIVITIES = 300
        private const val MAX_REJECTED_FINGERPRINTS = 500

        private val instances = ConcurrentHashMap<String, MemoryGovernanceStore>()

        fun forProfile(context: Context, profileId: String): MemoryGovernanceStore {
            val safeId = profileId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }
            val root = File(context.applicationContext.filesDir, "memory_governance/$safeId")
            val file = File(root, "governance.json")
            val cacheKey = file.absolutePath
            return instances.computeIfAbsent(cacheKey) { MemoryGovernanceStore(file) }
        }

        internal fun clearCacheForTests() {
            instances.clear()
        }
    }
}
