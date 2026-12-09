package com.kiyori.platform.util.crash

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.ai.assistance.operit.ui.error.CrashReportDetails
import com.ai.assistance.operit.ui.error.CrashReportLoadState
import com.ai.assistance.operit.ui.error.CrashReportOperation
import com.ai.assistance.operit.ui.error.CrashReportScreen
import com.ai.assistance.operit.util.crash.CrashReportRecord
import com.ai.assistance.operit.util.crash.CrashReportType
import com.kiyori.design.theme.resolveThemeColorScheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class, qualifiers = "en-w320dp-h460dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CrashReportScreenTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun missingAppReportStillProvidesRecoveryAndLogs() {
        val clicks = mutableListOf<String>()
        compose.setContent { screen(CrashReportLoadState.Missing, isPlayer = false, clicks = clicks) }

        compose.onNodeWithText("Copy report").assertDoesNotExist()
        compose.onNodeWithText("Restart Kiyori").assertIsEnabled().performScrollTo().performClick()
        compose.onNodeWithText("Export App Logs", ignoreCase = true).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("restart", "logs"), clicks) }
    }

    @Test
    fun playerReportExposesRecoveryActionsAndExpandableStackInShortWindow() {
        val report = CrashReportRecord(
            reportId = "00000000-0000-0000-0000-000000000001",
            createdAtEpochMs = 1L,
            type = CrashReportType.PLAYER_RUNTIME_FATAL,
            processName = "com.kiyori:player",
            processId = 123,
            runtimeGeneration = 2L,
            throwableText = "IllegalStateException: codec stopped\n    at Player.decode(Player.kt:12)",
        )
        val clicks = mutableListOf<String>()
        compose.setContent {
            screen(CrashReportLoadState.Ready(CrashReportDetails(report)), isPlayer = true, clicks = clicks)
        }
        capture("compact-player")

        compose.onNodeWithText("Restart video player", ignoreCase = true).performScrollTo().performClick()
        compose.onNodeWithText("Return to Kiyori").performScrollTo().performClick()
        compose.onNodeWithText("Share report").performScrollTo().performClick()
        compose.onNodeWithText("Save report").performScrollTo().performClick()
        compose.onNodeWithText("at Player.decode", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Exception stack trace").performScrollTo().performClick()
        compose.onNodeWithText("at Player.decode", substring = true).assertExists()
        compose.runOnIdle { assertEquals(listOf("restart", "return", "share", "save"), clicks) }
    }

    @Test
    fun missingPlayerGenerationHasNoRestartAndExportOperationBlocksDuplicateActions() {
        compose.setContent {
            screen(CrashReportLoadState.Failed, isPlayer = true, operation = CrashReportOperation.EXPORTING_LOGS)
        }

        compose.onNodeWithText("Restart video player", ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Return to Kiyori").assertIsNotEnabled()
        compose.onNodeWithText("Export App Logs", ignoreCase = true).assertIsNotEnabled()
        compose.onNodeWithText("Exporting app logs…").assertExists()
        compose.onNodeWithText("Try again").assertExists()
    }

    @Test
    @Config(qualifiers = "en-w900dp-h560dp-night")
    fun wideDarkWindowKeepsDiagnosticsBesideRecovery() {
        val report = CrashReportRecord(
            reportId = "00000000-0000-0000-0000-000000000002",
            createdAtEpochMs = 1L,
            type = CrashReportType.APP_FATAL,
            processName = "com.kiyori",
            processId = 124,
            threadName = "main",
            throwableText = "IllegalArgumentException: unsupported state value",
        )
        compose.setContent { screen(CrashReportLoadState.Ready(CrashReportDetails(report)), isPlayer = false) }

        val actions = compose.onNodeWithText("Restart Kiyori").fetchSemanticsNode().boundsInRoot
        val details = compose.onNodeWithText("Diagnostic details").fetchSemanticsNode().boundsInRoot
        assertTrue("Recovery and report details should occupy separate columns", actions.right < details.left)
        capture("wide-app-dark")
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val output = File("build/outputs/crash-report-qa/$name.png")
        output.parentFile?.mkdirs()
        output.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Composable
    private fun screen(
        state: CrashReportLoadState,
        isPlayer: Boolean,
        operation: CrashReportOperation? = null,
        clicks: MutableList<String> = mutableListOf(),
    ) {
        MaterialTheme(colorScheme = resolveThemeColorScheme(isSystemInDarkTheme())) {
            CrashReportScreen(
                loadState = state,
                isPlayer = isPlayer,
                operation = operation,
                notice = null,
                onRetry = { clicks += "retry" },
                onRestart = { clicks += "restart" },
                onReturn = { clicks += "return" },
                onCopy = { clicks += "copy" },
                onShare = { clicks += "share" },
                onSave = { clicks += "save" },
                onExportLogs = { clicks += "logs" },
                onDismissNotice = {},
            )
        }
    }
}
