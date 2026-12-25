package com.kiyori.feature.knowledge.screens

import android.app.Application
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.ai.assistance.operit.data.model.CloudEmbeddingConfig
import com.ai.assistance.operit.data.model.EmbeddingDimensionUsage
import com.ai.assistance.operit.data.model.EmbeddingRebuildProgress
import com.ai.assistance.operit.data.model.MemorySearchConfig
import com.ai.assistance.operit.data.model.MemorySearchPreset
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.feature.knowledge.screens.dialogs.MemoryLibrarySettingsSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MemorySettingsInteractionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun localDraftCanBeTriedWithoutSavingAndSurvivesDismissalPrompt() {
        val trial = mutableStateOf(false)
        val autoUpdateFlow = kotlinx.coroutines.flow.MutableStateFlow(false)
        var saved: MemorySearchConfig? = null
        var tried: MemorySearchConfig? = null
        var dismissed = false
        var scanned = false
        compose.setContent {
            KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                MemoryLibrarySettingsSheet(
                    presetLabel = { it.labelResource() },
                    currentConfig = MemorySearchConfig(),
                    autoSaveIntervalMinutes = 15,
                    memoryExtractionCustomRules = "",
                    cloudConfig = CloudEmbeddingConfig(),
                    dimensionUsage = EmbeddingDimensionUsage(),
                    rebuildProgress = EmbeddingRebuildProgress(),
                    error = null,
                    isRebuilding = false,
                    onRetryUsage = { scanned = true },
                    onDismiss = { dismissed = true },
                    onSave = { config, _, _, _, _, _ -> saved = config },
                    onRebuild = { error("No cloud index configured") },
                    onSimulateSearch = { trial.value = true },
                    showSimulation = trial.value,
                    simulation = { draft -> SideEffect { tried = draft } },
                    enableMemoryAutoUpdateFlowOverride = autoUpdateFlow,
                    onSetMemoryAutoUpdateOverride = { autoUpdateFlow.value = it },
                )
            }
        }

        compose.onNodeWithText("保存").assertIsNotEnabled()
        compose.onNodeWithText("语义联想 · 云端").assertIsNotEnabled()
        compose.onNodeWithText("记得编号、人名或原句时调高。").assertDoesNotExist()
        compose.onNodeWithText("精确查找").performScrollTo().performClick()
        compose.onNodeWithText("用这套方案试搜").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(MemorySearchPreset.PRECISE.config, tried)
            assertNull(saved)
            trial.value = false
        }
        compose.onNodeWithText("精确查找").assertIsSelected()
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.onNodeWithText("继续编辑").performClick()
        compose.onNodeWithText("手动调整权重").performScrollTo().performClick()
        compose.onNodeWithText("记得编号、人名或原句时调高。").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("保存").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(tried, saved)
            assertFalse(dismissed)
            assertFalse(scanned)
        }
    }
}
