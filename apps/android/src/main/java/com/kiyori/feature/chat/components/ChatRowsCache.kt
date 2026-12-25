package com.kiyori.feature.chat.components

import androidx.compose.runtime.Immutable
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.model.ChatMessageDisplayMode

/**
 * Immutable cached display projection of a single row in [ChatArea].
 *
 * Inspired by dsh-Go's `chat_rows_cache.dart`: historical rows retain exact object identity across
 * streaming tail updates so Compose skips historical `MessageItem` subtrees in O(1).
 */
@Immutable
internal data class ChatDisplayRow(
    val index: Int,
    val stableKey: MessageRenderKey,
    val message: ChatMessage,
    val isStreamingTail: Boolean,
    val isLastAiMessage: Boolean,
    val isHidden: Boolean,
    val isActionable: Boolean,
    val isHiddenUserPlaceholder: Boolean,
    val hasReadableText: Boolean,
    val timestampOccurrence: Int,
)

/**
 * Immutable snapshot returned by [ChatRowsCache.resolve].
 *
 * [unchangedPrefixCount] reports how many leading [ChatDisplayRow] instances were reused verbatim
 * from the previous projection. [isTailPatch] is true when the durable prefix (`0 until size - 1`)
 * was reused via an O(1) tail-patch without copying historical rows or recomputing their metadata.
 */
@Immutable
internal data class ChatRowsProjection(
    val rows: List<ChatDisplayRow>,
    val unchangedPrefixCount: Int,
    val isTailPatch: Boolean,
)

/**
 * O(1) tail-patching row projection cache for streaming chat timelines.
 *
 * Maintains an immutable backing prefix (`0 until size - 1`) and its timestamp occurrence counts
 * so that streaming chunks appended to the trailing message only allocate a single tail
 * [ChatDisplayRow] plus a lightweight [TailPatchedRowList] view, avoiding O(N) list copies and
 * per-message metadata re-derivation on every streaming flush.
 */
internal class ChatRowsCache {
    private data class RowFingerprint(
        val messageRef: ChatMessage,
        val timestamp: Long,
        val sender: String,
        val contentRef: String,
        val contentLength: Int,
        val contentStreamRef: Any?,
        val selectedVariantIndex: Int,
        val variantCount: Int,
        val isFavorite: Boolean,
        val roleName: String,
        val displayMode: ChatMessageDisplayMode,
        val outputTokens: Int,
        val inputTokens: Int,
        val outputDurationMs: Long,
        val waitDurationMs: Long,
        val completedAt: Long,
        val provider: String,
        val modelName: String,
    )

    /**
     * Immutable O(1) list view combining an unchanged historical prefix with a freshly patched
     * trailing [ChatDisplayRow]. Because [prefix] is never mutated once assigned, every returned
     * [ChatRowsProjection] remains snapshot-safe and immutable.
     */
    private class TailPatchedRowList(
        private val prefix: List<ChatDisplayRow>,
        private val tail: ChatDisplayRow,
    ) : AbstractList<ChatDisplayRow>(), RandomAccess {
        override val size: Int get() = prefix.size + 1

        override fun get(index: Int): ChatDisplayRow {
            return when {
                index == prefix.size -> tail
                index in prefix.indices -> prefix[index]
                else -> throw IndexOutOfBoundsException("Index: $index, Size: $size")
            }
        }
    }

    private var cachedFingerprints: MutableList<RowFingerprint> = ArrayList()
    private var durablePrefixRows: List<ChatDisplayRow> = emptyList()
    private var durablePrefixTimestampCounts: HashMap<Long, Int> = HashMap()
    private var cachedLastRow: ChatDisplayRow? = null
    private var cachedShouldHideLastAiMessage: Boolean = false
    private var lastProjection: ChatRowsProjection =
        ChatRowsProjection(
            rows = emptyList(),
            unchangedPrefixCount = 0,
            isTailPatch = false,
        )

    fun reset() {
        cachedFingerprints.clear()
        durablePrefixRows = emptyList()
        durablePrefixTimestampCounts.clear()
        cachedLastRow = null
        cachedShouldHideLastAiMessage = false
        lastProjection =
            ChatRowsProjection(
                rows = emptyList(),
                unchangedPrefixCount = 0,
                isTailPatch = false,
            )
    }

