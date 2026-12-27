package com.kiyori.data.imageprocessing

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class DraftSummary(
    val documentId: String,
    val version: SavedDraftVersion,
    val name: String,
    val revision: Long,
    val width: Int,
    val height: Int,
    val layerCount: Int,
    val updatedAtMs: Long,
    val thumbnailFile: File?,
    val missingAssetCount: Int,
)

internal data class CorruptedDraftInfo(
    val documentId: String,
    val fileName: String,
    val reason: String,
    val hasBackup: Boolean,
)

internal data class DraftListResult(
    val drafts: List<DraftSummary>,
    val corrupted: List<CorruptedDraftInfo>,
)

internal sealed interface DraftLoadResult {
    data class Success(val document: ImageEditorDocument, val recoveredFromBackup: Boolean = false) : DraftLoadResult
    data object NotFound : DraftLoadResult
    data class UnsupportedSchema(val documentId: String, val foundVersion: Int) : DraftLoadResult
    data class Corrupted(val info: CorruptedDraftInfo) : DraftLoadResult
}

@Serializable
internal data class BatchExportLedger(
    val batchId: String,
    val paramsFingerprint: String = "",
    val publishedItemIds: Set<String> = emptySet(),
    val inFlightItemId: String? = null,
    val uncertainItemIds: Set<String> = emptySet(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Serializable
internal data class PersistedBatchItem(
    val id: String,
    val asset: EditorAsset,
    val exportedToGallery: Boolean = false,
    val exportedTargetUri: String? = null,
    val uncertainPublish: Boolean = false,
)

@Serializable
internal data class PersistedBatchQueue(
    val batchId: String,
    val paramsFingerprint: String = "",
    val items: List<PersistedBatchItem> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis(),
)

internal data class SavedDraftVersion(
    val documentId: String,
    val revision: Long,
    val persistGeneration: Long,
    val contentHash: String,
)

internal fun ImageEditorDocument.savedVersion() =
    SavedDraftVersion(documentId, revision, persistGeneration, contentHash())

private class StoreCoordinator {
    val lock = Any()
    val lastSavedVersions = HashMap<String, SavedDraftVersion>()
    val tombstones = HashSet<String>()
    val activeAssetLeases = ConcurrentHashMap<String, Set<String>>()
}

/**
 * 本地持久草稿与受管素材仓库（位于 filesDir，不放临时 cacheDir）。
 * 保障：按规范目录根共享并发协调器、原子写（.tmp + fsync + .json.bak + ATOMIC_MOVE）、
 * 修订与写入代际单调保护、墓碑防复活、未知未来 schema 安全拒绝、符号链接与路径越界拒绝，
 * 以及覆盖草稿、水印预设、批量队列与活跃 session lease 的素材垃圾回收。
 */
internal class ImageDraftStore(
    val draftsDir: File,
    val assetsDir: File,
    val presetsDir: File,
) {
    private val coordinator: StoreCoordinator = sharedCoordinatorFor(draftsDir, assetsDir, presetsDir)
    private val lock: Any get() = coordinator.lock
    private val lastSavedVersions: HashMap<String, SavedDraftVersion> get() = coordinator.lastSavedVersions
    private val tombstones: HashSet<String> get() = coordinator.tombstones
    private val activeAssetLeases: ConcurrentHashMap<String, Set<String>> get() = coordinator.activeAssetLeases

    companion object {
        private val coordinators = ConcurrentHashMap<String, StoreCoordinator>()

        private fun sharedCoordinatorFor(draftsDir: File, assetsDir: File, presetsDir: File): StoreCoordinator {
            val key = listOf(draftsDir, assetsDir, presetsDir).joinToString("|") { dir ->
                runCatching { dir.canonicalFile.path }.getOrElse { dir.absolutePath }
            }
            return coordinators.computeIfAbsent(key) { StoreCoordinator() }
        }
    }

    fun acquireAssetLease(leaseId: String, assetIds: Set<String>) {
        activeAssetLeases[leaseId] = assetIds
    }

    fun releaseAssetLease(leaseId: String) {
        activeAssetLeases.remove(leaseId)
    }

    fun resolveAssetFile(asset: EditorAsset): File {
        val safeName = requireSafeFileName(asset.relativePath)
        val file = File(assetsDir, safeName)
        ensureContained(assetsDir, file)
        return file
    }

    fun listDrafts(): DraftListResult = synchronized(lock) {
        if (!draftsDir.isDirectory) return DraftListResult(emptyList(), emptyList())
        val summaries = mutableListOf<DraftSummary>()
        val corrupted = mutableListOf<CorruptedDraftInfo>()
        val entries = draftsDir.listFiles().orEmpty()
        entries.filter { it.isFile && it.extension == "json" }
            .forEach { file ->
                val idGuess = file.nameWithoutExtension
                when (val decoded = decodeDraftFile(file, idGuess)) {
                    is DraftLoadResult.Success -> summaries += toSummary(decoded.document)
                    is DraftLoadResult.UnsupportedSchema -> corrupted += CorruptedDraftInfo(
                        documentId = idGuess,
                        fileName = file.name,
                        reason = "草稿版本（v${decoded.foundVersion}）高于当前编辑器支持版本（v$CURRENT_IMAGE_EDITOR_SCHEMA_VERSION），已保留原文件未覆盖。",
                        hasBackup = false,
                    )
                    is DraftLoadResult.Corrupted -> {
                        val bak = backupFile(idGuess)
                        if (bak.isFile) {
                            when (val bakDecoded = decodeDraftFile(bak, idGuess)) {
                                is DraftLoadResult.Success -> {
                                    summaries += toSummary(bakDecoded.document)
                                    corrupted += decoded.info.copy(hasBackup = true)
                                }
                                else -> corrupted += decoded.info.copy(hasBackup = false)
                            }
                        } else {
                            corrupted += decoded.info
                        }
                    }
                    DraftLoadResult.NotFound -> Unit
                }
            }
        // 主件缺失时也须能明确恢复备份，不把备份当作普通主件直接编辑。
        entries.filter { it.isFile && it.name.endsWith(".json.bak") }.forEach { bak ->
            val id = bak.name.removeSuffix(".json.bak")
            if (Files.notExists(draftFile(id).toPath(), NOFOLLOW_LINKS) &&
                decodeDraftFile(bak, id) is DraftLoadResult.Success
            ) {
                corrupted += CorruptedDraftInfo(id, bak.name, "草稿主文件缺失，可以从备份恢复。", true)
            }
        }
        DraftListResult(
            drafts = summaries.sortedByDescending { it.updatedAtMs },
            corrupted = corrupted.sortedBy { it.fileName },
        )
    }

    fun loadDraft(documentId: String): DraftLoadResult = synchronized(lock) {
        val safeId = requireSafeId(documentId)
        val main = draftFile(safeId)
        val bak = backupFile(safeId)
        if (!main.isFile && !bak.isFile) return DraftLoadResult.NotFound

        if (main.isFile) {
            val primary = decodeDraftFile(main, safeId)
            when (primary) {
                is DraftLoadResult.Success -> {
                    recordLoadedVersion(primary.document)
                    return primary
                }
                is DraftLoadResult.UnsupportedSchema -> return primary
                else -> {
                    if (bak.isFile) {
                        val recovered = decodeDraftFile(bak, safeId)
                        if (recovered is DraftLoadResult.Success) {
                            return recovered.copy(recoveredFromBackup = true)
                        }
                    }
                    return primary
                }
            }
        }
        val recovered = decodeDraftFile(bak, safeId)
        return if (recovered is DraftLoadResult.Success) recovered.copy(recoveredFromBackup = true) else recovered
    }

    private fun recordLoadedVersion(doc: ImageEditorDocument) {
        val current = lastSavedVersions[doc.documentId]
        val incoming = doc.savedVersion()
        if (current == null ||
            incoming.revision > current.revision ||
            (incoming.revision == current.revision && incoming.persistGeneration >= current.persistGeneration)
        ) {
            lastSavedVersions[doc.documentId] = incoming
        }
    }

    /** 无前版只允许新建。编辑窗口必须携带自己最后确认的版本，不能借用共享缓存。 */
    fun saveDraft(document: ImageEditorDocument): Boolean = saveIfCurrent(null, document)

    private fun matchesLocked(
        safeId: String,
        expected: SavedDraftVersion?,
        retry: ImageEditorDocument? = null,
    ): Boolean {
        if (safeId in tombstones) return false
        val target = draftFile(safeId)
        val bak = backupFile(safeId)
        ensureContained(draftsDir, target)
        ensureContained(draftsDir, bak)
        if (Files.notExists(target.toPath(), NOFOLLOW_LINKS)) {
            return expected == null && safeId !in lastSavedVersions && Files.notExists(bak.toPath(), NOFOLLOW_LINKS)
        }
        if (!target.isFile) return false
        val existing = decodeDraftFile(target, safeId)
        if (existing is DraftLoadResult.UnsupportedSchema) {
            throw IllegalStateException("磁盘草稿版本（v${existing.foundVersion}）高于当前版本，拒绝覆盖。")
        }
        if (existing !is DraftLoadResult.Success || existing.document.savedVersion() != expected) return false
        // 视觉摘要不包含导出记账和时间。同代重试只有整份持久化文档一致才算成功。
        if (retry != null && existing.document != retry) return false
        val recorded = lastSavedVersions[safeId]
        return recorded == null || recorded == expected
    }

    fun isCurrent(expected: SavedDraftVersion): Boolean = synchronized(lock) {
        matchesLocked(requireSafeId(expected.documentId), expected)
    }

    fun saveIfCurrent(
        expected: SavedDraftVersion?,
        document: ImageEditorDocument,
        thumbnail: Bitmap? = null,
    ): Boolean = synchronized(lock) {
        val safeId = requireSafeId(document.documentId)
        if (hasPendingDraftFiles(safeId)) return false
        val normalized = document.copy(schemaVersion = CURRENT_IMAGE_EDITOR_SCHEMA_VERSION)
        val incoming = normalized.savedVersion()
        if (incoming.revision < 0L || incoming.persistGeneration < 0L) return false
        if (expected != null) {
            if (incoming.revision < expected.revision) return false
            if (incoming.revision == expected.revision && incoming.persistGeneration <= expected.persistGeneration) {
                return incoming == expected && matchesLocked(safeId, expected, retry = normalized)
            }
        }
        if (!matchesLocked(safeId, expected)) return false

        if (!draftsDir.isDirectory && !draftsDir.mkdirs()) {
            throw IllegalStateException("无法创建图片草稿目录。")
        }
        val target = draftFile(safeId)
        val bak = backupFile(safeId)
        if (!Files.notExists(bak.toPath(), NOFOLLOW_LINKS) &&
            (!bak.isFile || decodeDraftFile(bak, safeId) is DraftLoadResult.UnsupportedSchema)
        ) return false

        val encoded = imageEditorJson.encodeToString(normalized)
        withDraftTemp(target) { tmp -> atomicWriteText(tmp, target, bak, encoded) }
        lastSavedVersions[safeId] = incoming

        if (thumbnail != null && !thumbnail.isRecycled) {
            val thumbTarget = thumbFile(safeId)
            runCatching {
                withDraftTemp(thumbTarget) { thumbTmp ->
                    FileOutputStream(thumbTmp).use { fos ->
                        check(thumbnail.compress(Bitmap.CompressFormat.PNG, 90, fos))
                        fos.flush()
                        runCatching { fos.fd.sync() }
                    }
                    moveAtomicOrReplace(thumbTmp, thumbTarget)
                }
            }
        }
        true
    }

    fun deleteIfCurrent(documentId: String, expected: SavedDraftVersion?): Boolean = synchronized(lock) {
        val safeId = requireSafeId(documentId)
        if (hasPendingDraftFiles(safeId) || !matchesLocked(safeId, expected)) return false
        val main = draftFile(safeId)
        val bak = backupFile(safeId)
        val thumb = thumbFile(safeId)
        // 先确认附属文件都能识别。新建尚未写入时，只允许确认缺失，不接管遗留文件。
        val files = listOf(thumb, bak, main).filterNot { Files.notExists(it.toPath(), NOFOLLOW_LINKS) }
        if (expected == null && files.isNotEmpty()) return false
        if (files.any { !Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS) }) return false
        if (bak in files && decodeDraftFile(bak, safeId) !is DraftLoadResult.Success) return false
        if (files.any { !it.delete() }) return false
        tombstones.add(safeId)
        lastSavedVersions.remove(safeId)
        true
    }

    fun restoreFromBackup(documentId: String): ImageEditorDocument? = synchronized(lock) {
        val safeId = requireSafeId(documentId)
        val bak = backupFile(safeId)
        val target = draftFile(safeId)
        if (safeId in tombstones || !bak.isFile || hasPendingDraftFiles(safeId)) return null
        listOf(target, bak).forEach { ensureContained(draftsDir, it) }
        // 仅修复已损坏或缺失的主件。若另一个窗口已提交有效草稿，旧恢复按钮不再生效。
        if (!Files.notExists(target.toPath(), NOFOLLOW_LINKS) &&
            (!target.isFile || !target.canRead() || decodeDraftFile(target, safeId) !is DraftLoadResult.Corrupted)
        ) return null
        val decoded = decodeDraftFile(bak, safeId) as? DraftLoadResult.Success ?: return null
        val prior = lastSavedVersions[safeId]
        val restored = decoded.document.copy(
            revision = Math.incrementExact(maxOf(decoded.document.revision, prior?.revision ?: 0L)),
            persistGeneration = Math.incrementExact(maxOf(decoded.document.persistGeneration, prior?.persistGeneration ?: 0L)),
            updatedAtMs = System.currentTimeMillis(),
        )
        // 不能把损坏的主件轮换到仅存的可读备份上。
        withDraftTemp(target) { tmp -> atomicWriteText(tmp, target, null, imageEditorJson.encodeToString(restored)) }
        recordLoadedVersion(restored)
        restored
    }

    sealed class AssetReferenceScanResult {
        data class Complete(
            val protectedIds: Set<String>,
            val protectedNames: Set<String>
        ) : AssetReferenceScanResult()

        data class Incomplete(
            val blockingSources: List<String>,
            val reason: String
        ) : AssetReferenceScanResult()

        data class UnsupportedSchema(
            val documentId: String,
            val schemaVersion: Int
        ) : AssetReferenceScanResult()
    }

    data class AssetGcResult(
        val deletedCount: Int,
        val scanResult: AssetReferenceScanResult
    )

    sealed class AuxiliaryStoreLoadResult<out T> {
        data object Absent : AuxiliaryStoreLoadResult<Nothing>()
        data class Loaded<T>(val value: T, val recoveredFromBackup: Boolean = false) : AuxiliaryStoreLoadResult<T>()
        data class Corrupted(val sourceName: String, val reason: String) : AuxiliaryStoreLoadResult<Nothing>()
    }

    /**
     * 安全清理未被引用的私有素材：仅当全部草稿、水印预设、持久化批量队列均被完整扫描且无
     * 损坏/不可读/未知高版本清单时才执行删除；引用图不完整时保守跳过删除并返回 0（R3-18）。
     */
    fun gcUnusedAssets(extraProtectedAssetIds: Set<String> = emptySet()): Int =
        gcUnusedAssetsDetailed(extraProtectedAssetIds).deletedCount

    fun gcUnusedAssetsDetailed(extraProtectedAssetIds: Set<String> = emptySet()): AssetGcResult = synchronized(lock) {
        if (!assetsDir.isDirectory) {
            return AssetGcResult(0, AssetReferenceScanResult.Complete(emptySet(), emptySet()))
        }
        val scanResult = scanReferencedAssetsLocked(extraProtectedAssetIds)
        if (scanResult !is AssetReferenceScanResult.Complete) {
            return AssetGcResult(0, scanResult)
        }
        var deleted = 0
        assetsDir.listFiles().orEmpty().forEach { file ->
            if (!file.isFile || Files.isSymbolicLink(file.toPath())) return@forEach
            val baseId = file.nameWithoutExtension
            if (file.name !in scanResult.protectedNames && baseId !in scanResult.protectedIds) {
                if (file.delete()) deleted++
            }
        }
        AssetGcResult(deleted, scanResult)
    }

    internal fun scanReferencedAssetsLocked(
        extraProtectedAssetIds: Set<String> = emptySet()
    ): AssetReferenceScanResult {
        val protectedNames = HashSet<String>()
        val protectedIds = HashSet<String>(extraProtectedAssetIds)
        val blockingSources = mutableListOf<String>()
        activeAssetLeases.values.forEach { protectedIds.addAll(it) }

        // 1. 保护所有已保存草稿及其备份引用的素材；任何损坏/不可读清单都代表引用图不完整，
        // 严禁把“解码失败”等同于“无引用”而永久删除可恢复素材（R3-18）。
        if (!Files.notExists(draftsDir.toPath(), NOFOLLOW_LINKS)) {
            val draftFiles = draftsDir.listFiles()
            if (draftFiles == null) {
                return AssetReferenceScanResult.Incomplete(
                    blockingSources = listOf(draftsDir.name),
                    reason = "Failed to list drafts directory for asset GC"
                )
            }
            // 扫描与保存共用目录锁。此时仍在目录里的新旧暂存件可能独占素材，不能靠解析半写文件判断引用。
            val pending = draftFiles.map { it.name }.filter { name ->
                name.endsWith(".json.tmp") || (name.startsWith('.') && ".json." in name && name.endsWith(".tmp"))
            }
            if (pending.isNotEmpty()) {
                return AssetReferenceScanResult.Incomplete(pending, "存在未确认的草稿暂存文件。")
            }
            draftFiles
                .filter { it.isFile && (it.name.endsWith(".json") || it.name.endsWith(".json.bak")) }
                .forEach { file ->
                    val idGuess = file.name.removeSuffix(".bak").removeSuffix(".json")
                    when (val decoded = decodeDraftFile(file, idGuess)) {
                        is DraftLoadResult.Success -> {
                            val doc = decoded.document
                            doc.assets.values.forEach { asset ->
                                protectedIds.add(asset.assetId)
                                protectedNames.add(asset.relativePath)
                            }
                            doc.referencedAssetIds().forEach { protectedIds.add(it) }
                        }
                        is DraftLoadResult.UnsupportedSchema -> {
                            return AssetReferenceScanResult.UnsupportedSchema(
                                documentId = decoded.documentId,
                                schemaVersion = decoded.foundVersion
                            )
                        }
                        is DraftLoadResult.Corrupted -> {
                            blockingSources.add(file.name)
                        }
                        is DraftLoadResult.NotFound -> Unit
                    }
                }
        }

        // 2. 保护所有图片水印预设引用的素材（F06 / R3-18）
        when (val presetsLoad = loadWatermarkPresetsStrictLocked()) {
            is AuxiliaryStoreLoadResult.Loaded -> {
                if (presetsLoad.recoveredFromBackup) {
                    blockingSources.add("watermark_presets.json")
                }
                presetsLoad.value.forEach { preset ->
                    preset.spec.imageAssetId?.let { protectedIds.add(it) }
                    preset.imageAsset?.let { asset ->
                        protectedIds.add(asset.assetId)
                        protectedNames.add(asset.relativePath)
                    }
                }
            }
            is AuxiliaryStoreLoadResult.Corrupted -> {
                blockingSources.add(presetsLoad.sourceName)
            }
            AuxiliaryStoreLoadResult.Absent -> Unit
        }

        // 3. 保护持久化批量队列中的素材（F32 / R3-18）
        when (val queueLoad = loadBatchQueueStrictLocked()) {
            is AuxiliaryStoreLoadResult.Loaded -> {
                if (queueLoad.recoveredFromBackup) {
                    blockingSources.add("batch_queue.json")
                }
                queueLoad.value.items.forEach { item ->
                    protectedIds.add(item.asset.assetId)
                    protectedNames.add(item.asset.relativePath)
                }
            }
            is AuxiliaryStoreLoadResult.Corrupted -> {
                blockingSources.add(queueLoad.sourceName)
            }
            AuxiliaryStoreLoadResult.Absent -> Unit
        }

        if (blockingSources.isNotEmpty()) {
            return AssetReferenceScanResult.Incomplete(
                blockingSources = blockingSources.distinct(),
                reason = "Skipping destructive asset GC because reference graph is incomplete (${blockingSources.distinct().joinToString()})"
            )
        }
        return AssetReferenceScanResult.Complete(protectedIds, protectedNames)
    }

    private fun loadWatermarkPresetsStrictLocked(): AuxiliaryStoreLoadResult<List<WatermarkPreset>> {
        val file = File(presetsDir, "watermark_presets.json")
        val bak = File(presetsDir, "watermark_presets.json.bak")
        if (file.isFile) {
            val primary = runCatching {
                imageEditorJson.decodeFromString<List<WatermarkPreset>>(file.readText(Charsets.UTF_8))
            }
            if (primary.isSuccess) {
                return AuxiliaryStoreLoadResult.Loaded(primary.getOrThrow(), recoveredFromBackup = false)
            }
            if (bak.isFile) {
                val backup = runCatching {
                    imageEditorJson.decodeFromString<List<WatermarkPreset>>(bak.readText(Charsets.UTF_8))
                }
                if (backup.isSuccess) {
                    return AuxiliaryStoreLoadResult.Loaded(backup.getOrThrow(), recoveredFromBackup = true)
                }
            }
            return AuxiliaryStoreLoadResult.Corrupted(
                sourceName = file.name,
                reason = primary.exceptionOrNull()?.message ?: "Corrupted watermark_presets.json"
            )
        }
        if (bak.isFile) {
            return runCatching {
                AuxiliaryStoreLoadResult.Loaded(
                    imageEditorJson.decodeFromString<List<WatermarkPreset>>(bak.readText(Charsets.UTF_8)),
                    recoveredFromBackup = true
                )
            }.getOrElse {
                AuxiliaryStoreLoadResult.Corrupted(bak.name, it.message ?: "Corrupted watermark_presets.json.bak")
            }
        }
        return AuxiliaryStoreLoadResult.Absent
    }

    fun loadWatermarkPresets(): List<WatermarkPreset> = synchronized(lock) {
        when (val result = loadWatermarkPresetsStrictLocked()) {
            is AuxiliaryStoreLoadResult.Loaded -> result.value
            else -> emptyList()
        }
    }

    fun saveWatermarkPreset(preset: WatermarkPreset): List<WatermarkPreset> = synchronized(lock) {
        presetsDir.mkdirs()
        val current = loadWatermarkPresets().filterNot { it.id == preset.id } + preset
        val target = File(presetsDir, "watermark_presets.json")
        val bak = File(presetsDir, "watermark_presets.json.bak")
        val tmp = File(presetsDir, "watermark_presets.json.tmp")
        atomicWriteText(tmp, target, bak, imageEditorJson.encodeToString(current))
        current
    }

    fun deleteWatermarkPreset(presetId: String): List<WatermarkPreset> = synchronized(lock) {
        presetsDir.mkdirs()
        val current = loadWatermarkPresets().filterNot { it.id == presetId }
        val target = File(presetsDir, "watermark_presets.json")
        val bak = File(presetsDir, "watermark_presets.json.bak")
        val tmp = File(presetsDir, "watermark_presets.json.tmp")
        atomicWriteText(tmp, target, bak, imageEditorJson.encodeToString(current))
        current
    }

    fun loadBatchLedger(batchId: String): BatchExportLedger? = synchronized(lock) {
        val safeId = requireSafeId(batchId)
        val file = File(presetsDir, "batch-ledger-$safeId.json")
        if (!file.isFile) return null
        runCatching { imageEditorJson.decodeFromString<BatchExportLedger>(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun saveBatchLedger(ledger: BatchExportLedger) = synchronized(lock) {
        presetsDir.mkdirs()
        val safeId = requireSafeId(ledger.batchId)
        val target = File(presetsDir, "batch-ledger-$safeId.json")
        val bak = File(presetsDir, "batch-ledger-$safeId.json.bak")
        val tmp = File(presetsDir, "batch-ledger-$safeId.json.tmp")
        atomicWriteText(tmp, target, bak, imageEditorJson.encodeToString(ledger))
    }

    private fun loadBatchQueueStrictLocked(): AuxiliaryStoreLoadResult<PersistedBatchQueue> {
        val file = File(presetsDir, "batch_queue.json")
        val bak = File(presetsDir, "batch_queue.json.bak")
        if (file.isFile) {
            val primary = runCatching {
                imageEditorJson.decodeFromString<PersistedBatchQueue>(file.readText(Charsets.UTF_8))
            }
            if (primary.isSuccess) {
                return AuxiliaryStoreLoadResult.Loaded(primary.getOrThrow(), recoveredFromBackup = false)
            }
            if (bak.isFile) {
                val backup = runCatching {
                    imageEditorJson.decodeFromString<PersistedBatchQueue>(bak.readText(Charsets.UTF_8))
                }
                if (backup.isSuccess) {
                    return AuxiliaryStoreLoadResult.Loaded(backup.getOrThrow(), recoveredFromBackup = true)
                }
            }
            return AuxiliaryStoreLoadResult.Corrupted(
                sourceName = file.name,
                reason = primary.exceptionOrNull()?.message ?: "Corrupted batch_queue.json"
            )
        }
        if (bak.isFile) {
            return runCatching {
                AuxiliaryStoreLoadResult.Loaded(
                    imageEditorJson.decodeFromString<PersistedBatchQueue>(bak.readText(Charsets.UTF_8)),
                    recoveredFromBackup = true
                )
            }.getOrElse {
                AuxiliaryStoreLoadResult.Corrupted(bak.name, it.message ?: "Corrupted batch_queue.json.bak")
            }
        }
        return AuxiliaryStoreLoadResult.Absent
    }

    fun loadBatchQueue(): PersistedBatchQueue? = synchronized(lock) {
        when (val result = loadBatchQueueStrictLocked()) {
            is AuxiliaryStoreLoadResult.Loaded -> result.value
            else -> null
        }
    }

    fun saveBatchQueue(queue: PersistedBatchQueue) = synchronized(lock) {
        presetsDir.mkdirs()
        val target = File(presetsDir, "batch_queue.json")
        val bak = File(presetsDir, "batch_queue.json.bak")
        val tmp = File(presetsDir, "batch_queue.json.tmp")
        atomicWriteText(tmp, target, bak, imageEditorJson.encodeToString(queue))
    }

    fun clearBatchQueue() = synchronized(lock) {
        File(presetsDir, "batch_queue.json").delete()
        File(presetsDir, "batch_queue.json.bak").delete()
        File(presetsDir, "batch_queue.json.tmp").delete()
    }

    private fun decodeDraftFile(file: File, idGuess: String): DraftLoadResult {
        if (Files.isSymbolicLink(file.toPath())) {
            return DraftLoadResult.Corrupted(CorruptedDraftInfo(idGuess, file.name, "拒绝读取符号链接草稿。", false))
        }
        return try {
            val raw = file.readText(Charsets.UTF_8)
            val rootObj = imageEditorJson.parseToJsonElement(raw).jsonObject
            val version = rootObj["schemaVersion"]?.jsonPrimitive?.intOrNull ?: 1
            if (version > CURRENT_IMAGE_EDITOR_SCHEMA_VERSION) {
                return DraftLoadResult.UnsupportedSchema(idGuess, version)
            }
            val doc = imageEditorJson.decodeFromString<ImageEditorDocument>(raw)
            require(requireSafeId(doc.documentId) == idGuess) { "草稿文件与文档标识不一致。" }
            // 校验所有素材相对路径安全
            doc.assets.values.forEach { requireSafeFileName(it.relativePath) }
            DraftLoadResult.Success(doc.copy(schemaVersion = CURRENT_IMAGE_EDITOR_SCHEMA_VERSION))
        } catch (err: Exception) {
            DraftLoadResult.Corrupted(
                CorruptedDraftInfo(
                    documentId = idGuess,
                    fileName = file.name,
                    reason = err.message ?: err.javaClass.simpleName,
                    hasBackup = backupFile(idGuess).isFile,
                ),
            )
        }
    }

    private fun toSummary(doc: ImageEditorDocument): DraftSummary {
        val missing = doc.referencedAssetIds().count { assetId ->
            val asset = doc.assets[assetId] ?: return@count true
            val file = runCatching { resolveAssetFile(asset) }.getOrNull()
            file == null || !file.isFile
        }
        val thumb = thumbFile(requireSafeId(doc.documentId)).takeIf { it.isFile }
        val effSize = EditorCoordinateMath.effectiveDocumentSize(doc.canvas)
        return DraftSummary(
            documentId = doc.documentId,
            version = doc.savedVersion(),
            name = doc.name,
            revision = doc.revision,
            width = effSize.width,
            height = effSize.height,
            layerCount = doc.layers.size,
            updatedAtMs = doc.updatedAtMs,
            thumbnailFile = thumb,
            missingAssetCount = missing,
        )
    }

    // 旧版固定名暂存件可能是尚未恢复的作品，不接管或自动清理。
    private fun hasPendingDraftFiles(safeId: String): Boolean =
        listOf("$safeId.json.tmp", "$safeId.thumb.tmp").any {
            !Files.notExists(File(draftsDir, it).toPath(), NOFOLLOW_LINKS)
        }

    private fun withDraftTemp(target: File, write: (File) -> Unit) {
        ensureContained(draftsDir, target)
        val tmp = Files.createTempFile(draftsDir.toPath(), ".${target.name}.", ".tmp").toFile()
        try {
            write(tmp)
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(tmp.toPath()) }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    private fun atomicWriteText(tmp: File, target: File, bak: File?, content: String) {
        FileOutputStream(tmp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }
        if (bak != null && target.isFile && target.length() > 0L) {
            runCatching { Files.copy(target.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING) }
        }
        moveAtomicOrReplace(tmp, target)
    }

    private fun moveAtomicOrReplace(tmp: File, target: File) {
        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (err: Exception) {
                runCatching { tmp.delete() }
                throw IllegalStateException("原子保存失败：${err.message}", err)
            }
        }
    }

    private fun draftFile(safeId: String): File = File(draftsDir, "$safeId.json")
    private fun backupFile(safeId: String): File = File(draftsDir, "$safeId.json.bak")
    private fun thumbFile(safeId: String): File = File(draftsDir, "$safeId.thumb.png")

    private fun requireSafeId(id: String): String {
        require(id.isNotBlank() && id == id.trim() && id != "." && id != "..") { "非法草稿标识。" }
        require(id.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) { "草稿标识包含非法路径字符。" }
        return id
    }

    private fun requireSafeFileName(name: String): String {
        require(name.isNotBlank() && name == name.trim() && name != "." && name != "..") { "非法素材路径。" }
        require('/' !in name && '\\' !in name && ".." !in name && name.none { it.code < 32 }) { "素材路径越界或包含非法字符。" }
        return name
    }

    private fun ensureContained(rootDir: File, candidate: File) {
        val rootCanonical = rootDir.canonicalFile.toPath()
        val candidateCanonical = candidate.canonicalFile.toPath()
        require(candidateCanonical.startsWith(rootCanonical)) { "路径越界，已拒绝访问。" }
        require(!Files.isSymbolicLink(candidate.toPath())) { "拒绝访问符号链接文件。" }
    }
}
