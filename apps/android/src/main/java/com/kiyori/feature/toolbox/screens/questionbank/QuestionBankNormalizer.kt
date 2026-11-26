package com.kiyori.feature.toolbox.screens.questionbank

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * 题目标准化、指纹生成、病例共享题干推断与跨平台 CJK 双字分词器。
 *
 * 与 medical-web-server/normalize.py 保持算法级一致：
 * - 支持 A–J 最多 10 个选项与多种医学/通用题型别名；
 * - 标为 A1/A2 但实际含多个答案选项时自动提升 canonicalType 为多选题，保留 rawType；
 * - 识别显式 `共用题干: ... 问题: ...` 与相邻 A3/A4 共享前缀（>= 40 字符）；
 * - FTS4 双字/词元分词保证在所有 Android 版本与 JVM SQLite 上 100% 稳定极速检索。
 */
object QuestionBankNormalizer {

    private val WHITESPACE_RE = Regex("\\s+")
    private val OPTION_PREFIX_RE = Regex("^\\s*([A-J])\\s*[.．、。:]\\s*", RegexOption.IGNORE_CASE)
    private val SOURCE_CODE_RE = Regex(
        "^\\s*((?:19|20)\\d{2}(?:(?:[A-Z][A-Z0-9]*|\\d+)(?:-[A-Z0-9]+)*))(?:-(?:临床|基础))?(?=$|\\s|[\\u3400-\\u4dbf\\u4e00-\\u9fff(（])\\s*",
        RegexOption.IGNORE_CASE,
    )
    private val LEADING_NUMBER_TYPE_RE = Regex("^\\s*\\d+\\s*[.．、)]\\s*\\[([^\\]]+)]\\s*")
    private val EXPLICIT_GROUP_RE = Regex(
        "^\\s*共用题干\\s*[：:]\\s*(.+?)\\s*问题\\s*[：:]\\s*(.+)$",
        RegexOption.IGNORE_CASE,
    )
    private val ASCII_TOKEN_RE = Regex("[A-Za-z0-9_α-ωΑ-Ω\\-]+")
    private const val GROUP_BOUNDARIES = "。！？；;，,"
    private const val MIN_INFERRED_GROUP_PREFIX = 40

    private val TYPE_ALIASES = mapOf(
        "a1型题" to "单选题",
        "a2型题" to "单选题",
        "a3型题" to "单选题",
        "a4型题" to "单选题",
        "a3/a4型题" to "单选题",
        "b型题" to "单选题",
        "b1型题" to "单选题",
        "c型题" to "单选题",
        "x型题" to "多选题",
        "单选" to "单选题",
        "单选题" to "单选题",
        "单项选择题" to "单选题",
        "多选" to "多选题",
        "多选题" to "多选题",
        "多项选择题" to "多选题",
        "判断" to "判断题",
        "判断题" to "判断题",
        "是非题" to "判断题",
        "填空" to "填空题",
        "填空题" to "填空题",
        "简答" to "简答题",
        "简答题" to "简答题",
        "问答题" to "简答题",
        "名词解释" to "名词解释",
        "论述" to "论述题",
        "论述题" to "论述题",
        "案例分析" to "单选题",
        "病例分析" to "简答题",
        "知识点" to "知识点",
    )

    fun displayText(value: Any?): String {
        if (value == null) return ""
        val normalized = QuestionBankOrdering.nfkc(value.toString()).replace('\u00A0', ' ')
        return WHITESPACE_RE.replace(normalized, " ").trim()
    }

    fun keyText(value: Any?): String = displayText(value).lowercase().replace(" ", "")

    fun cleanOption(value: Any?, expectedLabel: String? = null): String {
        var text = displayText(value)
        val match = OPTION_PREFIX_RE.find(text)
        if (match != null && (expectedLabel == null || match.groupValues[1].equals(expectedLabel, ignoreCase = true))) {
            text = text.substring(match.range.last + 1).trim()
        }
        return text
    }

    data class ExtractedStem(val sourceCode: String, val rawType: String, val stem: String)

    fun extractSourceCode(stem: String): ExtractedStem {
        var text = displayText(stem)
        var rawType = ""
        val numberType = LEADING_NUMBER_TYPE_RE.find(text)
        if (numberType != null) {
            rawType = displayText(numberType.groupValues[1])
            text = text.substring(numberType.range.last + 1).trim()
        }
        var sourceCode = ""
        val sourceMatch = SOURCE_CODE_RE.find(text)
        if (sourceMatch != null) {
            sourceCode = sourceMatch.groupValues[1].uppercase()
            text = text.substring(sourceMatch.range.last + 1).trim()
        }
        return ExtractedStem(sourceCode, rawType, text)
    }

