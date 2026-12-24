package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.kiyori.capability.engines.AdmittedRun
import com.kiyori.capability.engines.BindingId
import com.kiyori.capability.engines.CapabilityEvidence
import com.kiyori.capability.engines.CapabilitySnapshot
import com.kiyori.capability.engines.CloseReason
import com.kiyori.capability.engines.EngineAdapter
import com.kiyori.capability.engines.EngineDescriptor
import com.kiyori.capability.engines.EngineEvent
import com.kiyori.capability.engines.EngineEventSink
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.EngineItemKind
import com.kiyori.capability.engines.EngineRunPhase
import com.kiyori.capability.engines.EngineSession
import com.kiyori.capability.engines.EngineTerminalStatus
import com.kiyori.capability.engines.EntryOrigin
import com.kiyori.capability.engines.EvidenceSource
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.InterruptAckState
import com.kiyori.capability.engines.InterruptReceipt
import com.kiyori.capability.engines.PendingRequestRef
import com.kiyori.capability.engines.ProbeInput
import com.kiyori.capability.engines.ReconcileResult
import com.kiyori.capability.engines.ReconcileStatus
import com.kiyori.capability.engines.ResumeRef
import com.kiyori.capability.engines.RunId
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeInstallState
import com.kiyori.capability.engines.SecurityLevel
import com.kiyori.capability.engines.SelectionStamp
import com.kiyori.capability.engines.TurnPlan
import com.kiyori.capability.engines.UserDecision
import com.kiyori.feature.chat.viewmodel.PendingMessageQueueStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalEngineTurnRunnerTest {
    @Test fun nativeImageIsNormalizedBeforeTimelineAndMessagePublication() = runBlocking {
        val source = EngineEvent.ItemUpsert(RunId("r"), "img", EngineItemKind.IMAGE_GENERATION,
            "COMPLETED", "image", toolName = "codex_image_gen", imageBase64 = "data")
        val imported = resolveImageResult(source, "chat") { chat, data ->
            assertEquals("chat", chat)
            assertEquals("data", data)
            "/gallery/image.png"
        }
        assertEquals("COMPLETED", imported.state)
        assertEquals("/gallery/image.png", imported.imagePath)
        assertNull(imported.imageBase64)
        val failed = resolveImageResult(source, "chat") { _, _ -> null }
        assertEquals("FAILED", failed.state)
        assertNull(failed.imagePath)
        assertNull(failed.imageBase64)
        val viewed = resolveImageResult(source.copy(toolName = "codex_image_view"), "chat") { _, _ -> error("no write") }
        assertNull(viewed.imagePath)
        assertEquals("COMPLETED", viewed.state)
    }

    private class FakeDshAdapter : EngineAdapter {
        override val descriptor = EngineDescriptor(
            id = EngineId("fake-dsh"),
            runtimeId = RuntimeId("test:fake-dsh"),
            builtIn = false,
            productionVisible = false,
            supportsUninstall = false,
            defaultMaxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
        )

        override suspend fun inspect(input: ProbeInput): CapabilitySnapshot {
            val yes = CapabilityEvidence(true, EvidenceSource.STATIC_DECLARATION, 1L)
            val no = CapabilityEvidence(false, EvidenceSource.STATIC_DECLARATION, 1L)
            return CapabilitySnapshot(
                engineId = descriptor.id,
                runtimeId = descriptor.runtimeId,
                runtimeState = RuntimeInstallState.READY,
                cliVersion = "0.3.0-rc.4",
                protocolDigest = "fake-acp",
                maxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
                capabilityRevision = "fake:1",
                textInput = yes, streaming = yes, functionTools = no, webSearch = no,
                structuredOutput = no, attachments = no, interrupt = yes, resume = no,
                workspaceRead = no, patchProposal = no, commandExecution = no, approvals = yes, usageReporting = no,
            )
        }

        override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession = object : EngineSession {
            override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
                sink.onEvent(EngineEvent.Started(run.runId, "thr_fake", "trn_fake", 1L))
                sink.onEvent(EngineEvent.ItemUpsert(run.runId, "itm_1", EngineItemKind.AGENT_MESSAGE, "IN_PROGRESS", "Answering"))
                sink.onEvent(EngineEvent.TextDelta(run.runId, "itm_1", "Hello "))
                sink.onEvent(EngineEvent.TextDelta(run.runId, "itm_1", "from fake-dsh"))
                sink.onEvent(EngineEvent.ItemUpsert(run.runId, "itm_1", EngineItemKind.AGENT_MESSAGE, "COMPLETED", "Done", "Hello from fake-dsh"))
                sink.onEvent(EngineEvent.Terminal(run.runId, EngineTerminalStatus.COMPLETED))
            }

            override suspend fun interrupt(run: RunId) = InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
            override suspend fun decide(request: PendingRequestRef, decision: UserDecision) = Unit
            override suspend fun reconcile(run: RunId) = ReconcileResult(run, ReconcileStatus.COMPLETED_RECONCILED)
            override suspend fun close(reason: CloseReason) = Unit
        }
    }

    @Test
    fun `executes fake-dsh turn through shared receipt and completes final assistant message`() = runBlocking {
        val adapter = FakeDshAdapter()
        val runner = ExternalEngineTurnRunner(
            adapterResolver = { if (it == adapter.id) adapter else null },
            bindingRepository = null,
            runRepository = null,
        )
        val receipt = ChatTurnSubmissionReceipt(submissionId = "sub_1", chatId = "chat_1", turnId = 1L)
        val plan = TurnPlan(
            chatId = "chat_1",
            bindingId = BindingId("bind_1"),
            revision = 1L,
            engine = adapter.id,
            runtime = adapter.descriptor.runtimeId,
            funding = FundingRef.ExistingConfig("cfg_1", "1", "Test"),
            modelId = "deepseek-chat",
            effortId = null,
            capabilityRevision = "fake:1",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = EntryOrigin.FOREGROUND_COMPOSER,
        )
        val port = recordingPort()
        runner.execute(receipt, plan, "Ping", port)

        assertEquals(InputProcessingState.Completed, receipt.terminalStateDeferred.await())
        assertEquals("Hello from fake-dsh", receipt.finalAssistantMessageDeferred.await()?.content)
        assertEquals(EngineRunPhase.COMPLETED, runner.activityByChat.value["chat_1"]?.phase)
    }

    private fun recordingPort(): TurnPublicationPort {
        val messages = mutableListOf<ChatMessage>()
        val port = object : TurnPublicationPort {
            override suspend fun persistUserMessage(chatId: String, text: String): ChatMessage =
                ChatMessage(sender = "user", content = text, timestamp = 10L).also { messages += it }

            override suspend fun allocateAssistantMessage(chatId: String, providerLabel: String, modelLabel: String): ChatMessage =
                ChatMessage(sender = "ai", content = "", timestamp = 11L, provider = providerLabel, modelName = modelLabel)

            override suspend fun updateAssistantMessage(chatId: String, message: ChatMessage) {
                messages.removeAll { it.timestamp == message.timestamp }
                messages += message
            }

            override fun updateInputProcessingState(chatId: String, state: InputProcessingState) = Unit

            override fun publishFinalReceipt(
                receipt: ChatTurnSubmissionReceipt,
                finalState: InputProcessingState,
                finalAssistantMessage: ChatMessage?,
            ) {
                receipt.completeTerminal(finalState, finalAssistantMessage)
            }
        }

        return port
    }

    @Test fun antigravityLaunchFailurePreservesOnlyKnownCodesAndDoesNotReplay() = runBlocking {
        val plan = TurnPlan("chat", BindingId("binding"), 1, EngineId.ANTIGRAVITY,
            RuntimeId.ACP_ANTIGRAVITY, FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY,
                com.kiyori.capability.accounts.ConnectionId("sample"), 3L, "Antigravity"),
            "claude-sonnet-5-5", null, "rev", null, 1, EntryOrigin.FOREGROUND_COMPOSER)
        for ((cause, code) in listOf(
            "PROCESS_LAUNCH_FAILED" to "PROCESS_LAUNCH_FAILED",
            "ANTIGRAVITY_PIPE_FAILED" to "ANTIGRAVITY_PIPE_FAILED",
            "IDENTITY_EPOCH_MISMATCH" to "IDENTITY_EPOCH_MISMATCH",
            "private content /data/user/0" to "ANTIGRAVITY_OPEN_FAILED",
        )) {
            var attempts = 0
            val adapter = object : EngineAdapter by FakeDshAdapter() {
                override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession {
                    attempts++
                    error(cause)
                }
            }
            val runner = ExternalEngineTurnRunner({ adapter }, null, null)
            val receipt = ChatTurnSubmissionReceipt("sub", "chat", 1L)
            runner.execute(receipt, plan, "hi", recordingPort())
            assertEquals(1, attempts)
            assertEquals(InputProcessingState.Error(code), receipt.terminalStateDeferred.await())
            assertEquals(EngineRunPhase.FAILED, runner.activityByChat.value["chat"]?.phase)
            assertEquals(code, runner.activityByChat.value["chat"]?.errorCode)
            assertNull(receipt.finalAssistantMessageDeferred.await())
        }
    }

    @Test fun queuedCancellationDoesNotOpenCompanionOrInterruptActiveTurn() = runBlocking {
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        val opened = mutableListOf<String>()
        val fake = FakeDshAdapter()
        val adapter = object : EngineAdapter by fake {
            override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession {
                opened += plan.chatId
                val session = fake.open(plan, resume)
                return object : EngineSession by session {
                    override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
                        hold.await()
                        session.start(run, sink)
                    }
                }
            }
        }
        val runner = ExternalEngineTurnRunner({ adapter }, null, null)
        fun submit(id: String) = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            val plan = TurnPlan(chatId = id, bindingId = BindingId("bind_$id"), revision = 1L,
                engine = EngineId.CODEX, runtime = RuntimeId.COMPANION_CODEX,
                funding = FundingRef.ExistingConfig("cfg", "1", "Test"), modelId = "local",
                effortId = null, capabilityRevision = "1", workspaceGrantId = null, policyRevision = 1L,
                origin = EntryOrigin.FOREGROUND_COMPOSER)
            runner.execute(ChatTurnSubmissionReceipt("sub_$id", id, 1L), plan, "Ping", recordingPort())
        }
        val jobs = listOf(submit("a"), submit("b"), submit("c"))
        assertEquals(true, runner.activityByChat.value["b"]?.queued)
        assertEquals(false, runner.interrupt("b", expectedRun = RunId("old")))
        assertEquals(true, runner.interrupt("b", expectedTurnId = 1L))
        hold.complete(Unit)
        jobs.forEach { it.join() }
        assertEquals(listOf("a", "c"), opened)
        assertEquals(EngineRunPhase.INTERRUPTED, runner.activityByChat.value["b"]?.phase)
        assertEquals(EngineRunPhase.COMPLETED, runner.activityByChat.value["c"]?.phase)
    }

    @Test
    fun `blocks automatic queue dequeue for Codex items until user confirms manually`() {
        val queue = PendingMessageQueueStore()
        val stamp = SelectionStamp(
            bindingId = BindingId("b_codex"),
            revision = 1L,
            engineId = EngineId.CODEX,
            fundingKind = "chatgpt_plan",
            modelId = "gpt-5.2-codex",
        )
        val item = queue.enqueue("chat_codex", "Apply fix", isQueueBlocked = true, selectionStamp = stamp)
        assertTrue(item.requiresManualConfirm)
        queue.syncAutoDequeueEligibility("chat_codex", isQueueBlocked = false)
        assertNull(queue.claimHeadForAutoDequeue("chat_codex", isQueueBlocked = false))
    }

    @Test
    fun `preserves item order, blocks late IN_PROGRESS regression, and exposes saved file cue after write completes`() = runBlocking {
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        val fake = FakeDshAdapter()
        val adapter = object : EngineAdapter by fake {
            override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession = object : EngineSession {
                override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
                    sink.onEvent(EngineEvent.Started(run.runId, "thr_1", "trn_1", 1L))
                    sink.onEvent(EngineEvent.ItemUpsert(run.runId, "call_1", EngineItemKind.DYNAMIC_TOOL, "IN_PROGRESS", "kiyori_fs_write", toolName = "kiyori_fs_write"))
                    sink.onEvent(
                        EngineEvent.ItemUpsert(
                            runId = run.runId,
                            itemId = "call_1",
                            kind = EngineItemKind.DYNAMIC_TOOL,
                            state = "COMPLETED",
                            safeSummary = "kiyori_fs_write",
                            toolName = "kiyori_fs_write",
                            detailOutput = """{"written":true,"path":"evidence.json","sizeBytes":17898}""",
                        ),
                    )
                    // Late IN_PROGRESS notification for call_1 must NEVER revert COMPLETED!
                    sink.onEvent(EngineEvent.ItemUpsert(run.runId, "call_1", EngineItemKind.DYNAMIC_TOOL, "IN_PROGRESS", "kiyori_fs_write", toolName = "kiyori_fs_write"))
                    sink.onEvent(EngineEvent.ItemUpsert(run.runId, "call_2", EngineItemKind.DYNAMIC_TOOL, "COMPLETED", "kiyori_fs_list", toolName = "kiyori_fs_list"))
                    hold.await()
                    sink.onEvent(EngineEvent.Terminal(run.runId, EngineTerminalStatus.COMPLETED))
                }

                override suspend fun interrupt(run: RunId) = InterruptReceipt(run, InterruptAckState.FAILED, "TIMEOUT")
                override suspend fun decide(request: PendingRequestRef, decision: UserDecision) = Unit
                override suspend fun reconcile(run: RunId) = ReconcileResult(run, ReconcileStatus.STILL_RUNNING)
                override suspend fun close(reason: CloseReason) = Unit
            }
        }
        val runner = ExternalEngineTurnRunner({ adapter }, null, null)
        val plan = TurnPlan(
            chatId = "chat_silent",
            bindingId = BindingId("bind_s"),
            revision = 1L,
            engine = EngineId("fake-dsh"),
            runtime = RuntimeId("test:fake-dsh"),
            funding = FundingRef.ExistingConfig("cfg", "1", "Test"),
            modelId = "m1",
            effortId = null,
            capabilityRevision = "1",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = EntryOrigin.FOREGROUND_COMPOSER,
        )
        val job = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            runner.execute(ChatTurnSubmissionReceipt("sub_s", "chat_silent", 1L), plan, "Run suite", recordingPort())
        }
        val snap = requireNotNull(runner.activityByChat.value["chat_silent"])
        assertEquals(listOf("call_1", "call_2"), snap.items.map { it.itemId })
        assertEquals("COMPLETED", snap.items.first().state)
        assertTrue(snap.items.all { it.isTerminalState })
        assertEquals("evidence.json", snap.lastSavedFileName)
        assertEquals(17898L, snap.lastSavedFileBytes)

        // Failed interrupt transitions stopping cleanly to VERIFY_REQUIRED instead of staying stuck stopping=true.
        assertEquals(false, runner.interrupt("chat_silent"))
        val afterFailedStop = requireNotNull(runner.activityByChat.value["chat_silent"])
        assertEquals(false, afterFailedStop.stopping)
        assertEquals("VERIFY_REQUIRED", afterFailedStop.stoppingOutcome)

        hold.complete(Unit)
        job.join()
    }

    @Test
    fun `flushes buffered streaming text in finally when turn is cancelled mid-stream`() = runBlocking {
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        val fake = FakeDshAdapter()
        val adapter = object : EngineAdapter by fake {
            override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession = object : EngineSession {
                override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
                    sink.onEvent(EngineEvent.Started(run.runId, "thr_c", "trn_c", 1L))
                    sink.onEvent(EngineEvent.ItemUpsert(run.runId, "msg_1", EngineItemKind.AGENT_MESSAGE, "IN_PROGRESS", "Answering"))
                    // First delta triggers initial checkpoint; second delta arrives within the 500ms/8KiB throttle window.
                    sink.onEvent(EngineEvent.TextDelta(run.runId, "msg_1", "| 次数 | 结果 |\n"))
                    sink.onEvent(EngineEvent.TextDelta(run.runId, "msg_1", "| --- | --- |\n| 1 | PASS |\n"))
                    started.complete(Unit)
                    hold.await()
                }

                override suspend fun interrupt(run: RunId) = InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
                override suspend fun decide(request: PendingRequestRef, decision: UserDecision) = Unit
                override suspend fun reconcile(run: RunId) = ReconcileResult(run, ReconcileStatus.STILL_RUNNING)
                override suspend fun close(reason: CloseReason) = Unit
            }
        }
        var lastPersistedContent = ""
        val port = object : TurnPublicationPort by recordingPort() {
            override suspend fun updateAssistantMessage(chatId: String, message: ChatMessage) {
                lastPersistedContent = message.content
            }
        }
        val receipt = ChatTurnSubmissionReceipt("sub_cf", "chat_cancel_flush", 1L)
        val runner = ExternalEngineTurnRunner(
            adapterResolver = { adapter },
            bindingRepository = null,
            runRepository = null,
            clockMillis = { 1_000L },
        )
        val plan = TurnPlan(
            chatId = "chat_cancel_flush",
            bindingId = BindingId("bind_cf"),
            revision = 1L,
            engine = EngineId("fake-dsh"),
            runtime = RuntimeId("test:fake-dsh"),
            funding = FundingRef.ExistingConfig("cfg", "1", "Test"),
            modelId = "m1",
            effortId = null,
            capabilityRevision = "1",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = EntryOrigin.FOREGROUND_COMPOSER,
        )
        val job = launch {
            runner.execute(receipt, plan, "Table", port)
        }
        kotlinx.coroutines.withTimeout(5_000L) { started.await() }
        assertTrue(!lastPersistedContent.contains("| 1 | PASS |"))
        // Cancel mid-stream without advancing clock past CHECKPOINT_INTERVAL_MS (500ms).
        job.cancel()
        job.join()

        assertTrue(
            "Expected buffered tail delta to be flushed on cancel, got: $lastPersistedContent",
            lastPersistedContent.contains("| 1 | PASS |"),
        )
        assertEquals(lastPersistedContent, receipt.finalAssistantMessageDeferred.await()?.content)
    }

    @Test
    fun deduplicatesRepeatedTerminalToolAuditsAndPopulatesMessageMetricsAndEngineId() = runBlocking {
        var now = 10_000L
        val audited = mutableListOf<Triple<EngineId, String, String>>()
        val settledEngines = mutableListOf<Pair<EngineId, EngineTerminalStatus?>>()
        val adapter = object : EngineAdapter {
            override val descriptor = EngineDescriptor(
                id = EngineId.ANTIGRAVITY,
                runtimeId = RuntimeId.ACP_ANTIGRAVITY,
                builtIn = false,
                productionVisible = true,
                supportsUninstall = true,
                defaultMaxSecurityLevel = SecurityLevel.L1_TEXT_ONLY,
            )

            override suspend fun inspect(input: ProbeInput): CapabilitySnapshot = error("unused")

            override suspend fun open(plan: TurnPlan, resume: ResumeRef?): EngineSession = object : EngineSession {
                override suspend fun start(run: AdmittedRun, sink: EngineEventSink) {
                    sink.onEvent(EngineEvent.Started(run.runId, "thr_m", "", 1L))
                    now = 10_400L
                    // Simulate duplicate terminal FAILED item events for the same tool call id
                    val failedItem = EngineEvent.ItemUpsert(
                        runId = run.runId,
                        itemId = "call_dup_1",
                        kind = EngineItemKind.DYNAMIC_TOOL,
                        state = "FAILED",
                        safeSummary = "kiyori_fs_edit",
                        toolName = "kiyori_fs_edit",
                        detailOutput = "AMBIGUOUS_MATCH",
                    )
                    sink.onEvent(failedItem)
                    sink.onEvent(failedItem)
                    sink.onEvent(EngineEvent.TextDelta(run.runId, "msg_m", "Done"))
                    now = 11_200L
                    sink.onEvent(
                        EngineEvent.UsageObserved(
                            run.runId,
                            com.kiyori.capability.engines.EngineUsageReport(
                                lastInputTokens = 1200L,
                                lastOutputTokens = 300L,
                                lastCachedInputTokens = 800L,
                                lastReasoningOutputTokens = 50L,
                                lastTokens = 1500L,
                                isTurnUsage = true,
                            ),
                        ),
                    )
                    sink.onEvent(EngineEvent.Terminal(run.runId, EngineTerminalStatus.COMPLETED))
                }

                override suspend fun interrupt(run: RunId) = InterruptReceipt(run, InterruptAckState.ACCEPTED_WAITING_TERMINAL)
                override suspend fun decide(request: PendingRequestRef, decision: UserDecision) = Unit
                override suspend fun reconcile(run: RunId) = ReconcileResult(run, ReconcileStatus.COMPLETED_RECONCILED)
                override suspend fun close(reason: CloseReason) = Unit
            }
        }
        var lastMessage: ChatMessage? = null
        val port = object : TurnPublicationPort by recordingPort() {
            override suspend fun updateAssistantMessage(chatId: String, message: ChatMessage) {
                lastMessage = message
            }
        }
        val runner = ExternalEngineTurnRunner(
            adapterResolver = { adapter },
            bindingRepository = null,
            runRepository = null,
            clockMillis = { now },
            onEngineAuditEvent = { engine, _, category, summary, _, _ ->
                audited += Triple(engine, category, summary)
            },
            onTurnSettled = { _, engine, status ->
                settledEngines += engine to status
            },
        )
        val plan = TurnPlan(
            chatId = "chat_metrics",
            bindingId = BindingId("bind_m"),
            revision = 1L,
            engine = EngineId.ANTIGRAVITY,
            runtime = RuntimeId.ACP_ANTIGRAVITY,
            funding = FundingRef.HostAccount(RuntimeId.ACP_ANTIGRAVITY, com.kiyori.capability.accounts.ConnectionId("ag1"), 1L, "AG"),
            modelId = "gemini-helium",
            effortId = null,
            capabilityRevision = "1",
            workspaceGrantId = null,
            policyRevision = 1L,
            origin = EntryOrigin.FOREGROUND_COMPOSER,
        )
        runner.execute(ChatTurnSubmissionReceipt("sub_m", "chat_metrics", 1L), plan, "Test", port)

        val toolAudits = audited.filter { it.second == "TOOL" }
        assertEquals(1, toolAudits.size)
        assertEquals(EngineId.ANTIGRAVITY, toolAudits.single().first)
        assertEquals("kiyori_fs_edit", toolAudits.single().third)
        assertTrue(audited.all { it.first == EngineId.ANTIGRAVITY })
        assertEquals(listOf(EngineId.ANTIGRAVITY to EngineTerminalStatus.COMPLETED), settledEngines)

        val msg = requireNotNull(lastMessage)
        assertEquals(10_000L, msg.sentAt)
        assertEquals(400L, msg.waitDurationMs)
        assertEquals(800L, msg.outputDurationMs)
        assertEquals(11_200L, msg.completedAt)
        assertEquals(1200, msg.inputTokens)
        assertEquals(300, msg.outputTokens)
        assertEquals(800, msg.cachedInputTokens)
        assertEquals(1, msg.providerUsageRequestCount)
        assertEquals(400L, msg.providerUncachedInputTokens)
        assertEquals(50L, msg.providerReasoningTokens)
    }
}
