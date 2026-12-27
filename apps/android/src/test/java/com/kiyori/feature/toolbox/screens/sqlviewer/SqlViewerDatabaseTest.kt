package com.kiyori.feature.toolbox.screens.sqlviewer

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
class SqlViewerDatabaseTest {
    @Test fun realTableCatalogQueryAndPagingRespectAggregateLimits() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val helper = FrameworkSQLiteOpenHelperFactory().create(SupportSQLiteOpenHelper.Configuration.builder(context)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) { db.execSQL("CREATE TABLE sample(id INTEGER, body TEXT)") }
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build())
        val database = helper.writableDatabase
        database.beginTransaction()
        try {
            repeat(5600) { database.execSQL("INSERT INTO sample VALUES(?, ?)", arrayOf<Any>(it, "内容,$it\nsecond line")) }
            database.setTransactionSuccessful()
        } finally { database.endTransaction() }
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val store = ViewModelStore()
        try {
            val model = SqlViewerViewModel(context, { database }, dispatcher)
            store.put("database", model)
            model.loadTables(); runCurrent()
            assertTrue(model.tables.value.contains("sample"))
            model.runQuery("SELECT * FROM sample ORDER BY id", 800, 0, true, false); runCurrent()
            repeat(5) { model.loadNextPage(); runCurrent() }
            assertEquals(4800, model.state.value.result!!.rows.size)
            model.loadNextPage(); runCurrent()
            assertTrue(model.state.value.error!!.contains("5000"))
            assertEquals(4800, model.state.value.result!!.rows.size)
            assertFalse(model.state.value.isRunning)
            model.runQuery("SELECT '" + "x".repeat(500_001) + "' FROM sample LIMIT 8", 50, 0, false, false); runCurrent()
            assertTrue(model.state.value.error!!.contains("400 万"))
            assertEquals(4800, model.state.value.result!!.rows.size)
            model.returnToDirectory()
            assertNull(model.state.value.result)
            assertNull(model.state.value.error)
            assertEquals(800, model.state.value.pageSize)
            assertTrue("sample" in model.tables.value)
            model.runQuery(sqlTableQuery("sample", true), 50, 0, true, false)
            model.returnToDirectory()
            assertTrue(model.state.value.isRunning)
            runCurrent()
            assertEquals(listOf("id", "body"), model.state.value.result!!.rows.map { it[1] })
            assertFalse(model.state.value.canPaginate)
            model.runQuery(sqlTableQuery("sample", false), 50, 0, true, false)
            runCurrent()
            assertEquals(50, model.state.value.result!!.rows.size)
        } finally { store.clear(); Dispatchers.resetMain(); helper.close() }
    }

    @Test fun writeConfirmationAndCsvKeepSqlAndCellBoundaries() {
        listOf("-- comment\nDELETE FROM sample", "WITH c AS (SELECT 1) DELETE FROM sample", "PRAGMA user_version=2", "DROP TABLE sample")
            .forEach { assertTrue(it, sqlViewerRequiresConfirmation(it)) }
        listOf("/*comment*/ SELECT * FROM sample", "EXPLAIN SELECT 1", "PRAGMA table_info(\"sample\")", "PRAGMA database_list")
            .forEach { assertFalse(it, sqlViewerRequiresConfirmation(it)) }
        assertEquals("\"odd\"\"table\"", quoteSqlIdentifier("odd\"table"))
        assertEquals("\"a\"\r\n\"x,\"\"y\"\"\nsecond\"", sqlResultCsv(listOf("a"), listOf(listOf("x,\"y\"\nsecond"))))
    }
}
