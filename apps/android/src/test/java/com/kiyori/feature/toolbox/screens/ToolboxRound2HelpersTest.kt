package com.kiyori.feature.toolbox.screens

import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.MediaOperation
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.suggestMediaOutputPath
import com.kiyori.feature.toolbox.screens.logcat.LogLevel
import com.kiyori.feature.toolbox.screens.logcat.logConsoleLevel
import com.kiyori.feature.toolbox.screens.shellexecutor.CommandRecord
import com.kiyori.feature.toolbox.screens.shellexecutor.shellRecordClipboardText
import com.kiyori.runtime.tools.system.AndroidShellExecutor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToolboxRound2HelpersTest {
    @Test
    fun shellClipboardKeepsCommandStreamsAndExitCodeAndOmitsEmptySections() {
        val ok = CommandRecord("ls", AndroidShellExecutor.CommandResult(true, "a\nb\n", "", 0), 0L)
        assertEquals("$ ls\na\nb\n[exit 0]", shellRecordClipboardText(ok))
        val failed = CommandRecord("cat x", AndroidShellExecutor.CommandResult(false, "", "No such file\n", 1), 0L)
        assertEquals("$ cat x\n[stderr]\nNo such file\n[exit 1]", shellRecordClipboardText(failed))
    }

    @Test
    fun logConsoleLevelMapsEverySymbolTheParserEmits() {
        assertEquals(LogLevel.VERBOSE, logConsoleLevel("V"))
        assertEquals(LogLevel.DEBUG, logConsoleLevel("D"))
        assertEquals(LogLevel.INFO, logConsoleLevel("I"))
        assertEquals(LogLevel.WARNING, logConsoleLevel("W"))
        assertEquals(LogLevel.ERROR, logConsoleLevel("E"))
        assertEquals(LogLevel.FATAL, logConsoleLevel("A"))
        assertEquals(LogLevel.FATAL, logConsoleLevel("F"))
        assertEquals(LogLevel.UNKNOWN, logConsoleLevel("?"))
    }

    @Test
    fun ffmpegOutputSuggestionStaysBesideTheInputAndUsesTheOperationExtension() {
        assertEquals("/sdcard/Movies/trip_compressed.mp4", suggestMediaOutputPath("/sdcard/Movies/trip.mov", MediaOperation.COMPRESS))
        assertEquals("/sdcard/Movies/trip_audio.m4a", suggestMediaOutputPath(" /sdcard/Movies/trip.mp4 ", MediaOperation.AUDIO))
        assertEquals("/sdcard/a.b_anim.gif", suggestMediaOutputPath("/sdcard/a.b.mp4", MediaOperation.GIF))
        assertEquals("/sdcard/noext_clip.mp4", suggestMediaOutputPath("/sdcard/noext", MediaOperation.TRIM))
        assertNull(suggestMediaOutputPath("relative.mp4", MediaOperation.COMPRESS))
        assertNull(suggestMediaOutputPath("/sdcard/dir/", MediaOperation.COMPRESS))
    }
}
