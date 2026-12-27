package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.tools.builtin.standard.StandardMediaStudioTools
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock

class MediaStudioWorkspaceAndToolsTest {

    private fun TestScope.withExportWorkspace(
        runner: suspend (String, (ExportProgressState) -> Unit) -> ExportResult,
    ): MediaStudioWorkspace {
        val dir = Files.createTempDirectory("studio-export-test").toFile()
        dir.deleteOnExit()
        return MediaStudioWorkspace(
            appContext = mock<android.content.Context>(),
            persistence = MediaStudioPersistence(dir),
            exportDispatcher = StandardTestDispatcher(testScheduler),
            exportRunner = { _, _, _, _, id, progress -> runner(id, progress) },
        )
    }

    @Test
    fun `UI and tool cancellation before the first dispatch settle and permit another export`() = runTest {
        var starts = 0
        val result = ExportResult("ready.mp4", 10L, 20L, "")
        val ws = withExportWorkspace { _, _ -> starts++; result }
        assertTrue(ws.startExport())
        val first = ws.state.value.exportState.jobId
        assertFalse(ws.startExport())
        ws.cancelExport()
        ws.cancelExport()
        testScheduler.runCurrent()
        assertEquals(ExportPhase.CANCELLED, ws.state.value.exportState.phase)
        assertEquals(first, ws.state.value.exportState.jobId)
        ws.resetExportState()
        assertEquals(ExportPhase.IDLE, ws.state.value.exportState.phase)

        val waiting = async(start = CoroutineStart.UNDISPATCHED) { ws.exportBlockingForTool(ExportSettings()) }
        val second = ws.state.value.exportState.jobId
        assertTrue(second != null && second != first)
        ws.cancelExport()
        testScheduler.runCurrent()
        assertTrue(waiting.isCompleted)
        assertTrue(waiting.isCancelled)
        assertEquals(ExportPhase.CANCELLED, ws.state.value.exportState.phase)
        assertEquals(second, ws.state.value.exportState.jobId)
        assertEquals(0, starts)
        assertEquals(result, ws.exportBlockingForTool(ExportSettings()))
        assertEquals(1, starts)
        assertEquals(ExportPhase.COMPLETED, ws.state.value.exportState.phase)
    }

    @Test
    fun `a confirmed output survives cancellation on return and late progress cannot affect its successor`() = runTest {
        var late: ((ExportProgressState) -> Unit)? = null
        val confirmed = ExportResult("ready.srt", 7L, 18L, "", "SRT")
        val ws = withExportWorkspace { id, progress ->
            if (late == null) {
                late = progress
                progress(ExportProgressState(
                    phase = ExportPhase.COMPLETED, progress = 1f, jobId = id,
                    outputPath = confirmed.outputPath, outputSizeBytes = confirmed.sizeBytes,
                    elapsedMs = confirmed.elapsedMs, probeSummary = confirmed.probeSummary,
                ))
                throw CancellationException("cancelled returning to the caller")
            }
            throw IllegalStateException("render interrupted")
        }
        assertEquals(confirmed, ws.exportBlockingForTool(ExportSettings(format = ExportFormat.SRT)))
        assertEquals(confirmed.outputPath, ws.state.value.exportState.outputPath)
        assertEquals(ExportPhase.COMPLETED, ws.state.value.exportState.phase)
        val events = ws.state.value.collabEvents
        assertEquals(1, events.size)
        assertTrue(ws.startExport())
        val next = ws.state.value.exportState
        requireNotNull(late).invoke(ExportProgressState(phase = ExportPhase.RENDERING))
        assertEquals(next, ws.state.value.exportState)
        testScheduler.runCurrent()
        assertEquals(next.jobId, ws.state.value.exportState.jobId)
        assertEquals(ExportPhase.FAILED, ws.state.value.exportState.phase)
        assertEquals("render interrupted", ws.state.value.exportState.errorMessage)
        assertEquals(events, ws.state.value.collabEvents)
    }

    @Test
    fun `cancelling a tool waiter alone leaves the workspace in charge of the export`() = runTest {
        val ws = withExportWorkspace { _, _ -> ExportResult("ready.mp4", 1L, 1L, "") }
        val waiting = async(start = CoroutineStart.UNDISPATCHED) { ws.exportBlockingForTool(ExportSettings()) }
        waiting.cancel()
        assertFalse(ws.startExport())
        testScheduler.runCurrent()
        assertTrue(waiting.isCancelled)
        assertEquals(ExportPhase.COMPLETED, ws.state.value.exportState.phase)
        assertEquals("ready.mp4", ws.state.value.exportState.outputPath)
    }