    fun canonicalQuestionType(rawType: String, answer: String, options: List<String>): String {
        val normalized = keyText(rawType)
        val compactAnswer = displayText(answer).uppercase().filter { it in 'A'..'J' }
        val alias = TYPE_ALIASES[normalized]
        if (alias != null) {
            if (alias == "单选题" && options.isNotEmpty() && compactAnswer.toSet().size > 1) {
                return "多选题"
            }
            return alias
        }
        if (options.isNotEmpty()) {
            return if (compactAnswer.toSet().size > 1) "多选题" else "单选题"
        }
        return if (normalized.isNotEmpty()) displayText(rawType) else "未知题型"
    }

    fun normalizeAnswer(answer: String, canonicalType: String): String {
        val text = displayText(answer)
        if (canonicalType == "单选题" || canonicalType == "多选题") {
            val labels = text.uppercase().filter { it in 'A'..'J' }.toList().distinct()
            return if (canonicalType == "多选题") {
                labels.sorted().joinToString("")
            } else {
                labels.firstOrNull()?.toString().orEmpty()
            }
        }
        if (canonicalType == "判断题") {
            return when (keyText(text)) {
                "对", "正确", "是", "t", "true", "√", "a", "yes", "1" -> "正确"
                "错", "错误", "否", "f", "false", "×", "b", "no", "0" -> "错误"
                else -> keyText(text)
            }
        }
        return keyText(text)
    }

    fun normalizeQuestion(raw: RawQuestionInput): NormalizedQuestionData {
        val extracted = extractSourceCode(raw.stem)
        val sourceCode = displayText(raw.sourceCode).ifEmpty { extracted.sourceCode }
        val rawType = displayText(raw.rawType).ifEmpty { extracted.rawType }
        val options = raw.options.mapIndexedNotNull { index, value ->
            val cleaned = cleanOption(value, ('A'.code + index).toChar().toString())
            cleaned.takeIf { it.isNotEmpty() }
        }.take(10)
        val canonicalType = canonicalQuestionType(rawType, raw.answer, options)
        val normalizedStem = keyText(extracted.stem)
        val normalizedOptions = options.map(::keyText)
        val imageIds = raw.imageIds.map(::displayText).filter { it.isNotEmpty() }

        val fpJson = JSONObject().apply {
            if (imageIds.isNotEmpty()) put("image_ids", JSONArray(imageIds))
            put("options", JSONArray(normalizedOptions))
            put("stem", normalizedStem)
            put("type", canonicalType)
        }
        val fingerprint = digest("fp", fpJson.toString(), 32)
        val questionId = fingerprint.replaceFirst("fp_", "q_")
        val answer = displayText(raw.answer)
        val normalizedAnswer = normalizeAnswer(answer, canonicalType)
        val point = displayText(raw.point)
        val explanation = displayText(raw.explanation)
        val qualityScore =
            (if (normalizedAnswer.isNotEmpty()) 100_000 else 0) +
                minOf(explanation.length, 50_000) +
                minOf(point.length, 25_000) +
                options.size * 100

        val displayStem = displayText(raw.stem)
        val versionJson = JSONObject().apply {
            put("answer", answer)
            put("explanation", explanation)
            if (imageIds.isNotEmpty()) put("image_ids", JSONArray(imageIds))
            put("options", JSONArray(options))
            put("point", point)
            put("question_id", questionId)
            put("raw_type", rawType)
            put("source_code", sourceCode)
            put("stem", displayStem)
        }
        val versionId = digest("qv", versionJson.toString(), 32)

        return NormalizedQuestionData(
            questionId = questionId,
            fingerprint = fingerprint,
            versionId = versionId,
            canonicalType = canonicalType,
            rawType = rawType,
            sourceCode = sourceCode,
            stem = extracted.stem,
            displayStem = displayStem,
            normalizedStem = normalizedStem,
            options = options,
            normalizedOptions = normalizedOptions,
            answer = answer,
            normalizedAnswer = normalizedAnswer,
            point = point,
            explanation = explanation,
            qualityScore = qualityScore,
            imageIds = imageIds,
        )
    }

