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
 * [usedConstantTimePrefixCheck] is true when prefix invariance was verified in O(1) (either
 * empty prefix or matching owner-supplied `prefixEpoch` plus O(1) boundary sanity checks).
 * [prefixChecksPerformed] reports the exact number of prefix element comparisons performed during
 * this `resolve` call for deterministic complexity verification.
 */
@Immutable
internal data class ChatRowsProjection(
    val rows: List<ChatDisplayRow>,
    val unchangedPrefixCount: Int,
    val isTailPatch: Boolean,
    val usedConstantTimePrefixCheck: Boolean = false,
    val prefixChecksPerformed: Int = 0,
)

/**
 * Marker interface for an immutable [List] snapshot of [ChatMessage] whose owner tracks structural
 * and historical-prefix mutations via a monotonically increasing [prefixEpoch].
 *
 * Contract: two snapshots with the same [size] and the same [prefixEpoch] MUST have identical
 * elements (and no in-place mutations) across indices `0 until size - 1`. Any edit, favorite
 * toggle, variant switch, insert, delete, reorder, or reload touching `0 until size - 1` MUST
 * advance [prefixEpoch].
 */
internal interface ChatHistoryPrefixEpochProvider {
    val prefixEpoch: Long
}

/**
 * Immutable O(1) tail-patching [List] view backed by an immutable prefix and a single trailing
 * [ChatMessage], carrying an owner-verified [prefixEpoch] for constant-time [ChatRowsCache.resolve].
 *
 * Unlike `list.dropLast(1) + newTail` (which allocates and copies an O(N) list on every streaming
 * flush), [TailPatchedChatHistoryList] swaps only the trailing message in O(1) time and O(1) memory
 * while preserving snapshot immutability for previously emitted lists and O(1) [equals] between
 * sibling snapshots sharing the same immutable [prefix].
 */
@Immutable
internal class TailPatchedChatHistoryList internal constructor(
    private val prefix: List<ChatMessage>,
    private val tail: ChatMessage,
    override val prefixEpoch: Long,
) : AbstractList<ChatMessage>(), RandomAccess, ChatHistoryPrefixEpochProvider {
    override val size: Int get() = prefix.size + 1

    override fun get(index: Int): ChatMessage {
        return when {
            index == prefix.size -> tail
            index in prefix.indices -> prefix[index]
            else -> throw IndexOutOfBoundsException("Index: $index, Size: $size")
        }
    }

    /**
     * Returns a new immutable snapshot replacing only the tail element in O(1) while preserving
     * [prefixEpoch] so [ChatRowsCache.resolve] skips scanning `0 until size - 1`.
     */
    fun withTail(newTail: ChatMessage): TailPatchedChatHistoryList {
        return TailPatchedChatHistoryList(
            prefix = prefix,
            tail = newTail,
            prefixEpoch = prefixEpoch,
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other is TailPatchedChatHistoryList &&
            prefix === other.prefix &&
            prefixEpoch == other.prefixEpoch
        ) {
            return tail === other.tail || tail == other.tail
        }
        return super.equals(other)
    }
}

/**
 * Sound owner-side tracker that produces immutable [List] snapshots carrying a monotonically
 * increasing [prefixEpoch] for O(1) [ChatRowsCache.resolve] during streaming tail updates.
 *
 * Invariant: [prefixEpoch] remains unchanged ONLY when replacing the trailing element
 * (`index == size - 1`) without altering `0 until size - 1`. Every structural or historical
 * mutation (`replaceAll`, `append`, `updateAt(i < lastIndex)`, `removeAt`, `truncateFrom`,
 * `clear`) advances [prefixEpoch] and freezes a fresh immutable prefix snapshot.
 */
internal class ChatHistoryPrefixTracker(initialEpoch: Long = 0L) {
    private var currentEpoch: Long = initialEpoch
    private var currentSnapshot: List<ChatMessage> = emptyList()

    val prefixEpoch: Long
        get() = currentEpoch

    val messages: List<ChatMessage>
        get() = currentSnapshot

    fun replaceAll(messages: List<ChatMessage>): List<ChatMessage> {
        currentEpoch += 1L
        currentSnapshot = wrapWithEpoch(messages, currentEpoch)
        return currentSnapshot
    }

    fun clear(): List<ChatMessage> {
        currentEpoch += 1L
        currentSnapshot = emptyList()
        return currentSnapshot
    }