    private fun newWorkspace(dirOverride: File? = null): Pair<MediaStudioWorkspace, File> {
        val dir = dirOverride ?: Files.createTempDirectory("kiyori-media-studio-test").toFile()
        dir.deleteOnExit()
        val ws = MediaStudioWorkspace(
            appContext = null,
            persistence = MediaStudioPersistence(dir),
            probeOverride = { path ->
                val isImg = path.endsWith(".png") || path.endsWith(".jpg")
                ProbedMediaInfo(
                    path = path,
                    displayName = File(path).name,
                    mediaType = if (isImg) MediaAssetType.IMAGE else MediaAssetType.VIDEO,
                    durationMs = if (isImg) 4_000L else 8_000L,
                    width = 1920,
                    height = 1080,
                    hasAudio = !isImg,
                )
            },
        )
        return ws to dir
    }

    @Test
    fun `workspace supports full timeline editing, persistence, undo and redo`() = runTest {
        val (ws, _) = newWorkspace()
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

        val separated = ws.separateAudioFromClip(split!!.first.id)
        assertNotNull(separated)
        assertEquals(1, ws.state.value.activeProject.audioClips.size)
        assertTrue(ws.state.value.activeProject.videoClips[0].audioSeparated)
        assertNotNull(ws.state.value.activeProject.videoClips[0].linkGroupId)
        // Duplicate separation rejected at workspace layer (F19)
        assertNull(ws.separateAudioFromClip(split.first.id))

        assertTrue(ws.undo())
        assertEquals(0, ws.state.value.activeProject.audioClips.size)
        assertTrue(ws.redo())
        assertEquals(1, ws.state.value.activeProject.audioClips.size)

        val reloaded = ws.openProject(proj.id)
        assertNotNull(reloaded)
        assertEquals(2, reloaded!!.videoClips.size)
        assertEquals(1, reloaded.audioClips.size)
    }

    @Test
    fun `F18 reverse split orders segments TrimEnd-to-Split then Split-to-TrimStart and preserves only outer effects`() = runTest {
        val (ws, _) = newWorkspace()
        ws.createProject("倒放分割测试")
        val clip = ws.importLocalFileToMainTrack("/tmp/rev.mp4")
        ws.updateVideoClip(clip.id) {
            it.copy(
                trimStartMs = 0L,
                trimEndMs = 8_000L,
                reverse = true,
                fadeInMs = 400L,
                fadeOutMs = 600L,
                transitionOut = ClipTransition.FADE,
                transitionDurationMs = 500L,
            )
        }
        val pair = ws.splitVideoClipAtSourcePosition(clip.id, 6_000L)
        assertNotNull(pair)
        val (first, second) = pair!!
        // Playing in reverse (8->0), splitting at 6 means timeline plays 8->6 FIRST, then 6->0 SECOND!
        assertEquals(6_000L, first.trimStartMs)
        assertEquals(8_000L, first.trimEndMs)
        assertEquals(0L, second.trimStartMs)
        assertEquals(6_000L, second.trimEndMs)
        // Internal boundary must not inherit outgoing transition or fades
        assertEquals(ClipTransition.NONE, first.transitionOut)
        assertEquals(400L, first.fadeInMs)
        assertEquals(0L, first.fadeOutMs)
        assertEquals(0L, second.fadeInMs)
        assertEquals(600L, second.fadeOutMs)
        assertEquals(ClipTransition.FADE, second.transitionOut)
    }

    @Test
    fun `F19 separated audio preserves 0_25x-4x speed, reverse, fades, links, and supports restoreOriginalAudio`() = runTest {
        val (ws, _) = newWorkspace()
        ws.createProject("音画分离测试")
        val clip = ws.importLocalFileToMainTrack("/tmp/fast.mp4")
        ws.updateVideoClip(clip.id) { it.copy(speed = 3.5f, reverse = true, fadeInMs = 300L, fadeOutMs = 500L) }
        val audio = ws.separateAudioFromClip(clip.id)
        assertNotNull(audio)
        assertEquals(3.5f, audio!!.safeSpeed, 0.01f)
        assertTrue(audio.reverse)
        assertEquals(300L, audio.fadeInMs)
        assertEquals(500L, audio.fadeOutMs)
        assertEquals(ws.state.value.activeProject.videoClips.single().linkGroupId, audio.linkGroupId)

        ws.restoreOriginalAudioForClip(clip.id)
        assertFalse(ws.state.value.activeProject.videoClips.single().audioSeparated)
        assertEquals(0, ws.state.value.activeProject.audioClips.size)
    }

