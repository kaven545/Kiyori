package com.kiyori.app.ai.shell

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriSettingsSelectionSheetContractTest {
    @Test
    fun selectionOptionsUseASeparateScrollableRegion() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/ui/components/settings/hub/KiyoriSettingsUi.kt"
            ).readText()

        assertTrue(source.contains("Column(modifier = Modifier.fillMaxWidth().fillMaxHeight())"))
        assertTrue(source.contains("LazyColumn("))
        assertTrue(source.contains("Modifier.fillMaxWidth().weight(1f)"))
        assertTrue(source.contains("itemsIndexed(visibleOptions)"))
    }

    @Test
    fun selectionSheetOwnsItsSettingsThemeBoundary() {
        val source =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/ui/components/settings/hub/KiyoriSettingsUi.kt"
            ).readText()

        assertTrue(source.contains("KiyoriSettingsTheme {"))
        assertTrue(source.contains("KiyoriSettingsSelectionSheetContent("))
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
