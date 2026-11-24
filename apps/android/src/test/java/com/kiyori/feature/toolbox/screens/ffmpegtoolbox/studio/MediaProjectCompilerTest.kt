package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaProjectCompilerTest {

    @Test
    fun `atempo chain stays within FFmpeg valid 0_5 to 2_0 bounds`() {
        assertEquals("atempo=0.500,atempo=0.500", MediaProjectCompiler.buildAtempoChain(0.25f))
        assertEquals("atempo=2.000,atempo=2.000", MediaProjectCompiler.buildAtempoChain(4.0f))
        assertEquals("atempo=1.500", MediaProjectCompiler.buildAtempoChain(1.5f))
    }

    @Test
    fun `multi-clip project with transitions, PiP, text PNG, color, and BGM compiles with libopenh264`() {
        val clip1 = VideoClip(
            id = "c1",
            sourcePath = "/sdcard/a.mp4",
            displayName = "a.mp4",
            sourceDurationMs = 6_000L,
            trimStartMs = 1_000L,
            trimEndMs = 5_000L,
            speed = 2.0f,
            filterPreset = FilterPreset.CINEMATIC,
            colorGrade = ColorGrade(brightness = 0.08f, contrast = 1.15f, saturation = 1.2f, temperature = 0.6f, sharpen = 0.4f),
            transitionOut = ClipTransition.FADE,
            transitionDurationMs = 500L,
        )
        val clip2 = VideoClip(
            id = "c2",
            sourcePath = "/sdcard/b.png",
            displayName = "b.png",
            mediaType = MediaAssetType.IMAGE,
            sourceDurationMs = 3_000L,
            hasAudio = false,
            trimStartMs = 0L,
            trimEndMs = 3_000L,
        )
        val pip = OverlayClip(
            id = "p1",
            sourcePath = "/sdcard/logo.png",
            displayName = "logo.png",
            mediaType = MediaAssetType.IMAGE,
            timelineStartMs = 500L,
            trimEndMs = 2_000L,
            opacity = 0.8f,
            maskShape = LayerMaskShape.CIRCLE,
        )
        val bgm = AudioClip(
            id = "a1",
            sourcePath = "/sdcard/bgm.mp3",
            displayName = "bgm.mp3",
            sourceDurationMs = 10_000L,
            trimEndMs = 5_000L,
            timelineStartMs = 250L,
            volume = 0.6f,
            fadeInMs = 500L,
            fadeOutMs = 500L,
            voiceEnhance = true,
            loudnessNormalize = true,
        )
        val title = TextOverlayItem(
            id = "t1",
            text = "夏日旅拍",
            timelineStartMs = 0L,
            timelineEndMs = 2_500L,
            animation = TextAnimation.SLIDE_UP,
        )
        val project = MediaProject(
            name = "Test",
            canvasAspect = CanvasAspectRatio.RATIO_9_16,
            canvasBlurBackground = true,
            fps = 30,
            resolution = ExportResolution.P720,
            videoClips = listOf(clip1, clip2),
            overlayClips = listOf(pip),
            audioClips = listOf(bgm),
            textOverlays = listOf(title),
        )
        val renderedLayers = listOf(RenderedTextLayer(title, "/cache/overlay_0.png", 120, 300))

        val plan = MediaProjectCompiler.compile(
            project = project,
            settings = ExportSettings(format = ExportFormat.MP4, resolution = ExportResolution.P720, fps = 30, videoBitrateMbps = 6),
            outputPath = "/cache/out.mp4",
            renderedTextLayers = renderedLayers,
            progressFilePath = "/cache/prog.txt",
        )

        assertEquals(720, plan.outputWidth)
        assertEquals(1280, plan.outputHeight)
        // Expected duration = max(mainTrack 2000+3000-500=4500, bgm 250+5000=5250) = 5250ms (F05!)
        assertEquals(5_250L, plan.expectedDurationMs)
        assertTrue(plan.arguments.contains("libopenh264"))
        assertTrue(plan.arguments.contains("constrained_baseline"))
        assertTrue(plan.arguments.contains("yuv420p"))
        assertTrue(plan.arguments.contains("aac"))
        assertTrue(plan.arguments.contains("-progress"))
        assertFalse(plan.arguments.contains("libx264"))

        val graph = plan.arguments[plan.arguments.indexOf("-filter_complex") + 1]
        assertTrue(graph.contains("xfade=transition=fade"))
        assertTrue(graph.contains("settb=1/30"))
        assertTrue(graph.contains("acrossfade="))
        assertTrue(graph.contains("boxblur=20:5"))
        assertTrue(graph.contains("overlay=x=120"))
        assertTrue(graph.contains("adelay=250|250"))
        assertTrue(graph.contains("amix=inputs=2"))
        assertTrue(graph.contains("loudnorm="))
        assertTrue(graph.contains("[vtail]"))
        assertTrue(graph.contains("[atail]"))
    }

    @Test
    fun `F01 GIF export generates zero unconnected audio labels`() {
        val clip = VideoClip(
            sourcePath = "/sdcard/v.mp4",
            displayName = "v.mp4",
            sourceDurationMs = 4_000L,
            trimEndMs = 4_000L,
            hasAudio = true,
        )
        val bgm = AudioClip(sourcePath = "/sdcard/bgm.mp3", displayName = "bgm.mp3", sourceDurationMs = 4_000L, trimEndMs = 4_000L)
        val project = MediaProject(videoClips = listOf(clip), audioClips = listOf(bgm))

        val gifPlan = MediaProjectCompiler.compile(
            project = project,
            settings = ExportSettings(format = ExportFormat.GIF, fps = 30),
            outputPath = "/cache/out.gif",
        )
        val gifGraph = gifPlan.arguments[gifPlan.arguments.indexOf("-filter_complex") + 1]
        assertTrue(gifGraph.contains("palettegen"))
        assertTrue(gifGraph.contains("paletteuse"))
        assertTrue(gifPlan.arguments.contains("-an"))
        assertFalse("GIF graph must not contain audio chains", gifGraph.contains("[a0]"))
        assertFalse("GIF graph must not contain asetpts", gifGraph.contains("asetpts"))
        assertFalse("GIF graph must not contain amix", gifGraph.contains("amix"))
        assertFalse("GIF args must not include audio input file", gifPlan.arguments.contains("/sdcard/bgm.mp3"))
    }

    @Test
    fun `F02 F03 F04 three clips with concat then xfade share exact resolved overlap and timebase across MP4 and WAV`() {
        val c1 = VideoClip(id = "c1", sourcePath = "/tmp/1.mp4", displayName = "1.mp4", sourceDurationMs = 10_000L, trimEndMs = 10_000L)
        val c2 = VideoClip(
            id = "c2",
            sourcePath = "/tmp/2.mp4",
            displayName = "2.mp4",
            sourceDurationMs = 1_000L,
            trimEndMs = 1_000L,
            transitionOut = ClipTransition.FADE,
            transitionDurationMs = 2_000L,
        )
        val c3 = VideoClip(id = "c3", sourcePath = "/tmp/3.mp4", displayName = "3.mp4", sourceDurationMs = 10_000L, trimEndMs = 10_000L)
        val project = MediaProject(videoClips = listOf(c1, c2, c3), fps = 30)

        // Resolved overlap for c2->c3 is min(1000, 10000)*0.45 = 450ms -> total = 20550ms
        assertEquals(20_550L, project.totalDurationMs)

        val mp4Plan = MediaProjectCompiler.compile(project, ExportSettings(format = ExportFormat.MP4, fps = 30), "/tmp/out.mp4")
        val wavPlan = MediaProjectCompiler.compile(project, ExportSettings(format = ExportFormat.WAV), "/tmp/out.wav")
        assertEquals(20_550L, mp4Plan.expectedDurationMs)
        assertEquals(20_550L, wavPlan.expectedDurationMs)

        val mp4Graph = mp4Plan.arguments[mp4Plan.arguments.indexOf("-filter_complex") + 1]
        assertTrue(mp4Graph.contains("xfade=transition=fade:duration=0.450:offset=10.550"))
        assertTrue(mp4Graph.contains("settb=1/30"))

        val wavGraph = wavPlan.arguments[wavPlan.arguments.indexOf("-filter_complex") + 1]
        assertTrue("Audio-only WAV export must also apply acrossfade matching video", wavGraph.contains("acrossfade=d=0.450"))
    }

    @Test
    fun `F06 scale=1 offset changes compiler arguments and F11 preset mixer combines with temperature`() {
        val baseClip = VideoClip(sourcePath = "/tmp/v.mp4", displayName = "v.mp4", sourceDurationMs = 3_000L, trimEndMs = 3_000L)
        val shiftedClip = baseClip.copy(transform = ClipTransform(scale = 1.0f, offsetX = 0.25f, offsetY = -0.15f))

        val basePlan = MediaProjectCompiler.compile(MediaProject(videoClips = listOf(baseClip)), ExportSettings(), "/tmp/a.mp4")
        val shiftedPlan = MediaProjectCompiler.compile(MediaProject(videoClips = listOf(shiftedClip)), ExportSettings(), "/tmp/b.mp4")
        assertNotEquals(basePlan.arguments, shiftedPlan.arguments)
        val shiftedGraph = shiftedPlan.arguments[shiftedPlan.arguments.indexOf("-filter_complex") + 1]
        assertTrue(shiftedGraph.contains("(W-w)/2+480"))

        // F11: CINEMATIC preset + temperature must differ from CINEMATIC preset alone
        val cineNeutral = MediaRenderPlan.resolveColor(ColorGrade(temperature = 0f), FilterPreset.CINEMATIC, 1f)
        val cineWarm = MediaRenderPlan.resolveColor(ColorGrade(temperature = 0.8f), FilterPreset.CINEMATIC, 1f)
        assertTrue("Warm temperature must increase red channel even under CINEMATIC preset", cineWarm.rr > cineNeutral.rr + 0.05f)
        assertTrue("Warm temperature must decrease blue channel even under CINEMATIC preset", cineWarm.bb < cineNeutral.bb - 0.05f)
    }

    @Test
    fun `F26 aspect ratio 21_9 at 4K preserves exact aspect ratio and export spec matches GIF and WAV reality`() {
        val (w, h) = CanvasAspectRatio.RATIO_21_9.resolveDimensions(ExportResolution.P4K.shortSide)
        assertTrue("Max dimension must stay <= 4096", w <= 4096 && h <= 4096)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)
        val ratio = w.toDouble() / h.toDouble()
        assertEquals(21.0 / 9.0, ratio, 0.01)

        val proj = MediaProject(
            canvasAspect = CanvasAspectRatio.RATIO_16_9,
            videoClips = listOf(VideoClip(sourcePath = "/tmp/v.mp4", displayName = "v.mp4", sourceDurationMs = 10_000L, trimEndMs = 10_000L)),
        )
        val gifSpec = MediaRenderPlan.resolveEffectiveExportSpec(proj, ExportSettings(format = ExportFormat.GIF, resolution = ExportResolution.P1080, fps = 60))
        assertEquals(480, gifSpec.outputWidth)
        assertEquals(270, gifSpec.outputHeight)
        assertEquals(15, gifSpec.fps)

        val wavSpec = MediaRenderPlan.resolveEffectiveExportSpec(proj, ExportSettings(format = ExportFormat.WAV, audioBitrateKbps = 128))
        assertEquals(1536, wavSpec.audioBitrateKbps)
        assertTrue(wavSpec.estimatedSizeMb > 1.7)
    }

    @Test
    fun `Stage D speed curve mapping is reversible and sidechain ducking compiles cleanly`() {
        val pts = SpeedCurvePreset.HERO_TIME.defaultPoints()
        val tlDur = SpeedCurveMapper.computeTimelineDurationMs(10_000L, pts)
        assertTrue(tlDur in 4_000L..18_000L)
        val srcAtEnd = SpeedCurveMapper.mapTimelineToSourceMs(tlDur, 10_000L, pts)
        assertTrue("End of speed curve should map back to source end", abs(srcAtEnd - 10_000L) <= 20L)

        val bgm = AudioClip(sourcePath = "/tmp/bgm.mp3", displayName = "bgm.mp3", trackIndex = 0, sourceDurationMs = 5_000L, trimEndMs = 5_000L, duckingEnabled = true)
        val voice = AudioClip(sourcePath = "/tmp/vo.mp3", displayName = "vo.mp3", trackIndex = 1, sourceDurationMs = 3_000L, trimEndMs = 3_000L)
        val proj = MediaProject(audioClips = listOf(bgm, voice))
        val plan = MediaProjectCompiler.compile(proj, ExportSettings(format = ExportFormat.WAV), "/tmp/duck.wav")
        val graph = plan.arguments[plan.arguments.indexOf("-filter_complex") + 1]
        assertTrue("Sidechain ducking must emit sidechaincompress filter", graph.contains("sidechaincompress="))
    }

    @Test
    fun `srt parser, analyzer, progress incremental reader, and multi-lane text packing work`() {
        val srt = """
            1
            00:00:00,500 --> 00:00:02,750
            第一句字幕

            2
            00:00:03,000 --> 00:00:05,200
            第二句字幕
        """.trimIndent()
        val items = parseSrtContent(srt)
        assertEquals(2, items.size)
        assertEquals(500L, items[0].timelineStartMs)
        assertEquals(2_750L, items[0].timelineEndMs)
        assertEquals(SubtitleTimingSource.SRT_IMPORT, items[0].timingSource)
        assertTrue(buildSrtContent(items).contains("00:00:00,500 --> 00:00:02,750"))

        val silenceLog = """
            [silencedetect @ 0x1] silence_start: 0.000
            [silencedetect @ 0x1] silence_end: 1.500 | silence_duration: 1.500
            [silencedetect @ 0x1] silence_start: 8.500
            [silencedetect @ 0x1] silence_end: 10.000 | silence_duration: 1.500
        """.trimIndent()
        val silences = MediaSmartAnalyzer.parseSilenceDetectOutput(silenceLog)
        val keptLeadingTrailing = MediaSmartAnalyzer.computeNonSilentSpans(0L, 10_000L, silences)
        assertEquals(1, keptLeadingTrailing.size)
        assertTrue(keptLeadingTrailing[0].first > 1_000L)
        assertTrue(keptLeadingTrailing[0].second < 9_000L)

        // Incremental progress reader
        val tmpProgress = Files.createTempFile("ffmpeg-inc-prog", ".txt").toFile()
        tmpProgress.deleteOnExit()
        val reader = MediaExportEngine.IncrementalProgressReader(tmpProgress)
        tmpProgress.writeText("fps=35.0\nout_time=00:00:01.500000\nspeed=1.2x\nprogress=continue\n")
        val snap1 = reader.poll()
        assertEquals(1_500_000L, snap1?.outTimeUs)
        assertFalse(snap1?.ended ?: true)
        tmpProgress.appendText("out_time_us=3000000\nprogress=end\n")
        val snap2 = reader.poll()
        assertEquals(3_000_000L, snap2?.outTimeUs)
        assertTrue(snap2?.ended == true)

        val t1 = TextOverlayItem(text = "标题", timelineStartMs = 0L, timelineEndMs = 4_000L)
        val t2 = TextOverlayItem(text = "字幕1", timelineStartMs = 500L, timelineEndMs = 2_000L, isSubtitle = true)
        val t3 = TextOverlayItem(text = "字幕2", timelineStartMs = 2_100L, timelineEndMs = 3_800L, isSubtitle = true)
        val lanes = com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui.packTextLanes(listOf(t1, t2, t3))
        assertEquals(2, lanes.size)
    }

    /**
     * Real host FFmpeg execution verification (F01, F02, F03, F04, F05, F06, F10, Stage D).
     * Runs when host FFmpeg is present; swaps ONLY libopenh264 -> libx264 for MP4 since host builds
     * lack libopenh264, while keeping GIF, WAV, and the entire -filter_complex 100% unmodified.
     */
    @Test
    fun `real host FFmpeg executes GIF, concat+xfade, WAV-MP4 transition parity, and tail extension cleanly`() {
        val ffmpeg = findHostFfmpeg() ?: return
        val ffprobe = File(ffmpeg.parentFile, if (ffmpeg.name.endsWith(".exe")) "ffprobe.exe" else "ffprobe")
            .takeIf { it.isFile } ?: return

        val workDir = Files.createTempDirectory("kiyori-ffmpeg-host-verify").toFile()
        try {
            val v2s = File(workDir, "v2s.mp4")
            val v1s = File(workDir, "v1s.mp4")
            val v4s = File(workDir, "v4s.mp4")
            val a2s = File(workDir, "a2s.wav")
            val pipPng = File(workDir, "pip.png")

            // Generate synthetic deterministic test fixtures
            runProcess(ffmpeg, "-y", "-f", "lavfi", "-i", "testsrc2=size=320x180:rate=30:duration=2", "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000:duration=2", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", v2s.absolutePath)
            runProcess(ffmpeg, "-y", "-f", "lavfi", "-i", "color=c=blue:size=320x180:rate=30:duration=1", "-f", "lavfi", "-i", "sine=frequency=660:sample_rate=48000:duration=1", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", v1s.absolutePath)
            runProcess(ffmpeg, "-y", "-f", "lavfi", "-i", "color=c=red:size=320x180:rate=30:duration=4", "-f", "lavfi", "-i", "sine=frequency=520:sample_rate=48000:duration=4", "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", v4s.absolutePath)
            runProcess(ffmpeg, "-y", "-f", "lavfi", "-i", "sine=frequency=880:sample_rate=48000:duration=2", "-ar", "48000", "-ac", "2", a2s.absolutePath)
            runProcess(ffmpeg, "-y", "-f", "lavfi", "-i", "color=c=yellow:size=80x80:duration=1", "-frames:v", "1", pipPng.absolutePath)

            // 1. F01: Audio-bearing video -> GIF must succeed with zero unconnected outputs
            val gifOut = File(workDir, "f01.gif")
            val gifProject = MediaProject(
                videoClips = listOf(VideoClip(sourcePath = v2s.absolutePath, displayName = "v2s.mp4", sourceDurationMs = 2_000L, trimEndMs = 2_000L, width = 320, height = 180)),
            )
            val gifPlan = MediaProjectCompiler.compile(gifProject, ExportSettings(format = ExportFormat.GIF, fps = 15), gifOut.absolutePath)
            runProcess(ffmpeg, *gifPlan.arguments.toTypedArray())
            assertTrue("GIF must exist and be non-empty", gifOut.isFile && gifOut.length() > 500L)

            // 2. F02 + F03: 4s + 1s + 4s with transition ONLY on second seam -> no timebase error, exact 8.55s duration
            val threeOut = File(workDir, "f02_f03.mp4")
            val threeProj = MediaProject(
                fps = 30,
                resolution = ExportResolution.P480,
                videoClips = listOf(
                    VideoClip(sourcePath = v4s.absolutePath, displayName = "c1", sourceDurationMs = 4_000L, trimEndMs = 4_000L, width = 320, height = 180),
                    VideoClip(sourcePath = v1s.absolutePath, displayName = "c2", sourceDurationMs = 1_000L, trimEndMs = 1_000L, width = 320, height = 180, transitionOut = ClipTransition.FADE, transitionDurationMs = 2_000L),
                    VideoClip(sourcePath = v4s.absolutePath, displayName = "c3", sourceDurationMs = 4_000L, trimEndMs = 4_000L, width = 320, height = 180),
                ),
            )
            assertEquals(8_550L, threeProj.totalDurationMs)
            val threePlan = MediaProjectCompiler.compile(threeProj, ExportSettings(format = ExportFormat.MP4, resolution = ExportResolution.P480, fps = 30), threeOut.absolutePath)
            runProcess(ffmpeg, *swapHostH264(threePlan.arguments).toTypedArray())
            val threeDur = probeDurationSec(ffprobe, threeOut)
            assertEquals(8.55, threeDur, 0.15)

            // 3. F04: 2s + 2s with 0.5s transition -> MP4 AND WAV both equal 3.50s
            val transProj = MediaProject(
                fps = 30,
                resolution = ExportResolution.P480,
                videoClips = listOf(
                    VideoClip(sourcePath = v2s.absolutePath, displayName = "a", sourceDurationMs = 2_000L, trimEndMs = 2_000L, width = 320, height = 180, transitionOut = ClipTransition.FADE, transitionDurationMs = 500L),
                    VideoClip(sourcePath = v2s.absolutePath, displayName = "b", sourceDurationMs = 2_000L, trimEndMs = 2_000L, width = 320, height = 180),
                ),
            )
            val transMp4 = File(workDir, "f04.mp4")
            val transWav = File(workDir, "f04.wav")
            val mp4P = MediaProjectCompiler.compile(transProj, ExportSettings(format = ExportFormat.MP4, resolution = ExportResolution.P480, fps = 30), transMp4.absolutePath)
            val wavP = MediaProjectCompiler.compile(transProj, ExportSettings(format = ExportFormat.WAV), transWav.absolutePath)
            runProcess(ffmpeg, *swapHostH264(mp4P.arguments).toTypedArray())
            runProcess(ffmpeg, *wavP.arguments.toTypedArray())
            val mp4Dur = probeDurationSec(ffprobe, transMp4)
            val wavDur = probeDurationSec(ffprobe, transWav)
            assertEquals(3.50, mp4Dur, 0.12)
            assertEquals(3.50, wavDur, 0.12)

            // 4. F05 + F06 + F10: 2s video (with scale=1 offset + PiP circle mask) + 3s..5s audio tail -> exact 5.0s MP4
            val tailOut = File(workDir, "f05_tail.mp4")
            val tailProj = MediaProject(
                fps = 30,
                resolution = ExportResolution.P480,
                videoClips = listOf(
                    VideoClip(
                        sourcePath = v2s.absolutePath,
                        displayName = "v2",
                        sourceDurationMs = 2_000L,
                        trimEndMs = 2_000L,
                        width = 320,
                        height = 180,
                        transform = ClipTransform(scale = 1f, offsetX = 0.2f, offsetY = -0.1f),
                    ),
                ),
                overlayClips = listOf(
                    OverlayClip(
                        sourcePath = pipPng.absolutePath,
                        displayName = "pip",
                        mediaType = MediaAssetType.IMAGE,
                        sourceDurationMs = 1_500L,
                        trimEndMs = 1_500L,
                        timelineStartMs = 200L,
                        maskShape = LayerMaskShape.CIRCLE,
                    ),
                ),
                audioClips = listOf(
                    AudioClip(sourcePath = a2s.absolutePath, displayName = "tail", sourceDurationMs = 2_000L, trimEndMs = 2_000L, timelineStartMs = 3_000L),
                ),
            )
            val tailPlan = MediaProjectCompiler.compile(tailProj, ExportSettings(format = ExportFormat.MP4, resolution = ExportResolution.P480, fps = 30), tailOut.absolutePath)
            runProcess(ffmpeg, *swapHostH264(tailPlan.arguments).toTypedArray())
            val tailDur = probeDurationSec(ffprobe, tailOut)
            assertEquals(5.0, tailDur, 0.15)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun findHostFfmpeg(): File? {
        val candidates = listOf(
            File("D:/01_Environment/Tools/ffmpeg/current/bin/ffmpeg.exe"),
            File("/usr/bin/ffmpeg"),
            File("/usr/local/bin/ffmpeg"),
        )
        return candidates.firstOrNull { it.isFile }
    }

    private fun swapHostH264(args: List<String>): List<String> {
        val out = args.toMutableList()
        for (i in out.indices) {
            if (out[i] == "libopenh264") out[i] = "libx264"
            if (out[i] == "constrained_baseline") out[i] = "baseline"
        }
        return out
    }

    private fun runProcess(exe: File, vararg args: String): String {
        val pb = ProcessBuilder(listOf(exe.absolutePath) + args.toList()).redirectErrorStream(true)
        val proc = pb.start()
        val output = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        assertEquals("Process failed ($code):\n${output.takeLast(1200)}", 0, code)
        return output
    }

    private fun probeDurationSec(ffprobe: File, media: File): Double {
        val out = runProcess(
            ffprobe,
            "-v", "error",
            "-show_entries", "format=duration",
            "-of", "default=noprint_wrappers=1:nokey=1",
            media.absolutePath,
        )
        return out.trim().toDouble()
    }
}
