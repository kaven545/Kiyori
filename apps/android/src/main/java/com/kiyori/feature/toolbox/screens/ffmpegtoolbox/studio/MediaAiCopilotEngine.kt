package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ModelConfigManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * In-studio AI Co-Pilot that translates natural-language editing requests into validated,
 * undoable timeline edits applied directly to the shared [MediaStudioWorkspace].
 */
internal object MediaAiCopilotEngine {

    suspend fun executeInstruction(
        context: Context,
        workspace: MediaStudioWorkspace,
        instruction: String,
    ): String = withContext(Dispatchers.IO) {
        val project = workspace.state.value.activeProject
        val projectSummaryJson = buildProjectContextJson(project, workspace.state.value.playheadMs)

        val systemPrompt = """
你是 Kiyori 专业音视频剪辑助手（剪映级多轨时间轴协同 AI）。
你需要根据当前工程 JSON 状态与用户的剪辑要求，输出严格的 JSON 对象，不要包含 Markdown 代码块之外的多余解释。
返回格式：
{
  "summary": "简明中文总结本次修改",
  "actions": [
    ...
  ]
}
支持的 action 类型（只使用真实存在的 clip_id / audio_id / text_id）：
1. {"type":"set_canvas","aspect":"16:9|9:16|1:1|4:3|3:4|21:9|ORIGINAL","blur_background":true,"fps":30,"resolution":"720P|1080P|2K|4K"}
2. {"type":"set_filter_all","preset":"NONE|CINEMATIC|WARM_SUNSET|COOL_CYBER|VINTAGE_FILM|BW_NOIR|FRESH_VLOG|VIVID_HDR|JAPANESE_SOFT|MOODY_DARK","intensity":0.85}
3. {"type":"set_transition_all","transition":"NONE|FADE|DISSOLVE|WIPE_LEFT|WIPE_RIGHT|SLIDE_UP|SLIDE_LEFT|ZOOM_IN|CIRCLE_OPEN|RADIAL","duration_ms":500}
4. {"type":"edit_clip","clip_id":"...","trim_start_ms":0,"trim_end_ms":5000,"speed":1.0,"reverse":false,"volume":1.0,"muted":false,"filter_preset":"...","filter_intensity":0.8,"brightness":0.0,"contrast":1.0,"saturation":1.0,"temperature":0.0,"vignette":0.0,"sharpen":0.0,"rotation":0,"flip_h":false,"transition_out":"FADE","transition_duration_ms":500}
5. {"type":"split_clip","clip_id":"...","at_source_ms":2500}
6. {"type":"delete_clip","clip_id":"..."}
7. {"type":"add_text","text":"标题或字幕文本","start_ms":0,"end_ms":3000,"x":0.5,"y":0.5,"font_size":42,"style":"SUBTITLE_CLASSIC|SUBTITLE_PILL|TITLE_CINEMA|VLOG_YELLOW|BADGE_ACCENT|MINIMAL_LIGHT","animation":"NONE|FADE|POP|SLIDE_UP","is_subtitle":false}
8. {"type":"edit_audio","audio_id":"...","volume":0.5,"muted":false,"fade_in_ms":800,"fade_out_ms":1000,"voice_enhance":true,"loudness_normalize":true}
9. {"type":"add_marker","position_ms":1000,"label":"高潮点"}
10. {"type":"smart_remove_silences"}
11. {"type":"smart_scene_detect","auto_split":false}
12. {"type":"smart_beat_detect"}
13. {"type":"auto_subtitles","language":"zh"}
""".trimIndent()

        val userPrompt = "当前工程状态：\n$projectSummaryJson\n\n用户剪辑需求：\n$instruction"

        val service = EnhancedAIService.getAIServiceForFunction(context.applicationContext, FunctionType.CHAT)
        val functionalConfigManager = FunctionalConfigManager(context.applicationContext)
        functionalConfigManager.initializeIfNeeded()
        val modelConfigManager = ModelConfigManager(context.applicationContext)
        val mapping = functionalConfigManager.getConfigMappingForFunction(FunctionType.CHAT)
        val modelParameters = modelConfigManager.getModelParametersForConfig(mapping.configId)

        val sb = StringBuilder()
        val stream = service.sendMessage(
            context = context.applicationContext,
            chatHistory = listOf(
                PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt),
                PromptTurn(kind = PromptTurnKind.USER, content = userPrompt),
            ),
            modelParameters = modelParameters,
            enableThinking = false,
            stream = false,
            availableTools = null,
        )
        stream.collect { chunk -> sb.append(chunk) }

