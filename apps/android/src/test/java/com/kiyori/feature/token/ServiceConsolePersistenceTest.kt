package com.kiyori.feature.token

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.ai.assistance.operit.ui.features.token.model.TabConfig
import com.ai.assistance.operit.ui.features.token.model.UrlConfig
import com.kiyori.feature.token.preferences.UrlConfigManager
import com.kiyori.feature.token.preferences.serviceConsoleOptions
import com.kiyori.feature.token.preferences.serviceConsolePresets
import com.kiyori.feature.token.preferences.serviceConsoleIdentity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ServiceConsolePersistenceTest {
    @Test fun legacyDeepSeekAndPresetShareOneVisibleIdentityWithoutLosingSavedTabs() = runTest {
        val preset = serviceConsolePresets.first()
        val saved = preset.copy(signInUrl = "https://PLATFORM.deepseek.com:443/sign_in",
            tabs = listOf(TabConfig("个人栏目", "https://platform.deepseek.com/profile")))
        val manager = UrlConfigManager(SnapshotStore()) { saved }
        val options = serviceConsoleOptions(manager.customConfigFlow.first(), manager.presets)
        assertEquals(manager.presets.size, options.size)
        assertEquals(1, options.count { it.name == "DeepSeek" })
        assertEquals(saved.tabs, options.first().tabs)
        assertEquals(serviceConsoleIdentity(preset), serviceConsoleIdentity(saved))
        manager.selectPreset(preset)
        assertEquals(saved, manager.customConfigFlow.first())
        assertEquals(preset, manager.urlConfigFlow.first())
        val separate = saved.copy(signInUrl = "https://platform.deepseek.com.example.org/")
        assertEquals(manager.presets.size + 1, serviceConsoleOptions(separate, manager.presets).size)
    }
    // 验证真实配置序列化、DataStore 事务和重建读取；Android 文件原子替换属于设备验收。
    private class SnapshotStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(data.value).also { data.value = it } }
    }
    @Test fun presetSwitchingNeverOverwritesCustomConfigurationAndInvalidSaveIsAtomic() = runTest {
        val store = SnapshotStore()
        val custom = UrlConfig("个人控制台", "https://example.org/console", listOf(TabConfig("密钥", "https://example.org/keys")))
        val manager = UrlConfigManager(store) { custom }
        manager.saveUrlConfig(custom)
        for (preset in manager.presets) {
            manager.selectPreset(preset)
            assertEquals(preset, manager.urlConfigFlow.first())
            assertEquals(custom, manager.customConfigFlow.first())
        }
        manager.selectPreset(null)
        assertEquals(custom, manager.urlConfigFlow.first())
        assertThrows(IllegalArgumentException::class.java) { kotlinx.coroutines.runBlocking {
            manager.saveUrlConfig(custom.copy(signInUrl = "javascript:alert(1)"))
        } }
        assertEquals(custom, manager.urlConfigFlow.first())
        assertEquals(custom, UrlConfigManager(store) { error("Saved configuration must be read") }.urlConfigFlow.first())
    }
}
