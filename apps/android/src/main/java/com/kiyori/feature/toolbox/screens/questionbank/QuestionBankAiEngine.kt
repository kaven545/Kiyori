package com.kiyori.feature.toolbox.screens.questionbank

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.chat.hooks.PromptTurn
import com.ai.assistance.operit.core.chat.hooks.PromptTurnKind
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ModelConfigManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 题库内置 AI 学习助教与智能出题引擎：
 * 直接复用 Kiyori 唯一模型配置与 `EnhancedAIService(FunctionType.CHAT)`，
 * 无需用户重复录入 API 密钥；支持流式讲题（附最多 6 条题库来源引用）与 AI 结构化自动出题建库。
 */
object QuestionBankAiEngine {

    private const val MAX_RAG_ITEMS = 6

    data class StreamAnswerResult(
        val content: String,
        val citations: List<AiCitation>,
    )

    suspend fun streamStudyAnswer(
        context: Context,
        db: QuestionBankDatabase,
        userQuestion: String,
        history: List<AiMessageRecord>,
        boundQuestion: QuestionItem? = null,
        enableRag: Boolean = true,
        onDelta: (String) -> Unit,
    ): StreamAnswerResult = withContext(Dispatchers.IO) {
        val contextItems = mutableListOf<QuestionItem>()
        if (boundQuestion != null) {
            contextItems += boundQuestion
        }
        if (enableRag) {
            val ragQuery = if (boundQuestion != null) {
                "${boundQuestion.stem.take(120)} $userQuestion"
            } else {
                userQuestion
            }
            val found = db.searchKeyword(
                query = ragQuery,
                limit = MAX_RAG_ITEMS,
                includeSolution = true,
            )
            val seen = contextItems.map { it.questionId }.toMutableSet()
            for (item in found) {
                if (contextItems.size >= MAX_RAG_ITEMS) break
                if (seen.add(item.questionId)) contextItems += item
            }
        }

        val citations = contextItems.map { q ->
            AiCitation(
                questionId = q.questionId,
                occurrenceId = q.occurrenceId,
                collectionId = q.collectionId,
                typeLabel = q.typeLabel,
                stemPreview = q.stem.take(80),
                displayPath = q.sources.firstOrNull()?.displayPath.orEmpty(),
            )
        }

        val systemPrompt = buildString {
            appendLine("你是 Kiyori 题库学习助教，擅长医学及各学科题库解析、考点归纳、易错点辨析与举一反三。")
            appendLine("回答要求：")
            appendLine("1. 优先依据提供的题库参考材料作答，准确区分正确选项与干扰项，必要时使用 Markdown 表格、列表或 LaTeX 公式清晰呈现。")
            appendLine("2. 若题目存在多个版本或易混淆知识点，明确说明鉴别要点与记忆口诀。")
            appendLine("3. 医学学习内容仅供备考与学术学习参考，不作为个体临床诊疗决策依据。")
            if (contextItems.isNotEmpty()) {
                appendLine("\n--- 题库参考材料（最多 $MAX_RAG_ITEMS 条）---")
                contextItems.forEachIndexed { idx, q ->
                    appendLine("[参考 ${idx + 1}] (${q.typeLabel}) ${q.sources.firstOrNull()?.displayPath.orEmpty()}")
                    q.groups.firstOrNull()?.let { g ->
                        appendLine("共用题干：${g.sharedStem}")
                    }
                    appendLine("题干：${q.stem}")
                    if (q.options.isNotEmpty()) {
                        appendLine("选项：" + q.options.joinToString(" | ") { "${it.label}. ${it.text}" })
                    }
                    if (!q.answer.isNullOrBlank()) appendLine("标准答案：${q.answer}")
                    if (!q.point.isNullOrBlank()) appendLine("考点还原：${q.point}")
                    if (!q.explanation.isNullOrBlank()) appendLine("标准解析：${q.explanation.take(800)}")
                    appendLine()
                }
            }
        }

        val turns = buildList {
            add(PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt))
            history.takeLast(12).forEach { msg ->
                add(
                    PromptTurn(
                        kind = if (msg.role == "user") PromptTurnKind.USER else PromptTurnKind.ASSISTANT,
                        content = msg.content,
                    ),
                )
            }
            add(PromptTurn(kind = PromptTurnKind.USER, content = userQuestion))
        }

        val appCtx = context.applicationContext
        val service = EnhancedAIService.getAIServiceForFunction(appCtx, FunctionType.CHAT)
        val functionalConfigManager = FunctionalConfigManager(appCtx)
        functionalConfigManager.initializeIfNeeded()
        val modelConfigManager = ModelConfigManager(appCtx)
        val mapping = functionalConfigManager.getConfigMappingForFunction(FunctionType.CHAT)
        val modelParameters = modelConfigManager.getModelParametersForConfig(mapping.configId)

