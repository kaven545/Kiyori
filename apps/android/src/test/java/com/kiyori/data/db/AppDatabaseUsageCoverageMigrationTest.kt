package com.kiyori.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import com.ai.assistance.operit.data.db.AppDatabase
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.times
import org.mockito.kotlin.verify

class AppDatabaseUsageCoverageMigrationTest {
    @Test fun migrationOnlyAddsUnknownCoverageWithoutRewritingHistoricalRows() {
        val database = mock<SupportSQLiteDatabase>()
        AppDatabase.MIGRATION_24_25.migrate(database)
        val statements = argumentCaptor<String>()
        verify(database, times(6)).execSQL(statements.capture())
        val sql = statements.allValues
        for (table in listOf("chats", "messages", "message_variants")) {
            for (column in listOf("providerReasoningMetricRequestCount", "providerCacheWriteMetricRequestCount")) {
                assertTrue(sql.contains("ALTER TABLE `$table` ADD COLUMN `$column` INTEGER NOT NULL DEFAULT 0"))
            }
        }
        assertFalse(sql.any { it.contains("UPDATE") || it.contains("DELETE") || it.contains("DROP") })
    }
}
