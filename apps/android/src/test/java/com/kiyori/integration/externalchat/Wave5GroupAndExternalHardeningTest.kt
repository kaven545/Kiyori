package com.kiyori.integration.externalchat

import android.app.Application
import androidx.compose.ui.graphics.Color
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.feature.chat.components.resolveChatInputProgressPresentation
import com.kiyori.platform.services.core.ChatTurnAdmissionCoordinator
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.platform.services.core.MessageCoordinationDelegate
import com.kiyori.runtime.config.FunctionalPrompts
import com.kiyori.runtime.tools.ToolProgressBus
import com.kiyori.runtime.tools.ToolProgressEvent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class Wave5GroupAndExternalHardeningTest {

    @Test
    fun externalSanitizerPreservesCodeIndentationListsAndMarkdownLineBreaks() = runBlocking {
        val pythonSnippet = "if enabled:\n    save_draft()\n"
        assertEquals(
            pythonSnippet,
            ExternalChatResponseSanitizer.sanitize(pythonSnippet, returnToolStatus = false),
        )

        val nestedList = "父项\n  - 子项\n    - 孙项"
        assertEquals(
            nestedList,
            ExternalChatResponseSanitizer.sanitize(nestedList, returnToolStatus = false),
        )

        val markdownHardBreak = "第一行  \n第二行"
        assertEquals(
            markdownHardBreak,
            ExternalChatResponseSanitizer.sanitize(markdownHardBreak, returnToolStatus = false),
        )

        val yamlWithTool = "<status type=\"running\">working</status>\nname:\n  title: 示例\n<tool name=\"read_file\"></tool>\n  nested: true"
        val sanitizedYaml = ExternalChatResponseSanitizer.sanitize(yamlWithTool, returnToolStatus = false)
        assertNotNull(sanitizedYaml)
        assertTrue(sanitizedYaml!!.contains("  title: 示例"))
        assertTrue(sanitizedYaml.contains("  nested: true"))
    }

    @Test
    fun groupPlannerParserEnforcesMaxRoundsDistinguishesSilentInvalidAndAmbiguousNames() {
        val memberIds = setOf("m1", "m2", "m3")
        val memberNames = mapOf("m1" to "设计师", "m2" to "开发", "m3" to "开发")

        // 合法 5 轮允许同一人跨轮发言
        val fiveRoundsJson = """{"rounds":[["m1"],["m2"],["m1"],["m3"],["m1"]]}"""
        val valid = MessageCoordinationDelegate.parseGroupPlannedRounds(fiveRoundsJson, memberIds, memberNames)
        assertTrue(valid is MessageCoordinationDelegate.GroupPlanParseResult.Valid)
        assertEquals(5, (valid as MessageCoordinationDelegate.GroupPlanParseResult.Valid).rounds.size)

        // 超过 5 轮拒绝而不静默裁剪
        val sixRoundsJson = """{"rounds":[["m1"],["m2"],["m1"],["m2"],["m1"],["m2"]]}"""
        val exceeded = MessageCoordinationDelegate.parseGroupPlannedRounds(sixRoundsJson, memberIds, memberNames)
        assertTrue(exceeded is MessageCoordinationDelegate.GroupPlanParseResult.ExceededMaxRounds)
        assertEquals(
            FunctionalPrompts.MAX_GROUP_ORCHESTRATION_ROUNDS,
            (exceeded as MessageCoordinationDelegate.GroupPlanParseResult.ExceededMaxRounds).maxRounds,
        )

        // 有意静默 [[]] 和全 speak=false
        assertEquals(
            MessageCoordinationDelegate.GroupPlanParseResult.Silent,
            MessageCoordinationDelegate.parseGroupPlannedRounds("""{"rounds":[[]]}""", memberIds, memberNames),
        )
        assertEquals(
            MessageCoordinationDelegate.GroupPlanParseResult.Silent,
            MessageCoordinationDelegate.parseGroupPlannedRounds(
                """{"rounds":[[{"id":"m1","speak":false}]]}""",
                memberIds,
                memberNames,
            ),
        )

        // 未知 ID 或同名歧义返回 Invalid，唯一名称允许兼容映射
        assertTrue(
            MessageCoordinationDelegate.parseGroupPlannedRounds("""{"rounds":[["unknown_id"]]}""", memberIds, memberNames)
                is MessageCoordinationDelegate.GroupPlanParseResult.Invalid
        )
        assertTrue(
            MessageCoordinationDelegate.parseGroupPlannedRounds("""{"rounds":[["开发"]]}""", memberIds, memberNames)
                is MessageCoordinationDelegate.GroupPlanParseResult.Invalid
        )
        val uniqueNameMapped = MessageCoordinationDelegate.parseGroupPlannedRounds(
            """{"rounds":[["设计师"]]}""",
            memberIds,
            memberNames,
        )
        assertTrue(uniqueNameMapped is MessageCoordinationDelegate.GroupPlanParseResult.Valid)
        assertEquals(
            listOf("m1"),
            (uniqueNameMapped as MessageCoordinationDelegate.GroupPlanParseResult.Valid).rounds.single().map { it.id },
        )
    }

    @Test
    fun groupPlannerUserSummaryIncludesStructuredAttachmentAndReplyCuesWithoutLeakingPaths() {
        val summary = MessageCoordinationDelegate.buildGroupPlannerUserSummary(
            userText = "",
            attachments = listOf(
                AttachmentInfo(
                    filePath = "/secret/private/diagram.png",
                    fileName = "diagram.png",
                    mimeType = "image/png",
                    fileSize = 1024L,
                )
            ),
            replyToMessage = ChatMessage(sender = "ai", content = "这是初稿", roleName = "设计师"),
            useEnglish = false,
        )
        assertTrue(summary.contains("图片 1 项"))
        assertTrue(summary.contains("设计师"))
        assertTrue(!summary.contains("/secret/private"))
    }

    @Test
    fun sharedAdmissionCoordinatorPreventsConcurrentCrossWindowSubmitOnSameChat() {
        val coordinator = ChatTurnAdmissionCoordinator()
        val first = coordinator.tryAdmit("shared-chat")
        val second = coordinator.tryAdmit("shared-chat")
        val otherChat = coordinator.tryAdmit("other-chat")

        assertTrue(first is ChatTurnSubmissionResult.Accepted)
        assertTrue(second is ChatTurnSubmissionResult.Busy)
        assertTrue(otherChat is ChatTurnSubmissionResult.Accepted)
        assertEquals(
            (first as ChatTurnSubmissionResult.Accepted).receipt.turnId,
            (second as ChatTurnSubmissionResult.Busy).activeTurnId,
        )
    }

    @Test
    fun toolProgressBusIsolatesChatsAndProgressProjectionTreatsUnknownAsIndeterminate() {
        ToolProgressBus.clearAll()
        ToolProgressBus.update("grep_code", 0.4f, "scanning A", chatId = "chat-a")
        ToolProgressBus.update("grep_code", 0.8f, "scanning B", chatId = "chat-b")

        assertEquals("scanning A", ToolProgressBus.getProgressForChat("chat-a")?.message)
        assertEquals("scanning B", ToolProgressBus.getProgressForChat("chat-b")?.message)

        ToolProgressBus.clearForChat("chat-a")
        assertNull(ToolProgressBus.getProgressForChat("chat-a"))
        assertEquals("scanning B", ToolProgressBus.getProgressForChat("chat-b")?.message)

        // 未知进度（Receiving / Processing / -1f 工具事件）均为不确定进度 null
        val receiving = resolveChatInputProgressPresentation(
            inputState = InputProcessingState.Receiving("Receiving"),
            toolProgressEvent = null,
            baseColor = Color.Blue,
            baseMessage = "Receiving",
        )
        assertTrue(receiving.isIndeterminate)
        assertNull(receiving.determinateProgress)

        val unknownTool = resolveChatInputProgressPresentation(
            inputState = InputProcessingState.ExecutingTool("unzip_files"),
            toolProgressEvent = ToolProgressEvent("unzip_files", -1f, "准备解压"),
            baseColor = Color.Blue,
            baseMessage = "unzip",
        )
        assertTrue(unknownTool.isIndeterminate)
        assertEquals("准备解压", unknownTool.message)

        val knownTool = resolveChatInputProgressPresentation(
            inputState = InputProcessingState.ExecutingTool("grep_code"),
            toolProgressEvent = ToolProgressEvent("grep_code", 0.5f, "已读取 5/10"),
            baseColor = Color.Blue,
            baseMessage = "grep",
        )
        assertEquals(0.5f, knownTool.determinateProgress)
        ToolProgressBus.clearAll()
    }
}
