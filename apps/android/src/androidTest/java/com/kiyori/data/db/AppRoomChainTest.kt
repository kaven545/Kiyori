package com.kiyori.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppRoomChainTest {
    @Test
    fun version37FreshDatabaseAndReopenMatchKaptExport() = runBlocking<Unit> {
        // Read the test APK's reviewed export; a missing asset must not silently create a new baseline.
        assertEquals(37, AppDatabase.CURRENT_SCHEMA_VERSION)
        val path = "${AppDatabase::class.java.name}/37.json"
        val schema = InstrumentationRegistry.getInstrumentation().context.assets.open(path)
            .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()).getJSONObject("database") }
        assertEquals(37, schema.getInt("version"))
        val identity = schema.getString("identityHash")
        assertTrue(identity.isNotBlank())
        val entities = schema.getJSONArray("entities")
        val expected = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }
        assertTrue(expected.containsAll(listOf("chats", "messages", "agent_projects", "agent_project_chats")))
        assertEquals(expected.size, expected.toSet().size)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "room-chain-${UUID.randomUUID()}.db"
        val file = context.getDatabasePath(name)
        check(!file.exists())
        val chat = ChatEntity(id = "schema-probe", title = "fixture", createdAt = 1L, updatedAt = 1L)
        try {
            repeat(2) { pass ->
                val room = Room.databaseBuilder(context, AppDatabase::class.java, name)
                    .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                    .build()
                try {
                    val db = room.openHelper.writableDatabase
                    assertEquals(37, db.version)
                    db.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use {
                        assertTrue(it.moveToFirst())
                        assertEquals(identity, it.getString(0))
                        assertFalse(it.moveToNext())
                    }
                    val tables = mutableSetOf<String>()
                    db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use {
                        while (it.moveToNext()) tables.add(it.getString(0))
                    }
                    assertEquals(emptySet<String>(), expected.toSet() - tables)
                    val dao = room.chatDao()
                    if (pass == 0) dao.insertChat(chat)
                    assertEquals(chat, dao.getChatById(chat.id))
                    db.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
                } finally {
                    room.close()
                }
            }
        } finally {
            if (file.exists()) assertTrue("Could not remove the test database", context.deleteDatabase(name))
        }
    }
}
