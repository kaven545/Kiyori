package com.kiyori.feature.chat.details

import android.app.Application
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.kiyori.data.audit.ConversationAuditExportFormat
import com.kiyori.data.audit.ConversationAuditExportProgress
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
    private var holdExport = false
    private var stoppedExport = false
    private var chat by mutableStateOf("chat")
    private var loading by mutableStateOf(false)
    private var generating by mutableStateOf(false)

    @Test
    fun visibleBackReturnsToConversationOnce() {
        var closed = 0
        mount(onClose = { closed++ })
        compose.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, closed) }
    }

    private fun mount(scale: Float = 1f, messagesReady: Boolean = false, onClose: () -> Unit = { fail() }) {
        compose.setContent {
            KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                    ConversationDetailsScreen(
                        runtimeCard = {}, // 本组用例使用未绑定外部引擎的会话，不访问设备密钥库。
                        audit = ConversationAuditEntity(chat, 1, "COMPLETE", 11, 11, "b".repeat(64), 11, stamp, stamp),
                        events = if (loading) emptyList() else listOf(event.copy(chatId = chat)),
                        messages = if (loading && !messagesReady) emptyList() else history,
                        isLoadingMessages = loading && !messagesReady,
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
                        onExport = { format, report ->
                            exports += format
                            if (holdExport) {
                                report(ConversationAuditExportProgress.Verifying(17, 42))
                                try {
                                    kotlinx.coroutines.awaitCancellation()
                                } finally {
                                    stoppedExport = true
                                }
                            }
                            exports.size == 2
                        },
                        onAddAnnotation = { notes += it; notes.size == 2 }, onClose = onClose,
                        isLoading = loading, loadError = null, onRetryLoading = {}, chatId = chat,
                    )
                }
            }
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File(requireNotNull(System.getProperty("kiyori.test.output")), "agent-task-qa/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test fun messagesStayAvailableDuringAuditLoading() {
        loading = true
        mount(messagesReady = true)
        compose.onNodeWithText("编队").assertIsDisplayed()
        compose.onNodeWithText("消息").performClick()
        compose.onNodeWithText("把访谈整理成三条要点。").assertIsDisplayed()
        compose.onNodeWithText("审计").performClick()
        compose.onNodeWithText(event.summary).assertDoesNotExist()
        compose.runOnIdle { loading = false }
        compose.onNodeWithText(event.summary).assertIsDisplayed()
    }

    @Test fun previewLocatesLatestAndMessageSearchOpensTheMatchingPageWithoutEditing() {
        mount()
        compose.onNodeWithText("消息").performClick()
        compose.onNodeWithText("日期已核对，第二份记录多出一条反馈。").performClick()
        compose.onNodeWithText("版本 2 / 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("编辑消息").assertIsEnabled()
        compose.runOnIdle { generating = true }
        compose.onNodeWithContentDescription("编辑消息").assertIsNotEnabled()
        compose.runOnIdle { generating = false }
        compose.onNodeWithContentDescription("搜索消息、角色或模型").performClick()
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
        compose.onNodeWithText("用户 (1)").performScrollTo().performClick()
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
        compose.onNodeWithText("工作台").assertIsSelected()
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
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("切换原始记录").performClick()
        compose.onNodeWithContentDescription("搜索审计事件").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("未加载的内容")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("加载更早事件").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("加载更早事件").performClick()
        assertEquals(1, older)
        assertEquals(0, searches)
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("切换时间线").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("日期")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("第二份访谈的日期").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, searches)
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("切换原始记录").performClick()
        compose.onNodeWithText("未加载的内容").assertExists()
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("添加诊断备注").performClick()
        compose.onNodeWithText("追加注释").assertIsNotEnabled()
        assertTrue(notes.isEmpty() && exports.isEmpty())
    }

    @Test fun auditProgressCanBeCancelledAndRetriedWithoutPublishingATemporary() {
        holdExport = true
        mount()
        compose.onNodeWithText("审计").performClick()
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("导出对话审计").performClick()
        compose.onNodeWithText("导出 AI 诊断", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("17 / 42", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("取消导出").performClick()
        compose.runOnIdle {
            assertTrue(stoppedExport)
            holdExport = false
        }
        compose.onNodeWithText("导出未完成", substring = true).assertDoesNotExist()
        compose.onNodeWithText("导出完整审计包", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("取消导出").assertDoesNotExist()
        assertEquals(2, exports.size)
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
        compose.onNodeWithText("AI (2)").performScrollTo().assertIsDisplayed()
        capture("messages-large")
        compose.onNodeWithText("变更").assertIsDisplayed().performClick()
        compose.onNodeWithText("尚未绑定工作区").assertIsDisplayed()
        compose.onNodeWithText("审计").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("更多").performClick()
        compose.onNodeWithText("切换原始记录").assertIsDisplayed().performClick()
        compose.onNodeWithText("加载更早事件").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("已加载事件：匹配 1 / 1").assertIsDisplayed()
        // Pager 会保留相邻的消息页。两个页面的「全部展开」只有当前可见的一个能接受触控。
        val expand = compose.onAllNodesWithContentDescription("全部展开")
        val visible = expand.fetchSemanticsNodes().indices.single { expand[it].isDisplayed() }
        expand[visible].assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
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

    @Test fun workbenchBindsProjectSetsSingleGoalAndManagesAiTasks() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val db = androidx.room.Room.inMemoryDatabaseBuilder(context, com.ai.assistance.operit.data.db.AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = com.kiyori.data.agent.ConversationWorkspaceRepository(db)
            kotlinx.coroutines.runBlocking {
                db.chatDao().insertChat(
                    com.ai.assistance.operit.data.model.ChatEntity(
                        id = "wb-chat",
                        title = "工作台会话",
                        createdAt = stamp,
                        updatedAt = stamp,
                        workspace = "/root/kiyori",
                        workspaceEnv = "linux",
                    )
                )
                repo.projects.createProject(
                    title = "Kiyori",
                    folderPaths = listOf("/storage/emulated/0/Kiyori", "/root/kiyori"),
                    linkChatId = "wb-chat",
                )
                repo.setGoal("wb-chat", "完成三页签工作台", "方案 A", com.kiyori.data.agent.GoalStatus.ACTIVE)
                repo.replaceTasks(
                    "wb-chat",
                    listOf(
                        com.kiyori.data.agent.ChatTaskDraft("清理旧页面", com.kiyori.data.agent.ChatTaskStatus.DONE),
                        com.kiyori.data.agent.ChatTaskDraft("打磨工作台交互", com.kiyori.data.agent.ChatTaskStatus.IN_PROGRESS),
                    ),
                )
            }
            var openedWorkspace = 0
            compose.setContent {
                KiyoriTheme(resolveKiyoriColorScheme(isSystemInDarkTheme())) {
                    ConversationDetailsScreen(
                        runtimeCard = {}, // 本组用例使用未绑定外部引擎的会话，不访问设备密钥库。
                        audit = ConversationAuditEntity("wb-chat", 1, "COMPLETE", 2, 2, "b".repeat(64), 2, stamp, stamp),
                        events = emptyList(),
                        messages = history,
                        storedPayloadBytes = 0,
                        hasOlderEvents = false,
                        isLoadingOlderEvents = false,
                        isGenerating = false,
                        onEditMessage = { _, _ -> false },
                        onLoadPayloads = { emptyList() },
                        onSearchEvents = { _, _ -> ConversationAuditSearchPage(emptyList(), 0, null) },
                        onLoadOlderEvents = {},
                        onExport = { _, _ -> true },
                        onAddAnnotation = { true },
                        onClose = {},
                        isLoading = false,
                        loadError = null,
                        onRetryLoading = {},
                        chatId = "wb-chat",
                        workspaceRepository = repo,
                        chatTitle = "工作台会话",
                        onOpenWorkspace = { openedWorkspace++ },
                        onSwitchWorkspace = { _, _ -> fail("Browsing should not change the workspace") },
                    )
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("完成三页签工作台").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("工作台").assertIsSelected()
            compose.onNodeWithText("Linux 终端").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("浏览文件").performScrollTo().performClick()
            assertEquals(1, openedWorkspace)
            compose.onAllNodesWithText("Kiyori")[0].performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("/storage/emulated/0/Kiyori").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("当前焦点").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("完成三页签工作台").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("打磨工作台交互").performScrollTo().assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}
