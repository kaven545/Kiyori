package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CanvasAspectRatio
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ClipTransition
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.CollabActor
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportFormat
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportResolution
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ExportSettings
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.FilterPreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.KeyframeEasing
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.KeyframeProperty
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.LayerBlendMode
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.LayerMaskShape
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioWorkspace
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MutationOutcome
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SelectionKind
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.SpeedCurvePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.StudioTimebase
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextStylePreset
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TrackId
import java.io.File
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI capability bridge for Kiyori Media Studio (音视频处理工作台).
 * Enforces schema_version=2 symmetry across declarations, strict argument validation, complete
 * state readback, revision tracking, and shared ownership with [MediaStudioWorkspace] (F25).
 */
class StandardMediaStudioTools internal constructor(
    private val workspaceProvider: () -> MediaStudioWorkspace,
) {
    constructor(context: Context) : this({ MediaStudioWorkspace.getInstance(context.applicationContext) })

    private class StudioToolException(val code: String, override val message: String) : Exception(message)

    suspend fun execute(tool: AITool): ToolResult {
        return try {
            val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
            checkArg(raw.length in 2..65_536, "request 必须是有界 JSON 对象")
            val request = try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw StudioToolException("INVALID_ARGUMENT", "request 必须是合法 JSON 对象")
            }
            val action = reqString(request, "action")
            val workspace = workspaceProvider()
            val payload = dispatch(action, request, workspace)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(
                    payload
                        .put("schema_version", 2)
                        .put("action", action)
                        .toString(),
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: StudioToolException) {
            ToolResult(tool.name, false, StringResultData(""), "${err.code}: ${err.message}")
        } catch (err: Exception) {
            ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "STUDIO_OPERATION_FAILED: ${err.message ?: err.javaClass.simpleName}",
            )
        }
    }

    private suspend fun dispatch(
        action: String,
        input: JSONObject,
        workspace: MediaStudioWorkspace,
    ): JSONObject {
        return when (action) {
            "list_projects" -> {
                workspace.refreshProjects()
                val st = workspace.state.value
                JSONObject()
                    .put("active_project_id", st.activeProject.id)
                    .put("active_revision", st.activeProject.revision)
                    .put(
                        "projects",
                        JSONArray(
                            st.projects.map { p ->
                                JSONObject()
                                    .put("id", p.id)
                                    .put("name", p.name)
                                    .put("clip_count", p.clipCount)
                                    .put("duration_ms", p.durationMs)
                                    .put("aspect", p.canvasAspect.label)
                                    .put("revision", p.revision)
                                    .put("missing_assets", p.missingAssetCount)
                                    .put("updated_at_ms", p.updatedAtMs)
                            },
                        ),
                    )
            }

            "get_state" -> serializeState(workspace)

            "create_project" -> {
                val name = input.optString("name").trim().ifBlank { "AI 协同剪辑" }
                val aspect = if (input.has("aspect")) {
                    CanvasAspectRatio.fromWire(input.optString("aspect"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的画幅比例")
                } else CanvasAspectRatio.RATIO_16_9
                val fps = optFiniteInt(input, "fps", 30).coerceIn(24, 60)
                val resolution = if (input.has("resolution")) {
                    ExportResolution.fromWire(input.optString("resolution"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的分辨率规格")
                } else ExportResolution.P1080
                val created = workspace.createProject(
                    name = name,
                    aspectRatio = aspect,
                    fps = fps,
                    resolution = resolution,
                    enterEditor = true,
                    actor = CollabActor.AI,
                )
                JSONObject()
                    .put("project_id", created.id)
                    .put("name", created.name)
                    .put("new_revision", created.revision)
                    .put("changed", true)
            }

            "open_project" -> {
                val id = reqString(input, "project_id")
                val loaded = workspace.openProject(id, enterEditor = true)
                    ?: throw StudioToolException("NOT_FOUND", "找不到工程：$id")
                JSONObject()
                    .put("project_id", loaded.id)
                    .put("name", loaded.name)
                    .put("new_revision", loaded.revision)
            }

            "add_clip" -> {
                val path = reqPath(input, "path")
                val track = input.optString("track", "main").trim().lowercase()
                checkArg(track in setOf("main", "overlay", "pip"), "track 仅支持 main 或 overlay")
                val displayName = input.optString("name").takeIf { it.isNotBlank() }
                if (track == "overlay" || track == "pip") {
                    val startMs = optFiniteLong(input, "timeline_start_ms", workspace.state.value.playheadMs)
                    val overlay = workspace.importLocalFileToOverlayTrack(
                        path = path,
                        timelineStartMs = startMs,
                        displayNameOverride = displayName,
                        actor = CollabActor.AI,
                    )
                    JSONObject()
                        .put("overlay_id", overlay.id)
                        .put("duration_ms", overlay.timelineDurationMs)
                        .put("new_revision", workspace.state.value.activeProject.revision)
                        .put("changed", true)
                } else {
                    val clip = workspace.importLocalFileToMainTrack(
                        path = path,
                        displayNameOverride = displayName,
                        actor = CollabActor.AI,
                    )
                    JSONObject()
                        .put("clip_id", clip.id)
                        .put("name", clip.displayName)
                        .put("media_type", clip.mediaType.name)
                        .put("duration_ms", clip.timelineDurationMs)
                        .put("width", clip.width)
                        .put("height", clip.height)
                        .put("new_revision", workspace.state.value.activeProject.revision)
                        .put("changed", true)
                }
            }

            "edit_clip" -> {
                val clipId = reqString(input, "clip_id")
                val existing = workspace.state.value.activeProject.videoClips.firstOrNull { it.id == clipId }
                    ?: throw StudioToolException("NOT_FOUND", "找不到视频片段：$clipId")
                val minDur = StudioTimebase.minClipDurationMs(workspace.state.value.activeProject.fps)

                // Pre-validate enums & finite numeric fields BEFORE entering workspace mutation
                val filterPreset = if (input.has("filter_preset")) {
                    FilterPreset.fromWire(input.optString("filter_preset"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的滤镜预设")
                } else null
                val transOut = if (input.has("transition_out")) {
                    ClipTransition.fromWire(input.optString("transition_out"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的转场类型")
                } else null
                val speedCurve = if (input.has("speed_curve")) {
                    SpeedCurvePreset.fromWire(input.optString("speed_curve"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的曲线变速预设")
                } else null

                val outcome = workspace.updateVideoClip(clipId, actor = CollabActor.AI, summary = "AI 编辑片段「${existing.displayName}」") { clip ->
                    var updated = clip
                    if (input.has("trim_start_ms") || input.has("trim_end_ms")) {
                        val maxDur = clip.maxEditableSourceDurationMs.coerceAtLeast(minDur)
                        val s = optFiniteLong(input, "trim_start_ms", clip.trimStartMs).coerceIn(0L, (maxDur - minDur).coerceAtLeast(0L))
                        val e = optFiniteLong(input, "trim_end_ms", clip.trimEndMs).coerceIn(s + minDur, maxDur)
                        updated = updated.copy(
                            sourceDurationMs = if (clip.mediaType == com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaAssetType.IMAGE) maxOf(clip.sourceDurationMs, e) else clip.sourceDurationMs,
                            trimStartMs = s,
                            trimEndMs = e,
                        )
                    }
                    if (input.has("speed")) updated = updated.copy(speed = optFiniteFloat(input, "speed", clip.speed).coerceIn(0.25f, 4f))
                    if (speedCurve != null) updated = updated.copy(speedCurvePreset = speedCurve, speedCurvePoints = speedCurve.defaultPoints())
                    if (input.has("reverse")) updated = updated.copy(reverse = input.optBoolean("reverse"))
                    if (input.has("volume")) updated = updated.copy(volume = optFiniteFloat(input, "volume", clip.volume).coerceIn(0f, 2f))
                    if (input.has("muted")) updated = updated.copy(muted = input.optBoolean("muted"))
                    if (input.has("opacity")) updated = updated.copy(opacity = optFiniteFloat(input, "opacity", clip.opacity).coerceIn(0.05f, 1f))
                    if (input.has("fade_in_ms")) updated = updated.copy(fadeInMs = optFiniteLong(input, "fade_in_ms", clip.fadeInMs).coerceIn(0L, 5_000L))
                    if (input.has("fade_out_ms")) updated = updated.copy(fadeOutMs = optFiniteLong(input, "fade_out_ms", clip.fadeOutMs).coerceIn(0L, 5_000L))
                    if (input.has("video_fade_in_ms")) updated = updated.copy(videoFadeInMs = optFiniteLong(input, "video_fade_in_ms", clip.videoFadeInMs).coerceIn(0L, 5_000L))
                    if (input.has("video_fade_out_ms")) updated = updated.copy(videoFadeOutMs = optFiniteLong(input, "video_fade_out_ms", clip.videoFadeOutMs).coerceIn(0L, 5_000L))
                    if (filterPreset != null) updated = updated.copy(filterPreset = filterPreset)
                    if (input.has("filter_intensity")) updated = updated.copy(filterIntensity = optFiniteFloat(input, "filter_intensity", clip.filterIntensity).coerceIn(0f, 1f))

                    val g = updated.colorGrade
                    updated = updated.copy(
                        colorGrade = g.copy(
                            brightness = if (input.has("brightness")) optFiniteFloat(input, "brightness", g.brightness) else g.brightness,
                            contrast = if (input.has("contrast")) optFiniteFloat(input, "contrast", g.contrast) else g.contrast,
                            saturation = if (input.has("saturation")) optFiniteFloat(input, "saturation", g.saturation) else g.saturation,
                            exposure = if (input.has("exposure")) optFiniteFloat(input, "exposure", g.exposure) else g.exposure,
                            temperature = if (input.has("temperature")) optFiniteFloat(input, "temperature", g.temperature) else g.temperature,
                            vignette = if (input.has("vignette")) optFiniteFloat(input, "vignette", g.vignette) else g.vignette,
                            sharpen = if (input.has("sharpen")) optFiniteFloat(input, "sharpen", g.sharpen) else g.sharpen,
                            blur = if (input.has("blur")) optFiniteFloat(input, "blur", g.blur) else g.blur,
                        ).clamped(),
                    )
                    val tr = updated.transform
                    updated = updated.copy(
                        transform = tr.copy(
                            rotationDegrees = if (input.has("rotation")) optFiniteInt(input, "rotation", tr.rotationDegrees) else tr.rotationDegrees,
                            flipHorizontal = if (input.has("flip_h")) input.optBoolean("flip_h") else tr.flipHorizontal,
                            flipVertical = if (input.has("flip_v")) input.optBoolean("flip_v") else tr.flipVertical,
                            scale = if (input.has("scale")) optFiniteFloat(input, "scale", tr.scale) else tr.scale,
                            offsetX = if (input.has("offset_x")) optFiniteFloat(input, "offset_x", tr.offsetX) else tr.offsetX,
                            offsetY = if (input.has("offset_y")) optFiniteFloat(input, "offset_y", tr.offsetY) else tr.offsetY,
                        ).normalized(),
                    )
                    if (transOut != null) {
                        updated = updated.copy(transitionOut = transOut)
                    }
                    // Allow editing transition_duration_ms independently of transition_out (fixes F25!)
                    if (input.has("transition_duration_ms")) {
                        updated = updated.copy(
                            transitionDurationMs = optFiniteLong(input, "transition_duration_ms", updated.transitionDurationMs).coerceIn(100L, 2_000L),
                        )
                    }
                    updated
                }
                withRevision(
                    JSONObject()
                        .put("clip_id", clipId)
                        .put("total_duration_ms", workspace.state.value.activeProject.totalDurationMs),
                    outcome,
                    listOf(clipId),
                )
            }

            "split_clip" -> {
                val clipId = reqString(input, "clip_id")
                val atSourceMs = optFiniteLong(input, "at_source_ms", -1L)
                checkArg(atSourceMs > 0L, "at_source_ms 必须大于 0")
                val baseRev = workspace.state.value.activeProject.revision
                val pair = workspace.splitVideoClipAtSourcePosition(clipId, atSourceMs, actor = CollabActor.AI)
                    ?: throw StudioToolException("INVALID_ARGUMENT", "无法在指定位置分割片段（请确认 clip_id 与分割点在片段有效范围内）")
                JSONObject()
                    .put("first_clip_id", pair.first.id)
                    .put("second_clip_id", pair.second.id)
                    .put("base_revision", baseRev)
                    .put("new_revision", workspace.state.value.activeProject.revision)
                    .put("changed", true)
            }

            "duplicate_clip" -> {
                val clipId = reqString(input, "clip_id")
                val copy = workspace.duplicateVideoClip(clipId, actor = CollabActor.AI)
                    ?: throw StudioToolException("NOT_FOUND", "找不到片段：$clipId")
                JSONObject()
                    .put("new_clip_id", copy.id)
                    .put("new_revision", workspace.state.value.activeProject.revision)
                    .put("changed", true)
            }

            "reorder_clip" -> {
                val fromIdx = optFiniteInt(input, "from_index", -1)
                val toIdx = optFiniteInt(input, "to_index", -1)
                val count = workspace.state.value.activeProject.videoClips.size
                checkArg(fromIdx in 0 until count && toIdx in 0 until count, "from_index/to_index 超出片段范围 0..${count - 1}")
                val outcome = workspace.reorderVideoClip(fromIdx, toIdx, actor = CollabActor.AI)
                withRevision(JSONObject().put("clip_count", count), outcome)
            }

            "delete_clip" -> {
                val clipId = reqString(input, "clip_id")
                if (workspace.state.value.activeProject.videoClips.none { it.id == clipId }) {
                    throw StudioToolException("NOT_FOUND", "找不到视频片段：$clipId")
                }
                val outcome = workspace.deleteVideoClip(clipId, actor = CollabActor.AI)
                withRevision(JSONObject().put("deleted_clip_id", clipId), outcome, listOf(clipId))
            }

            "separate_audio" -> {
                val clipId = reqString(input, "clip_id")
                val audio = workspace.separateAudioFromClip(clipId, actor = CollabActor.AI)
                    ?: throw StudioToolException("INVALID_ARGUMENT", "无法从该片段分离音轨（无音轨或已分离）")
                JSONObject()
                    .put("audio_id", audio.id)
                    .put("name", audio.displayName)
                    .put("link_group_id", audio.linkGroupId)
                    .put("new_revision", workspace.state.value.activeProject.revision)
                    .put("changed", true)
            }

            "edit_overlay" -> {
                val overlayId = reqString(input, "overlay_id")
                if (workspace.state.value.activeProject.overlayClips.none { it.id == overlayId }) {
                    throw StudioToolException("NOT_FOUND", "找不到画中画：$overlayId")
                }
                val maskShape = if (input.has("mask_shape")) {
                    LayerMaskShape.fromWire(input.optString("mask_shape"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的蒙版形状")
                } else null
                val blendMode = if (input.has("blend_mode")) {
                    LayerBlendMode.fromWire(input.optString("blend_mode"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的混合模式")
                } else null
                val outcome = workspace.updateOverlayClip(overlayId, actor = CollabActor.AI, summary = "AI 调整画中画属性") { o ->
                    o.copy(
                        timelineStartMs = if (input.has("timeline_start_ms")) optFiniteLong(input, "timeline_start_ms", o.timelineStartMs).coerceAtLeast(0L) else o.timelineStartMs,
                        normalizedX = if (input.has("x")) optFiniteFloat(input, "x", o.normalizedX).coerceIn(0.05f, 0.95f) else o.normalizedX,
                        normalizedY = if (input.has("y")) optFiniteFloat(input, "y", o.normalizedY).coerceIn(0.05f, 0.95f) else o.normalizedY,
                        widthFraction = if (input.has("width_fraction")) optFiniteFloat(input, "width_fraction", o.widthFraction).coerceIn(0.1f, 1f) else o.widthFraction,
                        opacity = if (input.has("opacity")) optFiniteFloat(input, "opacity", o.opacity).coerceIn(0.05f, 1f) else o.opacity,
                        rotationDegrees = if (input.has("rotation")) optFiniteFloat(input, "rotation", o.rotationDegrees).coerceIn(-180f, 180f) else o.rotationDegrees,
                        cornerRadiusFraction = if (input.has("corner_radius")) optFiniteFloat(input, "corner_radius", o.cornerRadiusFraction).coerceIn(0f, 0.5f) else o.cornerRadiusFraction,
                        maskShape = maskShape ?: o.maskShape,
                        maskFeather = if (input.has("mask_feather")) optFiniteFloat(input, "mask_feather", o.maskFeather).coerceIn(0f, 1f) else o.maskFeather,
                        maskInvert = if (input.has("mask_invert")) input.optBoolean("mask_invert") else o.maskInvert,
                        blendMode = blendMode ?: o.blendMode,
                        muted = if (input.has("muted")) input.optBoolean("muted") else o.muted,
                        volume = if (input.has("volume")) optFiniteFloat(input, "volume", o.volume).coerceIn(0f, 2f) else o.volume,
                    )
                }
                withRevision(JSONObject().put("overlay_id", overlayId), outcome, listOf(overlayId))
            }

            "delete_overlay" -> {
                val overlayId = reqString(input, "overlay_id")
                if (workspace.state.value.activeProject.overlayClips.none { it.id == overlayId }) {
                    throw StudioToolException("NOT_FOUND", "找不到画中画：$overlayId")
                }
                val outcome = workspace.deleteOverlayClip(overlayId, actor = CollabActor.AI)
                withRevision(JSONObject().put("deleted_overlay_id", overlayId), outcome, listOf(overlayId))
            }

            "add_audio" -> {
                val path = reqPath(input, "path")
                val trackIdx = optFiniteInt(input, "track_index", 0).coerceIn(0, 1)
                val startMs = optFiniteLong(input, "timeline_start_ms", 0L).coerceAtLeast(0L)
                val audio = workspace.importLocalFileToAudioTrack(
                    path = path,
                    trackIndex = trackIdx,
                    timelineStartMs = startMs,
                    displayNameOverride = input.optString("name").takeIf { it.isNotBlank() },
                    actor = CollabActor.AI,
                )
                if (input.has("volume") || input.has("fade_in_ms") || input.has("fade_out_ms") ||
                    input.has("voice_enhance") || input.has("loudness_normalize") || input.has("ducking_enabled") || input.has("pan")
                ) {
                    workspace.updateAudioClip(audio.id, actor = CollabActor.AI, recordUndo = false) { a ->
                        a.copy(
                            volume = if (input.has("volume")) optFiniteFloat(input, "volume", a.volume).coerceIn(0f, 2f) else a.volume,
                            fadeInMs = optFiniteLong(input, "fade_in_ms", a.fadeInMs).coerceIn(0L, 5_000L),
                            fadeOutMs = optFiniteLong(input, "fade_out_ms", a.fadeOutMs).coerceIn(0L, 5_000L),
                            voiceEnhance = input.optBoolean("voice_enhance", a.voiceEnhance),
                            loudnessNormalize = input.optBoolean("loudness_normalize", a.loudnessNormalize),
                            duckingEnabled = input.optBoolean("ducking_enabled", a.duckingEnabled),
                            pan = if (input.has("pan")) optFiniteFloat(input, "pan", a.pan).coerceIn(-1f, 1f) else a.pan,
                        )
                    }
                }
                JSONObject()
                    .put("audio_id", audio.id)
                    .put("duration_ms", audio.timelineDurationMs)
                    .put("new_revision", workspace.state.value.activeProject.revision)
                    .put("changed", true)
            }

            "edit_audio" -> {
                val audioId = reqString(input, "audio_id")
                if (workspace.state.value.activeProject.audioClips.none { it.id == audioId }) {
                    throw StudioToolException("NOT_FOUND", "找不到音频片段：$audioId")
                }
                val outcome = workspace.updateAudioClip(audioId, actor = CollabActor.AI, summary = "AI 调整音频轨道") { a ->
                    val maxDur = a.sourceDurationMs.coerceAtLeast(150L)
                    val nextTrimStart = if (input.has("trim_start_ms")) optFiniteLong(input, "trim_start_ms", a.trimStartMs).coerceIn(0L, (maxDur - 100L).coerceAtLeast(0L)) else a.trimStartMs
                    val nextTrimEnd = if (input.has("trim_end_ms")) optFiniteLong(input, "trim_end_ms", a.trimEndMs).coerceIn(nextTrimStart + 100L, maxDur) else a.trimEndMs
                    a.copy(
                        timelineStartMs = if (input.has("timeline_start_ms")) optFiniteLong(input, "timeline_start_ms", a.timelineStartMs).coerceAtLeast(0L) else a.timelineStartMs,
                        trimStartMs = nextTrimStart,
                        trimEndMs = nextTrimEnd,
                        volume = if (input.has("volume")) optFiniteFloat(input, "volume", a.volume).coerceIn(0f, 2f) else a.volume,
                        muted = if (input.has("muted")) input.optBoolean("muted") else a.muted,
                        speed = if (input.has("speed")) optFiniteFloat(input, "speed", a.speed).coerceIn(0.25f, 4f) else a.speed,
                        reverse = if (input.has("reverse")) input.optBoolean("reverse") else a.reverse,
                        pan = if (input.has("pan")) optFiniteFloat(input, "pan", a.pan).coerceIn(-1f, 1f) else a.pan,
                        fadeInMs = if (input.has("fade_in_ms")) optFiniteLong(input, "fade_in_ms", a.fadeInMs).coerceIn(0L, 5_000L) else a.fadeInMs,
                        fadeOutMs = if (input.has("fade_out_ms")) optFiniteLong(input, "fade_out_ms", a.fadeOutMs).coerceIn(0L, 5_000L) else a.fadeOutMs,
                        voiceEnhance = if (input.has("voice_enhance")) input.optBoolean("voice_enhance") else a.voiceEnhance,
                        loudnessNormalize = if (input.has("loudness_normalize")) input.optBoolean("loudness_normalize") else a.loudnessNormalize,
                        duckingEnabled = if (input.has("ducking_enabled")) input.optBoolean("ducking_enabled") else a.duckingEnabled,
                    )
                }
                withRevision(JSONObject().put("audio_id", audioId), outcome, listOf(audioId))
            }

            "delete_audio" -> {
                val audioId = reqString(input, "audio_id")
                if (workspace.state.value.activeProject.audioClips.none { it.id == audioId }) {
                    throw StudioToolException("NOT_FOUND", "找不到音频片段：$audioId")
                }
                val outcome = workspace.deleteAudioClip(audioId, actor = CollabActor.AI)
                withRevision(JSONObject().put("deleted_audio_id", audioId), outcome, listOf(audioId))
            }

            "add_text" -> {
                val text = reqString(input, "text")
                val startMs = optFiniteLong(input, "start_ms", workspace.state.value.playheadMs).coerceAtLeast(0L)
                val endMs = optFiniteLong(input, "end_ms", startMs + 3_000L).coerceAtLeast(startMs + 200L)
                val isSub = input.optBoolean("is_subtitle", false)
                val preset = if (input.has("style")) {
                    TextStylePreset.fromWire(input.optString("style"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的文字风格")
                } else if (isSub) TextStylePreset.SUBTITLE_CLASSIC else TextStylePreset.TITLE_CINEMA
                val anim = if (input.has("animation")) {
                    TextAnimation.fromWire(input.optString("animation"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的文字动效")
                } else TextAnimation.FADE
                val item = TextOverlayItem(
                    text = text,
                    timelineStartMs = startMs,
                    timelineEndMs = endMs,
                    normalizedX = optFiniteFloat(input, "x", 0.5f).coerceIn(0.05f, 0.95f),
                    normalizedY = optFiniteFloat(input, "y", if (isSub) 0.85f else 0.45f).coerceIn(0.08f, 0.94f),
                    fontSizeSp = optFiniteFloat(input, "font_size", if (isSub) 34f else 44f).coerceIn(18f, 96f),
                    rotationDegrees = optFiniteFloat(input, "rotation", 0f).coerceIn(-180f, 180f),
                    stylePreset = preset,
                    textColorArgb = preset.textColorArgb,
                    strokeColorArgb = preset.strokeColorArgb,
                    strokeWidthPx = preset.strokeWidthPx,
                    backgroundColorArgb = preset.backgroundColorArgb,
                    bold = preset.bold,
                    animation = anim,
                    isSubtitle = isSub,
                )
                val outcome = workspace.addTextOverlay(item, actor = CollabActor.AI)
                withRevision(JSONObject().put("text_id", item.id), outcome, listOf(item.id))
            }

            "edit_text" -> {
                val textId = reqString(input, "text_id")
                if (workspace.state.value.activeProject.textOverlays.none { it.id == textId }) {
                    throw StudioToolException("NOT_FOUND", "找不到文字/字幕：$textId")
                }
                val stylePreset = if (input.has("style")) {
                    TextStylePreset.fromWire(input.optString("style"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的文字风格")
                } else null
                val anim = if (input.has("animation")) {
                    TextAnimation.fromWire(input.optString("animation"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的文字动效")
                } else null
                val outcome = workspace.updateTextOverlay(textId, actor = CollabActor.AI, summary = "AI 修改文字/字幕") { t ->
                    var updated = t
                    if (input.has("text")) updated = updated.copy(text = input.optString("text").trim().ifBlank { t.text })
                    if (input.has("start_ms")) updated = updated.copy(timelineStartMs = optFiniteLong(input, "start_ms", t.timelineStartMs).coerceAtLeast(0L))
                    if (input.has("end_ms")) updated = updated.copy(timelineEndMs = optFiniteLong(input, "end_ms", t.timelineEndMs).coerceAtLeast(updated.timelineStartMs + 150L))
                    if (input.has("x")) updated = updated.copy(normalizedX = optFiniteFloat(input, "x", t.normalizedX).coerceIn(0.05f, 0.95f))
                    if (input.has("y")) updated = updated.copy(normalizedY = optFiniteFloat(input, "y", t.normalizedY).coerceIn(0.08f, 0.94f))
                    if (input.has("font_size")) updated = updated.copy(fontSizeSp = optFiniteFloat(input, "font_size", t.fontSizeSp).coerceIn(18f, 96f))
                    if (input.has("scale")) updated = updated.copy(scale = optFiniteFloat(input, "scale", t.scale).coerceIn(0.4f, 3f))
                    if (input.has("rotation")) updated = updated.copy(rotationDegrees = optFiniteFloat(input, "rotation", t.rotationDegrees).coerceIn(-180f, 180f))
                    if (input.has("bold")) updated = updated.copy(bold = input.optBoolean("bold"))
                    stylePreset?.let { p ->
                        updated = updated.copy(
                            stylePreset = p,
                            textColorArgb = p.textColorArgb,
                            strokeColorArgb = p.strokeColorArgb,
                            strokeWidthPx = p.strokeWidthPx,
                            backgroundColorArgb = p.backgroundColorArgb,
                            bold = p.bold,
                        )
                    }
                    anim?.let { a -> updated = updated.copy(animation = a) }
                    updated
                }
                withRevision(JSONObject().put("text_id", textId), outcome, listOf(textId))
            }

            "delete_text" -> {
                val textId = reqString(input, "text_id")
                if (workspace.state.value.activeProject.textOverlays.none { it.id == textId }) {
                    throw StudioToolException("NOT_FOUND", "找不到文字/字幕：$textId")
                }
                val outcome = workspace.deleteTextOverlay(textId, actor = CollabActor.AI)
                withRevision(JSONObject().put("deleted_text_id", textId), outcome, listOf(textId))
            }

            "import_srt" -> {
                val srt = reqString(input, "srt")
                val replace = input.optBoolean("replace_existing", true)
                val count = workspace.importSrtText(srt, replaceExistingSubtitles = replace, actor = CollabActor.AI)
                checkArg(count > 0, "未解析到有效 SRT 字幕条目")
                JSONObject()
                    .put("imported_count", count)
                    .put("new_revision", workspace.state.value.activeProject.revision)
                    .put("changed", true)
            }

            "set_canvas" -> {
                val aspect = if (input.has("aspect")) {
                    CanvasAspectRatio.fromWire(input.optString("aspect"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的画幅比例")
                } else null
                val res = if (input.has("resolution")) {
                    ExportResolution.fromWire(input.optString("resolution"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的分辨率规格")
                } else null
                val fps = if (input.has("fps")) optFiniteInt(input, "fps", 30) else null
                val outcome = workspace.updateCanvas(
                    aspect = aspect,
                    blurBackground = if (input.has("blur_background")) input.optBoolean("blur_background") else null,
                    fps = fps,
                    resolution = res,
                    actor = CollabActor.AI,
                )
                val p = workspace.state.value.activeProject
                withRevision(
                    JSONObject()
                        .put("aspect", p.canvasAspect.label)
                        .put("fps", p.fps)
                        .put("resolution", p.resolution.label)
                        .put("blur_background", p.canvasBlurBackground),
                    outcome,
                )
            }

            "set_track_state" -> {
                val track = TrackId.fromWire(reqString(input, "track"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "track 仅支持 V1/V2/T1/A1/A2")
                val outcome = workspace.updateTrackState(
                    track = track,
                    locked = if (input.has("locked")) input.optBoolean("locked") else null,
                    hidden = if (input.has("hidden")) input.optBoolean("hidden") else null,
                    muted = if (input.has("muted")) input.optBoolean("muted") else null,
                    solo = if (input.has("solo")) input.optBoolean("solo") else null,
                    actor = CollabActor.AI,
                )
                withRevision(JSONObject().put("track", track.name), outcome)
            }

            "add_keyframe" -> {
                val kind = runCatching { SelectionKind.valueOf(reqString(input, "target_kind").uppercase()) }.getOrNull()
                    ?: throw StudioToolException("INVALID_ARGUMENT", "target_kind 仅支持 VIDEO_CLIP / OVERLAY_CLIP / AUDIO_CLIP")
                val targetId = reqString(input, "target_id")
                val prop = KeyframeProperty.fromWire(reqString(input, "property"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的关键帧属性")
                val easing = if (input.has("easing")) {
                    KeyframeEasing.fromWire(input.optString("easing"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的缓动曲线")
                } else KeyframeEasing.EASE_IN_OUT
                val timeOffsetMs = optFiniteLong(input, "time_offset_ms", 0L).coerceAtLeast(0L)
                val value = reqFiniteFloat(input, "value")
                val outcome = workspace.upsertClipKeyframe(kind, targetId, timeOffsetMs, prop, value, easing, CollabActor.AI)
                if (!outcome.changed) throw StudioToolException("NOT_FOUND", "找不到目标或关键帧未发生变化：$targetId")
                withRevision(JSONObject().put("target_id", targetId).put("property", prop.name), outcome, listOf(targetId))
            }

            "set_speed_curve" -> {
                val clipId = reqString(input, "clip_id")
                if (workspace.state.value.activeProject.videoClips.none { it.id == clipId }) {
                    throw StudioToolException("NOT_FOUND", "找不到视频片段：$clipId")
                }
                val preset = SpeedCurvePreset.fromWire(reqString(input, "preset"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的曲线变速预设")
                val outcome = workspace.setClipSpeedCurve(clipId, preset, actor = CollabActor.AI)
                withRevision(JSONObject().put("clip_id", clipId).put("preset", preset.name), outcome, listOf(clipId))
            }

            "apply_filter_all" -> {
                val preset = FilterPreset.fromWire(reqString(input, "preset"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的滤镜预设")
                val intensity = optFiniteFloat(input, "intensity", 0.85f).coerceIn(0f, 1f)
                val outcome = workspace.applyFilterToAllClips(preset, intensity, actor = CollabActor.AI)
                withRevision(JSONObject().put("preset", preset.name).put("intensity", intensity.toDouble()), outcome)
            }

            "apply_transition_all" -> {
                val trans = ClipTransition.fromWire(reqString(input, "transition"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的转场类型")
                val dur = optFiniteLong(input, "duration_ms", 500L).coerceIn(100L, 2_000L)
                val outcome = workspace.applyTransitionToAllClips(trans, dur, actor = CollabActor.AI)
                withRevision(JSONObject().put("transition", trans.name).put("duration_ms", dur), outcome)
            }

            "add_marker" -> {
                val pos = optFiniteLong(input, "position_ms", workspace.state.value.playheadMs).coerceAtLeast(0L)
                val label = input.optString("label", "AI 标记").trim().ifBlank { "AI 标记" }
                val outcome = workspace.addMarker(pos, label, kind = "ai", actor = CollabActor.AI)
                withRevision(JSONObject().put("position_ms", pos).put("label", label), outcome)
            }

            "analyze" -> {
                val mode = reqString(input, "mode").lowercase()
                val started = when (mode) {
                    "silence_cut" -> workspace.runSmartRemoveSilences(
                        clipId = input.optString("clip_id").takeIf { it.isNotBlank() },
                        actor = CollabActor.AI,
                    )
                    "scene_detect" -> workspace.runSmartSceneDetect(
                        autoSplit = input.optBoolean("auto_split", false),
                        actor = CollabActor.AI,
                    )
                    "beat_detect" -> workspace.runSmartBeatDetect(actor = CollabActor.AI)
                    "auto_subtitles" -> workspace.runAutoSubtitles(
                        language = input.optString("language", "zh"),
                        replaceExistingSubtitles = input.optBoolean("replace_existing", false),
                        actor = CollabActor.AI,
                    )
                    else -> throw StudioToolException("INVALID_ARGUMENT", "mode 仅支持 silence_cut / scene_detect / beat_detect / auto_subtitles")
                }
                if (!started) {
                    throw StudioToolException("TASK_BUSY_OR_UNAVAILABLE", "无法启动分析任务：当前已有任务运行中或缺少有效媒体")
                }
                JSONObject()
                    .put("started_mode", mode)
                    .put("job_id", workspace.state.value.smartTask.jobId)
            }

            "undo" -> JSONObject()
                .put("undone", workspace.undo(CollabActor.AI))
                .put("new_revision", workspace.state.value.activeProject.revision)

            "redo" -> JSONObject()
                .put("redone", workspace.redo(CollabActor.AI))
                .put("new_revision", workspace.state.value.activeProject.revision)

            "export" -> {
                val format = if (input.has("format")) {
                    ExportFormat.fromWire(input.optString("format"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的导出格式")
                } else ExportFormat.MP4
                val res = if (input.has("resolution")) {
                    ExportResolution.fromWire(input.optString("resolution"))
                        ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的导出分辨率")
                } else workspace.state.value.activeProject.resolution
                val fps = optFiniteInt(input, "fps", workspace.state.value.activeProject.fps).coerceIn(15, 60)
                val bitrateMbps = optFiniteInt(input, "video_bitrate_mbps", res.defaultBitrateMbps).coerceIn(1, 40)
                val audioBitrateKbps = optFiniteInt(input, "audio_bitrate_kbps", 192).coerceIn(64, 320)
                val outputPath = input.optString("output_path").takeIf { it.isNotBlank() }
                val result = workspace.exportBlockingForTool(
                    settings = ExportSettings(
                        format = format,
                        resolution = res,
                        fps = fps,
                        videoBitrateMbps = bitrateMbps,
                        audioBitrateKbps = audioBitrateKbps,
                    ),
                    explicitOutputPath = outputPath,
                )
                JSONObject()
                    .put("output_path", result.outputPath)
                    .put("size_bytes", result.sizeBytes)
                    .put("elapsed_ms", result.elapsedMs)
                    .put("probe_summary", result.probeSummary)
                    .put("format", format.name)
            }

            else -> throw StudioToolException("INVALID_ARGUMENT", "未知 media_studio 操作：$action")
        }
    }

    private fun withRevision(
        payload: JSONObject,
        outcome: MutationOutcome,
        changedIds: List<String> = emptyList(),
    ): JSONObject {
        payload
            .put("base_revision", outcome.baseRevision)
            .put("new_revision", outcome.newRevision)
            .put("changed", outcome.changed)
        if (changedIds.isNotEmpty()) {
            payload.put("changed_ids", JSONArray(changedIds))
        }
        return payload
    }

    private fun serializeState(workspace: MediaStudioWorkspace): JSONObject {
        val st = workspace.state.value
        val p = st.activeProject
        val spans = p.mainTrackSpans()
        val trackStatesObj = JSONObject()
        TrackId.entries.forEach { tid ->
            val ts = p.trackState(tid)
            trackStatesObj.put(
                tid.name,
                JSONObject()
                    .put("locked", ts.locked)
                    .put("hidden", ts.hidden)
                    .put("muted", ts.muted)
                    .put("solo", ts.solo),
            )
        }

        return JSONObject()
            .put("project_id", p.id)
            .put("revision", p.revision)
            .put("project_schema_version", p.schemaVersion)
            .put("name", p.name)
            .put("canvas_aspect", p.canvasAspect.label)
            .put("blur_background", p.canvasBlurBackground)
            .put("fps", p.fps)
            .put("resolution", p.resolution.label)
            .put("main_track_duration_ms", p.mainTrackDurationMs)
            .put("total_duration_ms", p.totalDurationMs)
            .put("playhead_ms", st.playheadMs)
            .put("save_status", st.saveStatus.name)
            .put("can_undo", st.canUndo)
            .put("can_redo", st.canRedo)
            .put("track_states", trackStatesObj)
            .put(
                "video_clips",
                JSONArray(
                    spans.map { s ->
                        val c = s.clip
                        val tr = c.transform.normalized()
                        val g = c.colorGrade
                        JSONObject()
                            .put("clip_id", c.id)
                            .put("name", c.displayName)
                            .put("source_path", c.sourcePath)
                            .put("type", c.mediaType.name)
                            .put("timeline_start_ms", s.startMs)
                            .put("timeline_end_ms", s.endMs)
                            .put("trim_start_ms", c.trimStartMs)
                            .put("trim_end_ms", c.trimEndMs)
                            .put("source_duration_ms", c.sourceDurationMs)
                            .put("speed", c.speed.toDouble())
                            .put("speed_curve", c.speedCurvePreset.name)
                            .put("reverse", c.reverse)
                            .put("volume", c.volume.toDouble())
                            .put("muted", c.muted)
                            .put("opacity", c.opacity.toDouble())
                            .put("audio_separated", c.audioSeparated)
                            .put("link_group_id", c.linkGroupId)
                            .put("fade_in_ms", c.fadeInMs)
                            .put("fade_out_ms", c.fadeOutMs)
                            .put("video_fade_in_ms", c.videoFadeInMs)
                            .put("video_fade_out_ms", c.videoFadeOutMs)
                            .put("filter", c.filterPreset.name)
                            .put("filter_intensity", c.filterIntensity.toDouble())
                            .put(
                                "color_grade",
                                JSONObject()
                                    .put("brightness", g.brightness.toDouble())
                                    .put("contrast", g.contrast.toDouble())
                                    .put("saturation", g.saturation.toDouble())
                                    .put("exposure", g.exposure.toDouble())
                                    .put("temperature", g.temperature.toDouble())
                                    .put("vignette", g.vignette.toDouble())
                                    .put("sharpen", g.sharpen.toDouble())
                                    .put("blur", g.blur.toDouble()),
                            )
                            .put(
                                "transform",
                                JSONObject()
                                    .put("rotation", tr.rotationDegrees)
                                    .put("flip_h", tr.flipHorizontal)
                                    .put("flip_v", tr.flipVertical)
                                    .put("scale", tr.scale.toDouble())
                                    .put("offset_x", tr.offsetX.toDouble())
                                    .put("offset_y", tr.offsetY.toDouble())
                                    .put("has_crop", tr.crop != null),
                            )
                            .put("transition_out", c.transitionOut.name)
                            .put("transition_duration_ms", c.transitionDurationMs)
                            .put("keyframe_count", c.keyframes.size)
                    },
                ),
            )
            .put(
                "overlay_clips",
                JSONArray(
                    p.overlayClips.map { o ->
                        JSONObject()
                            .put("overlay_id", o.id)
                            .put("name", o.displayName)
                            .put("media_type", o.mediaType.name)
                            .put("timeline_start_ms", o.timelineStartMs)
                            .put("timeline_end_ms", o.timelineEndMs)
                            .put("x", o.normalizedX.toDouble())
                            .put("y", o.normalizedY.toDouble())
                            .put("width_fraction", o.widthFraction.toDouble())
                            .put("opacity", o.opacity.toDouble())
                            .put("rotation", o.rotationDegrees.toDouble())
                            .put("corner_radius", o.cornerRadiusFraction.toDouble())
                            .put("mask_shape", o.maskShape.name)
                            .put("mask_feather", o.maskFeather.toDouble())
                            .put("mask_invert", o.maskInvert)
                            .put("blend_mode", o.blendMode.name)
                            .put("muted", o.muted)
                            .put("volume", o.volume.toDouble())
                            .put("keyframe_count", o.keyframes.size)
                    },
                ),
            )
            .put(
                "audio_clips",
                JSONArray(
                    p.audioClips.map { a ->
                        JSONObject()
                            .put("audio_id", a.id)
                            .put("name", a.displayName)
                            .put("track_index", a.trackIndex)
                            .put("timeline_start_ms", a.timelineStartMs)
                            .put("timeline_end_ms", a.timelineEndMs)
                            .put("trim_start_ms", a.trimStartMs)
                            .put("trim_end_ms", a.trimEndMs)
                            .put("speed", a.speed.toDouble())
                            .put("reverse", a.reverse)
                            .put("volume", a.volume.toDouble())
                            .put("muted", a.muted)
                            .put("pan", a.pan.toDouble())
                            .put("fade_in_ms", a.fadeInMs)
                            .put("fade_out_ms", a.fadeOutMs)
                            .put("voice_enhance", a.voiceEnhance)
                            .put("loudness_normalize", a.loudnessNormalize)
                            .put("ducking_enabled", a.duckingEnabled)
                            .put("link_group_id", a.linkGroupId)
                            .put("keyframe_count", a.keyframes.size)
                    },
                ),
            )
            .put(
                "text_overlays",
                JSONArray(
                    p.textOverlays.map { t ->
                        JSONObject()
                            .put("text_id", t.id)
                            .put("text", t.text)
                            .put("start_ms", t.timelineStartMs)
                            .put("end_ms", t.timelineEndMs)
                            .put("x", t.normalizedX.toDouble())
                            .put("y", t.normalizedY.toDouble())
                            .put("font_size", t.fontSizeSp.toDouble())
                            .put("scale", t.scale.toDouble())
                            .put("rotation", t.rotationDegrees.toDouble())
                            .put("bold", t.bold)
                            .put("style", t.stylePreset.name)
                            .put("animation", t.animation.name)
                            .put("is_subtitle", t.isSubtitle)
                            .put("timing_source", t.timingSource.name)
                    },
                ),
            )
            .put(
                "markers",
                JSONArray(
                    p.markers.map { m ->
                        JSONObject()
                            .put("position_ms", m.positionMs)
                            .put("label", m.label)
                            .put("kind", m.kind)
                    },
                ),
            )
    }

    private fun checkArg(condition: Boolean, message: String) {
        if (!condition) throw StudioToolException("INVALID_ARGUMENT", message)
    }

    private fun reqString(obj: JSONObject, key: String): String {
        val value = obj.optString(key).trim()
        checkArg(value.isNotBlank(), "缺少必填参数：$key")
        return value
    }

    private fun reqFiniteFloat(obj: JSONObject, key: String): Float {
        checkArg(obj.has(key), "缺少必填数值参数：$key")
        val v = obj.optDouble(key, Double.NaN)
        checkArg(v.isFinite(), "参数 $key 必须是有限数值")
        return v.toFloat()
    }

    private fun optFiniteFloat(obj: JSONObject, key: String, fallback: Float): Float {
        if (!obj.has(key)) return fallback
        val v = obj.optDouble(key, Double.NaN)
        checkArg(v.isFinite(), "参数 $key 必须是有限数值")
        return v.toFloat()
    }

    private fun optFiniteLong(obj: JSONObject, key: String, fallback: Long): Long {
        if (!obj.has(key)) return fallback
        val v = obj.optDouble(key, Double.NaN)
        checkArg(v.isFinite(), "参数 $key 必须是有限整数")
        return v.toLong()
    }

    private fun optFiniteInt(obj: JSONObject, key: String, fallback: Int): Int {
        if (!obj.has(key)) return fallback
        val v = obj.optDouble(key, Double.NaN)
        checkArg(v.isFinite(), "参数 $key 必须是有限整数")
        return v.toInt()
    }

    private fun reqPath(obj: JSONObject, key: String): String {
        val value = reqString(obj, key)
        val file = File(value)
        checkArg(file.isAbsolute && file.isFile, "$key 必须是存在的本地绝对文件路径：$value")
        return file.absolutePath
    }
}