    fun append(message: ChatMessage): List<ChatMessage> {
        currentEpoch += 1L
        val nextPrefix =
            if (currentSnapshot.isEmpty()) {
                emptyList()
            } else {
                ArrayList(currentSnapshot)
            }
        currentSnapshot = TailPatchedChatHistoryList(nextPrefix, message, currentEpoch)
        return currentSnapshot
    }

    fun updateTail(newTail: ChatMessage): List<ChatMessage> {
        val current = currentSnapshot
        if (current.isEmpty()) {
            return append(newTail)
        }
        val patched =
            if (current is TailPatchedChatHistoryList) {
                current.withTail(newTail)
            } else {
                val prefix =
                    if (current.size == 1) {
                        emptyList()
                    } else {
                        ArrayList(current.subList(0, current.size - 1))
                    }
                TailPatchedChatHistoryList(prefix, newTail, currentEpoch)
            }
        currentSnapshot = patched
        return patched
    }

    fun updateAt(index: Int, updated: ChatMessage): List<ChatMessage> {
        val current = currentSnapshot
        require(index in current.indices) {
            "Index $index out of bounds for size ${current.size}"
        }
        if (index == current.lastIndex) {
            return updateTail(updated)
        }
        val copy = ArrayList(current)
        copy[index] = updated
        return replaceAll(copy)
    }

    fun removeAt(index: Int): List<ChatMessage> {
        val current = currentSnapshot
        require(index in current.indices) {
            "Index $index out of bounds for size ${current.size}"
        }
        val copy = ArrayList(current)
        copy.removeAt(index)
        return replaceAll(copy)
    }

    fun truncateFrom(startIndex: Int): List<ChatMessage> {
        val current = currentSnapshot
        require(startIndex in 0..current.size) {
            "startIndex $startIndex out of bounds for size ${current.size}"
        }
        if (startIndex == 0) {
            return clear()
        }
        return replaceAll(ArrayList(current.subList(0, startIndex)))
    }

    private fun wrapWithEpoch(messages: List<ChatMessage>, epoch: Long): List<ChatMessage> {
        if (messages.isEmpty()) return emptyList()
        val prefix =
            if (messages.size == 1) {
                emptyList()
            } else {
                ArrayList(messages.subList(0, messages.size - 1))
            }
        return TailPatchedChatHistoryList(prefix, messages[messages.size - 1], epoch)
    }
}

/**
 * O(1) tail-patching row projection cache for streaming chat timelines.
 *
 * Maintains an immutable backing prefix (`0 until size - 1`) and its timestamp occurrence counts
 * so that streaming chunks appended to the trailing message only allocate a single tail
 * [ChatDisplayRow] plus a lightweight [TailPatchedRowList] view, avoiding O(N) list copies and
 * per-message metadata re-derivation on every streaming flush.
 *
 * When the caller supplies a matching non-null `prefixEpoch` (explicitly or via
 * [ChatHistoryPrefixEpochProvider]), prefix verification runs in strict O(1) using epoch equality
 * plus constant-time boundary sanity checks (`0`, `mid`, `prefixLen - 1`). When `prefixEpoch` is
 * omitted or changed, full O(N) verification is performed so historical edits, favorite toggles,
 * variant switches, and in-place mutations are always detected safely.
 */
