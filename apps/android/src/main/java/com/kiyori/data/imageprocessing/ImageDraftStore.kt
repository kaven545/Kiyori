package com.kiyori.data.imageprocessing

import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal data class DraftSummary(
    val documentId: String,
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

private data class SavedDraftVersion(
    val revision: Long,
    val persistGeneration: Long,
    val contentHash: String,
)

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
        draftsDir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == "json" && !it.name.endsWith(".tmp") && !it.name.endsWith(".bak") }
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
                    tombstones.remove(primary.document.documentId)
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
        val incoming = SavedDraftVersion(doc.revision, doc.persistGeneration, doc.contentHash())
        if (current == null ||
            incoming.revision > current.revision ||
            (incoming.revision == current.revision && incoming.persistGeneration >= current.persistGeneration)
        ) {
            lastSavedVersions[doc.documentId] = incoming
        }
    }

    /**
     * 原子保存文档快照：
     * - 墓碑中的已删除草稿不会被迟到保存复活（除非 force=true）
     * - 修订号低于已保存最新修订的迟到保存会被拒绝（除非 force=true）
     * - 同修订号的写入必须具备更高 persistGeneration，防止乱序异步写或冲突快照静默覆盖较新设置
     * - 未知高版本主文件不会被静默覆盖
     */
    fun saveDraft(document: ImageEditorDocument, thumbnail: Bitmap? = null, force: Boolean = false): Boolean = synchronized(lock) {
        val safeId = requireSafeId(document.documentId)
        if (!force && safeId in tombstones) return false
        if (force) tombstones.remove(safeId)

        if (!draftsDir.isDirectory && !draftsDir.mkdirs()) {
            throw IllegalStateException("无法创建图片草稿目录。")
        }
        val target = draftFile(safeId)
        val bak = backupFile(safeId)
        val tmp = File(draftsDir, "$safeId.json.tmp")
        ensureContained(draftsDir, target)
        ensureContained(draftsDir, tmp)

        // 先检查磁盘已有文件（兼容进程重启后内存未缓存版本，同时拦截未知高版本 schema）
        var prev = lastSavedVersions[safeId]
        if (!force && target.isFile) {
            val existing = decodeDraftFile(target, safeId)
            if (existing is DraftLoadResult.UnsupportedSchema) {
                throw IllegalStateException("磁盘草稿版本（v${existing.foundVersion}）高于当前版本，拒绝覆盖。")
            }
            if (existing is DraftLoadResult.Success && prev == null) {
                prev = SavedDraftVersion(
                    revision = existing.document.revision,
                    persistGeneration = existing.document.persistGeneration,
                    contentHash = existing.document.contentHash(),
                )
                lastSavedVersions[safeId] = prev
            }
        }

        val normalized = document.copy(schemaVersion = CURRENT_IMAGE_EDITOR_SCHEMA_VERSION)
        val incomingHash = normalized.contentHash()
        if (!force && prev != null) {
            if (normalized.revision < prev.revision) return false
            if (normalized.revision == prev.revision) {
                if (normalized.persistGeneration < prev.persistGeneration) return false
                if (normalized.persistGeneration == prev.persistGeneration && incomingHash != prev.contentHash) {
                    return false
                }
            }
        }

        val encoded = imageEditorJson.encodeToString(normalized)
        atomicWriteText(tmp, target, bak, encoded)
        lastSavedVersions[safeId] = SavedDraftVersion(
            revision = normalized.revision,
            persistGeneration = normalized.persistGeneration,
            contentHash = incomingHash,
        )

        if (thumbnail != null && !thumbnail.isRecycled) {
            val thumbTarget = thumbFile(safeId)
            val thumbTmp = File(draftsDir, "$safeId.thumb.tmp")
            runCatching {
                FileOutputStream(thumbTmp).use { fos ->
                    thumbnail.compress(Bitmap.CompressFormat.PNG, 90, fos)
                    fos.flush()
                    runCatching { fos.fd.sync() }
                }
                moveAtomicOrReplace(thumbTmp, thumbTarget)
            }.onFailure { thumbTmp.delete() }
        }
        true
    }

    fun deleteDraft(documentId: String): Boolean = synchronized(lock) {
        val safeId = requireSafeId(documentId)
        tombstones.add(safeId)
        lastSavedVersions.remove(safeId)
        val main = draftFile(safeId)
        val bak = backupFile(safeId)
        val tmp = File(draftsDir, "$safeId.json.tmp")
        val thumb = thumbFile(safeId)
        val deletedMain = if (main.exists()) main.delete() else false
        if (bak.exists()) bak.delete()
        if (tmp.exists()) tmp.delete()
        if (thumb.exists()) thumb.delete()
        deletedMain
    }

    fun restoreFromBackup(documentId: String): ImageEditorDocument? = synchronized(lock) {
        val safeId = requireSafeId(documentId)
        val bak = backupFile(safeId)
        if (!bak.isFile) return null
        val decoded = decodeDraftFile(bak, safeId) as? DraftLoadResult.Success ?: return null
        tombstones.remove(safeId)
        saveDraft(decoded.document, force = true)
        decoded.document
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
        if (draftsDir.exists()) {
            val draftFiles = draftsDir.listFiles()
            if (draftFiles == null) {
                return AssetReferenceScanResult.Incomplete(
                    blockingSources = listOf(draftsDir.name),
                    reason = "Failed to list drafts directory for asset GC"
                )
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

    private fun atomicWriteText(tmp: File, target: File, bak: File, content: String) {
        FileOutputStream(tmp).use { fos ->
            fos.write(content.toByteArray(Charsets.UTF_8))
            fos.flush()
            runCatching { fos.fd.sync() }
        }
        if (target.isFile && target.length() > 0L) {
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
