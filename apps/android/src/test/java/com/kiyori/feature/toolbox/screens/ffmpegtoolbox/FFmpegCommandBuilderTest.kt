package com.kiyori.feature.toolbox.screens.ffmpegtoolbox

import org.junit.Assert.*
import org.junit.Test

class FFmpegCommandBuilderTest {
    @Test fun presetCommandsPreserveOptionsAndUseTheSameNoOverwritePolicy() {
        val options = "-i \"My Video.mp4\" -vf \"fps=10,scale=320:-1\" output.gif"
        assertEquals("-nostdin -n $options", nonOverwritingMediaCommand(options))
    }

    @Test fun commonOperationsUseTheShippedCodecAndNeverOverwriteOrPrompt() {
        MediaOperation.entries.forEach { operation ->
            val command = buildMediaCommand(operation, "/sdcard/My Video.mp4", "/sdcard/out.${operation.extension}", "1.25", "3.5")
            assertTrue(command.startsWith("-nostdin -n "))
            assertTrue(command.contains("\"/sdcard/My Video.mp4\""))
            assertFalse(command.contains("libx264"))
            if (operation in listOf(MediaOperation.COMPRESS, MediaOperation.TRANSCODE, MediaOperation.TRIM)) {
                assertTrue(command.contains("libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p"))
            }
            if (operation == MediaOperation.COMPRESS) assertTrue(command.contains("force_original_aspect_ratio=decrease"))
            if (operation == MediaOperation.TRIM) assertTrue(command.contains("-ss 1.25 -i"))
        }
    }
    @Test fun invalidPathsDurationsAndOutputFormatsFailBeforeExecution() {
        listOf("NaN", "Infinity", "0", "-1", "abc").forEach { duration ->
            assertThrows(IllegalArgumentException::class.java) { buildMediaCommand(MediaOperation.TRIM, "/in.mp4", "/out.mp4", "0", duration) }
        }
        listOf("relative.mp4", "/sdcard/\"x.mp4", "/sdcard/x\n.mp4").forEach { path ->
            assertThrows(IllegalArgumentException::class.java) { buildMediaCommand(MediaOperation.TRANSCODE, path, "/out.mp4", "", "") }
        }
        assertThrows(IllegalArgumentException::class.java) { buildMediaCommand(MediaOperation.TRANSCODE, "/a/../in.mp4", "/in.mp4", "", "") }
        assertThrows(IllegalArgumentException::class.java) { buildMediaCommand(MediaOperation.AUDIO, "/in.mp4", "/out.mp3", "", "") }
    }
}
