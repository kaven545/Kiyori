package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ApiProtocol
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ModelConfigDefaults
import com.ai.assistance.operit.data.model.SummaryTriggerMode
import com.kiyori.platform.logging.KiyoriLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import org.mockito.MockedStatic

class ModelConfigManagerConsistencyTest {
    private lateinit var loggerMock: MockedStatic<KiyoriLogger>

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Before
    fun resetSharedCorruptedState() {
        loggerMock = Mockito.mockStatic(KiyoriLogger::class.java)
        ModelConfigManager.resetCorruptedConfigStateForTesting()
    }

    @After
    fun closeLogger() {
        loggerMock.close()
    }

    @Test
    fun `provider changes calibrate unsupported protocols but preserve legal explicit choices`() = runBlocking {
        val manager = ModelConfigManager(Mockito.mock(Context::class.java), TestStore())
        manager.saveModelConfig(
            ModelConfigData(
                id = "p",
                name = "p",
                apiProviderType = ApiProviderType.OPENAI,
                apiProviderTypeId = ApiProviderType.OPENAI.name,
                apiProtocol = ApiProtocol.OPENAI_RESPONSES,
            )
        )
        assertEquals(ApiProtocol.OPENAI_RESPONSES, manager.getModelConfig("p")!!.apiProtocol)

        val updated = manager.updateModelConfig(
            configId = "p",
            apiKey = "key",
            apiEndpoint = "https://generativelanguage.googleapis.com/v1beta/models",
            modelName = "gemini-2.0-flash",
            apiProviderType = ApiProviderType.GOOGLE,
            apiProviderTypeId = ApiProviderType.GOOGLE.name,
        )
        assertEquals(ApiProviderType.GOOGLE, updated.apiProviderType)
        assertEquals(ApiProtocol.PROVIDER_NATIVE, updated.apiProtocol)
        assertEquals(ApiProtocol.PROVIDER_NATIVE, manager.getModelConfig("p")!!.apiProtocol)

        manager.saveModelConfig(
            ModelConfigData(
                id = "legal-google-chat",
                name = "legal",
                apiProviderType = ApiProviderType.GOOGLE,
                apiProviderTypeId = ApiProviderType.GOOGLE.name,
                apiProtocol = ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            )
        )
        assertEquals(
            ApiProtocol.OPENAI_CHAT_COMPLETIONS,
            manager.getModelConfig("legal-google-chat")!!.apiProtocol,
        )

        manager.saveModelConfig(
            ModelConfigData(
                id = "save-illegal",
                name = "save illegal",
                apiProviderType = ApiProviderType.GOOGLE,
                apiProviderTypeId = ApiProviderType.GOOGLE.name,
                apiProtocol = ApiProtocol.OPENAI_RESPONSES,
            )
        )
        assertEquals(
            ApiProtocol.PROVIDER_NATIVE,
            manager.getModelConfig("save-illegal")!!.apiProtocol,
        )

        val imported = manager.importConfigs(
            """
            [
              {
                "id": "import-illegal",
                "name": "import illegal",
                "apiProviderType": "GOOGLE",
                "apiProviderTypeId": "GOOGLE",
                "apiProtocol": "OPENAI_RESPONSES"
              }
            ]
            """.trimIndent()
        )
        assertEquals(Triple(1, 0, 0), imported)
        assertEquals(
            ApiProtocol.PROVIDER_NATIVE,
            manager.getModelConfig("import-illegal")!!.apiProtocol,
        )

        val pluginConfig = ModelConfigData(
            id = "plugin",
            name = "plugin",
            apiProviderType = ApiProviderType.OTHER,
            apiProviderTypeId = "toolpkg.custom",
            apiProtocol = ApiProtocol.OPENAI_RESPONSES,
        )
        manager.saveModelConfig(pluginConfig)
        assertEquals(pluginConfig, manager.getModelConfig("plugin"))
    }