    fun resolve(
        chatHistory: List<ChatMessage>,
        shouldHideLastAiMessage: Boolean,
    ): ChatRowsProjection {
        val nextSize = chatHistory.size
        if (nextSize == 0) {
            if (cachedFingerprints.isNotEmpty()) {
                reset()
            }
            return lastProjection
        }

        val prevSize = cachedFingerprints.size

        // Fast path 1: same size -> check if durable prefix (0 until nextSize - 1) is unchanged.
        if (prevSize == nextSize && cachedLastRow != null) {
            val prefixLen = nextSize - 1
            if (prefixMatches(chatHistory, prefixLen)) {
                val tailMessage = chatHistory[prefixLen]
                val tailFingerprint = cachedFingerprints[prefixLen]
                val tailUnchanged =
                    matchesFingerprint(tailFingerprint, tailMessage) &&
                        cachedShouldHideLastAiMessage == shouldHideLastAiMessage
                if (tailUnchanged) {
                    val reused =
                        ChatRowsProjection(
                            rows = lastProjection.rows,
                            unchangedPrefixCount = nextSize,
                            isTailPatch = false,
                        )
                    lastProjection = reused
                    return reused
                }

                // O(1) tail-patch: reuse durablePrefixRows and durablePrefixTimestampCounts.
                val tailOccurrence = durablePrefixTimestampCounts[tailMessage.timestamp] ?: 0
                val newTailRow =
                    buildDisplayRow(
                        index = prefixLen,
                        message = tailMessage,
                        totalSize = nextSize,
                        timestampOccurrence = tailOccurrence,
                        shouldHideLastAiMessage = shouldHideLastAiMessage,
                    )
                cachedFingerprints[prefixLen] = fingerprintOf(tailMessage)
                cachedLastRow = newTailRow
                cachedShouldHideLastAiMessage = shouldHideLastAiMessage
                val patchedRows: List<ChatDisplayRow> =
                    if (prefixLen == 0) {
                        listOf(newTailRow)
                    } else {
                        TailPatchedRowList(durablePrefixRows, newTailRow)
                    }
                val projection =
                    ChatRowsProjection(
                        rows = patchedRows,
                        unchangedPrefixCount = prefixLen,
                        isTailPatch = true,
                    )
                lastProjection = projection
                return projection
            }
        }

        // General path (append / insert / edit / delete): find longest reusable prefix.
        val previousRows = lastProjection.rows
        val maxCommon = minOf(prevSize, nextSize)
        var commonMessagePrefix = 0
        while (commonMessagePrefix < maxCommon &&
            matchesFingerprint(cachedFingerprints[commonMessagePrefix], chatHistory[commonMessagePrefix])
        ) {
            commonMessagePrefix += 1
        }

        // The previous last element may have carried tail-specific flags (isLastAiMessage,
        // isStreamingTail, isHidden) that change when another message is appended after it.
        var reusableRowPrefix = commonMessagePrefix
        if (reusableRowPrefix > 0 && reusableRowPrefix == prevSize && nextSize > prevSize) {
            val prevLast = previousRows[prevSize - 1]
            if (prevLast.isLastAiMessage || prevLast.isStreamingTail || prevLast.isHidden) {
                reusableRowPrefix -= 1
            }
        }
        // If list shrank so the new last element was previously non-last, rebuild the new tail row
        // so its tail flags (isLastAiMessage, isStreamingTail, isHidden) stay accurate.
        if (reusableRowPrefix == nextSize && nextSize < prevSize) {
            reusableRowPrefix -= 1
        }
        if (reusableRowPrefix == nextSize && cachedShouldHideLastAiMessage != shouldHideLastAiMessage) {
            reusableRowPrefix -= 1
        }

        val prefixTargetSize = nextSize - 1
        val nextPrefixRows = ArrayList<ChatDisplayRow>(prefixTargetSize)
        val nextPrefixTimestampCounts = HashMap<Long, Int>((prefixTargetSize * 4) / 3 + 2)
        val nextFingerprints = ArrayList<RowFingerprint>(nextSize)

        for (i in 0 until prefixTargetSize) {
            val msg = chatHistory[i]
            val occurrence = nextPrefixTimestampCounts[msg.timestamp] ?: 0
            nextPrefixTimestampCounts[msg.timestamp] = occurrence + 1
            if (i < reusableRowPrefix) {
                nextPrefixRows.add(previousRows[i])
                nextFingerprints.add(cachedFingerprints[i])
            } else {
                nextPrefixRows.add(
                    buildDisplayRow(
                        index = i,
                        message = msg,
                        totalSize = nextSize,
                        timestampOccurrence = occurrence,
                        shouldHideLastAiMessage = shouldHideLastAiMessage,
                    ),
                )
                nextFingerprints.add(fingerprintOf(msg))
            }
        }

        val tailIndex = prefixTargetSize
        val tailMessage = chatHistory[tailIndex]
        val tailOccurrence = nextPrefixTimestampCounts[tailMessage.timestamp] ?: 0
        val tailRow =
            if (tailIndex < reusableRowPrefix) {
                previousRows[tailIndex]
            } else {
                buildDisplayRow(
                    index = tailIndex,
                    message = tailMessage,
                    totalSize = nextSize,
                    timestampOccurrence = tailOccurrence,
                    shouldHideLastAiMessage = shouldHideLastAiMessage,
                )
            }
        nextFingerprints.add(
            if (tailIndex < reusableRowPrefix) cachedFingerprints[tailIndex] else fingerprintOf(tailMessage),
        )

        durablePrefixRows = nextPrefixRows
        durablePrefixTimestampCounts = nextPrefixTimestampCounts
        cachedFingerprints = nextFingerprints
        cachedLastRow = tailRow
        cachedShouldHideLastAiMessage = shouldHideLastAiMessage

        val resultRows: List<ChatDisplayRow> =
            if (nextPrefixRows.isEmpty()) {
                listOf(tailRow)
            } else {
                TailPatchedRowList(nextPrefixRows, tailRow)
            }
        val projection =
            ChatRowsProjection(
                rows = resultRows,
                unchangedPrefixCount = reusableRowPrefix,
                isTailPatch = false,
            )
        lastProjection = projection
        return projection
    }

