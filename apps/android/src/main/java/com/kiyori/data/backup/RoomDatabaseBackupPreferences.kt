package com.kiyori.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private val Context.databaseBackupDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "database_backup_settings")

class RoomDatabaseBackupPreferences private constructor(private val context: Context) {

    companion object {
        @Volatile private var INSTANCE: RoomDatabaseBackupPreferences? = null

        fun getInstance(context: Context): RoomDatabaseBackupPreferences {
            return INSTANCE ?: synchronized(this) {
                val instance = RoomDatabaseBackupPreferences(context.applicationContext)
                INSTANCE = instance
                instance
            }
        }

        const val DEFAULT_ENABLE_DAILY_BACKUP = false
        const val DEFAULT_MAX_BACKUP_COUNT = 10

        private val KEY_ENABLE_DAILY_BACKUP = booleanPreferencesKey("enable_daily_room_db_backup")
        private val KEY_LAST_BACKUP_DAY = stringPreferencesKey("room_db_backup_last_day")
        private val KEY_LAST_SUCCESS_TIME = longPreferencesKey("room_db_backup_last_success_time")
        private val KEY_LAST_ERROR = stringPreferencesKey("room_db_backup_last_error")
        private val KEY_MAX_BACKUP_COUNT = intPreferencesKey("room_db_backup_max_count")

        internal fun dailyBackupEnabled(preferences: Preferences): Boolean =
            preferences[KEY_ENABLE_DAILY_BACKUP] ?: DEFAULT_ENABLE_DAILY_BACKUP
    }

    val enableDailyBackupFlow: Flow<Boolean> =
        context.databaseBackupDataStore.data.map { dailyBackupEnabled(it) }

    val lastBackupDayFlow: Flow<String?> =
        context.databaseBackupDataStore.data.map { it[KEY_LAST_BACKUP_DAY] }

    val lastSuccessTimeFlow: Flow<Long> =
        context.databaseBackupDataStore.data.map { it[KEY_LAST_SUCCESS_TIME] ?: 0L }

    val lastErrorFlow: Flow<String> =
        context.databaseBackupDataStore.data.map { it[KEY_LAST_ERROR] ?: "" }

    val maxBackupCountFlow: Flow<Int> =
        context.databaseBackupDataStore.data.map { it[KEY_MAX_BACKUP_COUNT] ?: DEFAULT_MAX_BACKUP_COUNT }

    suspend fun isDailyBackupEnabled(): Boolean = enableDailyBackupFlow.first()

    // 与备份写入共用锁：关闭成功返回后，不会有先前已开始的自动备份继续发布文件；
    // 若 WorkManager 调度失败则回滚 DataStore 开关状态，避免设置与调度器脱节（DB-11）。
    suspend fun setDailyBackupEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        RoomDatabaseBackupRestoreLock.mutex.withLock {
            val previousEnabled = isDailyBackupEnabled()
            context.databaseBackupDataStore.edit { it[KEY_ENABLE_DAILY_BACKUP] = enabled }
            try {
                applySchedule(enabled)
            } catch (e: Exception) {
                runCatching {
                    context.databaseBackupDataStore.edit { it[KEY_ENABLE_DAILY_BACKUP] = previousEnabled }
                }
                throw e
            }
        }
    }

    suspend fun syncSchedule() = withContext(Dispatchers.IO) {
        RoomDatabaseBackupRestoreLock.mutex.withLock {
            applySchedule(isDailyBackupEnabled())
        }
    }

    private fun applySchedule(enabled: Boolean) {
        val operation = if (enabled) RoomDatabaseBackupScheduler.ensureScheduled(context)
            else RoomDatabaseBackupScheduler.cancelScheduled(context)
        operation.result.get()
    }

    suspend fun markSuccess(day: String, timestamp: Long) {
        context.databaseBackupDataStore.edit {
            it[KEY_LAST_BACKUP_DAY] = day
            it[KEY_LAST_SUCCESS_TIME] = timestamp
            it[KEY_LAST_ERROR] = ""
        }
    }

    /** 手动备份成功时刷新最近成功时间并清空旧错误，但不覆盖每日自动备份日期标记（DB-10）。 */
    suspend fun markManualSuccess(timestamp: Long) {
        context.databaseBackupDataStore.edit {
            it[KEY_LAST_SUCCESS_TIME] = timestamp
            it[KEY_LAST_ERROR] = ""
        }
    }

    suspend fun markFailure(error: String) {
        context.databaseBackupDataStore.edit { it[KEY_LAST_ERROR] = error }
    }

    suspend fun getMaxBackupCount(): Int = maxBackupCountFlow.first()

    suspend fun setMaxBackupCount(count: Int) {
        val safe = count.coerceIn(1, 100)
        context.databaseBackupDataStore.edit { it[KEY_MAX_BACKUP_COUNT] = safe }
    }
}
