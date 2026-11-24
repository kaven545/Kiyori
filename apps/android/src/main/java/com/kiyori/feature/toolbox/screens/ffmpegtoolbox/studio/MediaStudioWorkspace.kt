package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unique state owner for Kiyori Media Studio (音视频处理工作台).
 * Both the Compose CapCut-style Studio UI and Kiyori's AI Agent tools (`media_studio`) read and
 * mutate this single instance so human and AI collaborate on the exact same live timeline.
 */
internal class MediaStudioWorkspace internal constructor(
    private val appContext: Context?,
    private val persistence: MediaStudioPersistence,
    private val probeOverride: (suspend (String) -> ProbedMediaInfo)? = null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val historyLock = Any()
    private val undoStack = ArrayDeque<MediaProject>()
    private val redoStack = ArrayDeque<MediaProject>()
    private var pendingGestureBaseline: MediaProject? = null
    private val maxHistory = 50

    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<MediaStudioState> = mutableState.asStateFlow()

    private var exportJob: Job? = null
    private var smartJob: Job? = null
    private var debouncedSaveJob: Job? = null

    private fun initialState(): MediaStudioState {
        val projects = persistence.listProjects()
        val firstProject = projects.firstOrNull()?.let { persistence.loadProject(it.id) } ?: MediaProject()
        return MediaStudioState(
            projects = projects,
            activeProject = firstProject,
            inEditor = false,
            exportSettings = ExportSettings(
                resolution = firstProject.resolution,
                fps = firstProject.fps,
            ),
        )
    }

    fun refreshProjects() {
        val list = persistence.listProjects()
        mutableState.update { it.copy(projects = list) }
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
        )
        synchronized(historyLock) {
            undoStack.clear()
            redoStack.clear()
        }
        persistence.saveProject(project)
        mutableState.update { current ->
            current.copy(
                projects = persistence.listProjects(),
                activeProject = project,
                inEditor = enterEditor || current.inEditor,
                selection = TimelineSelection(),
                playheadMs = 0L,
                isPlaying = false,
                canUndo = false,
                canRedo = false,
                undoCount = 0,
                redoCount = 0,
                exportSettings = current.exportSettings.copy(resolution = project.resolution, fps = project.fps),
                collabEvents = appendEvent(current.collabEvents, actor, "新建工程「${project.name}」"),
            )
        }
        return project
    }

    fun openProject(projectId: String, enterEditor: Boolean = true): MediaProject? {
        val loaded = persistence.loadProject(projectId) ?: return null
        synchronized(historyLock) {
            undoStack.clear()
            redoStack.clear()
        }
        mutableState.update { current ->
            current.copy(
                activeProject = loaded,
                inEditor = enterEditor,
                selection = TimelineSelection(),
                playheadMs = 0L,
                isPlaying = false,
                canUndo = false,
                canRedo = false,
                undoCount = 0,
                redoCount = 0,
                exportSettings = current.exportSettings.copy(resolution = loaded.resolution, fps = loaded.fps),
            )
        }
        return loaded
    }

    fun enterActiveEditor() {
        mutableState.update { it.copy(inEditor = true) }
    }

    fun closeEditorToHub() {
        mutableState.update { it.copy(inEditor = false, isPlaying = false) }
        refreshProjects()
    }

    fun renameProject(newName: String, actor: CollabActor = CollabActor.HUMAN) {
        val clean = newName.trim().take(60)
        if (clean.isBlank()) return
        mutateProject(actor, "重命名工程为「$clean」") { it.copy(name = clean) }
    }

    fun duplicateProject(projectId: String): MediaProject? {
        val source = persistence.loadProject(projectId) ?: return null
        val copy = source.copy(
            id = newStudioId("proj"),
            name = "${source.name} 副本",
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
        )
        persistence.saveProject(copy)
        refreshProjects()
        return copy
    }

    fun deleteProject(projectId: String): Boolean {
        val deleted = persistence.deleteProject(projectId)
        val remaining = persistence.listProjects()
        mutableState.update { current ->
            if (current.activeProject.id == projectId) {
                val next = remaining.firstOrNull()?.let { persistence.loadProject(it.id) } ?: MediaProject()
                synchronized(historyLock) {
                    undoStack.clear()
                    redoStack.clear()
                }
                current.copy(
                    projects = remaining,
                    activeProject = next,
                    inEditor = false,
                    selection = TimelineSelection(),
                    playheadMs = 0L,
                    isPlaying = false,
                    canUndo = false,
                    canRedo = false,
                )
            } else {
                current.copy(projects = remaining)
            }
        }
        return deleted
    }

    // ---- Media Import ----

    suspend fun importLocalFileToMainTrack(
        path: String,
        displayNameOverride: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): VideoClip {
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
        addVideoClip(clip, actor = actor)
        return clip
    }

    suspend fun importLocalFileToOverlayTrack(
        path: String,
        timelineStartMs: Long = state.value.playheadMs,
        displayNameOverride: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): OverlayClip {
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
        )
        addOverlayClip(overlay, actor = actor)
        return overlay
    }

    suspend fun importLocalFileToAudioTrack(
        path: String,
        trackIndex: Int = 0,
        timelineStartMs: Long = state.value.playheadMs,
        displayNameOverride: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ): AudioClip {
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
        addAudioClip(audio, actor = actor)
        // Extract real audio waveform asynchronously
        val ctx = appContext
        if (ctx != null) {
            scope.launch {
                val bars = runCatching { MediaSmartAnalyzer.extractWaveform(ctx, info.path, 64) }.getOrDefault(emptyList())
                if (bars.isNotEmpty()) {
                    mutableState.update { current ->
                        val updated = current.activeProject.copy(
                            audioClips = current.activeProject.audioClips.map {
                                if (it.id == audio.id) it.copy(waveform = bars) else it
                            },
                        )
                        persistence.saveProject(updated)
                        current.copy(activeProject = updated)
                    }
                }
            }
        }
        return audio
    }

    fun importUrisToMainTrack(uris: List<Uri>, autoCreateProjectIfHub: Boolean = true) {
        val ctx = appContext ?: return
        if (uris.isEmpty()) return
        scope.launch {
            mutableState.update { it.copy(importingMedia = true, bannerMessage = "正在导入 ${uris.size} 个媒体素材...") }
            try {
                if (autoCreateProjectIfHub && !state.value.inEditor && state.value.activeProject.videoClips.isNotEmpty()) {
                    createProject(name = "剪辑 ${state.value.projects.size + 1}", enterEditor = true)
                } else {
                    enterActiveEditor()
                }
                var importedCount = 0
                for (uri in uris) {
                    val (copiedFile, displayName) = copyUriToStudioMedia(ctx, uri)
                    importLocalFileToMainTrack(copiedFile.absolutePath, displayNameOverride = displayName)
                    importedCount++
                }
                mutableState.update { it.copy(importingMedia = false, bannerMessage = "已导入 $importedCount 个片段到主轨道") }
            } catch (error: Exception) {
                mutableState.update { it.copy(importingMedia = false, bannerMessage = "导入素材失败：${error.message}") }
            }
        }
    }

    fun importUriToOverlayTrack(uri: Uri) {
        val ctx = appContext ?: return
        scope.launch {
            mutableState.update { it.copy(importingMedia = true, bannerMessage = "正在导入画中画素材...") }
            try {
                val (copiedFile, displayName) = copyUriToStudioMedia(ctx, uri)
                importLocalFileToOverlayTrack(copiedFile.absolutePath, displayNameOverride = displayName)
                mutableState.update { it.copy(importingMedia = false, bannerMessage = "已添加画中画：$displayName") }
            } catch (error: Exception) {
                mutableState.update { it.copy(importingMedia = false, bannerMessage = "导入画中画失败：${error.message}") }
            }
        }
    }

    fun importUriToAudioTrack(uri: Uri, trackIndex: Int = 0) {
        val ctx = appContext ?: return
        scope.launch {
            mutableState.update { it.copy(importingMedia = true, bannerMessage = "正在导入音频并解析波形...") }
            try {
                val (copiedFile, displayName) = copyUriToStudioMedia(ctx, uri)
                importLocalFileToAudioTrack(copiedFile.absolutePath, trackIndex = trackIndex, displayNameOverride = displayName)
                mutableState.update { it.copy(importingMedia = false, bannerMessage = "已添加音频：$displayName") }
            } catch (error: Exception) {
                mutableState.update { it.copy(importingMedia = false, bannerMessage = "导入音频失败：${error.message}") }
            }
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
        val destFile = File(KiyoriPaths.mediaStudioMediaDir(context), "${UUID.randomUUID().toString().take(8)}_$safeName".let {
            if (it.endsWith(".$ext", ignoreCase = true)) it else "$it.$ext"
        })
        val input = requireNotNull(resolver.openInputStream(uri)) { "无法读取所选媒体文件" }
        input.use { inp ->
            destFile.outputStream().use { out ->
                inp.copyTo(out, bufferSize = 64 * 1024)
            }
        }
        return destFile to displayName
    }

    // ---- Main Video Track Mutations ----

    fun addVideoClip(clip: VideoClip, insertIndex: Int? = null, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(
            actor = actor,
            summary = "添加主轨片段「${clip.displayName}」",
            selection = TimelineSelection(SelectionKind.VIDEO_CLIP, clip.id),
        ) { project ->
            val mutable = project.videoClips.toMutableList()
            val idx = insertIndex?.coerceIn(0, mutable.size) ?: mutable.size
            mutable.add(idx, clip)
            // Auto-adapt canvas on very first clip if user hasn't added anything yet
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
    ) {
        mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            project.copy(
                videoClips = project.videoClips.map { clip ->
                    if (clip.id == clipId) transform(clip) else clip
                },
            )
        }
    }

    fun trimVideoClip(
        clipId: String,
        trimStartMs: Long,
        trimEndMs: Long,
        actor: CollabActor = CollabActor.HUMAN,
        recordUndo: Boolean = true,
    ) {
        updateVideoClip(clipId, actor, "裁剪片段区间", recordUndo = recordUndo) { clip ->
            val maxDur = clip.sourceDurationMs.coerceAtLeast(200L)
            val safeStart = trimStartMs.coerceIn(0L, maxDur - 200L)
            val safeEnd = trimEndMs.coerceIn(safeStart + 200L, maxDur)
            clip.copy(trimStartMs = safeStart, trimEndMs = safeEnd)
        }
    }

    fun splitClipAtPlayhead(actor: CollabActor = CollabActor.HUMAN): Pair<VideoClip, VideoClip>? {
        val current = state.value
        val active = current.activeProject.resolveVideoAt(current.playheadMs) ?: return null
        return splitVideoClipAtSourcePosition(active.span.clip.id, active.sourcePositionMs, actor)
    }

    fun splitVideoClipAtSourcePosition(
        clipId: String,
        sourceSplitMs: Long,
        actor: CollabActor = CollabActor.HUMAN,
    ): Pair<VideoClip, VideoClip>? {
        val project = state.value.activeProject
        val index = project.videoClips.indexOfFirst { it.id == clipId }
        if (index < 0) return null
        val clip = project.videoClips[index]
        if (sourceSplitMs <= clip.trimStartMs + 150L || sourceSplitMs >= clip.trimEndMs - 150L) {
            setBanner("分割点需距离片段首尾至少 0.15 秒")
            return null
        }
        val first = clip.copy(
            trimEndMs = sourceSplitMs,
            transitionOut = ClipTransition.NONE,
        )
        val second = clip.copy(
            id = newStudioId("clip"),
            trimStartMs = sourceSplitMs,
        )
        mutateProject(
            actor = actor,
            summary = "在 ${formatTimecodeMs(sourceSplitMs)} 分割「${clip.displayName}」",
            selection = TimelineSelection(SelectionKind.VIDEO_CLIP, second.id),
        ) { p ->
            val list = p.videoClips.toMutableList()
            list[index] = first
            list.add(index + 1, second)
            p.copy(videoClips = list)
        }
        return first to second
    }

    fun duplicateVideoClip(clipId: String, actor: CollabActor = CollabActor.HUMAN): VideoClip? {
        val project = state.value.activeProject
        val idx = project.videoClips.indexOfFirst { it.id == clipId }
        if (idx < 0) return null
        val copy = project.videoClips[idx].copy(id = newStudioId("clip"))
        mutateProject(
            actor = actor,
            summary = "复制片段「${copy.displayName}」",
            selection = TimelineSelection(SelectionKind.VIDEO_CLIP, copy.id),
        ) { p ->
            val list = p.videoClips.toMutableList()
            list.add(idx + 1, copy)
            p.copy(videoClips = list)
        }
        return copy
    }

    fun deleteVideoClip(clipId: String, actor: CollabActor = CollabActor.HUMAN) {
        val clipName = state.value.activeProject.videoClips.firstOrNull { it.id == clipId }?.displayName ?: return
        mutateProject(
            actor = actor,
            summary = "删除主轨片段「$clipName」",
            selection = TimelineSelection(),
        ) { project ->
            project.copy(videoClips = project.videoClips.filterNot { it.id == clipId })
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

    fun reorderVideoClip(fromIndex: Int, toIndex: Int, actor: CollabActor = CollabActor.HUMAN) {
        val project = state.value.activeProject
        if (fromIndex !in project.videoClips.indices || toIndex !in project.videoClips.indices || fromIndex == toIndex) return
        mutateProject(actor, "调整主轨片段顺序 (#${fromIndex + 1} → #${toIndex + 1})") { p ->
            val list = p.videoClips.toMutableList()
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            p.copy(videoClips = list)
        }
    }

    fun separateAudioFromClip(clipId: String, actor: CollabActor = CollabActor.HUMAN): AudioClip? {
        val project = state.value.activeProject
        val span = project.mainTrackSpans().firstOrNull { it.clip.id == clipId } ?: return null
        val clip = span.clip
        if (clip.mediaType != MediaAssetType.VIDEO || !clip.hasAudio) {
            setBanner("该片段不包含可分离的音轨")
            return null
        }
        val audio = AudioClip(
            sourcePath = clip.sourcePath,
            displayName = "${clip.displayName} (提取音频)",
            trackIndex = 1,
            sourceDurationMs = clip.sourceDurationMs,
            trimStartMs = clip.trimStartMs,
            trimEndMs = clip.trimEndMs,
            timelineStartMs = span.startMs,
            volume = clip.volume,
            speed = clip.safeSpeed.coerceIn(0.5f, 2f),
        )
        mutateProject(
            actor = actor,
            summary = "从「${clip.displayName}」分离音轨",
            selection = TimelineSelection(SelectionKind.AUDIO_CLIP, audio.id),
        ) { p ->
            p.copy(
                videoClips = p.videoClips.map { if (it.id == clipId) it.copy(audioSeparated = true) else it },
                audioClips = p.audioClips + audio,
            )
        }
        val ctx = appContext
        if (ctx != null) {
            scope.launch {
                val bars = runCatching { MediaSmartAnalyzer.extractWaveform(ctx, clip.sourcePath, 64) }.getOrDefault(emptyList())
                if (bars.isNotEmpty()) {
                    mutableState.update { current ->
                        val updated = current.activeProject.copy(
                            audioClips = current.activeProject.audioClips.map {
                                if (it.id == audio.id) it.copy(waveform = bars) else it
                            },
                        )
                        persistence.saveProject(updated)
                        current.copy(activeProject = updated)
                    }
                }
            }
        }
        return audio
    }

    fun insertFreezeFrameAtPlayhead(freezeDurationMs: Long = 2_500L, actor: CollabActor = CollabActor.HUMAN) {
        val ctx = appContext ?: return
        val active = state.value.activeProject.resolveVideoAt(state.value.playheadMs) ?: return
        val clip = active.span.clip
        scope.launch {
            mutableState.update { it.copy(smartTask = SmartTaskState(busy = true, label = "正在生成定格画面...")) }
            try {
                val freezeFile = File(KiyoriPaths.mediaStudioMediaDir(ctx), "freeze_${UUID.randomUUID().toString().take(8)}.png")
                MediaSmartAnalyzer.extractFrameToPng(ctx, clip.sourcePath, active.sourcePositionMs, freezeFile)
                val freezeClip = VideoClip(
                    sourcePath = freezeFile.absolutePath,
                    displayName = "${clip.displayName} 定格",
                    mediaType = MediaAssetType.IMAGE,
                    sourceDurationMs = freezeDurationMs.coerceIn(500L, 10_000L),
                    width = clip.width,
                    height = clip.height,
                    hasAudio = false,
                    trimStartMs = 0L,
                    trimEndMs = freezeDurationMs.coerceIn(500L, 10_000L),
                    colorGrade = clip.colorGrade,
                    filterPreset = clip.filterPreset,
                    filterIntensity = clip.filterIntensity,
                    isFreezeFrame = true,
                )
                val idx = state.value.activeProject.videoClips.indexOfFirst { it.id == clip.id }
                addVideoClip(freezeClip, insertIndex = if (idx >= 0) idx + 1 else null, actor = actor)
                mutableState.update { it.copy(smartTask = SmartTaskState(lastMessage = "已插入定格画面")) }
            } catch (error: Exception) {
                mutableState.update { it.copy(smartTask = SmartTaskState(error = "定格失败：${error.message}")) }
            }
        }
    }

    fun applyFilterToAllClips(preset: FilterPreset, intensity: Float, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(actor, "全部片段应用滤镜「${preset.label}」") { project ->
            project.copy(
                videoClips = project.videoClips.map {
                    it.copy(filterPreset = preset, filterIntensity = intensity.coerceIn(0f, 1f))
                },
            )
        }
    }

    fun applyColorToAllClips(grade: ColorGrade, actor: CollabActor = CollabActor.HUMAN) {
        val safe = grade.clamped()
        mutateProject(actor, "全部片段同步调色参数") { project ->
            project.copy(videoClips = project.videoClips.map { it.copy(colorGrade = safe) })
        }
    }

    fun applyTransitionToAllClips(transition: ClipTransition, durationMs: Long, actor: CollabActor = CollabActor.HUMAN) {
        val safeDur = durationMs.coerceIn(200L, 2_000L)
        mutateProject(actor, "全部切点应用转场「${transition.label}」") { project ->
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

    fun addOverlayClip(overlay: OverlayClip, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(
            actor = actor,
            summary = "添加画中画「${overlay.displayName}」",
            selection = TimelineSelection(SelectionKind.OVERLAY_CLIP, overlay.id),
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
    ) {
        mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            project.copy(overlayClips = project.overlayClips.map { if (it.id == overlayId) transform(it) else it })
        }
    }

    fun deleteOverlayClip(overlayId: String, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(actor, "删除画中画图层", selection = TimelineSelection()) { project ->
            project.copy(overlayClips = project.overlayClips.filterNot { it.id == overlayId })
        }
    }

    fun duplicateOverlayClip(overlayId: String, actor: CollabActor = CollabActor.HUMAN): OverlayClip? {
        val src = state.value.activeProject.overlayClips.firstOrNull { it.id == overlayId } ?: return null
        val copy = src.copy(
            id = newStudioId("pip"),
            timelineStartMs = src.timelineEndMs.coerceAtMost(maxOf(state.value.activeProject.totalDurationMs, src.timelineEndMs)),
        )
        addOverlayClip(copy, actor = actor)
        return copy
    }

    fun trimOverlayClip(
        overlayId: String,
        newTimelineStartMs: Long,
        newDurationMs: Long,
        recordUndo: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ) {
        updateOverlayClip(overlayId, actor, "调整画中画时间区间", recordUndo = recordUndo) { ov ->
            val safeStart = newTimelineStartMs.coerceAtLeast(0L)
            val maxDur = if (ov.mediaType == MediaAssetType.IMAGE) 60_000L else (ov.sourceDurationMs - ov.trimStartMs).coerceAtLeast(300L)
            val safeDur = newDurationMs.coerceIn(300L, maxDur)
            ov.copy(timelineStartMs = safeStart, trimEndMs = ov.trimStartMs + safeDur)
        }
    }

    fun toggleMuteAllMainTrack(actor: CollabActor = CollabActor.HUMAN) {
        val clips = state.value.activeProject.videoClips
        if (clips.isEmpty()) return
        val anyUnmuted = clips.any { it.mediaType == MediaAssetType.VIDEO && it.hasAudio && !it.muted && !it.audioSeparated }
        mutateProject(actor, if (anyUnmuted) "关闭主轨原声" else "开启主轨原声") { project ->
            project.copy(
                videoClips = project.videoClips.map { c ->
                    if (c.mediaType == MediaAssetType.VIDEO && c.hasAudio && !c.audioSeparated) {
                        c.copy(muted = anyUnmuted, volume = if (!anyUnmuted && c.volume < 0.05f) 1f else c.volume)
                    } else c
                },
            )
        }
    }

    fun applyCropPreset(clipId: String, aspectW: Float?, aspectH: Float?, actor: CollabActor = CollabActor.HUMAN) {
        val clip = state.value.activeProject.videoClips.firstOrNull { it.id == clipId } ?: return
        if (aspectW == null || aspectH == null) {
            updateVideoClip(clipId, actor, "还原画面裁剪") {
                it.copy(transform = it.transform.copy(crop = null).normalized())
            }
            return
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
        updateVideoClip(clipId, actor, "裁剪比例 ${aspectW.toInt()}:${aspectH.toInt()}") {
            it.copy(transform = it.transform.copy(crop = crop).normalized())
        }
    }

    fun resetClipTransform(clipId: String, actor: CollabActor = CollabActor.HUMAN) {
        updateVideoClip(clipId, actor, "重置画面变换") {
            it.copy(transform = ClipTransform())
        }
    }

    // ---- Audio Track Mutations ----

    fun addAudioClip(audio: AudioClip, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(
            actor = actor,
            summary = "添加音频「${audio.displayName}」",
            selection = TimelineSelection(SelectionKind.AUDIO_CLIP, audio.id),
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
    ) {
        mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            project.copy(audioClips = project.audioClips.map { if (it.id == audioId) transform(it) else it })
        }
    }

    fun splitAudioClipAtPlayhead(audioId: String? = null, actor: CollabActor = CollabActor.HUMAN): Pair<AudioClip, AudioClip>? {
        val current = state.value
        val playhead = current.playheadMs
        val target = (audioId?.let { id -> current.activeProject.audioClips.firstOrNull { it.id == id } }
            ?: current.activeProject.audioClips.firstOrNull { playhead in (it.timelineStartMs + 150L)..(it.timelineEndMs - 150L) })
            ?: return null
        if (playhead <= target.timelineStartMs + 150L || playhead >= target.timelineEndMs - 150L) {
            setBanner("分割点需距离音频片段首尾至少 0.15 秒")
            return null
        }
        val offsetTimeline = playhead - target.timelineStartMs
        val splitSourceMs = (target.trimStartMs + (offsetTimeline * target.safeSpeed).toLong())
            .coerceIn(target.trimStartMs + 150L, target.trimEndMs - 150L)
        val first = target.copy(trimEndMs = splitSourceMs, fadeOutMs = 0L)
        val second = target.copy(
            id = newStudioId("aud"),
            trimStartMs = splitSourceMs,
            timelineStartMs = playhead,
            fadeInMs = 0L,
        )
        mutateProject(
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
        return first to second
    }

    fun duplicateAudioClip(audioId: String, actor: CollabActor = CollabActor.HUMAN): AudioClip? {
        val src = state.value.activeProject.audioClips.firstOrNull { it.id == audioId } ?: return null
        val copy = src.copy(id = newStudioId("aud"), timelineStartMs = src.timelineEndMs)
        addAudioClip(copy, actor = actor)
        return copy
    }

    fun trimAudioClip(
        audioId: String,
        newTimelineStartMs: Long,
        newTrimStartMs: Long,
        newTrimEndMs: Long,
        recordUndo: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ) {
        updateAudioClip(audioId, actor, "调整音频区间", recordUndo = recordUndo) { a ->
            val maxDur = a.sourceDurationMs.coerceAtLeast(300L)
            val safeTrimStart = newTrimStartMs.coerceIn(0L, maxDur - 200L)
            val safeTrimEnd = newTrimEndMs.coerceIn(safeTrimStart + 200L, maxDur)
            a.copy(
                timelineStartMs = newTimelineStartMs.coerceAtLeast(0L),
                trimStartMs = safeTrimStart,
                trimEndMs = safeTrimEnd,
            )
        }
    }

    fun deleteAudioClip(audioId: String, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(actor, "删除音频片段", selection = TimelineSelection()) { project ->
            project.copy(audioClips = project.audioClips.filterNot { it.id == audioId })
        }
    }

    // ---- Text & Subtitle Mutations ----

    fun addTextOverlay(item: TextOverlayItem, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(
            actor = actor,
            summary = "添加${if (item.isSubtitle) "字幕" else "文字"}「${item.text.take(18)}」",
            selection = TimelineSelection(SelectionKind.TEXT_OVERLAY, item.id),
        ) { project ->
            project.copy(textOverlays = (project.textOverlays + item).sortedBy { it.timelineStartMs })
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
        addTextOverlay(copy, actor = actor)
        return copy
    }

    fun trimTextOverlay(
        textId: String,
        newStartMs: Long,
        newEndMs: Long,
        recordUndo: Boolean = true,
        actor: CollabActor = CollabActor.HUMAN,
    ) {
        updateTextOverlay(textId, actor, "调整文字时间区间", recordUndo = recordUndo) { t ->
            val s = newStartMs.coerceAtLeast(0L)
            val e = newEndMs.coerceAtLeast(s + 250L)
            t.copy(timelineStartMs = s, timelineEndMs = e)
        }
    }

    fun updateTextOverlay(
        textId: String,
        actor: CollabActor = CollabActor.HUMAN,
        summary: String = "更新文字/字幕",
        recordUndo: Boolean = true,
        transform: (TextOverlayItem) -> TextOverlayItem,
    ) {
        mutateProject(actor, summary, recordUndo = recordUndo) { project ->
            project.copy(
                textOverlays = project.textOverlays
                    .map { if (it.id == textId) transform(it) else it }
                    .sortedBy { it.timelineStartMs },
            )
        }
    }

    fun deleteTextOverlay(textId: String, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(actor, "删除文字/字幕", selection = TimelineSelection()) { project ->
            project.copy(textOverlays = project.textOverlays.filterNot { it.id == textId })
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

    // ---- Canvas & Markers ----

    fun updateCanvas(
        aspect: CanvasAspectRatio? = null,
        backgroundColor: Long? = null,
        blurBackground: Boolean? = null,
        fps: Int? = null,
        resolution: ExportResolution? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ) {
        mutateProject(actor, "更新画布与输出规格") { project ->
            project.copy(
                canvasAspect = aspect ?: project.canvasAspect,
                canvasBackgroundColor = backgroundColor ?: project.canvasBackgroundColor,
                canvasBlurBackground = blurBackground ?: project.canvasBlurBackground,
                fps = fps?.coerceIn(24, 60) ?: project.fps,
                resolution = resolution ?: project.resolution,
            )
        }
        mutableState.update { current ->
            current.copy(
                exportSettings = current.exportSettings.copy(
                    resolution = resolution ?: current.exportSettings.resolution,
                    fps = fps?.coerceIn(24, 60) ?: current.exportSettings.fps,
                ),
            )
        }
    }

    fun addMarker(positionMs: Long, label: String, kind: String = "manual", actor: CollabActor = CollabActor.HUMAN) {
        val marker = TimelineMarker(positionMs = positionMs.coerceAtLeast(0L), label = label.trim().ifBlank { "标记" }, kind = kind)
        mutateProject(actor, "添加时间轴标记「${marker.label}」") { project ->
            project.copy(markers = (project.markers + marker).sortedBy { it.positionMs })
        }
    }

    fun clearMarkers(kind: String? = null, actor: CollabActor = CollabActor.HUMAN) {
        mutateProject(actor, "清理时间轴标记") { project ->
            val remaining = if (kind == null) emptyList() else project.markers.filterNot { it.kind == kind }
            project.copy(markers = remaining)
        }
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

    /** Called by the 60fps playback clock without bumping [MediaStudioState.seekGeneration]. */
    fun syncPlayheadFromPlayback(ms: Long) {
        val maxMs = state.value.activeProject.totalDurationMs.coerceAtLeast(0L)
        val clamped = ms.coerceIn(0L, maxMs)
        mutableState.update { it.copy(playheadMs = clamped) }
    }

    fun stepPlayhead(deltaMs: Long) {
        seekTo(state.value.playheadMs + deltaMs)
    }

    fun stepFrames(deltaFrames: Int) {
        val fps = state.value.activeProject.fps.coerceIn(15, 60)
        val frameMs = (1000.0 / fps).toLong().coerceAtLeast(16L)
        if (state.value.isPlaying) setPlaying(false)
        seekTo(state.value.playheadMs + deltaFrames * frameMs)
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
            points.firstOrNull { it > cur + 40L } ?: project.totalDurationMs
        } else {
            points.lastOrNull { it < cur - 40L } ?: 0L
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
        mutableState.update { it.copy(timelineZoomDpPerSec = dpPerSec.coerceIn(16f, 220f)) }
    }

    fun fitTimelineZoom(viewportWidthDp: Float) {
        val durSec = (state.value.activeProject.totalDurationMs / 1000f).coerceAtLeast(4f)
        val target = ((viewportWidthDp * 0.72f) / durSec).coerceIn(16f, 160f)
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

    /** Captures a pre-drag baseline so an entire slider/trim/drag gesture records exactly one Undo step. */
    fun beginGestureEdit() {
        synchronized(historyLock) {
            if (pendingGestureBaseline == null) {
                pendingGestureBaseline = state.value.activeProject
            }
        }
    }

    /** Commits a completed interactive gesture into the Undo stack and flushes persistence asynchronously. */
    fun commitGestureEdit(summary: String, actor: CollabActor = CollabActor.HUMAN) {
        val currentProject = state.value.activeProject
        val baseline = synchronized(historyLock) {
            val base = pendingGestureBaseline
            pendingGestureBaseline = null
            if (base != null && base != currentProject) {
                undoStack.addLast(base)
                if (undoStack.size > maxHistory) undoStack.removeFirst()
                redoStack.clear()
                base
            } else null
        }
        if (baseline != null) {
            schedulePersist(currentProject, immediate = true)
            mutableState.update { current ->
                val (uSize, rSize) = synchronized(historyLock) { undoStack.size to redoStack.size }
                current.copy(
                    projects = upsertProjectSummary(current.projects, currentProject.toSummary()),
                    canUndo = uSize > 0,
                    canRedo = rSize > 0,
                    undoCount = uSize,
                    redoCount = rSize,
                    collabEvents = appendEvent(current.collabEvents, actor, summary),
                )
            }
        }
    }

    fun clearBanner() {
        mutableState.update { it.copy(bannerMessage = null) }
    }

    fun setBanner(message: String) {
        mutableState.update { it.copy(bannerMessage = message) }
    }

    fun undo(actor: CollabActor = CollabActor.HUMAN): Boolean {
        val previous = synchronized(historyLock) {
            pendingGestureBaseline = null
            if (undoStack.isEmpty()) return false
            val current = state.value.activeProject
            redoStack.addLast(current)
            if (redoStack.size > maxHistory) redoStack.removeFirst()
            undoStack.removeLast()
        }
        persistence.saveProject(previous)
        mutableState.update { current ->
            val (uSize, rSize) = synchronized(historyLock) { undoStack.size to redoStack.size }
            current.copy(
                activeProject = previous,
                projects = upsertProjectSummary(current.projects, previous.toSummary()),
                playheadMs = current.playheadMs.coerceAtMost(previous.totalDurationMs),
                seekGeneration = current.seekGeneration + 1L,
                canUndo = uSize > 0,
                canRedo = rSize > 0,
                undoCount = uSize,
                redoCount = rSize,
                collabEvents = appendEvent(current.collabEvents, actor, "撤销上一步操作"),
            )
        }
        return true
    }

    fun redo(actor: CollabActor = CollabActor.HUMAN): Boolean {
        val next = synchronized(historyLock) {
            pendingGestureBaseline = null
            if (redoStack.isEmpty()) return false
            val current = state.value.activeProject
            undoStack.addLast(current)
            if (undoStack.size > maxHistory) undoStack.removeFirst()
            redoStack.removeLast()
        }
        persistence.saveProject(next)
        mutableState.update { current ->
            val (uSize, rSize) = synchronized(historyLock) { undoStack.size to redoStack.size }
            current.copy(
                activeProject = next,
                projects = upsertProjectSummary(current.projects, next.toSummary()),
                playheadMs = current.playheadMs.coerceAtMost(next.totalDurationMs),
                seekGeneration = current.seekGeneration + 1L,
                canUndo = uSize > 0,
                canRedo = rSize > 0,
                undoCount = uSize,
                redoCount = rSize,
                collabEvents = appendEvent(current.collabEvents, actor, "重做操作"),
            )
        }
        return true
    }

    // ---- Smart AI / FFmpeg Analysis Tasks ----

    fun runSmartRemoveSilences(clipId: String? = null, actor: CollabActor = CollabActor.HUMAN) {
        val ctx = appContext ?: return
        val project = state.value.activeProject
        val targetClip = (clipId?.let { id -> project.videoClips.firstOrNull { it.id == id } }
            ?: project.resolveVideoAt(state.value.playheadMs)?.span?.clip
            ?: project.videoClips.firstOrNull()) ?: run {
            setBanner("请先添加视频片段再进行静音检测")
            return
        }
        if (state.value.smartTask.busy) return
        smartJob = scope.launch {
            mutableState.update { it.copy(smartTask = SmartTaskState(busy = true, label = "正在分析静音与气口...")) }
            try {
                val silences = MediaSmartAnalyzer.detectSilences(ctx, targetClip.sourcePath)
                val keptSpans = MediaSmartAnalyzer.computeNonSilentSpans(targetClip.trimStartMs, targetClip.trimEndMs, silences)
                if (silences.isEmpty() || keptSpans.size <= 1) {
                    mutableState.update {
                        it.copy(smartTask = SmartTaskState(lastMessage = "未检测到明显静音气口，无需裁剪"))
                    }
                    return@launch
                }
                val newClips = keptSpans.mapIndexed { idx, (s, e) ->
                    targetClip.copy(
                        id = if (idx == 0) targetClip.id else newStudioId("clip"),
                        trimStartMs = s,
                        trimEndMs = e,
                    )
                }
                mutateProject(actor, "智能去气口：剪除 ${silences.size} 处静音，保留 ${newClips.size} 段精华") { p ->
                    val idx = p.videoClips.indexOfFirst { it.id == targetClip.id }
                    if (idx < 0) p else {
                        val list = p.videoClips.toMutableList()
                        list.removeAt(idx)
                        list.addAll(idx, newClips)
                        p.copy(videoClips = list)
                    }
                }
                mutableState.update {
                    it.copy(smartTask = SmartTaskState(lastMessage = "已完成智能去气口：裁剪 ${silences.size} 处停顿"))
                }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(smartTask = SmartTaskState(error = "静音检测失败：${error.message}")) }
            }
        }
    }

    fun runSmartSceneDetect(autoSplit: Boolean = false, actor: CollabActor = CollabActor.HUMAN) {
        val ctx = appContext ?: return
        val project = state.value.activeProject
        val targetSpan = project.resolveVideoAt(state.value.playheadMs)?.span
            ?: project.mainTrackSpans().firstOrNull()
            ?: run {
                setBanner("请先添加视频片段再检测场景切点")
                return
            }
        if (state.value.smartTask.busy) return
        smartJob = scope.launch {
            mutableState.update { it.copy(smartTask = SmartTaskState(busy = true, label = "正在识别镜头切换点...")) }
            try {
                val cuts = MediaSmartAnalyzer.detectSceneCuts(ctx, targetSpan.clip.sourcePath)
                    .filter { it > targetSpan.clip.trimStartMs + 300L && it < targetSpan.clip.trimEndMs - 300L }
                if (cuts.isEmpty()) {
                    mutableState.update { it.copy(smartTask = SmartTaskState(lastMessage = "未检测到明显镜头切换")) }
                    return@launch
                }
                if (autoSplit) {
                    val boundaries = listOf(targetSpan.clip.trimStartMs) + cuts + listOf(targetSpan.clip.trimEndMs)
                    val segments = boundaries.zipWithNext().filter { (a, b) -> b - a >= 250L }.mapIndexed { idx, (a, b) ->
                        targetSpan.clip.copy(
                            id = if (idx == 0) targetSpan.clip.id else newStudioId("clip"),
                            trimStartMs = a,
                            trimEndMs = b,
                        )
                    }
                    mutateProject(actor, "AI 镜头识别：自动切分为 ${segments.size} 个分镜") { p ->
                        val idx = p.videoClips.indexOfFirst { it.id == targetSpan.clip.id }
                        if (idx < 0) p else {
                            val list = p.videoClips.toMutableList()
                            list.removeAt(idx)
                            list.addAll(idx, segments)
                            p.copy(videoClips = list)
                        }
                    }
                } else {
                    val markers = cuts.mapIndexed { idx, srcTs ->
                        val timelineTs = targetSpan.startMs + ((srcTs - targetSpan.clip.trimStartMs) / targetSpan.clip.safeSpeed).toLong()
                        TimelineMarker(positionMs = timelineTs, label = "镜头 ${idx + 1}", kind = "scene")
                    }
                    mutateProject(actor, "标记 ${markers.size} 个场景切换点") { p ->
                        p.copy(markers = (p.markers.filterNot { it.kind == "scene" } + markers).sortedBy { it.positionMs })
                    }
                }
                mutableState.update {
                    it.copy(smartTask = SmartTaskState(lastMessage = "已识别 ${cuts.size} 个镜头切点"))
                }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(smartTask = SmartTaskState(error = "场景识别失败：${error.message}")) }
            }
        }
    }

    fun runSmartBeatDetect(actor: CollabActor = CollabActor.HUMAN) {
        val ctx = appContext ?: return
        val project = state.value.activeProject
        val audioSource = project.audioClips.firstOrNull()?.let { it.sourcePath to it.timelineDurationMs to it.timelineStartMs }
            ?: project.videoClips.firstOrNull { it.hasAudio }?.let { it.sourcePath to it.timelineDurationMs to 0L }
            ?: run {
                setBanner("请先添加带声音的视频或背景音乐再检测节拍")
                return
            }
        if (state.value.smartTask.busy) return
        smartJob = scope.launch {
            mutableState.update { it.copy(smartTask = SmartTaskState(busy = true, label = "正在提取音频节拍卡点...")) }
            try {
                val (pathAndDur, baseStart) = audioSource
                val (path, durMs) = pathAndDur
                val beats = MediaSmartAnalyzer.detectBeats(ctx, path, durMs)
                if (beats.isEmpty()) {
                    mutableState.update { it.copy(smartTask = SmartTaskState(lastMessage = "未检测到明显鼓点节拍")) }
                    return@launch
                }
                val markers = beats.mapIndexed { idx, offset ->
                    TimelineMarker(positionMs = baseStart + offset, label = "节拍 ${idx + 1}", kind = "beat")
                }
                mutateProject(actor, "生成 ${markers.size} 个节拍卡点标记") { p ->
                    p.copy(markers = (p.markers.filterNot { it.kind == "beat" } + markers).sortedBy { it.positionMs })
                }
                mutableState.update { it.copy(smartTask = SmartTaskState(lastMessage = "已自动标记 ${markers.size} 个卡点节拍")) }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(smartTask = SmartTaskState(error = "节拍检测失败：${error.message}")) }
            }
        }
    }

    fun runAutoSubtitles(language: String = "zh", actor: CollabActor = CollabActor.AI) {
        val ctx = appContext ?: return
        val project = state.value.activeProject
        val source = project.videoClips.firstOrNull { it.hasAudio }?.let { Triple(it.sourcePath, it.timelineDurationMs, 0L) }
            ?: project.audioClips.firstOrNull()?.let { Triple(it.sourcePath, it.timelineDurationMs, it.timelineStartMs) }
            ?: run {
                setBanner("请先添加包含人声的视频或音频素材")
                return
            }
        if (state.value.smartTask.busy) return
        smartJob = scope.launch {
            mutableState.update { it.copy(smartTask = SmartTaskState(busy = true, label = "正在调用 Kiyori 语音识别生成字幕...", progress = 0.05f)) }
            try {
                val (path, durMs, offsetMs) = source
                val generated = MediaSmartAnalyzer.transcribeToSubtitles(ctx, path, durMs, language) { progress ->
                    mutableState.update {
                        it.copy(smartTask = it.smartTask.copy(progress = progress, label = "智能识别字幕 ${(progress * 100).toInt()}%"))
                    }
                }.map { item ->
                    item.copy(
                        timelineStartMs = item.timelineStartMs + offsetMs,
                        timelineEndMs = item.timelineEndMs + offsetMs,
                    )
                }
                mutateProject(actor, "AI 语音识别生成 ${generated.size} 条时间轴字幕") { p ->
                    val nonSub = p.textOverlays.filterNot { it.isSubtitle }
                    p.copy(textOverlays = (nonSub + generated).sortedBy { it.timelineStartMs })
                }
                mutableState.update {
                    it.copy(smartTask = SmartTaskState(lastMessage = "已自动生成 ${generated.size} 条时间轴字幕"))
                }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update { it.copy(smartTask = SmartTaskState(error = "自动字幕识别失败：${error.message}")) }
            }
        }
    }

    fun runAiCopilotInstruction(instruction: String) {
        val ctx = appContext ?: return
        val clean = instruction.trim()
        if (clean.isBlank() || state.value.smartTask.busy) return
        smartJob = scope.launch {
            mutableState.update {
                it.copy(smartTask = SmartTaskState(busy = true, label = "AI 剪辑助手正在规划并执行编辑指令..."))
            }
            try {
                val summary = MediaAiCopilotEngine.executeInstruction(ctx, this@MediaStudioWorkspace, clean)
                mutableState.update {
                    it.copy(smartTask = SmartTaskState(lastMessage = summary))
                }
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(smartTask = SmartTaskState()) }
                throw cancelled
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(smartTask = SmartTaskState(error = "AI 协同执行失败：${error.message}"))
                }
            }
        }
    }

    fun cancelSmartTask() {
        smartJob?.cancel()
        smartJob = null
        mutableState.update { it.copy(smartTask = SmartTaskState()) }
    }

    fun clearSmartTaskNotice() {
        mutableState.update { it.copy(smartTask = SmartTaskState()) }
    }

    fun captureCurrentFrameCover() {
        val ctx = appContext ?: return
        val active = state.value.activeProject.resolveVideoAt(state.value.playheadMs) ?: run {
            setBanner("当前时间点没有可截帧的视频画面")
            return
        }
        scope.launch {
            try {
                val outDir = KiyoriPaths.mediaStudioExportsDir()
                val outFile = File(outDir, "Cover_${System.currentTimeMillis()}.png")
                MediaSmartAnalyzer.extractFrameToPng(ctx, active.span.clip.sourcePath, active.sourcePositionMs, outFile)
                setBanner("封面帧已保存：${outFile.absolutePath}")
            } catch (error: Exception) {
                setBanner("保存封面帧失败：${error.message}")
            }
        }
    }

    // ---- Export Lifecycle ----

    fun updateExportSettings(transform: (ExportSettings) -> ExportSettings) {
        mutableState.update { it.copy(exportSettings = transform(it.exportSettings)) }
    }

    fun startExport(
        overrideSettings: ExportSettings? = null,
        explicitOutputPath: String? = null,
        actor: CollabActor = CollabActor.HUMAN,
    ) {
        val ctx = appContext ?: return
        if (state.value.exportState.active) return
        val projectSnapshot = state.value.activeProject
        val settingsSnapshot = overrideSettings ?: state.value.exportSettings
        mutableState.update {
            it.copy(
                isPlaying = false,
                exportSettings = settingsSnapshot,
                exportState = ExportProgressState(phase = ExportPhase.PREPARING, progress = 0.02f, statusText = "准备导出..."),
            )
        }
        exportJob = scope.launch {
            try {
                val result = MediaExportEngine.exportProject(
                    context = ctx,
                    project = projectSnapshot,
                    settings = settingsSnapshot,
                    explicitOutputPath = explicitOutputPath,
                ) { progress ->
                    mutableState.update { it.copy(exportState = progress) }
                }
                mutableState.update { current ->
                    current.copy(
                        collabEvents = appendEvent(
                            current.collabEvents,
                            actor,
                            "导出 ${settingsSnapshot.format.label} 成功 (${result.sizeBytes / 1024} KB)",
                        ),
                    )
                }
            } catch (_: CancellationException) {
                mutableState.update {
                    it.copy(
                        exportState = ExportProgressState(
                            phase = ExportPhase.CANCELLED,
                            statusText = "导出已取消",
                        ),
                    )
                }
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(
                        exportState = ExportProgressState(
                            phase = ExportPhase.FAILED,
                            statusText = "导出失败",
                            errorMessage = error.message ?: error.javaClass.simpleName,
                        ),
                    )
                }
            }
        }
    }

    suspend fun exportBlockingForTool(
        settings: ExportSettings,
        explicitOutputPath: String? = null,
    ): ExportResult {
        val ctx = requireNotNull(appContext) { "缺少 Android Context，无法导出" }
        val projectSnapshot = state.value.activeProject
        mutableState.update {
            it.copy(
                isPlaying = false,
                exportSettings = settings,
                exportState = ExportProgressState(phase = ExportPhase.PREPARING, progress = 0.02f, statusText = "AI 触发渲染导出..."),
            )
        }
        return try {
            val result = MediaExportEngine.exportProject(
                context = ctx,
                project = projectSnapshot,
                settings = settings,
                explicitOutputPath = explicitOutputPath,
            ) { progress ->
                mutableState.update { it.copy(exportState = progress) }
            }
            mutableState.update { current ->
                current.copy(
                    collabEvents = appendEvent(current.collabEvents, CollabActor.AI, "AI 导出 ${settings.format.label} 完成"),
                )
            }
            result
        } catch (error: Exception) {
            mutableState.update {
                it.copy(
                    exportState = ExportProgressState(
                        phase = ExportPhase.FAILED,
                        statusText = "导出失败",
                        errorMessage = error.message,
                    ),
                )
            }
            throw error
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
    }

    fun resetExportState() {
        if (!state.value.exportState.active) {
            mutableState.update { it.copy(exportState = ExportProgressState()) }
        }
    }

    // ---- Internal Atomic Mutation Engine ----

    private fun mutateProject(
        actor: CollabActor,
        summary: String,
        selection: TimelineSelection? = null,
        recordUndo: Boolean = true,
        transform: (MediaProject) -> MediaProject,
    ) {
        val currentProject = state.value.activeProject
        val nextProject = transform(currentProject).copy(updatedAtMs = System.currentTimeMillis())
        if (nextProject == currentProject) return
        if (recordUndo) {
            synchronized(historyLock) {
                pendingGestureBaseline = null
                undoStack.addLast(currentProject)
                if (undoStack.size > maxHistory) undoStack.removeFirst()
                redoStack.clear()
            }
            // Persist discrete committed edits synchronously so unit tests & crash recovery see fresh state
            debouncedSaveJob?.cancel()
            persistence.saveProject(nextProject)
        } else {
            // Transient drag/slider frames: zero main-thread disk I/O! Debounce background IO save.
            schedulePersist(nextProject, immediate = false)
        }
        mutableState.update { current ->
            val (uSize, rSize) = synchronized(historyLock) { undoStack.size to redoStack.size }
            current.copy(
                projects = upsertProjectSummary(current.projects, nextProject.toSummary()),
                activeProject = nextProject,
                selection = selection ?: current.selection,
                playheadMs = current.playheadMs.coerceAtMost(nextProject.totalDurationMs),
                canUndo = uSize > 0,
                canRedo = rSize > 0,
                undoCount = uSize,
                redoCount = rSize,
                collabEvents = if (recordUndo) appendEvent(current.collabEvents, actor, summary) else current.collabEvents,
            )
        }
    }

    private fun schedulePersist(project: MediaProject, immediate: Boolean) {
        debouncedSaveJob?.cancel()
        if (immediate) {
            debouncedSaveJob = scope.launch { persistence.saveProject(project) }
        } else {
            debouncedSaveJob = scope.launch {
                delay(320L)
                persistence.saveProject(project)
            }
        }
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