    fun inferQuestionGroups(questions: List<NormalizedQuestionData>): List<QuestionGroupMembership?> {
        val memberships = MutableList<QuestionGroupMembership?>(questions.size) { null }
        val explicitPositions = mutableMapOf<String, Int>()

        for (index in questions.indices) {
            val q = questions[index]
            val typeKey = keyText(q.rawType)
            val match = EXPLICIT_GROUP_RE.find(q.stem) ?: continue
            if (typeKey !in setOf("a3/a4型题", "a3型题", "a4型题", "案例分析", "") && !q.stem.startsWith("共用题干")) {
                continue
            }
            val sharedStem = displayText(match.groupValues[1])
            val subStem = displayText(match.groupValues[2])
            val normalizedShared = keyText(sharedStem)
            if (normalizedShared.isEmpty() || keyText(subStem).isEmpty()) continue
            val groupId = digest("grp", normalizedShared, 32)
            val pos = (explicitPositions[groupId] ?: 0) + 1
            explicitPositions[groupId] = pos
            memberships[index] = QuestionGroupMembership(
                groupId = groupId,
                questionId = q.questionId,
                sharedStem = sharedStem,
                normalizedSharedStem = normalizedShared,
                subStem = subStem,
                normalizedSubStem = keyText(subStem),
                position = pos,
            )
        }

        var runStart: Int? = null
        for (index in 0 until questions.size - 1) {
            val left = questions[index]
            val right = questions[index + 1]
            val shared = if (
                memberships[index] == null &&
                memberships[index + 1] == null &&
                keyText(left.rawType) == "a3/a4型题" &&
                keyText(right.rawType) == "a3/a4型题"
            ) {
                sharedPrefix(listOf(left.stem, right.stem))
            } else ""
            if (shared.isNotEmpty()) {
                if (runStart == null) runStart = index
                continue
            }
            if (runStart != null) {
                assignInferredGroup(questions, memberships, runStart, index)
                runStart = null
            }
        }
        if (runStart != null) {
            assignInferredGroup(questions, memberships, runStart, questions.lastIndex)
        }
        return memberships
    }

    private fun assignInferredGroup(
        questions: List<NormalizedQuestionData>,
        memberships: MutableList<QuestionGroupMembership?>,
        start: Int,
        end: Int,
    ) {
        val sharedStem = sharedPrefix(questions.subList(start, end + 1).map { it.stem })
        val normalizedShared = keyText(sharedStem)
        if (normalizedShared.length < MIN_INFERRED_GROUP_PREFIX) return
        val groupId = digest("grp", normalizedShared, 32)
        val subStems = (start..end).map { idx ->
            displayText(questions[idx].stem.drop(sharedStem.length)).trimStart(' ', '：', ':', '，', ',', '。')
        }
        if (subStems.any { it.isEmpty() }) return
        (start..end).forEachIndexed { offset, idx ->
            val q = questions[idx]
            val sub = subStems[offset]
            memberships[idx] = QuestionGroupMembership(
                groupId = groupId,
                questionId = q.questionId,
                sharedStem = sharedStem,
                normalizedSharedStem = normalizedShared,
                subStem = sub,
                normalizedSubStem = keyText(sub),
                position = offset + 1,
            )
        }
    }

    private fun sharedPrefix(stems: List<String>): String {
        if (stems.size < 2) return ""
        var prefix = displayText(stems.first())
        for (idx in 1 until stems.size) {
            val candidate = displayText(stems[idx])
            var common = 0
            val maxLen = minOf(prefix.length, candidate.length)
            while (common < maxLen && prefix[common] == candidate[common]) {
                common++
            }
            prefix = prefix.substring(0, common)
            if (keyText(prefix).length < MIN_INFERRED_GROUP_PREFIX) return ""
        }
        val boundary = GROUP_BOUNDARIES.maxOfOrNull { ch -> prefix.lastIndexOf(ch) } ?: -1
        if (boundary < 0) return ""
        val shared = displayText(prefix.substring(0, boundary + 1))
        return if (keyText(shared).length >= MIN_INFERRED_GROUP_PREFIX) shared else ""
    }

