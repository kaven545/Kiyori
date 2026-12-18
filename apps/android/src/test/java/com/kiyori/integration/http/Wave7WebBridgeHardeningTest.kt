package com.kiyori.integration.http

import android.app.Application
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.integrations.http.WebActionResponse
import com.ai.assistance.operit.integrations.http.WebChatActionRequest
import com.ai.assistance.operit.integrations.http.WebCreateChatRequest
import com.ai.assistance.operit.integrations.http.WebErrorResponse
import com.ai.assistance.operit.integrations.http.WebSelectChatRequest
import com.ai.assistance.operit.integrations.http.WebUploadedAttachment
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Wave 7 回归验证（BRIDGE-01..11）：覆盖上传配额/Unicode 显示名/旁车元数据恢复、
 * 未受理回合持久化副本定向回收、缺失源文件拒绝放行、以及新增协议模型序列化契约。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class Wave7WebBridgeHardeningTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private inline fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("kiyori_wave7_bridge_").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `BRIDGE-06 display filename preserves Unicode while storage extension stays safe ASCII`() {
        assertEquals(
            "年度报告（终版）.pdf",
            WebChatUploadQuotaStore.sanitizeDisplayFilename("../../年度报告（终版）.pdf")
        )
        assertEquals(
            "测试:图片🎉.png",
            WebChatUploadQuotaStore.sanitizeDisplayFilename("C:\\fakepath\\测试:图片🎉.png")
        )
        assertEquals(".pdf", WebChatUploadQuotaStore.sanitizeStorageExtension("年度报告.PDF"))
        assertEquals("", WebChatUploadQuotaStore.sanitizeStorageExtension("无后缀文件"))
        assertEquals("", WebChatUploadQuotaStore.sanitizeStorageExtension("bad.exe!@#"))

        val used = HashSet<String>()
        assertEquals("报告.pdf", WebChatUploadQuotaStore.deduplicateDisplayName("报告.pdf", used))
        assertEquals("报告_2.pdf", WebChatUploadQuotaStore.deduplicateDisplayName("报告.pdf", used))
        assertEquals("报告_3.pdf", WebChatUploadQuotaStore.deduplicateDisplayName("报告.pdf", used))
    }

    @Test
    fun `BRIDGE-06 and BRIDGE-07 sidecar restores Unicode filename and mime across store restart`() =
        withTempDir { root ->
            val uploadDir = File(root, "uploads").apply { mkdirs() }
            val now = AtomicLong(1_700_000_000_000L)
            val store1 = WebChatUploadQuotaStore(
                uploadDir = uploadDir,
                uploadTtlMs = 60_000L,
                nowProvider = { now.get() }
            )

            val payload = "中文附件内容".toByteArray(Charsets.UTF_8)
            val attachmentId = "att-unicode-001"
            val storedFile = File(uploadDir, "$attachmentId.txt")
            storedFile.writeBytes(payload)

            val reservation = store1.tryReserve(payload.size.toLong())
            assertNotNull(reservation)
            val committed = store1.commit(
                reservation = reservation!!,
                attachmentId = attachmentId,
                record = UploadedAttachmentRecord(
                    attachment = AttachmentInfo(
                        filePath = storedFile.absolutePath,
                        fileName = "会议纪要-2026.txt",
                        mimeType = "text/plain; charset=utf-8",
                        fileSize = payload.size.toLong()
                    ),
                    storedFile = storedFile,
                    createdAt = now.get()
                )
            )
            assertTrue(committed)

            // 模拟进程重启后重建 store：应通过 .meta.json 精确还原原中文文件名与 MIME
            val store2 = WebChatUploadQuotaStore(
                uploadDir = uploadDir,
                uploadTtlMs = 60_000L,
                nowProvider = { now.get() + 5_000L }
            )
            val restored = store2.get(attachmentId)
            assertNotNull(restored)
            assertEquals("会议纪要-2026.txt", restored!!.attachment.fileName)
            assertEquals("text/plain; charset=utf-8", restored.attachment.mimeType)
            assertEquals(now.get() + 60_000L, restored.expiresAtMs)

            // 过期后详细租约申请应返回明确失效 ID，而不是静默吞掉
            now.addAndGet(65_000L)
            val expiredResult = store2.acquireForConsumptionDetailed(listOf(attachmentId))
            assertTrue(expiredResult is UploadLeaseAcquireResult.InvalidOrExpired)
            assertEquals(
                listOf(attachmentId),
                (expiredResult as UploadLeaseAcquireResult.InvalidOrExpired).missingIds
            )
        }

    @Test
    fun `BRIDGE-05 unaccepted durable batch cleans only its created files and rejects missing source`() =
        withTempDir { root ->
            val uploadDir = File(root, "uploads").apply { mkdirs() }
            val durableDir = File(root, "durable").apply { mkdirs() }
            val existingHistoryFile = File(durableDir, "historical-keep.txt").apply {
                writeText("keep me")
            }

            val store = WebChatUploadQuotaStore(uploadDir = uploadDir)
            val f1 = File(uploadDir, "id1.txt").apply { writeText("first") }
            val f2 = File(uploadDir, "id2.txt").apply { writeText("second") }

            val r1 = store.tryReserve(f1.length())!!
            assertTrue(
                store.commit(
                    r1,
                    "id1",
                    UploadedAttachmentRecord(
                        AttachmentInfo(f1.absolutePath, "重名.txt", "text/plain", f1.length()),
                        f1,
                        System.currentTimeMillis()
                    )
                )
            )
            val r2 = store.tryReserve(f2.length())!!
            assertTrue(
                store.commit(
                    r2,
                    "id2",
                    UploadedAttachmentRecord(
                        AttachmentInfo(f2.absolutePath, "重名.txt", "text/plain", f2.length()),
                        f2,
                        System.currentTimeMillis()
                    )
                )
            )

            val acquired = store.acquireForConsumptionDetailed(listOf("id1", "id2"))
            assertTrue(acquired is UploadLeaseAcquireResult.Acquired)
            val lease = (acquired as UploadLeaseAcquireResult.Acquired).lease

            val batch = store.promoteLeaseToDurableBatch(lease, durableDir)
            assertEquals(2, batch.attachments.size)
            assertEquals(listOf("重名.txt", "重名_2.txt"), batch.attachments.map { it.fileName })
            assertTrue(batch.createdFiles.all { it.isFile })

            // 未受理回合回收时，只清理本次创建的副本，绝不影响历史文件
            batch.cleanupUnacceptedFiles()
            assertTrue(batch.createdFiles.none { it.exists() })
            assertTrue(existingHistoryFile.isFile)

            // 若某个源文件在提升前已被删除，必须抛出 IOException 且回滚已拷贝的前置副本
            assertTrue(f2.delete())
            try {
                store.promoteLeaseToDurableBatch(lease, durableDir)
                fail("Expected IOException when source file is missing")
            } catch (_: IOException) {
                // expected
            }
            val remainingFiles = durableDir.listFiles().orEmpty().map { it.name }
            assertEquals(listOf("historical-keep.txt"), remainingFiles)
        }

    @Test
    fun `BRIDGE-01 BRIDGE-02 BRIDGE-07 protocol DTOs serialize expected wire fields`() {
        val selectJson = json.encodeToString(WebSelectChatRequest(syncActivePrompt = true))
        assertTrue(selectJson.contains("\"sync_active_prompt\":true"))

        val createJson = json.encodeToString(
            WebCreateChatRequest(title = "新会话", syncActivePrompt = false)
        )
        assertTrue(createJson.contains("\"sync_active_prompt\":false"))

        val actionReqJson = json.encodeToString(WebChatActionRequest(chatId = "chat-42"))
        assertTrue(actionReqJson.contains("\"chat_id\":\"chat-42\""))

        val actionRespJson = json.encodeToString(
            WebActionResponse(success = true, status = "started", message = "已开始")
        )
        assertTrue(actionRespJson.contains("\"status\":\"started\""))

        val uploadedJson = json.encodeToString(
            WebUploadedAttachment(
                attachmentId = "u1",
                fileName = "中文.pdf",
                mimeType = "application/pdf",
                fileSize = 123L,
                expiresAt = 999_999L
            )
        )
        assertTrue(uploadedJson.contains("\"expires_at\":999999"))

        val errorJson = json.encodeToString(
            WebErrorResponse(
                error = "attachment_expired",
                expiredAttachmentIds = listOf("u1", "u2")
            )
        )
        assertTrue(errorJson.contains("\"expired_attachment_ids\":[\"u1\",\"u2\"]"))
    }
}
