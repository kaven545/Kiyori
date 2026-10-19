package com.kiyori.feature.token

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.ai.assistance.operit.ui.features.token.model.TabConfig
import com.ai.assistance.operit.ui.features.token.model.UrlConfig
import com.kiyori.feature.token.preferences.UrlConfigManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ServiceConsolePersistenceTest {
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
