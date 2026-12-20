package com.kiyori.platform.services.core

import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.InputProcessingState
import com.ai.assistance.operit.data.model.ProviderUsageAggregate
import com.ai.assistance.operit.data.model.toProviderUsageAggregate
import com.ai.assistance.operit.data.model.withProviderUsageAggregate
import com.kiyori.platform.util.stream.emptyStream
import com.kiyori.runtime.api.chat.AssistantTurnFailureKind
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
