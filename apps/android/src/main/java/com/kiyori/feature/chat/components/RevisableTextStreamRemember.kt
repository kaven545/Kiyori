package com.kiyori.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.stream.MutableSharedStreamImpl
import com.kiyori.platform.util.stream.SecondaryStreamObservation
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.TextStreamEventType
import com.kiyori.platform.util.stream.TextStreamRevisionTracker
import com.kiyori.platform.util.stream.observeSecondaryStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
fun rememberRevisableTextStream(sourceStream: Stream<String>?): Stream<String>? {
    val carrier = sourceStream as? TextStreamEventCarrier ?: return sourceStream

    val initialStream = remember(sourceStream) { MutableSharedStreamImpl<String>(replay = Int.MAX_VALUE) }
    var displayStream by remember(sourceStream) { mutableStateOf<MutableSharedStreamImpl<String>>(initialStream) }

    // 仅在切换消息或流被父级正式解除绑定时释放重放缓存；不能在 sourceStream 刚结束时立即把
    // displayStream 置空，否则 StreamMarkdownChunks 会被提前销毁，落回旧的 1 秒快照并触发整屏空白闪烁。
    DisposableEffect(sourceStream) {
        onDispose {
            initialStream.close()
            initialStream.resetReplayCache()
            displayStream.close()
            displayStream.resetReplayCache()
        }
    }

    LaunchedEffect(sourceStream) {
        val tracker = TextStreamRevisionTracker()
        val stateMutex = Mutex()
        var currentDisplayStream = initialStream
        var observedChunks = 0
        var observedVisibleChars = 0

        withContext(Dispatchers.Default) {
            observeSecondaryStream(
                observation = {
                    SecondaryStreamObservation(
                        observerName = "revisable_text_ui",
                        phase = "secondary_ui_revision",
                        terminalOutcome = "main_stream_failure",
                        chunks = observedChunks,
                        visibleChars = observedVisibleChars,
                    )
                },
                onFailure = { secondaryFailure ->
                    AppLogger.w(
                        "RevisableTextStream",
                        secondaryFailure.format(),
                    )
                }
            ) {
                coroutineScope {
                    val eventJob = launch {
                        carrier.eventChannel.collect { event ->
                            when (event.eventType) {
                                TextStreamEventType.SAVEPOINT -> {
                                    stateMutex.withLock {
                                        tracker.savepoint(event.id, event.contentLength)
                                    }
                                }

                                TextStreamEventType.ROLLBACK -> {
                                    val replacement =
                                        stateMutex.withLock {
                                            val snapshot = tracker.rollback(
                                                event.id,
                                                event.contentLength,
                                                event.discardedLength,
                                            )?.toString() ?: return@withLock null
                                            val previous = currentDisplayStream
                                            val nextStream = MutableSharedStreamImpl<String>(replay = Int.MAX_VALUE)
                                            if (snapshot.isNotEmpty()) nextStream.emit(snapshot)
                                            currentDisplayStream = nextStream
                                            previous.close()
                                            previous.resetReplayCache()
                                            nextStream
                                        }
                                    if (replacement != null) {
                                        withContext(Dispatchers.Main.immediate) {
                                            displayStream = replacement
                                        }
                                    }
                                }
                            }
                        }
                    }

                    try {
                        sourceStream.collect { chunk ->
                            observedChunks += 1
                            observedVisibleChars += chunk.length
                            stateMutex.withLock {
                                val visible = tracker.appendVisibleDelta(chunk)
                                if (visible.isNotEmpty()) currentDisplayStream.emit(visible)
                            }
                        }
                    } finally {
                        eventJob.cancelAndJoin()
                        // 正常关闭当前展示流，让下游 StreamMarkdownChunks 自然排空尾帧并标记完成，
                        // 等待 ChatMessage.contentStream 变为 null 后无缝切换到静态内容。
                        currentDisplayStream.close()
                    }
                }
            }
        }
    }

    return displayStream
}
