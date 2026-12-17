package com.kiyori.platform.util

object TtsSegmenter {
    const val MAX_SEGMENT_LENGTH = 50
    const val END_CHARS = "!?;:。！？；：\n"
    private const val SOFT_CLAUSE_CHARS = ",，、"
    private const val FIRST_SENTENCE_MIN_LENGTH = 8
    private const val SUBSEQUENT_MIN_MERGE_LENGTH = 24
    private const val SUBSEQUENT_MAX_LENGTH = 96

    fun findFirstEndCharIndex(text: CharSequence): Int {
        for (index in 0 until text.length) {
            if (isSegmentEndingChar(text, index)) return index
        }
        return -1
    }

    fun nextSegmentEnd(buffer: CharSequence): Int {
        val endIndex = findFirstEndCharIndex(buffer)
        if (endIndex >= 0) {
            var boundary = endIndex + 1
            while (boundary < buffer.length && isTrailingEndingChar(buffer, boundary)) {
                boundary++
            }
            return boundary
        }
        if (buffer.length >= MAX_SEGMENT_LENGTH) return buffer.length
        return -1
    }

    /**
     * 自适应流式分句：
     * - 首句极速切分（压低 TTFA）：达到 8 字且遇到强/弱标点即切出送合成，最快出首音。
     * - 后续句智能合并（消除碎片停顿）：只在强句末标点切分，短于 24 字的短句自动与后句合并，
     *   目标块长 24..96 字，大幅减少请求次数与句间停顿。
     */
    fun nextAdaptiveSegmentEnd(buffer: CharSequence, isFirstSentence: Boolean): Int {
        if (isFirstSentence) {
            for (index in 0 until buffer.length) {
                val strong = isSegmentEndingChar(buffer, index)
                val soft = index + 1 >= FIRST_SENTENCE_MIN_LENGTH && SOFT_CLAUSE_CHARS.indexOf(buffer[index]) >= 0
                if (strong || soft) {
                    var boundary = index + 1
                    while (boundary < buffer.length && isTrailingEndingChar(buffer, boundary)) {
                        boundary++
                    }
                    if (boundary >= FIRST_SENTENCE_MIN_LENGTH || strong) {
                        return boundary
                    }
                }
            }
            if (buffer.length >= MAX_SEGMENT_LENGTH) return buffer.length
            return -1
        }

        // 后续句：在达到最小合并长度后寻找强句末标点，避免把零碎短句拆成高频请求。
        var lastStrongBoundary = -1
        var lastSoftBoundary = -1
        for (index in 0 until buffer.length) {
            if (isSegmentEndingChar(buffer, index)) {
                var boundary = index + 1
                while (boundary < buffer.length && isTrailingEndingChar(buffer, boundary)) {
                    boundary++
                }
                lastStrongBoundary = boundary
                if (boundary >= SUBSEQUENT_MIN_MERGE_LENGTH) {
                    return boundary
                }
            } else if (SOFT_CLAUSE_CHARS.indexOf(buffer[index]) >= 0) {
                lastSoftBoundary = index + 1
            }
        }
        if (buffer.length >= SUBSEQUENT_MAX_LENGTH) {
            if (lastStrongBoundary >= FIRST_SENTENCE_MIN_LENGTH) return lastStrongBoundary
            if (lastSoftBoundary >= SUBSEQUENT_MIN_MERGE_LENGTH) return lastSoftBoundary
            return buffer.length
        }
        return -1
    }

    fun split(text: String): List<String> {
        val buffer = StringBuilder(text)
        val segments = mutableListOf<String>()

        while (buffer.isNotEmpty()) {
            val endIndex = nextSegmentEnd(buffer)
            if (endIndex < 0) break

            val segment = buffer.substring(0, endIndex).trim()
            if (segment.isNotEmpty()) segments += segment
            buffer.delete(0, endIndex)
        }

        val remaining = buffer.toString().trim()
        if (remaining.isNotEmpty()) segments += remaining
        return segments
    }

    /** 整段文本的自适应分句：首句快出、后续合并，兼顾低首音延迟与连贯韵律。 */
    fun splitAdaptive(text: String): List<String> {
        val buffer = StringBuilder(text)
        val segments = mutableListOf<String>()
        var isFirst = true

        while (buffer.isNotEmpty()) {
            val endIndex = nextAdaptiveSegmentEnd(buffer, isFirstSentence = isFirst)
            if (endIndex < 0) break

            val segment = buffer.substring(0, endIndex).trim()
            if (segment.isNotEmpty()) {
                segments += segment
                isFirst = false
            }
            buffer.delete(0, endIndex)
        }

        val remaining = buffer.toString().trim()
        if (remaining.isNotEmpty()) segments += remaining
        return segments
    }

    private fun isSegmentEndingChar(text: CharSequence, index: Int): Boolean {
        val current = text[index]
        if (END_CHARS.indexOf(current) >= 0) {
            return true
        }

        if (current != '.') {
            return false
        }

        val next = text.getOrNull(index + 1)
        return next == null || (!next.isDigit() && next != '.')
    }

    private fun isTrailingEndingChar(text: CharSequence, index: Int): Boolean {
        val current = text[index]
        if (END_CHARS.indexOf(current) >= 0) {
            return true
        }

        if (current != '.') {
            return false
        }

        val previous = text.getOrNull(index - 1)
        return previous == '.'
    }

    private fun CharSequence.getOrNull(index: Int): Char? {
        if (index < 0 || index >= length) {
            return null
        }
        return this[index]
    }
}