    @Test
    fun `import deduplicates ids and normalizes legacy fields in a single edit`() = runBlocking {
        val store = CountingStore()
        val manager = ModelConfigManager(Mockito.mock(Context::class.java), store)
        store.updateData {
            mutablePreferencesOf(
                ModelConfigManager.CONFIG_LIST_KEY to json.encodeToString(listOf("existing")),
                stringPreferencesKey("config_existing") to
                    json.encodeToString(ModelConfigData(id = "existing", name = "old")),
            )
        }
        store.resetUpdateCount()

        val result = manager.importConfigs(
            """
            [
              {"id": "existing", "name": "updated", "apiProviderType": "DEEPSEEK", "apiProviderTypeId": "DEEPSEEK"},
              {
                "id": "dup",
                "name": "first",
                "apiProviderType": "GOOGLE",
                "apiProviderTypeId": "GOOGLE",
                "apiProtocol": "OPENAI_RESPONSES",
                "enableMaxContextMode": true,
                "contextLength": 64,
                "maxContextLength": 200
              },
              {"id": "dup", "name": "second", "apiProviderType": "DEEPSEEK", "apiProviderTypeId": "DEEPSEEK"},
              {
                "id": "legacy",
                "name": "legacy",
                "apiProviderType": "OPENAI_RESPONSES",
                "apiProviderTypeId": "OPENAI_RESPONSES",
                "enableMaxContextMode": true,
                "contextLength": 64,
                "maxContextLength": 200
              },
              {"id": "", "name": "missing id"},
              {"id": "noname", "name": ""}
            ]
            """.trimIndent()
        )

        assertEquals(Triple(2, 1, 2), result)
        assertEquals("import must update records and list in one DataStore transaction", 1, store.updateCount)
        assertEquals(listOf("existing", "dup", "legacy"), manager.configListFlow.first())
        assertEquals("updated", manager.getModelConfig("existing")!!.name)

        val deduplicated = manager.getModelConfig("dup")!!
        assertEquals("second", deduplicated.name)
        assertEquals(ApiProviderType.DEEPSEEK, deduplicated.apiProviderType)
        assertEquals(ApiProtocol.OPENAI_CHAT_COMPLETIONS, deduplicated.apiProtocol)
        assertEquals(ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH, deduplicated.contextLength)
        assertFalse(deduplicated.enableMaxContextMode)
        val persistedDup = store.data.first()[stringPreferencesKey("config_dup")].orEmpty()
        assertFalse(persistedDup.contains("\"enableMaxContextMode\":true"))

        val legacy = manager.getModelConfig("legacy")!!
        assertEquals(ApiProtocol.OPENAI_RESPONSES, legacy.apiProtocol)
        assertFalse(legacy.enableMaxContextMode)
        assertEquals(200f, legacy.contextLength)

        // 旧 Max 配置导入后必须能继续走当前上下文更新校验。
        val updatedContext = manager.updateContextSettings("legacy", 100f, 200f, false)
        assertEquals(100f, updatedContext.contextLength)
        assertFalse(updatedContext.enableMaxContextMode)
    }

    @Test
    fun `corrupted config state is shared process wide and clears across manager instances`() = runBlocking {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.getString(R.string.model_config_config_id, "bad")).thenReturn("bad")
        val store = TestStore()
        store.updateData {
            mutablePreferencesOf(
                ModelConfigManager.CONFIG_LIST_KEY to json.encodeToString(listOf("bad")),
                stringPreferencesKey("config_bad") to "{broken",
            )
        }
        val first = ModelConfigManager(context, store)
        val second = ModelConfigManager(context, store)

        val state = first.getModelConfigLoadStateFlow("bad").first()
        assertTrue(state is ModelConfigManager.ModelConfigLoadState.Corrupted)
        assertTrue(first.corruptedConfigIdsFlow.value.contains("bad"))
        assertTrue(second.corruptedConfigIdsFlow.value.contains("bad"))

