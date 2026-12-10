package com.kiyori.app.shell

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 独立阅读窗口必须满足公共抽屉和设置页面的宿主契约。 */
class KiyoriAiDrawerHostContractTest {
    @Test
    fun settingsFooterSurvivesSystemSurfaceFiltering() {
        val settings = entry("main.settings", NavigationSurface.MAIN_SIDEBAR_SYSTEM)
        val entries = listOf(entry("main.other", NavigationSurface.MAIN_SIDEBAR_SYSTEM), settings)

        val selected = selectKiyoriAiDrawerEntries(entries)

        assertEquals(listOf("main.settings"), selected.map { it.entryId })
        assertSame(settings, selected.single { it.entryId == "main.settings" })
    }

    @Test
    fun drawerPreservesToolRoutesPluginArgumentsAndCatalogOrder() {
        val entries = listOf(
            entry("plugin.second", NavigationSurface.MAIN_SIDEBAR_PLUGINS)
                .copy(routeArgs = mapOf("module" to "second")),
            entry("main.ai_chat", NavigationSurface.MAIN_SIDEBAR_AI),
            entry("toolbox.reading", NavigationSurface.TOOLBOX),
            entry("main.packages", NavigationSurface.MAIN_SIDEBAR_TOOLS),
            entry("main.settings", NavigationSurface.MAIN_SIDEBAR_SYSTEM),
        )

        val selected = selectKiyoriAiDrawerEntries(entries)

        assertEquals(entries, selected)
        entries.indices.forEach { index -> assertSame(entries[index], selected[index]) }
        assertEquals(mapOf("module" to "second"), selected.first().routeArgs)
    }

    @Test
    fun emptyCatalogDoesNotFabricateNavigationState() {
        assertTrue(selectKiyoriAiDrawerEntries(emptyList()).isEmpty())
    }

    @Test
    fun bothHostsUseSharedProjectionAndReaderProvidesSettingsThemeBeforeModelPage() {
        val main = source("app/KiyoriApp.kt")
        val reader = source("feature/reading/ReaderHostAiChatActivity.kt")
        val projection = "selectKiyoriAiDrawerEntries(navigationModel.navigationEntries)"
        assertTrue(main.contains(projection))
        assertTrue(reader.contains(projection))
        // 两条进入路径汇合于此分支；主题不能放在 ModelConfigScreen 调用之后或聊天分支内。
        val modelBranch = reader.substringAfter("if (showModelConfig) {")
            .substringBefore("ReaderHostAiChatContent(")
        assertTrue(Regex("KiyoriSettingsTheme\\s*\\{\\s*ModelConfigScreen\\(").containsMatchIn(modelBranch))
    }

    private fun entry(id: String, surface: NavigationSurface) = NavigationEntrySpec(
        entryId = id,
        routeId = "route.$id",
        surface = surface,
        title = id,
        icon = Icons.Default.Home,
    )

    private fun source(relative: String): String {
        var directory: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = directory?.let { File(it, "apps/android/src/main/java/com/kiyori/$relative") }
            if (candidate?.isFile == true) return candidate.readText()
            directory = directory?.parentFile
        }
        error("Cannot locate source $relative")
    }
}
