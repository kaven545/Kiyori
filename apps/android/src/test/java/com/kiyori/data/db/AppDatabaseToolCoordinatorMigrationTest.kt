package com.kiyori.data.db

import android.app.Application
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import com.ai.assistance.operit.data.db.AppDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class AppDatabaseToolCoordinatorMigrationTest {
    @Test
    fun migrationPreservesTerminalResultsAndRetainsUnknownRunningOperations() {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val config = SupportSQLiteOpenHelper.Configuration.builder(RuntimeEnvironment.getApplication())
            .callback(object : SupportSQLiteOpenHelper.Callback(26) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE tool_invocation_ledger (callId TEXT PRIMARY KEY NOT NULL, status TEXT NOT NULL, errorMessage TEXT, resultJson TEXT)")
                    db.execSQL("INSERT INTO tool_invocation_ledger VALUES ('done', 'COMPLETED', NULL, '42'), ('active', 'RUNNING', NULL, NULL), ('waiting', 'PENDING', NULL, NULL)")
                    AppDatabase.MIGRATION_25_26.migrate(db)
                }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = error("Unexpected upgrade")
            }).build()
        FrameworkSQLiteOpenHelperFactory().create(config).use { helper ->
            val database = helper.writableDatabase
            database.query("SELECT callId,status,resultJson,operationId,resourceIdentity,authorizationGeneration,executionAttempt,errorMessage FROM tool_invocation_ledger ORDER BY callId").use { cursor ->
                assertTrue(cursor.moveToNext())
                assertEquals("active", cursor.getString(0))
                assertEquals("UNKNOWN", cursor.getString(1))
                assertEquals(1L, cursor.getLong(6))
                assertEquals("TOOL_OWNER_RESTARTED", cursor.getString(7))
                assertTrue(cursor.moveToNext())
                assertEquals("done", cursor.getString(0))
                assertEquals("COMPLETED", cursor.getString(1))
                assertEquals("42", cursor.getString(2))
                assertEquals("", cursor.getString(3))
                assertEquals("", cursor.getString(4))
                assertEquals("", cursor.getString(5))
                assertTrue(cursor.moveToNext())
                assertEquals("PENDING", cursor.getString(1))
                assertEquals(0L, cursor.getLong(6))
                assertFalse(cursor.moveToNext())
            }
        }
    }
}