        second.saveModelConfig(ModelConfigData(id = "bad", name = "repaired"))
        assertFalse(first.corruptedConfigIdsFlow.value.contains("bad"))
        assertFalse(second.corruptedConfigIdsFlow.value.contains("bad"))
        assertNotNull(second.getModelConfig("bad"))
    }

    @Test
    fun `disabling summary bypasses stale absolute threshold while enabling still validates`() = runBlocking {
        val manager = ModelConfigManager(Mockito.mock(Context::class.java), TestStore())
        val saved = ModelConfigData(
            id = "summary",
            name = "summary",
            contextLength = 100f,
            maxContextLength = 200f,
            summaryTriggerMode = SummaryTriggerMode.TOKENS,
            summaryTokenLimit = 240f,
            enableSummary = true,
        )
        manager.saveModelConfig(saved)

        val disabled = manager.updateSummarySettings(
            configId = "summary",
            enableSummary = false,
            summaryTokenThreshold = 0.7f,
            enableSummaryByMessageCount = false,
            summaryMessageCountThreshold = 16,
        )
        assertFalse(disabled.enableSummary)
        assertEquals(240f, disabled.summaryTokenLimit)

        val lowered = manager.updateSummarySettings(
            configId = "summary",
            enableSummary = false,
            summaryTokenThreshold = 0.7f,
            enableSummaryByMessageCount = false,
            summaryMessageCountThreshold = 16,
            summaryTokenLimit = 50f,
        )
        assertEquals(50f, lowered.summaryTokenLimit)
        assertFalse(lowered.enableSummary)

        manager.updateSummarySettings(
            configId = "summary",
            enableSummary = false,
            summaryTokenThreshold = 0.7f,
            enableSummaryByMessageCount = false,
            summaryMessageCountThreshold = 16,
            summaryTokenLimit = 240f,
        )
        var rejected = false
        try {
            manager.updateSummarySettings(
                configId = "summary",
                enableSummary = true,
                summaryTokenThreshold = 0.7f,
                enableSummaryByMessageCount = false,
                summaryMessageCountThreshold = 16,
            )
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("enabling summary must keep the absolute threshold invariant", rejected)
        assertFalse(manager.getModelConfig("summary")!!.enableSummary)
        assertEquals(240f, manager.getModelConfig("summary")!!.summaryTokenLimit)

        val enabled = manager.updateSummarySettings(
            configId = "summary",
            enableSummary = true,
            summaryTokenThreshold = 0.7f,
            enableSummaryByMessageCount = false,
            summaryMessageCountThreshold = 16,
            summaryTokenLimit = 50f,
        )
        assertTrue(enabled.enableSummary)
        assertEquals(50f, enabled.summaryTokenLimit)

        var ratioRejected = false
        try {
            manager.updateSummarySettings(
                configId = "summary",
                enableSummary = true,
                summaryTokenThreshold = 1.2f,
                enableSummaryByMessageCount = false,
                summaryMessageCountThreshold = 16,
            )
        } catch (_: IllegalArgumentException) {
            ratioRejected = true
        }
        assertTrue(ratioRejected)
    }

    @Test
    fun `initialize and create keep list and records in single edits`() = runBlocking {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.getString(R.string.model_config_default_name)).thenReturn("Default")
        val store = CountingStore()
        val manager = ModelConfigManager(context, store)

        manager.initializeIfNeeded()
        assertEquals(1, store.updateCount)
        assertEquals(listOf(ModelConfigManager.DEFAULT_CONFIG_ID), manager.configListFlow.first())
        assertNotNull(manager.getModelConfig(ModelConfigManager.DEFAULT_CONFIG_ID))

        manager.initializeIfNeeded()
        assertEquals("second initialize must not write when list exists", 1, store.updateCount)

        val id = manager.createConfig("created")
        assertEquals(2, store.updateCount)
        assertEquals(
            listOf(ModelConfigManager.DEFAULT_CONFIG_ID, id),
            manager.configListFlow.first(),
        )
        assertNotNull(manager.getModelConfig(id))

        manager.deleteConfig(id)
        assertEquals(3, store.updateCount)
        assertEquals(listOf(ModelConfigManager.DEFAULT_CONFIG_ID), manager.configListFlow.first())
        assertTrue(store.readString("config_$id") == null)
    }

    private open class TestStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(mutablePreferencesOf())
        private val mutex = Mutex()
        override val data = state.asStateFlow()
        open override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                transform(state.value.toMutablePreferences()).also { state.value = it }
            }

        suspend fun readString(key: String): String? =
            data.first()[stringPreferencesKey(key)]
    }

    private class CountingStore : TestStore() {
        var updateCount: Int = 0
            private set

        fun resetUpdateCount() {
            updateCount = 0
        }

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences {
            updateCount++
            return super.updateData(transform)
        }
    }
}
