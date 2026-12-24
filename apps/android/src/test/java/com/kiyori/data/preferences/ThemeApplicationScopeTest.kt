package com.kiyori.data.preferences

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeApplicationScopeTest {
    @Test
    fun `applyPortableThemeScheme guards THEME_MODE USE_SYSTEM_THEME and FONT_SCALE behind applyGlobalThemeAndFont`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/data/preferences/UserPreferencesManager.kt",
        ).readText()
        val methodStart = source.indexOf("suspend fun applyPortableThemeScheme(")
        assertTrue("applyPortableThemeScheme must exist", methodStart >= 0)
        val methodBody = source.substring(methodStart, (methodStart + 3500).coerceAtMost(source.length))

        assertTrue(methodBody.contains("applyGlobalThemeAndFont: Boolean = true"))
        assertTrue(methodBody.contains("if (applyGlobalThemeAndFont) {\n                preferences[THEME_MODE] = safe.themeMode\n                preferences[USE_SYSTEM_THEME] = safe.useSystemTheme\n            }"))
        assertTrue(methodBody.contains("if (applyGlobalThemeAndFont) {\n                preferences[FONT_SCALE] = safe.fontScale\n            }"))
    }

    @Test
    fun `ThemeSchemesTab defaults apply confirmation scope to chat-only`() {
        val source = repositoryFile(
            "apps/android/src/main/java/com/kiyori/feature/settings/screens/theme/ThemeSchemesTab.kt",
        ).readText()
        assertTrue(source.contains("var applyIncludeGlobalThemeAndFont by remember { mutableStateOf(false) }"))
        assertTrue(source.contains("applyIncludeGlobalThemeAndFont = false"))
        assertTrue(source.contains("applyGlobalThemeAndFont = applyGlobalThemeAndFont"))
    }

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
