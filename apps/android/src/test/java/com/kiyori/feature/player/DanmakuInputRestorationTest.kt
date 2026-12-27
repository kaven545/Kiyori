package com.kiyori.feature.player

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.kiyori.runtime.player.PlayerSettings
import com.kiyori.runtime.player.PlayerSettingsStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h850dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DanmakuInputRestorationTest {
    @get:Rule val compose = createComposeRule()

    private val store = mock<PlayerSettingsStore>()
    private val mounted = mutableStateOf(true)
    private var registry = SaveableStateRegistry(null) { true }
    private val appId = "synthetic-id-314159"
    private val secret = "synthetic-secret-926535"
    private val server = "https://restore.invalid"

    @Test fun settingsPageRestoresServerAndExpansionWithoutCredentialDrafts() {
        checkRestoration(settingsPage = true)
    }

    @Test fun playerPanelRestoresServerAndExpansionWithoutCredentialDrafts() {
        checkRestoration(settingsPage = false)
    }

    private fun checkRestoration(settingsPage: Boolean) {
        openForm(settingsPage)
        field("弹幕服务器").performScrollTo().performTextReplacement(server)
        fillDraft()
        val saved = assertPrivateSnapshot()
        // 非敏感地址必须被同一套检查识别，避免空快照或遍历失效造成误判。
        assertTrue(containsMarker(saved, server))
        recreate(saved)
        compose.onNodeWithText("收起服务配置").assertExists()
        field("弹幕服务器").assertTextContains(server)
        assertEmptyDraft()
        verify(store, never()).setDanmakuCredentials(any(), any())
        verify(store, never()).danmakuCredentials()
    }

    @Test fun collapseDiscardsDraftAndOnlyExplicitActionsUpdateStoredCredentials() {
        openForm(settingsPage = false)
        fillDraft()
        click("收起服务配置")
        click("服务与凭据")
        assertEmptyDraft()
        verify(store, never()).setDanmakuCredentials(any(), any())

        fillDraft()
        click("保存凭据")
        verify(store).setDanmakuCredentials(appId, secret)
        assertEmptyDraft()
        recreate()
        assertEmptyDraft()
        verify(store, never()).danmakuCredentials()

        fillDraft()
        click("清除凭据")
        verify(store).setDanmakuCredentials("", "")
        assertEmptyDraft()
    }

    @Test fun failedSaveAllowsEditingButFailedClearStillDiscardsLocalDraft() {
        doThrow(IllegalStateException()).whenever(store).setDanmakuCredentials(any(), any())
        openForm(settingsPage = true)
        fillDraft()
        click("保存凭据")
        compose.onNodeWithText("凭据保存失败，请核对输入和系统密钥库").assertExists()
        compose.onNodeWithText("保存凭据").assertIsEnabled()
        assertPrivateSnapshot()
        click("清除凭据")
        verify(store).setDanmakuCredentials("", "")
        compose.onNodeWithText("清除凭据失败").assertExists()
        assertEmptyDraft()
    }

    private fun openForm(settingsPage: Boolean) {
        // 静态关闭预览以免逐帧播放时钟阻塞 Compose 空闲检测。
        val settings = PlayerSettings(danmaku = PlayerDanmakuSettings(enabled = false))
        compose.setContent {
            if (mounted.value) {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    MaterialTheme {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            PlayerDanmakuSettingsUi(settings, store, settingsPage)
                        }
                    }
                }
            }
        }
        click("服务与凭据")
    }

    private fun field(label: String) = compose.onNode(hasSetTextAction() and hasText(label))

    private fun click(label: String) {
        compose.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun fillDraft() {
        field("AppId").performScrollTo().performTextReplacement(appId)
        field("AppSecret").performScrollTo().performTextReplacement(secret)
        compose.onNodeWithText("保存凭据").assertIsEnabled()
    }

    private fun assertEmptyDraft() {
        for (label in listOf("AppId", "AppSecret")) {
            assertTrue(field(label).fetchSemanticsNode().config[SemanticsProperties.EditableText].text.isEmpty())
        }
        compose.onNodeWithText("保存凭据").assertIsNotEnabled()
    }

    private fun recreate(saved: Map<String, List<Any?>> = assertPrivateSnapshot()) {
        // 先卸载再从同一调用位置恢复，保持 rememberSaveable 的组合键不变。
        compose.runOnIdle { mounted.value = false }
        compose.runOnIdle {
            registry = SaveableStateRegistry(saved) { true }
            mounted.value = true
        }
    }

    private fun assertPrivateSnapshot(): Map<String, List<Any?>> = compose.runOnIdle {
        val saved = registry.performSave()
        assertFalse(containsMarker(saved, appId))
        assertFalse(containsMarker(saved, secret))
        saved
    }

    private fun containsMarker(value: Any?, marker: String): Boolean = when (value) {
        is CharSequence -> value.contains(marker)
        is State<*> -> containsMarker(value.value, marker)
        is Map<*, *> -> value.any { containsMarker(it.key, marker) || containsMarker(it.value, marker) }
        is Iterable<*> -> value.any { containsMarker(it, marker) }
        is Array<*> -> value.any { containsMarker(it, marker) }
        else -> false
    }
}
