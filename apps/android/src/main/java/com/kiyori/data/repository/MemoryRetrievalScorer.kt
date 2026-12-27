package com.kiyori.data.repository

import com.ai.assistance.operit.data.model.Memory
import com.ai.assistance.operit.data.model.MemoryCognitivePolicy
import java.util.Locale
import kotlin.math.ln

/**
 * 面向 Agent 记忆检索的字段加权 BM25 + 认知显著性评分器。
 *
 * 设计目标：
 * 1. 解决旧版“仅按命中 token 数排序”无法区分标题精确命中、正文长短、稀有词区分度的问题；
 * 2. 支持通配符 `a*b`、中英混合词元与文档区块匹配；
 * 3. 结合仿 ACT-R 认知激活度、核心置顶（pinned）与双时态有效性（expired/superseded）做平滑重排，
 *    且不把零相关性条目凭空抬升为命中结果。
 */
internal object MemoryRetrievalScorer {

    private const val BM25_K1 = 1.2
    private const val BM25_B = 0.75
    private const val TITLE_FIELD_WEIGHT = 3.0
    private const val TAG_FIELD_WEIGHT = 2.2
    private const val CONTENT_FIELD_WEIGHT = 1.0
    private const val CHUNK_FIELD_WEIGHT = 1.2
    private const val EXACT_TITLE_BONUS = 2.5

    data class LexicalCandidate(
        val memory: Memory,
        val matchedTokenCount: Int,
        val bm25Score: Double,
        val exactTitleMatch: Boolean,
        val exactIdentifierMatch: Boolean = false,
    )

    fun mayContradict(first: String, second: String): Boolean {
        val negation = Regex("""(?i)\b(?:not|never|no|avoid|don't|cannot)\b|不再|不要|不喜欢|禁止|不能|不使用|不需要|不支持|避免|拒绝""")
        val a = first.take(400)
        val b = second.take(400)
        if (negation.containsMatchIn(a) == negation.containsMatchIn(b)) return false
        return textSimilarity(a.replace(negation, ""), b.replace(negation, "")) >= 0.45
    }

    fun scoreLexicalCandidates(
        rawQuery: String,
        fragments: List<String>,
        scopedMemories: List<Memory>,
        chunkMatchesByFragment: Map<String, Set<Long>> = emptyMap(),
    ): List<LexicalCandidate> {
        if (fragments.isEmpty() || scopedMemories.isEmpty()) return emptyList()

        val corpusSize = scopedMemories.size.coerceAtLeast(1).toDouble()
        val trimmedQuery = rawQuery.trim().lowercase(Locale.ROOT)

        val avgTitleLen = scopedMemories.map { it.title.length.coerceAtLeast(1) }.average().coerceAtLeast(1.0)
        val avgContentLen = scopedMemories.map { it.content.length.coerceAtLeast(1) }.average().coerceAtLeast(1.0)

        val term = MemoryLexicalTerm(trimmedQuery)
        val literal = trimmedQuery.replace("\\*", "*")
        val preferLiteral = '*' in literal && literal.any { it != '*' }
        val tagNamesById = scopedMemories.associate { memory ->
            val tags = runCatching { memory.tags.map { it.name } }.getOrDefault(emptyList())
            memory.id to tags
        }

        // 先统计每个 fragment 的文档频率 DF 以计算 IDF。
        val dfByFragment = HashMap<String, Int>(fragments.size)
        val hitFragmentsByMemoryId = HashMap<Long, MutableSet<String>>()
        val tfCache = HashMap<Pair<Long, String>, Double>()

        for (fragment in fragments) {
            val matcher = MemoryLexicalTerm(fragment)
            val chunkHits = chunkMatchesByFragment[fragment].orEmpty()
            var df = 0

            for (memory in scopedMemories) {
                val titleTf = matcher.occurrences(memory.title)
                val contentTf = matcher.occurrences(memory.content)
                val tagTf = tagNamesById[memory.id].orEmpty().count { tag ->
                    matcher.find(tag) != null
                }
                val chunkHit = memory.isDocumentNode && memory.id in chunkHits

                if (titleTf > 0 || contentTf > 0 || tagTf > 0 || chunkHit) {
                    df++
                    hitFragmentsByMemoryId.getOrPut(memory.id) { linkedSetOf() }.add(fragment)

                    val normTitleLen = memory.title.length.coerceAtLeast(1) / avgTitleLen
                    val normContentLen = memory.content.length.coerceAtLeast(1) / avgContentLen

                    val titleSat = if (titleTf > 0) {
                        TITLE_FIELD_WEIGHT * (titleTf * (BM25_K1 + 1.0)) /
                            (titleTf + BM25_K1 * (1.0 - BM25_B + BM25_B * normTitleLen))
                    } else 0.0

                    val tagSat = if (tagTf > 0) {
                        TAG_FIELD_WEIGHT * (tagTf * (BM25_K1 + 1.0)) / (tagTf + BM25_K1)
                    } else 0.0

                    val contentSat = if (contentTf > 0) {
                        CONTENT_FIELD_WEIGHT * (contentTf * (BM25_K1 + 1.0)) /
                            (contentTf + BM25_K1 * (1.0 - BM25_B + BM25_B * normContentLen))
                    } else 0.0

                    val chunkSat = if (chunkHit) CHUNK_FIELD_WEIGHT else 0.0
                    tfCache[memory.id to fragment] = titleSat + tagSat + contentSat + chunkSat
                }
            }
            dfByFragment[fragment] = df
        }

        if (hitFragmentsByMemoryId.isEmpty()) return emptyList()

        val memoryById = scopedMemories.associateBy { it.id }
        return hitFragmentsByMemoryId.mapNotNull { (memoryId, hits) ->
            val memory = memoryById[memoryId] ?: return@mapNotNull null
            var bm25 = 0.0
            for (fragment in hits) {
                val df = dfByFragment[fragment] ?: 1
                // BM25+ smoothed IDF: always positive even in tiny 1-2 item corpora
                val idf = ln(1.0 + (corpusSize - df + 0.5) / (df + 0.5)) + 0.35
                val weightedTf = tfCache[memoryId to fragment] ?: 0.0
                bm25 += idf * weightedTf
            }
            val exactTitle = trimmedQuery.isNotEmpty() &&
                memory.title.trim().lowercase(Locale.ROOT) == literal
            if (exactTitle) {
                bm25 += EXACT_TITLE_BONUS
            }
            LexicalCandidate(
                memory = memory,
                matchedTokenCount = hits.size,
                bm25Score = bm25,
                exactTitleMatch = exactTitle,
                exactIdentifierMatch = (term.isIdentifier && trimmedQuery in hits) ||
                    (preferLiteral && (memory.title.contains(literal, ignoreCase = true) ||
                        memory.content.contains(literal, ignoreCase = true) ||
                        tagNamesById[memory.id].orEmpty().any { it.contains(literal, ignoreCase = true) })),
            )
        }.sortedWith(
            compareByDescending<LexicalCandidate> { it.exactTitleMatch }
                .thenByDescending { it.exactIdentifierMatch }
                .thenByDescending { it.bm25Score }
                .thenByDescending { it.matchedTokenCount }
                .thenByDescending { it.memory.importance }
                .thenByDescending { it.memory.updatedAt.time }
                .thenBy { it.memory.id }
        )
    }