internal class ChatRowsCache {
    /**
     * Compact snapshot of a [ChatMessage] instance. Every property on [ChatMessage] except
     * `var content` and `var contentStream` is an immutable `val`, so retaining [messageRef] plus
     * the mutable var values captures all fields accurately at a fraction of the memory footprint.
     */
    private data class RowFingerprint(
        val messageRef: ChatMessage,
        val contentRef: String,
        val contentLength: Int,
        val contentStreamRef: Any?,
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

        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other is TailPatchedRowList && prefix === other.prefix) {
                return tail == other.tail
            }
            return super.equals(other)
        }
    }

    private var cachedFingerprints: MutableList<RowFingerprint> = ArrayList()
    private var durablePrefixRows: List<ChatDisplayRow> = emptyList()
    private var durablePrefixTimestampCounts: HashMap<Long, Int> = HashMap()
    private var cachedLastRow: ChatDisplayRow? = null
    private var cachedShouldHideLastAiMessage: Boolean = false
    private var cachedPrefixEpoch: Long? = null
    private var lastProjection: ChatRowsProjection =
        ChatRowsProjection(
            rows = emptyList(),
            unchangedPrefixCount = 0,
            isTailPatch = false,
            usedConstantTimePrefixCheck = true,
            prefixChecksPerformed = 0,
        )

    fun reset() {
        cachedFingerprints.clear()
        durablePrefixRows = emptyList()
        durablePrefixTimestampCounts.clear()
        cachedLastRow = null
        cachedShouldHideLastAiMessage = false
        cachedPrefixEpoch = null
        lastProjection =
            ChatRowsProjection(
                rows = emptyList(),
                unchangedPrefixCount = 0,
                isTailPatch = false,
                usedConstantTimePrefixCheck = true,
                prefixChecksPerformed = 0,
            )
    }

    fun resolve(
        chatHistory: List<ChatMessage>,
        shouldHideLastAiMessage: Boolean,
        prefixEpoch: Long? = null,
    ): ChatRowsProjection {
        val effectivePrefixEpoch =
            prefixEpoch ?: (chatHistory as? ChatHistoryPrefixEpochProvider)?.prefixEpoch
        val nextSize = chatHistory.size
        if (nextSize == 0) {
            if (cachedFingerprints.isNotEmpty() || cachedPrefixEpoch != null) {
                reset()
            }
            return lastProjection
        }

        val prevSize = cachedFingerprints.size
        var prefixChecks = 0
        var epochContractViolated = false

        // Fast path 1: same size -> verify durable prefix (0 until nextSize - 1).
        if (prevSize == nextSize && cachedLastRow != null) {
            val prefixLen = nextSize - 1
            val usedConstantTimeCheck: Boolean
            val prefixUnchanged: Boolean

            when {
                prefixLen == 0 -> {
                    usedConstantTimeCheck = true
                    prefixUnchanged = true
                }

                effectivePrefixEpoch != null &&
                    cachedPrefixEpoch != null &&
                    cachedPrefixEpoch == effectivePrefixEpoch -> {
                    // O(1) verification: owner guarantees prefix immutability under matching
                    // prefixEpoch, reinforced by constant-time boundary sanity checks.
                    val boundaryChecks = countAndVerifyPrefixBoundaries(chatHistory, prefixLen)
                    if (boundaryChecks >= 0) {
                        prefixChecks = boundaryChecks
                        usedConstantTimeCheck = true
                        prefixUnchanged = true
                    } else {
                        // Defensive fallback: caller violated epoch contract on a boundary row.
                        // Fall through to general scan and refuse to trust this epoch value.
                        prefixChecks = -boundaryChecks
                        usedConstantTimeCheck = false
                        prefixUnchanged = false
                        epochContractViolated = true
                    }
                }

                else -> {
                    // Untracked or epoch-changed call: full O(N) prefix verification.
                    val scanChecks = countAndVerifyFullPrefix(chatHistory, prefixLen)
                    usedConstantTimeCheck = false
                    if (scanChecks >= 0) {
                        prefixChecks = scanChecks
                        prefixUnchanged = true
                    } else {
                        prefixChecks = -scanChecks
                        prefixUnchanged = false
                    }
                }
            }

            if (prefixUnchanged) {
                val tailMessage = chatHistory[prefixLen]
                val tailFingerprint = cachedFingerprints[prefixLen]
                val tailUnchanged =
                    matchesFingerprint(tailFingerprint, tailMessage) &&
                        cachedShouldHideLastAiMessage == shouldHideLastAiMessage
                if (tailUnchanged) {
                    cachedPrefixEpoch = effectivePrefixEpoch
                    val reused =
                        ChatRowsProjection(
                            rows = lastProjection.rows,
                            unchangedPrefixCount = nextSize,
                            isTailPatch = false,
                            usedConstantTimePrefixCheck = usedConstantTimeCheck,
                            prefixChecksPerformed = prefixChecks,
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
                cachedPrefixEpoch = effectivePrefixEpoch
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
                        usedConstantTimePrefixCheck = usedConstantTimeCheck,
                        prefixChecksPerformed = prefixChecks,
                    )
                lastProjection = projection
                return projection
            }
        }

        // General path (append / insert / edit / delete): find longest reusable prefix.
        val previousRows = lastProjection.rows
        val maxCommon = minOf(prevSize, nextSize)
        var commonMessagePrefix = 0
        while (commonMessagePrefix < maxCommon) {
            prefixChecks += 1
            if (!matchesFingerprint(cachedFingerprints[commonMessagePrefix], chatHistory[commonMessagePrefix])) {
                break
            }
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
        cachedPrefixEpoch = if (epochContractViolated) null else effectivePrefixEpoch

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
                usedConstantTimePrefixCheck = false,
                prefixChecksPerformed = prefixChecks,
            )
        lastProjection = projection
        return projection
    }

    /**
     * Checks at most 3 boundary indices (`0`, `prefixLen - 1`, `prefixLen / 2`) in O(1).
     * Returns positive check count on match, or negated check count on mismatch.
     */
    private fun countAndVerifyPrefixBoundaries(
        chatHistory: List<ChatMessage>,
        prefixLen: Int,
    ): Int {
        var checks = 1
        if (!matchesFingerprint(cachedFingerprints[0], chatHistory[0])) {
            return -checks
        }
        val lastPrefixIndex = prefixLen - 1
        if (lastPrefixIndex > 0) {
            checks += 1
            if (!matchesFingerprint(cachedFingerprints[lastPrefixIndex], chatHistory[lastPrefixIndex])) {
                return -checks
            }
        }
        val midIndex = prefixLen ushr 1
        if (midIndex > 0 && midIndex < lastPrefixIndex) {
            checks += 1
            if (!matchesFingerprint(cachedFingerprints[midIndex], chatHistory[midIndex])) {
                return -checks
            }
        }
        return checks
    }

    /**
     * Verifies every index in `0 until prefixLen`.
     * Returns non-negative check count on match, or negated check count on first mismatch.
     */
    private fun countAndVerifyFullPrefix(
        chatHistory: List<ChatMessage>,
        prefixLen: Int,
    ): Int {
        var checks = 0
        for (i in 0 until prefixLen) {
            checks += 1
            if (!matchesFingerprint(cachedFingerprints[i], chatHistory[i])) {
                return -checks
            }
        }
        return checks
    }

    private fun matchesFingerprint(fp: RowFingerprint, msg: ChatMessage): Boolean {
        if (fp.messageRef === msg) {
            // O(1) pointer fast path: all properties on ChatMessage except `content` and
            // `contentStream` are immutable vals, so checking those two mutable vars is exact.
            if (fp.contentStreamRef !== msg.contentStream) {
                return false
            }
            return fp.contentRef === msg.content ||
                (fp.contentLength == msg.content.length && fp.contentRef == msg.content)
        }
        val prev = fp.messageRef
        return fp.contentStreamRef === msg.contentStream &&
            prev.timestamp == msg.timestamp &&
            prev.sender == msg.sender &&
            fp.contentLength == msg.content.length &&
            prev.selectedVariantIndex == msg.selectedVariantIndex &&
            prev.variantCount == msg.variantCount &&
            prev.isFavorite == msg.isFavorite &&
            prev.roleName == msg.roleName &&
            prev.displayMode == msg.displayMode &&
            prev.outputTokens == msg.outputTokens &&
            prev.inputTokens == msg.inputTokens &&
            prev.cachedInputTokens == msg.cachedInputTokens &&
            prev.sentAt == msg.sentAt &&
            prev.outputDurationMs == msg.outputDurationMs &&
            prev.waitDurationMs == msg.waitDurationMs &&
            prev.completedAt == msg.completedAt &&
            prev.provider == msg.provider &&
            prev.modelName == msg.modelName &&
            prev.isVariantPreview == msg.isVariantPreview &&
            prev.providerRequestCount == msg.providerRequestCount &&
            prev.providerUsageRequestCount == msg.providerUsageRequestCount &&
            prev.providerCacheMetricRequestCount == msg.providerCacheMetricRequestCount &&
            prev.providerTotalInputTokens == msg.providerTotalInputTokens &&
            prev.providerUncachedInputTokens == msg.providerUncachedInputTokens &&
            prev.providerCacheReadTokens == msg.providerCacheReadTokens &&
            prev.providerCacheWriteTokens == msg.providerCacheWriteTokens &&
            prev.providerOutputTokens == msg.providerOutputTokens &&
            prev.providerReasoningTokens == msg.providerReasoningTokens &&
            prev.providerReasoningMetricRequestCount == msg.providerReasoningMetricRequestCount &&
            prev.providerCacheWriteMetricRequestCount == msg.providerCacheWriteMetricRequestCount &&
            prev.providerCacheMetricPromptTokens == msg.providerCacheMetricPromptTokens &&
            (fp.contentRef === msg.content || fp.contentRef == msg.content)
    }

    private fun fingerprintOf(msg: ChatMessage): RowFingerprint {
        return RowFingerprint(
            messageRef = msg,
            contentRef = msg.content,
            contentLength = msg.content.length,
            contentStreamRef = msg.contentStream,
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