    /**
     * 生成适用于 SQLite FTS4 (unicode61) 的中英文混合检索词元：
     * - 中文连续片段拆为 bigram（2字滑窗）+ 单字（仅当片段为 1 字），支持任意中文子串精确召回；
     * - 拉丁/数字/希腊字母医学术语（如 306、IL-6、A3、2026A1）完整保留为独立词元。
     */
    fun tokenizeForFts(text: String?): String {
        val cleaned = displayText(text)
        if (cleaned.isEmpty()) return ""
        val n = cleaned.length
        // 直接写入 StringBuilder，避免数万题建索引时产生海量 bigram 子串与 ArrayList GC 抖动
        val sb = StringBuilder(n * 3)
        fun appendSep() {
            if (sb.isNotEmpty()) sb.append(' ')
        }
        var i = 0
        while (i < n) {
            val ch = cleaned[i]
            if (isCjk(ch)) {
                val start = i
                while (i < n && isCjk(cleaned[i])) i++
                val runLen = i - start
                if (runLen == 1) {
                    appendSep()
                    sb.append(cleaned[start])
                } else {
                    for (j in start until i - 1) {
                        appendSep()
                        sb.append(cleaned[j])
                        sb.append(cleaned[j + 1])
                    }
                }
            } else if (ch.isLetterOrDigit()) {
                val start = i
                while (i < n && (cleaned[i].isLetterOrDigit() || cleaned[i] == '-' || cleaned[i] == '_')) {
                    if (isCjk(cleaned[i])) break
                    i++
                }
                var wStart = start
                var wEnd = i
                while (wStart < wEnd && (cleaned[wStart] == '-' || cleaned[wStart] == '_')) wStart++
                while (wEnd > wStart && (cleaned[wEnd - 1] == '-' || cleaned[wEnd - 1] == '_')) wEnd--
                if (wStart < wEnd) {
                    appendSep()
                    var hasDash = false
                    for (k in wStart until wEnd) {
                        val c = cleaned[k]
                        if (c == '-') hasDash = true
                        sb.append(c.lowercaseChar())
                    }
                    if (hasDash) {
                        var segStart = wStart
                        for (k in wStart..wEnd) {
                            if (k == wEnd || cleaned[k] == '-') {
                                if (k > segStart) {
                                    appendSep()
                                    for (m in segStart until k) sb.append(cleaned[m].lowercaseChar())
                                }
                                segStart = k + 1
                            }
                        }
                    }
                }
            } else {
                i++
            }
        }
        return sb.toString()
    }

    /** 将用户输入查询拆分为 FTS4 MATCH 表达式；返回 null 表示过短/无有效词元，应走 LIKE 精确回退。 */
    fun buildFtsQueryTokens(query: String): List<String> {
        val cleaned = displayText(query).lowercase()
        if (cleaned.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        var i = 0
        val n = cleaned.length
        while (i < n) {
            val ch = cleaned[i]
            if (isCjk(ch)) {
                val start = i
                while (i < n && isCjk(cleaned[i])) i++
                val runLen = i - start
                if (runLen == 1) {
                    result += cleaned.substring(start, i)
                } else {
                    for (j in start until i - 1) {
                        result += cleaned.substring(j, j + 2)
                    }
                }
            } else if (ch.isLetterOrDigit()) {
                val start = i
                while (i < n && (cleaned[i].isLetterOrDigit() || cleaned[i] == '-' || cleaned[i] == '_')) {
                    if (isCjk(cleaned[i])) break
                    i++
                }
                val word = cleaned.substring(start, i).trim('-', '_')
                if (word.isNotEmpty()) result += word
            } else {
                i++
            }
        }
        return result.take(24)
    }

    /** 提取高亮词片段（用于搜索结果中珊瑚红/强调色命中高亮）。 */
    fun extractHighlightTerms(query: String): List<String> {
        val cleaned = displayText(query)
        if (cleaned.isEmpty()) return emptyList()
        val rawParts = cleaned.split(Regex("[\\s,，、；;]+")).filter { it.isNotBlank() }
        val terms = LinkedHashSet<String>()
        rawParts.forEach { part ->
            terms += part
            ASCII_TOKEN_RE.findAll(part).forEach { m ->
                if (m.value.length >= 2) terms += m.value
            }
        }
        return terms.sortedByDescending { it.length }.take(12)
    }

    fun digest(prefix: String, content: String, length: Int = 24): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8))
        val hex = buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
        return "${prefix}_${hex.take(length)}"
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append(HEX_CHARS[v ushr 4])
                append(HEX_CHARS[v and 0x0F])
            }
        }
    }

    private fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return code in 0x3400..0x4DBF || code in 0x4E00..0x9FFF || code in 0xF900..0xFAFF
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