    /**
     * 计算认知激活与置顶贡献值（仅用于已命中的候选条目重排）。
     */
    fun computeCognitiveContribution(
        baseRelevanceScore: Double,
        activationScore: Double,
        isPinned: Boolean,
        temporalStatus: String,
        cognitiveWeight: Double,
        prioritizePinned: Boolean,
    ): Double {
        if (cognitiveWeight <= 0.0 || baseRelevanceScore <= 0.0) return 0.0
        val pinBonus = if (prioritizePinned && isPinned) 0.25 else 0.0
        val temporalAdjustment = when (temporalStatus) {
            MemoryCognitivePolicy.TEMPORAL_SUPERSEDED -> -0.45
            MemoryCognitivePolicy.TEMPORAL_EXPIRED -> -0.35
            else -> 0.0
        }
        val multiplier = (activationScore + pinBonus + temporalAdjustment).coerceIn(-0.5, 1.35)
        return baseRelevanceScore * cognitiveWeight * multiplier
    }

    /** 归一化词袋 Jaccard 相似度，用于去重检测与 Agent 写入相似提示。 */
    fun textSimilarity(left: String, right: String): Double {
        val leftSet = tokenizeForSimilarity(left)
        val rightSet = tokenizeForSimilarity(right)
        if (leftSet.isEmpty() || rightSet.isEmpty()) return 0.0
        val intersection = leftSet.count { it in rightSet }
        val union = leftSet.size + rightSet.size - intersection
        return if (union <= 0) 0.0 else intersection.toDouble() / union.toDouble()
    }

    fun normalizeTitleKey(title: String): String =
        title.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("[\\s\\p{Punct}，。！？、；：（）【】《》“”‘’]+"), "")

    private fun tokenizeForSimilarity(text: String): Set<String> {
        val cleaned = text.trim().lowercase(Locale.ROOT)
        if (cleaned.isEmpty()) return emptySet()
        val tokens = linkedSetOf<String>()
        // 英文/数字词元
        Regex("[a-z0-9_]{2,}").findAll(cleaned).forEach { tokens.add(it.value) }
        // 中文 bigram（无外部依赖、确定性高、适合短标题和正文片段）
        val cjk = cleaned.filter { it.code in 0x4E00..0x9FFF }
        if (cjk.length == 1) {
            tokens.add(cjk)
        } else if (cjk.length >= 2) {
            for (i in 0 until cjk.length - 1) {
                tokens.add(cjk.substring(i, i + 2))
            }
        }
        return tokens
    }
}
