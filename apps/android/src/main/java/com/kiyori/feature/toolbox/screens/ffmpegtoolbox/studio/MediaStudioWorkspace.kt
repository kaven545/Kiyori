package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MutationOutcome(
    val changed: Boolean,
    val baseRevision: Long,
    val newRevision: Long,
    val projectId: String,
    val conflictReason: String? = null,
)

/**
 * Unique state owner for Kiyori Media Studio (音视频处理工作台).
 * Enforces a single serial transaction lock ([workspaceLock]) for read-modify-write, monotonic
 * project revisions, ordered atomic persistence with tombstones, async project/generation isolation,
 * and unified export & smart-task coordination for both Compose UI and AI tools (`media_studio`).
 */
internal class MediaStudioWorkspace internal constructor(
    private val appContext: Context?,
    private val persistence: MediaStudioPersistence,
    private val probeOverride: (suspend (String) -> ProbedMediaInfo)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kiyori-studio-persist").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val persistScope = CoroutineScope(SupervisorJob() + persistDispatcher)

    private val workspaceLock = Any()
    private val taskLock = Any()
    private val exportLock = Any()

    private val undoStack = ArrayDeque<MediaProject>()
    private val redoStack = ArrayDeque<MediaProject>()
    private var pendingGestureBaseline: MediaProject? = null
    private var pendingGestureProjectId: String? = null
    private val maxHistory = 50

    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<MediaStudioState> = mutableState.asStateFlow()

    private var exportJob: Job? = null
    private var exportGeneration: Long = 0L

    private var smartJob: Job? = null
    private var smartGeneration: Long = 0L

    private var debouncedSaveJob: Job? = null
    private val activeImportCount = AtomicInteger(0)

    private fun initialState(): MediaStudioState {
        val listing = persistence.listProjectsWithDiagnostics()
        val firstProject = listing.projects.firstOrNull()?.let { persistence.loadProject(it.id) } ?: MediaProject()
        return MediaStudioState(
            projects = listing.projects,
            corruptedProjects = listing.corrupted,
            activeProject = firstProject,
            inEditor = false,
            saveStatus = SaveStatus.SAVED,
            exportSettings = ExportSettings(
                resolution = firstProject.resolution,
                fps = firstProject.fps,
            ),
        )
    }

    fun refreshProjects() {
        val listing = persistence.listProjectsWithDiagnostics()
        synchronized(workspaceLock) {
            mutableState.update {
                it.copy(
                    projects = listing.projects,
                    corruptedProjects = listing.corrupted,
                )
            }
        }
    }

    fun recoverCorruptedProject(projectId: String): Boolean {
        val recovered = persistence.restoreFromBackup(projectId) ?: run {
            setBanner("未找到可用的备份快照，无法恢复草稿")
            return false
        }
        refreshProjects()
        openProject(recovered.id, enterEditor = false)
        setBanner("已从上一合法快照恢复草稿「${recovered.name}」")
        return true
    }

    fun retrySaveActiveProject() {
        val snapshot = synchronized(workspaceLock) { mutableState.value.activeProject }
        persistNowSafe(snapshot)
    }

    fun flushPendingGestureAndSave(summary: String = "保存未结算编辑") {
        val hadBaseline = synchronized(workspaceLock) { pendingGestureBaseline != null }
        if (hadBaseline) {
            commitGestureEdit(summary)
        } else {
            val dirty = synchronized(workspaceLock) {
                val st = mutableState.value
                if (st.saveStatus == SaveStatus.DIRTY) st.activeProject else null
            }
            if (dirty != null) {
                persistNowSafe(dirty)
            }
        }
    }

    fun createProject(
        name: String = "未命名剪辑",
        aspectRatio: CanvasAspectRatio = CanvasAspectRatio.RATIO_16_9,
        fps: Int = 30,
        resolution: ExportResolution = ExportResolution.P1080,
        enterEditor: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ): MediaProject {
        val project = MediaProject(
            name = name.trim().ifBlank { "未命名剪辑" },
            canvasAspect = aspectRatio,
            fps = fps.coerceIn(24, 60),
            resolution = resolution,
            revision = 1L,
        )
        synchronized(workspaceLock) {
            cancelPendingDebounceLocked()
            clearHistoryAndGestureLocked()
            persistence.clearTombstone(project.id)
            val savedOk = runCatching { persistence.saveProject(project, force = true) }.isSuccess
            val listing = persistence.listProjectsWithDiagnostics()
            mutableState.update { current ->
                current.copy(
                    projects = listing.projects,
                    corruptedProjects = listing.corrupted,
                    activeProject = project,
                    inEditor = enterEditor || current.inEditor,
                    selection = TimelineSelection(),
                    playheadMs = 0L,
                    seekGeneration = current.seekGeneration + 1L,
                    isPlaying = false,
                    canUndo = false,
                    canRedo = false,
                    undoCount = 0,
                    redoCount = 0,
                    saveStatus = if (savedOk) SaveStatus.SAVED else SaveStatus.FAILED,
                    lastSaveError = if (savedOk) null else "新建草稿保存失败",
                    exportSettings = current.exportSettings.copy(resolution = project.resolution, fps = project.fps),
                    collabEvents = appendEvent(current.collabEvents, actor, "新建工程「${project.name}」"),
                )
            }
        }
        return project
    }

    fun openProject(projectId: String, enterEditor: Boolean = true): MediaProject? {
        flushPendingGestureAndSave()
        val loadRes = persistence.loadProjectDetailed(projectId)
        val loaded = when (loadRes) {
            is ProjectLoadResult.Success -> loadRes.project
            is ProjectLoadResult.Corrupted -> {
                setBanner("草稿「${loadRes.info.fileName}」已损坏：${loadRes.info.reason}")
                refreshProjects()
                return null
            }
            ProjectLoadResult.NotFound -> return null
        }

        synchronized(workspaceLock) {
            cancelPendingDebounceLocked()
            clearHistoryAndGestureLocked()
            mutableState.update { current ->
                current.copy(
                    activeProject = loaded,
                    inEditor = enterEditor,
                    selection = TimelineSelection(),
                    playheadMs = 0L,
                    seekGeneration = current.seekGeneration + 1L,
                    isPlaying = false,
                    canUndo = false,
                    canRedo = false,
                    undoCount = 0,
                    redoCount = 0,
                    saveStatus = SaveStatus.SAVED,
                    lastSaveError = null,
                    exportSettings = current.exportSettings.copy(resolution = loaded.resolution, fps = loaded.fps),
                    bannerMessage = when {
                        loadRes.recoveredFromBackup -> "主草稿异常，已从上一合法备份恢复「${loaded.name}」"
                        loadRes.migratedFromVersion != null -> "已自动将旧草稿 (v${loadRes.migratedFromVersion}) 升级至当前格式"
                        else -> current.bannerMessage
                    },
                )
            }
        }
        return loaded
    }

    fun enterActiveEditor() {
        mutableState.update { it.copy(inEditor = true) }
    }

    fun closeEditorToHub() {
        flushPendingGestureAndSave()
        mutableState.update { it.copy(inEditor = false, isPlaying = false) }
        refreshProjects()
    }

    fun renameProject(newName: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val clean = newName.trim().take(60)
        if (clean.isBlank()) {
            val cur = state.value.activeProject
            return MutationOutcome(false, cur.revision, cur.revision, cur.id)
        }
        return mutateProject(actor, "重命名工程为「$clean」") { it.copy(name = clean) }
    }

    fun renameProjectById(projectId: String, newName: String, actor: CollabActor = CollabActor.HUMAN): Boolean {
        val clean = newName.trim().take(60)
        if (clean.isBlank()) return false
        val isActive = synchronized(workspaceLock) { mutableState.value.activeProject.id == projectId }
        if (isActive) {
            return renameProject(clean, actor).changed
        }
        val loaded = persistence.loadProject(projectId) ?: return false
        val updated = loaded.copy(
            name = clean,
            updatedAtMs = System.currentTimeMillis(),
            revision = loaded.revision + 1L,
        )
        runCatching { persistence.saveProject(updated) }
        refreshProjects()
        return true
    }

    fun duplicateProject(projectId: String): MediaProject? {
        val source = persistence.loadProject(projectId) ?: return null
        val copy = source.copy(
            id = newStudioId("proj"),
            name = "${source.name} 副本",
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            revision = 1L,
        )
        persistence.clearTombstone(copy.id)
        persistence.saveProject(copy, force = true)
        refreshProjects()
        return copy
    }

    fun deleteProject(projectId: String): Boolean {
        return synchronized(workspaceLock) {
            // Immediately tombstone & cancel pending debounced saves so deleted draft can NEVER resurrect (F14!)
            persistence.markTombstone(projectId)
            if (mutableState.value.activeProject.id == projectId) {
                cancelPendingDebounceLocked()
                clearHistoryAndGestureLocked()
            }
            val deleted = persistence.deleteProject(projectId)
            val listing = persistence.listProjectsWithDiagnostics()
            mutableState.update { current ->
                if (current.activeProject.id == projectId) {
                    val next = listing.projects.firstOrNull()?.let { persistence.loadProject(it.id) } ?: MediaProject()
                    current.copy(
                        projects = listing.projects,
                        corruptedProjects = listing.corrupted,
                        activeProject = next,
                        inEditor = false,
                        selection = TimelineSelection(),
                        playheadMs = 0L,
                        seekGeneration = current.seekGeneration + 1L,
                        isPlaying = false,
                        canUndo = false,
                        canRedo = false,
                        undoCount = 0,
                        redoCount = 0,
                        saveStatus = SaveStatus.SAVED,
                        lastSaveError = null,
                    )
                } else {
                    current.copy(
                        projects = listing.projects,
                        corruptedProjects = listing.corrupted,
                    )
                }
            }
            deleted
        }
    }

    fun deleteProjectsBatch(projectIds: Set<String>): Int {
        var count = 0
        projectIds.forEach { id -> if (deleteProject(id)) count++ }
        return count
    }

    // ---- Media Import (Project-Bound & Concurrency-Safe, F13/F29) ----

    suspend fun importLocalFileToMainTrack(
        path: String,
        displayNameOverride: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): VideoClip {
        val targetProjectId = expectedProjectId ?: state.value.activeProject.id
        val info = probePath(path, displayNameOverride)
        val clip = VideoClip(
            sourcePath = info.path,
            displayName = info.displayName,
            mediaType = info.mediaType,
            sourceDurationMs = info.durationMs,
            width = info.width,
            height = info.height,
            hasAudio = info.hasAudio,
            trimStartMs = 0L,
            trimEndMs = info.durationMs,
        )
        val outcome = addVideoClip(clip, actor = actor, expectedProjectId = targetProjectId)
        check(outcome.conflictReason == null) { outcome.conflictReason!! }
        return clip
    }

    suspend fun importLocalFileToOverlayTrack(
        path: String,
        timelineStartMs: Long = state.value.playheadMs,
        displayNameOverride: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): OverlayClip {
        val targetProjectId = expectedProjectId ?: state.value.activeProject.id
        val info = probePath(path, displayNameOverride)
        val overlay = OverlayClip(
            sourcePath = info.path,
            displayName = info.displayName,
            mediaType = info.mediaType,
            sourceDurationMs = info.durationMs,
            trimStartMs = 0L,
            trimEndMs = minOf(info.durationMs, 8_000L).coerceAtLeast(1_000L),
            timelineStartMs = timelineStartMs.coerceAtLeast(0L),
            width = info.width,
            height = info.height,
            hasAudio = info.hasAudio,
            muted = true,
        )
        val outcome = addOverlayClip(overlay, actor = actor, expectedProjectId = targetProjectId)
        check(outcome.conflictReason == null) { outcome.conflictReason!! }
        return overlay
    }

    suspend fun importLocalFileToAudioTrack(
        path: String,
        trackIndex: Int = 0,
        timelineStartMs: Long = state.value.playheadMs,
        displayNameOverride: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): AudioClip {
        val targetProjectId = expectedProjectId ?: state.value.activeProject.id
        val info = probePath(path, displayNameOverride)
        val audio = AudioClip(
            sourcePath = info.path,
            displayName = info.displayName,
            trackIndex = trackIndex.coerceIn(0, 1),
            sourceDurationMs = info.durationMs,
            trimStartMs = 0L,
            trimEndMs = info.durationMs,
            timelineStartMs = timelineStartMs.coerceAtLeast(0L),
        )
        val outcome = addAudioClip(audio, actor = actor, expectedProjectId = targetProjectId)
        check(outcome.conflictReason == null) { outcome.conflictReason!! }
        launchWaveformExtraction(targetProjectId = targetProjectId, audioId = audio.id, sourcePath = info.path)
        return audio
    }

    private fun launchWaveformExtraction(targetProjectId: String, audioId: String, sourcePath: String) {
        val ctx = appContext ?: return
        scope.launch {
            val bars = runCatching { MediaSmartAnalyzer.extractWaveform(ctx, sourcePath, 96) }.getOrDefault(emptyList())
            if (bars.isNotEmpty()) {
                // Strictly bound to targetProjectId so waveform NEVER leaks into another project (F13!)
                mutateProject(
                    actor = CollabActor.SYSTEM,
                    summary = "更新音频波形",
                    recordUndo = false,
                    expectedProjectId = targetProjectId,
                    persistImmediately = true,
                ) { project ->
                    if (project.audioClips.none { it.id == audioId }) {
                        project
                    } else {
                        project.copy(
                            audioClips = project.audioClips.map {
                                if (it.id == audioId) it.copy(waveform = bars) else it
                            },
                        )
                    }
                }
            }
        }
    }

    fun importUrisToMainTrack(uris: List<Uri>, autoCreateProjectIfHub: Boolean = true) {
        val ctx = appContext ?: return
        if (uris.isEmpty()) return
        scope.launch {
            val countNow = activeImportCount.incrementAndGet()
            mutableState.update {
                it.copy(
                    importingMedia = true,
                    importProgressText = "正在导入 ${uris.size} 个媒体素材...",
                    bannerMessage = if (countNow == 1) "正在导入 ${uris.size} 个媒体素材..." else it.bannerMessage,
                )
            }
            try {
                val targetProjectId = if (autoCreateProjectIfHub && !state.value.inEditor && state.value.activeProject.videoClips.isNotEmpty()) {
                    createProject(name = "剪辑 ${state.value.projects.size + 1}", enterEditor = true).id
                } else {
                    enterActiveEditor()
                    state.value.activeProject.id
                }
                var importedCount = 0
                val failures = mutableListOf<String>()
                for ((idx, uri) in uris.withIndex()) {
                    mutableState.update { it.copy(importProgressText = "正在导入 (${idx + 1}/${uris.size})...") }
                    var copiedFile: File? = null
                    try {
                        val (file, displayName) = copyUriToStudioMedia(ctx, uri)
                        copiedFile = file
                        importLocalFileToMainTrack(
                            path = file.absolutePath,
                            displayNameOverride = displayName,
                            expectedProjectId = targetProjectId,
                        )
                        importedCount++
                    } catch (err: Exception) {
                        copiedFile?.let { runCatching { it.delete() } }
                        failures += (err.message ?: "导入失败")
                    }
                }
                val msg = when {
                    failures.isEmpty() -> "已导入 $importedCount 个片段到主轨道"
                    importedCount > 0 -> "已导入 $importedCount 个片段，${failures.size} 个失败（${failures.first()}）"
                    else -> "导入素材失败：${failures.first()}"
                }
                setBanner(msg)
            } finally {
                if (activeImportCount.decrementAndGet() <= 0) {
                    activeImportCount.set(0)
                    mutableState.update { it.copy(importingMedia = false, importProgressText = null) }
                }
            }
        }
    }

    fun importUriToOverlayTrack(uri: Uri) {
        val ctx = appContext ?: return
        val targetProjectId = state.value.activeProject.id
        scope.launch {
            activeImportCount.incrementAndGet()
            mutableState.update { it.copy(importingMedia = true, importProgressText = "正在导入画中画素材...") }
            var copiedFile: File? = null
            try {
                val (file, displayName) = copyUriToStudioMedia(ctx, uri)
                copiedFile = file
                importLocalFileToOverlayTrack(
                    path = file.absolutePath,
                    displayNameOverride = displayName,
                    expectedProjectId = targetProjectId,
                )
                setBanner("已添加画中画：$displayName")
            } catch (error: Exception) {
                copiedFile?.let { runCatching { it.delete() } }
                setBanner("导入画中画失败：${error.message}")
            } finally {
                if (activeImportCount.decrementAndGet() <= 0) {
                    activeImportCount.set(0)
                    mutableState.update { it.copy(importingMedia = false, importProgressText = null) }
                }
            }
        }
    }

    fun importUriToAudioTrack(uri: Uri, trackIndex: Int = 0) {
        val ctx = appContext ?: return
        val targetProjectId = state.value.activeProject.id
        scope.launch {
            activeImportCount.incrementAndGet()
            mutableState.update { it.copy(importingMedia = true, importProgressText = "正在导入音频并解析波形...") }
            var copiedFile: File? = null
            try {
                val (file, displayName) = copyUriToStudioMedia(ctx, uri)
                copiedFile = file
                importLocalFileToAudioTrack(
                    path = file.absolutePath,
                    trackIndex = trackIndex,
                    displayNameOverride = displayName,
                    expectedProjectId = targetProjectId,
                )
                setBanner("已添加音频：$displayName")
            } catch (error: Exception) {
                copiedFile?.let { runCatching { it.delete() } }
                setBanner("导入音频失败：${error.message}")
            } finally {
                if (activeImportCount.decrementAndGet() <= 0) {
                    activeImportCount.set(0)
                    mutableState.update { it.copy(importingMedia = false, importProgressText = null) }
                }
            }
        }
    }

    fun relinkMissingAssetFromUri(oldPath: String, newUri: Uri) {
        val ctx = appContext ?: return
        val targetProjectId = state.value.activeProject.id
        scope.launch {
            activeImportCount.incrementAndGet()
            mutableState.update { it.copy(importingMedia = true, importProgressText = "正在重链接缺失素材...") }
            try {
                val (copiedFile, displayName) = copyUriToStudioMedia(ctx, newUri)
                relinkAssetPath(oldPath, copiedFile.absolutePath, displayName, expectedProjectId = targetProjectId)
                setBanner("已重新链接素材：$displayName")
            } catch (err: Exception) {
                setBanner("重链接素材失败：${err.message}")
            } finally {
                if (activeImportCount.decrementAndGet() <= 0) {
                    activeImportCount.set(0)
                    mutableState.update { it.copy(importingMedia = false, importProgressText = null) }
                }
            }
        }
    }

    fun relinkAssetPath(
        oldPath: String,
        newPath: String,
        newDisplayName: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): MutationOutcome {
        return mutateProject(actor, "重新链接素材路径", expectedProjectId = expectedProjectId) { p ->
            p.copy(
                videoClips = p.videoClips.map { c ->
                    if (c.sourcePath == oldPath) c.copy(sourcePath = newPath, displayName = newDisplayName ?: c.displayName) else c
                },
                overlayClips = p.overlayClips.map { o ->
                    if (o.sourcePath == oldPath) o.copy(sourcePath = newPath, displayName = newDisplayName ?: o.displayName) else o
                },
                audioClips = p.audioClips.map { a ->
                    if (a.sourcePath == oldPath) a.copy(sourcePath = newPath, displayName = newDisplayName ?: a.displayName) else a
                },
            )
        }
    }

    private suspend fun probePath(path: String, displayNameOverride: String?): ProbedMediaInfo {
        probeOverride?.let { return it(path) }
        val ctx = requireNotNull(appContext) { "MediaStudioWorkspace 需要 Android Context 才能探测本地媒体" }
        return MediaSmartAnalyzer.probeMedia(ctx, path, displayNameOverride)
    }

    private fun copyUriToStudioMedia(context: Context, uri: Uri): Pair<File, String> {
        val resolver = context.contentResolver
        var displayName = "media_${System.currentTimeMillis()}"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getString(0)
                if (!name.isNullOrBlank()) displayName = name
            }
        }
        val mime = resolver.getType(uri).orEmpty()
        val ext = displayName.substringAfterLast('.', "").takeIf { it.length in 1..6 } ?: when {
            mime.contains("png") -> "png"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("webp") -> "webp"
            mime.contains("mp3") || mime.contains("mpeg") -> "mp3"
            mime.contains("wav") -> "wav"
            mime.contains("m4a") || mime.contains("aac") -> "m4a"
            else -> "mp4"
        }
        val safeName = displayName.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
        val mediaDir = KiyoriPaths.mediaStudioMediaDir(context)
        val destFile = File(mediaDir, "${UUID.randomUUID().toString().take(8)}_$safeName".let {
            if (it.endsWith(".$ext", ignoreCase = true)) it else "$it.$ext"
        })
        val input = requireNotNull(resolver.openInputStream(uri)) { "无法读取所选媒体文件" }
        try {
            input.use { inp ->
                destFile.outputStream().use { out ->
                    inp.copyTo(out, bufferSize = 64 * 1024)
                }
            }
        } catch (err: Exception) {
            runCatching { destFile.delete() }
            throw err
        }
        return destFile to displayName
    }

    // ---- Track State & Multi-Selection Controls ----

    fun updateTrackState(
        track: TrackId,
        locked: Boolean? = null,
        hidden: Boolean? = null,
        muted: Boolean? = null,
        solo: Boolean? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        return mutateProject(actor, "更新轨道 ${track.label} 状态") { p ->
            val cur = p.trackState(track)
            val next = cur.copy(
                locked = locked ?: cur.locked,
                hidden = hidden ?: cur.hidden,
                muted = muted ?: cur.muted,
                solo = solo ?: cur.solo,
            )
            val map = p.trackStates.toMutableMap()
            map[track.name] = next
            p.copy(trackStates = map)
        }
    }

    fun toggleMultiSelectVideoClip(clipId: String) {
        mutableState.update { cur ->
            val nextSet = cur.selection.multiClipIds.toMutableSet()
            if (clipId in nextSet) nextSet.remove(clipId) else nextSet.add(clipId)
            val primary = nextSet.lastOrNull()
            cur.copy(
                selection = TimelineSelection(
                    kind = if (primary != null) SelectionKind.VIDEO_CLIP else SelectionKind.NONE,
                    itemId = primary,
                    multiClipIds = nextSet,
                ),
            )
        }
    }

    fun deleteMultiSelectedClips(actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val ids = state.value.selection.multiClipIds
        if (ids.isEmpty()) {
            val cur = state.value.activeProject
            return MutationOutcome(false, cur.revision, cur.revision, cur.id)
        }
        return mutateProject(
            actor = actor,
            summary = "批量删除 ${ids.size} 个主轨片段",
            selection = TimelineSelection(),
        ) { p ->
            if (p.isTrackLocked(TrackId.V1)) p else p.copy(videoClips = p.videoClips.filterNot { it.id in ids })
        }
    }

    // ---- Main Video Track Mutations ----

    fun addVideoClip(
        clip: VideoClip,
        insertIndex: Int? = null,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): MutationOutcome {
        return mutateProject(
            actor = actor,
            summary = "添加主轨片段「${clip.displayName}」",
            selection = TimelineSelection(SelectionKind.VIDEO_CLIP, clip.id),
            expectedProjectId = expectedProjectId,
        ) { project ->
            val mutable = project.videoClips.toMutableList()
            val idx = insertIndex?.coerceIn(0, mutable.size) ?: mutable.size
            mutable.add(idx, clip)
            val aspect = if (project.videoClips.isEmpty()) {
                when {
                    clip.height > clip.width -> CanvasAspectRatio.RATIO_9_16
                    clip.width == clip.height -> CanvasAspectRatio.RATIO_1_1
                    else -> CanvasAspectRatio.RATIO_16_9
                }
            } else {
                project.canvasAspect
            }
            project.copy(videoClips = mutable, canvasAspect = aspect)
        }
    }

    fun updateVideoClip(
        clipId: String,
        actor: CollabActor = CollabActor.HUMAN,
        summary: String = "调整视频片段参数",
        recordUndo: Boolean = true,
        transform: (VideoClip) -> VideoClip,
    ): MutationOutcome {
        return mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            if (project.isTrackLocked(TrackId.V1)) return@mutateProject project
            var changedClip: VideoClip? = null
            val nextVideos = project.videoClips.map { clip ->
                if (clip.id == clipId) transform(clip).also { changedClip = it } else clip
            }
            // Keep linked audio synced when speed/reverse/trim changes on linked video clip (F19)
            val updatedClip = changedClip
            val nextAudios = if (updatedClip?.linkGroupId != null) {
                project.audioClips.map { aud ->
                    if (aud.linkGroupId == updatedClip.linkGroupId) {
                        aud.copy(
                            trimStartMs = updatedClip.trimStartMs,
                            trimEndMs = updatedClip.trimEndMs.coerceAtMost(aud.sourceDurationMs.coerceAtLeast(100L)),
                            speed = updatedClip.safeSpeed,
                            reverse = updatedClip.reverse,
                        )
                    } else aud
                }
            } else project.audioClips
            project.copy(videoClips = nextVideos, audioClips = nextAudios)
        }
    }

    fun trimVideoClip(
        clipId: String,
        trimStartMs: Long,
        trimEndMs: Long,
        actor: CollabActor = CollabActor.HUMAN,
        recordUndo: Boolean = true,
    ): MutationOutcome {
        val minDur = StudioTimebase.minClipDurationMs(state.value.activeProject.fps)
        return updateVideoClip(clipId, actor, "裁剪片段区间", recordUndo = recordUndo) { clip ->
            val maxDur = clip.maxEditableSourceDurationMs.coerceAtLeast(minDur)
            val safeStart = trimStartMs.coerceIn(0L, (maxDur - minDur).coerceAtLeast(0L))
            val safeEnd = trimEndMs.coerceIn(safeStart + minDur, maxDur)
            val nextSourceDur = if (clip.mediaType == MediaAssetType.IMAGE) maxOf(clip.sourceDurationMs, safeEnd) else clip.sourceDurationMs
            clip.copy(sourceDurationMs = nextSourceDur, trimStartMs = safeStart, trimEndMs = safeEnd)
        }
    }

    fun setImageClipDuration(clipId: String, durationMs: Long, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val minDur = StudioTimebase.minClipDurationMs(state.value.activeProject.fps)
        val safeDur = durationMs.coerceIn(minDur, MAX_IMAGE_DURATION_MS)
        return updateVideoClip(clipId, actor, "调整图片持续时长 ${formatTimecodeMs(safeDur)}") { clip ->
            if (clip.mediaType != MediaAssetType.IMAGE) clip
            else clip.copy(sourceDurationMs = safeDur, trimStartMs = 0L, trimEndMs = safeDur)
        }
    }

    fun splitClipAtPlayhead(actor: CollabActor = CollabActor.HUMAN): Pair<VideoClip, VideoClip>? {
        val current = state.value
        val active = current.activeProject.resolveVideoAt(current.playheadMs) ?: return null
        return splitVideoClipAtSourcePosition(active.span.clip.id, active.sourcePositionMs, actor)
    }

    /**
     * Splits a video clip at [sourceSplitMs] with exact reverse-playback segment ordering,
     * frame-accurate minimum bounds, keyframe splitting, and outer-only fade/transition hygiene (fixes F18 & F21!).
     */
    fun splitVideoClipAtSourcePosition(
        clipId: String,
        sourceSplitMs: Long,
        actor: CollabActor = CollabActor.HUMAN,
    ): Pair<VideoClip, VideoClip>? {
        val project = state.value.activeProject
        if (project.isTrackLocked(TrackId.V1)) {
            setBanner("主视频轨已锁定，请先解锁后再分割")
            return null
        }
        val index = project.videoClips.indexOfFirst { it.id == clipId }
        if (index < 0) return null
        val clip = project.videoClips[index]
        val minSourceMargin = (StudioTimebase.minClipDurationMs(project.fps) * clip.safeSpeed).toLong().coerceAtLeast(40L)
        if (sourceSplitMs <= clip.trimStartMs + minSourceMargin || sourceSplitMs >= clip.trimEndMs - minSourceMargin) {
            setBanner("分割点过于接近片段首尾")
            return null
        }

        // Compute timeline split offset for keyframe splitting
        val firstSourceRange = if (clip.reverse) sourceSplitMs to clip.trimEndMs else clip.trimStartMs to sourceSplitMs
        val secondSourceRange = if (clip.reverse) clip.trimStartMs to sourceSplitMs else sourceSplitMs to clip.trimEndMs

        val firstTemp = clip.copy(trimStartMs = firstSourceRange.first, trimEndMs = firstSourceRange.second)
        val splitTimelineOffsetMs = firstTemp.timelineDurationMs

        val firstKeyframes = clip.keyframes.filter { it.timeOffsetMs <= splitTimelineOffsetMs }
        val secondKeyframes = clip.keyframes
            .filter { it.timeOffsetMs >= splitTimelineOffsetMs }
            .map { it.copy(id = newStudioId("kf"), timeOffsetMs = (it.timeOffsetMs - splitTimelineOffsetMs).coerceAtLeast(0L)) }

        // First segment on timeline: keeps incoming fades, clears outgoing fades & internal transition
        val first = clip.copy(
            trimStartMs = firstSourceRange.first,
            trimEndMs = firstSourceRange.second,
            fadeOutMs = 0L,
            videoFadeOutMs = 0L,
            transitionOut = ClipTransition.NONE,
            keyframes = firstKeyframes,
        )
        // Second segment on timeline: clears incoming fades, preserves outer outgoing fades & transition
        val second = clip.copy(
            id = newStudioId("clip"),
            trimStartMs = secondSourceRange.first,
            trimEndMs = secondSourceRange.second,
            fadeInMs = 0L,
            videoFadeInMs = 0L,
            keyframes = secondKeyframes,
        )

        val outcome = mutateProject(
            actor = actor,
            summary = "在 ${formatTimecodeMs(sourceSplitMs)} 分割「${clip.displayName}」",
            selection = TimelineSelection(SelectionKind.VIDEO_CLIP, second.id),
        ) { p ->
            val currentIdx = p.videoClips.indexOfFirst { it.id == clipId }
            if (currentIdx < 0) return@mutateProject p
            val list = p.videoClips.toMutableList()
            list[currentIdx] = first
            list.add(currentIdx + 1, second)
            p.copy(videoClips = list)
        }
        return if (outcome.changed) first to second else null
    }

    fun duplicateVideoClip(clipId: String, actor: CollabActor = CollabActor.HUMAN): VideoClip? {
        val project = state.value.activeProject
        val idx = project.videoClips.indexOfFirst { it.id == clipId }
        if (idx < 0) return null
        val copy = project.videoClips[idx].copy(
            id = newStudioId("clip"),
            linkGroupId = null,
            transitionOut = ClipTransition.NONE,
        )
        val outcome = mutateProject(
            actor = actor,
            summary = "复制片段「${copy.displayName}」",
            selection = TimelineSelection(SelectionKind.VIDEO_CLIP, copy.id),
        ) { p ->
            val curIdx = p.videoClips.indexOfFirst { it.id == clipId }
            if (curIdx < 0) p else {
                val list = p.videoClips.toMutableList()
                list.add(curIdx + 1, copy)
                p.copy(videoClips = list)
            }
        }
        return if (outcome.changed) copy else null
    }

    fun deleteVideoClip(clipId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val clip = state.value.activeProject.videoClips.firstOrNull { it.id == clipId }
        if (clip == null) {
            val cur = state.value.activeProject
            return MutationOutcome(false, cur.revision, cur.revision, cur.id)
        }
        return mutateProject(
            actor = actor,
            summary = "删除主轨片段「${clip.displayName}」",
            selection = TimelineSelection(),
        ) { project ->
            if (project.isTrackLocked(TrackId.V1)) return@mutateProject project
            val remainingVideos = project.videoClips.filterNot { it.id == clipId }
            // Unlink any linked audio clip cleanly
            val updatedAudios = if (clip.linkGroupId != null) {
                project.audioClips.map { if (it.linkGroupId == clip.linkGroupId) it.copy(linkGroupId = null) else it }
            } else project.audioClips
            project.copy(videoClips = remainingVideos, audioClips = updatedAudios)
        }
    }

    fun moveVideoClip(clipId: String, delta: Int, actor: CollabActor = CollabActor.HUMAN) {
        val project = state.value.activeProject
        val index = project.videoClips.indexOfFirst { it.id == clipId }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, project.videoClips.lastIndex)
        if (target == index) return
        reorderVideoClip(index, target, actor)
    }

    fun reorderVideoClip(fromIndex: Int, toIndex: Int, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val project = state.value.activeProject
        if (fromIndex !in project.videoClips.indices || toIndex !in project.videoClips.indices || fromIndex == toIndex) {
            return MutationOutcome(false, project.revision, project.revision, project.id)
        }
        return mutateProject(actor, "调整主轨片段顺序 (#${fromIndex + 1} → #${toIndex + 1})") { p ->
            if (p.isTrackLocked(TrackId.V1)) return@mutateProject p
            val list = p.videoClips.toMutableList()
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            val reordered = p.copy(videoClips = list)
            // Keep linked audio timelineStartMs synced to new span position (F19)
            val newSpansByClip = reordered.mainTrackSpans().associateBy { it.clip.id }
            val updatedAudios = reordered.audioClips.map { aud ->
                val link = aud.linkGroupId
                val linkedSpan = if (link != null) newSpansByClip.values.firstOrNull { it.clip.linkGroupId == link } else null
                if (linkedSpan != null) aud.copy(timelineStartMs = linkedSpan.startMs) else aud
            }
            reordered.copy(audioClips = updatedAudios)
        }
    }

    /**
     * Extracts audio into A2 with FULL speed (0.25..4x), reverse, fadeIn/fadeOut, volume,
     * duplicate guard, and an explicit [linkGroupId] (fixes F19!).
     */
    fun separateAudioFromClip(clipId: String, actor: CollabActor = CollabActor.HUMAN): AudioClip? {
        val project = state.value.activeProject
        val span = project.mainTrackSpans().firstOrNull { it.clip.id == clipId } ?: return null
        val clip = span.clip
        if (clip.mediaType != MediaAssetType.VIDEO || !clip.hasAudio) {
            setBanner("该片段不包含可分离的音轨")
            return null
        }
        if (clip.audioSeparated) {
            setBanner("该片段的音频已分离")
            return null
        }
        val groupId = newStudioId("lnk")
        val audio = AudioClip(
            sourcePath = clip.sourcePath,
            displayName = "${clip.displayName} (提取音频)",
            trackIndex = 1,
            sourceDurationMs = clip.sourceDurationMs,
            trimStartMs = clip.trimStartMs,
            trimEndMs = clip.trimEndMs,
            timelineStartMs = span.startMs,
            volume = clip.volume,
            speed = clip.safeSpeed,
            reverse = clip.reverse,
            fadeInMs = clip.fadeInMs,
            fadeOutMs = clip.fadeOutMs,
            linkGroupId = groupId,
        )
        val outcome = mutateProject(
            actor = actor,
            summary = "从「${clip.displayName}」分离并链接音轨",
            selection = TimelineSelection(SelectionKind.AUDIO_CLIP, audio.id),
        ) { p ->
            p.copy(
                videoClips = p.videoClips.map {
                    if (it.id == clipId) it.copy(audioSeparated = true, linkGroupId = groupId) else it
                },
                audioClips = p.audioClips + audio,
            )
        }
        if (!outcome.changed) return null
        launchWaveformExtraction(targetProjectId = outcome.projectId, audioId = audio.id, sourcePath = clip.sourcePath)
        return audio
    }

    fun unlinkAudioGroup(linkGroupId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "解除音视频链接") { p ->
            p.copy(
                videoClips = p.videoClips.map { if (it.linkGroupId == linkGroupId) it.copy(linkGroupId = null) else it },
                audioClips = p.audioClips.map { if (it.linkGroupId == linkGroupId) it.copy(linkGroupId = null) else it },
            )
        }
    }

    fun restoreOriginalAudioForClip(clipId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "恢复片段原声") { p ->
            val clip = p.videoClips.firstOrNull { it.id == clipId } ?: return@mutateProject p
            val link = clip.linkGroupId
            p.copy(
                videoClips = p.videoClips.map {
                    if (it.id == clipId) it.copy(audioSeparated = false, muted = false, linkGroupId = null) else it
                },
                audioClips = if (link != null) p.audioClips.filterNot { it.linkGroupId == link } else p.audioClips,
            )
        }
    }

    /**
     * Inserts a freeze frame AT THE EXACT PLAYHEAD by splitting the active clip at the playhead
     * and placing the freeze frame between the two halves (fixes F16 & F20!).
     */
    fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2_500L, actor: CollabActor = CollabActor.HUMAN) {
        val ctx = appContext ?: return
        val projectSnapshot = state.value.activeProject
        val playheadSnapshot = state.value.playheadMs
        val active = projectSnapshot.resolveVideoAt(playheadSnapshot) ?: run {
            setBanner("当前播放头没有可定格的视频片段")
            return
        }
        val clip = active.span.clip
        val targetProjectId = projectSnapshot.id
        val reservation = reserveSmartTask("正在生成定格画面...") ?: return

        launchSmartJob(reservation) {
            val freezeFile = File(KiyoriPaths.mediaStudioMediaDir(ctx), "freeze_${UUID.randomUUID().toString().take(8)}.png")
            MediaSmartAnalyzer.extractFrameToPng(ctx, clip.sourcePath, active.sourcePositionMs, freezeFile)
            val safeDur = freezeDurationMs.coerceIn(500L, 15_000L)
            val freezeClip = VideoClip(
                sourcePath = freezeFile.absolutePath,
                displayName = "${clip.displayName} 定格",
                mediaType = MediaAssetType.IMAGE,
                sourceDurationMs = safeDur,
                width = clip.width,
                height = clip.height,
                hasAudio = false,
                trimStartMs = 0L,
                trimEndMs = safeDur,
                colorGrade = clip.colorGrade,
                filterPreset = clip.filterPreset,
                filterIntensity = clip.filterIntensity,
                transform = clip.transform,
                isFreezeFrame = true,
            )

            val outcome = mutateProject(
                actor = actor,
                summary = "在 ${formatTimecodeMs(playheadSnapshot)} 插入定格画面",
                selection = TimelineSelection(SelectionKind.VIDEO_CLIP, freezeClip.id),
                expectedProjectId = targetProjectId,
            ) { p ->
                val idx = p.videoClips.indexOfFirst { it.id == clip.id }
                if (idx < 0) return@mutateProject p
                val currentClip = p.videoClips[idx]
                val list = p.videoClips.toMutableList()
                val minMargin = (StudioTimebase.minClipDurationMs(p.fps) * currentClip.safeSpeed).toLong().coerceAtLeast(40L)
                val splitSrc = active.sourcePositionMs
                if (currentClip.mediaType == MediaAssetType.VIDEO &&
                    splitSrc > currentClip.trimStartMs + minMargin &&
                    splitSrc < currentClip.trimEndMs - minMargin
                ) {
                    val firstRange = if (currentClip.reverse) splitSrc to currentClip.trimEndMs else currentClip.trimStartMs to splitSrc
                    val secondRange = if (currentClip.reverse) currentClip.trimStartMs to splitSrc else splitSrc to currentClip.trimEndMs
                    val firstHalf = currentClip.copy(
                        trimStartMs = firstRange.first,
                        trimEndMs = firstRange.second,
                        fadeOutMs = 0L,
                        videoFadeOutMs = 0L,
                        transitionOut = ClipTransition.NONE,
                    )
                    val secondHalf = currentClip.copy(
                        id = newStudioId("clip"),
                        trimStartMs = secondRange.first,
                        trimEndMs = secondRange.second,
                        fadeInMs = 0L,
                        videoFadeInMs = 0L,
                    )
                    list[idx] = firstHalf
                    list.add(idx + 1, freezeClip)
                    list.add(idx + 2, secondHalf)
                } else {
                    list.add(idx + 1, freezeClip)
                }
                p.copy(videoClips = list)
            }
            if (outcome.conflictReason != null) {
                runCatching { freezeFile.delete() }
                "定格已取消：${outcome.conflictReason}"
            } else {
                "已在播放头位置插入定格画面"
            }
        }
    }

    // ---- Keyframes & Speed Curves (Stage D Closed-Loop) ----

    fun upsertClipKeyframe(
        targetKind: SelectionKind,
        targetId: String,
        timeOffsetMs: Long,
        property: KeyframeProperty,
        value: Float,
        easing: KeyframeEasing = KeyframeEasing.EASE_IN_OUT,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        val safeTime = timeOffsetMs.coerceAtLeast(0L)
        fun mergeKf(list: List<ClipKeyframe>): List<ClipKeyframe> {
            val filtered = list.filterNot { it.property == property && abs(it.timeOffsetMs - safeTime) <= 35L }
            return (filtered + ClipKeyframe(timeOffsetMs = safeTime, property = property, value = value, easing = easing))
                .sortedBy { it.timeOffsetMs }
        }
        return when (targetKind) {
            SelectionKind.VIDEO_CLIP -> updateVideoClip(targetId, actor, "添加/更新关键帧 (${property.label})") {
                it.copy(keyframes = mergeKf(it.keyframes))
            }
            SelectionKind.OVERLAY_CLIP -> updateOverlayClip(targetId, actor, "添加/更新画中画关键帧 (${property.label})") {
                it.copy(keyframes = mergeKf(it.keyframes))
            }
            SelectionKind.AUDIO_CLIP -> updateAudioClip(targetId, actor, "添加/更新音频关键帧 (${property.label})") {
                it.copy(keyframes = mergeKf(it.keyframes))
            }
            else -> {
                val cur = state.value.activeProject
                MutationOutcome(false, cur.revision, cur.revision, cur.id)
            }
        }
    }

    fun removeKeyframe(
        targetKind: SelectionKind,
        targetId: String,
        keyframeId: String,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        return when (targetKind) {
            SelectionKind.VIDEO_CLIP -> updateVideoClip(targetId, actor, "删除视频关键帧") {
                it.copy(keyframes = it.keyframes.filterNot { kf -> kf.id == keyframeId })
            }
            SelectionKind.OVERLAY_CLIP -> updateOverlayClip(targetId, actor, "删除画中画关键帧") {
                it.copy(keyframes = it.keyframes.filterNot { kf -> kf.id == keyframeId })
            }
            SelectionKind.AUDIO_CLIP -> updateAudioClip(targetId, actor, "删除音频关键帧") {
                it.copy(keyframes = it.keyframes.filterNot { kf -> kf.id == keyframeId })
            }
            else -> {
                val cur = state.value.activeProject
                MutationOutcome(false, cur.revision, cur.revision, cur.id)
            }
        }
    }

    fun setClipSpeedCurve(
        clipId: String,
        preset: SpeedCurvePreset,
        customPoints: List<SpeedCurvePoint>? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        val points = when {
            preset == SpeedCurvePreset.NONE -> emptyList()
            !customPoints.isNullOrEmpty() -> SpeedCurveMapper.normalizedPoints(customPoints)
            else -> preset.defaultPoints()
        }
        return updateVideoClip(clipId, actor, "设置曲线变速「${preset.label}」") { clip ->
            clip.copy(speedCurvePreset = preset, speedCurvePoints = points)
        }
    }

    fun applyFilterToAllClips(preset: FilterPreset, intensity: Float, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "全部片段应用滤镜「${preset.label}」") { project ->
            project.copy(
                videoClips = project.videoClips.map {
                    it.copy(filterPreset = preset, filterIntensity = intensity.coerceIn(0f, 1f))
                },
            )
        }
    }

    fun applyColorToAllClips(grade: ColorGrade, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val safe = grade.clamped()
        return mutateProject(actor, "全部片段同步调色参数") { project ->
            project.copy(videoClips = project.videoClips.map { it.copy(colorGrade = safe) })
        }
    }

    fun applyTransitionToAllClips(transition: ClipTransition, durationMs: Long, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val safeDur = durationMs.coerceIn(100L, 2_000L)
        return mutateProject(actor, "全部切点应用转场「${transition.label}」") { project ->
            project.copy(
                videoClips = project.videoClips.mapIndexed { idx, clip ->
                    if (idx < project.videoClips.lastIndex) {
                        clip.copy(transitionOut = transition, transitionDurationMs = safeDur)
                    } else {
                        clip.copy(transitionOut = ClipTransition.NONE)
                    }
                },
            )
        }
    }

    // ---- Picture-in-Picture Overlays ----

    fun addOverlayClip(
        overlay: OverlayClip,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): MutationOutcome {
        return mutateProject(
            actor = actor,
            summary = "添加画中画「${overlay.displayName}」",
            selection = TimelineSelection(SelectionKind.OVERLAY_CLIP, overlay.id),
            expectedProjectId = expectedProjectId,
        ) { project ->
            project.copy(overlayClips = project.overlayClips + overlay)
        }
    }

    fun updateOverlayClip(
        overlayId: String,
        actor: CollabActor = CollabActor.HUMAN,
        summary: String = "调整画中画属性",
        recordUndo: Boolean = true,
        transform: (OverlayClip) -> OverlayClip,
    ): MutationOutcome {
        return mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            if (project.isTrackLocked(TrackId.V2)) return@mutateProject project
            project.copy(overlayClips = project.overlayClips.map { if (it.id == overlayId) transform(it) else it })
        }
    }

    fun deleteOverlayClip(overlayId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "删除画中画图层", selection = TimelineSelection()) { project ->
            if (project.isTrackLocked(TrackId.V2)) project
            else project.copy(overlayClips = project.overlayClips.filterNot { it.id == overlayId })
        }
    }

    fun duplicateOverlayClip(overlayId: String, actor: CollabActor = CollabActor.HUMAN): OverlayClip? {
        val src = state.value.activeProject.overlayClips.firstOrNull { it.id == overlayId } ?: return null
        val copy = src.copy(
            id = newStudioId("pip"),
            timelineStartMs = src.timelineEndMs,
        )
        return if (addOverlayClip(copy, actor = actor).changed) copy else null
    }

    fun trimOverlayClip(
        overlayId: String,
        newTimelineStartMs: Long,
        newDurationMs: Long,
        recordUndo: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        return updateOverlayClip(overlayId, actor, "调整画中画时间区间", recordUndo = recordUndo) { ov ->
            val safeStart = newTimelineStartMs.coerceAtLeast(0L)
            val maxDur = if (ov.mediaType == MediaAssetType.IMAGE) MAX_IMAGE_DURATION_MS else (ov.sourceDurationMs - ov.trimStartMs).coerceAtLeast(100L)
            val safeDur = newDurationMs.coerceIn(100L, maxDur)
            val nextSourceDur = if (ov.mediaType == MediaAssetType.IMAGE) maxOf(ov.sourceDurationMs, ov.trimStartMs + safeDur) else ov.sourceDurationMs
            ov.copy(sourceDurationMs = nextSourceDur, timelineStartMs = safeStart, trimEndMs = ov.trimStartMs + safeDur)
        }
    }

    fun toggleMuteAllMainTrack(actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val clips = state.value.activeProject.videoClips
        if (clips.isEmpty()) {
            val cur = state.value.activeProject
            return MutationOutcome(false, cur.revision, cur.revision, cur.id)
        }
        val anyUnmuted = clips.any { it.mediaType == MediaAssetType.VIDEO && it.hasAudio && !it.muted && !it.audioSeparated }
        return mutateProject(actor, if (anyUnmuted) "关闭主轨原声" else "开启主轨原声") { project ->
            project.copy(
                videoClips = project.videoClips.map { c ->
                    if (c.mediaType == MediaAssetType.VIDEO && c.hasAudio && !c.audioSeparated) {
                        c.copy(muted = anyUnmuted, volume = if (!anyUnmuted && c.volume < 0.05f) 1f else c.volume)
                    } else c
                },
            )
        }
    }

    fun applyCropPreset(clipId: String, aspectW: Float?, aspectH: Float?, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val clip = state.value.activeProject.videoClips.firstOrNull { it.id == clipId }
            ?: return MutationOutcome(false, state.value.activeProject.revision, state.value.activeProject.revision, state.value.activeProject.id)
        if (aspectW == null || aspectH == null) {
            return updateVideoClip(clipId, actor, "还原画面裁剪") {
                it.copy(transform = it.transform.copy(crop = null).normalized())
            }
        }
        val srcRatio = (clip.width.coerceAtLeast(1).toFloat() / clip.height.coerceAtLeast(1).toFloat())
        val targetRatio = aspectW / aspectH
        val crop = if (srcRatio > targetRatio) {
            val wFrac = (targetRatio / srcRatio).coerceIn(0.15f, 1f)
            val margin = (1f - wFrac) / 2f
            CropRect(left = margin, top = 0f, right = 1f - margin, bottom = 1f)
        } else {
            val hFrac = (srcRatio / targetRatio).coerceIn(0.15f, 1f)
            val margin = (1f - hFrac) / 2f
            CropRect(left = 0f, top = margin, right = 1f, bottom = 1f - margin)
        }
        return updateVideoClip(clipId, actor, "裁剪比例 ${aspectW.toInt()}:${aspectH.toInt()}") {
            it.copy(transform = it.transform.copy(crop = crop).normalized())
        }
    }

    fun resetClipTransform(clipId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return updateVideoClip(clipId, actor, "重置画面变换") {
            it.copy(transform = ClipTransform(), opacity = 1f)
        }
    }

    // ---- Audio Track Mutations ----

    fun addAudioClip(
        audio: AudioClip,
        actor: CollabActor = CollabActor.HUMAN,
        expectedProjectId: String? = null,
    ): MutationOutcome {
        return mutateProject(
            actor = actor,
            summary = "添加音频「${audio.displayName}」",
            selection = TimelineSelection(SelectionKind.AUDIO_CLIP, audio.id),
            expectedProjectId = expectedProjectId,
        ) { project ->
            project.copy(audioClips = project.audioClips + audio)
        }
    }

    fun updateAudioClip(
        audioId: String,
        actor: CollabActor = CollabActor.HUMAN,
        summary: String = "调整音频参数",
        recordUndo: Boolean = true,
        transform: (AudioClip) -> AudioClip,
    ): MutationOutcome {
        return mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            project.copy(audioClips = project.audioClips.map { a ->
                if (a.id == audioId) {
                    val track = if (a.trackIndex == 0) TrackId.A1 else TrackId.A2
                    if (project.isTrackLocked(track)) a else transform(a)
                } else a
            })
        }
    }

    fun splitAudioClipAtPlayhead(audioId: String? = null, actor: CollabActor = CollabActor.HUMAN): Pair<AudioClip, AudioClip>? {
        val current = state.value
        val playhead = current.playheadMs
        val target = (audioId?.let { id -> current.activeProject.audioClips.firstOrNull { it.id == id } }
            ?: current.activeProject.audioClips.firstOrNull { playhead in (it.timelineStartMs + 100L)..(it.timelineEndMs - 100L) })
            ?: return null
        if (playhead <= target.timelineStartMs + 100L || playhead >= target.timelineEndMs - 100L) {
            setBanner("分割点需距离音频片段首尾至少 0.1 秒")
            return null
        }
        val offsetTimeline = playhead - target.timelineStartMs
        val rawSrcDelta = (offsetTimeline * target.safeSpeed).toLong()
        val splitSourceMs = if (target.reverse) {
            (target.trimEndMs - rawSrcDelta).coerceIn(target.trimStartMs + 100L, target.trimEndMs - 100L)
        } else {
            (target.trimStartMs + rawSrcDelta).coerceIn(target.trimStartMs + 100L, target.trimEndMs - 100L)
        }
        val firstRange = if (target.reverse) splitSourceMs to target.trimEndMs else target.trimStartMs to splitSourceMs
        val secondRange = if (target.reverse) target.trimStartMs to splitSourceMs else splitSourceMs to target.trimEndMs
        val first = target.copy(trimStartMs = firstRange.first, trimEndMs = firstRange.second, fadeOutMs = 0L)
        val second = target.copy(
            id = newStudioId("aud"),
            trimStartMs = secondRange.first,
            trimEndMs = secondRange.second,
            timelineStartMs = playhead,
            fadeInMs = 0L,
            linkGroupId = null,
        )
        val outcome = mutateProject(
            actor = actor,
            summary = "分割音频「${target.displayName}」",
            selection = TimelineSelection(SelectionKind.AUDIO_CLIP, second.id),
        ) { project ->
            val idx = project.audioClips.indexOfFirst { it.id == target.id }
            if (idx < 0) project else {
                val list = project.audioClips.toMutableList()
                list[idx] = first
                list.add(idx + 1, second)
                project.copy(audioClips = list)
            }
        }
        return if (outcome.changed) first to second else null
    }

    fun duplicateAudioClip(audioId: String, actor: CollabActor = CollabActor.HUMAN): AudioClip? {
        val src = state.value.activeProject.audioClips.firstOrNull { it.id == audioId } ?: return null
        val copy = src.copy(id = newStudioId("aud"), timelineStartMs = src.timelineEndMs, linkGroupId = null)
        return if (addAudioClip(copy, actor = actor).changed) copy else null
    }

    fun trimAudioClip(
        audioId: String,
        newTimelineStartMs: Long,
        newTrimStartMs: Long,
        newTrimEndMs: Long,
        recordUndo: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        return updateAudioClip(audioId, actor, "调整音频区间", recordUndo = recordUndo) { a ->
            val maxDur = a.sourceDurationMs.coerceAtLeast(150L)
            val safeTrimStart = newTrimStartMs.coerceIn(0L, (maxDur - 100L).coerceAtLeast(0L))
            val safeTrimEnd = newTrimEndMs.coerceIn(safeTrimStart + 100L, maxDur)
            a.copy(
                timelineStartMs = newTimelineStartMs.coerceAtLeast(0L),
                trimStartMs = safeTrimStart,
                trimEndMs = safeTrimEnd,
            )
        }
    }

    fun deleteAudioClip(audioId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "删除音频片段", selection = TimelineSelection()) { project ->
            val target = project.audioClips.firstOrNull { it.id == audioId } ?: return@mutateProject project
            val track = if (target.trackIndex == 0) TrackId.A1 else TrackId.A2
            if (project.isTrackLocked(track)) return@mutateProject project
            val link = target.linkGroupId
            project.copy(
                audioClips = project.audioClips.filterNot { it.id == audioId },
                // Clear linkGroupId on linked video so user can explicitly restore original audio (F19)
                videoClips = if (link != null) {
                    project.videoClips.map { if (it.linkGroupId == link) it.copy(linkGroupId = null) else it }
                } else project.videoClips,
            )
        }
    }

    // ---- Text & Subtitle Mutations (including Batch Pro Workflows) ----

    fun addTextOverlay(item: TextOverlayItem, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(
            actor = actor,
            summary = "添加${if (item.isSubtitle) "字幕" else "文字"}「${item.text.take(18)}」",
            selection = TimelineSelection(SelectionKind.TEXT_OVERLAY, item.id),
        ) { project ->
            if (project.isTrackLocked(TrackId.T1)) project
            else project.copy(textOverlays = (project.textOverlays + item).sortedBy { it.timelineStartMs })
        }
    }

    fun duplicateTextOverlay(textId: String, actor: CollabActor = CollabActor.HUMAN): TextOverlayItem? {
        val src = state.value.activeProject.textOverlays.firstOrNull { it.id == textId } ?: return null
        val dur = src.durationMs
        val copy = src.copy(
            id = newStudioId("txt"),
            timelineStartMs = src.timelineEndMs,
            timelineEndMs = src.timelineEndMs + dur,
        )
        return if (addTextOverlay(copy, actor = actor).changed) copy else null
    }

    fun trimTextOverlay(
        textId: String,
        newStartMs: Long,
        newEndMs: Long,
        recordUndo: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        return updateTextOverlay(textId, actor, "调整文字时间区间", recordUndo = recordUndo) { t ->
            val s = newStartMs.coerceAtLeast(0L)
            val e = newEndMs.coerceAtLeast(s + 150L)
            t.copy(timelineStartMs = s, timelineEndMs = e)
        }
    }

    fun updateTextOverlay(
        textId: String,
        actor: CollabActor = CollabActor.HUMAN,
        summary: String = "更新文字/字幕",
        recordUndo: Boolean = true,
        transform: (TextOverlayItem) -> TextOverlayItem,
    ): MutationOutcome {
        return mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            if (project.isTrackLocked(TrackId.T1)) return@mutateProject project
            project.copy(
                textOverlays = project.textOverlays
                    .map { if (it.id == textId) transform(it) else it }
                    .sortedBy { it.timelineStartMs },
            )
        }
    }

    fun deleteTextOverlay(textId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "删除文字/字幕", selection = TimelineSelection()) { project ->
            if (project.isTrackLocked(TrackId.T1)) project
            else project.copy(textOverlays = project.textOverlays.filterNot { it.id == textId })
        }
    }

    fun importSrtText(srt: String, replaceExistingSubtitles: Boolean = true, actor: CollabActor = CollabActor.HUMAN): Int {
        val parsed = parseSrtContent(srt)
        if (parsed.isEmpty()) return 0
        mutateProject(actor, "导入 ${parsed.size} 条 SRT 字幕") { project ->
            val kept = if (replaceExistingSubtitles) project.textOverlays.filterNot { it.isSubtitle } else project.textOverlays
            project.copy(textOverlays = (kept + parsed).sortedBy { it.timelineStartMs })
        }
        return parsed.size
    }

    fun shiftAllSubtitles(deltaMs: Long, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        if (deltaMs == 0L) {
            val cur = state.value.activeProject
            return MutationOutcome(false, cur.revision, cur.revision, cur.id)
        }
        return mutateProject(actor, "批量平移全部字幕 ${if (deltaMs > 0) "+" else ""}${deltaMs}ms") { p ->
            p.copy(
                textOverlays = p.textOverlays.map { t ->
                    if (!t.isSubtitle) t else {
                        val s = (t.timelineStartMs + deltaMs).coerceAtLeast(0L)
                        val e = (s + t.durationMs).coerceAtLeast(s + 150L)
                        t.copy(timelineStartMs = s, timelineEndMs = e)
                    }
                }.sortedBy { it.timelineStartMs },
            )
        }
    }

    fun batchReplaceSubtitleText(find: String, replacement: String, actor: CollabActor = CollabActor.HUMAN): Int {
        val needle = find.trim()
        if (needle.isEmpty()) return 0
        var replacedCount = 0
        mutateProject(actor, "字幕批量替换「$needle」→「$replacement」") { p ->
            p.copy(
                textOverlays = p.textOverlays.map { t ->
                    if (t.text.contains(needle)) {
                        replacedCount++
                        t.copy(text = t.text.replace(needle, replacement))
                    } else t
                },
            )
        }
        return replacedCount
    }

    fun mergeSubtitleWithNext(textId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "合并相邻字幕") { p ->
            val sorted = p.textOverlays.sortedBy { it.timelineStartMs }
            val idx = sorted.indexOfFirst { it.id == textId }
            if (idx < 0 || idx >= sorted.lastIndex) return@mutateProject p
            val first = sorted[idx]
            val second = sorted[idx + 1]
            val merged = first.copy(
                text = "${first.text.trim()}\n${second.text.trim()}",
                timelineEndMs = maxOf(first.timelineEndMs, second.timelineEndMs),
            )
            val list = sorted.toMutableList()
            list[idx] = merged
            list.removeAt(idx + 1)
            p.copy(textOverlays = list)
        }
    }

    fun applyStyleToAllSubtitles(sourceTextId: String, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "同步当前字幕样式到全部字幕") { p ->
            val src = p.textOverlays.firstOrNull { it.id == sourceTextId } ?: return@mutateProject p
            p.copy(
                textOverlays = p.textOverlays.map { t ->
                    if (!t.isSubtitle) t else t.copy(
                        stylePreset = src.stylePreset,
                        textColorArgb = src.textColorArgb,
                        strokeColorArgb = src.strokeColorArgb,
                        strokeWidthPx = src.strokeWidthPx,
                        backgroundColorArgb = src.backgroundColorArgb,
                        bold = src.bold,
                        fontSizeSp = src.fontSizeSp,
                        normalizedY = src.normalizedY,
                        animation = src.animation,
                    )
                },
            )
        }
    }

    // ---- Canvas & Markers ----

    fun updateCanvas(
        aspect: CanvasAspectRatio? = null,
        backgroundColor: Long? = null,
        blurBackground: Boolean? = null,
        fps: Int? = null,
        resolution: ExportResolution? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): MutationOutcome {
        val outcome = mutateProject(actor, "更新画布与输出规格") { project ->
            project.copy(
                canvasAspect = aspect ?: project.canvasAspect,
                canvasBackgroundColor = backgroundColor ?: project.canvasBackgroundColor,
                canvasBlurBackground = blurBackground ?: project.canvasBlurBackground,
                fps = fps?.coerceIn(24, 60) ?: project.fps,
                resolution = resolution ?: project.resolution,
            )
        }
        if (fps != null || resolution != null) {
            mutableState.update { current ->
                current.copy(
                    exportSettings = current.exportSettings.copy(
                        resolution = resolution ?: current.exportSettings.resolution,
                        fps = fps?.coerceIn(24, 60) ?: current.exportSettings.fps,
                    ),
                )
            }
        }
        return outcome
    }

    fun addMarker(positionMs: Long, label: String, kind: String = "manual", actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        val marker = TimelineMarker(positionMs = positionMs.coerceAtLeast(0L), label = label.trim().ifBlank { "标记" }, kind = kind)
        return mutateProject(actor, "添加时间轴标记「${marker.label}」") { project ->
            project.copy(markers = (project.markers + marker).sortedBy { it.positionMs })
        }
    }

    fun clearMarkers(kind: String? = null, actor: CollabActor = CollabActor.HUMAN): MutationOutcome {
        return mutateProject(actor, "清理时间轴标记") { project ->
            val remaining = if (kind == null) emptyList() else project.markers.filterNot { it.kind == kind }
            project.copy(markers = remaining)
        }
    }

    /** Executes a multi-action atomic batch transaction recording EXACTLY ONE Undo entry (F24). */
    fun applyBatchTransaction(
        actor: CollabActor,
        summary: String,
        expectedProjectId: String? = null,
        expectedBaseRevision: Long? = null,
        selection: TimelineSelection? = null,
        transform: (MediaProject) -> MediaProject,
    ): MutationOutcome {
        return mutateProject(
            actor = actor,
            summary = summary,
            selection = selection,
            recordUndo = true,
            expectedProjectId = expectedProjectId,
            expectedBaseRevision = expectedBaseRevision,
            transform = transform,
        )
    }

    // ---- Navigation, Selection, Playback, Undo/Redo ----

    fun select(kind: SelectionKind, itemId: String?) {
        mutableState.update { it.copy(selection = TimelineSelection(kind, itemId)) }
    }

    fun clearSelection() {
        mutableState.update { it.copy(selection = TimelineSelection()) }
    }

    fun seekTo(ms: Long) {
        val maxMs = state.value.activeProject.totalDurationMs.coerceAtLeast(0L)
        val clamped = ms.coerceIn(0L, maxMs)
        mutableState.update {
            it.copy(
                playheadMs = clamped,
                seekGeneration = it.seekGeneration + 1L,
            )
        }
    }

    fun syncPlayheadFromPlayback(ms: Long) {
        val maxMs = state.value.activeProject.totalDurationMs.coerceAtLeast(0L)
        val clamped = ms.coerceIn(0L, maxMs)
        mutableState.update { it.copy(playheadMs = clamped) }
    }

    fun stepPlayhead(deltaMs: Long) {
        seekTo(state.value.playheadMs + deltaMs)
    }

    /** Exact rational frame stepping with zero cumulative drift (fixes F21!). */
    fun stepFrames(deltaFrames: Int) {
        val fps = state.value.activeProject.fps.coerceIn(15, 60)
        if (state.value.isPlaying) setPlaying(false)
        val nextMs = StudioTimebase.stepFramesFromMs(state.value.playheadMs, deltaFrames, fps)
        seekTo(nextMs)
    }

    fun jumpToAdjacentCut(forward: Boolean) {
        val project = state.value.activeProject
        val cur = state.value.playheadMs
        val points = buildSet {
            add(0L)
            add(project.totalDurationMs)
            project.mainTrackSpans().forEach { add(it.startMs); add(it.endMs) }
            project.markers.forEach { add(it.positionMs) }
        }.sorted()
        val target = if (forward) {
            points.firstOrNull { it > cur + 20L } ?: project.totalDurationMs
        } else {
            points.lastOrNull { it < cur - 20L } ?: 0L
        }
        seekTo(target)
    }

    fun setPlaying(playing: Boolean) {
        mutableState.update { current ->
            val canPlay = playing && current.activeProject.totalDurationMs > 0L
            val restarted = canPlay && current.playheadMs >= current.activeProject.totalDurationMs - 40L
            val nextPos = if (restarted) 0L else current.playheadMs
            current.copy(
                isPlaying = canPlay,
                playheadMs = nextPos,
                seekGeneration = if (restarted) current.seekGeneration + 1L else current.seekGeneration,
            )
        }
    }

    fun setZoomDpPerSec(dpPerSec: Float) {
        mutableState.update { it.copy(timelineZoomDpPerSec = dpPerSec.coerceIn(12f, 240f)) }
    }

    fun fitTimelineZoom(viewportWidthDp: Float) {
        val durSec = (state.value.activeProject.totalDurationMs / 1000f).coerceAtLeast(4f)
        val target = ((viewportWidthDp * 0.72f) / durSec).coerceIn(12f, 180f)
        setZoomDpPerSec(target)
    }

    fun toggleSnap() {
        mutableState.update { it.copy(snapEnabled = !it.snapEnabled) }
    }

    fun toggleSafeGrid() {
        mutableState.update { it.copy(showSafeGrid = !it.showSafeGrid) }
    }

    fun setCompareOriginal(compare: Boolean) {
        mutableState.update { it.copy(compareOriginal = compare) }
    }

    fun toggleFrameTimecodeMode() {
        mutableState.update { it.copy(frameTimecodeMode = !it.frameTimecodeMode) }
    }

    fun beginGestureEdit() {
        synchronized(workspaceLock) {
            if (pendingGestureBaseline == null) {
                val active = mutableState.value.activeProject
                pendingGestureBaseline = active
                pendingGestureProjectId = active.id
            }
        }
    }

    fun cancelGestureEdit() {
        synchronized(workspaceLock) {
            val base = pendingGestureBaseline
            val baseId = pendingGestureProjectId
            pendingGestureBaseline = null
            pendingGestureProjectId = null
            val current = mutableState.value.activeProject
            if (base != null && baseId == current.id && !base.contentEquals(current)) {
                val restored = base.copy(revision = current.revision + 1L, updatedAtMs = System.currentTimeMillis())
                cancelPendingDebounceLocked()
                mutableState.update { st ->
                    st.copy(
                        activeProject = restored,
                        projects = upsertProjectSummary(st.projects, restored.toSummary()),
                        playheadMs = st.playheadMs.coerceAtMost(restored.totalDurationMs),
                        seekGeneration = st.seekGeneration + 1L,
                    )
                }
                enqueuePersistAsync(restored, delayMs = 0L)
            }
        }
    }

    fun commitGestureEdit(summary: String, actor: CollabActor = CollabActor.HUMAN) {
        var toSave: MediaProject? = null
        synchronized(workspaceLock) {
            val base = pendingGestureBaseline
            val baseId = pendingGestureProjectId
            pendingGestureBaseline = null
            pendingGestureProjectId = null
            val currentProject = mutableState.value.activeProject
            // Reject gesture baseline if user switched projects mid-gesture (F14!)
            if (base != null && baseId == currentProject.id && !base.contentEquals(currentProject)) {
                undoStack.addLast(base)
                if (undoStack.size > maxHistory) undoStack.removeFirst()
                redoStack.clear()
                val committed = currentProject.copy(
                    revision = currentProject.revision + 1L,
                    updatedAtMs = System.currentTimeMillis(),
                )
                val uSize = undoStack.size
                val rSize = redoStack.size
                mutableState.update { current ->
                    current.copy(
                        activeProject = committed,
                        projects = upsertProjectSummary(current.projects, committed.toSummary()),
                        canUndo = uSize > 0,
                        canRedo = rSize > 0,
                        undoCount = uSize,
                        redoCount = rSize,
                        saveStatus = SaveStatus.SAVING,
                        collabEvents = appendEvent(current.collabEvents, actor, summary),
                    )
                }
                toSave = committed
            }
        }
        toSave?.let { persistNowSafe(it) }
    }

    fun clearBanner() {
        mutableState.update { it.copy(bannerMessage = null) }
    }

    fun setBanner(message: String) {
        mutableState.update { it.copy(bannerMessage = message) }
    }

    fun undo(actor: CollabActor = CollabActor.HUMAN): Boolean {
        val restored = synchronized(workspaceLock) {
            cancelPendingDebounceLocked()
            pendingGestureBaseline = null
            pendingGestureProjectId = null
            if (undoStack.isEmpty()) return false
            val current = mutableState.value.activeProject
            redoStack.addLast(current)
            if (redoStack.size > maxHistory) redoStack.removeFirst()
            val prev = undoStack.removeLast()
            // Advance monotonic revision so persistence never treats undo as a stale older revision (F14!)
            val withNewRev = prev.copy(
                revision = maxOf(current.revision, prev.revision) + 1L,
                updatedAtMs = System.currentTimeMillis(),
            )
            val uSize = undoStack.size
            val rSize = redoStack.size
            mutableState.update { st ->
                st.copy(
                    activeProject = withNewRev,
                    projects = upsertProjectSummary(st.projects, withNewRev.toSummary()),
                    playheadMs = st.playheadMs.coerceAtMost(withNewRev.totalDurationMs),
                    seekGeneration = st.seekGeneration + 1L,
                    canUndo = uSize > 0,
                    canRedo = rSize > 0,
                    undoCount = uSize,
                    redoCount = rSize,
                    saveStatus = SaveStatus.SAVING,
                    collabEvents = appendEvent(st.collabEvents, actor, "撤销上一步操作"),
                )
            }
            withNewRev
        }
        persistNowSafe(restored)
        return true
    }

    fun redo(actor: CollabActor = CollabActor.HUMAN): Boolean {
        val restored = synchronized(workspaceLock) {
            cancelPendingDebounceLocked()
            pendingGestureBaseline = null
            pendingGestureProjectId = null
            if (redoStack.isEmpty()) return false
            val current = mutableState.value.activeProject
            undoStack.addLast(current)
            if (undoStack.size > maxHistory) undoStack.removeFirst()
            val next = redoStack.removeLast()
            val withNewRev = next.copy(
                revision = maxOf(current.revision, next.revision) + 1L,
                updatedAtMs = System.currentTimeMillis(),
            )
            val uSize = undoStack.size
            val rSize = redoStack.size
            mutableState.update { st ->
                st.copy(
                    activeProject = withNewRev,
                    projects = upsertProjectSummary(st.projects, withNewRev.toSummary()),
                    playheadMs = st.playheadMs.coerceAtMost(withNewRev.totalDurationMs),
                    seekGeneration = st.seekGeneration + 1L,
                    canUndo = uSize > 0,
                    canRedo = rSize > 0,
                    undoCount = uSize,
                    redoCount = rSize,
                    saveStatus = SaveStatus.SAVING,
                    collabEvents = appendEvent(st.collabEvents, actor, "重做操作"),
                )
            }
            withNewRev
        }
        persistNowSafe(restored)
        return true
    }

    // ---- Unified Atomic Smart-Task Coordinator (F13, F16, F18, F22, F23, F24) ----

    private data class SmartTaskReservation(val generation: Long, val jobId: String)

    private fun reserveSmartTask(label: String, progress: Float? = null): SmartTaskReservation? {
        return synchronized(taskLock) {
            if (mutableState.value.smartTask.busy) return null
            val gen = ++smartGeneration
            val jobId = newStudioId("task")
            mutableState.update {
                it.copy(
                    smartTask = SmartTaskState(
                        busy = true,
                        cancelling = false,
                        jobId = jobId,
                        label = label,
                        progress = progress,
                    ),
                )
            }
            SmartTaskReservation(gen, jobId)
        }
    }

    private fun updateSmartProgressIfCurrent(gen: Long, label: String? = null, progress: Float? = null) {
        synchronized(taskLock) {
            if (smartGeneration != gen) return
            mutableState.update { st ->
                if (!st.smartTask.busy) st else st.copy(
                    smartTask = st.smartTask.copy(
                        label = label ?: st.smartTask.label,
                        progress = progress ?: st.smartTask.progress,
                    ),
                )
            }
        }
    }

    private fun launchSmartJob(
        reservation: SmartTaskReservation,
        block: suspend () -> String,
    ) {
        val job = scope.launch {
            try {
                val message = block()
                synchronized(taskLock) {
                    if (smartGeneration == reservation.generation) {
                        smartJob = null
                        mutableState.update { it.copy(smartTask = SmartTaskState(lastMessage = message)) }
                    }
                }
            } catch (cancelled: CancellationException) {
                synchronized(taskLock) {
                    if (smartGeneration == reservation.generation) {
                        smartJob = null
                        mutableState.update { it.copy(smartTask = SmartTaskState(lastMessage = "智能任务已取消")) }
                    }
                }
                throw cancelled
            } catch (error: Exception) {
                synchronized(taskLock) {
                    if (smartGeneration == reservation.generation) {
                        smartJob = null
                        mutableState.update {
                            it.copy(smartTask = SmartTaskState(error = error.message ?: error.javaClass.simpleName))
                        }
                    }
                }
            }
        }
        synchronized(taskLock) {
            if (smartGeneration == reservation.generation) {
                smartJob = job
            } else {
                job.cancel()
            }
        }
    }

    fun runSmartRemoveSilences(clipId: String? = null, actor: CollabActor = CollabActor.HUMAN): Boolean {
        val ctx = appContext ?: return false
        val snapshot = state.value.activeProject
        val targetClip = (clipId?.let { id -> snapshot.videoClips.firstOrNull { it.id == id } }
            ?: snapshot.resolveVideoAt(state.value.playheadMs)?.span?.clip
            ?: snapshot.videoClips.firstOrNull()) ?: run {
            setBanner("请先添加视频片段再进行静音检测")
            return false
        }
        val reservation = reserveSmartTask("正在分析静音与气口...") ?: return false
        launchSmartJob(reservation) {
            executeSmartRemoveSilencesInternal(ctx, snapshot.id, targetClip, actor)
        }
        return true
    }

    internal suspend fun executeSmartRemoveSilencesInternal(
        ctx: Context,
        targetProjectId: String,
        targetClip: VideoClip,
        actor: CollabActor,
    ): String {
        val silences = MediaSmartAnalyzer.detectSilences(ctx, targetClip.sourcePath)
        val keptSpans = MediaSmartAnalyzer.computeNonSilentSpans(targetClip.trimStartMs, targetClip.trimEndMs, silences)
        if (keptSpans.isEmpty()) {
            return "该片段全程均为静音，未自动删除（请手动调整阈值或删减）"
        }
        val unchanged = keptSpans.size == 1 &&
            abs(keptSpans[0].first - targetClip.trimStartMs) < 80L &&
            abs(keptSpans[0].second - targetClip.trimEndMs) < 80L
        if (silences.isEmpty() || unchanged) {
            return "未检测到需要裁剪的静音气口"
        }
        // Respect reverse ordering & outer-only transition/fade hygiene (F18 & F23!)
        val orderedSpans = if (targetClip.reverse) keptSpans.reversed() else keptSpans
        val newClips = orderedSpans.mapIndexed { idx, (s, e) ->
            val isFirst = idx == 0
            val isLast = idx == orderedSpans.lastIndex
            targetClip.copy(
                id = if (isFirst) targetClip.id else newStudioId("clip"),
                trimStartMs = s,
                trimEndMs = e,
                fadeInMs = if (isFirst) targetClip.fadeInMs else 0L,
                videoFadeInMs = if (isFirst) targetClip.videoFadeInMs else 0L,
                fadeOutMs = if (isLast) targetClip.fadeOutMs else 0L,
                videoFadeOutMs = if (isLast) targetClip.videoFadeOutMs else 0L,
                transitionOut = if (isLast) targetClip.transitionOut else ClipTransition.NONE,
            )
        }
        val outcome = mutateProject(
            actor = actor,
            summary = "智能去气口：剪除 ${silences.size} 处静音，保留 ${newClips.size} 段精华",
            expectedProjectId = targetProjectId,
        ) { p ->
            val idx = p.videoClips.indexOfFirst { it.id == targetClip.id }
            if (idx < 0) p else {
                val list = p.videoClips.toMutableList()
                list.removeAt(idx)
                list.addAll(idx, newClips)
                p.copy(videoClips = list)
            }
        }
        return if (outcome.conflictReason != null) {
            "去气口结果未应用：${outcome.conflictReason}"
        } else if (!outcome.changed) {
            "目标片段已被修改或删除，未应用静音裁剪"
        } else {
            "已完成智能去气口：保留 ${newClips.size} 段有效画面"
        }
    }

    fun runSmartSceneDetect(autoSplit: Boolean = false, actor: CollabActor = CollabActor.HUMAN): Boolean {
        val ctx = appContext ?: return false
        val snapshot = state.value.activeProject
        val targetSpan = snapshot.resolveVideoAt(state.value.playheadMs)?.span
            ?: snapshot.mainTrackSpans().firstOrNull()
            ?: run {
                setBanner("请先添加视频片段再检测场景切点")
                return false
            }
        val reservation = reserveSmartTask("正在识别镜头切换点...") ?: return false
        launchSmartJob(reservation) {
            executeSmartSceneDetectInternal(ctx, snapshot.id, targetSpan, autoSplit, actor)
        }
        return true
    }

    internal suspend fun executeSmartSceneDetectInternal(
        ctx: Context,
        targetProjectId: String,
        targetSpan: ClipTimelineSpan,
        autoSplit: Boolean,
        actor: CollabActor,
    ): String {
        val clip = targetSpan.clip
        val cuts = MediaSmartAnalyzer.detectSceneCuts(ctx, clip.sourcePath)
            .filter { it > clip.trimStartMs + 250L && it < clip.trimEndMs - 250L }
        if (cuts.isEmpty()) {
            return "未检测到明显镜头切换"
        }
        val outcome = if (autoSplit) {
            val boundaries = listOf(clip.trimStartMs) + cuts + listOf(clip.trimEndMs)
            val rawRanges = boundaries.zipWithNext().filter { (a, b) -> b - a >= 200L }
            val orderedRanges = if (clip.reverse) rawRanges.reversed() else rawRanges
            val segments = orderedRanges.mapIndexed { idx, (a, b) ->
                val isFirst = idx == 0
                val isLast = idx == orderedRanges.lastIndex
                clip.copy(
                    id = if (isFirst) clip.id else newStudioId("clip"),
                    trimStartMs = a,
                    trimEndMs = b,
                    fadeInMs = if (isFirst) clip.fadeInMs else 0L,
                    videoFadeInMs = if (isFirst) clip.videoFadeInMs else 0L,
                    fadeOutMs = if (isLast) clip.fadeOutMs else 0L,
                    videoFadeOutMs = if (isLast) clip.videoFadeOutMs else 0L,
                    transitionOut = if (isLast) clip.transitionOut else ClipTransition.NONE,
                )
            }
            mutateProject(
                actor = actor,
                summary = "AI 镜头识别：自动切分为 ${segments.size} 个分镜",
                expectedProjectId = targetProjectId,
            ) { p ->
                val idx = p.videoClips.indexOfFirst { it.id == clip.id }
                if (idx < 0) p else {
                    val list = p.videoClips.toMutableList()
                    list.removeAt(idx)
                    list.addAll(idx, segments)
                    p.copy(videoClips = list)
                }
            }
        } else {
            val markers = cuts.mapIndexed { idx, srcTs ->
                val srcOffset = if (clip.reverse) (clip.trimEndMs - srcTs) else (srcTs - clip.trimStartMs)
                val timelineTs = targetSpan.startMs + (srcOffset / clip.safeSpeed).toLong()
                TimelineMarker(positionMs = timelineTs.coerceAtLeast(0L), label = "镜头 ${idx + 1}", kind = "scene")
            }
            mutateProject(
                actor = actor,
                summary = "标记 ${markers.size} 个场景切换点",
                expectedProjectId = targetProjectId,
            ) { p ->
                p.copy(markers = (p.markers.filterNot { it.kind == "scene" } + markers).sortedBy { it.positionMs })
            }
        }
        return if (outcome.conflictReason != null) {
            "场景检测结果未应用：${outcome.conflictReason}"
        } else {
            "已识别 ${cuts.size} 个镜头切点"
        }
    }

    fun runSmartBeatDetect(actor: CollabActor = CollabActor.HUMAN): Boolean {
        val ctx = appContext ?: return false
        val snapshot = state.value.activeProject
        val reservation = reserveSmartTask("正在提取高精度音频节拍...") ?: return false
        launchSmartJob(reservation) {
            executeSmartBeatDetectInternal(ctx, snapshot, actor)
        }
        return true
    }

    internal suspend fun executeSmartBeatDetectInternal(
        ctx: Context,
        snapshot: MediaProject,
        actor: CollabActor,
    ): String {
        val selectedAudio = snapshot.audioClips.firstOrNull { it.effectiveAudioActive }
        val selectedVideoSpan = snapshot.mainTrackSpans().firstOrNull { it.clip.effectiveAudioActive }
        val beats: List<Long>
        val baseStart: Long
        if (selectedAudio != null) {
            baseStart = selectedAudio.timelineStartMs
            beats = MediaSmartAnalyzer.detectBeats(
                context = ctx,
                path = selectedAudio.sourcePath,
                durationMs = selectedAudio.sourceSpanMs,
                trimStartMs = selectedAudio.trimStartMs,
                trimEndMs = selectedAudio.trimEndMs,
                speed = selectedAudio.safeSpeed,
            )
        } else if (selectedVideoSpan != null) {
            val c = selectedVideoSpan.clip
            baseStart = selectedVideoSpan.startMs
            beats = MediaSmartAnalyzer.detectBeats(
                context = ctx,
                path = c.sourcePath,
                durationMs = c.sourceSpanMs,
                trimStartMs = c.trimStartMs,
                trimEndMs = c.trimEndMs,
                speed = c.safeSpeed,
            )
        } else {
            return "请先添加带声音的视频或背景音乐再检测节拍"
        }

        if (beats.isEmpty()) {
            return "未检测到明显鼓点节拍"
        }
        val markers = beats.mapIndexed { idx, offset ->
            TimelineMarker(positionMs = baseStart + offset, label = "节拍 ${idx + 1}", kind = "beat")
        }
        val outcome = mutateProject(
            actor = actor,
            summary = "生成 ${markers.size} 个节拍卡点标记",
            expectedProjectId = snapshot.id,
        ) { p ->
            p.copy(markers = (p.markers.filterNot { it.kind == "beat" } + markers).sortedBy { it.positionMs })
        }
        return if (outcome.conflictReason != null) {
            "节拍标记未应用：${outcome.conflictReason}"
        } else {
            "已自动标记 ${markers.size} 个卡点节拍"
        }
    }

    fun runAutoSubtitles(
        language: String = "zh",
        replaceExistingSubtitles: Boolean = false,
        rangeStartMs: Long = 0L,
        rangeEndMs: Long? = null,
        actor: CollabActor = CollabActor.AI,
    ): Boolean {
        val ctx = appContext ?: return false
        val snapshot = state.value.activeProject
        val effectiveEnd = (rangeEndMs ?: snapshot.totalDurationMs).coerceAtMost(snapshot.totalDurationMs)
        if (effectiveEnd <= rangeStartMs + 150L) {
            setBanner("当前工程没有可识别字幕的有效音频区间")
            return false
        }
        val reservation = reserveSmartTask("正在提取工程混音并按语音分段识别字幕...", progress = 0.05f) ?: return false
        launchSmartJob(reservation) {
            executeAutoSubtitlesInternal(
                ctx = ctx,
                snapshot = snapshot,
                rangeStartMs = rangeStartMs,
                rangeEndMs = effectiveEnd,
                language = language,
                replaceExistingSubtitles = replaceExistingSubtitles,
                actor = actor,
                onProgress = { p ->
                    updateSmartProgressIfCurrent(
                        gen = reservation.generation,
                        label = "语音分段识别字幕 ${(p * 100).toInt()}%",
                        progress = p,
                    )
                },
            )
        }
        return true
    }

    internal suspend fun executeAutoSubtitlesInternal(
        ctx: Context,
        snapshot: MediaProject,
        rangeStartMs: Long,
        rangeEndMs: Long,
        language: String,
        replaceExistingSubtitles: Boolean,
        actor: CollabActor,
        onProgress: (Float) -> Unit = {},
    ): String {
        val generated = MediaSmartAnalyzer.transcribeProjectTimelineToSubtitles(
            context = ctx,
            project = snapshot,
            rangeStartMs = rangeStartMs,
            rangeEndMs = rangeEndMs,
            language = language,
            onProgress = onProgress,
        )
        val outcome = mutateProject(
            actor = actor,
            summary = "AI 语音分段识别生成 ${generated.size} 条字幕",
            expectedProjectId = snapshot.id,
        ) { p ->
            val kept = if (replaceExistingSubtitles) {
                // Only replace subtitles within the transcribed range so out-of-range manual subtitles stay safe (F22!)
                p.textOverlays.filterNot { it.isSubtitle && it.timelineStartMs >= rangeStartMs && it.timelineEndMs <= rangeEndMs }
            } else {
                p.textOverlays
            }
            p.copy(textOverlays = (kept + generated).sortedBy { it.timelineStartMs })
        }
        return if (outcome.conflictReason != null) {
            "字幕识别完成但未写入：${outcome.conflictReason}"
        } else {
            "已生成 ${generated.size} 条语音分段对齐字幕（可在字幕列表微调）"
        }
    }

    fun runAiCopilotInstruction(instruction: String): Boolean {
        val ctx = appContext ?: return false
        val clean = instruction.trim()
        if (clean.isBlank()) return false
        val snapshot = state.value.activeProject
        val reservation = reserveSmartTask("AI 剪辑助手正在规划并校验编辑方案...") ?: return false
        launchSmartJob(reservation) {
            MediaAiCopilotEngine.executeInstruction(
                context = ctx,
                workspace = this@MediaStudioWorkspace,
                instruction = clean,
                expectedProjectId = snapshot.id,
                expectedBaseRevision = snapshot.revision,
            )
        }
        return true
    }

    fun cancelSmartTask() {
        val jobToCancel = synchronized(taskLock) {
            val activeJob = smartJob
            if (activeJob != null && activeJob.isActive) {
                mutableState.update { it.copy(smartTask = it.smartTask.copy(cancelling = true, label = "正在安全停止任务...")) }
                activeJob
            } else {
                smartJob = null
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
                null
            }
        }
        jobToCancel?.cancel()
    }

    fun clearSmartTaskNotice() {
        synchronized(taskLock) {
            if (!mutableState.value.smartTask.busy) {
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
            }
        }
    }

    fun captureCurrentFrameCover(composite: Boolean = true) {
        val ctx = appContext ?: return
        val snapshot = state.value.activeProject
        val atMs = state.value.playheadMs
        if (snapshot.totalDurationMs <= 0L) {
            setBanner("当前工程没有可截帧的画面")
            return
        }
        val reservation = reserveSmartTask(if (composite) "正在渲染当前合成封面帧..." else "正在提取原始画面帧...") ?: return
        launchSmartJob(reservation) {
            val outDir = KiyoriPaths.mediaStudioExportsDir()
            val outFile = File(outDir, "Cover_${System.currentTimeMillis()}.png")
            if (composite) {
                MediaSmartAnalyzer.renderCompositeFrameToPng(ctx, snapshot, atMs, outFile)
            } else {
                val active = snapshot.resolveVideoAt(atMs) ?: error("当前时间点没有原始视频帧")
                MediaSmartAnalyzer.extractFrameToPng(ctx, active.span.clip.sourcePath, active.sourcePositionMs, outFile)
            }
            setBanner("封面帧已保存：${outFile.absolutePath}")
            "封面帧已保存：${outFile.name}"
        }
    }

    // ---- Unified Export Coordinator (UI + Tool share ONE owner, fixes F17!) ----

    fun updateExportSettings(transform: (ExportSettings) -> ExportSettings) {
        mutableState.update { it.copy(exportSettings = transform(it.exportSettings)) }
    }

    fun startExport(
        overrideSettings: ExportSettings? = null,
        explicitOutputPath: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): Boolean {
        val ctx = appContext ?: return false
        val projectSnapshot: MediaProject
        val settingsSnapshot: ExportSettings
        val gen: Long
        val jobId: String

        synchronized(exportLock) {
            if (mutableState.value.exportState.active || exportJob?.isActive == true) {
                return false
            }
            projectSnapshot = mutableState.value.activeProject
            settingsSnapshot = overrideSettings ?: mutableState.value.exportSettings
            gen = ++exportGeneration
            jobId = newStudioId("exp")
            mutableState.update {
                it.copy(
                    isPlaying = false,
                    exportSettings = settingsSnapshot,
                    exportState = ExportProgressState(
                        phase = ExportPhase.PREPARING,
                        progress = 0.02f,
                        statusText = "准备导出 (rev #${projectSnapshot.revision})...",
                        jobId = jobId,
                        projectId = projectSnapshot.id,
                        projectRevision = projectSnapshot.revision,
                    ),
                )
            }
            exportJob = scope.launch {
                runExportLifecycle(
                    ctx = ctx,
                    gen = gen,
                    jobId = jobId,
                    projectSnapshot = projectSnapshot,
                    settingsSnapshot = settingsSnapshot,
                    explicitOutputPath = explicitOutputPath,
                    actor = actor,
                )
            }
        }
        return true
    }

    suspend fun exportBlockingForTool(
        settings: ExportSettings,
        explicitOutputPath: String? = null,
    ): ExportResult {
        val ctx = requireNotNull(appContext) { "缺少 Android Context，无法导出" }
        val projectSnapshot: MediaProject
        val gen: Long
        val jobId: String
        val deferred = kotlinx.coroutines.CompletableDeferred<ExportResult>()

        synchronized(exportLock) {
            check(!mutableState.value.exportState.active && exportJob?.isActive != true) {
                "当前已有导出任务正在运行，请等待完成或先取消后再启动"
            }
            projectSnapshot = mutableState.value.activeProject
            gen = ++exportGeneration
            jobId = newStudioId("exp")
            mutableState.update {
                it.copy(
                    isPlaying = false,
                    exportSettings = settings,
                    exportState = ExportProgressState(
                        phase = ExportPhase.PREPARING,
                        progress = 0.02f,
                        statusText = "AI 触发渲染导出 (rev #${projectSnapshot.revision})...",
                        jobId = jobId,
                        projectId = projectSnapshot.id,
                        projectRevision = projectSnapshot.revision,
                    ),
                )
            }
            exportJob = scope.launch {
                try {
                    val res = runExportLifecycle(
                        ctx = ctx,
                        gen = gen,
                        jobId = jobId,
                        projectSnapshot = projectSnapshot,
                        settingsSnapshot = settings,
                        explicitOutputPath = explicitOutputPath,
                        actor = CollabActor.AI,
                    )
                    deferred.complete(res)
                } catch (err: Throwable) {
                    deferred.completeExceptionally(err)
                }
            }
        }
        return deferred.await()
    }

    private suspend fun runExportLifecycle(
        ctx: Context,
        gen: Long,
        jobId: String,
        projectSnapshot: MediaProject,
        settingsSnapshot: ExportSettings,
        explicitOutputPath: String?,
        actor: CollabActor,
    ): ExportResult {
        return try {
            val result = MediaExportEngine.exportProject(
                context = ctx,
                project = projectSnapshot,
                settings = settingsSnapshot,
                explicitOutputPath = explicitOutputPath,
                jobId = jobId,
            ) { progress ->
                synchronized(exportLock) {
                    if (exportGeneration == gen && mutableState.value.exportState.phase != ExportPhase.CANCELLING) {
                        mutableState.update { it.copy(exportState = progress) }
                    }
                }
            }
            synchronized(exportLock) {
                if (exportGeneration == gen) {
                    exportJob = null
                    mutableState.update { current ->
                        current.copy(
                            collabEvents = appendEvent(
                                current.collabEvents,
                                actor,
                                "导出 ${settingsSnapshot.format.label} 成功 (${result.sizeBytes / 1024} KB)",
                            ),
                        )
                    }
                }
            }
            result
        } catch (cancelled: CancellationException) {
            synchronized(exportLock) {
                if (exportGeneration == gen) {
                    exportJob = null
                    mutableState.update {
                        it.copy(
                            exportState = ExportProgressState(
                                phase = ExportPhase.CANCELLED,
                                statusText = "导出已取消",
                                jobId = jobId,
                                projectId = projectSnapshot.id,
                                projectRevision = projectSnapshot.revision,
                            ),
                        )
                    }
                }
            }
            throw cancelled
        } catch (error: Exception) {
            synchronized(exportLock) {
                if (exportGeneration == gen) {
                    exportJob = null
                    mutableState.update {
                        it.copy(
                            exportState = ExportProgressState(
                                phase = ExportPhase.FAILED,
                                statusText = "导出失败",
                                errorMessage = error.message ?: error.javaClass.simpleName,
                                jobId = jobId,
                                projectId = projectSnapshot.id,
                                projectRevision = projectSnapshot.revision,
                            ),
                        )
                    }
                }
            }
            throw error
        }
    }

    fun cancelExport() {
        val jobToCancel = synchronized(exportLock) {
            val active = exportJob
            if (active != null && active.isActive) {
                mutableState.update { st ->
                    st.copy(
                        exportState = st.exportState.copy(
                            phase = ExportPhase.CANCELLING,
                            statusText = "正在安全停止 FFmpeg 渲染并清理临时文件...",
                        ),
                    )
                }
                active
            } else {
                null
            }
        }
        jobToCancel?.cancel()
    }

    fun resetExportState() {
        synchronized(exportLock) {
            if (!mutableState.value.exportState.active) {
                mutableState.update { it.copy(exportState = ExportProgressState()) }
            }
        }
    }

    // ---- Internal Single-Owner Serial Transaction & Persistence Engine (F12, F13, F14, F15) ----

    private fun mutateProject(
        actor: CollabActor,
        summary: String,
        selection: TimelineSelection? = null,
        recordUndo: Boolean = true,
        expectedProjectId: String? = null,
        expectedBaseRevision: Long? = null,
        persistImmediately: Boolean = recordUndo,
        transform: (MediaProject) -> MediaProject,
    ): MutationOutcome {
        var committedToPersistSync: MediaProject? = null
        val outcome = synchronized(workspaceLock) {
            val currentProject = mutableState.value.activeProject
            if (expectedProjectId != null && currentProject.id != expectedProjectId) {
                return@synchronized MutationOutcome(
                    changed = false,
                    baseRevision = currentProject.revision,
                    newRevision = currentProject.revision,
                    projectId = currentProject.id,
                    conflictReason = "当前工程已切换，忽略旧工程 ($expectedProjectId) 的异步写入",
                )
            }
            if (expectedBaseRevision != null && currentProject.revision != expectedBaseRevision) {
                return@synchronized MutationOutcome(
                    changed = false,
                    baseRevision = currentProject.revision,
                    newRevision = currentProject.revision,
                    projectId = currentProject.id,
                    conflictReason = "工程版本已变更 (期望 rev=$expectedBaseRevision，实际 rev=${currentProject.revision})",
                )
            }

            val transformed = transform(currentProject)
            if (transformed.contentEquals(currentProject)) {
                return@synchronized MutationOutcome(
                    changed = false,
                    baseRevision = currentProject.revision,
                    newRevision = currentProject.revision,
                    projectId = currentProject.id,
                )
            }

            val nextRevision = currentProject.revision + 1L
            val nextProject = transformed.copy(
                updatedAtMs = System.currentTimeMillis(),
                revision = nextRevision,
                schemaVersion = CURRENT_PROJECT_SCHEMA_VERSION,
            )

            if (recordUndo) {
                pendingGestureBaseline = null
                pendingGestureProjectId = null
                undoStack.addLast(currentProject)
                if (undoStack.size > maxHistory) undoStack.removeFirst()
                redoStack.clear()
                cancelPendingDebounceLocked()
                committedToPersistSync = nextProject
            } else if (persistImmediately) {
                cancelPendingDebounceLocked()
                committedToPersistSync = nextProject
            } else {
                enqueuePersistAsync(nextProject, delayMs = 320L)
            }

            val uSize = undoStack.size
            val rSize = redoStack.size
            mutableState.update { current ->
                current.copy(
                    projects = upsertProjectSummary(current.projects, nextProject.toSummary()),
                    activeProject = nextProject,
                    selection = selection ?: current.selection,
                    playheadMs = current.playheadMs.coerceAtMost(nextProject.totalDurationMs),
                    canUndo = uSize > 0,
                    canRedo = rSize > 0,
                    undoCount = uSize,
                    redoCount = rSize,
                    saveStatus = if (committedToPersistSync != null) SaveStatus.SAVING else SaveStatus.DIRTY,
                    collabEvents = if (recordUndo) appendEvent(current.collabEvents, actor, summary) else current.collabEvents,
                )
            }
            MutationOutcome(
                changed = true,
                baseRevision = currentProject.revision,
                newRevision = nextRevision,
                projectId = nextProject.id,
            )
        }

        committedToPersistSync?.let { persistNowSafe(it) }
        return outcome
    }

    private fun persistNowSafe(project: MediaProject) {
        val result = runCatching { persistence.saveProject(project) }
        synchronized(workspaceLock) {
            val active = mutableState.value.activeProject
            if (active.id == project.id && active.revision <= project.revision) {
                result.onSuccess {
                    mutableState.update { it.copy(saveStatus = SaveStatus.SAVED, lastSaveError = null) }
                }.onFailure { err ->
                    mutableState.update {
                        it.copy(
                            saveStatus = SaveStatus.FAILED,
                            lastSaveError = err.message ?: "保存失败",
                            bannerMessage = "草稿保存失败：${err.message}",
                        )
                    }
                }
            }
        }
    }

    private fun enqueuePersistAsync(project: MediaProject, delayMs: Long) {
        debouncedSaveJob?.cancel()
        debouncedSaveJob = persistScope.launch {
            if (delayMs > 0L) delay(delayMs)
            persistNowSafe(project)
        }
    }

    private fun cancelPendingDebounceLocked() {
        debouncedSaveJob?.cancel()
        debouncedSaveJob = null
    }

    private fun clearHistoryAndGestureLocked() {
        undoStack.clear()
        redoStack.clear()
        pendingGestureBaseline = null
        pendingGestureProjectId = null
    }

    private fun upsertProjectSummary(existing: List<ProjectSummary>, updated: ProjectSummary): List<ProjectSummary> =
        (listOf(updated) + existing.filterNot { it.id == updated.id }).sortedByDescending { it.updatedAtMs }

    private fun appendEvent(existing: List<AiCollabEvent>, actor: CollabActor, summary: String): List<AiCollabEvent> =
        (listOf(AiCollabEvent(actor = actor, summary = summary)) + existing).take(40)

    companion object {
        @Volatile
        private var instance: MediaStudioWorkspace? = null

        fun getInstance(context: Context): MediaStudioWorkspace =
            instance ?: synchronized(this) {
                instance ?: MediaStudioWorkspace(
                    appContext = context.applicationContext,
                    persistence = MediaStudioPersistence(KiyoriPaths.mediaStudioProjectsDir(context.applicationContext)),
                ).also { instance = it }
            }
    }
}
