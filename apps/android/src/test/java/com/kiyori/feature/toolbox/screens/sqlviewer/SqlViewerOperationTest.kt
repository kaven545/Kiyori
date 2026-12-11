package com.kiyori.feature.toolbox.screens.sqlviewer

import android.content.Context
import android.database.Cursor
import android.os.CancellationSignal
import androidx.lifecycle.ViewModelStore
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.*

@OptIn(ExperimentalCoroutinesApi::class)
class SqlViewerOperationTest {
    @Test fun `duplicate query is excluded and paging keeps the result snapshot after invalid draft input`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val store = ViewModelStore()
        try {
            val database = mock<SupportSQLiteDatabase>()
            val capturedQueries = mutableListOf<String>()
            whenever(database.query(any<SupportSQLiteQuery>(), anyOrNull<CancellationSignal>())).thenAnswer { invocation ->
                val query = invocation.getArgument<SupportSQLiteQuery>(0)
                capturedQueries.add(query.sql)
                mock<Cursor>().also { cursor ->
                    whenever(cursor.columnNames).thenReturn(arrayOf("id"))
                    whenever(cursor.moveToNext()).thenReturn(true, false)
                    whenever(cursor.getType(0)).thenReturn(Cursor.FIELD_TYPE_INTEGER)
                    whenever(cursor.getLong(0)).thenReturn(1L)
                }
            }
            val state = SqlViewerViewModel(mock<Context>(), { database }, dispatcher)
            store.put("sql", state)
            state.runQuery("SELECT id FROM chats", 1, 0, true, false)
            state.runQuery("SELECT another FROM chats", 50, 0, true, false)
            assertTrue(state.state.value.isRunning)
            runCurrent()
            verify(database, times(1)).query(any<SupportSQLiteQuery>(), anyOrNull<CancellationSignal>())
            assertFalse(state.state.value.isRunning)
            state.runQuery("SELECT invalid", 0, 0, true, false)
            assertNotNull(state.state.value.error)
            state.loadNextPage()
            state.loadNextPage()
            runCurrent()
            assertTrue(capturedQueries.contains("SELECT * FROM (\nSELECT id FROM chats\n) LIMIT 1 OFFSET 1"))
            assertEquals(2, state.state.value.result!!.rows.size)
            assertEquals(1, state.state.value.pageSize)
            assertNull(state.state.value.error)
        } finally { store.clear(); Dispatchers.resetMain() }
    }

    @Test fun `cancelQuery stops in-flight query and prevents stale publication`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        val store = ViewModelStore()
        try {
            val database = mock<SupportSQLiteDatabase>()
            val state = SqlViewerViewModel(mock<Context>(), { database }, dispatcher)
            store.put("sql", state)
            state.runQuery("SELECT id FROM chats", 50, 0, true, false)
            assertTrue(state.state.value.isRunning)
            state.cancelQuery()
            assertFalse(state.state.value.isRunning)
            assertEquals("查询已取消", state.state.value.message)
            runCurrent()
            verify(database, never()).query(any<SupportSQLiteQuery>(), anyOrNull<CancellationSignal>())
        } finally { store.clear(); Dispatchers.resetMain() }
    }
}
