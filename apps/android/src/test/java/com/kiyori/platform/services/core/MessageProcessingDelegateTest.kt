package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.model.toProviderUsageAggregate
import com.ai.assistance.operit.data.model.withProviderUsageAggregate
import com.kiyori.platform.util.stream.emptyStream
import com.kiyori.runtime.api.chat.AssistantTurnFailureKind
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageProcessingDelegateTest {
    @Test
    fun bindingFailureSettlesEveryPublishedHandleBeforePropagating() = runBlocking {
        val coordinator = ChatTurnAdmissionCoordinator()
        val failure = IllegalStateException("binding failed")
        lateinit var observed: ChatTurnSubmissionReceipt
        var followUp: ChatTurnSubmissionResult? = null
        val result = runCatching {
            coordinator.tryAdmit("chat") {
                observed = checkNotNull(coordinator.activeReceipt("chat"))
                observed.terminalStateDeferred.invokeOnCompletion {
                    followUp = coordinator.tryAdmit("chat")
                }
                throw failure
            }
        }
        assertTrue(result.exceptionOrNull() === failure)
        assertTrue(observed.streamDeferred.isCompleted)
        assertTrue(observed.finalAssistantMessageDeferred.isCompleted)
        assertTrue(observed.terminalStateDeferred.isCompleted)
        assertNull(observed.streamDeferred.await())
        assertNull(observed.finalAssistantMessageDeferred.await())
        assertTrue(observed.terminalStateDeferred.await() is InputProcessingState.Error)
        val next = (followUp as ChatTurnSubmissionResult.Accepted).receipt
        assertTrue(next.turnId > observed.turnId)
        assertNull(coordinator.beginCancellation("chat", observed.turnId))
        assertTrue(coordinator.activeReceipt("chat") === next)
        assertTrue(coordinator.releaseIfMatches("chat", next.turnId, InputProcessingState.Completed))
    }

    @Test
    fun bindingExceptionAfterSynchronousCompletionCannotClearNewerReceipt() = runBlocking {
        val coordinator = ChatTurnAdmissionCoordinator()
        lateinit var first: ChatTurnSubmissionReceipt
        lateinit var next: ChatTurnSubmissionReceipt
        val result = runCatching {
            coordinator.tryAdmit("chat") { receipt ->
                first = receipt
                check(coordinator.releaseIfMatches("chat", receipt.turnId, InputProcessingState.Idle))
                next = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
                error("late failure")
            }
        }
        assertEquals("late failure", result.exceptionOrNull()?.message)
        assertEquals(InputProcessingState.Idle, first.terminalStateDeferred.await())
        assertFalse(coordinator.releaseIfMatches("chat", first.turnId, InputProcessingState.Idle))
        assertTrue(coordinator.activeReceipt("chat") === next)
        assertTrue(coordinator.releaseIfMatches("chat", next.turnId, InputProcessingState.Completed))
    }

    @Test
    fun completeInterruptedMessage_appliesTurnSnapshotAndCompletesPartialContent() {
        val message =
            ChatMessage(
                sender = "ai",
                content = "stale",
                timestamp = 10L,
                sentAt = 20L,
                contentStream = emptyStream(),
            )
        val snapshot =
            MessageProcessingDelegate.TurnCancellationSnapshot(
                inputTokens = 120,
                outputTokens = 34,
                cachedInputTokens = 56,
                sentAt = 30L,
                outputDurationMs = 4_000L,
                waitDurationMs = 500L,
            )

        val result =
            MessageProcessingDelegate.completeInterruptedMessage(
                streamingMessage = message,
                finalContent = "partial response",
                snapshot = snapshot,
                completedAt = 5_000L,
            )

        assertEquals("partial response", result.content)
        assertNull(result.contentStream)
        assertEquals(120, result.inputTokens)
        assertEquals(34, result.outputTokens)
        assertEquals(56, result.cachedInputTokens)
        assertEquals(30L, result.sentAt)
        assertEquals(4_000L, result.outputDurationMs)
        assertEquals(500L, result.waitDurationMs)
        assertEquals(5_000L, result.completedAt)
    }

    @Test
    fun completeInterruptedMessage_removesOpenToolTransactionFromReplaySurface() {
        val openToolCall =
            "<tool_exec name=\"run\" provider_call_id=\"call-1\">" +
                "<param name=\"command\">pwd</param></tool_exec>"
        val message =
            ChatMessage(
                sender = "ai",
                content = "stale",
                timestamp = 10L,
                contentStream = emptyStream(),
            )

        val result =
            MessageProcessingDelegate.completeInterruptedMessage(
                streamingMessage = message,
                finalContent = "visible prefix\n$openToolCall",
                snapshot = null,
                completedAt = 5_000L,
            )

        assertEquals("visible prefix\n", result.content)
        assertNull(result.contentStream)
        assertEquals(5_000L, result.completedAt)
    }

    @Test
    fun failedAssistantProjection_preservesReplaySafePrefixAndNeverKeepsOpenToolCall() {
        val message =
            ChatMessage(
                sender = "ai",
                contentStream = emptyStream(),
                timestamp = 10L,
            )
        val result =
            MessageProcessingDelegate.projectFailedAssistantMessage(
                streamingMessage = message,
                finalContent =
                    "received\n" +
                        "<tool_exec name=\"run\" provider_call_id=\"call-1\"><param name=\"command\">pwd</param></tool_exec>",
                snapshot = null,
                completedAt = 5_000L,
            )

        assertNotNull(result)
        assertEquals("received\n", result!!.content)
        assertNull(result.contentStream)
        assertEquals(5_000L, result.completedAt)
    }

    @Test
    fun failedAssistantProjection_doesNotCreateEmptySuccessMessage() {
        val message = ChatMessage(sender = "ai", contentStream = emptyStream(), timestamp = 10L)

        val result =
            MessageProcessingDelegate.projectFailedAssistantMessage(
                streamingMessage = message,
                finalContent = "<tool_exec name=\"run\" provider_call_id=\"call-1\"><param name=\"command\">pwd</param></tool_exec>",
                snapshot = null,
                completedAt = 5_000L,
            )

        assertNull(result)
    }

    @Test
    fun failedAssistantProjection_closesInterruptedThinkingMarkupWithoutClaimingProviderCompletion() {
        val message = ChatMessage(sender = "ai", contentStream = emptyStream(), timestamp = 10L)

        val result =
            MessageProcessingDelegate.projectFailedAssistantMessage(
                streamingMessage = message,
                finalContent = "<think>already received reasoning",
                snapshot = null,
                completedAt = 5_000L,
            )

        assertNotNull(result)
        assertEquals("<think>already received reasoning</think>", result!!.content)
        assertEquals(5_000L, result.completedAt)
    }

    @Test
    fun providerFailureIsRetainedAsFinalErrorAfterRuntimeCleanup() {
        val terminal =
            MessageProcessingDelegate.createTurnFailureTerminal(
                message = "Failed to send message: upstream failed",
                failureKind = AssistantTurnFailureKind.PROVIDER_FAILURE,
            )

        assertEquals("provider_failure", terminal.terminalOutcome)
        assertEquals(
            InputProcessingState.Error("Failed to send message: upstream failed"),
            terminal.finalInputState,
        )
        assertFalse(terminal.shouldNotifyTurnComplete)
    }

    @Test
    fun emptyOutputAndMissingTerminalHaveDistinctStableOutcomes() {
        val emptyOutput =
            MessageProcessingDelegate.createTurnFailureTerminal(
                message = "AI_STREAM_EMPTY_TERMINATION",
                failureKind = AssistantTurnFailureKind.EMPTY_OUTPUT,
            )
        val missingTerminal =
            MessageProcessingDelegate.createTurnFailureTerminal(
                message = "AI_TURN_TERMINAL_MISSING",
                failureKind = AssistantTurnFailureKind.TERMINAL_MISSING,
            )

        assertEquals("empty_output", emptyOutput.terminalOutcome)
        assertEquals("terminal_missing", missingTerminal.terminalOutcome)
        assertEquals(
            InputProcessingState.Error("AI_STREAM_EMPTY_TERMINATION"),
            emptyOutput.finalInputState,
        )
        assertEquals(
            InputProcessingState.Error("AI_TURN_TERMINAL_MISSING"),
            missingTerminal.finalInputState,
        )
        assertFalse(emptyOutput.shouldNotifyTurnComplete)
        assertFalse(missingTerminal.shouldNotifyTurnComplete)
    }

    @Test
    fun waifuSegmentsKeepOneProviderUsageOwnerForTheWholeTurn() {
        val usage =
            ProviderUsageAggregate(
                requestCount = 2,
                providerUsageRequestCount = 2,
                providerCacheMetricRequestCount = 2,
                providerCacheMetricPromptTokens = 100L,
                providerTotalInputTokens = 100L,
                providerUncachedInputTokens = 20L,
                providerCacheReadTokens = 70L,
                providerCacheWriteTokens = 10L,
                providerOutputTokens = 30L,
                providerReasoningTokens = 8L,
            )
        val sourceMessage =
            ChatMessage(
                sender = "ai",
                inputTokens = 120,
                outputTokens = 30,
                cachedInputTokens = 70,
                sentAt = 1_000L,
                outputDurationMs = 4_000L,
                waitDurationMs = 500L,
                completedAt = 6_000L,
            ).withProviderUsageAggregate(usage)
        val segments =
            listOf("第一段", "第二段", "第三段").mapIndexed { index, content ->
                ChatMessage(
                    sender = "ai",
                    content = content,
                    timestamp = 100L + index,
                ).withProviderUsageAggregate(usage)
            }

        val result =
            MessageProcessingDelegate.applyWaifuTurnMetrics(
                messages = segments,
                sourceMessage = sourceMessage,
            )

        result.forEach { message ->
            assertEquals(sourceMessage.inputTokens, message.inputTokens)
            assertEquals(sourceMessage.outputTokens, message.outputTokens)
            assertEquals(sourceMessage.cachedInputTokens, message.cachedInputTokens)
            assertEquals(sourceMessage.sentAt, message.sentAt)
            assertEquals(sourceMessage.outputDurationMs, message.outputDurationMs)
            assertEquals(sourceMessage.waitDurationMs, message.waitDurationMs)
            assertEquals(sourceMessage.completedAt, message.completedAt)
        }
        assertEquals(ProviderUsageAggregate(), result[0].toProviderUsageAggregate())
        assertEquals(ProviderUsageAggregate(), result[1].toProviderUsageAggregate())
        assertEquals(usage, result[2].toProviderUsageAggregate())
        assertEquals(
            usage,
            result.fold(ProviderUsageAggregate()) { aggregate, message ->
                aggregate + message.toProviderUsageAggregate()
            },
        )
    }

    @Test
    fun cancellationOwnsReleaseUntilPartialMessageIsSavedAndCannotCancelNextTurn() {
        val coordinator = ChatTurnAdmissionCoordinator()
        val chatId = "continuable"
        val first = (coordinator.tryAdmit(chatId) as ChatTurnSubmissionResult.Accepted).receipt
        var modelState = "idle"
        assertTrue(coordinator.publishIfRunning(first) { modelState = "running" })
        assertEquals(first, coordinator.beginCancellation(chatId, first.turnId))
        assertFalse(coordinator.publishIfRunning(first) { modelState = "stale" })
        assertNull(coordinator.beginCancellation(chatId, first.turnId))
        assertFalse(coordinator.releaseIfMatches(chatId, first.turnId, InputProcessingState.Completed) {
            error("发送 Job 不应清理取消流程仍在使用的运行态")
        })
        assertFalse(first.terminalStateDeferred.isCompleted)
        assertEquals(ChatTurnSubmissionResult.Busy(chatId, first.turnId), coordinator.tryAdmit(chatId))
        assertTrue(coordinator.releaseIfMatches(chatId, first.turnId, InputProcessingState.Idle, fromCancellation = true))
        assertTrue(first.terminalStateDeferred.isCompleted)
        assertNull(coordinator.activeReceipt(chatId))

        val next = (coordinator.tryAdmit(chatId) as ChatTurnSubmissionResult.Accepted).receipt
        assertTrue(next.turnId > first.turnId)
        assertTrue(coordinator.publishIfRunning(next) { modelState = "new" })
        assertFalse(coordinator.publishIfRunning(first) { modelState = "stale" })
        assertEquals("new", modelState)
        assertNull(coordinator.beginCancellation(chatId, first.turnId))
        assertFalse(coordinator.releaseIfMatches(chatId, first.turnId, InputProcessingState.Idle))
        assertEquals(next, coordinator.activeReceipt(chatId))
    }

    @Test
    fun regenerationAndSendContendForOneSlotUntilRuntimeCleanupFinishes() {
        val coordinator = ChatTurnAdmissionCoordinator()
        val chatId = "regenerate"
        val regeneration = coordinator.tryAdmit(chatId) as ChatTurnSubmissionResult.Accepted
        val turnId = regeneration.receipt.turnId
        val busy = ChatTurnSubmissionResult.Busy(chatId, turnId)
        assertEquals(busy, coordinator.tryAdmit(chatId) { error("不能绑定冲突的 Job") })
        assertTrue(coordinator.releaseIfMatches(chatId, turnId, InputProcessingState.Completed) {
            assertNull(coordinator.beginCancellation(chatId, turnId))
            assertEquals(busy, coordinator.tryAdmit(chatId))
            assertFalse(regeneration.receipt.terminalStateDeferred.isCompleted)
        })
        assertNull(coordinator.activeReceipt(chatId))
        assertTrue(coordinator.tryAdmit(chatId) is ChatTurnSubmissionResult.Accepted)
    }

    @Test
    fun finalWriteFailureAfterSafePrefixNeverRetriesOrAnnouncesAnEmptySuccess() = runBlocking {
        for (rowChanged in listOf(false, true)) {
            val coordinator = ChatTurnAdmissionCoordinator()
            val receipt = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
            val commit = MessageProcessingDelegate.FinalAssistantCommit(receipt)
            val prefix = ChatMessage(sender = "ai", content = "安全前缀", timestamp = 17L)
            val candidate = prefix.copy(content = "安全前缀与尾段", completedAt = 22L)
            var stored = prefix
            var attempts = 0
            val failure = IOException("final write unconfirmed")
            val terminal = commit.publish(
                coordinator, candidate,
                write = { message ->
                    attempts++
                    // 同时覆盖正文尚未写入、正文已写但后续元数据更新抛错两种结果。
                    if (rowChanged) stored = message
                    throw failure
                },
                onWriteFailure = {
                    assertTrue(it === failure)
                    InputProcessingState.Error("保存失败")
                },
                onConfirmed = { error("不能写完成审计或朗读") },
            )
            assertTrue(commit.started)
            assertEquals(1, attempts)
            assertEquals(if (rowChanged) candidate else prefix, stored)
            assertEquals(InputProcessingState.Error("保存失败"), terminal)
            assertFalse(receipt.finalAssistantMessageDeferred.isCompleted)
            MessageProcessingDelegate.finalizeTurnStatisticsBeforeRelease(
                shouldNotifyTurnComplete = terminal is InputProcessingState.Completed,
                deferTurnCompleteToAsyncJob = false,
                persistStatistics = { error("不能记作已完成回合") },
                onStatisticsError = { throw it },
                releaseRuntime = { coordinator.releaseIfMatches("chat", receipt.turnId, terminal) },
                notifyTurnComplete = { error("不能唤醒续聊") },
            )
            assertEquals(terminal, receipt.terminalStateDeferred.await())
            assertNull(receipt.finalAssistantMessageDeferred.await())
        }
    }

    @Test
    fun pendingWriteBlocksPublicationAndSecondaryFailuresKeepTheConfirmedSnapshot() = runBlocking {
        val coordinator = ChatTurnAdmissionCoordinator()
        val receipt = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
        val commit = MessageProcessingDelegate.FinalAssistantCommit(receipt)
        val candidate = ChatMessage(
            sender = "ai", content = "最终正文", timestamp = 3L, completedAt = 7L,
            outputTokens = 9, contentStream = emptyStream(),
        )
        val expected = candidate.copy(contentStream = null)
        val gate = CompletableDeferred<Unit>()
        val events = mutableListOf<String>()
        val completion = async(start = CoroutineStart.UNDISPATCHED) {
            commit.publish(
                coordinator, candidate,
                write = { message ->
                    assertEquals(expected, message)
                    events += "write"
                    gate.await()
                    message.content = "显示窗口后续编辑"
                },
                onWriteFailure = { throw it },
                onConfirmed = { snapshot ->
                    assertEquals(expected, snapshot)
                    assertTrue(receipt.finalAssistantMessageDeferred.isCompleted)
                    assertEquals(snapshot, receipt.finalAssistantMessageDeferred.await())
                    for (observer in listOf("audit", "speech")) {
                        MessageProcessingDelegate.observeFinalMessage(
                            onError = { events += requireNotNull(it.message) },
                        ) { throw IOException(observer) }
                    }
                },
            )
        }
        assertEquals(listOf("write"), events)
        assertFalse(receipt.finalAssistantMessageDeferred.isCompleted)
        assertFalse(receipt.terminalStateDeferred.isCompleted)
        assertTrue(coordinator.tryAdmit("chat") is ChatTurnSubmissionResult.Busy)
        gate.complete(Unit)
        val terminal = completion.await()
        assertEquals(InputProcessingState.Completed, terminal)
        assertTrue(coordinator.releaseIfMatches("chat", receipt.turnId, terminal))
        assertEquals(listOf("write", "audit", "speech"), events)
        assertEquals(expected, receipt.finalAssistantMessageDeferred.await())
        assertEquals(terminal, receipt.terminalStateDeferred.await())
    }

    @Test
    fun cancellationBeforeOrDuringFinalWriteRejectsLatePublication() = runBlocking {
        val lateFailure = IOException("late write")
        for ((stopFirst, failure) in listOf(true to null, false to null, false to lateFailure)) {
            val coordinator = ChatTurnAdmissionCoordinator()
            val receipt = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
            val commit = MessageProcessingDelegate.FinalAssistantCommit(receipt)
            val gate = CompletableDeferred<Unit>()
            var attempts = 0
            if (stopFirst) assertEquals(receipt, coordinator.beginCancellation("chat", receipt.turnId))
            val completion = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching {
                    commit.publish(
                        coordinator, ChatMessage(sender = "ai", content = "旧轮"),
                        write = {
                            attempts++
                            gate.await()
                            if (failure != null) throw failure
                        },
                        onWriteFailure = { error("取消不能变成写入错误") },
                        onConfirmed = { error("已被停止的写入不能发布完成") },
                    )
                }.exceptionOrNull()
            }
            if (!stopFirst) assertEquals(receipt, coordinator.beginCancellation("chat", receipt.turnId))
            assertEquals(!stopFirst, commit.started)
            assertNull(commit.claimedFor(receipt))
            assertTrue(coordinator.releaseIfMatches(
                "chat", receipt.turnId, InputProcessingState.Idle, fromCancellation = true,
            ))
            val next = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
            gate.complete(Unit)
            val stopped = completion.await()
            assertTrue(stopped is CancellationException)
            if (failure != null) assertTrue(requireNotNull(stopped).suppressed.single() === failure)
            assertEquals(if (stopFirst) 0 else 1, attempts)
            assertNull(receipt.finalAssistantMessageDeferred.await())
            assertFalse(next.finalAssistantMessageDeferred.isCompleted)
            assertFalse(next.terminalStateDeferred.isCompleted)
        }
    }

    @Test
    fun cancellationTakingOwnershipBeforeJobCancellationStopsLaterPresentation() = runBlocking {
        for (stopAt in listOf("receipt", "audit", "speech")) {
            val coordinator = ChatTurnAdmissionCoordinator()
            val receipt = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
            val commit = MessageProcessingDelegate.FinalAssistantCommit(receipt)
            val snapshot = ChatMessage(sender = "ai", content = "已保存", timestamp = 30L, completedAt = 40L)
            val events = mutableListOf<String>()
            val resume = CompletableDeferred<Unit>()
            var stopping: ChatTurnSubmissionReceipt? = null
            receipt.finalAssistantMessageDeferred.invokeOnCompletion {
                events += "receipt"
                if (stopAt == "receipt") stopping = coordinator.beginCancellation("chat", receipt.turnId)
            }
            suspend fun step(name: String) {
                events += name
                if (stopAt == name) resume.await()
            }
            val completion = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching {
                    commit.publish(
                        coordinator, snapshot,
                        write = { events += "write" },
                        onWriteFailure = { throw it },
                        onConfirmed = {
                            commit.present(
                                coordinator,
                                audit = { step("audit") },
                                speak = { step("speech") },
                                scroll = { events += "scroll" },
                                onError = { throw it },
                            )
                        },
                    )
                }.exceptionOrNull()
            }
            // 只接管槽位，故意不取消协程。单独检查 Job 会继续完成剩余步骤。
            if (stopAt != "receipt") stopping = coordinator.beginCancellation("chat", receipt.turnId)
            assertEquals(receipt, stopping)
            resume.complete(Unit)
            assertTrue(completion.await() is CancellationException)
            val order = listOf("write", "receipt", "audit", "speech", "scroll")
            assertEquals(order.take(order.indexOf(stopAt) + 1), events)
            val claimed = commit.claimedFor(receipt)
            assertEquals(snapshot, claimed)
            assertTrue(coordinator.releaseIfMatches(
                "chat", receipt.turnId, InputProcessingState.Idle, finalMessage = claimed, fromCancellation = true,
            ))
            assertEquals(snapshot, receipt.finalAssistantMessageDeferred.await())
            assertEquals(InputProcessingState.Idle, receipt.terminalStateDeferred.await())
            val next = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
            assertNull(commit.claimedFor(next))
        }
    }

    @Test
    fun cancellationFromWriteOrPresentationPropagatesWithoutAnotherWrite() = runBlocking {
        for (duringWrite in listOf(true, false)) {
            val coordinator = ChatTurnAdmissionCoordinator()
            val receipt = (coordinator.tryAdmit("chat") as ChatTurnSubmissionResult.Accepted).receipt
            val commit = MessageProcessingDelegate.FinalAssistantCommit(receipt)
            val cancellation = CancellationException("stop")
            val message = ChatMessage(sender = "ai", content = "正文")
            var attempts = 0
            val thrown = runCatching {
                commit.publish(
                    coordinator, message,
                    write = { attempts++; if (duringWrite) throw cancellation },
                    onWriteFailure = { error("取消不能变成写入错误") },
                    onConfirmed = {
                        MessageProcessingDelegate.observeFinalMessage(
                            onError = { error("取消不能变成朗读错误") },
                        ) { throw cancellation }
                    },
                )
            }.exceptionOrNull()
            assertTrue(thrown === cancellation)
            assertTrue(commit.started)
            assertEquals(1, attempts)
            assertTrue(coordinator.releaseIfMatches("chat", receipt.turnId, InputProcessingState.Idle))
            assertEquals(if (duringWrite) null else message, receipt.finalAssistantMessageDeferred.await())
        }
    }

    @Test
    fun statisticsPrecedeReceiptAndContinuationCanBeAdmittedOnNotification() = runBlocking {
        val coordinator = ChatTurnAdmissionCoordinator()
        val chatId = "usage-order"
        val receipt = (coordinator.tryAdmit(chatId) as ChatTurnSubmissionResult.Accepted).receipt
        val write = CompletableDeferred<Unit>()
        var persistedTokens = 0L
        var cleaned = false
        var notified = false
        val finalizer = async(start = CoroutineStart.UNDISPATCHED) {
            MessageProcessingDelegate.finalizeTurnStatisticsBeforeRelease(
                shouldNotifyTurnComplete = true,
                deferTurnCompleteToAsyncJob = false,
                persistStatistics = {
                    write.await()
                    persistedTokens = 12_345L
                },
                onStatisticsError = { throw it },
                releaseRuntime = {
                    coordinator.releaseIfMatches(chatId, receipt.turnId, InputProcessingState.Completed) {
                        assertEquals(12_345L, persistedTokens)
                        cleaned = true
                    }
                },
                notifyTurnComplete = {
                    assertTrue(cleaned)
                    assertTrue(receipt.terminalStateDeferred.isCompleted)
                    assertTrue(coordinator.tryAdmit(chatId) is ChatTurnSubmissionResult.Accepted)
                    notified = true
                },
            )
        }

        assertFalse(notified)
        assertFalse(cleaned)
        assertFalse(receipt.terminalStateDeferred.isCompleted)
        assertEquals(receipt, coordinator.activeReceipt(chatId))
        write.complete(Unit)
        finalizer.await()
        assertEquals(InputProcessingState.Completed, receipt.terminalStateDeferred.await())
        assertTrue(notified)
    }

    @Test
    fun deferredOrFailedTurnsReleaseWithoutAnnouncingCompletion() = runBlocking {
        for (deferred in listOf(true, false)) {
            var released = false
            MessageProcessingDelegate.finalizeTurnStatisticsBeforeRelease(
                shouldNotifyTurnComplete = deferred,
                deferTurnCompleteToAsyncJob = deferred,
                persistStatistics = { error("不能二次落账") },
                onStatisticsError = { throw it },
                releaseRuntime = {
                    released = true
                    true
                },
                notifyTurnComplete = { error("不能唤醒等待成功回合的调用方") },
            )
            assertTrue(released)
        }
    }

    @Test
    fun statisticsFailureOrCancellationStillReleasesReceipt() = runBlocking {
        val coordinator = ChatTurnAdmissionCoordinator()
        val chatId = "statistics-error"
        for (error in listOf(IllegalStateException("db error"), CancellationException("cancelled"))) {
            val receipt = (coordinator.tryAdmit(chatId) as ChatTurnSubmissionResult.Accepted).receipt
            var logged: Exception? = null
            var propagated: CancellationException? = null
            var notified = false
            try {
                MessageProcessingDelegate.finalizeTurnStatisticsBeforeRelease(
                    shouldNotifyTurnComplete = true,
                    deferTurnCompleteToAsyncJob = false,
                    persistStatistics = { throw error },
                    onStatisticsError = { logged = it },
                    releaseRuntime = {
                        coordinator.releaseIfMatches(chatId, receipt.turnId, InputProcessingState.Completed)
                    },
                    notifyTurnComplete = {
                        assertNull(coordinator.activeReceipt(chatId))
                        notified = true
                    },
                )
            } catch (cancelled: CancellationException) {
                propagated = cancelled
            }
            if (error is CancellationException) {
                assertEquals(error, propagated)
                assertNull(logged)
                assertFalse(notified)
            } else {
                assertEquals(error, logged)
                assertNull(propagated)
                assertTrue(notified)
            }
            assertTrue(receipt.terminalStateDeferred.isCompleted)
            assertNull(coordinator.activeReceipt(chatId))
        }
    }
}
