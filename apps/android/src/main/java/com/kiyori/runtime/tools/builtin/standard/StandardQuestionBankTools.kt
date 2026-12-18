package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.feature.toolbox.screens.questionbank.MockExamConfig
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankOrdering
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankParsers
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.feature.toolbox.screens.questionbank.RawQuestionInput
import com.kiyori.feature.toolbox.screens.questionbank.SearchField
import com.kiyori.feature.toolbox.screens.questionbank.SearchMode
import com.kiyori.platform.storage.KiyoriPaths
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Kiyori AI 题库能力桥（工具名 `question_bank`），供 `assets/packages/question_bank.js` 脚本调用。
 *
 * 与「工具箱 → 题库」共用唯一状态所有者 [QuestionBankWorkspace]：
 * 支持查询统计、目录浏览、全库搜题、抽题测验、建库/增改删题、本地多格式文件导入、
 * 错题/收藏/笔记读写、学习记录分析与 JSONL/CSV 导出。
 */
class StandardQuestionBankTools internal constructor(
    private val workspaceProvider: () -> QuestionBankWorkspace,
    private val exportsDirProvider: () -> File = { KiyoriPaths.questionBankExportsDir() },
) {
    constructor(context: Context) : this(
        workspaceProvider = { QuestionBankWorkspace.getInstance(context.applicationContext) },
    )

    private class QbToolException(val code: String, override val message: String) : Exception(message)

    suspend fun execute(tool: AITool): ToolResult {
        return try {
            val raw = tool.parameters.firstOrNull { it.name == "request" }?.value.orEmpty()
            checkArg(raw.length in 2..262_144, "request 必须是有界 JSON 对象")
            val request = try {
                JSONObject(raw)
            } catch (_: Exception) {
                throw QbToolException("INVALID_ARGUMENT", "request 必须是合法 JSON 对象")
            }
            val action = reqString(request, "action")
            val workspace = workspaceProvider()
            workspace.db.ensureInitialized()
            val payload = dispatch(action, request, workspace)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(
                    payload
                        .put("schema_version", 1)
                        .put("action", action)
                        .toString(),
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (err: QbToolException) {
            ToolResult(tool.name, false, StringResultData(""), "${err.code}: ${err.message}")
        } catch (err: Exception) {
            ToolResult(
                tool.name,
                false,
                StringResultData(""),
                "QUESTION_BANK_FAILED: ${err.message ?: err.javaClass.simpleName}",
            )
        }
    }

    private suspend fun dispatch(
        action: String,
        input: JSONObject,
        workspace: QuestionBankWorkspace,
    ): JSONObject {
        val db = workspace.db
        return when (action) {
            "get_stats" -> {
                val stats = db.getCatalogStats()
                val today = db.getTodaySummary()
                val vStatus = workspace.vectorIndex.loadStatus(stats.totalQuestions)
                val idxStatus = db.getSearchIndexStatus(building = workspace.state.value.searchIndexStatus.building)
                JSONObject()
                    .put(
                        "catalog",
                        JSONObject()
                            .put("total_questions", stats.totalQuestions)
                            .put("total_occurrences", stats.totalOccurrences)
                            .put("total_versions", stats.totalVersions)
                            .put("total_collections", stats.totalCollections)
                            .put("total_groups", stats.totalGroups)
                            .put("total_conflicts", stats.totalConflicts)
                            .put("total_images", stats.totalImages)
                            .put("by_question_type", JSONObject(stats.byQuestionType))
                            .put("by_exam", JSONObject(stats.byExam)),
                    )
                    .put(
                        "today_study",
                        JSONObject()
                            .put("date", today.date)
                            .put("answered", today.todayAnswered)
                            .put("correct", today.todayCorrect)
                            .put("duration_minutes", today.todayDurationMinutes)
                            .put("streak_days", today.streakDays)
                            .put("daily_question_target", today.goals.dailyQuestionTarget)
                            .put("daily_duration_target_minutes", today.goals.dailyDurationTargetMinutes)
                            .put("favorite_count", today.favoriteCount)
                            .put("wrong_count", today.wrongCount)
                            .put("note_count", today.noteCount)
                            .put("active_sessions", today.activeSessionCount)
                            .put("total_sessions", today.totalSessionCount),
                    )
                    .put(
                        "search_index",
                        JSONObject()
                            .put("engine", idxStatus.engine)
                            .put("ready", idxStatus.isReady)
                            .put("indexed_count", idxStatus.indexedCount)
                            .put("total_questions", idxStatus.totalQuestions)
                            .put("building", idxStatus.building),
                    )
                    .put(
                        "vector_index",
                        JSONObject()
                            .put("ready", vStatus.ready)
                            .put("indexed_count", vStatus.indexedCount)
                            .put("model", vStatus.model)
                            .put("dimensions", vStatus.dimensions),
                    )
            }

            "browse_library" -> {
                val parentPath = input.optString("parent_path").trim()
                val entries = db.browseLibrary(parentPath)
                JSONObject()
                    .put("parent_path", QuestionBankOrdering.normalizeLibraryParent(parentPath))
                    .put("count", entries.size)
                    .put(
                        "entries",
                        JSONArray(
                            entries.map { e ->
                                JSONObject()
                                    .put("name", e.name)
                                    .put("path", e.path)
                                    .put("is_folder", e.isFolder)
                                    .put("collection_id", e.collectionId)
                                    .put("collection_count", e.collectionCount)
                                    .put("question_count", e.questionCount)
                                    .put("answered_count", e.answeredCount)
                                    .put("wrong_count", e.wrongCount)
                            },
                        ),
                    )
            }

            "list_collections" -> {
                val keyword = input.optString("keyword").trim()
                val exam = input.optString("exam").trim()
                val subject = input.optString("subject").trim()
                val limit = input.optInt("limit", 50).coerceIn(1, 200)
                val offset = input.optInt("offset", 0).coerceAtLeast(0)
                val all = db.listAllCollections().filter { c ->
                    (exam.isEmpty() || c.exam.contains(exam, ignoreCase = true) || c.displayPath.contains(exam, ignoreCase = true)) &&
                        (subject.isEmpty() || c.subject.contains(subject, ignoreCase = true) || c.displayPath.contains(subject, ignoreCase = true)) &&
                        (keyword.isEmpty() || c.title.contains(keyword, ignoreCase = true) || c.displayPath.contains(keyword, ignoreCase = true))
                }
                val page = all.drop(offset).take(limit)
                JSONObject()
                    .put("total", all.size)
                    .put("offset", offset)
                    .put("has_more", offset + page.size < all.size)
                    .put(
                        "collections",
                        JSONArray(
                            page.map { c ->
                                JSONObject()
                                    .put("collection_id", c.collectionId)
                                    .put("title", c.title)
                                    .put("display_path", c.displayPath)
                                    .put("relative_path", c.relativePath)
                                    .put("exam", c.exam)
                                    .put("subject", c.subject)
                                    .put("year", c.year)
                                    .put("question_count", c.questionCount)
                                    .put("answered_count", c.answeredCount)
                                    .put("wrong_count", c.wrongCount)
                            },
                        ),
                    )
            }

            "get_collection_outline" -> {
                val collectionId = reqString(input, "collection_id")
                val savedKind = input.optString("saved_kind").trim()
                val limit = input.optInt("limit", 100).coerceIn(1, 500)
                val offset = input.optInt("offset", 0).coerceAtLeast(0)
                val outline = db.getCollectionOutline(collectionId, savedKind)
                    ?: throw QbToolException("NOT_FOUND", "找不到题集：$collectionId")
                val page = outline.items.drop(offset).take(limit)
                JSONObject()
                    .put("collection_id", outline.collection.collectionId)
                    .put("title", outline.collection.title)
                    .put("display_path", outline.collection.displayPath)
                    .put("total_questions", outline.items.size)
                    .put("answered_count", outline.answeredCount)
                    .put("correct_count", outline.correctCount)
                    .put("wrong_count", outline.wrongCount)
                    .put("unanswered_count", outline.unansweredCount)
                    .put("has_more", offset + page.size < outline.items.size)
                    .put(
                        "slots",
                        JSONArray(
                            page.map { s ->
                                JSONObject()
                                    .put("occurrence_id", s.occurrenceId)
                                    .put("question_id", s.questionId)
                                    .put("collection_position", s.collectionPosition)
                                    .put("type_label", s.typeLabel)
                                    .put("question_year", s.questionYear)
                                    .put("source_code", s.sourceCode)
                                    .put("attempts", s.attempts)
                                    .put("last_result", s.lastResult)
                                    .put("is_favorite", s.isFavorite)
                                    .put("is_wrong", s.isWrong)
                            },
                        ),
                    )
            }

            "search_questions" -> {
                val query = reqString(input, "query")
                val mode = SearchMode.fromWire(input.optString("mode", "keyword"))
                val limit = input.optInt("limit", 15).coerceIn(1, 50)
                val requestedSolution = input.optBoolean("include_solution", true)
                val exam = input.optString("exam").trim()
                val subject = input.optString("subject").trim()
                val fields = parseStringArray(input.optJSONArray("search_fields"))
                    .mapNotNull { SearchField.fromWire(it) }
                    .toSet()
                    .ifEmpty { SearchField.ALL }
                val rawTypes = parseStringArray(input.optJSONArray("question_types")).toSet()
                val normalizedTypes = rawTypes.map { QuestionBankOrdering.questionTypeLabel(it, it) }.toSet()

                fun matchesFilters(q: QuestionItem): Boolean {
                    if (normalizedTypes.isNotEmpty() && q.typeLabel !in normalizedTypes && q.canonicalType !in rawTypes) {
                        return false
                    }
                    if (exam.isNotEmpty() && q.sources.none { it.exam.contains(exam, ignoreCase = true) || it.displayPath.contains(exam, ignoreCase = true) }) {
                        return false
                    }
                    if (subject.isNotEmpty() && q.sources.none { it.subject.contains(subject, ignoreCase = true) || it.displayPath.contains(subject, ignoreCase = true) }) {
                        return false
                    }
                    return true
                }

                var actualMode = mode
                val rawItems = when (mode) {
                    SearchMode.KEYWORD -> db.searchKeyword(
                        query = query,
                        limit = limit,
                        searchFields = fields,
                        questionTypes = rawTypes,
                        exam = exam,
                        subject = subject,
                        includeSolution = requestedSolution,
                    )
                    SearchMode.SEMANTIC -> {
                        val baseUrl = db.getSetting("vector_base_url")
                        // BANK-19: 统一复用工作区的安全密钥读取逻辑，不再读取已清空的旧数据库字段。
                        val apiKey = workspace.readVectorApiKey()
                        val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
                        val vStatus = workspace.vectorIndex.loadStatus(db.getCatalogStats().totalQuestions)
                        checkArg(vStatus.ready && baseUrl.isNotBlank(), "语义向量索引尚未就绪，请先配置嵌入服务并构建向量索引")
                        val fetchLimit = (limit * if (exam.isNotEmpty() || subject.isNotEmpty() || normalizedTypes.isNotEmpty()) 5 else 2).coerceIn(limit, 150)
                        val hits = workspace.vectorIndex.searchSemantic(query, baseUrl, apiKey, model, limit = fetchLimit)
                        val loaded = db.getQuestionsByIds(
                            hits.map { it.first },
                            includeSolution = requestedSolution,
                            scores = hits.associate { it.first to (it.second to "semantic") },
                        )
                        loaded.filter(::matchesFilters).take(limit)
                    }
                    SearchMode.HYBRID -> {
                        val kw = db.searchKeyword(query, limit = limit * 2, searchFields = fields, questionTypes = rawTypes, exam = exam, subject = subject, includeSolution = requestedSolution)
                        val baseUrl = db.getSetting("vector_base_url")
                        val status = workspace.vectorIndex.loadStatus(db.getCatalogStats().totalQuestions)
                        if (status.ready && baseUrl.isNotBlank()) {
                            val apiKey = workspace.readVectorApiKey()
                            val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
                            val fetchLimit = (limit * if (exam.isNotEmpty() || subject.isNotEmpty() || normalizedTypes.isNotEmpty()) 5 else 2).coerceIn(limit, 150)
                            val sem = workspace.vectorIndex.searchSemantic(query, baseUrl, apiKey, model, limit = fetchLimit)
                            val fused = workspace.vectorIndex.fuseRrf(kw.map { it.questionId }, sem.map { it.first }, limit = fetchLimit)
                            db.getQuestionsByIds(
                                fused.map { it.first },
                                includeSolution = requestedSolution,
                                scores = fused.associate { it.first to (it.second to "hybrid") },
                            ).filter(::matchesFilters).take(limit)
                        } else {
                            actualMode = SearchMode.KEYWORD
                            kw.take(limit)
                        }
                    }
                }
                // 严格执行测试模式保密边界：进行中测试会话涉及的题目绝不经 search_questions 泄露答案与解析
                val activeTestQIds = if (requestedSolution) db.getActiveTestQuestionIds() else emptySet()
                var secrecyCount = 0
                val safeItems = rawItems.map { q ->
                    if (q.questionId in activeTestQIds) {
                        secrecyCount++
                        q.copy(answer = null, normalizedAnswer = null, point = null, explanation = null)
                    } else q
                }
                JSONObject()
                    .put("query", query)
                    .put("mode", actualMode.wire)
                    .put("count", safeItems.size)
                    .put("test_secrecy_redacted_count", secrecyCount)
                    .put(
                        "results",
                        JSONArray(
                            safeItems.map { q ->
                                serializeQuestion(q)
                                    .put("match_score", q.matchScore)
                                    .put("match_kind", q.matchKind.ifBlank { actualMode.wire })
                                    .put("test_secrecy_enforced", q.questionId in activeTestQIds)
                            },
                        ),
                    )
            }

            "get_question" -> {
                val occId = input.optLong("occurrence_id", 0L)
                val qId = input.optString("question_id").trim()
                val requestedSolution = input.optBoolean("include_solution", true)
                checkArg(occId > 0L || qId.isNotEmpty(), "请提供 occurrence_id 或 question_id")
                val testLocked = db.isQuestionInActiveTestSession(qId, occId)
                val effectiveSolution = requestedSolution && !testLocked
                val item = if (occId > 0L) {
                    db.getOccurrenceQuestions(listOf(occId), includeSolution = effectiveSolution).firstOrNull()
                } else {
                    db.getQuestionsByIds(listOf(qId), includeSolution = effectiveSolution).firstOrNull()
                } ?: throw QbToolException("NOT_FOUND", "找不到指定题目")
                // 如果只传了 question_id 或只传了 occurrence_id，再按真实解析出的双 ID 复核一次测试保密边界
                val strictLocked = testLocked || db.isQuestionInActiveTestSession(item.questionId, item.occurrenceId)
                val safeItem = if (strictLocked && effectiveSolution) {
                    item.copy(answer = null, normalizedAnswer = null, point = null, explanation = null)
                } else item
                val note = if (safeItem.occurrenceId > 0L) db.getNoteForOccurrence(safeItem.occurrenceId) else ""
                serializeQuestion(safeItem)
                    .put("note", note)
                    .put("test_secrecy_enforced", strictLocked)
            }

            "sample_questions" -> {
                val count = input.optInt("count", 5).coerceIn(1, 50)
                val requestedSolution = input.optBoolean("include_solution", true)
                val items = db.sampleQuestions(
                    count = count,
                    collectionId = input.optString("collection_id").trim(),
                    exam = input.optString("exam").trim(),
                    subject = input.optString("subject").trim(),
                    questionType = input.optString("question_type").trim(),
                    savedKind = input.optString("saved_kind").trim(),
                    includeSolution = requestedSolution,
                )
                // BANK-18: 对抽题结果施加与 search_questions 相同的进行中测试保密边界。
                val activeTestQIds = if (requestedSolution) db.getActiveTestQuestionIds() else emptySet()
                var secrecyCount = 0
                val safeItems = items.map { q ->
                    if (q.questionId in activeTestQIds) {
                        secrecyCount++
                        q.copy(answer = null, normalizedAnswer = null, point = null, explanation = null)
                    } else q
                }
                JSONObject()
                    .put("count", safeItems.size)
                    .put("test_secrecy_redacted_count", secrecyCount)
                    .put(
                        "questions",
                        JSONArray(
                            safeItems.map { q ->
                                serializeQuestion(q).put("test_secrecy_enforced", q.questionId in activeTestQIds)
                            },
                        ),
                    )
            }

            "create_collection" -> {
                val title = reqString(input, "title")
                val exam = input.optString("exam").trim().ifBlank { "AI 智建题库" }
                val kind = input.optString("collection_kind").trim()
                val subject = input.optString("subject").trim()
                val relPath = input.optString("relative_path").trim().ifBlank {
                    listOf(exam, kind, subject, "$title.manual").filter { it.isNotEmpty() }.joinToString("/")
                }
                val year = if (input.has("year") && !input.isNull("year")) input.optInt("year") else null
                val col = db.createOrGetCollection(relPath, exam, kind, subject, title, ".manual", year)
                workspace.refreshAllSnapshot()
                JSONObject()
                    .put("collection_id", col.collectionId)
                    .put("title", col.title)
                    .put("display_path", col.displayPath)
                    .put("relative_path", col.relativePath)
            }

            "add_questions" -> {
                val collectionId = reqString(input, "collection_id")
                val arr = input.optJSONArray("questions")
                    ?: throw QbToolException("INVALID_ARGUMENT", "questions 必须是非空数组")
                checkArg(arr.length() in 1..100, "单次最多写入 1..100 道题目")
                val rawList = mutableListOf<RawQuestionInput>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val stem = obj.optString("stem").ifBlank { obj.optString("question") }.trim()
                    if (stem.isEmpty()) continue
                    rawList += RawQuestionInput(
                        rawType = obj.optString("raw_type").ifBlank { obj.optString("type") },
                        stem = stem,
                        options = parseStringArray(obj.optJSONArray("options")),
                        answer = obj.optString("answer"),
                        point = obj.optString("point").ifBlank { obj.optString("topic") },
                        explanation = obj.optString("explanation"),
                        sourceCode = obj.optString("source_code"),
                        sheetName = "AI写入",
                        rowNumber = i + 1,
                        position = i + 1,
                    )
                }
                checkArg(rawList.isNotEmpty(), "questions 中没有有效题干")
                val res = db.addQuestionsToCollection(collectionId, rawList)
                workspace.refreshAllSnapshot()
                JSONObject()
                    .put("collection_id", collectionId)
                    .put("questions_added", res.questionsAdded)
                    .put("occurrences_added", res.occurrencesAdded)
                    .put("conflicts_recorded", res.conflictsRecorded)
                    .put("summary", res.summary)
            }

            "update_question" -> {
                val occId = input.optLong("occurrence_id", 0L)
                checkArg(occId > 0L, "需要有效的 occurrence_id")
                val existing = db.getOccurrenceQuestions(listOf(occId), includeSolution = true).firstOrNull()
                    ?: throw QbToolException("NOT_FOUND", "原题不存在：$occId")
                val updated = db.updateOccurrenceQuestion(
                    occurrenceId = occId,
                    rawType = input.optString("raw_type").ifBlank { existing.rawType },
                    stem = input.optString("stem").ifBlank { existing.stem },
                    options = if (input.has("options")) parseStringArray(input.optJSONArray("options")) else existing.options.map { it.text },
                    answer = if (input.has("answer")) input.optString("answer") else existing.answer.orEmpty(),
                    point = if (input.has("point")) input.optString("point") else existing.point.orEmpty(),
                    explanation = if (input.has("explanation")) input.optString("explanation") else existing.explanation.orEmpty(),
                    sourceCode = if (input.has("source_code")) input.optString("source_code") else existing.sourceCode,
                )
                workspace.refreshAllSnapshot()
                // BANK-18: 编辑回执同样执行测试保密边界，避免通过更新题目绕过隐藏答案保护。
                val locked = db.isQuestionInActiveTestSession(updated.questionId, updated.occurrenceId)
                val safeUpdated = if (locked) {
                    updated.copy(answer = null, normalizedAnswer = null, point = null, explanation = null)
                } else updated
                serializeQuestion(safeUpdated).put("test_secrecy_enforced", locked)
            }

            "delete_question" -> {
                val occId = input.optLong("occurrence_id", 0L)
                checkArg(occId > 0L, "需要有效的 occurrence_id")
                val removed = db.deleteOccurrence(occId)
                if (removed) workspace.refreshAllSnapshot()
                JSONObject().put("removed", removed).put("occurrence_id", occId)
            }

            "delete_collection" -> {
                val collectionId = reqString(input, "collection_id")
                val removed = db.deleteCollection(collectionId)
                if (removed) workspace.refreshAllSnapshot()
                JSONObject().put("removed", removed).put("collection_id", collectionId)
            }

            "import_file" -> {
                val path = reqString(input, "path")
                val file = File(path)
                checkArg(file.isFile && file.canRead(), "本地文件不存在或不可读：$path")
                val res = workspace.importLocalFileSync(
                    file = file,
                    displayName = file.name,
                    exam = input.optString("exam").trim(),
                    collectionKind = input.optString("collection_kind").trim(),
                    subject = input.optString("subject").trim(),
                    title = input.optString("title").trim(),
                    replaceExistingSqlite = input.optBoolean("replace_existing", false),
                )
                workspace.refreshAllSnapshot()
                JSONObject()
                    .put("collections_added", res.collectionsAdded)
                    .put("questions_added", res.questionsAdded)
                    .put("occurrences_added", res.occurrencesAdded)
                    .put("images_added", res.imagesAdded)
                    .put("conflicts_recorded", res.conflictsRecorded)
                    .put("skipped_rows", res.skippedRows)
                    .put("summary", res.summary)
            }

            "study_items" -> {
                val op = reqString(input, "operation").lowercase()
                when (op) {
                    "list_favorites", "list_wrong" -> {
                        val kind = if (op == "list_favorites") "favorite" else "wrong"
                        val limit = input.optInt("limit", 30).coerceIn(1, 200)
                        val offset = input.optInt("offset", 0).coerceAtLeast(0)
                        val items = db.listStudyItems(kind, limit, offset)
                        JSONObject()
                            .put("kind", kind)
                            .put("count", items.size)
                            .put(
                                "items",
                                JSONArray(
                                    items.map { it ->
                                        JSONObject()
                                            .put("occurrence_id", it.occurrenceId)
                                            .put("question_id", it.questionId)
                                            .put("collection_id", it.collectionId)
                                            .put("display_path", it.displayPath)
                                            .put("collection_position", it.collectionPosition)
                                            .put("type_label", it.typeLabel)
                                            .put("stem_preview", it.stemPreview)
                                            .put("wrong_count", it.wrongCount)
                                            .put("updated_at", it.updatedAt)
                                    },
                                ),
                            )
                    }
                    "toggle_favorite" -> {
                        val occId = input.optLong("occurrence_id", 0L)
                        checkArg(occId > 0L, "需要有效的 occurrence_id")
                        val favorited = db.toggleFavorite(occId)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("occurrence_id", occId).put("favorited", favorited)
                    }
                    "add_wrong" -> {
                        val occId = input.optLong("occurrence_id", 0L)
                        checkArg(occId > 0L, "需要有效的 occurrence_id")
                        val added = db.addWrongItem(occId)
                        if (!added) throw QbToolException("NOT_FOUND", "找不到原题：$occId")
                        workspace.refreshAllSnapshot()
                        JSONObject().put("occurrence_id", occId).put("added", true)
                    }
                    "remove_wrong" -> {
                        val occId = input.optLong("occurrence_id", 0L)
                        checkArg(occId > 0L, "需要有效的 occurrence_id")
                        db.removeStudyItem("wrong", occId)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("occurrence_id", occId).put("removed", true)
                    }
                    "list_saved_tree" -> {
                        val kind = input.optString("kind", "wrong").trim().lowercase().let {
                            if (it == "favorite") "favorite" else "wrong"
                        }
                        val parentPath = input.optString("parent_path").trim()
                        val entries = db.browseSavedLibrary(kind, parentPath)
                        JSONObject()
                            .put("kind", kind)
                            .put("parent_path", QuestionBankOrdering.normalizeLibraryParent(parentPath))
                            .put("count", entries.size)
                            .put(
                                "entries",
                                JSONArray(
                                    entries.map { e ->
                                        JSONObject()
                                            .put("name", e.name)
                                            .put("path", e.path)
                                            .put("is_folder", e.isFolder)
                                            .put("collection_id", e.collectionId)
                                            .put("collection_count", e.collectionCount)
                                            .put("question_count", e.questionCount)
                                    },
                                ),
                            )
                    }
                    "list_notes" -> {
                        val limit = input.optInt("limit", 30).coerceIn(1, 200)
                        val offset = input.optInt("offset", 0).coerceAtLeast(0)
                        val notes = db.listNotes(limit, offset)
                        JSONObject()
                            .put("count", notes.size)
                            .put(
                                "notes",
                                JSONArray(
                                    notes.map { n ->
                                        JSONObject()
                                            .put("occurrence_id", n.occurrenceId)
                                            .put("question_id", n.questionId)
                                            .put("display_path", n.displayPath)
                                            .put("collection_position", n.collectionPosition)
                                            .put("stem_preview", n.stemPreview)
                                            .put("body", n.body)
                                            .put("updated_at", n.updatedAt)
                                    },
                                ),
                            )
                    }
                    "save_note" -> {
                        val occId = input.optLong("occurrence_id", 0L)
                        checkArg(occId > 0L, "需要有效的 occurrence_id")
                        val body = input.optString("body")
                        db.saveNote(occId, body)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("occurrence_id", occId).put("saved", body.isNotBlank())
                    }
                    else -> throw QbToolException("INVALID_ARGUMENT", "未知 study_items 操作：$op")
                }
            }

            "practice_history" -> {
                val status = input.optString("status", "all").trim()
                val limit = input.optInt("limit", 20).coerceIn(1, 100)
                val offset = input.optInt("offset", 0).coerceAtLeast(0)
                val list = db.listSessionHistory(status, limit, offset)
                JSONObject()
                    .put("status", status)
                    .put("count", list.size)
                    .put(
                        "sessions",
                        JSONArray(
                            list.map { s ->
                                JSONObject()
                                    .put("session_id", s.sessionId)
                                    .put("collection_id", s.collectionId)
                                    .put("title", s.title)
                                    .put("display_path", s.displayPath)
                                    .put("mode", s.mode.wire)
                                    .put("order_mode", s.orderMode.wire)
                                    .put("status", s.status)
                                    .put("total_questions", s.totalQuestions)
                                    .put("answered_count", s.answeredCount)
                                    .put("correct_count", s.correctCount)
                                    .put("wrong_count", s.wrongCount)
                                    .put("duration_ms", s.durationMs)
                                    .put("last_position", s.lastPosition)
                                    .put("created_at", s.createdAt)
                                    .put("archived_at", s.archivedAt)
                            },
                        ),
                    )
            }

            "export_data" -> {
                val target = input.optString("target", "catalog").lowercase()
                val format = if (input.optString("format", "jsonl").equals("csv", ignoreCase = true)) "csv" else "jsonl"
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                val outFile = File(exportsDirProvider(), "question_bank_${target}_$stamp.$format")
                val count = when (target) {
                    "catalog" -> QuestionBankParsers.exportCatalogToFile(db, outFile, format, input.optString("collection_id").trim())
                    "study" -> QuestionBankParsers.exportStudyDataToFile(db, outFile, format)
                    else -> throw QbToolException("INVALID_ARGUMENT", "target 仅支持 catalog 或 study")
                }
                JSONObject()
                    .put("target", target)
                    .put("format", format)
                    .put("exported_count", count)
                    .put("output_path", outFile.absolutePath)
            }

            "create_mock_exam" -> {
                val title = input.optString("title").trim().ifBlank { "AI 智能模拟考卷" }
                val collectionIds = parseStringArray(input.optJSONArray("collection_ids"))
                val exam = input.optString("exam").trim()
                val subject = input.optString("subject").trim()
                val scope = input.optString("scope", "all").trim().lowercase().let {
                    if (it in setOf("all", "unanswered", "wrong_first", "favorite")) it else "all"
                }
                val totalCount = input.optInt("total_count", 20).coerceIn(1, 200)
                val mode = PracticeMode.fromWire(input.optString("mode", "test"))
                val quotas = linkedMapOf<String, Int>()
                input.optJSONObject("type_quotas")?.let { qObj ->
                    val keys = qObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = qObj.optInt(k, 0)
                        if (v > 0) quotas[k] = v.coerceAtMost(200)
                    }
                }
                val session = db.createMockExamSession(
                    MockExamConfig(
                        title = title,
                        collectionIds = collectionIds,
                        examFilter = exam,
                        subjectFilter = subject,
                        scope = scope,
                        totalCount = totalCount,
                        typeQuotas = quotas,
                        mode = mode,
                    ),
                )
                workspace.refreshAllSnapshot()
                // 测试模式进行中严格保密答案与解析；其他模式按调用方 include_solution 控制
                val returnSolutions = mode != PracticeMode.TEST && input.optBoolean("include_solution", mode == PracticeMode.MEMORIZE)
                val previewLimit = input.optInt("preview_limit", 20).coerceIn(1, 50)
                JSONObject()
                    .put("session_id", session.sessionId)
                    .put("title", session.title)
                    .put("display_path", session.displayPath)
                    .put("mode", session.mode.wire)
                    .put("status", session.status)
                    .put("total_questions", session.totalQuestions)
                    .put("test_secrecy_enforced", mode == PracticeMode.TEST)
                    .put(
                        "questions",
                        JSONArray(
                            session.items.take(previewLimit).map { slot ->
                                val q = if (returnSolutions) slot.question else slot.question.copy(
                                    answer = null,
                                    normalizedAnswer = null,
                                    point = null,
                                    explanation = null,
                                )
                                serializeQuestion(q).put("session_position", slot.position)
                            },
                        ),
                    )
            }

            "get_weak_points" -> {
                val limit = input.optInt("limit", 10).coerceIn(1, 30)
                val weak = db.getWeakPointsAnalysis(limit)
                fun serializeWeakList(entries: List<com.kiyori.feature.toolbox.screens.questionbank.WeakStatEntry>): JSONArray =
                    JSONArray(
                        entries.map { e ->
                            JSONObject()
                                .put("name", e.name)
                                .put("wrong_count", e.wrongCount)
                                .put("total_attempts", e.totalAttempts)
                                .put("accuracy_percent", e.accuracyPercent)
                        },
                    )
                JSONObject()
                    .put("total_wrong_items", weak.totalWrongItems)
                    .put("total_answered_questions", weak.totalAnsweredQuestions)
                    .put("overall_accuracy_percent", weak.overallAccuracyPercent)
                    .put("by_subject", serializeWeakList(weak.bySubject))
                    .put("by_type", serializeWeakList(weak.byType))
                    .put("top_wrong_points", serializeWeakList(weak.topWrongPoints))
            }

            "get_question_versions" -> {
                val occId = input.optLong("occurrence_id", 0L)
                var qId = input.optString("question_id").trim()
                if (qId.isEmpty() && occId > 0L) {
                    qId = db.getOccurrenceQuestions(listOf(occId), includeSolution = false).firstOrNull()?.questionId.orEmpty()
                }
                checkArg(qId.isNotEmpty(), "请提供有效的 question_id 或 occurrence_id")
                val testLocked = db.isQuestionInActiveTestSession(qId, occId)
                val detail = db.getQuestionVersions(qId)
                if (detail.versions.isEmpty()) throw QbToolException("NOT_FOUND", "找不到题目版本：$qId")
                JSONObject()
                    .put("question_id", detail.questionId)
                    .put("canonical_version_id", detail.canonicalVersionId)
                    .put("conflict_count", detail.conflictCount)
                    .put("has_answer_conflict", detail.hasAnswerConflict)
                    .put("test_secrecy_enforced", testLocked)
                    .put(
                        "versions",
                        JSONArray(
                            detail.versions.map { v ->
                                JSONObject()
                                    .put("version_id", v.versionId)
                                    .put("is_canonical", v.isCanonical)
                                    .put("raw_type", v.rawType)
                                    .put("source_code", v.sourceCode)
                                    .put("stem", v.stem)
                                    .put("options", JSONArray(v.options.map { o -> JSONObject().put("label", o.label).put("text", o.text) }))
                                    .put("answer", if (testLocked) JSONObject.NULL else v.answer)
                                    .put("point", if (testLocked) JSONObject.NULL else v.point)
                                    .put("explanation", if (testLocked) JSONObject.NULL else v.explanation)
                                    .put("quality_score", v.qualityScore)
                                    .put(
                                        "sources",
                                        JSONArray(
                                            v.sources.take(5).map { s ->
                                                JSONObject()
                                                    .put("collection_id", s.collectionId)
                                                    .put("display_path", s.displayPath)
                                                    .put("collection_position", s.collectionPosition)
                                                    .put("occurrence_id", s.occurrenceId)
                                            },
                                        ),
                                    )
                            },
                        ),
                    )
            }

            "index_status" -> {
                val stats = db.getCatalogStats()
                val idxStatus = db.getSearchIndexStatus(building = workspace.state.value.searchIndexStatus.building)
                val vStatus = workspace.vectorIndex.loadStatus(stats.totalQuestions)
                JSONObject()
                    .put(
                        "search_index",
                        JSONObject()
                            .put("engine", idxStatus.engine)
                            .put("ready", idxStatus.isReady)
                            .put("indexed_count", idxStatus.indexedCount)
                            .put("total_questions", idxStatus.totalQuestions)
                            .put("building", idxStatus.building)
                            .put("last_error", idxStatus.lastError),
                    )
                    .put(
                        "vector_index",
                        JSONObject()
                            .put("ready", vStatus.ready)
                            .put("indexed_count", vStatus.indexedCount)
                            .put("total_questions", stats.totalQuestions)
                            .put("model", vStatus.model)
                            .put("dimensions", vStatus.dimensions)
                            .put("building", workspace.state.value.vectorStatus.building),
                    )
            }

            "rebuild_search_index" -> {
                val reset = input.optBoolean("reset", true)
                workspace.startBackgroundFtsIndex(reset = reset)
                val idxStatus = db.getSearchIndexStatus(building = true)
                JSONObject()
                    .put("started", true)
                    .put("reset", reset)
                    .put("engine", idxStatus.engine)
                    .put("indexed_count", idxStatus.indexedCount)
                    .put("total_questions", idxStatus.totalQuestions)
                    .put("message", "已触发后台分批重建全文索引，不阻塞当前操作")
            }

            "move_or_rename_collection" -> {
                val collectionId = reqString(input, "collection_id")
                val newTitle = input.optString("title").trim()
                val newExam = input.optString("exam").trim()
                val newKind = input.optString("collection_kind").trim()
                val newSubject = input.optString("subject").trim()
                checkArg(
                    newTitle.isNotEmpty() || newExam.isNotEmpty() || newKind.isNotEmpty() || newSubject.isNotEmpty(),
                    "请至少提供 title、exam、collection_kind 或 subject 之一",
                )
                val updated = db.renameOrMoveCollection(
                    collectionId = collectionId,
                    newTitle = newTitle,
                    newExam = newExam,
                    newKind = newKind,
                    newSubject = newSubject,
                )
                workspace.refreshAllSnapshot()
                JSONObject()
                    .put("collection_id", updated.collectionId)
                    .put("title", updated.title)
                    .put("display_path", updated.displayPath)
                    .put("relative_path", updated.relativePath)
                    .put("exam", updated.exam)
                    .put("collection_kind", updated.collectionKind)
                    .put("subject", updated.subject)
            }

            "get_practice_session" -> {
                val sessionId = input.optString("session_id").trim().ifBlank {
                    db.listSessionHistory("active", limit = 1).firstOrNull()?.sessionId
                        ?: db.listSessionHistory("all", limit = 1).firstOrNull()?.sessionId
                        ?: throw QbToolException("NOT_FOUND", "当前没有任何练习记录")
                }
                val session = db.getPracticeSession(sessionId)
                    ?: throw QbToolException("NOT_FOUND", "找不到练习会话：$sessionId")
                val filter = input.optString("filter", "all").trim().lowercase()
                val limit = input.optInt("limit", 30).coerceIn(1, 100)
                val offset = input.optInt("offset", 0).coerceAtLeast(0)
                val testActive = session.mode == PracticeMode.TEST && session.status == "active"
                val filteredItems = when (filter) {
                    "wrong" -> if (testActive) emptyList() else session.items.filter { it.isCorrect == 0 }
                    "unanswered" -> session.items.filter { it.answeredAt == null }
                    "answered" -> session.items.filter { it.answeredAt != null }
                    else -> session.items
                }
                val page = filteredItems.drop(offset).take(limit)
                JSONObject()
                    .put("session_id", session.sessionId)
                    .put("collection_id", session.collectionId)
                    .put("title", session.title)
                    .put("display_path", session.displayPath)
                    .put("mode", session.mode.wire)
                    .put("order_mode", session.orderMode.wire)
                    .put("status", session.status)
                    .put("total_questions", session.totalQuestions)
                    .put("answered_count", session.answeredCount)
                    .put("correct_count", session.correctCount ?: JSONObject.NULL)
                    .put("wrong_count", session.wrongCount ?: JSONObject.NULL)
                    .put("duration_ms", session.durationMs)
                    .put("last_position", session.lastPosition)
                    .put("test_secrecy_enforced", testActive)
                    .put("filtered_total", filteredItems.size)
                    .put("has_more", offset + page.size < filteredItems.size)
                    .put(
                        "items",
                        JSONArray(
                            page.map { slot ->
                                val q = if (testActive) {
                                    slot.question.copy(answer = null, normalizedAnswer = null, point = null, explanation = null)
                                } else slot.question
                                serializeQuestion(q)
                                    .put("session_position", slot.position)
                                    .put("submitted_answer", slot.submittedAnswer ?: JSONObject.NULL)
                                    .put("is_correct", if (testActive) JSONObject.NULL else (slot.isCorrect ?: JSONObject.NULL))
                                    .put("answered_at", slot.answeredAt ?: JSONObject.NULL)
                                    .put("is_favorite", slot.isFavorite)
                                    .put("is_wrong", if (testActive) false else slot.isWrong)
                                    .put("note", slot.note)
                            },
                        ),
                    )
            }

            "manage_practice_sessions" -> {
                val op = reqString(input, "operation").lowercase()
                when (op) {
                    "archive", "unarchive" -> {
                        val sessionId = reqString(input, "session_id")
                        val archived = op == "archive"
                        db.setSessionArchived(sessionId, archived)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("session_id", sessionId).put("archived", archived)
                    }
                    "archive_all" -> {
                        val statusFilter = input.optString("status", "all").trim().lowercase()
                        val count = db.archiveAllSessions(statusFilter)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("status_filter", statusFilter).put("archived_count", count)
                    }
                    "restore_all" -> {
                        val count = db.restoreAllArchivedSessions()
                        workspace.refreshAllSnapshot()
                        JSONObject().put("restored_count", count)
                    }
                    "delete_archived" -> {
                        val sessionId = input.optString("session_id").trim()
                        if (sessionId.isNotEmpty()) {
                            val removed = db.deleteArchivedSession(sessionId)
                            workspace.refreshAllSnapshot()
                            JSONObject().put("session_id", sessionId).put("removed", removed)
                        } else {
                            val count = db.clearAllArchivedSessions()
                            workspace.refreshAllSnapshot()
                            JSONObject().put("cleared_count", count)
                        }
                    }
                    else -> throw QbToolException("INVALID_ARGUMENT", "未知 manage_practice_sessions 操作：$op")
                }
            }

            "manage_folders_and_banks" -> {
                val op = reqString(input, "operation").lowercase()
                when (op) {
                    "rename_folder" -> {
                        val folderPath = reqString(input, "folder_path")
                        val newName = reqString(input, "new_name")
                        val updated = db.renameFolder(folderPath, newName)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("folder_path", folderPath).put("new_name", newName).put("updated_collections", updated)
                    }
                    "delete_folder" -> {
                        val folderPath = reqString(input, "folder_path")
                        val (cols, qs) = db.deleteFolder(folderPath)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("folder_path", folderPath).put("deleted_collections", cols).put("removed_unique_questions", qs)
                    }
                    "merge_collections" -> {
                        val sourceIds = parseStringArray(input.optJSONArray("source_collection_ids"))
                        val targetId = reqString(input, "target_collection_id")
                        checkArg(sourceIds.isNotEmpty(), "请提供非空 source_collection_ids")
                        val deleteSources = input.optBoolean("delete_sources", false)
                        val added = db.mergeCollections(sourceIds, targetId, deleteSources)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("target_collection_id", targetId).put("merged_questions", added).put("deleted_sources", deleteSources)
                    }
                    "list_import_runs" -> {
                        val runs = db.listImportRuns()
                        JSONObject()
                            .put("count", runs.size)
                            .put(
                                "runs",
                                JSONArray(
                                    runs.map { r ->
                                        JSONObject()
                                            .put("run_id", r.runId)
                                            .put("source_name", r.sourceName)
                                            .put("started_at", r.startedAt)
                                            .put("collection_count", r.collectionCount)
                                            .put("question_count", r.questionCount)
                                    },
                                ),
                            )
                    }
                    else -> throw QbToolException("INVALID_ARGUMENT", "未知 manage_folders_and_banks 操作：$op")
                }
            }

            "update_study_goals" -> {
                val cur = db.getTodaySummary().goals
                val qTarget = if (input.has("daily_question_target")) input.optInt("daily_question_target", cur.dailyQuestionTarget) else cur.dailyQuestionTarget
                val dTarget = if (input.has("daily_duration_target_minutes")) input.optInt("daily_duration_target_minutes", cur.dailyDurationTargetMinutes) else cur.dailyDurationTargetMinutes
                val clampedQ = qTarget.coerceIn(5, 1000)
                val clampedD = dTarget.coerceIn(5, 480)
                db.updateStudyGoals(clampedQ, clampedD)
                workspace.refreshAllSnapshot()
                JSONObject()
                    .put("daily_question_target", clampedQ)
                    .put("daily_duration_target_minutes", clampedD)
            }

            "build_vector_index" -> {
                val op = input.optString("operation", "start").trim().lowercase()
                when (op) {
                    "start" -> {
                        val baseUrl = db.getSetting("vector_base_url")
                        checkArg(baseUrl.isNotBlank(), "尚未配置语义嵌入服务，请先在「题库 → 设置 → 索引与搜索优化」配置 base_url 与模型")
                        workspace.startBuildVectorIndex()
                        val st = workspace.state.value.vectorStatus
                        JSONObject()
                            .put("started", true)
                            .put("indexed_count", st.indexedCount)
                            .put("total_questions", db.getCatalogStats().totalQuestions)
                            .put("message", "已触发后台并发构建语义向量索引，可随时通过 index_status 查询进度或暂停")
                    }
                    "pause" -> {
                        workspace.pauseBuildVectorIndex()
                        JSONObject().put("paused", true)
                    }
                    "cancel" -> {
                        workspace.cancelBuildVectorIndex()
                        JSONObject().put("cancelled", true)
                    }
                    "test" -> {
                        val baseUrl = db.getSetting("vector_base_url")
                        val apiKey = db.getSetting("vector_api_key")
                        val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
                        val (dims, latencyMs) = workspace.vectorIndex.testConnection(baseUrl, apiKey, model)
                        JSONObject()
                            .put("ok", true)
                            .put("model", model)
                            .put("dimensions", dims)
                            .put("latency_ms", latencyMs)
                    }
                    else -> throw QbToolException("INVALID_ARGUMENT", "operation 仅支持 start / pause / cancel / test")
                }
            }

            else -> throw QbToolException("INVALID_ARGUMENT", "未知 question_bank 操作：$action")
        }
    }

    private fun serializeQuestion(q: QuestionItem): JSONObject =
        JSONObject()
            .put("question_id", q.questionId)
            .put("occurrence_id", q.occurrenceId)
            .put("collection_id", q.collectionId)
            .put("collection_position", q.collectionPosition)
            .put("canonical_type", q.canonicalType)
            .put("raw_type", q.rawType)
            .put("type_label", q.typeLabel)
            .put("question_year", q.questionYear)
            .put("source_code", q.sourceCode)
            .put("stem", q.stem)
            .put(
                "options",
                JSONArray(
                    q.options.map { o ->
                        JSONObject().put("label", o.label).put("text", o.text)
                    },
                ),
            )
            .put("answer", q.answer)
            .put("point", q.point)
            .put("explanation", q.explanation)
            .put("source_count", q.sourceCount)
            .put("image_count", q.imageIds.size)
            .put(
                "groups",
                JSONArray(
                    q.groups.map { g ->
                        JSONObject()
                            .put("group_id", g.groupId)
                            .put("position", g.position)
                            .put("shared_stem", g.sharedStem)
                            .put("sub_stem", g.subStem)
                    },
                ),
            )
            .put(
                "sources",
                JSONArray(
                    q.sources.take(5).map { s ->
                        JSONObject()
                            .put("collection_id", s.collectionId)
                            .put("display_path", s.displayPath)
                            .put("title", s.title)
                            .put("collection_position", s.collectionPosition)
                            .put("occurrence_id", s.occurrenceId)
                    },
                ),
            )

    private fun parseStringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optString(i).trim().takeIf { it.isNotEmpty() }
        }
    }

    private fun reqString(obj: JSONObject, key: String): String {
        val v = obj.optString(key).trim()
        checkArg(v.isNotEmpty(), "缺少必填参数：$key")
        return v
    }

    private fun checkArg(condition: Boolean, message: String) {
        if (!condition) throw QbToolException("INVALID_ARGUMENT", message)
    }
}