        val rawResponse = sb.toString().trim()
        val planJson = extractFirstJsonObject(rawResponse)
            ?: error("AI 未返回可解析的剪辑指令 JSON，请检查模型配置后重试")

        applyPlanJson(workspace, planJson)
    }

    internal fun buildProjectContextJson(project: MediaProject, playheadMs: Long): String {
        val root = JSONObject()
            .put("project_id", project.id)
            .put("name", project.name)
            .put("canvas_aspect", project.canvasAspect.name)
            .put("fps", project.fps)
            .put("resolution", project.resolution.label)
            .put("total_duration_ms", project.totalDurationMs)
            .put("playhead_ms", playheadMs)

        val spans = project.mainTrackSpans()
        val clipsArr = JSONArray()
        spans.forEach { span ->
            val c = span.clip
            clipsArr.put(
                JSONObject()
                    .put("clip_id", c.id)
                    .put("name", c.displayName)
                    .put("type", c.mediaType.name)
                    .put("timeline_start_ms", span.startMs)
                    .put("timeline_end_ms", span.endMs)
                    .put("source_duration_ms", c.sourceDurationMs)
                    .put("trim_start_ms", c.trimStartMs)
                    .put("trim_end_ms", c.trimEndMs)
                    .put("speed", c.speed.toDouble())
                    .put("volume", c.volume.toDouble())
                    .put("muted", c.muted)
                    .put("filter", c.filterPreset.name)
                    .put("transition_out", c.transitionOut.name),
            )
        }
        root.put("video_clips", clipsArr)

        val audioArr = JSONArray()
        project.audioClips.forEach { a ->
            audioArr.put(
                JSONObject()
                    .put("audio_id", a.id)
                    .put("name", a.displayName)
                    .put("timeline_start_ms", a.timelineStartMs)
                    .put("timeline_end_ms", a.timelineEndMs)
                    .put("volume", a.volume.toDouble())
                    .put("muted", a.muted),
            )
        }
        root.put("audio_clips", audioArr)

        val textArr = JSONArray()
        project.textOverlays.forEach { t ->
            textArr.put(
                JSONObject()
                    .put("text_id", t.id)
                    .put("text", t.text)
                    .put("start_ms", t.timelineStartMs)
                    .put("end_ms", t.timelineEndMs)
                    .put("is_subtitle", t.isSubtitle),
            )
        }
        root.put("text_overlays", textArr)
        return root.toString(2)
    }

    internal fun applyPlanJson(workspace: MediaStudioWorkspace, plan: JSONObject): String {
        val actions = plan.optJSONArray("actions") ?: JSONArray()
        var appliedCount = 0
        for (i in 0 until actions.length()) {
            val action = actions.optJSONObject(i) ?: continue
            if (applySingleAction(workspace, action)) {
                appliedCount++
            }
        }
        val aiSummary = plan.optString("summary").trim()
        return when {
            aiSummary.isNotBlank() && appliedCount > 0 -> "$aiSummary（已执行 $appliedCount 项操作）"
            appliedCount > 0 -> "AI 协同已执行 $appliedCount 项时间轴编辑"
            aiSummary.isNotBlank() -> aiSummary
            else -> "AI 未生成可执行的剪辑动作"
        }
    }

    private fun applySingleAction(workspace: MediaStudioWorkspace, action: JSONObject): Boolean {
        return when (action.optString("type").trim().lowercase()) {
            "set_canvas" -> {
                workspace.updateCanvas(
                    aspect = CanvasAspectRatio.fromWire(action.optString("aspect").takeIf { it.isNotBlank() }),
                    blurBackground = if (action.has("blur_background")) action.optBoolean("blur_background") else null,
                    fps = if (action.has("fps")) action.optInt("fps") else null,
                    resolution = ExportResolution.fromWire(action.optString("resolution").takeIf { it.isNotBlank() }),
                    actor = CollabActor.AI,
                )
                true
            }
            "set_filter_all" -> {
                val preset = FilterPreset.fromWire(action.optString("preset")) ?: return false
                val intensity = action.optDouble("intensity", 0.85).toFloat()
                workspace.applyFilterToAllClips(preset, intensity, actor = CollabActor.AI)
                true
            }
            "set_transition_all" -> {
                val transition = ClipTransition.fromWire(action.optString("transition")) ?: return false
                val dur = action.optLong("duration_ms", 500L)
                workspace.applyTransitionToAllClips(transition, dur, actor = CollabActor.AI)
                true
            }
            "edit_clip" -> {
                val clipId = action.optString("clip_id").takeIf { it.isNotBlank() }
                    ?: workspace.state.value.activeProject.videoClips.firstOrNull()?.id
                    ?: return false
                workspace.updateVideoClip(clipId, actor = CollabActor.AI, summary = "AI 调整片段参数") { clip ->
                    var updated = clip
                    if (action.has("trim_start_ms") || action.has("trim_end_ms")) {
                        val s = action.optLong("trim_start_ms", clip.trimStartMs).coerceIn(0L, (clip.sourceDurationMs - 200L).coerceAtLeast(0L))
                        val e = action.optLong("trim_end_ms", clip.trimEndMs).coerceIn(s + 200L, clip.sourceDurationMs.coerceAtLeast(200L))
                        updated = updated.copy(trimStartMs = s, trimEndMs = e)
                    }
                    if (action.has("speed")) updated = updated.copy(speed = action.optDouble("speed", clip.speed.toDouble()).toFloat().coerceIn(0.25f, 4f))
                    if (action.has("reverse")) updated = updated.copy(reverse = action.optBoolean("reverse"))
                    if (action.has("volume")) updated = updated.copy(volume = action.optDouble("volume", clip.volume.toDouble()).toFloat().coerceIn(0f, 2f))
                    if (action.has("muted")) updated = updated.copy(muted = action.optBoolean("muted"))
                    FilterPreset.fromWire(action.optString("filter_preset").takeIf { it.isNotBlank() })?.let {
                        updated = updated.copy(filterPreset = it)
                    }
                    if (action.has("filter_intensity")) {
                        updated = updated.copy(filterIntensity = action.optDouble("filter_intensity", 0.85).toFloat().coerceIn(0f, 1f))
                    }
                    val g = updated.colorGrade
                    updated = updated.copy(
                        colorGrade = g.copy(
                            brightness = if (action.has("brightness")) action.optDouble("brightness").toFloat() else g.brightness,
                            contrast = if (action.has("contrast")) action.optDouble("contrast").toFloat() else g.contrast,
                            saturation = if (action.has("saturation")) action.optDouble("saturation").toFloat() else g.saturation,
                            temperature = if (action.has("temperature")) action.optDouble("temperature").toFloat() else g.temperature,
                            vignette = if (action.has("vignette")) action.optDouble("vignette").toFloat() else g.vignette,
                            sharpen = if (action.has("sharpen")) action.optDouble("sharpen").toFloat() else g.sharpen,
                        ).clamped(),
                    )
                    val tr = updated.transform
                    updated = updated.copy(
                        transform = tr.copy(
                            rotationDegrees = if (action.has("rotation")) action.optInt("rotation") else tr.rotationDegrees,
                            flipHorizontal = if (action.has("flip_h")) action.optBoolean("flip_h") else tr.flipHorizontal,
                        ).normalized(),
                    )
                    ClipTransition.fromWire(action.optString("transition_out").takeIf { it.isNotBlank() })?.let {
                        updated = updated.copy(
                            transitionOut = it,
                            transitionDurationMs = action.optLong("transition_duration_ms", updated.transitionDurationMs).coerceIn(200L, 2_000L),
                        )
                    }
                    updated
                }
                true
            }
            "split_clip" -> {
                val clipId = action.optString("clip_id").takeIf { it.isNotBlank() }
                    ?: workspace.state.value.activeProject.videoClips.firstOrNull()?.id
                    ?: return false
                val atMs = action.optLong("at_source_ms", -1L)
                if (atMs <= 0L) return false
                workspace.splitVideoClipAtSourcePosition(clipId, atMs, actor = CollabActor.AI) != null
            }
            "delete_clip" -> {
                val clipId = action.optString("clip_id").takeIf { it.isNotBlank() } ?: return false
                workspace.deleteVideoClip(clipId, actor = CollabActor.AI)
                true
            }
            "add_text" -> {
                val text = action.optString("text").trim()
                if (text.isBlank()) return false
                val preset = TextStylePreset.fromWire(action.optString("style")) ?: TextStylePreset.TITLE_CINEMA
                val anim = TextAnimation.fromWire(action.optString("animation")) ?: TextAnimation.FADE
                val startMs = action.optLong("start_ms", 0L).coerceAtLeast(0L)
                val endMs = action.optLong("end_ms", startMs + 3_000L).coerceAtLeast(startMs + 300L)
                val isSubtitle = action.optBoolean("is_subtitle", false)
                workspace.addTextOverlay(
                    TextOverlayItem(
                        text = text,
                        timelineStartMs = startMs,
                        timelineEndMs = endMs,
                        normalizedX = action.optDouble("x", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                        normalizedY = action.optDouble("y", if (isSubtitle) 0.85 else 0.45).toFloat().coerceIn(0.08f, 0.94f),
                        fontSizeSp = action.optDouble("font_size", if (isSubtitle) 34.0 else 44.0).toFloat().coerceIn(18f, 96f),
                        stylePreset = preset,
                        textColorArgb = preset.textColorArgb,
                        strokeColorArgb = preset.strokeColorArgb,
                        strokeWidthPx = preset.strokeWidthPx,
                        backgroundColorArgb = preset.backgroundColorArgb,
                        bold = preset.bold,
                        animation = anim,
                        isSubtitle = isSubtitle,
                    ),
                    actor = CollabActor.AI,
                )
                true
            }
            "edit_audio" -> {
                val audioId = action.optString("audio_id").takeIf { it.isNotBlank() }
                    ?: workspace.state.value.activeProject.audioClips.firstOrNull()?.id
                    ?: return false
                workspace.updateAudioClip(audioId, actor = CollabActor.AI, summary = "AI 调整音频轨道") { a ->
                    a.copy(
                        volume = if (action.has("volume")) action.optDouble("volume").toFloat().coerceIn(0f, 2f) else a.volume,
                        muted = if (action.has("muted")) action.optBoolean("muted") else a.muted,
                        fadeInMs = if (action.has("fade_in_ms")) action.optLong("fade_in_ms").coerceIn(0L, 5_000L) else a.fadeInMs,
                        fadeOutMs = if (action.has("fade_out_ms")) action.optLong("fade_out_ms").coerceIn(0L, 5_000L) else a.fadeOutMs,
                        voiceEnhance = if (action.has("voice_enhance")) action.optBoolean("voice_enhance") else a.voiceEnhance,
                        loudnessNormalize = if (action.has("loudness_normalize")) action.optBoolean("loudness_normalize") else a.loudnessNormalize,
                    )
                }
                true
            }
            "add_marker" -> {
                workspace.addMarker(
                    positionMs = action.optLong("position_ms", 0L),
                    label = action.optString("label", "AI 标记"),
                    kind = "ai",
                    actor = CollabActor.AI,
                )
                true
            }
            "smart_remove_silences" -> {
                workspace.runSmartRemoveSilences(actor = CollabActor.AI)
                true
            }
            "smart_scene_detect" -> {
                workspace.runSmartSceneDetect(autoSplit = action.optBoolean("auto_split", false), actor = CollabActor.AI)
                true
            }
            "smart_beat_detect" -> {
                workspace.runSmartBeatDetect(actor = CollabActor.AI)
                true
            }
            "auto_subtitles" -> {
                workspace.runAutoSubtitles(language = action.optString("language", "zh"), actor = CollabActor.AI)
                true
            }
            else -> false
        }
    }

    internal fun extractFirstJsonObject(text: String): JSONObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { JSONObject(text.substring(start, end + 1)) }.getOrNull()
    }
}
