package com.kiyori.feature.settings

import androidx.compose.ui.text.AnnotatedString
import com.ai.assistance.operit.data.model.ModelConfigSummary
import com.kiyori.feature.settings.screens.matchingConfigurations
import com.kiyori.feature.settings.sections.apiKeyVisualTransformation
import com.kiyori.feature.settings.sections.keyPageCount
import com.kiyori.feature.settings.sections.keyPageIndices
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelConfigSettingsContractTest {
    @Test
    fun `pool pages cover every key once and clamp after removal`() {
        for (size in listOf(0, 1, 8, 9, 20, 21, 41, 256)) {
            val visited = (0 until keyPageCount(size)).flatMap { keyPageIndices(size, it) }
            assertEquals((0 until size).toList(), visited)
        }
        assertTrue(keyPageIndices(0, 12).isEmpty())
        assertEquals(0..7, keyPageIndices(8, 1))
        assertEquals(0..7, keyPageIndices(30, -1))
        assertEquals(16..20, keyPageIndices(21, 5))
    }

    @Test
    fun `hidden keys never expose short values or prefixes and offsets stay stable`() {
        for (key in listOf("x", "abcdefgh", "0123456789abcdef")) {
            val input = AnnotatedString(key)
            val hidden = apiKeyVisualTransformation(false).filter(input)
            assertEquals(key.length, hidden.text.length)
            assertTrue(hidden.text.text.none { it in key })
            for (index in 0..key.length) {
                assertEquals(index, hidden.offsetMapping.originalToTransformed(index))
                assertEquals(index, hidden.offsetMapping.transformedToOriginal(index))
            }
            assertEquals(input, apiKeyVisualTransformation(true).filter(input).text)
        }
    }

    @Test
    fun `configuration picker preserves identities and excludes private URLs`() {
        val first = ModelConfigSummary("a", "Studio", "Alpha,Beta", "https://private.invalid")
        val second = ModelConfigSummary("b", "Studio", "Gamma")
        val profiles = listOf(first, second)
        assertEquals(profiles, matchingConfigurations(profiles, "  "))
        assertEquals(profiles, matchingConfigurations(profiles, "studio"))
        assertEquals(listOf(first), matchingConfigurations(profiles, " BeTa "))
        assertTrue(matchingConfigurations(profiles, "private.invalid").isEmpty())
    }

    @Test
    fun `provider switch clears credentials and provider specific fields`() {
        val source = repositoryFile(SETTINGS_SOURCE + "sections/ModelApiSettingsSection.kt").readText()

        assertTrue(source.contains("fun resetCredentialsForProviderSwitch()"))
        assertTrue(source.contains("apiKeyInput = \"\""))
        assertTrue(source.contains("resetStoredKeyPoolOnNextPersist = true"))
        assertTrue(source.contains("resetStoredKeyPool = resetStoredKeyPoolOnNextPersist"))
        assertTrue(source.contains("updateApiKeyPoolSettings("))
        assertTrue(source.contains("enableGoogleSearchInput = false"))
        assertTrue(source.contains("enableClaude1hPromptCacheInput = false"))
        assertTrue(source.contains("disableEncryptedReasoningReplayInput = false"))
        assertTrue(source.contains("LaunchedEffect(config.id, config.apiKey)"))
        assertTrue(source.contains("LaunchedEffect(config.id, config.apiProviderTypeId, config.apiProtocol)"))
    }

    @Test
    fun `context summary editors register every debounce with the save coordinator`() {
        val screen = repositoryFile(SETTINGS_SOURCE + "screens/ContextSummarySettingsScreen.kt").readText()

        assertTrue(screen.contains("rememberModelConfigSaveCoordinator()"))
        assertTrue(screen.contains("context-summary:context:"))
        assertTrue(screen.contains("context-summary:summary:"))
        assertTrue(screen.contains("context-summary:custom-rules:"))
        assertTrue(screen.contains("context-summary:history"))
        assertFalse(screen.contains("Locale.getDefault"))

        val modelScreen = repositoryFile(SETTINGS_SOURCE + "screens/ModelConfigScreen.kt").readText()
        assertTrue(modelScreen.contains("item(key = \"model_api_\${config.id}\")"))
        assertTrue(modelScreen.contains("item(key = \"context_summary_\${config.id}\")"))
        assertTrue(modelScreen.contains("item(key = \"model_parameters_\${config.id}\")"))
        assertTrue(modelScreen.contains("item(key = \"advanced_\${config.id}\")"))
        assertTrue(modelScreen.contains("context-summary:context:"))
        assertTrue(modelScreen.contains("context-summary:summary:"))
        assertTrue(modelScreen.contains("CoroutineStart.LAZY"))
        assertTrue(modelScreen.contains("connectionTestJob === thisJob"))
        assertFalse(modelScreen.contains("Locale.getDefault"))
    }

    @Test
    fun `model parameters validate input debounce persistence and refresh services`() {
        val source = repositoryFile(SETTINGS_SOURCE + "sections/ModelParametersSection.kt").readText()

        assertTrue(source.contains("currentValueForTypeSwitch("))
        assertTrue(source.contains("NumericInputResult.OutOfRange"))
        assertTrue(source.contains("isValidObjectParameterJson(it)"))
        assertTrue(source.contains("parameterSaveMutex"))
        assertTrue(source.contains("parameterAutoSaveRequests"))
        assertTrue(source.contains("EnhancedAIService.refreshAllServices(configManager.appContext)"))
        assertTrue(source.contains("key(parameter.id, parameter.valueType)"))
        assertFalse(source.contains("TemperatureRecommendationRow"))
    }

    @Test
    fun `functional tests release created services keep errors and offer retry`() {
        val screen = repositoryFile(SETTINGS_SOURCE + "screens/FunctionalConfigScreen.kt").readText()

        assertTrue(screen.contains("lazyService.isInitialized()"))
        assertTrue(screen.contains("lazyService.value.release()"))
        assertTrue(screen.contains("loadRetryToken"))
        assertTrue(screen.contains("R.string.toolbox_retry"))
        assertTrue(screen.contains("testResult = null"))
        assertFalse(screen.contains("delay(5000)"))
        assertTrue(screen.contains("FunctionType.SUMMARY") && screen.contains("EnhancedAIService.getInstance(context)"))
        assertTrue(screen.contains("FunctionType.TITLE_GENERATION"))
        assertTrue(screen.contains("FunctionType.TRANSLATION"))
    }

    @Test
    fun `upstream apply waits for binding checks and backup import refreshes services`() {
        val picker =
            repositoryFile(SETTINGS_SOURCE + "components/UpstreamModelPickerSheet.kt").readText()
        val applyIndex = picker.indexOf("onApplySelection(selectedModels)")
        assertTrue(applyIndex >= 0)
        val applyBlock = picker.substring(applyIndex, (applyIndex + 140).coerceAtMost(picker.length))
        assertFalse(applyBlock.contains("dismissDrawer()"))

        val backup = repositoryFile(SETTINGS_SOURCE + "screens/ChatBackupSettingsScreen.kt").readText()
        assertTrue(backup.contains("modelConfigManager.importConfigs(jsonContent)"))
        assertTrue(backup.contains("EnhancedAIService.refreshAllServices(context)"))
    }

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = current?.let { directory -> File(directory, relativePath) }
            if (candidate?.isFile == true) return candidate
            current = current?.parentFile
        }
        throw AssertionError("Repository file not found: $relativePath")
    }

    private companion object {
        const val SETTINGS_SOURCE =
            "apps/android/src/main/java/com/kiyori/feature/settings/"
    }
}
