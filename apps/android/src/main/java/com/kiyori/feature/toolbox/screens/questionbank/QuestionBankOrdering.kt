package com.kiyori.feature.toolbox.screens.questionbank

import java.text.Normalizer

/**
 * 固定学习顺序与路径投影规则。
 *
 * 完整兼容 medical-web-server 的医学考试排序规则（考研 306/699、执业医师、主治、三基、
 * 中文篇章/括号序号、真题年份新到旧、医学题型标准顺序），同时对非医学通用题库按自然数字顺序稳定排序。
 */
object QuestionBankOrdering {

    val LIBRARY_ROOTS = listOf(
        "考研",
        "职业资格考试",
        "中级职称（主治医生）",
        "三基考试",
    )

    private val LIBRARY_PREFIXES = mapOf(
        "专硕考研" to "考研/专硕考研（306临床医学综合能力）",
        "学硕考研" to "考研/学硕考研（699联考西医综合）",
        "执业医师" to "职业资格考试/执业医师",
        "主治医师考试" to "中级职称（主治医生）/其他主治",
        "三基考试" to "三基考试/三基考试",
    )

    private val ROOT_ORDER = listOf(
        "考研",
        "职业资格考试",
        "中级职称（主治医生）",
        "三基考试",
    )

    private val MODULE_ORDER = listOf(
        "专硕考研（306临床医学综合能力）",
        "学硕考研（699联考西医综合）",
        "执业医师",
        "其他主治",
        "三基考试",
        "考点顺序",
        "历年真题",
        "年份刷题",
        "系统刷题",
        "学科刷题",
        "单科模考",
        "考点乱序",
        "考点狂背",
        "基本理论",
        "基本知识",
        "基本技术",
        "超声波医学主治 [346]",
        "基础知识",
        "相关专业知识",
        "专业知识",
        "专业实践能力",
    )

    private val SUBJECT_ORDER = listOf(
        "生理学",
        "病理学",
        "内科学",
        "外科学",
        "生物化学",
        "人文精神",
        "人体解剖学",
        "解剖学",
        "组织学与胚胎学",
        "病理生理学",
        "药理学",
        "诊断学",
        "医学免疫学",
        "免疫学",
        "医学微生物学",
        "微生物学",
        "传染病学",
        "神经病学",
        "精神病学",
        "妇产科学",
        "儿科学",
        "预防医学",
        "医学统计学",
        "医学心理学",
        "医学伦理学",
        "卫生法",
        "中医学基础",
    )

    private val SYSTEM_ORDER = listOf(
        "总论",
        "绪论",
        "细胞",
        "血液循环",
        "心血管",
        "循环系统",
        "呼吸",
        "消化",
        "泌尿",
        "肾",
        "血液",
        "代谢",
        "内分泌",
        "风湿",
        "免疫",
        "神经",
        "精神",
        "运动",
        "骨",
        "女性生殖",
        "生殖",
        "儿科",
        "传染",
        "感染",
        "肿瘤",
        "其他",
    )

    private val CN_DIGITS = mapOf(
        '零' to 0, '〇' to 0, '一' to 1, '二' to 2, '两' to 2,
        '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7,
        '八' to 8, '九' to 9,
    )

    private val CN_UNITS = mapOf('十' to 10, '百' to 100, '千' to 1000)

    private val ORDINAL_RE = Regex("第([零〇一二两三四五六七八九十百千\\d]+)(?:篇|章|节|部分|单元|套)")
    private val PAREN_ORDINAL_RE = Regex("^[（(]([零〇一二两三四五六七八九十百千\\d]+)[）)]")
    private val CHAPTER_PREFIX_RE = Regex("^([零〇一二两三四五六七八九十百千\\d]+)[、.．]")
    private val YEAR_RE = Regex("^(19\\d{2}|20\\d{2})(?:\\D|$)")
    private val NUMBER_RE = Regex("\\d+")

    private val QUESTION_TYPE_ORDER = mapOf(
        "A1" to 0,
        "A2" to 1,
        "A3" to 2,
        "A3/A4" to 2,
        "A4" to 3,
        "B" to 4,
        "B1" to 4,
        "X" to 5,
        "单选" to 10,
        "单选题" to 10,
        "多选" to 11,
        "多选题" to 11,
        "判断" to 12,
        "判断题" to 12,
        "填空" to 20,
        "填空题" to 20,
        "名词解释" to 21,
        "简答" to 22,
        "简答题" to 22,
        "论述" to 23,
        "论述题" to 23,
        "知识点" to 24,
        "未知题型" to 99,
    )

    private val TYPE_LABEL_ALIASES = mapOf(
        "A1" to "A1型题",
        "A2" to "A2型题",
        "A3" to "A3型题",
        "A4" to "A4型题",
        "A3/A4" to "A3/A4型题",
        "B" to "B型题",
        "B1" to "B1型题",
        "X" to "X型题",
    )

