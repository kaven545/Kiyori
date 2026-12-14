package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.AttachmentInfo
import com.kiyori.platform.util.ChatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageCoordinationDelegatePureLogicTest {
    @Test
    fun pendingInputTokenEstimateIncludesAttachmentContentAndMetadata() {
        val message = "describe this file"
        val attachment =
            AttachmentInfo(
                filePath = "/tmp/report.txt",
                fileName = "report.txt",
                mimeType = "text/plain",
                fileSize = 128L,
                content = "中文内容".repeat(8),
            )

        val withoutAttachment =
            MessageCoordinationDelegate.estimatePendingInputTokens(message, emptyList())
        val withAttachment =
            MessageCoordinationDelegate.estimatePendingInputTokens(message, listOf(attachment))

        assertEquals(ChatUtils.estimateTokenCount(message), withoutAttachment)
        assertEquals(
            ChatUtils.estimateTokenCount(message) +
                ChatUtils.estimateTokenCount(attachment.content) +
                ChatUtils.estimateTokenCount(attachment.fileName) +
                ChatUtils.estimateTokenCount(attachment.mimeType),
            withAttachment,
        )
        assertTrue(withAttachment > withoutAttachment)
    }
}
