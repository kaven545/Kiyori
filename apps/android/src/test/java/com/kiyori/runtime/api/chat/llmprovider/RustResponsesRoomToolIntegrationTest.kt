package com.kiyori.runtime.api.chat.llmprovider

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.ai.assistance.operit.data.dao.ProviderEventAppendOutcome
import com.ai.assistance.operit.api.chat.llmprovider.OpenAIProvider
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.*
import com.kiyori.data.audit.*
import com.kiyori.data.agent.AgentTaskRepository
import com.kiyori.data.agent.EvidenceProtocol
import com.kiyori.data.agent.FileApproval
import com.kiyori.data.agent.ReportLabels
import com.kiyori.data.agent.ReportPreview
import com.kiyori.data.agent.hasDelivery
import com.kiyori.data.agent.version
import com.kiyori.platform.services.core.MessageCoordinationDelegate
import com.kiyori.platform.services.core.MessageProcessingDelegate
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.kiyori.runtime.api.chat.enhance.MultiServiceManager
import com.kiyori.data.preferences.ModelConfigManager
import kotlinx.coroutines.cancel
import com.kiyori.data.agent.TaskDraft
import com.kiyori.data.agent.TaskPhase
import com.kiyori.platform.services.core.AgentTaskController
import com.kiyori.platform.services.core.ChatTurnAdmissionCoordinator
import com.kiyori.platform.services.core.ChatTurnSubmissionResult
import com.kiyori.runtime.chat.AgentTaskRun
import com.kiyori.data.repository.ProviderExecutionRepository
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Action
import com.kiyori.data.repository.KiyoriToolInvocationCoordinator.Decision
import com.kiyori.feature.permissions.ToolPermissionSystem
import com.kiyori.platform.util.stream.StreamCollector
import com.kiyori.runtime.api.chat.enhance.ToolExecutionManager
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.runtime.tools.AIToolHookDecision
import com.kiyori.runtime.tools.ToolExecutor
import com.kiyori.runtime.tools.builtin.standard.StandardCalculator
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 真实 loopback HTTP + JNI/Rust + Room/审计事务 + 原执行管理器/CAS/计算器。
 * 模型事件、权限决定和注册表使用测试替身，不请求供应商或宣称权限 UI/Keystore 已验收。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class RustResponsesRoomToolIntegrationTest {
    @Test
    fun twoApprovedChecksAdvanceOnlyAfterReleaseAndPersistBothOperations() = checkEquations()

    @Test fun mismatchedToolResultRequiresHumanReview() = checkEquations(expected = "41")

    @Test fun permissionDenialNeverStartsStepTwo() = checkEquations(granted = false)

    @Test fun losingAnOperationBeforeFinishCannotAdvance() = checkEquations(removeOperation = true)

    private fun checkEquations(expected: String = "42", granted: Boolean = true, removeOperation: Boolean = false) = withLedger { repository, db ->
        val context: Application = RuntimeEnvironment.getApplication()
        val tasks = AgentTaskRepository(db)
        val task = tasks.create("chat", TaskDraft("totals", "both equations", "6*7=$expected\n7+8=15",
            policy = com.kiyori.data.agent.TaskPolicy(attemptLimit = 2, callLimit = 2)))
        val slots = ChatTurnAdmissionCoordinator()
        MockWebServer().use { server ->
            server.start()
            listOf("6*7", "7+8").forEachIndexed { index, expression ->
                val body = events().replace("6*7", expression).replace("response-chain", "response-$index")
                server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(body))
            }
            val provider = LocalProvider(server.url("/v1/responses").toString(), RepositoryOpenAIResponsesExecutionPersistence(repository),
                useProductionPayload = true)
            val permission = mock<ToolPermissionSystem>()
            val handler = mock<AIToolHandler>()
            val packages = mock<PackageManager>()
            whenever(packages.getAvailablePackages()).thenReturn(emptyMap())
            whenever(handler.getToolPermissionSystem()).thenReturn(permission)
            whenever(handler.checkToolInterception(any())).thenReturn(AIToolHookDecision.Allow)
            whenever(permission.checkToolPermission(any())).thenReturn(granted)
            val calls = AtomicInteger()
            whenever(handler.getToolExecutorOrActivate("calculate")).thenReturn(object : ToolExecutor {
                override fun invoke(tool: AITool): ToolResult {
                    calls.incrementAndGet()
                    return com.kiyori.runtime.tools.executeCalculation(tool)
                }
            })
            val controller = AgentTaskController(tasks, this, { claimed, run, _ ->
                val number = claimed.plan.attempts.size
                assertNull(slots.activeReceipt("chat"))
                if (number == 2) assertEquals(claimed.plan.attempts.first().id, claimed.plan.steps.first().acceptedRun)
                val admission = slots.tryAdmit(claimed.chatId) as ChatTurnSubmissionResult.Accepted
                val time = 40L + number
                run.beforeProvider(admission.receipt, time)
                val request = ProviderRequestContext.create("chat", time, 0).copy(taskRun = run)
                val discovered = run.discoverTaskTools(english = number == 1, fullExposure = true) { true }
                val offered = run.restrictTools(discovered)
                assertEquals(listOf("calculate"), offered?.map { it.name })
                run.verifyBoundary(hop = 0)
                val output = StringBuilder()
                provider.sendMessage(
                    context = context, chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = claimed.plan.next!!.text)),
                    modelParameters = emptyList(), enableThinking = true, stream = true, providerRequestContext = request, availableTools = offered,
                    onTokensUpdated = { _, _, _ -> }, onNonFatalError = {}, enableRetry = false,
                ).collect { output.append(it) }
                val payload = JSONObject(server.takeRequest().body.readUtf8())
                val tools = payload.getJSONArray("tools")
                assertEquals(1, tools.length())
                assertEquals("calculate", tools.getJSONObject(0).getString("name"))
                assertTrue(tools.getJSONObject(0).getJSONObject("parameters").getJSONObject("properties").has("expression"))
                val result = ToolExecutionManager.executeInvocations(
                    ToolExecutionManager.extractToolInvocations(output.toString()), context, handler, packages,
                    object : StreamCollector<String> { override suspend fun emit(value: String) {} },
                    callerChatId = "chat", taskRun = run,
                ).single()
                assertEquals(granted, result.success)
                if (removeOperation) db.openHelper.writableDatabase.execSQL(
                    "DELETE FROM tool_invocation_ledger WHERE remoteResponseId='response-0'"
                )
                val message = ChatMessage("ai", result.result.toString(), timestamp = time, completedAt = time + 1)
                db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", message, number))
                assertTrue(slots.releaseIfMatches("chat", admission.receipt.turnId, InputProcessingState.Completed, message))
                admission
            }, { _, _ -> assertFalse(granted) })
            controller.start(task)
            val ended = withTimeout(30_000) {
                tasks.observe("chat").first { rows ->
                    val state = rows.single()
                    state.terminal || state.phase == TaskPhase.UNKNOWN || state.phase == TaskPhase.BLOCKED ||
                        state.phase == TaskPhase.REVIEW && state.plan.attempts.last().verification != com.kiyori.data.agent.TaskVerification.VERIFIED
                }.single()
            }
            if (!granted || removeOperation || expected != "42") {
                assertEquals(1, server.requestCount)
                assertEquals(if (granted) 1 else 0, calls.get())
                assertNull(ended.plan.attempts.single().acceptance)
                assertTrue(ended.plan.steps.all { it.acceptedRun == null })
                when {
                    !granted -> {
                        assertEquals(TaskPhase.BLOCKED, ended.phase)
                        assertEquals("PERMISSION", ended.plan.attempts.single().outcome)
                    }
                    removeOperation -> assertEquals(TaskPhase.UNKNOWN, ended.phase)
                    else -> {
                        assertEquals(TaskPhase.REVIEW, ended.phase)
                        assertEquals(com.kiyori.data.agent.TaskVerification.FAILED, tasks.review(ended).verification)
                    }
                }
                return@withLedger
            }
            assertEquals(ended.plan.attempts.toString(), TaskPhase.COMPLETED, ended.phase)
            assertEquals(2, calls.get())
            assertEquals(2, server.requestCount)
            assertEquals(0, ended.plan.remainingCalls)
            assertEquals(0, ended.plan.remainingAttempts)
            assertEquals(2, ended.plan.attempts.map { it.evidence!!.operations.single() }.distinct().size)
            assertTrue(ended.plan.attempts.all { it.acceptance == com.kiyori.data.agent.TaskAcceptance.HOST_V1 })
            assertEquals(ended, AgentTaskRepository(db).observe("chat").first().single())
        }
    }

    @Test
    fun taskReceiptFollowsRealResponsesToolAndRoomEvidenceUntilHumanAcceptance() = withLedger { repository, db ->
        val context: Application = RuntimeEnvironment.getApplication()
        val tasks = AgentTaskRepository(db)
        tasks.projects.create("chat", "Arithmetic", "fixture: show calculation")
        val task = tasks.create("chat", TaskDraft("compute", "42", "calculate 6*7", toolLimit = 1))
        val slots = ChatTurnAdmissionCoordinator()
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events()))
            val provider = LocalProvider(server.url("/v1/responses").toString(), RepositoryOpenAIResponsesExecutionPersistence(repository))
            val permission = mock<ToolPermissionSystem>()
            val handler = mock<AIToolHandler>()
            val packages = mock<PackageManager>()
            whenever(packages.getAvailablePackages()).thenReturn(emptyMap())
            whenever(handler.getToolPermissionSystem()).thenReturn(permission)
            whenever(handler.checkToolInterception(any())).thenReturn(AIToolHookDecision.Allow)
            whenever(permission.checkToolPermission(any())).thenReturn(true)
            val calls = AtomicInteger()
            whenever(handler.getToolExecutorOrActivate("calculate")).thenReturn(object : ToolExecutor {
                override fun invoke(tool: AITool): ToolResult {
                    calls.incrementAndGet()
                    val expression = tool.parameters.single { it.name == "expression" }.value
                    return ToolResult(tool.name, true, StandardCalculator.calculateExpression(expression))
                }
            })
            val controller = AgentTaskController(tasks, this, { claimed, run, _ ->
                val accepted = slots.tryAdmit(claimed.chatId) as ChatTurnSubmissionResult.Accepted
                run.beforeProvider(accepted.receipt, 40)
                val request = ProviderRequestContext.create("chat", 40, 0).copy(taskRun = run)
                assertSame(run, request.forHop(1).taskRun)
                val output = StringBuilder()
                provider.sendMessage(
                    context = context,
                    chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = run.projectInput(claimed.plan.next!!.text))),
                    modelParameters = emptyList(), enableThinking = true, stream = true,
                    providerRequestContext = request,
                    onTokensUpdated = { _, _, _ -> }, onNonFatalError = {}, enableRetry = false,
                ).collect { output.append(it) }
                val invocations = ToolExecutionManager.extractToolInvocations(output.toString())
                val collector = object : StreamCollector<String> { override suspend fun emit(value: String) {} }
                val result = ToolExecutionManager.executeInvocations(
                    invocations, context, handler, packages, collector, callerChatId = "chat", taskRun = request.taskRun,
                ).single()
                assertTrue(result.success)
                val reply = ChatMessage("ai", result.result.toString(), timestamp = 40, completedAt = 41)
                db.messageDao().insertMessage(MessageEntity.fromChatMessage("chat", reply, 1))
                slots.releaseIfMatches("chat", accepted.receipt.turnId, InputProcessingState.Completed, reply)
                accepted
            }, { _, _ -> fail() })
            controller.start(task)
            val review = withTimeout(30_000) {
                tasks.observe("chat").first { it.singleOrNull()?.phase == TaskPhase.REVIEW }.single()
            }
            assertEquals(1, server.requestCount)
            val body = server.takeRequest().body.readUtf8()
            assertEquals(1, Regex("fixture: show calculation").findAll(body).count())
            assertEquals(1, calls.get())
            assertEquals(1, review.plan.attempts.single().calls)
            assertTrue(db.chatContentDao().getMessageByTimestamp("chat", 40)!!.content.contains("42"))
            assertEquals(TaskPhase.COMPLETED, tasks.accept(review).phase)
        }
    }

    @Test
    @Config(sdk = [35], application = Application::class)
    fun comparisonThroughMainSubmissionPersistsThreeDistinctReceipts() = comparisonChain()

    @Test @Config(sdk = [35], application = Application::class)
    fun missingSideRequiresManualApprovalBeforeSingleSourceReport() = comparisonChain(emptySides = 1)

    @Test @Config(sdk = [35], application = Application::class)
    fun emptySelectionsCannotAuthorizeAReport() = comparisonChain(emptySides = 2)

    @Test @Config(sdk = [35], application = Application::class)
    fun boundedLocationStopsAtReportWithOneSessionAndNoTools() = comparisonChain(automatic = true)
    @Test @Config(sdk = [35], application = Application::class)
    fun emptyLocationStopsBeforeBAndRequiresExplicitReview() = comparisonChain(1, automatic = true)
    @Test @Config(sdk = [35], application = Application::class)
    fun revokedReadAfterSubmissionCannotAdvance() = comparisonChain(automatic = true, revoke = true)
    @Test @Config(sdk = [35], application = Application::class)
    fun backgroundDuringPostDoesNotReleaseAnotherSubmission() = comparisonChain(automatic = true, background = true)
    @Test @Config(sdk = [35], application = Application::class)
    fun changedSourceAfterPostLeavesLocationUnaccepted() = comparisonChain(automatic = true, replace = true)

    internal fun comparisonChain(
        emptySides: Int = 0, automatic: Boolean = false, revoke: Boolean = false,
        background: Boolean = false, replace: Boolean = false,
        interaction: ((AgentTaskController, String, String) -> Unit)? = null,
    ) = withLedger { repository, db ->
        val context: Application = RuntimeEnvironment.getApplication()
        val folder = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "excerpt").toFile()
        val chat = "selected-" + java.util.UUID.randomUUID()
        db.chatDao().insertChat(ChatEntity(chat, "fixture", workspace = folder.canonicalPath))
        val tasks = AgentTaskRepository(db)
        val project = tasks.projects.create(chat, "资料", "PROJECT_SENTINEL")
        val source = tasks.projects.chats(project.projectId).first().single()
        val originals = listOf(
            "# 计划\n负责人：林然\n交付日：2027-03-10\n交付范围：Android 客户端\nA_ONLY\nOUTSIDE_A",
            "# 计划\n负责人：林然\n交付日：2027-03-17\n交付范围：Android 客户端、离线帮助\nB_ONLY\nOUTSIDE_B",
        )
        val links = originals.mapIndexed { i, raw ->
            val file = folder.resolve("plan-v" + (i + 1) + ".md")
            file.writeText(raw)
            tasks.attachMaterial(project, source, file.name)
        }
        folder.resolve("AGENT.md").writeText("RULE_SENTINEL")
        folder.resolve("hidden.md").writeText("HIDDEN_SENTINEL")
        val mayRead = java.util.concurrent.atomic.AtomicBoolean(true)
        val backgroundListener = java.util.concurrent.atomic.AtomicReference<(() -> Unit)?>(null)
        val unattended = java.util.concurrent.atomic.AtomicBoolean(false)
        val approve: FileApproval = { name, path ->
            check(name == "read_file_binary" && links.any { folder.resolve(it.relativePath).path == path })
            val allowed: suspend () -> Boolean = { mayRead.get() }
            allowed
        }
        val pages = tasks.readPair(project, links, approve)
        val refs = pages.mapIndexed { i, page -> page.version(links[i], 2, 5) }
        val owner = kotlinx.coroutines.CoroutineScope(Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
        val model = ModelConfigData("isolated-$chat", "fixture", apiKey = "loopback-fixture",
            modelName = "gpt-5.6-sol", apiProviderType = ApiProviderType.OPENAI_RESPONSES,
            apiEndpoint = "https://api.openai.com/v1/responses")
        val card = CharacterCard("local", "fixture", characterSetting = "ROLE_SENTINEL")
        val binding = MessageCoordinationDelegate.TaskBinding(card, model, 0)
        val history = java.util.concurrent.CopyOnWriteArrayList(listOf(ChatMessage("user", "HISTORY_SENTINEL")))
        val errors = java.util.concurrent.CopyOnWriteArrayList<String>()
        try {
            MockWebServer().use { server ->
                server.start()
                val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
                    .proxy(java.net.Proxy.NO_PROXY)
                    .addInterceptor { chain ->
                        chain.proceed(chain.request().newBuilder().url(server.url("/v1/responses")).build()).also {
                            if (revoke) mayRead.set(false)
                            if (replace) folder.resolve(links.first().relativePath).writeText(originals.first().replace("林然", "周宁"))
                            if (background) checkNotNull(backgroundListener.get()).invoke()
                        }
                    }.build()
                val config = ModelConfigManager(context)
                config.saveModelConfig(model)
                com.kiyori.runtime.chat.AIMessageManager.initialize(context)
                val service = EnhancedAIService.getChatInstance(context, chat)
                // 只替换服务工厂的 HTTP 客户端，模型配置、租约、请求编译、流与持久化仍走生产入口。
                val transport = OpenAIResponsesProvider(model.apiEndpoint, SingleApiKeyProvider(model.apiKey), model.modelName, client)
                val manager = MultiServiceManager(context, modelConfigManager = config, serviceFactory = { chosen, _, _ ->
                    check(chosen.id == model.id)
                    transport
                })
                EnhancedAIService::class.java.getDeclaredField("multiServiceManager").apply {
                    isAccessible = true
                    set(service, manager)
                }
                val delegate = MessageProcessingDelegate(
                    context, owner, { service }, { history.toList() }, { history.toList() }, { true },
                    addMessageToChat = { id, message ->
                        val prior = db.chatContentDao().getMessageByTimestamp(id, message.timestamp)
                        val row = MessageEntity.fromChatMessage(id, message, history.size)
                        if (prior == null) db.messageDao().insertMessage(row)
                        else db.messageDao().updateMessage(row.copy(messageId = prior.messageId))
                        history.removeAll { it.timestamp == message.timestamp }
                        history.add(message)
                    },
                    retractStreamingMessages = { _, _ -> error("unexpected retraction") },
                    saveCurrentChat = {}, showErrorMessage = { errors.add(it) }, updateChatTitle = { _, _ -> },
                    getChatTitle = { "fixture" }, onTurnStatisticsReady = { _, _, _, _ -> },
                    onTokenLimitExceeded = { _, _, _, _ -> error("unexpected summary") },
                    getIsAutoReadEnabled = { false }, speakMessageHandler = { _, _ -> },
                )
                val slots = MessageProcessingDelegate::class.java.getDeclaredField("admissionCoordinator")
                    .apply { isAccessible = true }.get(delegate) as ChatTurnAdmissionCoordinator
                val controller = AgentTaskController(tasks, owner, submit = { task, run, _ ->
                    check(slots.activeReceipt(chat) == null && !delegate.isChatLoading(chat))
                    delegate.submitUserMessage(chatId = chat, messageTextOverride = task.plan.next!!.text,
                        roleCardId = card.id, enableMemoryAutoUpdate = false, maxTokens = 32768,
                        tokenUsageThreshold = 0.9, chatModelConfigIdOverride = model.id, chatModelIndexOverride = 0,
                        turnOptions = ChatTurnOptions(taskRun = run))
                }, cancel = { id, turn -> delegate.cancelMessage(id, turn) },
                    environment = { AgentTaskController.TaskEnvironment(binding,
                        onBackground = { callback ->
                            backgroundListener.set(callback)
                            val unregister: () -> Unit = { backgroundListener.set(null) }
                            unregister
                        },
                        permitsUnattendedRead = { unattended.get() && mayRead.get() },
                    ) }, resolveComparison = { binding })
                for (i in 0..1) {
                    val spans = JSONArray()
                    if (i >= emptySides) for (n in 2..4) spans.put(JSONObject().put("startLine", n).put("endLine", n)
                        .put("quote", originals[i].lines()[n - 1]))
                    server.enqueue(answerStream(i, JSONObject().put("version", 1).put("source", "AB"[i].toString())
                        .put("spans", spans).toString()))
                }
                if (emptySides == 1) server.enqueue(answerStream(2,
                    """{"version":1,"findings":[{"kind":"CHECK","a":"","b":"B2","conclusion":"请核对旧选段日期"}]}"""))
                if (emptySides == 0) server.enqueue(answerStream(2, """{"version":1,"findings":[{"kind":"SAME","a":"A1","b":"B1","conclusion":"负责人相同"},{"kind":"CHANGE","a":"A2","b":"B2","conclusion":"延后七天"},{"kind":"CHANGE","a":"A3","b":"B3","conclusion":"新增离线帮助"}]}"""))
                if (interaction != null) {
                    unattended.set(true)
                    interaction(controller, chat, project.projectId)
                    assertEquals(3, server.requestCount)
                    assertEquals(originals, links.map { folder.resolve(it.relativePath).readText() })
                    val completed = tasks.recent(project.projectId).first().single()
                    assertEquals(TaskPhase.COMPLETED, completed.phase)
                    assertNotNull(completed.plan.comparison!!.deliveries.single().verifiedAt)
                    for (i in 0..2) {
                        val sent = server.takeRequest().body.readUtf8()
                        assertTrue("OUTSIDE_" !in sent && "SENTINEL" !in sent)
                        assertEquals(i == 0, "A_ONLY" in sent)
                        assertEquals(i == 1, "B_ONLY" in sent)
                    }
                    return@withLedger
                }
                val target = tasks.destinations("", project.projectId, 0).first().single()
                var task = tasks.createComparison(target, TaskDraft("有哪些变化", "核对逐字引用", "定位甲\n定位乙\n对照"),
                    controller.comparisonPlan(chat, refs), pages)
                assertEquals(0, server.requestCount)
                if (automatic) {
                    val window = tasks.comparisonWindow(task, approve)
                    assertTrue(runCatching { controller.startComparison(window, "", locate = true) }.isFailure)
                    assertEquals(0, server.requestCount)
                    unattended.set(true)
                    controller.startComparison(window, "", locate = true)
                    assertTrue(runCatching { controller.startComparison(window, "", locate = true) }.isFailure)
                    withTimeout(45_000) {
                        while (controller.locationSession.value != null) {
                            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                            kotlinx.coroutines.delay(10)
                        }
                    }
                    val reviewed = tasks.observe(chat).first().single()
                    assertNull(slots.activeReceipt(chat))
                    val attempts = reviewed.plan.attempts
                    assertEquals(1, attempts.map { it.sessionId }.distinct().size)
                    assertTrue(attempts.all { it.directLimit == 0 && it.calls == 0 })
                    if (emptySides > 0 || revoke || replace || background) {
                        assertEquals(1, server.requestCount)
                        assertEquals(8, reviewed.plan.remainingAttempts)
                        assertTrue(reviewed.plan.steps.all { it.acceptedRun == null })
                        assertFalse(reviewed.running)
                        if (emptySides > 0) {
                            assertEquals(TaskPhase.REVIEW, reviewed.phase)
                            assertTrue(tasks.comparisonWindow(reviewed, approve).missingCurrent)
                        }
                        return@withLedger
                    }
                    assertEquals(TaskPhase.REVIEW, reviewed.phase)
                    assertEquals(3, server.requestCount)
                    assertEquals(6, reviewed.plan.remainingAttempts)
                    assertEquals(3, attempts.map { it.submissionId }.distinct().size)
                    assertEquals(listOf("LOCATION_V1", "LOCATION_V1", null), attempts.map { it.acceptance?.name })
                    val report = tasks.comparisonWindow(reviewed, approve)
                    assertTrue(runCatching { tasks.acceptLocated(report, attempts.last().sessionId!!) { true } }.isFailure)
                    assertEquals(3, report.findings.size)
                    for ((i, attempt) in attempts.withIndex()) {
                        val body = server.takeRequest().body.readUtf8()
                        val expected = EvidenceProtocol.request(reviewed.plan.steps[i].stage!!, reviewed.plan.goal,
                            report.pages, report.quotes)
                        EvidenceProtocol.verifyBody(body, expected, model.modelName, transport.isolatedCacheKey())
                        assertEquals(com.kiyori.data.agent.sha256Of(body.toByteArray()), attempt.evidence?.wireSha)
                        assertFalse("SENTINEL" in body || "OUTSIDE_" in body)
                        assertEquals(i == 0, "A_ONLY" in body)
                        assertEquals(i == 1, "B_ONLY" in body)
                    }
                    val reopened = tasks.reopen(reviewed, reviewed.plan.steps.first().id)
                    assertEquals(attempts[1].id, reopened.plan.steps[1].acceptedRun)
                    assertEquals(6, reopened.plan.remainingAttempts)
                    assertTrue(runCatching { tasks.acceptComparison(report, null) }.isFailure)
                    return@withLedger
                }
                for (i in 0..2) {
                    val window = tasks.comparisonWindow(task, approve)
                    controller.startComparison(window, "")
                    val review = withTimeout(45_000) {
                        val result = async(Dispatchers.Default) {
                            tasks.observe(chat).first { it.single().revision > task.revision && !it.single().running }.single()
                        }
                        while (!result.isCompleted) {
                            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                            kotlinx.coroutines.delay(10)
                        }
                        result.await()
                    }
                    if (review.phase != TaskPhase.REVIEW) {
                        org.robolectric.shadows.ShadowLog.getLogs().takeLast(80).mapNotNull { it.throwable }
                            .forEach { error -> errors.add(error.javaClass.simpleName + " " +
                                error.stackTrace.take(5).joinToString()) }
                    }
                    assertEquals("step=$i ${review.plan.attempts.last()} $errors", TaskPhase.REVIEW, review.phase)
                    assertNull(slots.activeReceipt(chat))
                    assertEquals(i + 1, server.requestCount)
                    val sent = server.takeRequest()
                    assertEquals("POST", sent.method)
                    val body = sent.body.readUtf8()
                    EvidenceProtocol.verifyBody(body, checkNotNull(window.request), model.modelName, transport.isolatedCacheKey())
                    assertFalse("SENTINEL" in body || "OUTSIDE_" in body || "tools" in JSONObject(body).keys().asSequence())
                    assertEquals(i == 0, "A_ONLY" in body)
                    assertEquals(i == 1, "B_ONLY" in body)
                    val attempt = review.plan.attempts.last()
                    val receipt = checkNotNull(attempt.evidence)
                    assertTrue(receipt.operations.isEmpty())
                    assertEquals(attempt.timestamp, repository.getExecution(receipt.executions.single())?.messageTimestamp)
                    assertEquals(com.kiyori.data.agent.sha256Of(body.toByteArray()), receipt.wireSha)
                    val checked = tasks.comparisonWindow(review, approve)
                    if (i < emptySides) {
                        assertTrue(checked.missingCurrent)
                        assertTrue(runCatching { tasks.acceptComparison(checked, null) }.isFailure)
                        if (i == 1) {
                            assertTrue(checked.bothMissing)
                            assertTrue(runCatching { tasks.acceptComparison(checked, null, true) }.isFailure)
                            assertEquals(2, server.requestCount)
                            return@withLedger
                        }
                    } else if (i == 2 && emptySides == 1) {
                        assertEquals("", checked.findings.single().a)
                        assertEquals("B2", checked.findings.single().b)
                    } else if (i == 2) {
                        assertEquals(listOf(2, 3, 4, 2, 3, 4), checked.quotes.map { it.first })
                        assertEquals(3, checked.findings.size)
                    }
                    val edits = if (i != 2 || emptySides != 0) null else checked.findings.mapIndexed { index, f ->
                        if (index != 0) f else f.copy(conclusion = "已复核 [参考](https://invalid.example) ![x](remote) ```")
                    }
                    task = tasks.acceptComparison(checked, edits, confirmMissing = i < emptySides)
                    assertTrue(runCatching { tasks.reject(review) }.isFailure)
                }
                assertEquals(TaskPhase.COMPLETED, task.phase)
                assertEquals(3, task.plan.attempts.map { it.submissionId }.distinct().size)
                assertEquals(3, task.plan.attempts.map { it.evidence!!.executions.single() }.distinct().size)
                assertFalse(task.hasDelivery)
                val report = tasks.comparisonWindow(task, approve)
                val labels = ReportLabels("对照报告", "问题", "来源", listOf("变化", "相同", "待确认"),
                    "选段未找到", "人工审核", "人工修订")
                val snapshot = ReportPreview.create(report, "reviewed.md", labels)
                assertTrue("SHA-256" in snapshot.markdown && "L2–5" in snapshot.markdown)
                assertFalse("OUTSIDE_" in snapshot.markdown || folder.path in snapshot.markdown)
                if (emptySides == 0) {
                    assertTrue("人工修订" in snapshot.markdown)
                    assertTrue("\n    已复核 [参考]" in snapshot.markdown)
                } else assertTrue("A · 选段未找到" in snapshot.markdown)
                val file = folder.resolve(snapshot.name)
                val operations = mutableListOf<String>()
                val export: FileApproval = { name, path ->
                    check(file.path == path)
                    operations.add(name)
                    val allowed: suspend () -> Boolean = { true }
                    allowed
                }
                assertTrue(runCatching { tasks.saveReport(snapshot) { _, _ -> { false } } }.isFailure)
                assertFalse(file.exists())
                val collision = ReportPreview.create(report, links.first().relativePath, labels)
                assertTrue(runCatching { tasks.saveReport(collision, export) }.exceptionOrNull() is java.nio.file.FileAlreadyExistsException)
                if (emptySides == 0) {
                    val saved = controller.saveReport(snapshot, export)
                    assertTrue(saved.hasDelivery)
                    assertEquals(listOf("write_file_binary", "read_file_binary"), operations)
                    assertArrayEquals(snapshot.markdown.toByteArray(), file.readBytes())
                    val record = saved.plan.comparison!!.deliveries.single()
                    assertNotNull(record.verifiedAt)
                    assertNotNull(record.fileId)
                    assertEquals(record, tasks.recent(project.projectId).first().single().plan.comparison!!.deliveries.single())
                    assertTrue(runCatching { tasks.saveReport(snapshot, export) }.isFailure)
                    val checked = tasks.recheckReport(saved, record, export)
                    val stamp = file.lastModified()
                    file.writeBytes(file.readBytes().apply { this[0] = 33 })
                    check(file.setLastModified(stamp))
                    assertTrue(runCatching {
                        tasks.recheckReport(checked, checked.plan.comparison!!.deliveries.single(), export)
                    }.isFailure)
                } else {
                    // 在第二次更新故障注入 SQLite 写满。原文件与待核对记录必须保留，不能自动重写。
                    db.openHelper.writableDatabase.execSQL("CREATE TRIGGER full_registration BEFORE UPDATE ON agent_tasks " +
                        "WHEN OLD.revision = ${task.revision + 1} BEGIN SELECT RAISE(ABORT, 'database or disk is full'); END")
                    assertTrue(runCatching { tasks.saveReport(snapshot, export) }.isFailure)
                    db.openHelper.writableDatabase.execSQL("DROP TRIGGER full_registration")
                    assertArrayEquals(snapshot.markdown.toByteArray(), file.readBytes())
                    val interrupted = tasks.recent(project.projectId).first().single()
                    val pending = interrupted.plan.comparison!!.deliveries.single()
                    assertNull(pending.verifiedAt)
                    assertTrue(runCatching { tasks.saveReport(snapshot, export) }.isFailure)
                    val recovered = tasks.recheckReport(interrupted, pending, export)
                    assertNotNull(recovered.plan.comparison!!.deliveries.single().verifiedAt)
                    assertNull(recovered.plan.comparison.deliveries.single().fileId)
                    assertArrayEquals(snapshot.markdown.toByteArray(), file.readBytes())
                }
                assertEquals(3, server.requestCount)
                assertEquals(originals, links.map { folder.resolve(it.relativePath).readText() })
            }
        } finally {
            owner.cancel()
            val ownerJob = owner.coroutineContext[kotlinx.coroutines.Job]
            // Robolectric 主线程在 runBlocking 内不会自动派发 Main Looper，取消收尾中的 Dispatchers.Main 需要主动驱动。
            kotlinx.coroutines.withTimeoutOrNull(10_000) {
                while (ownerJob?.isActive == true) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(10)
                }
            }
            EnhancedAIService.releaseChatInstance(chat)
        }
    }

    private fun answerStream(index: Int, reply: String): MockResponse {
        val id = "response-$index"
        val item = JSONObject().put("type", "message").put("id", "msg-$index").put("role", "assistant")
            .put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", reply)))
        val events = listOf(
            JSONObject().put("type", "response.created").put("response", JSONObject().put("id", id)),
            JSONObject().put("type", "response.output_text.delta").put("item_id", "msg-$index")
                .put("output_index", 0).put("content_index", 0).put("delta", reply),
            JSONObject().put("type", "response.completed").put("response", JSONObject().put("id", id)
                .put("status", "completed").put("output", JSONArray().put(item))),
        )
        return MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
            events.mapIndexed { i, e -> "data: " + e.put("sequence_number", i) + "\n\n" }.joinToString(""))
    }

    @Test fun isolatedBodyReachesOnlyLoopbackAndIsRegisteredOnce() = withLedger { repository, _ ->
        val context: Application = RuntimeEnvironment.getApplication()
        val model = com.ai.assistance.operit.data.model.ModelConfigData(
            id = "evidence", name = "fixture", modelName = "gpt-5.6-sol",
            apiProviderType = ApiProviderType.OPENAI_RESPONSES,
        )
        MockWebServer().use { server ->
            server.start()
            // 使用正式 Responses 编译器与执行持久化。客户端固定改写到本机，绝不访问外部网络。
            val client = OkHttpClient.Builder().retryOnConnectionFailure(false).followRedirects(false)
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().url(server.url("/v1/responses")).build())
                }.build()
            val provider = OpenAIResponsesProvider("https://api.openai.com/v1/responses",
                SingleApiKeyProvider("loopback-fixture"), model.modelName, client)
            val expected = "Only A · authorized passage"
            val bounds = AgentTaskRun.Bounds(null, model, null, null, { true }, { true }, expected, {})
            val run = AgentTaskRun("isolation", 0, bounds = bounds) { _, _ -> error("no controller in transport test") }
            val request = ProviderRequestContext.create("chat", 95, 0).copy(taskRun = run)
            suspend fun send(value: String) {
                provider.sendMessage(context = context, chatHistory = listOf(PromptTurn(PromptTurnKind.USER, value)),
                    modelParameters = emptyList(), enableThinking = false, stream = true,
                    providerRequestContext = request, onTokensUpdated = { _, _, _ -> }, onNonFatalError = {},
                    enableRetry = false).collect { }
            }
            server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":{"message":"fixture"}}"""))
            runCatching { send("other-history-$expected") }
            assertEquals(0, server.requestCount)
            assertNull(repository.getExecution(request.localExecutionId))
            val error = runCatching { send(expected) }.exceptionOrNull()
            assertEquals(error?.stackTraceToString(), 1, server.requestCount)
            val sent = server.takeRequest().body.readUtf8()
            com.kiyori.data.agent.EvidenceProtocol.verifyBody(sent, expected, model.modelName, provider.isolatedCacheKey())
            assertFalse(sent.contains("other-history"))
            assertEquals(run.wireSha, requireNotNull(repository.getExecution(request.localExecutionId)).requestFingerprint)
            assertEquals(listOf(request.localExecutionId), run.ledgerReferences().first)
            assertFalse(run.admitTool())
        }
    }

    @Test
    fun refusalTextIsPublishedOnceAfterItsRoomCommitWithoutCreatingTools() = withLedger { repository, _ ->
        val refusal = "无法执行此请求。"
        val message = JSONObject().put("type", "message").put("id", "refusal-message")
            .put("content", JSONArray().put(JSONObject().put("type", "refusal").put("refusal", refusal)))
        val values = listOf(
            JSONObject().put("type", "response.created").put("response", JSONObject().put("id", "refusal-response")),
            JSONObject().put("type", "response.refusal.delta").put("item_id", "refusal-message")
                .put("output_index", 0).put("content_index", 0).put("delta", "无法执行"),
            JSONObject().put("type", "response.refusal.done").put("item_id", "refusal-message")
                .put("output_index", 0).put("content_index", 0).put("refusal", refusal),
            JSONObject().put("type", "response.completed").put("response", JSONObject().put("id", "refusal-response")
                .put("status", "completed").put("output", JSONArray().put(message))),
        )
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(values.mapIndexed { index, value ->
                "data: ${value.put("sequence_number", index)}\n\n"
            }.joinToString("")))
            val output = StringBuilder()
            LocalProvider(server.url("/v1/responses").toString(), RepositoryOpenAIResponsesExecutionPersistence(repository)).sendMessage(
                context = RuntimeEnvironment.getApplication(), chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = "fixture")),
                modelParameters = emptyList(), enableThinking = true, stream = true,
                providerRequestContext = ProviderRequestContext("refusal-execution", "chat", 2L, 0, 0),
                onTokensUpdated = { _, _, _ -> }, onNonFatalError = {}, enableRetry = false,
            ).collect { chunk ->
                assertTrue(requireNotNull(repository.getExecution("refusal-execution")).lastAppliedSequence >= 1L)
                val stored = requireNotNull(repository.getMessageStateForExecution("refusal-execution"))
                assertTrue(JSONArray(stored.outputItemsJson).getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("refusal").isNotEmpty())
                output.append(chunk)
            }
            assertEquals(refusal, output.toString())
            assertTrue(ToolExecutionManager.extractToolInvocations(output.toString()).isEmpty())
            assertEquals(3L, repository.getExecution("refusal-execution")?.lastAppliedSequence)
            assertEquals(4, repository.getEvents("refusal-execution").size)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun repeatedExecutionCreationFailuresReleaseNativeSessionsBeforeTransport() = withLedger { repository, _ ->
        val persistence = object : OpenAIResponsesExecutionPersistence by RepositoryOpenAIResponsesExecutionPersistence(repository) {
            override suspend fun createExecution(execution: ProviderExecutionEntity, initialMessageState: MessageProviderStateEntity) {
                throw IllegalStateException("fixture-create-failed")
            }
        }
        MockWebServer().use { server ->
            server.start()
            val provider = LocalProvider(server.url("/v1/responses").toString(), persistence)
            // 超过有界 JNI 注册表的容量；未关闭初始化失败的句柄会在第 129 次改变错误。
            repeat(130) { index ->
                val error = runCatching {
                    provider.sendMessage(context = RuntimeEnvironment.getApplication(),
                        chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = "fixture")),
                        modelParameters = emptyList(), enableThinking = true, stream = true,
                        providerRequestContext = ProviderRequestContext("create-failure-$index", "chat", 2L, 0, 0),
                        onTokensUpdated = { _, _, _ -> }, onNonFatalError = {}, enableRetry = false).collect { }
                }.exceptionOrNull()
                assertNotNull(error)
                assertTrue("Unexpected failure after $index attempts: $error", generateSequence(error) { it.cause }
                    .any { it.message?.contains("fixture-create-failed") == true })
            }
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun middleTextSnapshotAndRecoveryShareTheRealRoomTransaction() = withLedger { repository, database ->
        val execution = ProviderExecutionEntity(localExecutionId = "projection", chatId = "chat", messageTimestamp = 2L,
            variantIndex = 0, hopOrdinal = 0, provider = "OPENAI_RESPONSES", modelName = "fixture",
            transportKind = "RESPONSES", requestFingerprint = "fixture", status = ProviderExecutionStatus.SUBMITTING.name,
            createdAt = 1L, updatedAt = 1L)
        fun payload(sequence: Long, type: String) = JSONObject().put("type", type).put("sequence_number", sequence)
            .put("response_id", "projection-response")
        suspend fun append(event: OpenAIResponsesStreamEvent, candidate: OpenAIResponsesExecutionState) = repository.appendEvent(
            candidate.localExecutionId, event.remoteResponseId, event.sequenceNumber, event.type, event.payloadJson,
            candidate.toMessageProviderState(2L), candidate.terminalEventType, candidate.lastErrorCode,
            candidate.lastErrorMessage, receivedAt = 2L,
        )
        OpenAIResponsesExecutionState.create(ProviderRequestContext("projection", "chat", 2L, 0, 0),
            "OPENAI_RESPONSES", "fixture", 1L).use { source ->
            repository.createExecution(execution, source.toMessageProviderState(1L))
            source.commitEvent(payload(0, "response.created").put("response", JSONObject().put("id", "projection-response")), ::append)
            source.commitEvent(payload(1, "response.output_text.delta").put("output_index", 0).put("content_index", 0)
                .put("item_id", "message").put("delta", "中😀"), ::append)
            val stored = requireNotNull(repository.getMessageStateForExecution("projection"))
            assertEquals("中😀", JSONArray(stored.outputItemsJson).getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text"))
            OpenAIResponsesExecutionState.restore(requireNotNull(repository.getExecution("projection")), repository.getEvents("projection")).use { restored ->
                assertEquals(source.toMessageProviderState(2L), restored.toMessageProviderState(2L))
                database.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_projection BEFORE INSERT ON provider_execution_events BEGIN SELECT RAISE(ABORT, 'fixture_projection'); END")
                try {
                    restored.commitEvent(payload(2, "response.output_text.delta").put("output_index", 0).put("content_index", 0)
                        .put("item_id", "message").put("delta", "uncommitted"), ::append)
                    fail("Room write failure was ignored")
                } catch (_: android.database.sqlite.SQLiteException) { }
                assertEquals(1L, restored.lastAppliedSequence)
                assertEquals(stored, repository.getMessageStateForExecution("projection"))
                assertEquals(2, repository.getEvents("projection").size)
                database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_projection")
            }
            OpenAIResponsesExecutionState.restore(requireNotNull(repository.getExecution("projection")), repository.getEvents("projection")).use { restored ->
                val result = restored.commitProjectedEvent(payload(2, "response.output_text.delta").put("output_index", 0).put("content_index", 0)
                    .put("item_id", "message").put("delta", "后续"), ::append)
                assertEquals("后续", result.projection.getJSONObject("update").getString("textDelta"))
                assertEquals("中😀后续", JSONArray(requireNotNull(repository.getMessageStateForExecution("projection")).outputItemsJson)
                    .getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text"))
            }
        }
    }

    @Test
    fun requestStreamCommitPermissionAndExactlyOnceToolExecutionUseTheProductionChain() = runBlocking {
        // 明确初始化真实 SQLite native runtime，使宿主缺项直接报告，避免 SQLiteOpenHelper
        // 的重开路径用后续 nativeOpen 未注册错误遮蔽第一次加载失败。
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries().build()
        val crypto = LocalTestCrypto()
        val audit = ConversationAuditRepository::class.java.getDeclaredConstructor(
            AppDatabase::class.java, ConversationAuditPayloadStore::class.java, ConversationAuditCrypto::class.java,
        ).apply { isAccessible = true }.newInstance(database, ConversationAuditPayloadStore(context, crypto), crypto)
        val databaseField = AppDatabase::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val auditField = ConversationAuditRepository::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val previousDatabase = databaseField.get(null)
        val previousAudit = auditField.get(null)
        databaseField.set(null, database)
        auditField.set(null, audit)
        try {
            val repository = ProviderExecutionRepository.from(context)
            database.chatDao().insertChat(ChatEntity(id = "chain-chat", title = "fixture", createdAt = 1L, updatedAt = 1L))
            MockWebServer().use { server ->
                server.start()
                server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events()))
                val persistence = BlockingPersistence(RepositoryOpenAIResponsesExecutionPersistence(repository))
                val provider = LocalProvider(server.url("/v1/responses").toString(), persistence)
                val output = StringBuilder()
                val response = async(Dispatchers.Default) {
                    provider.sendMessage(
                        context = context,
                        chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = "计算 6*7")),
                        modelParameters = emptyList(), enableThinking = true, stream = true,
                        providerRequestContext = ProviderRequestContext("chain-execution", "chain-chat", 10L, 0, 0),
                        onTokensUpdated = { _, _, _ -> }, onNonFatalError = {}, enableRetry = false,
                    ).collect { text ->
                        val stored = requireNotNull(repository.getExecution("chain-execution"))
                        assertTrue("Visible text preceded durable commit", stored.lastAppliedSequence >= 1L)
                        if (text.contains("<tool")) assertEquals(ProviderExecutionStatus.COMPLETED.name, stored.status)
                        output.append(text)
                    }
                }
                try {
                    withTimeout(30_000) { persistence.entered.await() }
                    assertEquals("Candidate escaped while the real writer was blocked", "", output.toString())
                    assertEquals(0L, repository.getExecution("chain-execution")?.lastAppliedSequence)
                } finally {
                    persistence.release.complete(Unit)
                }
                response.await()
                val sent = JSONObject(server.takeRequest().body.readUtf8())
                assertTrue(sent.has("input"))
                assertFalse(sent.has("messages"))
                assertEquals(1, server.requestCount)
                assertEquals(5, repository.getEvents("chain-execution").size)
                assertEquals(4L, repository.getExecution("chain-execution")?.lastAppliedSequence)
                assertTrue(output.toString().contains("计算结果"))
                val invocations = ToolExecutionManager.extractToolInvocations(output.toString())
                assertEquals(1, invocations.size)
                assertEquals("call-calc", invocations.single().providerCallId)
                assertEquals("response-chain", invocations.single().providerResponseId)

                val calls = AtomicInteger()
                val handler = mock<AIToolHandler>()
                val permission = mock<ToolPermissionSystem>()
                val packages = mock<PackageManager>()
                whenever(packages.getAvailablePackages()).thenReturn(emptyMap())
                whenever(handler.getToolPermissionSystem()).thenReturn(permission)
                whenever(handler.checkToolInterception(any())).thenReturn(AIToolHookDecision.Allow)
                whenever(handler.getToolExecutorOrActivate("calculate")).thenReturn(object : ToolExecutor {
                    override fun invoke(tool: AITool): ToolResult {
                        calls.incrementAndGet()
                        val expression = tool.parameters.single { it.name == "expression" }.value
                        return ToolResult(tool.name, true, StandardCalculator.calculateExpression(expression))
                    }
                })
                val collector = object : StreamCollector<String> { override suspend fun emit(value: String) {} }
                whenever(permission.checkToolPermission(any())).thenReturn(false)
                val deniedInvocations = invocations.map { it.copy(providerCallId = "call-denied") }
                val denied = ToolExecutionManager.executeInvocations(deniedInvocations, context, handler, packages, collector, callerChatId = "chain-chat")
                assertFalse(denied.single().success)
                assertEquals(0, calls.get())
                assertEquals(ToolInvocationStatus.DENIED.name,
                    database.toolInvocationLedgerDao().getInvocation("OPENAI_RESPONSES", "response-chain", "call-denied")?.status)

                whenever(permission.checkToolPermission(any())).thenReturn(true)
                repeat(2) {
                    val results = ToolExecutionManager.executeInvocations(invocations, context, handler, packages, collector, callerChatId = "chain-chat")
                    assertTrue(results.single().success)
                    assertTrue(results.single().result.toString().contains("42"))
                }
                assertEquals("Repeated committed call executed twice", 1, calls.get())
                val ledger = database.toolInvocationLedgerDao().getInvocation("OPENAI_RESPONSES", "response-chain", "call-calc")
                assertEquals(ToolInvocationStatus.COMPLETED.name, ledger?.status)
                assertTrue(requireNotNull(ledger).operationId.startsWith("tool_"))
                assertEquals(1L, ledger.executionAttempt)
                // 已提交结果的重放也不能绕过当前权限；拒绝时不泄露结果且不重做。
                whenever(permission.checkToolPermission(any())).thenReturn(false)
                val revokedRun = AgentTaskRun("revoked", 1) { _, _ -> fail() }
                val revoked = ToolExecutionManager.executeInvocations(invocations, context, handler, packages, collector, callerChatId = "chain-chat", taskRun = revokedRun)
                assertEquals(AgentTaskRun.Stop.PERMISSION, revokedRun.progress.value.stop)
                assertEquals(0, revokedRun.progress.value.calls)
                assertFalse(revoked.single().success)
                assertEquals(1, calls.get())
                whenever(permission.checkToolPermission(any())).thenReturn(true)
                assertTrue(requireNotNull(database.conversationAuditDao().getAudit("chain-chat")).eventCount > 5L)

                // 顶层 error 不能绕过 durable 失败事件的 Room 提交；失败不产生正文或工具。
                // Config.NONE 不加载产品字符串资源；只隔离本地化格式，仍使用同一真实 Room writer。
                val failureContext = spy<Context>(context)
                doReturn("Provider response failed: fixture failure").whenever(failureContext).getString(any(), any())
                server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(
                    "data: {\"type\":\"response.created\",\"sequence_number\":0,\"response\":{\"id\":\"response-failure\",\"status\":\"in_progress\"}}\n\n" +
                        "data: {\"type\":\"response.error\",\"sequence_number\":1,\"response_id\":\"response-failure\",\"error\":{\"code\":\"fixture_failure\",\"message\":\"fixture failure\"}}\n\n"))
                val failure = runCatching {
                    provider.sendMessage(
                        context = failureContext, chatHistory = listOf(PromptTurn(kind = PromptTurnKind.USER, content = "failure fixture")),
                        modelParameters = emptyList(), enableThinking = true, stream = true,
                        providerRequestContext = ProviderRequestContext("chain-failure", "chain-chat", 11L, 0, 0),
                        onTokensUpdated = { _, _, _ -> }, onNonFatalError = {}, enableRetry = false,
                    ).collect { error("Failure must not publish text or tools") }
                }.exceptionOrNull()
                assertTrue("Unexpected failure: ${failure?.stackTraceToString()}", failure is OpenAIResponsesTerminalException)
                assertEquals(2, repository.getEvents("chain-failure").size)
                assertEquals(1L, repository.getExecution("chain-failure")?.lastAppliedSequence)
                assertEquals(ProviderExecutionStatus.FAILED.name, repository.getExecution("chain-failure")?.status)
                assertEquals(2, server.requestCount)
                assertEquals(1, calls.get())
            }
        } finally {
            databaseField.set(null, previousDatabase)
            auditField.set(null, previousAudit)
            database.close()
        }
    }

    @Test
    fun roomSerializesConcurrentClaimsAndRejectsIdentityAndGenerationConflicts() = withLedger { repository, database ->
        val pending = register(repository, "concurrent")
        val approved = repository.coordinateToolInvocation(pending, Action.APPROVE).invocation
        val start = CompletableDeferred<Unit>()
        val contenders = (1..2).map {
            async(Dispatchers.Default) { start.await(); repository.coordinateToolInvocation(approved, Action.CLAIM) }
        }
        start.complete(Unit)
        val claims = contenders.map { it.await() }
        assertEquals(1, claims.count { it.decision == Decision.EXECUTE })
        assertEquals(1, claims.count { it.decision == Decision.ALREADY_RUNNING })
        val running = claims.single { it.decision == Decision.EXECUTE }.invocation
        assertEquals(1L, running.executionAttempt)
        val failure = runCatching { register(repository, "concurrent", "{\"expression\":\"5*7\"}") }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("IDENTITY_CONFLICT"))
        for (stale in listOf(running.copy(authorizationGeneration = "old"), running.copy(resourceIdentity = "another"),
            running.copy(operationId = "another"), running.copy(executionAttempt = 0))) {
            assertTrue(runCatching { repository.coordinateToolInvocation(stale, Action.COMPLETE, "42") }.isFailure)
        }
        val completed = repository.coordinateToolInvocation(running, Action.COMPLETE, "{\"result\":42}")
        assertEquals(Decision.REUSE, completed.decision)
        assertEquals(ToolInvocationStatus.COMPLETED.name,
            database.toolInvocationLedgerDao().getInvocation("p", "r", "concurrent")?.status)
        assertEquals(Decision.REUSE, repository.coordinateToolInvocation(approved, Action.CLAIM).decision)
        assertEquals(completed.invocation.operationId, register(repository, "concurrent").operationId)
    }

    @Test
    fun cancellationRequiresOwnerReceiptAndUnknownCannotBeReclaimed() = withLedger { repository, database ->
        val pending = register(repository, "cancel")
        val approved = repository.coordinateToolInvocation(pending, Action.APPROVE).invocation
        val running = repository.coordinateToolInvocation(approved, Action.CLAIM).invocation
        val cancelling = repository.coordinateToolInvocation(running, Action.REQUEST_CANCEL)
        assertEquals(Decision.CANCELLING, cancelling.decision)
        assertEquals(Decision.CANCELLING, repository.coordinateToolInvocation(approved, Action.CLAIM).decision)
        val unknown = repository.coordinateToolInvocation(cancelling.invocation, Action.UNKNOWN)
        assertEquals(Decision.UNKNOWN, unknown.decision)
        assertEquals(running.operationId, unknown.invocation.operationId)
        assertEquals(Decision.UNKNOWN, repository.coordinateToolInvocation(approved, Action.CLAIM).decision)
        assertTrue(runCatching { repository.coordinateToolInvocation(unknown.invocation, Action.CONFIRM_CANCELLED) }.isFailure)
        val resolved = repository.coordinateToolInvocation(running, Action.COMPLETE, "42")
        assertEquals(Decision.REUSE, resolved.decision)
        val second = repository.coordinateToolInvocation(register(repository, "cancel-before-claim"), Action.REQUEST_CANCEL)
        assertEquals(ToolInvocationStatus.CANCELLING.name, second.invocation.status)
        assertEquals(Decision.CANCELLED, repository.coordinateToolInvocation(second.invocation, Action.CONFIRM_CANCELLED).decision)
        assertEquals(ToolInvocationStatus.CANCELLED.name,
            database.toolInvocationLedgerDao().getInvocation("p", "r", "cancel-before-claim")?.status)
    }

    @Test
    fun repositoryRecreationRestoresCompletedAndInvalidatesPriorOwnerAuthorization() = withLedger { repository, database ->
        val dao = database.toolInvocationLedgerDao()
        val pending = register(repository, "restart")
        val approved = repository.coordinateToolInvocation(pending, Action.APPROVE).invocation
        // 只替换测试行的进程代际，模拟旧进程退出；恢复仍走生产仓储和 Rust。
        val old = approved.copy(authorizationGeneration = "previous-process")
        dao.updateCoordinatedInvocation(old)
        val recovered = register(repository, "restart")
        assertEquals(ToolInvocationStatus.PENDING.name, recovered.status)
        assertNotEquals(old.authorizationGeneration, recovered.authorizationGeneration)
        assertTrue(runCatching { repository.coordinateToolInvocation(old, Action.APPROVE) }.isFailure)
        val running = repository.coordinateToolInvocation(repository.coordinateToolInvocation(recovered, Action.APPROVE).invocation, Action.CLAIM).invocation
        dao.updateCoordinatedInvocation(running.copy(authorizationGeneration = "previous-process"))
        val unknown = register(repository, "restart")
        assertEquals(ToolInvocationStatus.UNKNOWN.name, unknown.status)
        assertEquals(running.operationId, unknown.operationId)
        assertEquals(Decision.UNKNOWN, repository.coordinateToolInvocation(unknown, Action.CLAIM).decision)

        val another = register(repository, "completed")
        val claimed = repository.coordinateToolInvocation(repository.coordinateToolInvocation(another, Action.APPROVE).invocation, Action.CLAIM).invocation
        val completed = repository.coordinateToolInvocation(claimed, Action.COMPLETE, "42").invocation
        dao.updateCoordinatedInvocation(completed.copy(authorizationGeneration = "previous-process"))
        val restored = register(repository, "completed")
        assertEquals(ToolInvocationStatus.COMPLETED.name, restored.status)
        assertEquals("42", restored.resultJson)
        assertEquals(completed.operationId, restored.operationId)
    }

    @Test
    fun rollbackCannotPublishCompletionAndLegacyRowsRetainTheirOriginalIdentity() = withLedger { repository, database ->
        val pending = register(repository, "rollback")
        val running = repository.coordinateToolInvocation(repository.coordinateToolInvocation(pending, Action.APPROVE).invocation, Action.CLAIM).invocation
        database.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_tool_commit BEFORE UPDATE ON tool_invocation_ledger WHEN NEW.status = 'COMPLETED' BEGIN SELECT RAISE(ABORT, 'fixture commit failure'); END")
        assertTrue(runCatching { repository.coordinateToolInvocation(running, Action.COMPLETE, "42") }.isFailure)
        assertEquals(ToolInvocationStatus.RUNNING.name, database.toolInvocationLedgerDao().getInvocation("p", "r", "rollback")?.status)
        val unknown = repository.coordinateToolInvocation(running, Action.UNKNOWN)
        assertEquals(Decision.UNKNOWN, unknown.decision)
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_tool_commit")

        val legacy = rawInvocation("legacy").copy(status = ToolInvocationStatus.COMPLETED.name, resultJson = "42", startedAt = 1L)
        database.toolInvocationLedgerDao().insertIgnoringDuplicate(legacy)
        val restored = register(repository, "legacy")
        assertEquals("legacy", restored.callId)
        assertEquals("exec", restored.localExecutionId)
        assertEquals("42", restored.resultJson)
        assertEquals(1L, restored.executionAttempt)
        assertEquals(ToolInvocationStatus.COMPLETED.name, restored.status)
    }

    private suspend fun register(repository: ProviderExecutionRepository, call: String, arguments: String = "{\"expression\":\"6*7\"}") =
        repository.registerToolInvocation(rawInvocation(call, arguments)).invocation

    @Test
    fun reviewRoleBlocksToolBatchBeforePermissionHooksPackageActivationAndLedgerWrites() = withLedger { _, database ->
        val context: Application = RuntimeEnvironment.getApplication()
        val handler = mock<AIToolHandler>()
        val packages = mock<PackageManager>()
        val collector = object : StreamCollector<String> { override suspend fun emit(value: String) = error("unexpected") }
        for (name in listOf("write_file", "subagent:run", "use_package", "read_file")) {
            val state = com.kiyori.runtime.api.chat.enhance.SubtaskExecutionState(1).apply { restrictToReview() }
            val invocation = ToolInvocation(AITool(name), "", IntRange.EMPTY, "p", "review", "r")
            val failure = runCatching {
                ToolExecutionManager.executeInvocations(listOf(invocation), context, handler, packages, collector,
                    callerChatId = "chat", subtaskExecution = state)
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals("permission_denied", org.json.JSONObject(checkNotNull(state.takeOutcomeJson())).getString("reason"))
            assertNull(database.toolInvocationLedgerDao().getInvocation("p", "r", "review"))
        }
        org.mockito.Mockito.verifyNoInteractions(handler, packages)
    }

    @Test
    fun handlerResultCommitFailureRemainsUnknownWithoutPublishingSuccessOrExecutingAgain() = withLedger { repository, database ->
        val context: Application = RuntimeEnvironment.getApplication()
        val handler = mock<AIToolHandler>()
        val permission = mock<ToolPermissionSystem>()
        val packages = mock<PackageManager>()
        whenever(packages.getAvailablePackages()).thenReturn(emptyMap())
        whenever(handler.getToolPermissionSystem()).thenReturn(permission)
        whenever(permission.checkToolPermission(any())).thenReturn(true)
        whenever(handler.checkToolInterception(any())).thenReturn(AIToolHookDecision.Allow)
        val calls = AtomicInteger()
        whenever(handler.getToolExecutorOrActivate("calculate")).thenReturn(object : ToolExecutor {
            override fun invoke(tool: AITool): ToolResult {
                calls.incrementAndGet()
                return ToolResult(tool.name, true, StandardCalculator.calculateExpression("6*7"))
            }
        })
        val invocation = ToolInvocation(tool = AITool("calculate", listOf(ToolParameter("expression", "6*7"))),
            rawText = "", responseLocation = IntRange.EMPTY, providerName = "p", providerResponseId = "r", providerCallId = "commit-failure")
        val output = StringBuilder()
        val collector = object : StreamCollector<String> { override suspend fun emit(value: String) { output.append(value) } }
        database.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_tool_result BEFORE UPDATE ON tool_invocation_ledger WHEN NEW.status = 'COMPLETED' BEGIN SELECT RAISE(ABORT, 'fixture commit failure'); END")
        val failure = runCatching {
            ToolExecutionManager.executeInvocations(listOf(invocation), context, handler, packages, collector, callerChatId = "chat")
        }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals(1, calls.get())
        assertEquals("", output.toString())
        org.mockito.kotlin.verify(handler, org.mockito.kotlin.never()).notifyToolExecutionResult(any(), any())
        val stored = database.toolInvocationLedgerDao().getInvocation("p", "r", "commit-failure")
        assertEquals(ToolInvocationStatus.UNKNOWN.name, stored?.status)
        assertEquals("TOOL_RESULT_COMMIT_UNKNOWN", stored?.errorMessage)
        assertNotNull(stored?.operationId)
        val repeated = ToolExecutionManager.executeInvocations(listOf(invocation), context, handler, packages, collector, callerChatId = "chat")
        assertFalse(repeated.single().success)
        assertEquals(1, calls.get())
        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_tool_result")
    }

    private fun rawInvocation(call: String, arguments: String = "{\"expression\":\"6*7\"}"): ToolInvocationLedgerEntity =
        ToolInvocationLedgerEntity(provider = "p", remoteResponseId = "r", callId = call, localExecutionId = "exec",
            toolName = "calculate", argumentsJson = arguments,
            argumentsSha256 = java.security.MessageDigest.getInstance("SHA-256").digest(arguments.toByteArray()).joinToString("") { "%02x".format(it) },
            status = ToolInvocationStatus.PENDING.name, createdAt = 1L, updatedAt = 1L)

    private fun withLedger(block: suspend kotlinx.coroutines.CoroutineScope.(ProviderExecutionRepository, AppDatabase) -> Unit) = runBlocking {
        org.robolectric.nativeruntime.DefaultNativeRuntimeLoader.injectAndLoad()
        val context: Application = RuntimeEnvironment.getApplication()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val crypto = LocalTestCrypto()
        val audit = ConversationAuditRepository::class.java.getDeclaredConstructor(AppDatabase::class.java,
            ConversationAuditPayloadStore::class.java, ConversationAuditCrypto::class.java).apply { isAccessible = true }
            .newInstance(database, ConversationAuditPayloadStore(context, crypto), crypto)
        val dbField = AppDatabase::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val auditField = ConversationAuditRepository::class.java.getDeclaredField("INSTANCE").apply { isAccessible = true }
        // ChatHistoryManager 同时缓存 Room 和审计实例。与两者一起隔离，否则下一个测试会访问已关闭的库。
        val historyClass = com.kiyori.data.repository.ChatHistoryManager::class.java
        val managerField = historyClass.getDeclaredField("INSTANCE").apply { isAccessible = true }
        val previousManager = managerField.get(null)
        val previousDb = dbField.get(null)
        val previousAudit = auditField.get(null)
        managerField.set(null, null)
        dbField.set(null, database)
        auditField.set(null, audit)
        try {
            database.chatDao().insertChat(ChatEntity(id = "chat", title = "fixture", createdAt = 1L, updatedAt = 1L))
            database.providerExecutionDao().insertExecution(ProviderExecutionEntity(localExecutionId = "exec", chatId = "chat",
                messageTimestamp = 1L, variantIndex = 0, hopOrdinal = 0, provider = "p", modelName = "fixture",
                transportKind = "RESPONSES", requestFingerprint = "fixture", status = ProviderExecutionStatus.COMPLETED.name,
                remoteResponseId = "r", createdAt = 1L, updatedAt = 1L))
            block(ProviderExecutionRepository.from(context), database)
        } finally {
            val created = managerField.get(null)
            managerField.set(null, previousManager)
            if (created != null) {
                val scope = historyClass.getDeclaredField("managerScope").apply { isAccessible = true }
                    .get(created) as kotlinx.coroutines.CoroutineScope
                scope.cancel()
                val scopeJob = scope.coroutineContext[kotlinx.coroutines.Job]
                kotlinx.coroutines.withTimeoutOrNull(10_000) {
                    while (scopeJob?.isActive == true) {
                        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                        kotlinx.coroutines.delay(10)
                    }
                }
            }
            dbField.set(null, previousDb)
            auditField.set(null, previousAudit)
            database.close()
        }
    }

    /** 仅阻塞调用时机，实际 append 仍走原 Repository/Room/审计事务。 */
    private class BlockingPersistence(private val delegate: OpenAIResponsesExecutionPersistence) : OpenAIResponsesExecutionPersistence by delegate {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override suspend fun appendEvent(
            localExecutionId: String, remoteResponseId: String, sequenceNumber: Long, eventType: String,
            payloadJson: String, nextMessageState: MessageProviderStateEntity, terminalEventType: String?,
            lastErrorCode: String?, lastErrorMessage: String?, completedAt: Long?, receivedAt: Long,
        ): ProviderEventAppendOutcome {
            if (localExecutionId == "chain-execution" && sequenceNumber == 1L) {
                entered.complete(Unit)
                release.await()
            }
            return delegate.appendEvent(localExecutionId, remoteResponseId, sequenceNumber, eventType, payloadJson,
                nextMessageState, terminalEventType, lastErrorCode, lastErrorMessage, completedAt, receivedAt)
        }
    }

    private class LocalProvider(endpoint: String, private val persistence: OpenAIResponsesExecutionPersistence,
        private val useProductionPayload: Boolean = false) : OpenAIProvider(
        apiEndpoint = endpoint, apiKeyProvider = SingleApiKeyProvider("loopback-fixture"), modelName = "gpt-5.6-sol",
        client = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
        providerType = ApiProviderType.OPENAI_RESPONSES, endpointProtocol = ApiProtocol.OPENAI_RESPONSES, enableToolCall = true,
    ) {
        override val useResponsesApi = true
        override val supportsResponsesStreamResumption = true
        override val responseExecutionDispatcher = Dispatchers.IO
        internal override fun createResponsesExecutionPersistence(context: Context) = persistence
        override fun createRequestBody(context: Context, chatHistory: List<PromptTurn>, modelParameters: List<ModelParameter<*>>,
            enableThinking: Boolean, stream: Boolean, availableTools: List<ToolPrompt>?, preserveThinkInHistory: Boolean): RequestBody {
            if (useProductionPayload) return super.createRequestBody(
                context, chatHistory, modelParameters, enableThinking, stream, availableTools, preserveThinkInHistory,
            )
            val input = JSONObject().put("model", modelName).put("stream", stream).put("background", true).put("store", false)
                .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", chatHistory.single().content)))
            return OpenAIResponsesPayloadAdapter.toResponsesRequest(input).toString().toRequestBody("application/json".toMediaType())
        }
    }

    private fun events(): String {
        val arguments = """{"expression":"6*7"}"""
        val tool = JSONObject().put("type", "function_call").put("id", "fc-calc").put("call_id", "call-calc")
            .put("name", "calculate").put("arguments", arguments)
        val message = JSONObject().put("type", "message").put("id", "message-chain")
            .put("content", JSONArray().put(JSONObject().put("type", "output_text").put("text", "计算结果")))
        val values = listOf(
            JSONObject().put("type", "response.created").put("response", JSONObject().put("id", "response-chain").put("status", "in_progress")),
            JSONObject().put("type", "response.output_text.delta").put("item_id", "message-chain")
                .put("output_index", 0).put("content_index", 0).put("delta", "计算结果"),
            JSONObject().put("type", "response.output_item.added").put("output_index", 1).put("item", JSONObject(tool.toString()).put("arguments", "")),
            JSONObject().put("type", "response.function_call_arguments.delta").put("output_index", 1).put("item_id", "fc-calc").put("delta", arguments),
            JSONObject().put("type", "response.completed").put("response", JSONObject().put("id", "response-chain").put("status", "completed")
                .put("output", JSONArray().put(message).put(tool)).put("usage", JSONObject().put("input_tokens", 10).put("output_tokens", 5))),
        )
        return values.mapIndexed { index, value ->
            "data: ${value.put("sequence_number", index)}\n\n"
        }.joinToString("")
    }

    /** 仅测试 JVM 的独立临时密钥；不替换 Android Keystore，不读取用户密钥。 */
    private class LocalTestCrypto : ConversationAuditCrypto {
        private val key = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        private val signing = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        override fun encrypt(plaintext: ByteArray): ConversationAuditEncryptedBytes {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
            return ConversationAuditEncryptedBytes(cipher.doFinal(plaintext), Base64.getEncoder().encodeToString(cipher.iv), "AES/GCM/NoPadding", "test-only")
        }
        override fun decrypt(ciphertext: ByteArray, nonceBase64: String, keyAlias: String): ByteArray =
            Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.getDecoder().decode(nonceBase64))); doFinal(ciphertext) }
        override fun sign(value: ByteArray): ConversationAuditSignature = ConversationAuditSignature(
            Signature.getInstance("SHA256withECDSA").run { initSign(signing.private); update(value); Base64.getEncoder().encodeToString(sign()) },
            requireSigningPublicKeyBase64(), "SHA256withECDSA")
        override fun requireSigningPublicKeyBase64(): String = Base64.getEncoder().encodeToString(signing.public.encoded)
        override fun verify(value: ByteArray, signatureBase64: String, publicKeyBase64: String, algorithm: String): Boolean =
            Signature.getInstance(algorithm).run { initVerify(signing.public); update(value); verify(Base64.getDecoder().decode(signatureBase64)) }
    }
}
