package com.kiyori.ui.components

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriBottomDrawerMigrationContractTest {
    @Test
    fun productionUiHasOneModalBottomDrawerImplementation() {
        val productionRoot =
            repositoryFile("apps/android/src/main/java").toPath()
        val productionSources =
            productionRoot
                .toFile()
                .walkTopDown()
                .filter { file -> file.isFile && file.extension == "kt" }
                .toList()

        productionSources.forEach { sourceFile ->
            assertFalse(
                "${sourceFile.path} still uses Material ModalBottomSheet",
                sourceFile.readText().contains("ModalBottomSheet("),
            )
        }

        // The file context menu became a centered Dialog in 5580c23f9. Its own source contract
        // protects that presentation; only actual bottom drawers belong in this consumer list.
        val requiredConsumers =
            listOf(
                "apps/android/src/main/java/com/kiyori/feature/bilibili/BiliPartSheet.kt",
                "apps/android/src/main/java/com/kiyori/feature/chat/components/ChatArea.kt",
                "apps/android/src/main/java/com/kiyori/feature/settings/components/ModelNameTagEditor.kt",
                "apps/android/src/main/java/com/kiyori/feature/settings/components/UpstreamModelPickerSheet.kt",
                "apps/android/src/main/java/com/kiyori/feature/settings/screens/UserPreferencesSettingsScreen.kt",
                "apps/android/src/main/java/com/kiyori/feature/settings/sections/ModelApiSettingsSection.kt",
                "apps/android/src/main/java/com/kiyori/feature/toolbox/screens/sqlviewer/SqlViewerScreen.kt",
                "apps/android/src/main/java/com/kiyori/feature/toolbox/screens/anima/AnimaWorkspacePanels.kt",
                "apps/android/src/main/java/com/kiyori/feature/toolbox/screens/imageprocessing/ImageWorkbenchScreen.kt",
                "apps/android/src/main/java/com/kiyori/feature/toolbox/screens/imagegeneration/LocalPromptEditor.kt",
                "apps/android/src/main/java/com/kiyori/feature/toolbox/screens/imagegeneration/LocalImageViewer.kt",
                "apps/android/src/main/java/com/kiyori/feature/browser/WebSessionHistorySheet.kt",
                "apps/android/src/main/java/com/kiyori/feature/browser/WebSessionWebElementOverlays.kt",
                "apps/android/src/main/java/com/kiyori/app/ai/shell/KiyoriSettingsUi.kt",
            )
        requiredConsumers.forEach { relativePath ->
            assertTrue(
                "$relativePath must use the shared modal drawer host",
                repositoryFile(relativePath).readText().contains("KiyoriModalBottomDrawer("),
            )
        }
    }

    private fun repositoryFile(relativePath: String): File {
        var current: File? =
            File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(4) {
            val candidate = current?.let { directory -> File(directory, relativePath) }
            if (candidate?.isFile == true || candidate?.isDirectory == true) {
                return candidate
            }
            current = current?.parentFile
        }
        throw AssertionError("Repository file not found: $relativePath")
    }
}
