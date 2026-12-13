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
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ConversationAuditEntity
import com.ai.assistance.operit.data.model.ConversationAuditEventEntity
import com.ai.assistance.operit.data.model.MessageEntity
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.navigation.RouteEntrySource
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.data.agent.*
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.integration.ai.navigation.*
import com.kiyori.platform.services.core.AgentTaskController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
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
            compose.onNodeWithText("资料").performClick()
            waitFor("关联资料")
            compose.onNodeWithText("关联资料").performClick()
            waitFor("参考会话")
            compose.onNodeWithText("参考会话").performClick()
            compose.onNodeWithText("工作区内的相对路径").assertExists()
            compose.onNodeWithText("取消").performClick()
            assertTrue(runBlocking { repo.projects.materials(project.projectId).first().isEmpty() })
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

    @Test
    @Config(qualifiers = "zh-rCN-w960dp-h600dp-land-mdpi")
    fun projectPrioritizesAnOlderReviewAndSearchStaysInsideTheProject() = fixture { db, controller ->
        val repo = controller.repository
        val project = runBlocking {
            db.chatDao().insertChat(ChatEntity("origin", "数据核验"))
            db.chatDao().insertChat(ChatEntity("history", "周报记录"))
            db.chatDao().insertChat(ChatEntity("outside", "其他会话"))
            val p = repo.projects.create("origin", "春季调研", "每条结论都要附上原始来源。")
            repo.projects.link("history", p)
            val task = repo.create("origin", TaskDraft("复核访谈记录", "引用原话", "阅读受访者的反馈"))
            repo.claim(task, "run")
            repo.bind(task.id, "run", "receipt", 7)
            val reply = ChatMessage("ai", "已摘录两条反馈", timestamp = 7, completedAt = 8)
            db.messageDao().insertMessage(MessageEntity.fromChatMessage("origin", reply, 1))
            repo.finish(task.id, "run", com.kiyori.runtime.chat.AgentTaskRun.Progress(), reply, "COMPLETED")
            repeat(41) { repo.stop(repo.create("history", TaskDraft("周报 $it", "标注日期", "检查")), true) }
            repo.create("outside", TaskDraft("复核外部资料", "不在本项目", "检查"))
            assertTrue(repo.recent(p.projectId).first().none { it.id == task.id })
            p
        }
        workspaceContent {
            AgentProjectPanel("origin", repo, true, { error("no chat") }, { fail(); false }, { fail() }, { fail() },
                initialProjectId = project.projectId, openTask = { fail() }, controller = controller)
        }
        waitFor("复核访谈记录")
        compose.onNodeWithText("等待你核验").assertIsDisplayed()
        capture("project-priority")
        compose.onNodeWithText("任务").performClick()
        compose.onNodeWithText("搜索目标或对话").performTextInput("复核")
        waitFor("复核访谈记录")
        compose.onNodeWithText("复核外部资料").assertDoesNotExist()
        compose.onNodeWithText("对话").performClick()
        compose.onNodeWithText("搜索对话或工作区").performTextInput("周报")
        compose.onNodeWithText("数据核验").assertDoesNotExist()
        compose.onNodeWithText("周报记录").assertIsDisplayed()
        compose.onNodeWithText("任务").performClick()
        compose.onNodeWithText("复核").assertExists()
    }

    @Test fun projectReviewIsReadOnlyUntilItsChatAndOriginalRoleAreActive() = fixture { db, controller ->
        val repo = controller.repository
        val pending = runBlocking {
            db.chatDao().insertChat(ChatEntity("notes", "居民访谈", characterCardName = "调研助手"))
            db.chatDao().insertChat(ChatEntity("brief", "季度规划"))
            repo.projects.create(null, "读书笔记", "")
            repo.projects.create("brief", "产品设计", "把决策理由记在每份草稿末尾。")
            val project = repo.projects.create("notes", "城市更新", "整理访谈时保留受访者的原话，标注日期与来源。")
            val task = repo.create("notes", TaskDraft("整理社区访谈", "每项建议都要有引文", "核对居民提出的照明问题\n归纳主要建议"))
            repo.claim(task, "run")
            repo.bind(task.id, "run", "request", 10)
            val reply = ChatMessage("ai", "两位受访者提到，公园北门的路灯在晚上九点后就熄灭了。", 10, completedAt = 11)
            db.messageDao().insertMessage(MessageEntity.fromChatMessage("notes", reply, 1))
            repo.finish(task.id, "run", com.kiyori.runtime.chat.AgentTaskRun.Progress(), reply, "COMPLETED")
            repo.projectPriority(project.projectId).first().single().task
        }
        var project by mutableStateOf<String?>(null)
        var chosen by mutableStateOf<AgentTask?>(null)
        var current by mutableStateOf(false)
        workspaceContent {
            Surface(Modifier.fillMaxSize()) {
                val target = chosen
                when {
                    target != null -> AgentTaskPanel(target.chatId, controller, { fail() }, true,
                        switchChat = { fail(); false }, focus = TaskFocus(target.id, target.projectId, current))
                    project != null -> AgentProjectPanel("brief", repo, true, { error("no chat") }, { fail(); false },
                        { fail() }, { fail() }, initialProjectId = project, openTask = { chosen = it }, controller = controller)
                    else -> ProjectCenter(repo, { project = it }, { fail() })
                }
            }
        }
        waitFor("城市更新")
        compose.onNodeWithText("读书笔记").assertIsDisplayed()
        capture("projects")
        compose.onNodeWithText("城市更新").performClick()
        waitFor("整理社区访谈")
        waitFor("居民访谈")
        capture("project-overview")
        compose.onNodeWithText("整理社区访谈").performClick()
        waitFor("公园北门", partial = true)
        capture("task-preview")
        compose.onNodeWithText("验收此步").assertDoesNotExist()
        compose.onNodeWithText("委派只读审查").assertDoesNotExist()
        compose.onNodeWithText("取消任务").assertDoesNotExist()
        assertEquals(pending, chosen)
        runBlocking { db.chatDao().updateChatCharacterCardName("notes", "其他角色") }
        compose.runOnIdle { current = true }
        waitFor("执行环境已变化", partial = true)
        compose.onNodeWithText("公园北门", substring = true).assertDoesNotExist()
        compose.onNodeWithText("验收此步").assertDoesNotExist()
        compose.onNodeWithText("取消任务").assertIsEnabled()
        runBlocking { db.chatDao().updateChatCharacterCardName("notes", "调研助手") }
        waitFor("验收此步")
        compose.onNodeWithText("执行环境已变化", substring = true).assertDoesNotExist()
        capture("task-review")
        compose.onNodeWithText("验收此步").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("指定文件", substring = true).assertDoesNotExist()
        compose.onNodeWithText("本轮用量未知", substring = true).assertDoesNotExist()
        compose.onNodeWithText("设置与用量").performScrollTo().performClick()
        compose.onNodeWithText("本轮用量未知", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("退回此步").performScrollTo().performClick()
        waitFor("本步将暂停", partial = true)
        runBlocking { db.chatDao().updateChatCharacterCardName("notes", "其他角色") }
        waitFor("执行环境已变化", partial = true)
        compose.onNodeWithText("本步将暂停", substring = true).assertDoesNotExist()
        // 模拟确认已经送达，但 Room 尚未把角色变化通知界面。
        assertTrue(runBlocking { runCatching { repo.reject(pending) }.exceptionOrNull() } is TaskConflict)
        runBlocking { db.chatDao().updateChatCharacterCardName("notes", "调研助手") }
        waitFor("验收此步")
        compose.onNodeWithText("本步将暂停", substring = true).assertDoesNotExist()
        compose.onNodeWithText("退回此步").performScrollTo().performClick()
        waitFor("本步将暂停", partial = true)
        compose.runOnIdle { current = false }
        compose.onNodeWithText("本步将暂停", substring = true).assertDoesNotExist()
        compose.runOnIdle { current = true }
        waitFor("验收此步")
        compose.onNodeWithText("本步将暂停", substring = true).assertDoesNotExist()
        assertEquals(pending, runBlocking { repo.observe("notes", activeOnly = true).first().single() })
    }

    @Test fun linkingAnExistingChatRequiresConfirmationAndNeverOpensIt() = fixture { db, controller ->
        val repo = controller.repository
        val project = runBlocking {
            db.chatDao().insertChat(ChatEntity("chat", "步行路线"))
            db.chatDao().insertChat(ChatEntity("busy", "步行观察"))
            db.chatDao().insertChat(ChatEntity("other", "步行调研"))
            repo.create("busy", TaskDraft("确认时间", "写明日期", "核对"))
            repo.projects.create("other", "另一项目", "")
            repo.projects.create(null, "城市漫步", "")
        }
        workspaceContent {
            AgentProjectPanel("other", repo, true, { error("unexpected creation") }, { fail(); false }, { fail() }, { fail() },
                initialProjectId = project.projectId, openTask = { fail() }, controller = controller)
        }
        waitFor("对话")
        compose.onNodeWithText("对话").performClick()
        compose.onNodeWithText("关联已有对话").performClick()
        waitFor("步行路线")
        compose.onNodeWithText("搜索对话或工作区").performTextInput("步行")
        // 修改搜索词会切换 Room 订阅，先等新一页真正出现，再检查被排除的对话和确认流程。
        waitFor("步行路线")
        compose.onNodeWithText("步行观察").assertDoesNotExist()
        compose.onNodeWithText("步行调研").assertDoesNotExist()
        compose.onNodeWithText("步行路线").performClick()
        compose.onNodeWithText("关联到「城市漫步」", substring = true).assertIsDisplayed()
        compose.onNodeWithText("取消").performClick()
        assertNull(runBlocking { repo.projects.membership("chat").first() })
        compose.onNodeWithText("步行路线").performClick()
        compose.onNodeWithText("确定").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty() }
        waitFor("步行路线")
        compose.onNodeWithText("步行路线").assertIsDisplayed()
        assertEquals(project.projectId, runBlocking { repo.projects.membership("chat").first()?.projectId })
        assertEquals(3, runBlocking { db.chatDao().getTotalChatCount() })
        assertTrue(runBlocking { repo.observe("chat").first().isEmpty() })
    }

    @Test fun attachmentsWithoutAndroidSourcesOfferChatsAndNeverCreateFilesOrChats() = fixture { db, controller ->
        val repo = controller.repository
        val project = runBlocking { repo.projects.create(null, "城市漫步", "") }
        workspaceContent {
            AgentProjectPanel(null, repo, true, { error("no chat") }, { fail(); false }, { fail() }, { fail() },
                initialProjectId = project.projectId, openTask = { fail() }, controller = controller)
        }
        waitFor("资料")
        compose.onNodeWithText("资料").performClick()
        waitFor("关联资料")
        compose.onNodeWithText("关联资料").performClick()
        compose.onNodeWithText("先为项目中的对话绑定", substring = true).assertIsDisplayed()
        compose.onNodeWithText("关联对话").performClick()
        compose.onNodeWithText("新对话").assertExists()
        assertEquals(0, runBlocking { db.chatDao().getTotalChatCount() })
        assertTrue(runBlocking { repo.projects.materials(project.projectId).first().isEmpty() })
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
        waitFor("还没有关联资料")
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
        runBlocking { db.chatDao().insertChat(ChatEntity("idle", "旅行记录", characterCardName = "行程助手")) }
        var opened by mutableStateOf<TaskItem?>(null)
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            KiyoriSettingsTheme { ProjectCenter(controller.repository, { fail() }, { opened = it }) }
        }
        compose.onNodeWithText("任务").performClick()
        compose.onNodeWithContentDescription("创建任务").performClick()
        waitFor("旅行记录")
        compose.onNodeWithText("行程助手", substring = true).assertIsDisplayed()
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
        compose.onNodeWithText("旅行记录 · 行程助手", substring = true).assertIsDisplayed()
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
        compose.onNodeWithText("任务").assertIsDisplayed().performClick()
        waitFor("执行当前步骤")
        compose.runOnIdle { available = false }
        waitFor("对话详情")
        compose.onNodeWithText("任务").assertDoesNotExist()
        compose.onNodeWithText("审计").assertIsDisplayed().performClick()
        compose.onNodeWithText("原始事件").assertIsDisplayed().performClick()
        compose.onNodeWithText("读取失败").assertExists()
        compose.onNodeWithText("当前对话暂无审计事件").assertDoesNotExist()
        compose.onNodeWithText("重新加载详情").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
        capture("audit-failure")
        compose.onNodeWithText("消息").assertIsDisplayed().performClick()
        compose.onNodeWithText("读取失败").assertExists()
        compose.onNodeWithText("当前对话还没有可显示的消息").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h540dp-night-mdpi")
    fun longTranslatedTabsStayReachableAtLargeFontAndRetainTheirSearch() = fixture { db, controller ->
        runBlocking { db.chatDao().insertChat(ChatEntity("brief", "Field notes")) }
        val history = listOf(ChatMessage("user", "Summarize the interviews."))
        workspaceContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                ConversationDetailsScreen(
                    audit = null, events = emptyList(), messages = history, storedPayloadBytes = 0L,
                    hasOlderEvents = false, isLoadingOlderEvents = false, isGenerating = false,
                    onEditMessage = { _, _ -> error("edit") }, onLoadPayloads = { error("read") },
                    onSearchEvents = { _, _ -> error("search") }, onLoadOlderEvents = {},
                    onExport = { error("export") }, onAddAnnotation = { error("note") },
                    onClose = { fail() }, isLoading = false, loadError = null, onRetryLoading = { fail() },
                    taskChatId = "brief", taskController = controller,
                )
            }
        }
        waitFor("Field notes")
        fun select(tab: String) {
            val target = compose.onNodeWithText(tab).performScrollTo().assertIsDisplayed().performClick()
            target.assertIsSelected()
            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            target.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            if (layout.hasVisualOverflow) capture("overflow-$tab")
            assertFalse("$tab ${layout.size}, paragraph ${layout.multiParagraph.width} x ${layout.multiParagraph.height}, " +
                "intrinsic ${layout.multiParagraph.intrinsics.maxIntrinsicWidth}, exceeded ${layout.multiParagraph.didExceedMaxLines}",
                layout.hasVisualOverflow)
            assertEquals(tab, 1, layout.lineCount)
            assertFalse(tab, layout.isLineEllipsized(0))
            assertEquals(tab, tab.length, layout.getLineEnd(0, visibleEnd = true))
        }
        select("Messages")
        compose.onNode(hasSetTextAction()).performTextReplacement("interviews")
        waitFor("Summarize the interviews.")
        select("Tasks")
        waitFor("Create task")
        select("Audit")
        compose.onNodeWithText("Raw events").assertIsDisplayed().performClick()
        capture("audit-english-large")
        select("Messages")
        compose.onNodeWithText("interviews").assertExists()
        waitFor("Summarize the interviews.")
        capture("messages-english-large")
        select("Overview")
        waitFor("Field notes")
    }

    @Test fun creationFollowsProjectAndRoleChangesButAnOpenDraftKeepsItsOriginalDestination() = fixture { db, controller ->
        val repo = controller.repository
        val project = runBlocking {
            db.chatDao().insertChat(ChatEntity("brief", "访谈汇总"))
            val created = repo.projects.create("brief", "城市更新", "按日期注明来源")
            repo.projects.change(created, archived = true)
        }
        val now = System.currentTimeMillis()
        val history = listOf(ChatMessage("user", "社区代表主要关心哪些问题？", timestamp = now - 45000),
            ChatMessage("ai", "受访者最关心的是夜间照明和步行安全，几位家长还提到了校门口的临时停车。", now, roleName = "调研助手",
                provider = "Example", modelName = "Local"))
        val first = ConversationAuditEventEntity("q", "brief", 1, now - 45000, now - 45000,
            "MESSAGE", "USER_MESSAGE", "user", "社区代表主要关心哪些问题？",
            previousEventSha256 = "0".repeat(64), eventSha256 = "a".repeat(64), visibility = "VISIBLE")
        val events = listOf(first, first.copy(eventId = "t", sequenceNumber = 2, occurredAt = now - 20000,
            recordedAt = now - 20000, category = "TOOL", eventType = "TOOL_RESULT", actor = "assistant",
            summary = "已核对两份社区访谈记录", previousEventSha256 = first.eventSha256, eventSha256 = "b".repeat(64)),
            first.copy(eventId = "r", sequenceNumber = 3, occurredAt = now, recordedAt = now,
                category = "SESSION", eventType = "SESSION_FINISHED", actor = "assistant", summary = "已生成答复",
                terminalState = "COMPLETED", previousEventSha256 = "b".repeat(64), eventSha256 = "c".repeat(64)))
        val audit = ConversationAuditEntity("brief", 1, "COMPLETE", 3, 3, events.last().eventSha256, 3, now - 45000, now)
        workspaceContent {
            ConversationDetailsScreen(
                audit = audit, events = events, storedPayloadBytes = 0L, messages = history,
                hasOlderEvents = false, isLoadingOlderEvents = false, isGenerating = false,
                onEditMessage = { _, _ -> error("unexpected edit") }, onLoadPayloads = { error("unexpected read") },
                onSearchEvents = { _, _ -> error("unexpected search") }, onLoadOlderEvents = {},
                onExport = { error("unexpected export") }, onAddAnnotation = { error("unexpected note") },
                onClose = { fail() }, isLoading = false, loadError = null, onRetryLoading = { fail() },
                taskChatId = "brief", taskController = controller, createProjectChat = { error("unexpected chat") },
                switchProjectChat = { fail(); false },
            )
        }
        waitFor("已归档")
        compose.onNodeWithText("创建任务").assertDoesNotExist()
        runBlocking {
            db.chatDao().updateChatCharacterGroupId("brief", "group")
            repo.projects.change(project, archived = false)
        }
        waitFor("请使用普通单角色对话", partial = true)
        compose.onNodeWithText("创建任务").assertDoesNotExist()
        runBlocking { db.chatDao().updateChatCharacterGroupId("brief", null) }
        waitFor("创建任务")
        capture("conversation-overview")
        compose.onNodeWithText("消息").performClick()
        waitFor("社区代表", partial = true)
        capture("conversation-messages")
        compose.onNodeWithText("审计").performClick()
        waitFor("已核对两份社区访谈记录")
        capture("conversation-audit")
        compose.onNodeWithText("概览").performClick()
        waitFor("创建任务")
        compose.onNodeWithText("创建任务").performClick()
        waitFor("验收条件")
        compose.onNodeWithText("目标").performTextInput("提取共识")
        compose.onNodeWithText("验收条件").performTextInput("注明日期")
        repeat(3) { compose.onNodeWithText("下一步").performClick() }
        compose.onNodeWithText("保存").assertIsEnabled()
        runBlocking { db.chatDao().updateChatCharacterCardName("brief", "另一角色") }
        waitFor("任务、工作区或执行证据已变化", partial = true)
        compose.onNodeWithText("保存").assertIsNotEnabled()
        compose.onNodeWithText("提取共识").assertExists()
        assertTrue(runBlocking { repo.observe("brief").first().isEmpty() })
    }

    @Test fun closingAProjectEditorOnlyAsksToDiscardIfThereAreChanges() = fixture { _, controller ->
        var closed = 0
        var generation by mutableIntStateOf(0)
        workspaceContent {
            key(generation) {
                AgentProjectPanel(null, controller.repository, true, { error("no chat") }, { false },
                    { fail() }, { closed++ }, initialProjectId = "")
            }
        }
        waitFor("项目名称")
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle { assertEquals(1, closed); generation++ }
        waitFor("项目名称")
        compose.onNodeWithText("项目名称").performTextInput("春".repeat(81))
        compose.onNodeWithText("保存").assertIsNotEnabled()
        compose.onNodeWithText("项目名称").performTextReplacement("春季计划")
        compose.onNodeWithText("保存").assertIsEnabled()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("放弃修改").performClick()
        compose.runOnIdle { assertEquals(2, closed) }
        assertTrue(runBlocking { controller.repository.projects.page("", false, 0).first().isEmpty() })
    }

    @Test fun centerRegistryUsesDrawerRootAndRestoresDeepRouteIdentity() {
        val entry = ScreenRouteRegistry.toolboxEntries(RuntimeEnvironment.getApplication())
            .single { it.entryId == "main.projects" }
        assertEquals("项目", entry.title)
        assertTrue(ScreenRouteRegistry.mainSidebarEntries(RuntimeEnvironment.getApplication()).none { it.entryId == entry.entryId })
        assertEquals(AiTopBarMode.BACK, resolveAiTopBarMode(ScreenRouteRegistry.toEntry(Screen.Projects, RouteEntrySource.KIYORI_TOOLBOX)))
        assertEquals("native.projects", entry.routeId)
        val root = entry.toAiPrimaryRouteEntry(RouteEntrySource.AI_DRAWER)
        assertEquals(AiTopBarMode.DRAWER, resolveAiTopBarMode(root))
        assertEquals(Screen.Projects, ScreenRouteRegistry.screenFromEntry(root))
        for (screen in listOf(Screen.ProjectDetails(""), Screen.ProjectDetails("p"),
            Screen.TaskDetails("a", "b", "p"), Screen.TaskDetails("c", "d", null))) {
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
        compose.onNodeWithText("执行当前步骤").assertDoesNotExist()
        compose.onNodeWithText("取消任务").assertDoesNotExist()
        compose.onNodeWithText("编辑").assertDoesNotExist()
        compose.onNodeWithText("检查数据来源").performScrollTo().assertIsDisplayed()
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
        compose.onNodeWithText("保存").assertIsDisplayed().performClick()
        waitFor("周末读书")
        compose.runOnIdle { opened = null }
        compose.onNodeWithText("搜索项目名称").performTextInput("读书")
        waitFor("0 个对话 · 0 项待处理")
        capture("center-landscape")
        compose.onNodeWithText("周末读书").assertIsDisplayed()
        assertEquals(0, runBlocking { db.chatDao().getTotalChatCount() })
    }
}