    @Test
    fun `F21 exact frame stepping has zero drift at 30fps and image duration extends past 4s`() = runTest {
        val (ws, _) = newWorkspace()
        val proj = ws.createProject("帧精度与图片时长测试", fps = 30)
        val img = ws.importLocalFileToMainTrack("/tmp/photo.png")
        assertEquals(MediaAssetType.IMAGE, img.mediaType)
        assertEquals(4_000L, ws.state.value.activeProject.totalDurationMs)

        // Extend image duration to 30 seconds -> must NOT clamp back to 4s
        ws.trimVideoClip(img.id, 0L, 30_000L)
        assertEquals(30_000L, ws.state.value.activeProject.totalDurationMs)
        val reopened = ws.openProject(proj.id)
        assertEquals(30_000L, reopened!!.totalDurationMs)

        // Step 30 frames at 30fps from 0 -> exact 1000ms (00:01:00), zero drift!
        ws.seekTo(0L)
        repeat(30) { ws.stepFrames(1) }
        assertEquals(1_000L, ws.state.value.playheadMs)
        assertEquals("00:01:00", formatFrameTimecodeMs(ws.state.value.playheadMs, 30))

        ws.seekTo(2_000L)
        ws.stepFrames(1)
        assertEquals(2_033L, ws.state.value.playheadMs)
        assertEquals("00:02:01", formatFrameTimecodeMs(ws.state.value.playheadMs, 30))
    }

    @Test
    fun `F12 F13 F14 F15 concurrent writes, project isolation, tombstone delete, and backup recovery work`() = runTest {
        val (ws, dir) = newWorkspace()
        val projA = ws.createProject("工程A")
        val clipA = ws.importLocalFileToMainTrack("/tmp/a.mp4")

        // F12: Concurrent mutations lose zero updates
        withContext(Dispatchers.Default) {
            (1..20).map { i ->
                async { ws.addMarker(positionMs = i * 100L, label = "M$i") }
            }.awaitAll()
        }
        assertEquals(20, ws.state.value.activeProject.markers.size)

        // F13: Async mutation targeting Project A after switching to Project B must NOT write to Project B
        val projB = ws.createProject("工程B")
        val conflict = ws.applyBatchTransaction(
            actor = CollabActor.AI,
            summary = "来自工程A的迟到任务",
            expectedProjectId = projA.id,
        ) { p -> p.copy(name = "被污染的名称") }
        assertFalse(conflict.changed)
        assertNotNull(conflict.conflictReason)
        assertEquals("工程B", ws.state.value.activeProject.name)

        // F14: Debounced drag -> immediate delete -> wait > 400ms must NOT resurrect deleted draft
        ws.beginGestureEdit()
        ws.updateCanvas(blurBackground = true)
        ws.deleteProject(projB.id)
        withContext(Dispatchers.IO) { delay(420L) }
        assertNull("Deleted project must never be resurrected by late debounced save", MediaStudioPersistence(dir).loadProject(projB.id))

        // F15: Corrupted primary JSON surfaces in diagnostics and recovers from .bak
        ws.openProject(projA.id)
        ws.renameProject("工程A-最新合法版")
        val primaryFile = File(dir, "${projA.id}.json")
        val backupFile = File(dir, "${projA.id}.json.bak")
        assertTrue(primaryFile.isFile)
        assertTrue(backupFile.isFile)
        primaryFile.writeText("{ broken json !!!", Charsets.UTF_8)
        ws.refreshProjects()
        assertTrue("Corrupted file must be visible in diagnostics", ws.state.value.corruptedProjects.any { it.id == projA.id })
        assertTrue(ws.recoverCorruptedProject(projA.id))
        assertEquals(projA.id, ws.state.value.activeProject.id)
    }

