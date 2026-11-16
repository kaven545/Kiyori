package com.kiyori.feature.chat.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.stream.MutableSharedStream
import com.kiyori.platform.util.stream.SecondaryStreamObservation
import com.kiyori.platform.util.stream.Stream
import com.kiyori.platform.util.stream.TextStreamEventCarrier
import com.kiyori.platform.util.stream.TextStreamEventType
import com.kiyori.platform.util.stream.TextStreamRevisionTracker
import com.kiyori.platform.util.stream.observeSecondaryStream
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Composable
fun rememberRevisableTextStream(sourceStream: Stream<String>?): Stream<String>? {
    val carrier = sourceStream as? TextStreamEventCarrier ?: return sourceStream

    var displayStream by remember(sourceStream) {
        mutableStateOf<Stream<String>?>(MutableSharedStream(replay = Int.MAX_VALUE))
    }

    LaunchedEffect(sourceStream) {
        val tracker = TextStreamRevisionTracker()
        val stateMutex = Mutex()
        var currentDisplayStream = MutableSharedStream<String>(replay = Int.MAX_VALUE)
        displayStream = currentDisplayStream
        var observedChunks = 0
        var observedVisibleChars = 0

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
                                stateMutex.withLock {
                                    val snapshot = tracker.rollback(event.id, event.contentLength, event.discardedLength)
                                        ?.toString() ?: return@withLock
                                    val previous = currentDisplayStream
                                    val replacement = MutableSharedStream<String>(replay = Int.MAX_VALUE)
                                    if (snapshot.isNotEmpty()) replacement.emit(snapshot)
                                    currentDisplayStream = replacement
                                    displayStream = replacement
                                    previous.resetReplayCache()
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
                            tracker.append(chunk)
                            currentDisplayStream.emit(chunk)
                        }
                    }
                } finally {
                    eventJob.cancelAndJoin()
                    currentDisplayStream.resetReplayCache()
                    displayStream = null
                }
            }
        }
    }

    return displayStream
}