    /** 仅用于展示路径投影，不修改原始相对路径与数据库 ID。非医学通用路径原样保留。 */
    fun displayLibraryPath(rawPath: String): String {
        val cleaned = rawPath.replace('\\', '/').trim('/')
        if (cleaned.isEmpty()) return ""
        val slash = cleaned.indexOf('/')
        val first = if (slash < 0) cleaned else cleaned.substring(0, slash)
        val rest = if (slash < 0) "" else cleaned.substring(slash + 1)
        if (first == "三基考试" && (rest == "三基考试" || rest.startsWith("三基考试/"))) {
            return cleaned
        }
        val replacement = LIBRARY_PREFIXES[first] ?: return cleaned
        return if (rest.isEmpty()) replacement else "$replacement/$rest"
    }

    fun normalizeLibraryParent(path: String): String {
        val cleaned = path.replace('\\', '/').trim('/')
        return if (cleaned in LIBRARY_ROOTS) cleaned else displayLibraryPath(cleaned)
    }

    /** 隐藏展示文件名中冗余的 .xlsx 扩展名（保留其他格式辨识度）。 */
    fun displayCollectionName(rawName: String): String {
        val trimmed = rawName.trim()
        return if (trimmed.endsWith(".xlsx", ignoreCase = true)) {
            trimmed.dropLast(5)
        } else {
            trimmed
        }
    }

    fun chineseNumber(value: String?): Int? {
        val normalized = nfkc(value.orEmpty()).trim()
        if (normalized.isEmpty()) return null
        normalized.toIntOrNull()?.let { return it }
        if (normalized.any { it !in CN_DIGITS && it !in CN_UNITS }) return null
        var total = 0
        var current = 0
        for (ch in normalized) {
            val digit = CN_DIGITS[ch]
            if (digit != null) {
                current = digit
                continue
            }
            val unit = CN_UNITS[ch] ?: return null
            total += (if (current == 0) 1 else current) * unit
            current = 0
        }
        return total + current
    }

    fun questionTypeLabel(rawType: String?, canonicalType: String?): String {
        val raw = rawType.orEmpty().trim()
        val canonical = canonicalType.orEmpty().trim().ifEmpty { "未知题型" }
        val compact = nfkc(raw).replace(" ", "").uppercase().removeSuffix("型题")
        return TYPE_LABEL_ALIASES[compact] ?: raw.ifEmpty { canonical }
    }

    fun questionTypeOrder(rawType: String?, canonicalType: String?): Int {
        val label = questionTypeLabel(rawType, canonicalType)
        val compact = nfkc(label).replace(" ", "").uppercase()
        val withoutSuffix = compact.removeSuffix("型题")
        QUESTION_TYPE_ORDER[withoutSuffix]?.let { return it }
        QUESTION_TYPE_ORDER[compact]?.let { return it }
        val canonical = nfkc(canonicalType.orEmpty()).replace(" ", "")
        return QUESTION_TYPE_ORDER[canonical] ?: 90
    }

    fun questionYear(sourceCode: String?, fallbackYear: Int?): Int? {
        val normalized = nfkc(sourceCode.orEmpty()).trim()
        YEAR_RE.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { return it }
        return fallbackYear?.takeIf { it in 1900..2099 }
    }

    fun sortLibraryEntries(items: List<LibraryEntry>, parentPath: String = ""): List<LibraryEntry> =
        items.sortedWith { a, b -> compareLibraryNames(a.name, b.name, parentPath) }

    fun compareLibraryNames(aName: String, bName: String, parentPath: String = ""): Int {
        val ka = librarySortKey(aName, parentPath)
        val kb = librarySortKey(bName, parentPath)
        return ka.compareTo(kb)
    }

    fun sortOutlineSlots(
        items: List<OutlineQuestionSlot>,
        orderMode: PracticeOrderMode,
    ): List<OutlineQuestionSlot> = when (orderMode) {
        PracticeOrderMode.SEQUENTIAL -> items.sortedWith(
            compareBy<OutlineQuestionSlot> { it.collectionPosition }.thenBy { it.occurrenceId },
        )
        PracticeOrderMode.POSITION_DESC -> items.sortedWith(
            compareByDescending<OutlineQuestionSlot> { it.collectionPosition }.thenBy { it.occurrenceId },
        )
        PracticeOrderMode.TYPE -> items.sortedWith(
            compareBy<OutlineQuestionSlot> { it.typeOrder }
                .thenBy { it.collectionPosition }
                .thenBy { it.occurrenceId },
        )
        PracticeOrderMode.TYPE_DESC -> items.sortedWith(
            compareByDescending<OutlineQuestionSlot> { it.typeOrder }
                .thenBy { it.collectionPosition }
                .thenBy { it.occurrenceId },
        )
        PracticeOrderMode.YEAR_DESC -> items.sortedWith(
            compareBy<OutlineQuestionSlot> { it.questionYear == null }
                .thenByDescending { it.questionYear ?: 0 }
                .thenBy { it.collectionPosition }
                .thenBy { it.occurrenceId },
        )
        PracticeOrderMode.YEAR_ASC -> items.sortedWith(
            compareBy<OutlineQuestionSlot> { it.questionYear == null }
                .thenBy { it.questionYear ?: 0 }
                .thenBy { it.collectionPosition }
                .thenBy { it.occurrenceId },
        )
        PracticeOrderMode.RANDOM -> items.shuffled()
    }

