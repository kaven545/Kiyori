package com.kiyori.feature.chat.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CharacterSelectorVisualContractTest {
    @Test
    fun `character selector uses neutral and blue cards without pink styling`() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/CharacterSelectorPanel.kt",
            ).readText()

        assertFalse(source.contains("KiyoriSemanticTone.PINK"))
        assertFalse(source.contains("KiyoriSemanticTone.PURPLE"))
        assertTrue(source.contains("KiyoriSemanticTone.BLUE.resolveColors()"))
        assertTrue(source.contains("MaterialTheme.colorScheme.surface"))
        assertTrue(source.contains("MaterialTheme.colorScheme.outlineVariant"))
    }

    @Test
    fun `character sort menu keeps rounded corners without elevation shadow`() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/CharacterSelectorPanel.kt",
            ).readText()
        val sortMenu =
            source
                .substringAfter("expanded = sortMenuExpanded")
                .substringBefore("DropdownMenuItem(")

        assertTrue(sortMenu.contains("shape = KiyoriUiShapes.control"))
        assertEquals(RoundedCornerShape(12.dp), KiyoriUiShapes.control)
        assertTrue(sortMenu.contains("containerColor = MaterialTheme.colorScheme.surface"))
        assertTrue(sortMenu.contains("tonalElevation = 0.dp"))
        assertTrue(sortMenu.contains("shadowElevation = 0.dp"))
        assertTrue(sortMenu.contains("width = 0.5.dp"))
        assertTrue(sortMenu.contains("color = MaterialTheme.colorScheme.outlineVariant"))
        assertFalse(sortMenu.contains(".shadow("))
    }

    @Test
    fun `collapsed character button uses blue default avatar and preserves custom image`() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/ChatHeader.kt",
            ).readText()
        val characterSwitcher =
            source
                .substringAfter("// Character Switcher")
                .substringBefore("Text(")

        assertFalse(source.contains("KiyoriSemanticTone.PINK"))
        assertTrue(source.contains("kiyoriIconColors(Icons.Rounded.Person)"))
        assertTrue(characterSwitcher.contains("activeCharacterAvatarUri == null"))
        assertTrue(characterSwitcher.contains("characterColors.container"))
        assertTrue(characterSwitcher.contains("Color.Transparent"))
        assertTrue(characterSwitcher.contains("rememberAsyncImagePainter"))
    }

    @Test
    fun `chat header character switcher centers horizontally and clamps safely on narrow rows`() {
        // 常规宽度下（左侧两个按钮宽于右侧统计环），角色按钮仍严格居中于整行几何中心。
        assertEquals(
            109,
            computeChatHeaderCenterSlotX(
                totalWidth = 328,
                leftWidth = 74,
                rightWidth = 36,
                centerWidth = 110,
                gapPx = 8,
            ),
        )
        // 窄屏且左侧显示多任务计数徽标时，向右夹紧到 leftWidth + gapPx，避免与左侧按钮重叠。
        assertEquals(
            104,
            computeChatHeaderCenterSlotX(
                totalWidth = 268,
                leftWidth = 96,
                rightWidth = 36,
                centerWidth = 120,
                gapPx = 8,
            ),
        )
        // 无右侧按钮时依旧保持整行几何居中。
        assertEquals(
            110,
            computeChatHeaderCenterSlotX(
                totalWidth = 320,
                leftWidth = 74,
                rightWidth = 0,
                centerWidth = 100,
                gapPx = 8,
            ),
        )
    }

    @Test
    fun `AI drawer quick row is extensions toolbox workflow and hides permission`() {
        val registry =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/ai/screens/ScreenRouteRegistry.kt",
            ).readText()
        val drawer =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/app/shell/KiyoriAiDrawer.kt",
            ).readText()

        val packageEntry =
            registry.substringAfter("entryId = \"main.packages\"").substringBefore("),")
        val permissionEntry =
            registry.substringAfter("entryId = \"main.shizuku_commands\"").substringBefore("),")
        val workflowEntry =
            registry.substringAfter("entryId = \"main.workflow\"").substringBefore("),")
        val toolboxEntry =
            registry.substringAfter("entryId = \"main.toolbox\"").substringBefore("),")

        assertTrue(packageEntry.contains("surface = NavigationSurface.MAIN_SIDEBAR_TOOLS"))
        assertFalse(permissionEntry.contains("surface = NavigationSurface.MAIN_SIDEBAR_TOOLS"))
        assertTrue(toolboxEntry.contains("surface = NavigationSurface.MAIN_SIDEBAR_TOOLS"))
        assertTrue(toolboxEntry.contains("order = 20"))
        assertTrue(workflowEntry.contains("surface = NavigationSurface.MAIN_SIDEBAR_TOOLS"))
        assertTrue(drawer.contains("\"main.toolbox\" -> toolboxEntryCount.toString()"))
        assertTrue(drawer.contains("buildToolboxCatalog(navigationEntries).size"))
        assertFalse(drawer.contains("\"main.shizuku_commands\""))
        assertFalse(registry.contains("entryId = \"toolbox.file_manager\""))
        assertFalse(registry.contains("entryId = \"toolbox.agreement\""))
    }

    private fun repositoryFile(relativePath: String): File {
        var current: File? =
            File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(4) {
            val candidate = current?.let { directory -> File(directory, relativePath) }
            if (candidate?.isFile == true) {
                return candidate
            }
            current = current?.parentFile
        }
        throw AssertionError("Repository file not found: $relativePath")
    }
}
