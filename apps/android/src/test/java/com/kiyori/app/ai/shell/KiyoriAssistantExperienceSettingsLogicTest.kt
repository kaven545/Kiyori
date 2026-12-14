package com.kiyori.app.ai.shell

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriAssistantExperienceSettingsLogicTest {
    @Test
    fun `wake phrase regex validation accepts blank and rejects malformed patterns`() {
        assertTrue(isValidWakePhraseRegex(""))
        assertTrue(isValidWakePhraseRegex("   "))
        assertTrue(isValidWakePhraseRegex("小(欧|Kiyori)"))
        assertFalse(isValidWakePhraseRegex("("))
        assertFalse(isValidWakePhraseRegex("[a-"))
    }

    @Test
    fun `wake settings page requests microphone permission and delegates snackbar host`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriAssistantExperienceSettingsPages.kt",
        ).readText()
        assertTrue(source.contains("ActivityResultContracts.RequestPermission()"))
        assertTrue(source.contains("Manifest.permission.RECORD_AUDIO"))
        assertTrue(source.contains("pendingRecordIndex"))
        assertTrue(source.contains("snackbarHostState = snackbarHostState"))
        assertFalse(source.contains("if (wakePhraseInput.isBlank()) {\n            wakePhraseInput = wakePhrase"))
        assertFalse(source.contains("wakePhraseInput.isBlank()"))
        assertFalse(source.contains("wakeGreetingTextInput.isBlank()"))
        assertFalse(source.contains("autoNewChatGroupInput.isBlank()"))
        assertTrue(source.contains("wakePhraseDirty"))
    }

    private fun repositoryFile(relative: String): File {
        var directory: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = directory?.let { File(it, relative) }
            if (candidate?.isFile == true) return candidate
            directory = directory?.parentFile
        }
        throw AssertionError("Repository file not found: $relative")
    }
}