    private data class SortKey(
        val tier: Int,
        val rank: Int,
        val ordinals: List<Int>,
        val natural: List<NaturalPart>,
    ) : Comparable<SortKey> {
        override fun compareTo(other: SortKey): Int {
            if (tier != other.tier) return tier.compareTo(other.tier)
            if (rank != other.rank) return rank.compareTo(other.rank)
            val ordMin = minOf(ordinals.size, other.ordinals.size)
            for (i in 0 until ordMin) {
                val cmp = ordinals[i].compareTo(other.ordinals[i])
                if (cmp != 0) return cmp
            }
            if (ordinals.size != other.ordinals.size) return ordinals.size.compareTo(other.ordinals.size)
            val natMin = minOf(natural.size, other.natural.size)
            for (i in 0 until natMin) {
                val cmp = natural[i].compareTo(other.natural[i])
                if (cmp != 0) return cmp
            }
            return natural.size.compareTo(other.natural.size)
        }
    }

    private sealed class NaturalPart : Comparable<NaturalPart> {
        data class Text(val value: String) : NaturalPart()
        data class Num(val value: Long) : NaturalPart()

        override fun compareTo(other: NaturalPart): Int = when {
            this is Num && other is Num -> value.compareTo(other.value)
            this is Text && other is Text -> value.compareTo(other.value)
            this is Num -> -1
            else -> 1
        }
    }

    private fun librarySortKey(name: String, parentPath: String): SortKey {
        val displayName = name.replace('\\', '/').substringAfterLast('/')
        val stem = displayName.substringBeforeLast('.', displayName)
        val parent = parentPath.replace('\\', '/')
        val natural = naturalKey(stem)

        if (parent.isEmpty()) {
            rankExact(stem, ROOT_ORDER)?.let { return SortKey(0, it, emptyList(), natural) }
        }
        rankExact(stem, MODULE_ORDER)?.let { return SortKey(1, it, emptyList(), natural) }
        rankExact(stem, SUBJECT_ORDER)?.let { return SortKey(2, it, emptyList(), natural) }

        val ordinals = mutableListOf<Int>()
        for (match in ORDINAL_RE.findAll(stem)) {
            chineseNumber(match.groupValues[1])?.let(ordinals::add)
        }
        val prefixed = PAREN_ORDINAL_RE.find(stem) ?: CHAPTER_PREFIX_RE.find(stem)
        if (prefixed != null) {
            chineseNumber(prefixed.groupValues[1])?.let(ordinals::add)
        }
        if (ordinals.isNotEmpty()) {
            return SortKey(3, 0, ordinals, natural)
        }

        val yearMatch = YEAR_RE.find(stem)
        if (yearMatch != null && ("历年真题" in parent || "年份刷题" in parent)) {
            val year = yearMatch.groupValues[1].toInt()
            return SortKey(4, -year, emptyList(), natural)
        }

        rankContains(stem, SYSTEM_ORDER)?.let { return SortKey(5, it, emptyList(), natural) }
        rankContains(stem, SUBJECT_ORDER)?.let { return SortKey(6, it, emptyList(), natural) }
        return SortKey(9, 0, emptyList(), natural)
    }

    private fun rankExact(name: String, ordered: List<String>): Int? {
        val normalized = compact(name)
        ordered.forEachIndexed { index, value ->
            val expected = compact(value)
            if (normalized == expected || normalized.startsWith("$expected（") || normalized.startsWith("$expected(")) {
                return index
            }
        }
        return null
    }

    private fun rankContains(name: String, ordered: List<String>): Int? {
        val normalized = compact(name)
        var bestIndex: Int? = null
        var bestLength = -1
        ordered.forEachIndexed { index, value ->
            val expected = compact(value)
            if (expected.isNotEmpty() && expected in normalized) {
                if (bestIndex == null || index < bestIndex!! || (index == bestIndex && expected.length > bestLength)) {
                    bestIndex = index
                    bestLength = expected.length
                }
            }
        }
        return bestIndex
    }

    private fun naturalKey(value: String): List<NaturalPart> {
        val normalized = nfkc(value).lowercase()
        val parts = mutableListOf<NaturalPart>()
        var cursor = 0
        for (match in NUMBER_RE.findAll(normalized)) {
            if (match.range.first > cursor) {
                parts += NaturalPart.Text(normalized.substring(cursor, match.range.first))
            }
            parts += NaturalPart.Num(match.value.toLongOrNull() ?: Long.MAX_VALUE)
            cursor = match.range.last + 1
        }
        if (cursor < normalized.length) {
            parts += NaturalPart.Text(normalized.substring(cursor))
        }
        return parts
    }

    private fun compact(value: String): String = nfkc(value).replace(" ", "").trim()

    internal fun nfkc(value: String): String =
        if (value.isEmpty()) "" else Normalizer.normalize(value, Normalizer.Form.NFKC)
}
