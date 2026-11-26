package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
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
                val includeSolution = input.optBoolean("include_solution", true)
                val exam = input.optString("exam").trim()
                val subject = input.optString("subject").trim()
                val fields = parseStringArray(input.optJSONArray("search_fields"))
                    .mapNotNull { SearchField.fromWire(it) }
                    .toSet()
                    .ifEmpty { SearchField.ALL }
                val types = parseStringArray(input.optJSONArray("question_types")).toSet()

                val items = when (mode) {
                    SearchMode.KEYWORD -> db.searchKeyword(
                        query = query,
                        limit = limit,
                        searchFields = fields,
                        questionTypes = types,
                        exam = exam,
                        subject = subject,
                        includeSolution = includeSolution,
                    )
                    SearchMode.SEMANTIC -> {
                        val baseUrl = db.getSetting("vector_base_url")
                        val apiKey = db.getSetting("vector_api_key")
                        val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
                        val hits = workspace.vectorIndex.searchSemantic(query, baseUrl, apiKey, model, limit = limit * 2)
                        val loaded = db.getQuestionsByIds(hits.map { it.first }, includeSolution = includeSolution)
                        if (types.isEmpty()) loaded.take(limit) else loaded.filter { it.typeLabel in types }.take(limit)
                    }
                    SearchMode.HYBRID -> {
                        val kw = db.searchKeyword(query, limit = limit * 2, searchFields = fields, questionTypes = types, exam = exam, subject = subject, includeSolution = includeSolution)
                        val baseUrl = db.getSetting("vector_base_url")
                        val status = workspace.vectorIndex.loadStatus(db.getCatalogStats().totalQuestions)
                        if (status.ready && baseUrl.isNotBlank()) {
                            val apiKey = db.getSetting("vector_api_key")
                            val model = db.getSetting("vector_model", "Qwen/Qwen3-Embedding-0.6B")
                            val sem = workspace.vectorIndex.searchSemantic(query, baseUrl, apiKey, model, limit = limit * 2)
                            val fused = workspace.vectorIndex.fuseRrf(kw.map { it.questionId }, sem.map { it.first }, limit = limit)
                            db.getQuestionsByIds(fused.map { it.first }, includeSolution = includeSolution)
                        } else kw.take(limit)
                    }
                }
                JSONObject()
                    .put("query", query)
                    .put("mode", mode.wire)
                    .put("count", items.size)
                    .put("results", JSONArray(items.map(::serializeQuestion)))
            }

            "get_question" -> {
                val occId = input.optLong("occurrence_id", 0L)
                val qId = input.optString("question_id").trim()
                val includeSolution = input.optBoolean("include_solution", true)
                checkArg(occId > 0L || qId.isNotEmpty(), "请提供 occurrence_id 或 question_id")
                val item = if (occId > 0L) {
                    db.getOccurrenceQuestions(listOf(occId), includeSolution = includeSolution).firstOrNull()
                } else {
                    db.getQuestionsByIds(listOf(qId), includeSolution = includeSolution).firstOrNull()
                } ?: throw QbToolException("NOT_FOUND", "找不到指定题目")
                val note = if (item.occurrenceId > 0L) {
                    db.listNotes(limit = 500).firstOrNull { it.occurrenceId == item.occurrenceId }?.body.orEmpty()
                } else ""
                serializeQuestion(item).put("note", note)
            }

            "sample_questions" -> {
                val count = input.optInt("count", 5).coerceIn(1, 50)
                val items = db.sampleQuestions(
                    count = count,
                    collectionId = input.optString("collection_id").trim(),
                    exam = input.optString("exam").trim(),
                    subject = input.optString("subject").trim(),
                    questionType = input.optString("question_type").trim(),
                    savedKind = input.optString("saved_kind").trim(),
                    includeSolution = input.optBoolean("include_solution", true),
                )
                JSONObject()
                    .put("count", items.size)
                    .put("questions", JSONArray(items.map(::serializeQuestion)))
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
                serializeQuestion(updated)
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
                    "remove_wrong" -> {
                        val occId = input.optLong("occurrence_id", 0L)
                        checkArg(occId > 0L, "需要有效的 occurrence_id")
                        db.removeStudyItem("wrong", occId)
                        workspace.refreshAllSnapshot()
                        JSONObject().put("occurrence_id", occId).put("removed", true)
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
