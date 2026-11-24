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
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaStudioWorkspace
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextAnimation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextStylePreset
import java.io.File
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI capability bridge for Kiyori Media Studio (音视频处理工作台).
 * Calls the unique [MediaStudioWorkspace] singleton directly so human users and AI agents
 * collaboratively edit the exact same live multi-track timeline without duplicating state.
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
                        .put("schema_version", 1)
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
                                    .put("updated_at_ms", p.updatedAtMs)
                            },
                        ),
                    )
            }

            "get_state" -> serializeState(workspace)

            "create_project" -> {
                val name = input.optString("name").trim().ifBlank { "AI 协同剪辑" }
                val aspect = CanvasAspectRatio.fromWire(input.optString("aspect").takeIf { it.isNotBlank() })
                    ?: CanvasAspectRatio.RATIO_16_9
                val fps = input.optInt("fps", 30).coerceIn(24, 60)
                val resolution = ExportResolution.fromWire(input.optString("resolution").takeIf { it.isNotBlank() })
                    ?: ExportResolution.P1080
                val created = workspace.createProject(
                    name = name,
                    aspectRatio = aspect,
                    fps = fps,
                    resolution = resolution,
                    enterEditor = true,
                    actor = CollabActor.AI,
                )
                JSONObject().put("project_id", created.id).put("name", created.name)
            }

            "open_project" -> {
                val id = reqString(input, "project_id")
                val loaded = workspace.openProject(id, enterEditor = true)
                    ?: throw StudioToolException("NOT_FOUND", "找不到工程：$id")
                JSONObject().put("project_id", loaded.id).put("name", loaded.name)
            }

            "add_clip" -> {
                val path = reqPath(input, "path")
                val track = input.optString("track", "main").trim().lowercase()
                val displayName = input.optString("name").takeIf { it.isNotBlank() }
                if (track == "overlay" || track == "pip") {
                    val startMs = input.optLong("timeline_start_ms", workspace.state.value.playheadMs)
                    val overlay = workspace.importLocalFileToOverlayTrack(
                        path = path,
                        timelineStartMs = startMs,
                        displayNameOverride = displayName,
                        actor = CollabActor.AI,
                    )
                    JSONObject().put("overlay_id", overlay.id).put("duration_ms", overlay.timelineDurationMs)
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
                }
            }

            "edit_clip" -> {
                val clipId = reqString(input, "clip_id")
                val existing = workspace.state.value.activeProject.videoClips.firstOrNull { it.id == clipId }
                    ?: throw StudioToolException("NOT_FOUND", "找不到视频片段：$clipId")
                workspace.updateVideoClip(clipId, actor = CollabActor.AI, summary = "AI 编辑片段「${existing.displayName}」") { clip ->
                    var updated = clip
                    if (input.has("trim_start_ms") || input.has("trim_end_ms")) {
                        val s = input.optLong("trim_start_ms", clip.trimStartMs).coerceIn(0L, (clip.sourceDurationMs - 200L).coerceAtLeast(0L))
                        val e = input.optLong("trim_end_ms", clip.trimEndMs).coerceIn(s + 200L, clip.sourceDurationMs.coerceAtLeast(200L))
                        updated = updated.copy(trimStartMs = s, trimEndMs = e)
                    }
                    if (input.has("speed")) updated = updated.copy(speed = input.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 4f))
                    if (input.has("reverse")) updated = updated.copy(reverse = input.optBoolean("reverse"))
                    if (input.has("volume")) updated = updated.copy(volume = input.optDouble("volume", 1.0).toFloat().coerceIn(0f, 2f))
                    if (input.has("muted")) updated = updated.copy(muted = input.optBoolean("muted"))
                    if (input.has("fade_in_ms")) updated = updated.copy(fadeInMs = input.optLong("fade_in_ms").coerceIn(0L, 5_000L))
                    if (input.has("fade_out_ms")) updated = updated.copy(fadeOutMs = input.optLong("fade_out_ms").coerceIn(0L, 5_000L))
                    if (input.has("filter_preset")) {
                        val preset = FilterPreset.fromWire(input.optString("filter_preset"))
                            ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的滤镜预设")
                        updated = updated.copy(filterPreset = preset)
                    }
                    if (input.has("filter_intensity")) {
                        updated = updated.copy(filterIntensity = input.optDouble("filter_intensity").toFloat().coerceIn(0f, 1f))
                    }
                    val g = updated.colorGrade
                    updated = updated.copy(
                        colorGrade = g.copy(
                            brightness = if (input.has("brightness")) input.optDouble("brightness").toFloat() else g.brightness,
                            contrast = if (input.has("contrast")) input.optDouble("contrast").toFloat() else g.contrast,
                            saturation = if (input.has("saturation")) input.optDouble("saturation").toFloat() else g.saturation,
                            exposure = if (input.has("exposure")) input.optDouble("exposure").toFloat() else g.exposure,
                            temperature = if (input.has("temperature")) input.optDouble("temperature").toFloat() else g.temperature,
                            vignette = if (input.has("vignette")) input.optDouble("vignette").toFloat() else g.vignette,
                            sharpen = if (input.has("sharpen")) input.optDouble("sharpen").toFloat() else g.sharpen,
                            blur = if (input.has("blur")) input.optDouble("blur").toFloat() else g.blur,
                        ).clamped(),
                    )
                    val tr = updated.transform
                    updated = updated.copy(
                        transform = tr.copy(
                            rotationDegrees = if (input.has("rotation")) input.optInt("rotation") else tr.rotationDegrees,
                            flipHorizontal = if (input.has("flip_h")) input.optBoolean("flip_h") else tr.flipHorizontal,
                            flipVertical = if (input.has("flip_v")) input.optBoolean("flip_v") else tr.flipVertical,
                            scale = if (input.has("scale")) input.optDouble("scale").toFloat() else tr.scale,
                        ).normalized(),
                    )
                    if (input.has("transition_out")) {
                        val trans = ClipTransition.fromWire(input.optString("transition_out"))
                            ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的转场类型")
                        updated = updated.copy(
                            transitionOut = trans,
                            transitionDurationMs = input.optLong("transition_duration_ms", updated.transitionDurationMs).coerceIn(200L, 2_000L),
                        )
                    }
                    updated
                }
                JSONObject().put("clip_id", clipId).put("total_duration_ms", workspace.state.value.activeProject.totalDurationMs)
            }

            "split_clip" -> {
                val clipId = reqString(input, "clip_id")
                val atSourceMs = input.optLong("at_source_ms", -1L)
                checkArg(atSourceMs > 0L, "at_source_ms 必须大于 0")
                val pair = workspace.splitVideoClipAtSourcePosition(clipId, atSourceMs, actor = CollabActor.AI)
                    ?: throw StudioToolException("INVALID_ARGUMENT", "无法在指定位置分割片段（请确认 clip_id 与分割点在片段有效范围内）")
                JSONObject().put("first_clip_id", pair.first.id).put("second_clip_id", pair.second.id)
            }

            "duplicate_clip" -> {
                val clipId = reqString(input, "clip_id")
                val copy = workspace.duplicateVideoClip(clipId, actor = CollabActor.AI)
                    ?: throw StudioToolException("NOT_FOUND", "找不到片段：$clipId")
                JSONObject().put("new_clip_id", copy.id)
            }

            "reorder_clip" -> {
                val fromIdx = input.optInt("from_index", -1)
                val toIdx = input.optInt("to_index", -1)
                val count = workspace.state.value.activeProject.videoClips.size
                checkArg(fromIdx in 0 until count && toIdx in 0 until count, "from_index/to_index 超出片段范围 0..${count - 1}")
                workspace.reorderVideoClip(fromIdx, toIdx, actor = CollabActor.AI)
                JSONObject().put("clip_count", count)
            }

            "delete_clip" -> {
                val clipId = reqString(input, "clip_id")
                workspace.deleteVideoClip(clipId, actor = CollabActor.AI)
                JSONObject().put("deleted_clip_id", clipId)
            }

            "separate_audio" -> {
                val clipId = reqString(input, "clip_id")
                val audio = workspace.separateAudioFromClip(clipId, actor = CollabActor.AI)
                    ?: throw StudioToolException("INVALID_ARGUMENT", "无法从该片段分离音轨")
                JSONObject().put("audio_id", audio.id).put("name", audio.displayName)
            }

            "add_audio" -> {
                val path = reqPath(input, "path")
                val trackIdx = input.optInt("track_index", 0).coerceIn(0, 1)
                val startMs = input.optLong("timeline_start_ms", 0L).coerceAtLeast(0L)
                val audio = workspace.importLocalFileToAudioTrack(
                    path = path,
                    trackIndex = trackIdx,
                    timelineStartMs = startMs,
                    displayNameOverride = input.optString("name").takeIf { it.isNotBlank() },
                    actor = CollabActor.AI,
                )
                if (input.has("volume") || input.has("fade_in_ms") || input.has("fade_out_ms") || input.has("voice_enhance") || input.has("loudness_normalize")) {
                    workspace.updateAudioClip(audio.id, actor = CollabActor.AI, recordUndo = false) { a ->
                        a.copy(
                            volume = if (input.has("volume")) input.optDouble("volume").toFloat().coerceIn(0f, 2f) else a.volume,
                            fadeInMs = input.optLong("fade_in_ms", a.fadeInMs).coerceIn(0L, 5_000L),
                            fadeOutMs = input.optLong("fade_out_ms", a.fadeOutMs).coerceIn(0L, 5_000L),
                            voiceEnhance = input.optBoolean("voice_enhance", a.voiceEnhance),
                            loudnessNormalize = input.optBoolean("loudness_normalize", a.loudnessNormalize),
                        )
                    }
                }
                JSONObject().put("audio_id", audio.id).put("duration_ms", audio.timelineDurationMs)
            }

            "edit_audio" -> {
                val audioId = reqString(input, "audio_id")
                val exists = workspace.state.value.activeProject.audioClips.any { it.id == audioId }
                if (!exists) throw StudioToolException("NOT_FOUND", "找不到音频片段：$audioId")
                workspace.updateAudioClip(audioId, actor = CollabActor.AI, summary = "AI 调整音频轨道") { a ->
                    a.copy(
                        timelineStartMs = if (input.has("timeline_start_ms")) input.optLong("timeline_start_ms").coerceAtLeast(0L) else a.timelineStartMs,
                        volume = if (input.has("volume")) input.optDouble("volume").toFloat().coerceIn(0f, 2f) else a.volume,
                        muted = if (input.has("muted")) input.optBoolean("muted") else a.muted,
                        speed = if (input.has("speed")) input.optDouble("speed").toFloat().coerceIn(0.5f, 2f) else a.speed,
                        fadeInMs = if (input.has("fade_in_ms")) input.optLong("fade_in_ms").coerceIn(0L, 5_000L) else a.fadeInMs,
                        fadeOutMs = if (input.has("fade_out_ms")) input.optLong("fade_out_ms").coerceIn(0L, 5_000L) else a.fadeOutMs,
                        voiceEnhance = if (input.has("voice_enhance")) input.optBoolean("voice_enhance") else a.voiceEnhance,
                        loudnessNormalize = if (input.has("loudness_normalize")) input.optBoolean("loudness_normalize") else a.loudnessNormalize,
                    )
                }
                JSONObject().put("audio_id", audioId)
            }

            "delete_audio" -> {
                val audioId = reqString(input, "audio_id")
                workspace.deleteAudioClip(audioId, actor = CollabActor.AI)
                JSONObject().put("deleted_audio_id", audioId)
            }

            "add_text" -> {
                val text = reqString(input, "text")
                val startMs = input.optLong("start_ms", workspace.state.value.playheadMs).coerceAtLeast(0L)
                val endMs = input.optLong("end_ms", startMs + 3_000L).coerceAtLeast(startMs + 250L)
                val isSub = input.optBoolean("is_subtitle", false)
                val preset = TextStylePreset.fromWire(input.optString("style").takeIf { it.isNotBlank() })
                    ?: if (isSub) TextStylePreset.SUBTITLE_CLASSIC else TextStylePreset.TITLE_CINEMA
                val anim = TextAnimation.fromWire(input.optString("animation").takeIf { it.isNotBlank() }) ?: TextAnimation.FADE
                val item = TextOverlayItem(
                    text = text,
                    timelineStartMs = startMs,
                    timelineEndMs = endMs,
                    normalizedX = input.optDouble("x", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                    normalizedY = input.optDouble("y", if (isSub) 0.85 else 0.45).toFloat().coerceIn(0.08f, 0.94f),
                    fontSizeSp = input.optDouble("font_size", if (isSub) 34.0 else 44.0).toFloat().coerceIn(18f, 96f),
                    stylePreset = preset,
                    textColorArgb = preset.textColorArgb,
                    strokeColorArgb = preset.strokeColorArgb,
                    strokeWidthPx = preset.strokeWidthPx,
                    backgroundColorArgb = preset.backgroundColorArgb,
                    bold = preset.bold,
                    animation = anim,
                    isSubtitle = isSub,
                )
                workspace.addTextOverlay(item, actor = CollabActor.AI)
                JSONObject().put("text_id", item.id)
            }

            "edit_text" -> {
                val textId = reqString(input, "text_id")
                val exists = workspace.state.value.activeProject.textOverlays.any { it.id == textId }
                if (!exists) throw StudioToolException("NOT_FOUND", "找不到文字/字幕：$textId")
                workspace.updateTextOverlay(textId, actor = CollabActor.AI, summary = "AI 修改文字/字幕") { t ->
                    var updated = t
                    if (input.has("text")) updated = updated.copy(text = input.optString("text").trim().ifBlank { t.text })
                    if (input.has("start_ms")) updated = updated.copy(timelineStartMs = input.optLong("start_ms").coerceAtLeast(0L))
                    if (input.has("end_ms")) updated = updated.copy(timelineEndMs = input.optLong("end_ms").coerceAtLeast(updated.timelineStartMs + 250L))
                    if (input.has("x")) updated = updated.copy(normalizedX = input.optDouble("x").toFloat().coerceIn(0.05f, 0.95f))
                    if (input.has("y")) updated = updated.copy(normalizedY = input.optDouble("y").toFloat().coerceIn(0.08f, 0.94f))
                    if (input.has("font_size")) updated = updated.copy(fontSizeSp = input.optDouble("font_size").toFloat().coerceIn(18f, 96f))
                    TextStylePreset.fromWire(input.optString("style").takeIf { it.isNotBlank() })?.let { p ->
                        updated = updated.copy(
                            stylePreset = p,
                            textColorArgb = p.textColorArgb,
                            strokeColorArgb = p.strokeColorArgb,
                            strokeWidthPx = p.strokeWidthPx,
                            backgroundColorArgb = p.backgroundColorArgb,
                            bold = p.bold,
                        )
                    }
                    TextAnimation.fromWire(input.optString("animation").takeIf { it.isNotBlank() })?.let { a ->
                        updated = updated.copy(animation = a)
                    }
                    updated
                }
                JSONObject().put("text_id", textId)
            }

            "delete_text" -> {
                val textId = reqString(input, "text_id")
                workspace.deleteTextOverlay(textId, actor = CollabActor.AI)
                JSONObject().put("deleted_text_id", textId)
            }

            "import_srt" -> {
                val srt = reqString(input, "srt")
                val replace = input.optBoolean("replace_existing", true)
                val count = workspace.importSrtText(srt, replaceExistingSubtitles = replace, actor = CollabActor.AI)
                checkArg(count > 0, "未解析到有效 SRT 字幕条目")
                JSONObject().put("imported_count", count)
            }

            "set_canvas" -> {
                workspace.updateCanvas(
                    aspect = CanvasAspectRatio.fromWire(input.optString("aspect").takeIf { it.isNotBlank() }),
                    blurBackground = if (input.has("blur_background")) input.optBoolean("blur_background") else null,
                    fps = if (input.has("fps")) input.optInt("fps") else null,
                    resolution = ExportResolution.fromWire(input.optString("resolution").takeIf { it.isNotBlank() }),
                    actor = CollabActor.AI,
                )
                val p = workspace.state.value.activeProject
                JSONObject()
                    .put("aspect", p.canvasAspect.label)
                    .put("fps", p.fps)
                    .put("resolution", p.resolution.label)
                    .put("blur_background", p.canvasBlurBackground)
            }

            "apply_filter_all" -> {
                val preset = FilterPreset.fromWire(reqString(input, "preset"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的滤镜预设")
                val intensity = input.optDouble("intensity", 0.85).toFloat()
                workspace.applyFilterToAllClips(preset, intensity, actor = CollabActor.AI)
                JSONObject().put("preset", preset.name).put("intensity", intensity)
            }

            "apply_transition_all" -> {
                val trans = ClipTransition.fromWire(reqString(input, "transition"))
                    ?: throw StudioToolException("INVALID_ARGUMENT", "不支持的转场类型")
                val dur = input.optLong("duration_ms", 500L)
                workspace.applyTransitionToAllClips(trans, dur, actor = CollabActor.AI)
                JSONObject().put("transition", trans.name).put("duration_ms", dur)
            }

            "add_marker" -> {
                val pos = input.optLong("position_ms", workspace.state.value.playheadMs).coerceAtLeast(0L)
                val label = input.optString("label", "AI 标记").trim().ifBlank { "AI 标记" }
                workspace.addMarker(pos, label, kind = "ai", actor = CollabActor.AI)
                JSONObject().put("position_ms", pos).put("label", label)
            }

            "analyze" -> {
                val mode = reqString(input, "mode").lowercase()
                when (mode) {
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
                        actor = CollabActor.AI,
                    )
                    else -> throw StudioToolException("INVALID_ARGUMENT", "mode 仅支持 silence_cut / scene_detect / beat_detect / auto_subtitles")
                }
                JSONObject().put("started_mode", mode)
            }

            "undo" -> JSONObject().put("undone", workspace.undo(CollabActor.AI))
            "redo" -> JSONObject().put("redone", workspace.redo(CollabActor.AI))

            "export" -> {
                val format = ExportFormat.fromWire(input.optString("format").takeIf { it.isNotBlank() }) ?: ExportFormat.MP4
                val res = ExportResolution.fromWire(input.optString("resolution").takeIf { it.isNotBlank() })
                    ?: workspace.state.value.activeProject.resolution
                val fps = input.optInt("fps", workspace.state.value.activeProject.fps).coerceIn(15, 60)
                val bitrateMbps = input.optInt("video_bitrate_mbps", res.defaultBitrateMbps).coerceIn(1, 40)
                val audioBitrateKbps = input.optInt("audio_bitrate_kbps", 192).coerceIn(64, 320)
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
                    .put("format", format.name)
            }

            else -> throw StudioToolException("INVALID_ARGUMENT", "未知 media_studio 操作：$action")
        }
    }

    private fun serializeState(workspace: MediaStudioWorkspace): JSONObject {
        val st = workspace.state.value
        val p = st.activeProject
        val spans = p.mainTrackSpans()
        return JSONObject()
            .put("project_id", p.id)
            .put("name", p.name)
            .put("canvas_aspect", p.canvasAspect.label)
            .put("blur_background", p.canvasBlurBackground)
            .put("fps", p.fps)
            .put("resolution", p.resolution.label)
            .put("total_duration_ms", p.totalDurationMs)
            .put("playhead_ms", st.playheadMs)
            .put("can_undo", st.canUndo)
            .put("can_redo", st.canRedo)
            .put(
                "video_clips",
                JSONArray(
                    spans.map { s ->
                        val c = s.clip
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
                            .put("reverse", c.reverse)
                            .put("volume", c.volume.toDouble())
                            .put("muted", c.muted)
                            .put("filter", c.filterPreset.name)
                            .put("transition_out", c.transitionOut.name)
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
                            .put("timeline_start_ms", o.timelineStartMs)
                            .put("timeline_end_ms", o.timelineEndMs)
                            .put("x", o.normalizedX.toDouble())
                            .put("y", o.normalizedY.toDouble())
                            .put("width_fraction", o.widthFraction.toDouble())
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
                            .put("volume", a.volume.toDouble())
                            .put("muted", a.muted)
                            .put("voice_enhance", a.voiceEnhance)
                            .put("loudness_normalize", a.loudnessNormalize)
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
                            .put("style", t.stylePreset.name)
                            .put("is_subtitle", t.isSubtitle)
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

    private fun reqPath(obj: JSONObject, key: String): String {
        val value = reqString(obj, key)
        val file = File(value)
        checkArg(file.isAbsolute && file.isFile, "$key 必须是存在的本地绝对文件路径：$value")
        return file.absolutePath
    }
}