    @Test
    fun `F24 MediaAiCopilotEngine executes atomically as 1 undo step and rolls back completely on invalid action`() = runTest {
        val (ws, _) = newWorkspace()
        ws.createProject("AI 事务测试")
        val clip = ws.importLocalFileToMainTrack("/tmp/vlog.mp4")
        val undoBefore = ws.state.value.undoCount

        // Valid multi-action plan -> EXACTLY ONE Undo entry!
        val validPlan = JSONObject(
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
        val report = MediaAiCopilotEngine.applyPlanSyncDetailed(ws, validPlan)
        assertTrue(report.succeeded)
        assertEquals(4, report.appliedSyncCount)
        assertEquals("Entire AI plan must consume exactly 1 undo step", undoBefore + 1, ws.state.value.undoCount)
        assertEquals(CanvasAspectRatio.RATIO_9_16, ws.state.value.activeProject.canvasAspect)
        assertEquals("周末海边", ws.state.value.activeProject.textOverlays.single().text)

        // Single undo reverts ALL 4 actions together
        assertTrue(ws.undo())
        assertEquals(CanvasAspectRatio.RATIO_16_9, ws.state.value.activeProject.canvasAspect)
        assertEquals(0, ws.state.value.activeProject.textOverlays.size)

        // Invalid second action must roll back first action completely (ZERO partial state!)
        val revBeforeBad = ws.state.value.activeProject.revision
        val badPlan = JSONObject(
            """
            {
              "summary": "假装成功",
              "actions": [
                {"type": "set_canvas", "aspect": "1:1"},
                {"type": "edit_clip", "clip_id": "non_existent_clip", "speed": 2.0}
              ]
            }
            """.trimIndent(),
        )
        val badReport = MediaAiCopilotEngine.applyPlanSyncDetailed(ws, badPlan)
        assertFalse(badReport.succeeded)
        assertEquals(0, badReport.appliedSyncCount)
        assertEquals(CanvasAspectRatio.RATIO_16_9, ws.state.value.activeProject.canvasAspect)
        assertEquals(revBeforeBad, ws.state.value.activeProject.revision)

        // Empty action plan must NOT return fake model summary as success
        val emptyPlan = JSONObject("""{"summary":"我已经全部剪完了！","actions":[]}""")
        val emptyReport = MediaAiCopilotEngine.applyPlanSyncDetailed(ws, emptyPlan)
        assertFalse(emptyReport.succeeded)
        assertFalse(emptyReport.summaryText.contains("我已经全部剪完了"))
    }

    @Test
    fun `F25 StandardMediaStudioTools enforces schema v2 full readback, revision tracking, and strict validation`() = runTest {
        val (ws, _) = newWorkspace()
        val tools = StandardMediaStudioTools { ws }

        suspend fun call(json: JSONObject) = tools.execute(
            AITool("media_studio", listOf(ToolParameter("request", json.toString()))),
        )

        val created = call(JSONObject().put("action", "create_project").put("name", "人机协同测试").put("aspect", "9:16"))
        assertTrue(created.success)
        assertEquals(2, JSONObject(created.result.toString()).getInt("schema_version"))

        val clip = ws.importLocalFileToMainTrack("/tmp/scene.mp4", actor = CollabActor.HUMAN)

        // Edit clip including offset_x, transition_out, then independently update transition_duration_ms
        val editRes = call(
            JSONObject()
                .put("action", "edit_clip")
                .put("clip_id", clip.id)
                .put("speed", 1.5)
                .put("offset_x", 0.2)
                .put("filter_preset", "CINEMATIC")
                .put("transition_out", "FADE"),
        )
        assertTrue(editRes.success)
        val editJson = JSONObject(editRes.result.toString())
        assertTrue(editJson.getBoolean("changed"))
        assertTrue(editJson.getLong("new_revision") > editJson.getLong("base_revision"))

        val durOnlyRes = call(
            JSONObject()
                .put("action", "edit_clip")
                .put("clip_id", clip.id)
                .put("transition_duration_ms", 900),
        )
        assertTrue(durOnlyRes.success)
        assertEquals(900L, ws.state.value.activeProject.videoClips.single().transitionDurationMs)

        // Full get_state readback includes transform, color_grade, track_states, revision
        val stateRes = call(JSONObject().put("action", "get_state"))
        assertTrue(stateRes.success)
        val stateJson = JSONObject(stateRes.result.toString())
        val clipJson = stateJson.getJSONArray("video_clips").getJSONObject(0)
        assertEquals(0.2, clipJson.getJSONObject("transform").getDouble("offset_x"), 0.01)
        assertTrue(clipJson.has("color_grade"))
        assertEquals(900L, clipJson.getLong("transition_duration_ms"))
        assertTrue(stateJson.has("track_states"))

        // Reject deleting non-existent clip with NOT_FOUND
        val badDel = call(JSONObject().put("action", "delete_clip").put("clip_id", "missing_id"))
        assertFalse(badDel.success)
        assertTrue(badDel.error.orEmpty().contains("NOT_FOUND"))

        // Add keyframe + set speed curve + set track state via tool protocol
        val kfRes = call(
            JSONObject()
                .put("action", "add_keyframe")
                .put("target_kind", "VIDEO_CLIP")
                .put("target_id", clip.id)
                .put("time_offset_ms", 1000)
                .put("property", "SCALE")
                .put("value", 1.4),
        )
        assertTrue(kfRes.success)
        assertEquals(1, ws.state.value.activeProject.videoClips.single().keyframes.size)

        val scRes = call(JSONObject().put("action", "set_speed_curve").put("clip_id", clip.id).put("preset", "HERO_TIME"))
        assertTrue(scRes.success)
        assertEquals(SpeedCurvePreset.HERO_TIME, ws.state.value.activeProject.videoClips.single().speedCurvePreset)

        val trackRes = call(JSONObject().put("action", "set_track_state").put("track", "V1").put("locked", true))
        assertTrue(trackRes.success)
        assertTrue(ws.state.value.activeProject.isTrackLocked(TrackId.V1))
    }
}
