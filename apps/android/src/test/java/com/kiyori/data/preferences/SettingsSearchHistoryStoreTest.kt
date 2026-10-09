package com.kiyori.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsSearchHistoryStoreTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun normalizesDeduplicatesPromotesAndBoundsOnlySubmittedQueries() {
        assertEquals(listOf("API Key", "主题"), recordSettingsSearch(listOf("主题", "api key"), "  API \n Key  "))
        assertEquals(listOf("主题"), recordSettingsSearch(listOf("主题"), " \n "))
        val history = (1..70).fold(emptyList<String>()) { values, index -> recordSettingsSearch(values, "设置$index") }
        assertEquals(50, history.size)
        assertEquals("设置70", history.first())
        assertEquals("设置21", history.last())
    }

    @Test fun commitsConcurrentWritesDeletionAndClearInDataStoreTransactions() = runBlocking {
        val data = object : DataStore<Preferences> {
            override val data = MutableStateFlow(emptyPreferences())
            private val mutex = Mutex()
            override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = mutex.withLock {
                transform(data.value).also { data.value = it }
            }
        }
        val store = SettingsSearchHistoryStore(data)
        coroutineScope { (1..20).map { async { store.record("设置$it") } }.awaitAll() }
        assertEquals(20, store.history.first().size)
        store.delete(setOf("设置1", "设置2"))
        assertEquals(18, store.history.first().size)
        assertFalse(store.history.first().contains("设置1"))
        store.clear()
        assertTrue(store.history.first().isEmpty())
    }

    @Test fun persistsQueryAcrossRealFileReopen() = runBlocking {
        // DataStore 1.0 的 File.renameTo 在 Windows 不能替换既有文件；事务行为由上例覆盖，
        // 此处只验证真实序列化/重开，Android 的原子替换另属设备文件系统验收。
        val file = File(temporary.root, "history.preferences_pb")
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val first = SettingsSearchHistoryStore(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file }))
        try {
            assertTrue(first.history.first().isEmpty())
            first.record("主题")
        } finally { firstScope.coroutineContext.job.cancelAndJoin() }
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val reopened = SettingsSearchHistoryStore(PreferenceDataStoreFactory.create(scope = secondScope, produceFile = { file }))
            assertEquals(listOf("主题"), reopened.history.first())
        } finally { secondScope.coroutineContext.job.cancelAndJoin() }
    }

    @Test fun damagedHistoryIsReportedAndNeverOverwrittenByRecord() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val data = PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(temporary.root, "damaged.preferences_pb") })
            val key = stringPreferencesKey("queries_v1")
            data.edit { it[key] = "{broken" }
            val store = SettingsSearchHistoryStore(data)
            try { store.record("主题"); fail("Corrupt history must fail visibly") } catch (_: kotlinx.serialization.SerializationException) { }
            assertEquals("{broken", data.data.first()[key])
        } finally { scope.coroutineContext.job.cancelAndJoin() }
    }
}
