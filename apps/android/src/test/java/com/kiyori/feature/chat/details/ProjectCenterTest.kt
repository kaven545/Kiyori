package com.kiyori.feature.chat.details

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.room.Room
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.data.agent.*
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.integration.ai.navigation.*
import com.kiyori.platform.services.core.AgentTaskController
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "zh-rCN-w360dp-h680dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectCenterTest {
    @get:Rule val compose = createComposeRule()

    private fun workspaceContent(content: @Composable () -> Unit) {
        compose.setContent {
            com.kiyori.design.theme.KiyoriTheme(
                com.kiyori.design.theme.resolveKiyoriColorScheme(androidx.compose.foundation.isSystemInDarkTheme()),
                content = content,
            )
        }
    }

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val output = java.io.File("build/outputs/agent-task-qa/$name.png")
        output.parentFile!!.mkdirs()
        output.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private fun fixture(body: (AppDatabase, AgentTaskController) -> Unit) {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val controller = AgentTaskController(AgentTaskRepository(db), scope,
            { _, _, _ -> error("Viewing never submits") }, { _, _ -> fail() })
        try {
            body(db, controller)
        } finally {
            scope.cancel()
            db.close()
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w960dp-h600dp-land-mdpi")
    fun workspaceChoiceDoesNotCreateChatUntilExplicitConfirmation() = fixture { db, controller ->
        val dir = java.nio.file.Files.createTempDirectory("kiyori-project-test").toFile()
        try {
            val repo = controller.repository
            val project = runBlocking {
                db.chatDao().insertChat(ChatEntity("source", "参考会话", workspace = dir.path))
                repo.projects.create("source", "测试项目", "")
            }
            val requests = java.util.concurrent.CopyOnWriteArrayList<ProjectChatRequest>()
            workspaceContent {
                KiyoriSettingsTheme {
                    Surface(Modifier.fillMaxSize()) {
                        AgentProjectPanel("source", repo, true, { requests.add(it); "created" },
                            { true }, { fail() }, { fail() }, initialProjectId = project.projectId)
                    }
                }
            }
            waitFor("对话")
            compose.onNodeWithText("对话").performClick()
            waitFor("设为项目工作区来源")
            compose.onNodeWithText("设为项目工作区来源").performScrollTo().performClick()
            waitFor("新建并使用默认工作区")
            compose.onNodeWithText("新建并使用默认工作区").performScrollTo().performClick()
            compose.onNodeWithText("将新对话绑定", substring = true).assertExists()
            assertTrue(requests.isEmpty())
            compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(com.ai.assistance.operit.R.string.confirm))
                .performClick()
            compose.waitUntil(10_000) { requests.isNotEmpty() }
            assertEquals(dir.path, requests.single().source?.workspace)
        } finally {
            assertTrue(dir.delete())
        }
    }

    private fun waitFor(text: String, partial: Boolean = false) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText(text, substring = partial).fetchSemanticsNodes().isNotEmpty()
        }
    }

    // 从真实项目组件进入，复用 JNI/Room 隔离回环。权限只写 Robolectric 临时应用的数据区。
    @Test fun selectedFilesThroughApprovalReviewAndSave() {
        com.kiyori.runtime.api.chat.llmprovider.RustResponsesRoomToolIntegrationTest().comparisonChain(
            interaction = { controller, chat, project ->
                val permissions = com.kiyori.runtime.tools.AIToolHandler.getInstance(RuntimeEnvironment.getApplication())
                    .getToolPermissionSystem()
                val names = listOf("read_file_binary", "write_file_binary")
                val old = runBlocking { names.associateWith { permissions.getToolPermissionOverride(it) } }
                var focus by mutableStateOf<AgentTask?>(null)
                var disposed by mutableStateOf(false)
                var directory by mutableStateOf<String?>(null)
                fun click(text: String, dialog: Boolean = false) {
                    val clickable = hasText(text) and hasClickAction() and isEnabled()
                    val matcher = if (dialog) clickable and hasAnyAncestor(isDialog()) else clickable
                    compose.waitUntil(timeoutMillis = 15_000) {
                        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
                    }
                    val node = compose.onAllNodes(matcher)[0]
                    if (!dialog) node.performScrollTo()
                    node.performClick()
                }
                try {
                    runBlocking {
                        for (name in names) permissions.saveToolPermission(name, com.kiyori.feature.permissions.PermissionLevel.ALLOW)
                    }
                    workspaceContent {
                        CompositionLocalProvider(LocalOpenProjectDirectory provides { directory = it }) {
                            val task = focus
                            if (!disposed) KiyoriSettingsTheme {
                                if (task == null) AgentProjectPanel(chat, controller.repository, true,
                                    { error("no chat") }, { fail(); false }, { fail() }, { fail() },
                                    initialProjectId = project, openTask = { focus = it }, controller = controller)
                                else AgentTaskPanel(chat, controller, {}, true, focus = TaskFocus(task.id, project, true))
                            }
                        }
                    }
                    waitFor("资料")
                    compose.onNode(hasText("资料") and hasClickAction()).performClick()
                    click("对照资料")
                    click("plan-v1.md", true)
                    click("plan-v2.md", true)
                    click("授权并预览 · 2/2", true)
                    waitFor("想比较什么？")
                    compose.onNodeWithText("想比较什么？").performTextInput("有哪些变化")
                    for (i in 0..1) {
                        compose.onNodeWithText("起始行").performTextReplacement("2")
                        compose.onNodeWithText("结束行").performTextReplacement("5")
                        click(if (i == 0) "下一步 · B" else "选择任务对话", true)
                    }
                    click("fixture", true)
                    click("创建任务", true)
                    click("核对版本与内容")
                    click("有界自主执行")
                    compose.onNodeWithText("有界自主执行").assertIsSelected()
                    capture("compare-consent")
                    click("确认并执行计划")
                    click("确定", true)
                    compose.waitUntil(timeoutMillis = 45_000) {
                        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                        controller.locationSession.value == null &&
                            compose.onAllNodesWithText("执行记录（3）").fetchSemanticsNodes().isNotEmpty() &&
                            compose.onAllNodesWithText("退回此步").fetchSemanticsNodes().isNotEmpty()
                    }
                    click("核对版本与内容")
                    click("A2 · L3–3")
                    assertTrue(compose.onAllNodesWithText("人工修订").fetchSemanticsNodes().isEmpty())
                    capture("compare-citation")
                    click("编辑")
                    compose.onNode(hasSetTextAction() and hasText("延后七天")).performTextReplacement("交付日顺延一周")
                    click("完成")
                    waitFor("人工修订")
                    click("验收此步")
                    click("确定", true)
                    waitFor("已验收")
                    click("核对版本与内容")
                    click("另存为 Markdown")
                    click("预览完整正文")
                    waitFor("中断可能留下不完整文件", partial = true)
                    capture("compare-export")
                    click("另存为 Markdown")
                    click("确定", true)
                    waitFor("上次摘要核对一致", partial = true)
                    click("核对文件")
                    click("打开所在目录")
                    compose.waitUntil(timeoutMillis = 15_000) {
                        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                        directory != null
                    }
                    assertTrue(java.io.File(checkNotNull(directory), "Report-v1-1.md").readText().contains("交付日顺延一周"))
                    capture("compare-delivery")
                } catch (failure: Throwable) {
                    val labels = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull {
                        it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }
                    }
                    throw AssertionError("Visible controls: $labels", failure)
                } finally {
                    compose.runOnIdle { disposed = true }
                    compose.waitForIdle()
                    runBlocking {
                        for ((name, value) in old) if (value == null) permissions.clearToolPermission(name)
                            else permissions.saveToolPermission(name, value)
                    }
                }
            })
    }

    @Test fun projectTaskOpensThePersistedIdentityWithoutSelectingItsChat() = fixture { db, controller ->
        val repo = controller.repository
        val task = runBlocking {
            db.chatDao().insertChat(ChatEntity("other", "资料讨论"))
            repo.projects.create("other", "研究", "")
            repo.create("other", TaskDraft("逐条核对", "有依据", "核对第一条"))
        }
        var seen: AgentTask? = null
        workspaceContent {
            KiyoriSettingsTheme {
                AgentProjectPanel(null, repo, true, { error("no chat") }, { fail(); false },
                    { fail() }, { fail() }, initialProjectId = task.projectId, openTask = { seen = it })
            }
        }
        waitFor("资料")
        compose.onNodeWithText("资料").performClick()
        waitFor("暂无内容")
        capture("materials-empty")
        compose.onNodeWithText("任务").performClick()
        waitFor("逐条核对")
        capture("project-tasks")
        compose.onNodeWithText("逐条核对").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(task, seen) }
        assertEquals(task.revision, runBlocking { db.agentTaskDao().get(task.id)!!.revision })
    }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
    fun choosingAndSavingATaskKeepsTheConversationIdle() = fixture { db, controller ->
        runBlocking { db.chatDao().insertChat(ChatEntity("idle", "旅行记录")) }
        var opened by mutableStateOf<TaskItem?>(null)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            KiyoriSettingsTheme { ProjectCenter(controller.repository, { fail() }, { opened = it }) }
        }
        compose.onNodeWithText("任务").performClick()
        compose.onNodeWithContentDescription("创建任务").performClick()
        waitFor("旅行记录")
        compose.onNodeWithText("旅行记录").performClick()
        compose.onNodeWithText("目标").performTextInput("核对日期")
        compose.onNodeWithText("验收条件").performTextInput("有来源")
        assertNull(runBlocking { db.agentTaskDao().active("idle") })
        compose.onNodeWithText("重新选择对话").performClick()
        waitFor("旅行记录")
        compose.onNodeWithText("旅行记录").performClick()
        compose.onNodeWithText("核对日期").assertExists()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("核对日期").assertExists()
        compose.onNodeWithText("有来源").assertExists()
        repeat(3) { compose.onNodeWithText("下一步").assertIsEnabled().performClick() }
        assertNull(runBlocking { db.agentTaskDao().active("idle") })
        compose.onNodeWithText("保存").assertIsDisplayed().performClick()
        compose.waitUntil(10_000) { opened != null }
        assertEquals("idle", opened!!.task.chatId)
        assertEquals(TaskPhase.READY, opened!!.task.phase)
        assertTrue(opened!!.task.plan.attempts.isEmpty())
    }

    @Test fun taskSearchResetsAndDiscardDoesNotSave() = fixture { db, controller ->
        val repo = controller.repository
        runBlocking {
            db.chatDao().insertChat(ChatEntity("c", "会议"))
            repo.stop(repo.create("c", TaskDraft("报价表", "完成", "阅读")), true)
        }
        workspaceContent { KiyoriSettingsTheme { ProjectCenter(repo, { fail() }, { fail() }) } }
        compose.onNodeWithText("任务").performClick()
        compose.onNodeWithText("搜索目标、项目或对话").performTextInput("报价")
        waitFor("报价表")
        compose.onNode(hasSetTextAction()).performTextReplacement("其他")
        waitFor("查看全部")
        capture("center-no-match")
        compose.onNodeWithText("查看全部").performClick()
        waitFor("报价表")
        compose.onNodeWithContentDescription("创建任务").performClick()
        waitFor("会议")
        compose.onNodeWithText("会议").performClick()
        compose.onNodeWithText("目标").performTextInput("临时")
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("放弃修改").performClick()
        assertNull(runBlocking { db.agentTaskDao().active("c") })
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h640dp-night-mdpi")
    fun overviewWorksWithoutAuditAndRestoresSemanticTabAfterControllerRemoval() = fixture { db, controller ->
        runBlocking {
            db.chatDao().insertChat(ChatEntity("active", "本周计划"))
            controller.repository.create("active", TaskDraft("核对清单", "逐条", "看原文"))
        }
        var available by mutableStateOf(true)
        var retries by mutableIntStateOf(0)
        workspaceContent {
            ConversationDetailsScreen(
                audit = null, events = emptyList(), messages = emptyList(), storedPayloadBytes = 0L,
                hasOlderEvents = false, isLoadingOlderEvents = false, isGenerating = false,
                onEditMessage = { _, _ -> error("unexpected edit") }, onLoadPayloads = { error("unexpected read") },
                onSearchEvents = { _, _ -> error("unexpected search") }, onLoadOlderEvents = {},
                onExport = { error("unexpected export") }, onAddAnnotation = { error("unexpected note") },
                onClose = { fail() }, isLoading = false, loadError = "读取失败", onRetryLoading = { retries++ },
                taskChatId = "active", taskController = controller.takeIf { available },
            )
        }
        waitFor("本周计划")
        waitFor("核对清单")
        capture("conversation-night")
        compose.onNodeWithText("时间线").assertDoesNotExist()
        compose.onNodeWithText("任务").performScrollTo().performClick()
        waitFor("执行当前步骤")
        compose.runOnIdle { available = false }
        waitFor("对话详情")
        compose.onNodeWithText("任务").assertDoesNotExist()
        compose.onNodeWithText("审计").performScrollTo().performClick()
        compose.onNodeWithText("原始事件").performScrollTo().performClick()
        compose.onNodeWithText("读取失败").assertExists()
        compose.onNodeWithText("当前对话暂无审计事件").assertDoesNotExist()
        compose.onNodeWithText("重新加载详情").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
        capture("audit-failure")
        compose.onNodeWithText("消息").performScrollTo().performClick()
        compose.onNodeWithText("当前对话还没有可显示的消息").assertExists()
    }

    @Test fun centerRegistryUsesDrawerRootAndRestoresDeepRouteIdentity() {
        val entry = ScreenRouteRegistry.mainSidebarEntries(RuntimeEnvironment.getApplication())
            .single { it.entryId == "main.projects" }
        assertEquals("native.projects", entry.routeId)
        val root = entry.toAiPrimaryRouteEntry(RouteEntrySource.AI_DRAWER)
        assertEquals(AiTopBarMode.DRAWER, resolveAiTopBarMode(root))
        assertEquals(Screen.Projects, ScreenRouteRegistry.screenFromEntry(root))
        for (screen in listOf(Screen.ProjectDetails("p"), Screen.TaskDetails("a", "b", "p"), Screen.TaskDetails("c", "d", null))) {
            val child = ScreenRouteRegistry.toEntry(screen)
            assertEquals(AiTopBarMode.BACK, resolveAiTopBarMode(child))
            assertEquals(screen, ScreenRouteRegistry.buildScreen(child.routeId, child.args))
        }
    }

    @Test fun openFilteredTaskOnNarrowScreenNeverSwitchesChatOrClaimsIt() = fixture { db, controller ->
        val repo = controller.repository
        val ready = runBlocking {
            db.chatDao().insertChat(ChatEntity("chat", "Chat"))
            repo.create("chat", TaskDraft("核对总额", "人工验收", "检查数据来源"))
        }
        var selected by mutableStateOf<TaskItem?>(null)
        workspaceContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                KiyoriSettingsTheme {
                    Surface(Modifier.fillMaxSize()) {
                        val target = selected
                        if (target == null) ProjectCenter(repo, { fail() }, { selected = it })
                        else AgentTaskPanel("chat", controller, { fail() }, true, switchChat = { fail(); false },
                            focus = TaskFocus(target.task.id, target.linkedId, false))
                    }
                }
            }
        }
        compose.onNodeWithText("任务").performClick()
        compose.onNodeWithText("需要处理").performClick()
        waitFor("核对总额")
        capture("center-large")
        compose.onNodeWithText("核对总额").performScrollTo().performClick()
        waitFor("打开所属对话")
        capture("task-other-chat")
        compose.onNodeWithText("执行当前步骤").performScrollTo().assertIsNotEnabled()
        assertEquals(ready, selected!!.task)
        assertEquals(ready.revision, runBlocking { db.agentTaskDao().get(ready.id)!!.revision })
    }

    @Test
    @Config(qualifiers = "zh-rCN-w960dp-h600dp-land-mdpi")
    fun emptyProjectCreationNeedsNoConversationAndSearchUsesPersistedTitle() = fixture { db, controller ->
        val repo = controller.repository
        var opened by mutableStateOf<String?>(null)
        workspaceContent {
            KiyoriSettingsTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (opened == null) ProjectCenter(repo, { opened = it }, { fail() })
                    else AgentProjectPanel(null, repo, true, { error("Unexpected chat") }, { false },
                        { fail() }, { opened = null }, initialProjectId = opened)
                }
            }
        }
        compose.onNodeWithContentDescription("新建空项目").performClick()
        waitFor("项目名称")
        compose.onNodeWithText("项目名称").performTextInput("周末读书")
        compose.onNodeWithText("保存").performScrollTo().performClick()
        waitFor("周末读书")
        compose.runOnIdle { opened = null }
        compose.onNodeWithText("搜索项目名称").performTextInput("读书")
        waitFor("0 个对话 · 0 项待处理")
        capture("center-landscape")
        compose.onNodeWithText("周末读书").assertIsDisplayed()
        assertEquals(0, runBlocking { db.chatDao().getTotalChatCount() })
    }
}
