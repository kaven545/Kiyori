package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.tools.builtin.standard.StandardMediaStudioTools
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaStudioWorkspaceAndToolsTest {

    private fun newWorkspace(): MediaStudioWorkspace {
        val dir = Files.createTempDirectory("kiyori-media-studio-test").toFile()
        dir.deleteOnExit()
        return MediaStudioWorkspace(
            appContext = null,
            persistence = MediaStudioPersistence(dir),
            probeOverride = { path ->
                ProbedMediaInfo(
                    path = path,
                    displayName = java.io.File(path).name,
                    mediaType = MediaAssetType.VIDEO,
                    durationMs = 8_000L,
                    width = 1920,
                    height = 1080,
                    hasAudio = true,
                )
            },
        )
    }

    @Test
    fun `workspace supports full timeline editing, persistence, undo and redo`() = runTest {
        val ws = newWorkspace()
        val proj = ws.createProject(name = "旅拍剪辑", aspectRatio = CanvasAspectRatio.RATIO_16_9)
        assertEquals("旅拍剪辑", ws.state.value.activeProject.name)

        val clip = ws.importLocalFileToMainTrack("/tmp/demo.mp4")
        assertEquals(1, ws.state.value.activeProject.videoClips.size)
        assertTrue(ws.state.value.canUndo)

        val split = ws.splitVideoClipAtSourcePosition(clip.id, 3_500L)
        assertNotNull(split)
        assertEquals(2, ws.state.value.activeProject.videoClips.size)

        ws.applyFilterToAllClips(FilterPreset.WARM_SUNSET, 0.9f)
        assertTrue(ws.state.value.activeProject.videoClips.all { it.filterPreset == FilterPreset.WARM_SUNSET })

        ws.separateAudioFromClip(split!!.first.id)
        assertEquals(1, ws.state.value.activeProject.audioClips.size)
        assertTrue(ws.state.value.activeProject.videoClips[0].audioSeparated)

        assertTrue(ws.undo())
        assertEquals(0, ws.state.value.activeProject.audioClips.size)
        assertTrue(ws.redo())
        assertEquals(1, ws.state.value.activeProject.audioClips.size)

        // Reload from disk via openProject
        val reloaded = ws.openProject(proj.id)
        assertNotNull(reloaded)
        assertEquals(2, reloaded!!.videoClips.size)
        assertEquals(1, reloaded.audioClips.size)
    }

    @Test
    fun `StandardMediaStudioTools collaborates on the exact same live workspace`() = runTest {
        val ws = newWorkspace()
        val tools = StandardMediaStudioTools { ws }

        suspend fun call(json: JSONObject) = tools.execute(
            AITool("media_studio", listOf(ToolParameter("request", json.toString()))),
        )

        val created = call(JSONObject().put("action", "create_project").put("name", "人机协同测试").put("aspect", "9:16"))
        assertTrue(created.success)
        assertEquals("人机协同测试", ws.state.value.activeProject.name)
        assertEquals(CanvasAspectRatio.RATIO_9_16, ws.state.value.activeProject.canvasAspect)

        // Human adds clip; AI inspects and edits it
        val clip = ws.importLocalFileToMainTrack("/tmp/scene.mp4", actor = CollabActor.HUMAN)

        val stateRes = call(JSONObject().put("action", "get_state"))
        assertTrue(stateRes.success)
        val stateJson = JSONObject(stateRes.result.toString())
        assertEquals(1, stateJson.getJSONArray("video_clips").length())

        val editRes = call(
            JSONObject()
                .put("action", "edit_clip")
                .put("clip_id", clip.id)
                .put("speed", 1.5)
                .put("filter_preset", "CINEMATIC")
                .put("transition_out", "FADE"),
        )
        assertTrue(editRes.success)
        val edited = ws.state.value.activeProject.videoClips.single()
        assertEquals(1.5f, edited.speed, 0.01f)
        assertEquals(FilterPreset.CINEMATIC, edited.filterPreset)
        assertEquals(ClipTransition.FADE, edited.transitionOut)

        val textRes = call(
            JSONObject()
                .put("action", "add_text")
                .put("text", "AI 添加的片头")
                .put("start_ms", 0)
                .put("end_ms", 2500)
                .put("style", "TITLE_CINEMA"),
        )
        assertTrue(textRes.success)
        assertEquals(1, ws.state.value.activeProject.textOverlays.size)

        // Verify collab events captured both HUMAN and AI actors
        assertTrue(ws.state.value.collabEvents.any { it.actor == CollabActor.HUMAN })
        assertTrue(ws.state.value.collabEvents.any { it.actor == CollabActor.AI })

        // Verify invalid action fails cleanly
        val bad = call(JSONObject().put("action", "unknown_op"))
        assertFalse(bad.success)
        assertTrue(bad.error.orEmpty().contains("INVALID_ARGUMENT"))
    }

    @Test
    fun `MediaAiCopilotEngine applies structured JSON editing plan atomically`() = runTest {
        val ws = newWorkspace()
        ws.createProject("AI 计划测试")
        val clip = ws.importLocalFileToMainTrack("/tmp/vlog.mp4")

        val plan = JSONObject(
            """
            {
              "summary": "已设置竖屏并套用日落暖调滤镜与片头标题",
              "actions": [
                {"type": "set_canvas", "aspect": "9:16", "blur_background": true},
                {"type": "set_filter_all", "preset": "WARM_SUNSET", "intensity": 0.8},
                {"type": "edit_clip", "clip_id": "${clip.id}", "speed": 1.25},
                {"type": "add_text", "text": "周末海边", "start_ms": 0, "end_ms": 3000, "style": "VLOG_YELLOW"}
              ]
            }
            """.trimIndent(),
        )
        val summary = MediaAiCopilotEngine.applyPlanJson(ws, plan)
        assertTrue(summary.contains("4 项操作"))
        assertEquals(CanvasAspectRatio.RATIO_9_16, ws.state.value.activeProject.canvasAspect)
        assertTrue(ws.state.value.activeProject.canvasBlurBackground)
        assertEquals(FilterPreset.WARM_SUNSET, ws.state.value.activeProject.videoClips.single().filterPreset)
        assertEquals(1.25f, ws.state.value.activeProject.videoClips.single().speed, 0.01f)
        assertEquals("周末海边", ws.state.value.activeProject.textOverlays.single().text)
    }

    @Test
    fun `gesture undo batching, seek generation, frame stepping, mute toggle, audio split, and crop preset work`() = runTest {
        val ws = newWorkspace()
        ws.createProject("精剪交互测试", aspectRatio = CanvasAspectRatio.RATIO_16_9, fps = 30)
        val clip = ws.importLocalFileToMainTrack("/tmp/clip1.mp4")

        // Gesture batching collapses multiple live drag updates into a single undo entry
        val initialUndoCount = ws.state.value.undoCount
        ws.beginGestureEdit()
        ws.updateVideoClip(clip.id, recordUndo = false) { it.copy(volume = 0.6f) }
        ws.updateVideoClip(clip.id, recordUndo = false) { it.copy(volume = 0.4f) }
        ws.updateVideoClip(clip.id, recordUndo = false) { it.copy(volume = 0.3f) }
        assertEquals(initialUndoCount, ws.state.value.undoCount)
        ws.commitGestureEdit("调整音量")
        assertEquals(initialUndoCount + 1, ws.state.value.undoCount)
        assertEquals(0.3f, ws.state.value.activeProject.videoClips.single().volume, 0.01f)
        assertTrue(ws.undo())
        assertEquals(1.0f, ws.state.value.activeProject.videoClips.single().volume, 0.01f)

        // User seek bumps seekGeneration; playback sync does not
        val genBefore = ws.state.value.seekGeneration
        ws.syncPlayheadFromPlayback(1_000L)
        assertEquals(genBefore, ws.state.value.seekGeneration)
        ws.seekTo(2_000L)
        assertEquals(genBefore + 1L, ws.state.value.seekGeneration)
        ws.stepFrames(1)
        assertEquals(2_033L, ws.state.value.playheadMs)
        assertEquals("00:02:00", formatFrameTimecodeMs(2_033L, 30))

        // Mute main track toggle & crop preset
        ws.toggleMuteAllMainTrack()
        assertTrue(ws.state.value.activeProject.videoClips.single().muted)
        ws.toggleMuteAllMainTrack()
        assertFalse(ws.state.value.activeProject.videoClips.single().muted)

        ws.applyCropPreset(clip.id, 1f, 1f)
        assertNotNull(ws.state.value.activeProject.videoClips.single().transform.crop)
        ws.resetClipTransform(clip.id)
        assertEquals(null, ws.state.value.activeProject.videoClips.single().transform.crop)

        // Audio split at playhead
        val audio = ws.importLocalFileToAudioTrack("/tmp/bgm.mp3", timelineStartMs = 0L)
        ws.seekTo(3_000L)
        val audioSplit = ws.splitAudioClipAtPlayhead(audio.id)
        assertNotNull(audioSplit)
        assertEquals(2, ws.state.value.activeProject.audioClips.size)
        assertEquals(3_000L, ws.state.value.activeProject.audioClips[1].timelineStartMs)
    }
}
