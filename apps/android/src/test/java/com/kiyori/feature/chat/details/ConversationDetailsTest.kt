package com.kiyori.feature.chat.details

import android.app.Application
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.kiyori.data.audit.ConversationAuditExportFormat
import com.kiyori.data.audit.ConversationAuditLoadedPayload
import com.kiyori.data.audit.ConversationAuditSearchMatch
import com.kiyori.data.audit.ConversationAuditSearchPage
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h720dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConversationDetailsTest {
    @get:Rule val compose = createComposeRule()
    private val stamp = 1_788_140_000_000L
    private val event = ConversationAuditEventEntity("event-1", "chat", 11, stamp, stamp, "TOOL", "TOOL_RESULT",
        "assistant", "已核对两份记录中的日期", previousEventSha256 = "a".repeat(64), eventSha256 = "b".repeat(64),
        visibility = "VISIBLE", terminalState = "COMPLETED")
    private val history = listOf(
        ChatMessage("user", "把访谈整理成三条要点。", timestamp = stamp),
        ChatMessage("ai", "引文".repeat(6300) + "会议纪要：共识与分歧", stamp + 1, roleName = "校对助手"),
        ChatMessage("ai", "日期已核对，第二份记录多出一条反馈。", stamp + 2, roleName = "校对助手",
            provider = "Example", modelName = "Local", variantCount = 2, selectedVariantIndex = 1),
    )
    private var reads = 0
    private var older = 0
    private var edits = 0
    private var searches = 0
    private val notes = mutableListOf<String>()
    private val exports = mutableListOf<ConversationAuditExportFormat>()
    private var chat by mutableStateOf("chat")
    private var loading by mutableStateOf(false)
    private var generating by mutableStateOf(false)

    private fun mount(scale: Float = 1f) {
        compose.setContent {
            KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                    ConversationDetailsScreen(
                        audit = ConversationAuditEntity(chat, 1, "COMPLETE", 11, 11, "b".repeat(64), 11, stamp, stamp),
                        events = if (loading) emptyList() else listOf(event.copy(chatId = chat)),
                        messages = if (loading) emptyList() else history,
                        storedPayloadBytes = 80, hasOlderEvents = true, isLoadingOlderEvents = false, isGenerating = generating,
                        onEditMessage = { _, _ -> edits++; false },
                        onLoadPayloads = {
                            reads++
                            listOf(ConversationAuditLoadedPayload("来源", 1, "tool", "text/plain", "utf-8", "第二份访谈".toByteArray()))
                        },
                        onSearchEvents = { _, _ ->
                            searches++
                            ConversationAuditSearchPage(listOf(ConversationAuditSearchMatch(event, "第二份访谈的日期")), 11, null)
                        },
                        onLoadOlderEvents = { older++ },
                        onExport = { exports += it; exports.size == 2 },
                        onAddAnnotation = { notes += it; notes.size == 2 }, onClose = { fail() },
                        isLoading = loading, loadError = null, onRetryLoading = {}, taskChatId = chat,
                    )
                }
            }
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/outputs/agent-task-qa/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun previewLocatesLatestAndMessageSearchOpensTheMatchingPageWithoutEditing() {
        mount()
        compose.onNodeWithText("已加载 3 条消息").performScrollTo().performClick()
        compose.onNodeWithText("版本 2 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("编辑消息").assertIsEnabled()
        compose.runOnIdle { generating = true }
        compose.onNodeWithContentDescription("编辑消息").assertIsNotEnabled()
        compose.runOnIdle { generating = false }
        compose.onNode(hasSetTextAction()).performTextReplacement("会议纪要")
        val hit = hasText("会议纪要", substring = true) and !hasSetTextAction()
        compose.waitUntil(10_000) { compose.onAllNodes(hit).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hit).assertIsDisplayed()
        capture("message-hit")
        compose.onNodeWithText("校对助手").performClick()
        compose.onNodeWithText("第 2 / 2 页", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("定位匹配").performClick()
        compose.waitForIdle()
        val body = compose.onNode(hit).fetchSemanticsNode()
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        assertTrue(body.config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts))
        val layout = layouts.single()
        val box = layout.getBoundingBox(layout.layoutInput.text.text.indexOf("会议纪要"))
        val center = body.positionInRoot + box.center
        assertTrue(body.boundsInRoot.contains(center))
        compose.onNodeWithText("用户").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("查看全部").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("查看全部").performScrollTo().performClick()
        compose.onNodeWithText("把访谈整理成三条要点。").assertIsDisplayed()
        capture("messages")
        assertEquals(0, edits)
        assertEquals(0, reads)
    }

    @Test fun failedRevisionPreservesDraftUntilChatChanges() {
        mount()
        compose.onNodeWithText("消息").performClick()
        compose.onNodeWithText("把访谈整理成三条要点。").performClick()
        compose.onNodeWithContentDescription("编辑消息").performClick()
        compose.onNodeWithText("保存修订").assertIsNotEnabled()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextReplacement("我的修订")
        compose.onNodeWithText("保存修订").performClick()
        compose.onNodeWithText("保存未完成", substring = true).assertExists()
        compose.onNodeWithText("我的修订").assertExists()
        assertEquals(1, edits)
        compose.runOnIdle { chat = "other" }
        compose.onNodeWithText("我的修订").assertDoesNotExist()
        compose.onNodeWithText("概览").assertIsSelected()
    }

    @Test fun timelineOnlyLoadsExpandedPayloadAndRawSearchDoesNotReadTheTranscript() {
        mount()
        compose.onNodeWithText("审计").performClick()
        compose.onNodeWithText("工具结果").assertIsDisplayed()
        compose.onNodeWithText("已完成").assertIsDisplayed()
        compose.onNodeWithText("TOOL_RESULT", substring = true).assertDoesNotExist()
        capture("timeline")
        assertEquals(0, reads)
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("审计详情").performClick()
        compose.onNodeWithText("记录完整").assertIsDisplayed()
        compose.onNodeWithText("b".repeat(64), substring = true).assertExists()
        compose.onNodeWithText("关闭").performClick()
        compose.onNodeWithText(event.summary).performClick()
        compose.onNodeWithText("第二份访谈").performScrollTo().assertIsDisplayed()
        assertEquals(1, reads)
        capture("timeline-open")
        compose.onNodeWithText("详情").performClick()
        compose.onNodeWithText("eventType=TOOL_RESULT", substring = true).assertExists()
        compose.onNodeWithText("工具结果").performScrollTo().assert(hasContentDescription("收起")).performClick()
        compose.onNodeWithText("第二份访谈").assertDoesNotExist()
        compose.onNodeWithText(event.summary).performClick()
        compose.waitForIdle()
        assertEquals(2, reads)
        compose.onNodeWithText("原始事件").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("未加载的内容")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("加载更早事件").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("加载更早事件").performClick()
        assertEquals(1, older)
        assertEquals(0, searches)
        compose.onNodeWithText("时间线").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("日期")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第二份访谈的日期").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, searches)
        compose.onNodeWithText("原始事件").performClick()
        compose.onNodeWithText("未加载的内容").assertExists()
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("添加诊断备注").performClick()
        compose.onNodeWithText("追加注释").assertIsNotEnabled()
        assertTrue(notes.isEmpty() && exports.isEmpty())
    }

    @Test fun failedNoteAndExportStayOpenAndRetryOnlyAfterExplicitAction() {
        mount()
        compose.onNodeWithText("审计").performClick()
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("添加诊断备注").performClick()
        val draft = compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        draft.performTextInput("核对原始资料")
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("放弃未保存的修改？").assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        draft.assertTextContains("核对原始资料")
        assertTrue(notes.isEmpty())
        compose.onNodeWithText("追加注释").performClick()
        compose.onNodeWithText("修改内容已保留", substring = true).performScrollTo().assertIsDisplayed()
        draft.assertTextContains("核对原始资料")
        compose.onNodeWithText("追加注释").performClick()
        compose.onNodeWithText("追加注释").assertDoesNotExist()
        assertEquals(listOf("核对原始资料", "核对原始资料"), notes)
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("导出对话审计").performClick()
        assertTrue(exports.isEmpty())
        compose.onNodeWithText("导出 AI 诊断", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("导出未完成", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("导出完整审计包", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("导出对话详情").assertDoesNotExist()
        assertEquals(listOf(ConversationAuditExportFormat.AI_DIAGNOSTICS_MARKDOWN,
            ConversationAuditExportFormat.COMPLETE_AUDIT_PACKAGE), exports)
        assertEquals(0, reads)
        assertEquals(0, edits)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h540dp-night-mdpi")
    fun noBlankResultsDuringLoadAndLargeFontRawRemainsReachable() {
        loading = true
        mount(1.5f)
        compose.onNodeWithText("消息").assertIsDisplayed().performClick()
        compose.onNodeWithText("当前对话还没有可显示的消息").assertDoesNotExist()
        compose.runOnIdle { loading = false }
        compose.onNodeWithText("AI").assertIsDisplayed()
        capture("messages-large")
        compose.onNodeWithText("审计").assertIsDisplayed().performClick()
        compose.onNodeWithText("原始事件").assertIsDisplayed().performClick()
        compose.onNodeWithText("加载更早事件").performScrollTo().assertIsEnabled()
        capture("audit-raw-large")
    }

    @Test fun excerptRespectsSupplementaryCharactersAndDoesNotLoseLateMatches() {
        val text = "😀".repeat(4000) + "A目标" + "😀".repeat(1000)
        val excerpt = messageExcerpt(text, "目标")
        assertTrue(excerpt.contains("目标"))
        assertTrue(excerpt.length < 500)
        assertEquals(excerpt, excerpt.toByteArray().decodeToString())
        assertEquals("", messageExcerpt("", "xyz"))
    }
}
