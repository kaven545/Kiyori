package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            colorGrade = ColorGrade(brightness = 0.08f, contrast = 1.15f, saturation = 1.2f, sharpen = 0.4f),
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
        assertTrue(plan.arguments.contains("libopenh264"))
        assertTrue(plan.arguments.contains("constrained_baseline"))
        assertTrue(plan.arguments.contains("yuv420p"))
        assertTrue(plan.arguments.contains("aac"))
        assertTrue(plan.arguments.contains("-progress"))
        assertFalse(plan.arguments.contains("libx264"))

        val filterIdx = plan.arguments.indexOf("-filter_complex")
        assertTrue(filterIdx >= 0)
        val graph = plan.arguments[filterIdx + 1]
        assertTrue(graph.contains("xfade=transition=fade"))
        assertTrue(graph.contains("acrossfade="))
        assertTrue(graph.contains("boxblur=20:5"))
        assertTrue(graph.contains("overlay=x=120"))
        assertTrue(graph.contains("adelay=250|250"))
        assertTrue(graph.contains("amix=inputs=2"))
        assertTrue(graph.contains("loudnorm="))
    }

    @Test
    fun `gif and audio-only formats compile cleanly`() {
        val clip = VideoClip(
            sourcePath = "/sdcard/v.mp4",
            displayName = "v.mp4",
            sourceDurationMs = 4_000L,
            trimEndMs = 4_000L,
        )
        val project = MediaProject(videoClips = listOf(clip))

        val gifPlan = MediaProjectCompiler.compile(
            project = project,
            settings = ExportSettings(format = ExportFormat.GIF, fps = 30),
            outputPath = "/cache/out.gif",
        )
        val gifGraph = gifPlan.arguments[gifPlan.arguments.indexOf("-filter_complex") + 1]
        assertTrue(gifGraph.contains("palettegen"))
        assertTrue(gifGraph.contains("paletteuse"))
        assertTrue(gifPlan.arguments.contains("-an"))

        val mp3Plan = MediaProjectCompiler.compile(
            project = project,
            settings = ExportSettings(format = ExportFormat.MP3, audioBitrateKbps = 192),
            outputPath = "/cache/out.mp3",
        )
        assertTrue(mp3Plan.arguments.contains("libmp3lame"))
        assertTrue(mp3Plan.arguments.contains("-vn"))
    }

    @Test
    fun `srt parser and builder round-trip cleanly`() {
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
        assertEquals("第一句字幕", items[0].text)
        assertTrue(items[0].isSubtitle)

        val rebuilt = buildSrtContent(items)
        assertTrue(rebuilt.contains("00:00:00,500 --> 00:00:02,750"))
        assertTrue(rebuilt.contains("第二句字幕"))
    }

    @Test
    fun `smart analyzer parses silence, scenes, subtitles, and waveform`() {
        val silenceLog = """
            [silencedetect @ 0x1] silence_start: 1.500
            [silencedetect @ 0x1] silence_end: 3.000 | silence_duration: 1.500
            [silencedetect @ 0x1] silence_start: 6.200
            [silencedetect @ 0x1] silence_end: 7.400 | silence_duration: 1.200
        """.trimIndent()
        val silences = MediaSmartAnalyzer.parseSilenceDetectOutput(silenceLog)
        assertEquals(2, silences.size)
        val kept = MediaSmartAnalyzer.computeNonSilentSpans(0L, 10_000L, silences)
        assertEquals(3, kept.size)
        assertEquals(0L, kept[0].first)
        assertTrue(kept[1].first in 2800L..3050L)

        val sceneLog = "[Parsed_showinfo_1 @ 0x2] n:   0 pts: 45000 pts_time:2.450 pos: 123\n" +
            "[Parsed_showinfo_1 @ 0x2] n:   1 pts: 95000 pts_time:5.800 pos: 456"
        assertEquals(listOf(2_450L, 5_800L), MediaSmartAnalyzer.parseSceneCutOutput(sceneLog))

        val subs = MediaSmartAnalyzer.segmentTranscriptToSubtitles("你好世界。欢迎使用Kiyori剪辑工作台！", 6_000L)
        assertEquals(2, subs.size)
        assertEquals(0L, subs.first().timelineStartMs)
        assertEquals(6_000L, subs.last().timelineEndMs)

        val pcm = ByteArray(128) { i -> if (i % 2 == 1) 0x30 else 0x00 }
        val bars = MediaSmartAnalyzer.computeWaveformBarsFromPcm16(pcm, 16)
        assertEquals(16, bars.size)
        assertTrue(bars.all { it in 0.06f..1f })
    }

    @Test
    fun `video fade filters, new filter presets, export progress parser, and multi-lane text packing work`() {
        val clip = VideoClip(
            sourcePath = "/sdcard/v.mp4",
            displayName = "v.mp4",
            sourceDurationMs = 5_000L,
            trimEndMs = 5_000L,
            videoFadeInMs = 800L,
            videoFadeOutMs = 1_000L,
            filterPreset = FilterPreset.BLACK_GOLD,
            filterIntensity = 0.9f,
        )
        val project = MediaProject(videoClips = listOf(clip))
        val plan = MediaProjectCompiler.compile(
            project = project,
            settings = ExportSettings(format = ExportFormat.MP4),
            outputPath = "/cache/fade.mp4",
        )
        val graph = plan.arguments[plan.arguments.indexOf("-filter_complex") + 1]
        assertTrue(graph.contains("fade=t=in:st=0:d=0.800"))
        assertTrue(graph.contains("fade=t=out:st=4.000:d=1.000"))
        assertTrue(graph.contains("colorchannelmixer="))

        // Progress file parser handles out_time clock strings & progress=end
        val tmpProgress = java.nio.file.Files.createTempFile("ffmpeg-prog", ".txt").toFile()
        tmpProgress.deleteOnExit()
        tmpProgress.writeText(
            """
            frame=90
            fps=42.5
            out_time_us=N/A
            out_time=00:00:03.500000
            speed=1.42x
            progress=continue
            """.trimIndent(),
        )
        val parsed = MediaExportEngine.parseProgressFile(tmpProgress)
        assertEquals(3_500_000L, parsed?.outTimeUs)
        assertEquals(42.5f, parsed?.fps ?: 0f, 0.01f)
        assertEquals(1.42f, parsed?.speed ?: 0f, 0.01f)
        assertFalse(parsed?.ended ?: true)

        tmpProgress.appendText("\nprogress=end\n")
        assertTrue(MediaExportEngine.parseProgressFile(tmpProgress)?.ended == true)

        // Multi-lane text packing avoids hiding overlapping titles/subtitles
        val t1 = TextOverlayItem(text = "标题", timelineStartMs = 0L, timelineEndMs = 4_000L)
        val t2 = TextOverlayItem(text = "字幕1", timelineStartMs = 500L, timelineEndMs = 2_000L, isSubtitle = true)
        val t3 = TextOverlayItem(text = "字幕2", timelineStartMs = 2_100L, timelineEndMs = 3_800L, isSubtitle = true)
        val lanes = com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui.packTextLanes(listOf(t1, t2, t3))
        assertEquals(2, lanes.size)
        assertEquals(1, lanes[0].size)
        assertEquals(2, lanes[1].size)
    }
}
