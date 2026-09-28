package com.ai.assistance.operit.data.backup

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomDatabaseBackupPreferencesTest {
    @Test fun `absent preference is off without overriding explicit old choices`() {
        val key = booleanPreferencesKey("enable_daily_room_db_backup")
        assertFalse(RoomDatabaseBackupPreferences.dailyBackupEnabled(emptyPreferences()))
        assertTrue(RoomDatabaseBackupPreferences.dailyBackupEnabled(preferencesOf(key to true)))
        assertFalse(RoomDatabaseBackupPreferences.dailyBackupEnabled(preferencesOf(key to false)))
    }
}