    private fun prefixMatches(chatHistory: List<ChatMessage>, prefixLen: Int): Boolean {
        for (i in 0 until prefixLen) {
            if (!matchesFingerprint(cachedFingerprints[i], chatHistory[i])) {
                return false
            }
        }
        return true
    }

    private fun matchesFingerprint(fp: RowFingerprint, msg: ChatMessage): Boolean {
        // O(1) pointer fast path for historical messages whose instance and mutable vars did not change.
        if (fp.messageRef === msg && fp.contentRef === msg.content && fp.contentStreamRef === msg.contentStream) {
            return true
        }
        return fp.timestamp == msg.timestamp &&
            fp.sender == msg.sender &&
            fp.contentLength == msg.content.length &&
            fp.contentStreamRef === msg.contentStream &&
            fp.selectedVariantIndex == msg.selectedVariantIndex &&
            fp.variantCount == msg.variantCount &&
            fp.isFavorite == msg.isFavorite &&
            fp.roleName == msg.roleName &&
            fp.displayMode == msg.displayMode &&
            fp.outputTokens == msg.outputTokens &&
            fp.inputTokens == msg.inputTokens &&
            fp.outputDurationMs == msg.outputDurationMs &&
            fp.waitDurationMs == msg.waitDurationMs &&
            fp.completedAt == msg.completedAt &&
            fp.provider == msg.provider &&
            fp.modelName == msg.modelName &&
            (fp.contentRef === msg.content || fp.contentRef == msg.content)
    }

    private fun fingerprintOf(msg: ChatMessage): RowFingerprint {
        return RowFingerprint(
            messageRef = msg,
            timestamp = msg.timestamp,
            sender = msg.sender,
            contentRef = msg.content,
            contentLength = msg.content.length,
            contentStreamRef = msg.contentStream,
            selectedVariantIndex = msg.selectedVariantIndex,
            variantCount = msg.variantCount,
            isFavorite = msg.isFavorite,
            roleName = msg.roleName,
            displayMode = msg.displayMode,
            outputTokens = msg.outputTokens,
            inputTokens = msg.inputTokens,
            outputDurationMs = msg.outputDurationMs,
            waitDurationMs = msg.waitDurationMs,
            completedAt = msg.completedAt,
            provider = msg.provider,
            modelName = msg.modelName,
        )
    }

    private fun buildDisplayRow(
        index: Int,
        message: ChatMessage,
        totalSize: Int,
        timestampOccurrence: Int,
        shouldHideLastAiMessage: Boolean,
    ): ChatDisplayRow {
        val isLastIndex = index == totalSize - 1
        val isLastAiMessage = isLastIndex && message.sender == "ai"
        val isStreamingTail = isLastIndex && message.contentStream != null
        val isHidden = shouldHideLastAiMessage && isLastAiMessage
        val isActionable = message.sender == "user" || message.sender == "ai"
        val isHiddenUser =
            message.sender == "user" &&
                message.displayMode == ChatMessageDisplayMode.HIDDEN_PLACEHOLDER
        return ChatDisplayRow(
            index = index,
            stableKey = MessageRenderKey(message.timestamp, timestampOccurrence),
            message = message,
            isStreamingTail = isStreamingTail,
            isLastAiMessage = isLastAiMessage,
            isHidden = isHidden,
            isActionable = isActionable,
            isHiddenUserPlaceholder = isHiddenUser,
            hasReadableText = message.content.isNotBlank(),
            timestampOccurrence = timestampOccurrence,
        )
    }
}
