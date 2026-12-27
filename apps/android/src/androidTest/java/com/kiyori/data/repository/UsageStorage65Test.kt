package com.kiyori.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.MessageEntity
import com.ai.assistance.operit.data.model.OperitArchivedChat
import com.ai.assistance.operit.data.model.OperitArchivedMessage
import com.ai.assistance.operit.data.model.OperitArchivedMessageVariant
import com.ai.assistance.operit.data.model.OperitChatArchive
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UsageStorage65Test {
    /** 仅用独立临时库验证归档字段映射后的读取。导入冲突由历史管理器负责。 */
    @Test
    fun archive() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "usage-window-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).build()
        val window = UsageWindow(Instant.parse("2025-03-10T04:05:00Z").toEpochMilli(), ZoneId.of("Asia/Shanghai"))
        val first = window.start(30)
        val reported = ChatMessage(
            sender = "ai", timestamp = first, provider = "P", modelName = "m",
            inputTokens = 100, outputTokens = 5, cachedInputTokens = 70,
            providerRequestCount = 1, providerUsageRequestCount = 1, providerCacheMetricRequestCount = 1,
            providerTotalInputTokens = 100, providerUncachedInputTokens = 100, providerCacheMetricPromptTokens = 100,
        )
        val archive = OperitChatArchive(
            formatVersion = 4,
            chats = listOf(OperitArchivedChat(
                id = "c", title = "Chat", inputTokens = 100, outputTokens = 5,
                providerRequestCount = 1, providerUsageRequestCount = 1, providerCacheMetricRequestCount = 1,
                providerTotalInputTokens = 100, providerUncachedInputTokens = 100, providerCacheMetricPromptTokens = 100,
                messages = listOf(
                    OperitArchivedMessage(
                        reported,
                        variants = listOf(OperitArchivedMessageVariant(1, "variant", inputTokens = 900)),
                    ),
                    OperitArchivedMessage(reported.copy(
                        timestamp = first + 1, inputTokens = 0, outputTokens = 0, cachedInputTokens = 0,
                        providerTotalInputTokens = 0, providerUncachedInputTokens = 0, providerCacheMetricPromptTokens = 0,
                    )),
                    OperitArchivedMessage(ChatMessage(
                        sender = "ai", timestamp = window.through, inputTokens = 30, outputTokens = 2, cachedInputTokens = 20,
                    )),
                    OperitArchivedMessage(reported.copy(timestamp = first - 1)),
                    OperitArchivedMessage(reported.copy(timestamp = window.through + 1)),
                    OperitArchivedMessage(reported.copy(sender = "user", timestamp = first + 2)),
                ),
            )),
        )
        try {
            val db = open()
            val before = try {
                val chat = archive.chats.single()
                db.chatDao().insertChat(ChatEntity.fromChatHistory(chat.toChatHistory()))
                chat.messages.forEachIndexed { index, message ->
                    db.messageDao().insertMessage(MessageEntity.fromChatMessage(chat.id, message.baseMessage, index))
                    message.variants.forEach {
                        db.messageVariantDao().insertVariant(it.toEntity(chat.id, message.baseMessage.timestamp))
                    }
                }
                readUsageHistory(db, window)
            } finally {
                db.close()
            }
            val reopened = open()
            try {
                val result = readUsageHistory(reopened, window)
                assertEquals(before, result)
                assertEquals(6, result.totalMessages)
                assertEquals(1, result.totalChats)
                assertEquals(mapOf("c" to "Chat"), result.titles)
                assertEquals(listOf(first, first + 1, window.through), result.records.map { it.timestamp })
                assertEquals(listOf(
                    UsageAmounts(100, 0, 0, 100, 1, estimated = false, incomplete = false),
                    UsageAmounts(0, 0, 0, 0, 1, estimated = false, incomplete = false),
                    UsageAmounts(30, 2, null, null, null, estimated = true, incomplete = false),
                ), result.records.map { it.amounts })
                val top = result.topChats.single()
                assertEquals(100L, top.inputTokens)
                assertEquals(0L, top.outputTokens)
                assertEquals(0L, top.cachedReadTokens)
                val unchanged = requireNotNull(reopened.messageDao().getMessageByTimestamp("c", first))
                assertEquals(70, unchanged.cachedInputTokens)
                assertEquals(5, unchanged.outputTokens)
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
