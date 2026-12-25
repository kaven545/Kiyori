package com.kiyori.data.model

import androidx.compose.runtime.Immutable
import com.ai.assistance.operit.data.model.ChatMessage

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
 * [ChatMessage], carrying an owner-verified [prefixEpoch] for constant-time `ChatRowsCache.resolve`.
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
     * [prefixEpoch] so downstream row caches skip scanning `0 until size - 1`.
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
 * increasing [prefixEpoch] for O(1) `ChatRowsCache.resolve` during streaming tail updates.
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