        val sb = StringBuilder()
        val stream = service.sendMessage(
            context = appCtx,
            chatHistory = turns,
            modelParameters = modelParameters,
            enableThinking = false,
            stream = true,
            availableTools = null,
        )
        stream.collect { chunk ->
            if (chunk.isNotEmpty()) {
                sb.append(chunk)
                onDelta(chunk)
            }
        }
        val finalText = sb.toString().trim()
        require(finalText.isNotEmpty()) { "AI 未返回有效内容，请检查模型配置后重试" }
        StreamAnswerResult(content = finalText, citations = citations)
    }

    /** 使用 Kiyori AI 根据主题或学习材料批量生成结构化题目（JSON 数组），直接用于建库。 */
    suspend fun generateStructuredQuestions(
        context: Context,
        topicOrMaterial: String,
        questionCount: Int = 5,
        preferredType: String = "单选题",
    ): List<RawQuestionInput> = withContext(Dispatchers.IO) {
        val safeCount = questionCount.coerceIn(1, 20)
        val systemPrompt = """
你是专业考试命题与题库构建专家。请严格按照用户提供的主题或学习资料，生成 $safeCount 道高质量题目，并**仅返回合法 JSON 数组**（不要添加 Markdown 代码块之外的多余解释）。
每道题对象字段格式如下：
{
  "raw_type": "$preferredType",
  "stem": "题干内容（A3/A4病例题可使用 '共用题干: ... 问题: ...'）",
  "options": ["选项A正文", "选项B正文", "选项C正文", "选项D正文"],
  "answer": "A（多选如 ABC；填空/简答写标准答案）",
  "point": "核心考点关键词",
  "explanation": "清晰准确的解析说明"
}
注意：options 中只写选项正文，不要重复加 A./B. 前缀；主观题/填空题 options 为空数组 []。
""".trimIndent()

        val appCtx = context.applicationContext
        val service = EnhancedAIService.getAIServiceForFunction(appCtx, FunctionType.CHAT)
        val functionalConfigManager = FunctionalConfigManager(appCtx)
        functionalConfigManager.initializeIfNeeded()
        val modelConfigManager = ModelConfigManager(appCtx)
        val mapping = functionalConfigManager.getConfigMappingForFunction(FunctionType.CHAT)
        val modelParameters = modelConfigManager.getModelParametersForConfig(mapping.configId)

        val sb = StringBuilder()
        service.sendMessage(
            context = appCtx,
            chatHistory = listOf(
                PromptTurn(kind = PromptTurnKind.SYSTEM, content = systemPrompt),
                PromptTurn(kind = PromptTurnKind.USER, content = "请基于以下主题/资料命制 $safeCount 道高质量题目（推荐题型：$preferredType）：\n\n$topicOrMaterial"),
            ),
            modelParameters = modelParameters,
            enableThinking = false,
            stream = false,
            availableTools = null,
        ).collect { sb.append(it) }

        val raw = sb.toString().trim()
        val jsonArrayText = extractFirstJsonArray(raw)
            ?: error("AI 未返回可解析的题目 JSON 数组，请重试")
        val arr = JSONArray(jsonArrayText)
        val list = mutableListOf<RawQuestionInput>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val stem = QuestionBankNormalizer.displayText(obj.optString("stem").ifBlank { obj.optString("question") })
            if (stem.isEmpty()) continue
            val optArr = obj.optJSONArray("options")
            val opts = buildList {
                if (optArr != null) {
                    for (j in 0 until optArr.length()) {
                        QuestionBankNormalizer.displayText(optArr.optString(j)).takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }
            list += RawQuestionInput(
                rawType = QuestionBankNormalizer.displayText(obj.optString("raw_type").ifBlank { obj.optString("type").ifBlank { preferredType } }),
                stem = stem,
                options = opts,
                answer = QuestionBankNormalizer.displayText(obj.optString("answer")),
                point = QuestionBankNormalizer.displayText(obj.optString("point").ifBlank { obj.optString("topic") }),
                explanation = QuestionBankNormalizer.displayText(obj.optString("explanation")),
                sheetName = "AI生成",
                rowNumber = i + 1,
                position = i + 1,
            )
        }
        require(list.isNotEmpty()) { "未能从 AI 输出中解析出有效题目" }
        list
    }

    private fun extractFirstJsonArray(text: String): String? {
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return null
        val candidate = text.substring(start, end + 1)
        return runCatching { JSONArray(candidate); candidate }.getOrNull()
    }
}
