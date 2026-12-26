package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriLightColorScheme
import com.kiyori.design.theme.KiyoriSemanticTone
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

/**
 * 全软件统一弹窗规范的源码契约守卫与交互回归测试：
 * 覆盖 A-D 类统一组件、全局主题不劫持守卫、兼容层零裸 AlertDialog 及零裸 ExposedDropdownMenu。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "w400dp-h900dp")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriUnifiedPopupSystemTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun `no raw ExposedDropdownMenu remains outside shared KiyoriPopupMenu`() {
        val mainRoot = repositoryFile("apps/android/src/main/java/com/kiyori")
        val rx = Regex("""(?<![\w.])ExposedDropdownMenu\s*\(""")
        val offenders = mainRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filterNot { it.relativeTo(mainRoot).invariantSeparatorsPath.endsWith("ui/components/KiyoriPopupMenu.kt") }
            .filter { rx.containsMatchIn(stripComments(it.readText())) }
            .map { it.relativeTo(mainRoot).invariantSeparatorsPath }
            .toList()
        assertEquals("应全部使用 KiyoriExposedDropdownMenu：$offenders", emptyList<String>(), offenders)
    }

    @Test
    fun `compat layer has no raw AlertDialog or DropdownMenu regressions`() {
        val compatRoot = repositoryFile("apps/android/src/compatibility/java")
        val rx = Regex("""(?<!fun\s)(?<![\w.])(androidx\.compose\.material3\.)?(AlertDialog|DropdownMenu)\s*\(""")
        val offenders = compatRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { rx.containsMatchIn(stripComments(it.readText())) }
            .map { it.relativeTo(compatRoot).invariantSeparatorsPath }
            .toList()
        assertEquals("compat 层残留原生 AlertDialog/DropdownMenu：$offenders", emptyList<String>(), offenders)
    }

    @Test
    fun `browser dialogs do not hijack global primary color and search history confirm delegates to KiyoriConfirmDialog`() {
        val browserPopup = repositoryFile("apps/android/src/main/java/com/kiyori/feature/browser/WebSessionBrowserPopup.kt").readText()
        assertFalse("浏览器弹窗不应覆写全局 MaterialTheme.colorScheme.primary", browserPopup.contains("MaterialTheme.colorScheme.copy("))
        assertTrue(browserPopup.contains("kiyoriModalDialogSurface"))

        val searchHistory = repositoryFile("apps/android/src/main/java/com/kiyori/ui/components/KiyoriSearchHistory.kt").readText()
        val clearBlock = searchHistory.substringAfter("fun SearchHistoryClearConfirmationDialog(").substringBefore("fun SearchHistoryTag(")
        assertTrue(clearBlock.contains("KiyoriConfirmDialog("))
        assertTrue(clearBlock.contains("destructive = true"))

        val characterSelector = repositoryFile("apps/android/src/main/java/com/kiyori/feature/chat/components/CharacterSelectorPanel.kt").readText()
        assertTrue(characterSelector.contains("KiyoriFloatingPanel("))
        assertFalse(characterSelector.contains("Color.Black.copy(alpha = 0.4f)"))
    }

    @Test
    fun `KiyoriFormDialog preserves global primary color and delivers actions`() {
        var observedPrimary: Color? = null
        var confirmed = 0
        var dismissed = 0
        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                KiyoriFormDialog(
                    title = "新建下载",
                    icon = Icons.Outlined.Download,
                    iconTone = KiyoriSemanticTone.GREEN,
                    onDismissRequest = { dismissed++ },
                    footer = {
                        KiyoriDialogDismissButton("取消", onClick = { dismissed++ })
                        KiyoriDialogConfirmButton("开始下载", onClick = { confirmed++ })
                    },
                ) {
                    observedPrimary = MaterialTheme.colorScheme.primary
                    Text("下载表单正文")
                }
            }
        }
        rule.onNodeWithText("新建下载").assertIsDisplayed()
        rule.onNodeWithText("下载表单正文").assertIsDisplayed()
        rule.onNodeWithText("开始下载").performClick()
        rule.onNodeWithText("取消").performClick()
        rule.runOnIdle {
            assertEquals(KiyoriLightColorScheme.primary, observedPrimary)
            assertEquals(1, confirmed)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun `KiyoriFloatingPanel renders inside same-window overlay host and dismisses cleanly`() {
        val visible = mutableStateOf(true)
        var picked = 0
        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                val host = remember { KiyoriOverlayHostState() }
                CompositionLocalProvider(LocalKiyoriOverlayHost provides host) {
                    Box(Modifier.fillMaxSize()) {
                        KiyoriFloatingPanel(
                            visible = visible.value,
                            onDismissRequest = { visible.value = false },
                        ) {
                            Text("选择角色")
                            Button(onClick = { picked++; visible.value = false }) {
                                Text("Kiyori")
                            }
                        }
                        KiyoriOverlayHostLayer(host, Modifier.fillMaxSize())
                    }
                }
            }
        }
        rule.onNodeWithText("选择角色").assertIsDisplayed()
        rule.onNodeWithText("Kiyori").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("选择角色").assertDoesNotExist()
        assertEquals(1, picked)
    }

    @Test
    fun `KiyoriPopupMenu works inside overlay host and triggers callback`() {
        val expanded = mutableStateOf(false)
        var clicked = 0
        rule.setContent {
            MaterialTheme(colorScheme = KiyoriLightColorScheme) {
                val host = remember { KiyoriOverlayHostState() }
                CompositionLocalProvider(LocalKiyoriOverlayHost provides host) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.align(Alignment.TopEnd).size(48.dp)) {
                            Button(onClick = { expanded.value = true }) { Text("更多") }
                            KiyoriPopupMenu(expanded = expanded.value, onDismissRequest = { expanded.value = false }) {
                                KiyoriMenuItem(
                                    text = { Text("音乐播放器") },
                                    onClick = { clicked++; expanded.value = false },
                                )
                            }
                        }
                        KiyoriOverlayHostLayer(host, Modifier.fillMaxSize())
                    }
                }
            }
        }
        rule.onNodeWithText("更多").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("音乐播放器").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("音乐播放器").assertDoesNotExist()
        assertEquals(1, clicked)
    }

    private fun stripComments(text: String): String =
        text.lineSequence().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = current?.let { File(it, relativePath) }
            if (candidate?.exists() == true) return candidate
            current = current?.parentFile
        }
        error("Unable to locate $relativePath")
    }
}
