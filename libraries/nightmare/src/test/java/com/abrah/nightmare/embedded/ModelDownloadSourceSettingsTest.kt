package com.abrah.nightmare.embedded

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.abrah.nightmare.Prefs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h900dp-mdpi")
class ModelDownloadSourceSettingsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun customBaseOnlyAcceptsAddressesThatCanBeUsedAsDownloadPrefixes() {
        for (invalid in listOf("", "https://", "mirror.example", "ftp://example.com", "https://user:pass@example.com",
            "https://example.com?token=private", "https://example.com/#part", "https://example.com:0", "https://example.com:65536",
            "https://bad host", "https:///missing-host")) {
            assertNull(invalid, validatedModelDownloadBase(invalid))
        }
        assertEquals("https://example.com/prefix/", validatedModelDownloadBase(" HTTPS://EXAMPLE.COM/prefix "))
        assertEquals("http://127.0.0.1:8080/models/", validatedModelDownloadBase("http://127.0.0.1:8080/models/"))
        assertEquals("https://example.com/a%2Fb/", validatedModelDownloadBase("https://example.com/a%2Fb/"))
    }

    @Test fun invalidDraftDoesNotWriteAndSavingAValidDraftCommitsExactlyOnce() {
        var base by mutableStateOf(Prefs.HF_ORIGIN)
        val saved = mutableListOf<String>()
        rule.setContent { MaterialTheme { ModelDownloadSourceSettings(base) { saved += it; base = it } } }
        rule.onNodeWithText("自定义").performClick()
        rule.onNodeWithText("自定义下载地址").performTextInput("https://")
        rule.onNodeWithText("保存下载源").assertIsNotEnabled()
        rule.onNodeWithText("自定义下载地址").performImeAction()
        assertTrue(saved.isEmpty())
        rule.onNodeWithText("自定义下载地址").performTextReplacement("https://example.com/hf")
        assertTrue(saved.isEmpty())
        rule.onNodeWithText("保存下载源").performClick()
        rule.runOnIdle { assertEquals(listOf("https://example.com/hf/"), saved) }
        rule.onNodeWithText("当前生效：https://example.com/hf/").assertIsDisplayed()
        rule.onNodeWithText("保存下载源").assertIsNotEnabled()
    }

    @Test fun selectingPresetWhileEditingCannotBeOverwrittenByFocusLoss() {
        var base by mutableStateOf("https://old.example/")
        val saved = mutableListOf<String>()
        rule.setContent { MaterialTheme { ModelDownloadSourceSettings(base) { saved += it; base = it } } }
        rule.onNodeWithText("自定义下载地址").performTextReplacement("https://draft.example/")
        rule.onNodeWithText("Hugging Face", substring = false).performClick()
        rule.runOnIdle { assertEquals(listOf(Prefs.HF_ORIGIN), saved); assertEquals(Prefs.HF_ORIGIN, base) }
        rule.onNodeWithText("自定义下载地址").assertDoesNotExist()
    }
}
