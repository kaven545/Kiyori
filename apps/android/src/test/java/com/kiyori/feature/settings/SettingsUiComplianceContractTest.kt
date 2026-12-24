package com.kiyori.feature.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设置视觉/交互合规的轻量源码契约：
 * - 主题页面标签/图标使用语义色，只有玻璃拟态预览高光保留白色材质常量；
 * - 提示词编辑器使用 TextFieldState 重载，无法被只覆盖 String/TextFieldValue 的包装替换，
 *   但必须显式传入 field 形状与设置域颜色；
 * - 保存/复制/导入反馈统一走宿主 SnackbarHost，不再自绘遮挡内容区的底部浮层。
 */
class SettingsUiComplianceContractTest {
    @Test
    fun `theme settings replace literal UI colors with semantic tokens`() {
        val core = source("feature/settings/sections/ThemeSettingsCoreSections.kt")
        assertFalse(core.contains("Color.Red"))
        assertTrue(core.contains("val guideColor = MaterialTheme.colorScheme.error"))
        assertTrue(core.contains("val lineColor = guideColor.copy(alpha = 0.9f)"))
        assertTrue(core.contains("val borderColor = guideColor.copy(alpha = 0.4f)"))

        val components = source("feature/settings/components/ThemeSettingsComponents.kt")
        val preset = components.substringAfter("fun PresetColorItem(")
        assertFalse(preset.contains("Color.White"))
        assertTrue(preset.contains("MaterialTheme.colorScheme.outline"))

        val chatTab = source("feature/settings/screens/theme/ThemeSettingsChatTab.kt")
        assertFalse(chatTab.contains("Color.Gray"))
        assertFalse(chatTab.contains("Color.White"))
        assertTrue(chatTab.contains("cropToolbarColor = MaterialTheme.colorScheme.primary.toArgb()"))
        assertTrue(chatTab.contains("cropToolbarTitleColor = MaterialTheme.colorScheme.onPrimary.toArgb()"))
        assertTrue(chatTab.contains("toolbarColor = cropToolbarColor"))
        assertTrue(chatTab.contains("toolbarTitleColor = cropToolbarTitleColor"))
        assertTrue(
            chatTab.contains(
                "historyIconColorInput = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()",
            ),
        )
        assertTrue(
            chatTab.contains(
                "pipIconColorInput = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()",
            ),
        )

        // 玻璃拟态的白色描边与反光是有意保留的材质视觉常量，不随主题语义色替换。
        val preview = source("feature/settings/screens/theme/ThemeSettingsPreviewComponents.kt")
        val glass = preview.substringAfter("private fun Modifier.previewGlassChrome(")
        assertTrue(glass.contains("Color.White.copy("))
        assertTrue(glass.contains("Brush.verticalGradient"))
    }

    @Test
    fun `prompt editors keep stateful outlined fields with settings colors`() {
        val card = source("feature/settings/components/CharacterCardDialog.kt")
        assertEquals(2, Regex("(?<![\\w.])OutlinedTextField\\(").findAll(card).count())
        assertEquals(2, Regex("colors = kiyoriSettingsOutlinedTextFieldColors\\(\\)").findAll(card).count())
        assertEquals(2, Regex("shape = KiyoriUiShapes\\.field").findAll(card).count())
        assertTrue(card.contains("import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors"))
        assertTrue(card.contains("state = editor.textFieldState"))
        assertTrue(card.contains("state = draft.textFieldState"))

        val tags = source("feature/settings/screens/ModelPromptsTagComponents.kt")
        assertTrue(tags.contains("fun TagDialog("))
        val tagDialog = tags.substringAfter("fun TagDialog(")
        assertEquals(3, Regex("(?<![\\w.])OutlinedTextField\\(").findAll(tagDialog).count())
        assertEquals(3, Regex("colors = kiyoriSettingsOutlinedTextFieldColors\\(\\)").findAll(tagDialog).count())
        assertEquals(3, Regex("shape = KiyoriUiShapes\\.field").findAll(tagDialog).count())
    }

    @Test
    fun `prompt mutation feedback uses the workspace snackbar instead of bottom overlay cards`() {
        val prompts = source("feature/settings/screens/ModelPromptsSettingsScreen.kt")
        assertTrue(prompts.contains("snackbarHostState = snackbarHostState"))
        listOf(
            "showSaveSuccessMessage",
            "showDuplicateSuccessMessage",
            "showImportSuccessMessage",
            "showImportErrorMessage",
            "importErrorMessage",
        ).forEach { removedState ->
            assertFalse("removed overlay state still present: $removedState", prompts.contains(removedState))
        }
        assertTrue(prompts.contains("fun showMessage(message: String)"))
        assertTrue(prompts.contains("fun showImportFailure(detail: String? = null)"))
        listOf(
            "showMessage(localizedResources.getString(R.string.save_successful))",
            "showMessage(localizedResources.getString(R.string.duplicate_successful))",
            "showMessage(localizedResources.getString(R.string.tavern_card_import_success))",
            "showImportFailure(localizedResources.getString(R.string.unknown_error))",
            "showImportFailure(",
        ).forEach { expectedCall ->
            assertTrue("missing snackbar feedback: $expectedCall", prompts.contains(expectedCall))
        }
        // 复杂的自定义宽度表单/全屏编辑保留独立 Dialog，不强行套 AlertDialog 骨架。
        assertTrue(prompts.contains("private fun GroupCardDialog("))
        assertTrue(source("feature/settings/components/CharacterCardDialog.kt").contains("decorFitsSystemWindows = false"))
    }

    private fun source(relativeToKiyori: String): String =
        repositoryFile("apps/android/src/main/java/com/kiyori/$relativeToKiyori").readText()

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(6) {
            val candidate = current?.let { File(it, relativePath) }
            if (candidate?.exists() == true) return candidate
            current = current?.parentFile
        }
        error("Unable to locate $relativePath")
    }
}
