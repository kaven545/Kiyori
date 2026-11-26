package com.kiyori.feature.toolbox.screens.questionbank

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import org.json.JSONArray
import org.json.JSONObject

/**
 * 题库唯一持久化引擎：分离管理 `catalog.sqlite3`（规范题库、版本、来源文件、病例题组、题图与 FTS4 索引）
 * 与 `study_state.sqlite3`（练习会话、逐题进度、收藏、错题、私有笔记、学习目标、AI 对话与向量设置）。
 *
 * 重建或增量导入题库不会丢失任何个人学习记录；完全兼容 medical-web-server 导出的 catalog.sqlite3。
 */
class QuestionBankDatabase(
    val rootDir: File,
    private val driver: QbSqliteDriver = AndroidQbSqliteDriver,
) {
    val catalogFile: File get() = File(rootDir, "catalog.sqlite3")
    val stateFile: File get() = File(rootDir, "study_state.sqlite3")

    private val lock = ReentrantLock()
    @Volatile
    private var catalogConn: QbConnection? = null
    @Volatile
    private var stateConn: QbConnection? = null
    @Volatile
    private var cachedCollections: List<CollectionSummary>? = null

    private val studyZone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun ensureInitialized() = lock.withLock {
        rootDir.mkdirs()
        ensureCatalogOpen()
        ensureStateOpen()
    }

    fun close() = lock.withLock {
        runCatching { catalogConn?.close() }
        runCatching { stateConn?.close() }
        catalogConn = null
        stateConn = null
        cachedCollections = null
    }

    private fun ensureCatalogOpen(): QbConnection {
        catalogConn?.let { return it }
        val conn = driver.openReadWrite(catalogFile)
        conn.execSQL("PRAGMA foreign_keys = ON")
        runCatching { conn.execSQL("PRAGMA journal_mode = WAL") }
        runCatching { conn.execSQL("PRAGMA synchronous = NORMAL") }
        initCatalogSchema(conn)
        catalogConn = conn
        return conn
    }

    private fun ensureStateOpen(): QbConnection {
        stateConn?.let { return it }
        val conn = driver.openReadWrite(stateFile)
        conn.execSQL("PRAGMA foreign_keys = ON")
        runCatching { conn.execSQL("PRAGMA journal_mode = WAL") }
        runCatching { conn.execSQL("PRAGMA synchronous = NORMAL") }
        initStateSchema(conn)
        stateConn = conn
        return conn
    }

    private fun initCatalogSchema(conn: QbConnection) {
        val statements = listOf(
            "CREATE TABLE IF NOT EXISTS schema_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            """CREATE TABLE IF NOT EXISTS import_runs (
                run_id TEXT PRIMARY KEY,
                snapshot_id TEXT NOT NULL,
                schema_revision INTEGER NOT NULL,
                source_root TEXT NOT NULL,
                started_at TEXT NOT NULL,
                completed_at TEXT,
                status TEXT NOT NULL,
                stats_json TEXT NOT NULL DEFAULT '{}'
            )""",
            """CREATE TABLE IF NOT EXISTS source_files (
                source_file_id INTEGER PRIMARY KEY AUTOINCREMENT,
                run_id TEXT NOT NULL,
                relative_path TEXT NOT NULL UNIQUE,
                extension TEXT NOT NULL,
                sha256 TEXT NOT NULL,
                size_bytes INTEGER NOT NULL,
                exam TEXT NOT NULL DEFAULT '',
                collection_kind TEXT NOT NULL DEFAULT '',
                subject TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL DEFAULT '',
                year INTEGER
            )""",
            """CREATE TABLE IF NOT EXISTS collections (
                collection_id TEXT PRIMARY KEY,
                source_file_id INTEGER NOT NULL UNIQUE REFERENCES source_files(source_file_id) ON DELETE CASCADE,
                relative_path TEXT NOT NULL UNIQUE,
                extension TEXT NOT NULL,
                exam TEXT NOT NULL DEFAULT '',
                collection_kind TEXT NOT NULL DEFAULT '',
                subject TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL DEFAULT '',
                year INTEGER
            )""",
            """CREATE TABLE IF NOT EXISTS questions (
                question_id TEXT PRIMARY KEY,
                fingerprint TEXT NOT NULL UNIQUE,
                canonical_type TEXT NOT NULL,
                raw_type TEXT NOT NULL DEFAULT '',
                source_code TEXT NOT NULL DEFAULT '',
                stem TEXT NOT NULL,
                normalized_stem TEXT NOT NULL,
                answer TEXT NOT NULL DEFAULT '',
                normalized_answer TEXT NOT NULL DEFAULT '',
                point TEXT NOT NULL DEFAULT '',
                explanation TEXT NOT NULL DEFAULT '',
                canonical_version_id TEXT,
                quality_score INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS question_options (
                question_id TEXT NOT NULL REFERENCES questions(question_id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                label TEXT NOT NULL,
                text TEXT NOT NULL,
                normalized_text TEXT NOT NULL,
                PRIMARY KEY (question_id, position)
            )""",
            """CREATE TABLE IF NOT EXISTS question_versions (
                version_id TEXT PRIMARY KEY,
                question_id TEXT NOT NULL REFERENCES questions(question_id) ON DELETE CASCADE,
                raw_type TEXT NOT NULL DEFAULT '',
                source_code TEXT NOT NULL DEFAULT '',
                stem TEXT NOT NULL,
                options_json TEXT NOT NULL,
                answer TEXT NOT NULL DEFAULT '',
                normalized_answer TEXT NOT NULL DEFAULT '',
                point TEXT NOT NULL DEFAULT '',
                explanation TEXT NOT NULL DEFAULT '',
                quality_score INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE IF NOT EXISTS question_groups (
                group_id TEXT PRIMARY KEY,
                shared_stem TEXT NOT NULL,
                normalized_shared_stem TEXT NOT NULL UNIQUE
            )""",
            """CREATE TABLE IF NOT EXISTS question_group_members (
                group_id TEXT NOT NULL REFERENCES question_groups(group_id) ON DELETE CASCADE,
                question_id TEXT NOT NULL REFERENCES questions(question_id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                sub_stem TEXT NOT NULL,
                normalized_sub_stem TEXT NOT NULL,
                PRIMARY KEY (group_id, question_id)
            )""",
            """CREATE TABLE IF NOT EXISTS question_occurrences (
                occurrence_id INTEGER PRIMARY KEY AUTOINCREMENT,
                question_id TEXT NOT NULL REFERENCES questions(question_id) ON DELETE CASCADE,
                version_id TEXT NOT NULL REFERENCES question_versions(version_id) ON DELETE CASCADE,
                source_file_id INTEGER NOT NULL REFERENCES source_files(source_file_id) ON DELETE CASCADE,
                sheet_name TEXT NOT NULL,
                row_number INTEGER NOT NULL,
                position INTEGER NOT NULL,
                UNIQUE (source_file_id, sheet_name, row_number)
            )""",
            """CREATE TABLE IF NOT EXISTS collection_questions (
                collection_id TEXT NOT NULL REFERENCES collections(collection_id) ON DELETE CASCADE,
                occurrence_id INTEGER NOT NULL REFERENCES question_occurrences(occurrence_id) ON DELETE CASCADE,
                question_id TEXT NOT NULL REFERENCES questions(question_id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                PRIMARY KEY (collection_id, occurrence_id)
            )""",
            """CREATE TABLE IF NOT EXISTS data_conflicts (
                conflict_id TEXT PRIMARY KEY,
                question_id TEXT NOT NULL REFERENCES questions(question_id) ON DELETE CASCADE,
                canonical_version_id TEXT NOT NULL,
                observed_version_id TEXT NOT NULL,
                conflict_type TEXT NOT NULL,
                details_json TEXT NOT NULL DEFAULT '{}'
            )""",
            """CREATE TABLE IF NOT EXISTS catalog_images (
                image_id TEXT PRIMARY KEY,
                content BLOB NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS question_version_images (
                version_id TEXT NOT NULL REFERENCES question_versions(version_id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                image_id TEXT NOT NULL REFERENCES catalog_images(image_id) ON DELETE CASCADE,
                PRIMARY KEY (version_id, position)
            )""",
            "CREATE INDEX IF NOT EXISTS idx_source_files_path ON source_files(relative_path)",
            "CREATE INDEX IF NOT EXISTS idx_questions_type ON questions(canonical_type)",
            "CREATE INDEX IF NOT EXISTS idx_questions_stem ON questions(normalized_stem)",
            "CREATE INDEX IF NOT EXISTS idx_questions_source_code ON questions(source_code)",
            "CREATE INDEX IF NOT EXISTS idx_versions_question ON question_versions(question_id)",
            "CREATE INDEX IF NOT EXISTS idx_group_members_question ON question_group_members(question_id)",
            "CREATE INDEX IF NOT EXISTS idx_occurrences_question ON question_occurrences(question_id)",
            "CREATE INDEX IF NOT EXISTS idx_occurrences_source ON question_occurrences(source_file_id, position)",
            "CREATE INDEX IF NOT EXISTS idx_collection_questions_col ON collection_questions(collection_id, position)",
            "CREATE INDEX IF NOT EXISTS idx_collection_questions_q ON collection_questions(question_id)",
            """CREATE VIRTUAL TABLE IF NOT EXISTS question_fts4 USING fts4(
                question_id,
                stem_tokens,
                options_tokens,
                point_tokens,
                explanation_tokens,
                notindexed=question_id,
                tokenize=unicode61
            )""",
        )
        conn.inTransaction {
            statements.forEach { conn.execSQL(it) }
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('schema_revision', '2')")
        }
    }

    private fun initStateSchema(conn: QbConnection) {
        val statements = listOf(
            "CREATE TABLE IF NOT EXISTS study_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)",
            """CREATE TABLE IF NOT EXISTS study_goals (
                profile_id TEXT PRIMARY KEY,
                daily_question_target INTEGER NOT NULL DEFAULT 20,
                daily_duration_target_minutes INTEGER NOT NULL DEFAULT 30,
                updated_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS practice_sessions (
                session_id TEXT PRIMARY KEY,
                profile_id TEXT NOT NULL DEFAULT 'local',
                collection_id TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL DEFAULT '',
                display_path TEXT NOT NULL DEFAULT '',
                mode TEXT NOT NULL DEFAULT 'practice',
                order_mode TEXT NOT NULL DEFAULT 'sequential',
                filters_json TEXT NOT NULL DEFAULT '{}',
                total_questions INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'active',
                created_at TEXT NOT NULL,
                completed_at TEXT,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                saved_kind TEXT NOT NULL DEFAULT '',
                archived_at TEXT,
                last_position INTEGER NOT NULL DEFAULT 1,
                last_visited_at TEXT
            )""",
            """CREATE TABLE IF NOT EXISTS practice_session_questions (
                session_id TEXT NOT NULL REFERENCES practice_sessions(session_id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                question_id TEXT NOT NULL,
                occurrence_id INTEGER NOT NULL,
                collection_position INTEGER NOT NULL DEFAULT 0,
                submitted_answer TEXT,
                normalized_submitted_answer TEXT,
                is_correct INTEGER,
                answered_at TEXT,
                elapsed_ms INTEGER,
                PRIMARY KEY (session_id, position)
            )""",
            """CREATE TABLE IF NOT EXISTS question_progress (
                profile_id TEXT NOT NULL DEFAULT 'local',
                question_id TEXT NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0,
                correct_count INTEGER NOT NULL DEFAULT 0,
                wrong_count INTEGER NOT NULL DEFAULT 0,
                ungraded_count INTEGER NOT NULL DEFAULT 0,
                streak INTEGER NOT NULL DEFAULT 0,
                last_answer TEXT NOT NULL DEFAULT '',
                last_result INTEGER,
                last_seen_at TEXT NOT NULL,
                PRIMARY KEY (profile_id, question_id)
            )""",
            """CREATE TABLE IF NOT EXISTS collection_question_progress (
                profile_id TEXT NOT NULL DEFAULT 'local',
                collection_id TEXT NOT NULL,
                occurrence_id INTEGER NOT NULL,
                attempts INTEGER NOT NULL DEFAULT 0,
                correct_count INTEGER NOT NULL DEFAULT 0,
                wrong_count INTEGER NOT NULL DEFAULT 0,
                ungraded_count INTEGER NOT NULL DEFAULT 0,
                streak INTEGER NOT NULL DEFAULT 0,
                last_answer TEXT NOT NULL DEFAULT '',
                last_result INTEGER,
                last_seen_at TEXT NOT NULL,
                PRIMARY KEY (profile_id, collection_id, occurrence_id)
            )""",
            """CREATE TABLE IF NOT EXISTS study_items (
                profile_id TEXT NOT NULL DEFAULT 'local',
                kind TEXT NOT NULL CHECK (kind IN ('favorite', 'wrong')),
                item_key TEXT NOT NULL,
                occurrence_id INTEGER NOT NULL,
                question_id TEXT NOT NULL,
                collection_id TEXT NOT NULL DEFAULT '',
                relative_path TEXT NOT NULL DEFAULT '',
                wrong_count INTEGER NOT NULL DEFAULT 0,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                PRIMARY KEY (profile_id, kind, item_key)
            )""",
            """CREATE TABLE IF NOT EXISTS question_notes (
                profile_id TEXT NOT NULL DEFAULT 'local',
                occurrence_id INTEGER NOT NULL,
                question_id TEXT NOT NULL,
                body TEXT NOT NULL,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                PRIMARY KEY (profile_id, occurrence_id)
            )""",
            """CREATE TABLE IF NOT EXISTS ai_conversations (
                conversation_id TEXT PRIMARY KEY,
                profile_id TEXT NOT NULL DEFAULT 'local',
                title TEXT NOT NULL,
                context_occurrence_id INTEGER,
                context_collection_id TEXT,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS ai_messages (
                message_id TEXT PRIMARY KEY,
                conversation_id TEXT NOT NULL REFERENCES ai_conversations(conversation_id) ON DELETE CASCADE,
                role TEXT NOT NULL,
                content TEXT NOT NULL,
                citations_json TEXT NOT NULL DEFAULT '[]',
                created_at TEXT NOT NULL
            )""",
            """CREATE TABLE IF NOT EXISTS bank_settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )""",
            "CREATE INDEX IF NOT EXISTS idx_ps_history ON practice_sessions(profile_id, archived_at, status, created_at DESC)",
            "CREATE INDEX IF NOT EXISTS idx_psq_answered ON practice_session_questions(answered_at, session_id)",
            "CREATE INDEX IF NOT EXISTS idx_study_items_kind ON study_items(profile_id, kind, relative_path, occurrence_id)",
            "CREATE INDEX IF NOT EXISTS idx_cqp_col ON collection_question_progress(profile_id, collection_id)",
            "CREATE INDEX IF NOT EXISTS idx_notes_updated ON question_notes(profile_id, updated_at DESC)",
            "CREATE INDEX IF NOT EXISTS idx_ai_msg_conv ON ai_messages(conversation_id, created_at ASC)",
        )
        conn.inTransaction {
            statements.forEach { conn.execSQL(it) }
            conn.execSQL("INSERT OR REPLACE INTO study_meta(key, value) VALUES ('schema_revision', '7')")
        }
    }

    // ==================== Catalog Stats & Images ====================

    fun getCatalogStats(): CatalogStats = lock.withLock {
        val conn = ensureCatalogOpen()
        val totalQuestions = conn.queryLong("SELECT COUNT(*) FROM questions").toInt()
        val totalOccurrences = conn.queryLong("SELECT COUNT(*) FROM question_occurrences").toInt()
        val totalVersions = conn.queryLong("SELECT COUNT(*) FROM question_versions").toInt()
        val totalCollections = conn.queryLong("SELECT COUNT(*) FROM collections").toInt()
        val totalGroups = conn.queryLong("SELECT COUNT(*) FROM question_groups").toInt()
        val totalConflicts = conn.queryLong("SELECT COUNT(*) FROM data_conflicts").toInt()
        val totalImages = conn.queryLong("SELECT COUNT(*) FROM catalog_images").toInt()

        val byTypeRaw = linkedMapOf<String, Int>()
        conn.rawQuery(
            "SELECT raw_type, canonical_type, COUNT(*) FROM questions GROUP BY raw_type, canonical_type",
        ).use { c ->
            while (c.moveToNext()) {
                val label = QuestionBankOrdering.questionTypeLabel(c.getString(0), c.getString(1))
                byTypeRaw[label] = (byTypeRaw[label] ?: 0) + c.getInt(2)
            }
        }
        val byType = byTypeRaw.entries
            .sortedBy { QuestionBankOrdering.questionTypeOrder(it.key, it.key) }
            .associate { it.key to it.value }

        val byExam = linkedMapOf<String, Int>()
        conn.rawQuery(
            """SELECT sf.exam, COUNT(DISTINCT qo.question_id)
               FROM question_occurrences qo
               JOIN source_files sf ON sf.source_file_id = qo.source_file_id
               GROUP BY sf.exam""",
        ).use { c ->
            while (c.moveToNext()) {
                val exam = c.getString(0).orEmpty().ifBlank { "未分类" }
                byExam[exam] = c.getInt(1)
            }
        }
        CatalogStats(
            totalQuestions = totalQuestions,
            totalOccurrences = totalOccurrences,
            totalVersions = totalVersions,
            totalCollections = totalCollections,
            totalGroups = totalGroups,
            totalConflicts = totalConflicts,
            totalImages = totalImages,
            byQuestionType = byType,
            byExam = byExam,
        )
    }

    fun getImageBytes(imageId: String): ByteArray? = lock.withLock {
        val conn = ensureCatalogOpen()
        conn.rawQuery("SELECT content FROM catalog_images WHERE image_id = ?", arrayOf(imageId)).use { c ->
            if (c.moveToNext()) c.getBlob(0) else null
        }
    }

    fun storeImageBytes(bytes: ByteArray): String = lock.withLock {
        val conn = ensureCatalogOpen()
        val imageId = QuestionBankNormalizer.sha256Hex(bytes)
        conn.inTransaction {
            conn.execSQL(
                "INSERT OR IGNORE INTO catalog_images(image_id, content) VALUES (?, ?)",
                arrayOf(imageId, bytes),
            )
        }
        imageId
    }

    // ==================== Library Browsing ====================

    fun listAllCollections(): List<CollectionSummary> = lock.withLock {
        cachedCollections?.let { return@withLock it }
        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()

        val progressMap = mutableMapOf<String, Triple<Int, Int, Int>>()
        state.rawQuery(
            """SELECT collection_id,
                      COUNT(*) AS answered,
                      SUM(CASE WHEN last_result = 1 THEN 1 ELSE 0 END) AS correct,
                      SUM(CASE WHEN last_result = 0 THEN 1 ELSE 0 END) AS wrong
               FROM collection_question_progress
               WHERE profile_id = ?
               GROUP BY collection_id""",
            arrayOf(PROFILE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                progressMap[c.getString(0).orEmpty()] = Triple(c.getInt(1), c.getInt(2), c.getInt(3))
            }
        }

        val list = mutableListOf<CollectionSummary>()
        conn.rawQuery(
            """SELECT c.collection_id, c.relative_path, c.extension, c.exam,
                      c.collection_kind, c.subject, c.title, c.year,
                      COUNT(cq.occurrence_id) AS q_count
               FROM collections c
               LEFT JOIN collection_questions cq ON cq.collection_id = c.collection_id
               GROUP BY c.collection_id""",
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0).orEmpty()
                val rel = c.getString(1).orEmpty()
                val ext = c.getString(2).orEmpty()
                val exam = c.getString(3).orEmpty()
                val kind = c.getString(4).orEmpty()
                val subject = c.getString(5).orEmpty()
                val title = c.getString(6).orEmpty().ifBlank { rel.substringAfterLast('/').substringBeforeLast('.') }
                val year = if (c.isNull(7)) null else c.getInt(7)
                val qCount = c.getInt(8)
                val prog = progressMap[id]
                list += CollectionSummary(
                    collectionId = id,
                    relativePath = rel,
                    displayPath = QuestionBankOrdering.displayLibraryPath(rel),
                    title = QuestionBankOrdering.displayCollectionName(title),
                    exam = exam,
                    collectionKind = kind,
                    subject = subject,
                    extension = ext,
                    year = year,
                    questionCount = qCount,
                    answeredCount = prog?.first ?: 0,
                    correctCount = prog?.second ?: 0,
                    wrongCount = prog?.third ?: 0,
                )
            }
        }
        cachedCollections = list
        list
    }

    fun invalidateCollectionCache() = lock.withLock {
        cachedCollections = null
    }

    fun browseLibrary(parentPath: String = ""): List<LibraryEntry> {
        val normalizedParent = QuestionBankOrdering.normalizeLibraryParent(parentPath)
        val collections = listAllCollections()
        val folders = linkedMapOf<String, MutableList<CollectionSummary>>()
        val files = mutableListOf<LibraryEntry>()

        for (col in collections) {
            val dp = col.displayPath.trim('/')
            val rel = if (normalizedParent.isEmpty()) {
                dp
            } else {
                val prefix = "$normalizedParent/"
                if (!dp.startsWith(prefix)) continue
                dp.removePrefix(prefix)
            }
            if (rel.isEmpty()) continue
            val slash = rel.indexOf('/')
            if (slash >= 0) {
                val childName = rel.substring(0, slash)
                folders.getOrPut(childName) { mutableListOf() }.add(col)
            } else {
                files += LibraryEntry(
                    name = QuestionBankOrdering.displayCollectionName(rel),
                    path = dp,
                    isFolder = false,
                    collectionId = col.collectionId,
                    questionCount = col.questionCount,
                    answeredCount = col.answeredCount,
                    wrongCount = col.wrongCount,
                    collectionCount = 1,
                    extension = col.extension,
                    rawRelativePath = col.relativePath,
                    year = col.year,
                )
            }
        }

        val folderEntries = folders.map { (name, items) ->
            val path = if (normalizedParent.isEmpty()) name else "$normalizedParent/$name"
            LibraryEntry(
                name = name,
                path = path,
                isFolder = true,
                questionCount = items.sumOf { it.questionCount },
                answeredCount = items.sumOf { it.answeredCount },
                wrongCount = items.sumOf { it.wrongCount },
                collectionCount = items.size,
            )
        }
        return QuestionBankOrdering.sortLibraryEntries(folderEntries, normalizedParent) +
            QuestionBankOrdering.sortLibraryEntries(files, normalizedParent)
    }

    fun browseLibraryTree(parentPath: String = "", maxDepth: Int = 3): List<LibraryTreeNode> {
        fun build(path: String, depth: Int): List<LibraryTreeNode> {
            val entries = browseLibrary(path)
            return entries.map { entry ->
                val children = if (entry.isFolder && depth < maxDepth) build(entry.path, depth + 1) else emptyList()
                LibraryTreeNode(
                    name = entry.name,
                    path = entry.path,
                    isFolder = entry.isFolder,
                    collectionId = entry.collectionId,
                    questionCount = entry.questionCount,
                    collectionCount = entry.collectionCount,
                    children = children,
                )
            }
        }
        return build(parentPath, 1)
    }

    // ==================== Collection Outline & Single-Collection Progress ====================

    fun getCollectionOutline(
        collectionId: String,
        savedKind: String = "",
    ): CollectionOutline? = lock.withLock {
        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()
        val col = listAllCollections().firstOrNull { it.collectionId == collectionId } ?: return@withLock null

        val savedOccurrences: Set<Long>? = if (savedKind == "favorite" || savedKind == "wrong") {
            val set = linkedSetOf<Long>()
            state.rawQuery(
                "SELECT occurrence_id FROM study_items WHERE profile_id = ? AND kind = ? AND collection_id = ?",
                arrayOf(PROFILE_ID, savedKind, collectionId),
            ).use { c -> while (c.moveToNext()) set += c.getLong(0) }
            set
        } else null

        val favSet = hashSetOf<Long>()
        val wrongSet = hashSetOf<Long>()
        state.rawQuery(
            "SELECT kind, occurrence_id FROM study_items WHERE profile_id = ? AND collection_id = ?",
            arrayOf(PROFILE_ID, collectionId),
        ).use { c ->
            while (c.moveToNext()) {
                when (c.getString(0)) {
                    "favorite" -> favSet += c.getLong(1)
                    "wrong" -> wrongSet += c.getLong(1)
                }
            }
        }

        val progMap = hashMapOf<Long, Pair<Int, Int?>>()
        state.rawQuery(
            "SELECT occurrence_id, attempts, last_result FROM collection_question_progress WHERE profile_id = ? AND collection_id = ?",
            arrayOf(PROFILE_ID, collectionId),
        ).use { c ->
            while (c.moveToNext()) {
                val occId = c.getLong(0)
                val attempts = c.getInt(1)
                val lastRes = if (c.isNull(2)) null else c.getInt(2)
                progMap[occId] = attempts to lastRes
            }
        }

        val slots = mutableListOf<OutlineQuestionSlot>()
        conn.rawQuery(
            """SELECT cq.occurrence_id, cq.question_id, cq.position,
                      q.canonical_type, qv.raw_type, qv.source_code, sf.year
               FROM collection_questions cq
               JOIN question_occurrences qo ON qo.occurrence_id = cq.occurrence_id
               JOIN questions q ON q.question_id = cq.question_id
               JOIN question_versions qv ON qv.version_id = qo.version_id
               JOIN source_files sf ON sf.source_file_id = qo.source_file_id
               WHERE cq.collection_id = ?
               ORDER BY cq.position ASC, cq.occurrence_id ASC""",
            arrayOf(collectionId),
        ).use { c ->
            while (c.moveToNext()) {
                val occId = c.getLong(0)
                if (savedOccurrences != null && occId !in savedOccurrences) continue
                val qId = c.getString(1).orEmpty()
                val pos = c.getInt(2)
                val canonical = c.getString(3).orEmpty()
                val rawType = c.getString(4).orEmpty()
                val sourceCode = c.getString(5).orEmpty()
                val fileYear = if (c.isNull(6)) null else c.getInt(6)
                val prog = progMap[occId]
                slots += OutlineQuestionSlot(
                    occurrenceId = occId,
                    questionId = qId,
                    collectionPosition = pos,
                    typeLabel = QuestionBankOrdering.questionTypeLabel(rawType, canonical),
                    canonicalType = canonical,
                    typeOrder = QuestionBankOrdering.questionTypeOrder(rawType, canonical),
                    questionYear = QuestionBankOrdering.questionYear(sourceCode, fileYear),
                    sourceCode = sourceCode,
                    attempts = prog?.first ?: 0,
                    lastResult = prog?.second,
                    isFavorite = occId in favSet,
                    isWrong = occId in wrongSet,
                )
            }
        }

        var activeSessionId: String? = null
        var activeSessionMode: PracticeMode? = null
        state.rawQuery(
            """SELECT session_id, mode FROM practice_sessions
               WHERE profile_id = ? AND collection_id = ? AND saved_kind = ?
                 AND status = 'active' AND archived_at IS NULL
               ORDER BY created_at DESC LIMIT 1""",
            arrayOf(PROFILE_ID, collectionId, savedKind),
        ).use { c ->
            if (c.moveToNext()) {
                activeSessionId = c.getString(0)
                activeSessionMode = PracticeMode.fromWire(c.getString(1))
            }
        }

        val answered = slots.count { it.attempts > 0 }
        val correct = slots.count { it.lastResult == 1 }
        val wrong = slots.count { it.lastResult == 0 }
        CollectionOutline(
            collection = col,
            items = slots,
            answeredCount = answered,
            correctCount = correct,
            wrongCount = wrong,
            unansweredCount = (slots.size - answered).coerceAtLeast(0),
            activeSessionId = activeSessionId,
            activeSessionMode = activeSessionMode,
            savedKind = savedKind,
        )
    }

    /** 重置当前题集的刷题状态投影；不删除历史试卷、收藏、错题或笔记。 */
    fun resetCollectionProgress(collectionId: String) = lock.withLock {
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL(
                "DELETE FROM collection_question_progress WHERE profile_id = ? AND collection_id = ?",
                arrayOf(PROFILE_ID, collectionId),
            )
        }
        cachedCollections = null
    }

    // ==================== Question Loading ====================

    fun getOccurrenceQuestions(
        occurrenceIds: List<Long>,
        includeSolution: Boolean = true,
    ): List<QuestionItem> = lock.withLock {
        if (occurrenceIds.isEmpty()) return@withLock emptyList()
        val conn = ensureCatalogOpen()
        val byOcc = HashMap<Long, QuestionItem>(occurrenceIds.size)

        occurrenceIds.chunked(400).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.map { it.toString() }.toTypedArray()
            val qIds = LinkedHashSet<String>()
            val versionIds = LinkedHashSet<String>()

            data class RawRow(
                val occurrenceId: Long,
                val questionId: String,
                val versionId: String,
                val sheetName: String,
                val rowNumber: Int,
                val canonicalType: String,
                val rawType: String,
                val sourceCode: String,
                val stem: String,
                val optionsJson: String,
                val answer: String,
                val normalizedAnswer: String,
                val point: String,
                val explanation: String,
                val relativePath: String,
                val exam: String,
                val collectionKind: String,
                val subject: String,
                val title: String,
                val year: Int?,
                val collectionId: String,
                val collectionPosition: Int,
                val sourceCount: Int,
            )

            val rows = mutableListOf<RawRow>()
            conn.rawQuery(
                """SELECT qo.occurrence_id, qo.question_id, qo.version_id,
                          qo.sheet_name, qo.row_number,
                          q.canonical_type, qv.raw_type, qv.source_code, qv.stem,
                          qv.options_json, qv.answer, qv.normalized_answer, qv.point, qv.explanation,
                          sf.relative_path, sf.exam, sf.collection_kind, sf.subject, sf.title, sf.year,
                          COALESCE(cq.collection_id, ''), COALESCE(cq.position, qo.position),
                          (SELECT COUNT(*) FROM question_occurrences all_qo WHERE all_qo.question_id = qo.question_id)
                   FROM question_occurrences qo
                   JOIN questions q ON q.question_id = qo.question_id
                   JOIN question_versions qv ON qv.version_id = qo.version_id
                   JOIN source_files sf ON sf.source_file_id = qo.source_file_id
                   LEFT JOIN collection_questions cq ON cq.occurrence_id = qo.occurrence_id
                   WHERE qo.occurrence_id IN ($placeholders)""",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    val row = RawRow(
                        occurrenceId = c.getLong(0),
                        questionId = c.getString(1).orEmpty(),
                        versionId = c.getString(2).orEmpty(),
                        sheetName = c.getString(3).orEmpty(),
                        rowNumber = c.getInt(4),
                        canonicalType = c.getString(5).orEmpty(),
                        rawType = c.getString(6).orEmpty(),
                        sourceCode = c.getString(7).orEmpty(),
                        stem = c.getString(8).orEmpty(),
                        optionsJson = c.getString(9).orEmpty(),
                        answer = c.getString(10).orEmpty(),
                        normalizedAnswer = c.getString(11).orEmpty(),
                        point = c.getString(12).orEmpty(),
                        explanation = c.getString(13).orEmpty(),
                        relativePath = c.getString(14).orEmpty(),
                        exam = c.getString(15).orEmpty(),
                        collectionKind = c.getString(16).orEmpty(),
                        subject = c.getString(17).orEmpty(),
                        title = c.getString(18).orEmpty(),
                        year = if (c.isNull(19)) null else c.getInt(19),
                        collectionId = c.getString(20).orEmpty(),
                        collectionPosition = c.getInt(21),
                        sourceCount = c.getInt(22),
                    )
                    rows += row
                    qIds += row.questionId
                    versionIds += row.versionId
                }
            }

            val groupMap = loadGroupsForQuestions(conn, qIds)
            val imageMap = loadImagesForVersions(conn, versionIds)

            for (row in rows) {
                val options = parseOptionsJson(row.optionsJson)
                val source = QuestionSourceRef(
                    collectionId = row.collectionId,
                    relativePath = row.relativePath,
                    displayPath = QuestionBankOrdering.displayLibraryPath(row.relativePath),
                    exam = row.exam,
                    collectionKind = row.collectionKind,
                    subject = row.subject,
                    title = QuestionBankOrdering.displayCollectionName(row.title),
                    year = row.year,
                    sheetName = row.sheetName,
                    rowNumber = row.rowNumber,
                    collectionPosition = row.collectionPosition,
                    occurrenceId = row.occurrenceId,
                )
                byOcc[row.occurrenceId] = QuestionItem(
                    questionId = row.questionId,
                    occurrenceId = row.occurrenceId,
                    versionId = row.versionId,
                    canonicalType = row.canonicalType,
                    rawType = row.rawType,
                    typeLabel = QuestionBankOrdering.questionTypeLabel(row.rawType, row.canonicalType),
                    typeOrder = QuestionBankOrdering.questionTypeOrder(row.rawType, row.canonicalType),
                    questionYear = QuestionBankOrdering.questionYear(row.sourceCode, row.year),
                    sourceCode = row.sourceCode,
                    stem = row.stem,
                    options = options,
                    answer = if (includeSolution) row.answer else null,
                    normalizedAnswer = if (includeSolution) row.normalizedAnswer else null,
                    point = if (includeSolution) row.point else null,
                    explanation = if (includeSolution) row.explanation else null,
                    imageIds = imageMap[row.versionId].orEmpty(),
                    groups = groupMap[row.questionId].orEmpty(),
                    sources = listOf(source),
                    sourceCount = row.sourceCount,
                    collectionId = row.collectionId,
                    collectionPosition = row.collectionPosition,
                    matchScore = 1.0,
                    matchKind = "occurrence",
                )
            }
        }
        occurrenceIds.mapNotNull { byOcc[it] }
    }

    fun getQuestionsByIds(
        questionIds: List<String>,
        includeSolution: Boolean = true,
        scores: Map<String, Pair<Double, String>> = emptyMap(),
    ): List<QuestionItem> = lock.withLock {
        if (questionIds.isEmpty()) return@withLock emptyList()
        val conn = ensureCatalogOpen()
        val byId = HashMap<String, QuestionItem>(questionIds.size)

        questionIds.distinct().chunked(400).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val args = chunk.toTypedArray()

            val optionsMap = hashMapOf<String, MutableList<QuestionOption>>()
            conn.rawQuery(
                "SELECT question_id, position, label, text FROM question_options WHERE question_id IN ($placeholders) ORDER BY question_id, position",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    optionsMap.getOrPut(c.getString(0).orEmpty()) { mutableListOf() }.add(
                        QuestionOption(c.getInt(1), c.getString(2).orEmpty(), c.getString(3).orEmpty()),
                    )
                }
            }

            val sourcesMap = hashMapOf<String, MutableList<QuestionSourceRef>>()
            conn.rawQuery(
                """SELECT qo.question_id, qo.occurrence_id, qo.sheet_name, qo.row_number,
                          COALESCE(cq.collection_id, ''), COALESCE(cq.position, qo.position),
                          sf.relative_path, sf.exam, sf.collection_kind, sf.subject, sf.title, sf.year
                   FROM question_occurrences qo
                   JOIN source_files sf ON sf.source_file_id = qo.source_file_id
                   LEFT JOIN collection_questions cq ON cq.occurrence_id = qo.occurrence_id
                   WHERE qo.question_id IN ($placeholders)
                   ORDER BY qo.occurrence_id ASC""",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    val qId = c.getString(0).orEmpty()
                    val rel = c.getString(6).orEmpty()
                    sourcesMap.getOrPut(qId) { mutableListOf() }.add(
                        QuestionSourceRef(
                            collectionId = c.getString(4).orEmpty(),
                            relativePath = rel,
                            displayPath = QuestionBankOrdering.displayLibraryPath(rel),
                            exam = c.getString(7).orEmpty(),
                            collectionKind = c.getString(8).orEmpty(),
                            subject = c.getString(9).orEmpty(),
                            title = QuestionBankOrdering.displayCollectionName(c.getString(10).orEmpty()),
                            year = if (c.isNull(11)) null else c.getInt(11),
                            sheetName = c.getString(2).orEmpty(),
                            rowNumber = c.getInt(3),
                            collectionPosition = c.getInt(5),
                            occurrenceId = c.getLong(1),
                        ),
                    )
                }
            }

            val groupMap = loadGroupsForQuestions(conn, chunk.toSet())
            val canonicalVersions = hashSetOf<String>()
            data class QRow(
                val questionId: String,
                val canonicalType: String,
                val rawType: String,
                val sourceCode: String,
                val stem: String,
                val answer: String,
                val normalizedAnswer: String,
                val point: String,
                val explanation: String,
                val versionId: String,
            )
            val qRows = mutableListOf<QRow>()
            conn.rawQuery(
                """SELECT question_id, canonical_type, raw_type, source_code, stem,
                          answer, normalized_answer, point, explanation, COALESCE(canonical_version_id, '')
                   FROM questions WHERE question_id IN ($placeholders)""",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    val vId = c.getString(9).orEmpty()
                    if (vId.isNotEmpty()) canonicalVersions += vId
                    qRows += QRow(
                        questionId = c.getString(0).orEmpty(),
                        canonicalType = c.getString(1).orEmpty(),
                        rawType = c.getString(2).orEmpty(),
                        sourceCode = c.getString(3).orEmpty(),
                        stem = c.getString(4).orEmpty(),
                        answer = c.getString(5).orEmpty(),
                        normalizedAnswer = c.getString(6).orEmpty(),
                        point = c.getString(7).orEmpty(),
                        explanation = c.getString(8).orEmpty(),
                        versionId = vId,
                    )
                }
            }
            val imageMap = loadImagesForVersions(conn, canonicalVersions)

            for (r in qRows) {
                val sources = sourcesMap[r.questionId].orEmpty()
                val firstSource = sources.firstOrNull()
                val scorePair = scores[r.questionId]
                byId[r.questionId] = QuestionItem(
                    questionId = r.questionId,
                    occurrenceId = firstSource?.occurrenceId ?: 0L,
                    versionId = r.versionId,
                    canonicalType = r.canonicalType,
                    rawType = r.rawType,
                    typeLabel = QuestionBankOrdering.questionTypeLabel(r.rawType, r.canonicalType),
                    typeOrder = QuestionBankOrdering.questionTypeOrder(r.rawType, r.canonicalType),
                    questionYear = QuestionBankOrdering.questionYear(r.sourceCode, firstSource?.year),
                    sourceCode = r.sourceCode,
                    stem = r.stem,
                    options = optionsMap[r.questionId].orEmpty(),
                    answer = if (includeSolution) r.answer else null,
                    normalizedAnswer = if (includeSolution) r.normalizedAnswer else null,
                    point = if (includeSolution) r.point else null,
                    explanation = if (includeSolution) r.explanation else null,
                    imageIds = imageMap[r.versionId].orEmpty(),
                    groups = groupMap[r.questionId].orEmpty(),
                    sources = sources.take(8),
                    sourceCount = sources.size,
                    collectionId = firstSource?.collectionId.orEmpty(),
                    collectionPosition = firstSource?.collectionPosition ?: 0,
                    matchScore = scorePair?.first ?: 1.0,
                    matchKind = scorePair?.second ?: "id",
                )
            }
        }
        questionIds.mapNotNull { byId[it] }
    }

    // ==================== Search (Keyword FTS4 + Exact + SourceCode + Filters) ====================

    fun searchKeyword(
        query: String,
        limit: Int = 20,
        searchFields: Set<SearchField> = SearchField.ALL,
        questionTypes: Set<String> = emptySet(),
        exam: String = "",
        subject: String = "",
        includeSolution: Boolean = true,
    ): List<QuestionItem> = lock.withLock {
        val cleaned = QuestionBankNormalizer.displayText(query)
        if (cleaned.isEmpty()) return@withLock emptyList()
        val safeLimit = limit.coerceIn(1, 100)
        val activeFields = searchFields.ifEmpty { SearchField.ALL }
        val conn = ensureCatalogOpen()

        val extracted = QuestionBankNormalizer.extractSourceCode(cleaned)
        val querySourceCode = extracted.sourceCode.ifEmpty {
            if (Regex("^[A-Za-z0-9][A-Za-z0-9-]{2,199}$").matches(cleaned)) cleaned.uppercase() else ""
        }
        val queryBody = extracted.stem.ifEmpty { cleaned }
        val normalizedQuery = QuestionBankNormalizer.keyText(queryBody)

        val candidates = LinkedHashMap<String, Pair<Double, String>>()
        fun addCandidate(qId: String, score: Double, kind: String) {
            if (qId !in candidates) candidates[qId] = score to kind
        }

        val (filterSql, filterArgs) = buildQuestionFilterSql(exam, subject)

        // 1. Exact stem match
        if (SearchField.STEM in activeFields && normalizedQuery.isNotEmpty()) {
            conn.rawQuery(
                "SELECT q.question_id FROM questions q WHERE q.normalized_stem = ? $filterSql LIMIT ?",
                arrayOf(normalizedQuery, *filterArgs.toTypedArray(), safeLimit.toString()),
            ).use { c -> while (c.moveToNext()) addCandidate(c.getString(0).orEmpty(), 1.0, "exact") }
        }

        // 2. Source code exact/prefix match
        if (SearchField.STEM in activeFields && querySourceCode.isNotEmpty()) {
            conn.rawQuery(
                """SELECT DISTINCT qo.question_id FROM question_occurrences qo
                   JOIN question_versions qv ON qv.version_id = qo.version_id
                   JOIN questions q ON q.question_id = qo.question_id
                   WHERE (UPPER(qv.source_code) = ? OR UPPER(q.source_code) = ?) $filterSql
                   LIMIT ?""",
                arrayOf(querySourceCode, querySourceCode, *filterArgs.toTypedArray(), safeLimit.toString()),
            ).use { c -> while (c.moveToNext()) addCandidate(c.getString(0).orEmpty(), 0.98, "source_code") }
        }

        // 3. FTS4 CJK-bigram search across selected fields
        val ftsTokens = QuestionBankNormalizer.buildFtsQueryTokens(queryBody)
        val ftsColumns = buildList {
            if (SearchField.STEM in activeFields) {
                add("stem_tokens")
                add("options_tokens")
            }
            if (SearchField.POINT in activeFields) add("point_tokens")
            if (SearchField.EXPLANATION in activeFields) add("explanation_tokens")
        }
        if (ftsTokens.isNotEmpty() && ftsColumns.isNotEmpty() && candidates.size < safeLimit * 3) {
            val escapedTokens = ftsTokens.map { tok -> "\"${tok.replace("\"", "")}\"" }
            val joined = escapedTokens.joinToString(" ")
            val matchExpr = if (ftsColumns.size == 4) {
                joined
            } else {
                ftsColumns.joinToString(" OR ") { col ->
                    escapedTokens.joinToString(" ") { "$col:$it" }
                }
            }
            runCatching {
                conn.rawQuery(
                    """SELECT q.question_id FROM question_fts4 f
                       JOIN questions q ON q.question_id = f.question_id
                       WHERE question_fts4 MATCH ? $filterSql
                       LIMIT ?""",
                    arrayOf(matchExpr, *filterArgs.toTypedArray(), (safeLimit * 5).coerceAtLeast(80).toString()),
                ).use { c ->
                    var rank = 0
                    while (c.moveToNext()) {
                        rank++
                        addCandidate(c.getString(0).orEmpty(), 0.85 / (1.0 + rank * 0.04), "fts")
                    }
                }
            }
        }

        // 4. Answer field / short-query LIKE fallback
        val needLikeFallback = SearchField.ANSWER in activeFields || ftsTokens.isEmpty() || candidates.size < safeLimit
        if (needLikeFallback) {
            val likePattern = "%$queryBody%"
            val likeClauses = mutableListOf<String>()
            val likeArgs = mutableListOf<String>()
            if (SearchField.STEM in activeFields && candidates.size < safeLimit) {
                likeClauses += "(q.stem LIKE ? OR EXISTS (SELECT 1 FROM question_options o WHERE o.question_id = q.question_id AND o.text LIKE ?))"
                likeArgs += likePattern
                likeArgs += likePattern
            }
            if (SearchField.ANSWER in activeFields) {
                likeClauses += "(q.answer LIKE ? OR q.normalized_answer LIKE ?)"
                likeArgs += likePattern
                likeArgs += "%${normalizedQuery.uppercase()}%"
            }
            if (SearchField.POINT in activeFields && candidates.size < safeLimit) {
                likeClauses += "q.point LIKE ?"
                likeArgs += likePattern
            }
            if (SearchField.EXPLANATION in activeFields && candidates.size < safeLimit) {
                likeClauses += "q.explanation LIKE ?"
                likeArgs += likePattern
            }
            if (likeClauses.isNotEmpty()) {
                conn.rawQuery(
                    """SELECT q.question_id FROM questions q
                       WHERE (${likeClauses.joinToString(" OR ")}) $filterSql
                       LIMIT ?""",
                    arrayOf(*likeArgs.toTypedArray(), *filterArgs.toTypedArray(), (safeLimit * 4).coerceAtLeast(60).toString()),
                ).use { c ->
                    while (c.moveToNext()) {
                        addCandidate(c.getString(0).orEmpty(), 0.55, "contains")
                    }
                }
            }
        }

        // Apply exact questionTypes filter (matching normalized type_label)
        val filteredIds = if (questionTypes.isEmpty()) {
            candidates.keys.take(safeLimit)
        } else {
            val normalizedTargets = questionTypes.map { QuestionBankOrdering.questionTypeLabel(it, it) }.toSet()
            val candidateList = candidates.keys.toList()
            val matched = mutableListOf<String>()
            candidateList.chunked(400).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                val allowed = hashSetOf<String>()
                conn.rawQuery(
                    "SELECT question_id, raw_type, canonical_type FROM questions WHERE question_id IN ($ph)",
                    chunk.toTypedArray(),
                ).use { c ->
                    while (c.moveToNext()) {
                        val label = QuestionBankOrdering.questionTypeLabel(c.getString(1), c.getString(2))
                        if (label in normalizedTargets) allowed += c.getString(0).orEmpty()
                    }
                }
                chunk.filter { it in allowed }.forEach(matched::add)
            }
            matched.take(safeLimit)
        }

        getQuestionsByIds(filteredIds, includeSolution = includeSolution, scores = candidates)
    }

    fun sampleQuestions(
        count: Int = 10,
        collectionId: String = "",
        exam: String = "",
        subject: String = "",
        questionType: String = "",
        savedKind: String = "",
        includeSolution: Boolean = true,
    ): List<QuestionItem> = lock.withLock {
        val safeCount = count.coerceIn(1, 100)
        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()

        if (savedKind == "favorite" || savedKind == "wrong") {
            val occIds = mutableListOf<Long>()
            state.rawQuery(
                "SELECT occurrence_id FROM study_items WHERE profile_id = ? AND kind = ? ORDER BY RANDOM() LIMIT ?",
                arrayOf(PROFILE_ID, savedKind, safeCount.toString()),
            ).use { c -> while (c.moveToNext()) occIds += c.getLong(0) }
            return@withLock getOccurrenceQuestions(occIds, includeSolution = includeSolution)
        }

        val (filterSql, filterArgs) = buildQuestionFilterSql(exam, subject)
        val qIds = mutableListOf<String>()
        val sql = if (collectionId.isNotBlank()) {
            """SELECT DISTINCT q.question_id FROM questions q
               JOIN collection_questions cq ON cq.question_id = q.question_id
               WHERE cq.collection_id = ? $filterSql
               ORDER BY RANDOM() LIMIT ?"""
        } else {
            """SELECT q.question_id FROM questions q
               WHERE 1=1 $filterSql
               ORDER BY RANDOM() LIMIT ?"""
        }
        val args = buildList {
            if (collectionId.isNotBlank()) add(collectionId)
            addAll(filterArgs)
            add((if (questionType.isBlank()) safeCount else safeCount * 4).toString())
        }.toTypedArray()

        conn.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) qIds += c.getString(0).orEmpty()
        }
        val loaded = getQuestionsByIds(qIds, includeSolution = includeSolution)
        if (questionType.isBlank()) {
            loaded.take(safeCount)
        } else {
            val target = QuestionBankOrdering.questionTypeLabel(questionType, questionType)
            loaded.filter { it.typeLabel == target || it.canonicalType == questionType }.take(safeCount)
        }
    }

    /** 读取所有规范题的嵌入文本（题型 + 题干 + 有序选项；不含答案/考点/解析）。 */
    fun loadAllEmbeddingInputs(): List<Pair<String, String>> = lock.withLock {
        val conn = ensureCatalogOpen()
        val optionsMap = hashMapOf<String, MutableList<String>>()
        conn.rawQuery("SELECT question_id, label, text FROM question_options ORDER BY question_id, position").use { c ->
            while (c.moveToNext()) {
                optionsMap.getOrPut(c.getString(0).orEmpty()) { mutableListOf() }
                    .add("${c.getString(1)}. ${c.getString(2)}")
            }
        }
        val result = mutableListOf<Pair<String, String>>()
        conn.rawQuery("SELECT question_id, raw_type, canonical_type, stem FROM questions ORDER BY question_id").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0).orEmpty()
                val label = QuestionBankOrdering.questionTypeLabel(c.getString(1), c.getString(2))
                val stem = c.getString(3).orEmpty()
                val opts = optionsMap[id].orEmpty().joinToString("\n")
                val text = buildString {
                    append("[$label] ")
                    append(stem)
                    if (opts.isNotEmpty()) {
                        append("\n")
                        append(opts)
                    }
                }
                result += id to text
            }
        }
        result
    }

    // ==================== Practice Sessions (4 Modes + Frozen Order + Test Secrecy) ====================

    fun createPracticeSession(
        collectionId: String,
        mode: PracticeMode,
        orderMode: PracticeOrderMode,
        startOccurrenceId: Long? = null,
        frozenOccurrenceOrder: List<Long>? = null,
        savedKind: String = "",
    ): PracticeSessionState = lock.withLock {
        val outline = getCollectionOutline(collectionId, savedKind)
            ?: error("找不到题集：$collectionId")
        if (outline.items.isEmpty()) error("该题集暂无题目")

        val orderedSlots = if (orderMode == PracticeOrderMode.RANDOM && !frozenOccurrenceOrder.isNullOrEmpty()) {
            val byOcc = outline.items.associateBy { it.occurrenceId }
            val unique = frozenOccurrenceOrder.distinct()
            if (unique.size == outline.items.size && unique.all { it in byOcc }) {
                unique.map { byOcc.getValue(it) }
            } else {
                QuestionBankOrdering.sortOutlineSlots(outline.items, PracticeOrderMode.RANDOM)
            }
        } else {
            QuestionBankOrdering.sortOutlineSlots(outline.items, orderMode)
        }

        val initialPosition = if (startOccurrenceId != null) {
            val idx = orderedSlots.indexOfFirst { it.occurrenceId == startOccurrenceId }
            if (idx >= 0) idx + 1 else 1
        } else 1

        val sessionId = "ps_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = nowIso()
        val state = ensureStateOpen()
        val title = when (savedKind) {
            "wrong" -> "${outline.collection.title}（错题）"
            "favorite" -> "${outline.collection.title}（收藏）"
            else -> outline.collection.title
        }

        state.inTransaction {
            state.execSQL(
                """INSERT INTO practice_sessions(
                    session_id, profile_id, collection_id, title, display_path, mode, order_mode,
                    filters_json, total_questions, status, created_at, duration_ms, saved_kind, last_position, last_visited_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', ?, 0, ?, ?, ?)""",
                arrayOf(
                    sessionId, PROFILE_ID, collectionId, title, outline.collection.displayPath,
                    mode.wire, orderMode.wire,
                    JSONObject().put("order_mode", orderMode.wire).toString(),
                    orderedSlots.size, now, savedKind, initialPosition, now,
                ),
            )
            orderedSlots.forEachIndexed { idx, slot ->
                state.execSQL(
                    """INSERT INTO practice_session_questions(
                        session_id, position, question_id, occurrence_id, collection_position
                    ) VALUES (?, ?, ?, ?, ?)""",
                    arrayOf(sessionId, idx + 1, slot.questionId, slot.occurrenceId, slot.collectionPosition),
                )
            }
        }
        getPracticeSession(sessionId) ?: error("创建刷题会话失败")
    }

    /** 为单道搜索结果或 AI 引用创建轻量临时练习会话（默认练习或背题模式）。 */
    fun createAdHocSession(
        occurrenceIds: List<Long>,
        title: String,
        mode: PracticeMode = PracticeMode.PRACTICE,
        savedKind: String = "",
    ): PracticeSessionState = lock.withLock {
        val questions = getOccurrenceQuestions(occurrenceIds.distinct(), includeSolution = true)
        if (questions.isEmpty()) error("未找到有效题目")
        val sessionId = "ps_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = nowIso()
        val state = ensureStateOpen()
        val firstCol = questions.first().collectionId
        val displayPath = questions.first().sources.firstOrNull()?.displayPath.orEmpty()
        state.inTransaction {
            state.execSQL(
                """INSERT INTO practice_sessions(
                    session_id, profile_id, collection_id, title, display_path, mode, order_mode,
                    filters_json, total_questions, status, created_at, duration_ms, saved_kind, last_position, last_visited_at
                ) VALUES (?, ?, ?, ?, ?, ?, 'sequential', '{}', ?, 'active', ?, 0, ?, 1, ?)""",
                arrayOf(sessionId, PROFILE_ID, firstCol, title, displayPath, mode.wire, questions.size, now, savedKind, now),
            )
            questions.forEachIndexed { idx, q ->
                state.execSQL(
                    """INSERT INTO practice_session_questions(
                        session_id, position, question_id, occurrence_id, collection_position
                    ) VALUES (?, ?, ?, ?, ?)""",
                    arrayOf(sessionId, idx + 1, q.questionId, q.occurrenceId, q.collectionPosition),
                )
            }
        }
        getPracticeSession(sessionId) ?: error("创建刷题会话失败")
    }

    fun getPracticeSession(sessionId: String): PracticeSessionState? = lock.withLock {
        val state = ensureStateOpen()
        data class Header(
            val collectionId: String,
            val title: String,
            val displayPath: String,
            val mode: PracticeMode,
            val orderMode: PracticeOrderMode,
            val totalQuestions: Int,
            val status: String,
            val createdAt: String,
            val completedAt: String?,
            val durationMs: Long,
            val savedKind: String,
            val archivedAt: String?,
            val lastPosition: Int,
        )
        val header = state.rawQuery(
            """SELECT collection_id, title, display_path, mode, order_mode, total_questions,
                      status, created_at, completed_at, duration_ms, saved_kind, archived_at, last_position
               FROM practice_sessions WHERE session_id = ? AND profile_id = ?""",
            arrayOf(sessionId, PROFILE_ID),
        ).use { c ->
            if (!c.moveToNext()) return@withLock null
            Header(
                collectionId = c.getString(0).orEmpty(),
                title = c.getString(1).orEmpty(),
                displayPath = c.getString(2).orEmpty(),
                mode = PracticeMode.fromWire(c.getString(3)),
                orderMode = PracticeOrderMode.fromWire(c.getString(4)),
                totalQuestions = c.getInt(5),
                status = c.getString(6).orEmpty(),
                createdAt = c.getString(7).orEmpty(),
                completedAt = c.getString(8),
                durationMs = c.getLong(9),
                savedKind = c.getString(10).orEmpty(),
                archivedAt = c.getString(11),
                lastPosition = c.getInt(12).coerceAtLeast(1),
            )
        }

        data class SlotRow(
            val position: Int,
            val questionId: String,
            val occurrenceId: Long,
            val collectionPosition: Int,
            val submittedAnswer: String?,
            val normalizedSubmitted: String?,
            val isCorrect: Int?,
            val answeredAt: String?,
            val elapsedMs: Long?,
        )
        val rows = mutableListOf<SlotRow>()
        state.rawQuery(
            """SELECT position, question_id, occurrence_id, collection_position,
                      submitted_answer, normalized_submitted_answer, is_correct, answered_at, elapsed_ms
               FROM practice_session_questions WHERE session_id = ? ORDER BY position ASC""",
            arrayOf(sessionId),
        ).use { c ->
            while (c.moveToNext()) {
                rows += SlotRow(
                    position = c.getInt(0),
                    questionId = c.getString(1).orEmpty(),
                    occurrenceId = c.getLong(2),
                    collectionPosition = c.getInt(3),
                    submittedAnswer = c.getString(4),
                    normalizedSubmitted = c.getString(5),
                    isCorrect = if (c.isNull(6)) null else c.getInt(6),
                    answeredAt = c.getString(7),
                    elapsedMs = if (c.isNull(8)) null else c.getLong(8),
                )
            }
        }

        val occIds = rows.map { it.occurrenceId }
        val loadedQuestions = getOccurrenceQuestions(occIds, includeSolution = true).associateBy { it.occurrenceId }
        val favSet = hashSetOf<Long>()
        val wrongSet = hashSetOf<Long>()
        val noteMap = hashMapOf<Long, String>()

        occIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = arrayOf(PROFILE_ID, *chunk.map { it.toString() }.toTypedArray())
            state.rawQuery(
                "SELECT kind, occurrence_id FROM study_items WHERE profile_id = ? AND occurrence_id IN ($ph)",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    when (c.getString(0)) {
                        "favorite" -> favSet += c.getLong(1)
                        "wrong" -> wrongSet += c.getLong(1)
                    }
                }
            }
            state.rawQuery(
                "SELECT occurrence_id, body FROM question_notes WHERE profile_id = ? AND occurrence_id IN ($ph)",
                args,
            ).use { c ->
                while (c.moveToNext()) noteMap[c.getLong(0)] = c.getString(1).orEmpty()
            }
        }

        // 测试模式未交卷前严格保密答案、解析与对错计数
        val hideTestResults = header.mode == PracticeMode.TEST && header.status != "complete"

        val items = rows.mapNotNull { row ->
            val fullQ = loadedQuestions[row.occurrenceId] ?: return@mapNotNull null
            val revealSolution = when {
                header.mode == PracticeMode.MEMORIZE -> true
                header.status == "complete" -> true
                hideTestResults -> false
                else -> row.answeredAt != null
            }
            val safeQ = if (revealSolution) fullQ else fullQ.copy(
                answer = null,
                normalizedAnswer = null,
                point = null,
                explanation = null,
            )
            PracticeSessionItem(
                position = row.position,
                question = safeQ,
                submittedAnswer = row.submittedAnswer,
                normalizedSubmittedAnswer = row.normalizedSubmitted,
                isCorrect = if (hideTestResults) null else row.isCorrect,
                answeredAt = row.answeredAt,
                elapsedMs = row.elapsedMs,
                isFavorite = row.occurrenceId in favSet,
                isWrong = row.occurrenceId in wrongSet,
                note = noteMap[row.occurrenceId].orEmpty(),
            )
        }

        val answeredCount = rows.count { it.answeredAt != null }
        val correctCount = if (hideTestResults) null else rows.count { it.isCorrect == 1 }
        val wrongCount = if (hideTestResults) null else rows.count { it.isCorrect == 0 }
        val ungradedCount = if (hideTestResults) null else rows.count { it.answeredAt != null && it.isCorrect == null }

        PracticeSessionState(
            sessionId = sessionId,
            collectionId = header.collectionId,
            title = header.title,
            displayPath = header.displayPath,
            mode = header.mode,
            orderMode = header.orderMode,
            status = header.status,
            savedKind = header.savedKind,
            totalQuestions = items.size,
            answeredCount = answeredCount,
            correctCount = correctCount,
            wrongCount = wrongCount,
            ungradedCount = ungradedCount,
            createdAt = header.createdAt,
            completedAt = header.completedAt,
            durationMs = header.durationMs,
            archivedAt = header.archivedAt,
            lastPosition = header.lastPosition.coerceIn(1, items.size.coerceAtLeast(1)),
            items = items,
        )
    }

    fun submitSessionAnswer(
        sessionId: String,
        position: Int,
        answer: String,
        elapsedMs: Long = 0L,
    ): PracticeSessionState = lock.withLock {
        val state = ensureStateOpen()
        val meta = readSessionGuard(state, sessionId)
        require(meta.mode != PracticeMode.MEMORIZE) { "背题模式不接受作答" }
        require(meta.status == "active") { "会话已结束，无法继续提交" }
        require(meta.archivedAt == null) { "已归档会话须先恢复后再作答" }

        val slot = readSessionSlot(state, sessionId, position)
            ?: error("题目序号超出当前会话范围：$position")
        val fullQuestion = getOccurrenceQuestions(listOf(slot.occurrenceId), includeSolution = true).firstOrNull()
            ?: error("原题记录不存在")

        val now = nowIso()
        state.inTransaction {
            applyAnswerInsideTransaction(
                state = state,
                sessionId = sessionId,
                collectionId = meta.collectionId,
                position = position,
                question = fullQuestion,
                submittedAnswer = answer,
                elapsedMs = elapsedMs,
                now = now,
            )
        }
        cachedCollections = null
        getPracticeSession(sessionId) ?: error("会话读取失败")
    }

    /** 原子交卷：可同时提交多个未单独提交的本地草稿，任一题非法则整体回滚。 */
    fun finishPracticeSession(
        sessionId: String,
        pendingAnswers: Map<Int, String> = emptyMap(),
        durationMs: Long = 0L,
    ): PracticeSessionState = lock.withLock {
        val state = ensureStateOpen()
        val meta = readSessionGuard(state, sessionId)
        require(meta.archivedAt == null) { "已归档会话须先恢复后再交卷" }
        if (meta.status == "complete") {
            return@withLock getPracticeSession(sessionId) ?: error("会话不存在")
        }

        val now = nowIso()
        val resolvedQuestions = mutableMapOf<Int, QuestionItem>()
        if (meta.mode != PracticeMode.MEMORIZE && pendingAnswers.isNotEmpty()) {
            val occMap = mutableMapOf<Int, Long>()
            for ((pos, rawAns) in pendingAnswers) {
                if (rawAns.isBlank()) continue
                val slot = readSessionSlot(state, sessionId, pos)
                    ?: error("草稿题号超出范围：$pos")
                if (slot.answeredAt == null) {
                    occMap[pos] = slot.occurrenceId
                }
            }
            if (occMap.isNotEmpty()) {
                val loaded = getOccurrenceQuestions(occMap.values.toList(), includeSolution = true)
                    .associateBy { it.occurrenceId }
                occMap.forEach { (pos, occId) ->
                    resolvedQuestions[pos] = loaded[occId] ?: error("原题记录不存在：$occId")
                }
            }
        }

        state.inTransaction {
            resolvedQuestions.forEach { (pos, q) ->
                val ans = pendingAnswers[pos].orEmpty()
                if (ans.isNotBlank()) {
                    applyAnswerInsideTransaction(
                        state = state,
                        sessionId = sessionId,
                        collectionId = meta.collectionId,
                        position = pos,
                        question = q,
                        submittedAnswer = ans,
                        elapsedMs = 0L,
                        now = now,
                    )
                }
            }
            val finalDuration = maxOf(meta.durationMs, durationMs.coerceAtLeast(0L))
            state.execSQL(
                "UPDATE practice_sessions SET status = 'complete', completed_at = ?, duration_ms = ? WHERE session_id = ?",
                arrayOf(now, finalDuration, sessionId),
            )
        }
        cachedCollections = null
        getPracticeSession(sessionId) ?: error("会话读取失败")
    }

    fun updateSessionCursor(sessionId: String, position: Int, durationMs: Long? = null) = lock.withLock {
        val state = ensureStateOpen()
        val now = nowIso()
        state.inTransaction {
            if (durationMs != null) {
                state.execSQL(
                    """UPDATE practice_sessions
                       SET last_position = ?, last_visited_at = ?, duration_ms = MAX(duration_ms, ?)
                       WHERE session_id = ? AND profile_id = ? AND archived_at IS NULL""",
                    arrayOf(position.coerceAtLeast(1), now, durationMs.coerceAtLeast(0L), sessionId, PROFILE_ID),
                )
            } else {
                state.execSQL(
                    """UPDATE practice_sessions
                       SET last_position = ?, last_visited_at = ?
                       WHERE session_id = ? AND profile_id = ? AND archived_at IS NULL""",
                    arrayOf(position.coerceAtLeast(1), now, sessionId, PROFILE_ID),
                )
            }
        }
    }

    private fun applyAnswerInsideTransaction(
        state: QbConnection,
        sessionId: String,
        collectionId: String,
        position: Int,
        question: QuestionItem,
        submittedAnswer: String,
        elapsedMs: Long,
        now: String,
    ) {
        val cleaned = QuestionBankNormalizer.displayText(submittedAnswer)
        val normalizedSubmitted = QuestionBankNormalizer.normalizeAnswer(cleaned, question.canonicalType)
        val expected = question.normalizedAnswer.orEmpty()
        val isObjective = question.options.isNotEmpty() || question.canonicalType in setOf("单选题", "多选题", "判断题", "填空题")
        val isCorrect: Int? = if (isObjective && expected.isNotEmpty()) {
            if (normalizedSubmitted == expected) 1 else 0
        } else null

        state.execSQL(
            """UPDATE practice_session_questions
               SET submitted_answer = ?, normalized_submitted_answer = ?, is_correct = ?, answered_at = ?, elapsed_ms = ?
               WHERE session_id = ? AND position = ?""",
            arrayOf(cleaned, normalizedSubmitted, isCorrect, now, elapsedMs.coerceAtLeast(0L), sessionId, position),
        )

        // Update canonical question_progress
        val qPrev = state.rawQuery(
            "SELECT attempts, correct_count, wrong_count, ungraded_count, streak FROM question_progress WHERE profile_id = ? AND question_id = ?",
            arrayOf(PROFILE_ID, question.questionId),
        ).use { c -> if (c.moveToNext()) IntArray(5) { c.getInt(it) } else null }
        val qAttempts = (qPrev?.get(0) ?: 0) + 1
        val qCorrect = (qPrev?.get(1) ?: 0) + if (isCorrect == 1) 1 else 0
        val qWrong = (qPrev?.get(2) ?: 0) + if (isCorrect == 0) 1 else 0
        val qUngraded = (qPrev?.get(3) ?: 0) + if (isCorrect == null) 1 else 0
        val qStreak = when (isCorrect) {
            1 -> (qPrev?.get(4) ?: 0) + 1
            0 -> 0
            else -> qPrev?.get(4) ?: 0
        }
        state.execSQL(
            """INSERT OR REPLACE INTO question_progress(
                profile_id, question_id, attempts, correct_count, wrong_count, ungraded_count, streak, last_answer, last_result, last_seen_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
            arrayOf(PROFILE_ID, question.questionId, qAttempts, qCorrect, qWrong, qUngraded, qStreak, cleaned, isCorrect, now),
        )

        // Update collection_question_progress
        val effectiveColId = collectionId.ifBlank { question.collectionId }
        if (effectiveColId.isNotBlank()) {
            val cPrev = state.rawQuery(
                "SELECT attempts, correct_count, wrong_count, ungraded_count, streak FROM collection_question_progress WHERE profile_id = ? AND collection_id = ? AND occurrence_id = ?",
                arrayOf(PROFILE_ID, effectiveColId, question.occurrenceId.toString()),
            ).use { c -> if (c.moveToNext()) IntArray(5) { c.getInt(it) } else null }
            val cAttempts = (cPrev?.get(0) ?: 0) + 1
            val cCorrect = (cPrev?.get(1) ?: 0) + if (isCorrect == 1) 1 else 0
            val cWrong = (cPrev?.get(2) ?: 0) + if (isCorrect == 0) 1 else 0
            val cUngraded = (cPrev?.get(3) ?: 0) + if (isCorrect == null) 1 else 0
            val cStreak = when (isCorrect) {
                1 -> (cPrev?.get(4) ?: 0) + 1
                0 -> 0
                else -> cPrev?.get(4) ?: 0
            }
            state.execSQL(
                """INSERT OR REPLACE INTO collection_question_progress(
                    profile_id, collection_id, occurrence_id, attempts, correct_count, wrong_count, ungraded_count, streak, last_answer, last_result, last_seen_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf(PROFILE_ID, effectiveColId, question.occurrenceId, cAttempts, cCorrect, cWrong, cUngraded, cStreak, cleaned, isCorrect, now),
            )
        }

        // Auto-record wrong answer into wrong book
        if (isCorrect == 0) {
            val itemKey = "occ:${question.occurrenceId}"
            val relPath = question.sources.firstOrNull()?.relativePath.orEmpty()
            val prevWrong = state.queryLong(
                "SELECT wrong_count FROM study_items WHERE profile_id = ? AND kind = 'wrong' AND item_key = ?",
                PROFILE_ID, itemKey,
            ).toInt()
            state.execSQL(
                """INSERT INTO study_items(
                    profile_id, kind, item_key, occurrence_id, question_id, collection_id, relative_path, wrong_count, created_at, updated_at
                ) VALUES (?, 'wrong', ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(profile_id, kind, item_key) DO UPDATE SET
                    wrong_count = excluded.wrong_count,
                    updated_at = excluded.updated_at""",
                arrayOf(PROFILE_ID, itemKey, question.occurrenceId, question.questionId, effectiveColId, relPath, prevWrong + 1, now, now),
            )
        }
    }

    // ==================== Session History / Archive / Delete ====================

    fun listSessionHistory(
        statusFilter: String = "all", // all | active | complete | archived
        limit: Int = 50,
        offset: Int = 0,
    ): List<PracticeSessionSummary> = lock.withLock {
        val state = ensureStateOpen()
        val whereClause = when (statusFilter.lowercase()) {
            "active" -> "ps.archived_at IS NULL AND ps.status = 'active'"
            "complete" -> "ps.archived_at IS NULL AND ps.status = 'complete'"
            "archived" -> "ps.archived_at IS NOT NULL"
            else -> "ps.archived_at IS NULL"
        }
        val list = mutableListOf<PracticeSessionSummary>()
        state.rawQuery(
            """SELECT ps.session_id, ps.collection_id, ps.title, ps.display_path, ps.mode, ps.order_mode,
                      ps.status, ps.saved_kind, ps.total_questions, ps.created_at, ps.completed_at,
                      ps.duration_ms, ps.archived_at, ps.last_position,
                      (SELECT COUNT(*) FROM practice_session_questions q WHERE q.session_id = ps.session_id AND q.answered_at IS NOT NULL),
                      (SELECT COUNT(*) FROM practice_session_questions q WHERE q.session_id = ps.session_id AND q.is_correct = 1),
                      (SELECT COUNT(*) FROM practice_session_questions q WHERE q.session_id = ps.session_id AND q.is_correct = 0),
                      (SELECT q.collection_position FROM practice_session_questions q WHERE q.session_id = ps.session_id AND q.position = ps.last_position LIMIT 1)
               FROM practice_sessions ps
               WHERE ps.profile_id = ? AND $whereClause
               ORDER BY ps.created_at DESC, ps.rowid DESC
               LIMIT ? OFFSET ?""",
            arrayOf(PROFILE_ID, limit.coerceIn(1, 200).toString(), offset.coerceAtLeast(0).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val mode = PracticeMode.fromWire(c.getString(4))
                val status = c.getString(6).orEmpty()
                val hideScore = mode == PracticeMode.TEST && status != "complete"
                list += PracticeSessionSummary(
                    sessionId = c.getString(0).orEmpty(),
                    collectionId = c.getString(1).orEmpty(),
                    title = c.getString(2).orEmpty(),
                    displayPath = c.getString(3).orEmpty(),
                    mode = mode,
                    orderMode = PracticeOrderMode.fromWire(c.getString(5)),
                    status = status,
                    savedKind = c.getString(7).orEmpty(),
                    totalQuestions = c.getInt(8),
                    createdAt = c.getString(9).orEmpty(),
                    completedAt = c.getString(10),
                    durationMs = c.getLong(11),
                    archivedAt = c.getString(12),
                    lastPosition = c.getInt(13).coerceAtLeast(1),
                    answeredCount = c.getInt(14),
                    correctCount = if (hideScore) null else c.getInt(15),
                    wrongCount = if (hideScore) null else c.getInt(16),
                    lastQuestionNumber = if (c.isNull(17)) null else c.getInt(17),
                )
            }
        }
        list
    }

    fun setSessionArchived(sessionId: String, archived: Boolean) = lock.withLock {
        val state = ensureStateOpen()
        val value: Any? = if (archived) nowIso() else null
        state.inTransaction {
            state.execSQL(
                "UPDATE practice_sessions SET archived_at = ? WHERE session_id = ? AND profile_id = ?",
                arrayOf(value, sessionId, PROFILE_ID),
            )
        }
    }

    fun deleteArchivedSession(sessionId: String): Boolean = lock.withLock {
        val state = ensureStateOpen()
        val isArchived = state.queryLong(
            "SELECT COUNT(*) FROM practice_sessions WHERE session_id = ? AND profile_id = ? AND archived_at IS NOT NULL",
            sessionId, PROFILE_ID,
        ) > 0L
        if (!isArchived) return@withLock false
        state.inTransaction {
            state.execSQL(
                "DELETE FROM practice_sessions WHERE session_id = ? AND profile_id = ? AND archived_at IS NOT NULL",
                arrayOf(sessionId, PROFILE_ID),
            )
        }
        true
    }

    fun clearAllArchivedSessions(): Int = lock.withLock {
        val state = ensureStateOpen()
        val count = state.queryLong(
            "SELECT COUNT(*) FROM practice_sessions WHERE profile_id = ? AND archived_at IS NOT NULL",
            PROFILE_ID,
        ).toInt()
        state.inTransaction {
            state.execSQL(
                "DELETE FROM practice_sessions WHERE profile_id = ? AND archived_at IS NOT NULL",
                arrayOf(PROFILE_ID),
            )
        }
        count
    }

    // ==================== Favorites, Wrong Book & Notes ====================

    fun toggleFavorite(occurrenceId: Long): Boolean = lock.withLock {
        val state = ensureStateOpen()
        val itemKey = "occ:$occurrenceId"
        val exists = state.queryLong(
            "SELECT COUNT(*) FROM study_items WHERE profile_id = ? AND kind = 'favorite' AND item_key = ?",
            PROFILE_ID, itemKey,
        ) > 0L
        if (exists) {
            state.inTransaction {
                state.execSQL(
                    "DELETE FROM study_items WHERE profile_id = ? AND kind = 'favorite' AND item_key = ?",
                    arrayOf(PROFILE_ID, itemKey),
                )
            }
            return@withLock false
        }
        val q = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = false).firstOrNull()
            ?: error("找不到题目记录：$occurrenceId")
        val now = nowIso()
        state.inTransaction {
            state.execSQL(
                """INSERT OR REPLACE INTO study_items(
                    profile_id, kind, item_key, occurrence_id, question_id, collection_id, relative_path, wrong_count, created_at, updated_at
                ) VALUES (?, 'favorite', ?, ?, ?, ?, ?, 0, ?, ?)""",
                arrayOf(PROFILE_ID, itemKey, occurrenceId, q.questionId, q.collectionId, q.sources.firstOrNull()?.relativePath.orEmpty(), now, now),
            )
        }
        true
    }

    fun removeStudyItem(kind: String, occurrenceId: Long) = lock.withLock {
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL(
                "DELETE FROM study_items WHERE profile_id = ? AND kind = ? AND occurrence_id = ?",
                arrayOf(PROFILE_ID, kind, occurrenceId),
            )
        }
    }

    fun listStudyItems(kind: String, limit: Int = 200, offset: Int = 0): List<StudyItemRecord> = lock.withLock {
        val state = ensureStateOpen()
        val raw = mutableListOf<StudyItemRecord>()
        state.rawQuery(
            """SELECT item_key, occurrence_id, question_id, collection_id, relative_path, wrong_count, updated_at
               FROM study_items WHERE profile_id = ? AND kind = ?
               ORDER BY updated_at DESC, occurrence_id DESC LIMIT ? OFFSET ?""",
            arrayOf(PROFILE_ID, kind, limit.coerceIn(1, 1000).toString(), offset.coerceAtLeast(0).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val rel = c.getString(4).orEmpty()
                raw += StudyItemRecord(
                    kind = kind,
                    itemKey = c.getString(0).orEmpty(),
                    occurrenceId = c.getLong(1),
                    questionId = c.getString(2).orEmpty(),
                    collectionId = c.getString(3).orEmpty(),
                    relativePath = rel,
                    displayPath = QuestionBankOrdering.displayLibraryPath(rel),
                    wrongCount = c.getInt(5),
                    updatedAt = c.getString(6).orEmpty(),
                )
            }
        }
        val questions = getOccurrenceQuestions(raw.map { it.occurrenceId }, includeSolution = false)
            .associateBy { it.occurrenceId }
        raw.map { item ->
            val q = questions[item.occurrenceId]
            item.copy(
                stemPreview = q?.stem.orEmpty(),
                typeLabel = q?.typeLabel.orEmpty(),
                collectionPosition = q?.collectionPosition ?: 0,
            )
        }
    }

    fun saveNote(occurrenceId: Long, body: String) = lock.withLock {
        val state = ensureStateOpen()
        val trimmed = body.trim()
        if (trimmed.isEmpty()) {
            deleteNote(occurrenceId)
            return@withLock
        }
        require(trimmed.length <= 10_000) { "笔记最多 10000 字" }
        val q = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = false).firstOrNull()
            ?: error("找不到原题：$occurrenceId")
        val now = nowIso()
        state.inTransaction {
            state.execSQL(
                """INSERT INTO question_notes(profile_id, occurrence_id, question_id, body, created_at, updated_at)
                   VALUES (?, ?, ?, ?, ?, ?)
                   ON CONFLICT(profile_id, occurrence_id) DO UPDATE SET body = excluded.body, updated_at = excluded.updated_at""",
                arrayOf(PROFILE_ID, occurrenceId, q.questionId, trimmed, now, now),
            )
        }
    }

    fun deleteNote(occurrenceId: Long) = lock.withLock {
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL(
                "DELETE FROM question_notes WHERE profile_id = ? AND occurrence_id = ?",
                arrayOf(PROFILE_ID, occurrenceId),
            )
        }
    }

    fun listNotes(limit: Int = 200, offset: Int = 0): List<QuestionNoteRecord> = lock.withLock {
        val state = ensureStateOpen()
        val raw = mutableListOf<QuestionNoteRecord>()
        state.rawQuery(
            """SELECT occurrence_id, question_id, body, updated_at
               FROM question_notes WHERE profile_id = ?
               ORDER BY updated_at DESC, occurrence_id DESC LIMIT ? OFFSET ?""",
            arrayOf(PROFILE_ID, limit.coerceIn(1, 500).toString(), offset.coerceAtLeast(0).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                raw += QuestionNoteRecord(
                    occurrenceId = c.getLong(0),
                    questionId = c.getString(1).orEmpty(),
                    body = c.getString(2).orEmpty(),
                    updatedAt = c.getString(3).orEmpty(),
                )
            }
        }
        val questions = getOccurrenceQuestions(raw.map { it.occurrenceId }, includeSolution = false)
            .associateBy { it.occurrenceId }
        raw.map { note ->
            val q = questions[note.occurrenceId]
            note.copy(
                collectionId = q?.collectionId.orEmpty(),
                displayPath = q?.sources?.firstOrNull()?.displayPath.orEmpty(),
                collectionPosition = q?.collectionPosition ?: 0,
                stemPreview = q?.stem.orEmpty(),
                typeLabel = q?.typeLabel.orEmpty(),
            )
        }
    }

    // ==================== Goals & Today Summary (Asia/Shanghai) ====================

    fun getStudyGoals(): StudyGoals = lock.withLock {
        val state = ensureStateOpen()
        state.rawQuery(
            "SELECT daily_question_target, daily_duration_target_minutes FROM study_goals WHERE profile_id = ?",
            arrayOf(PROFILE_ID),
        ).use { c ->
            if (c.moveToNext()) {
                StudyGoals(c.getInt(0).coerceIn(1, 1000), c.getInt(1).coerceIn(1, 1440))
            } else {
                StudyGoals()
            }
        }
    }

    fun updateStudyGoals(dailyQuestions: Int, dailyDurationMinutes: Int): StudyGoals = lock.withLock {
        val qTarget = dailyQuestions.coerceIn(1, 1000)
        val dTarget = dailyDurationMinutes.coerceIn(1, 1440)
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL(
                """INSERT OR REPLACE INTO study_goals(profile_id, daily_question_target, daily_duration_target_minutes, updated_at)
                   VALUES (?, ?, ?, ?)""",
                arrayOf(PROFILE_ID, qTarget, dTarget, nowIso()),
            )
        }
        StudyGoals(qTarget, dTarget)
    }

    fun getTodaySummary(): TodayStudySummary = lock.withLock {
        val state = ensureStateOpen()
        val goals = getStudyGoals()
        val today = LocalDate.now(studyZone)

        val trend = (6 downTo 0).map { offset ->
            val day = today.minusDays(offset.toLong())
            val startIso = day.atStartOfDay(studyZone).toInstant().toString()
            val endIso = day.plusDays(1).atStartOfDay(studyZone).toInstant().toString()
            var answered = 0
            var correct = 0
            state.rawQuery(
                """SELECT COUNT(*), COALESCE(SUM(CASE WHEN psq.is_correct = 1 THEN 1 ELSE 0 END), 0)
                   FROM practice_session_questions psq
                   JOIN practice_sessions ps ON ps.session_id = psq.session_id
                   WHERE ps.profile_id = ? AND psq.answered_at >= ? AND psq.answered_at < ?""",
                arrayOf(PROFILE_ID, startIso, endIso),
            ).use { c ->
                if (c.moveToNext()) {
                    answered = c.getInt(0)
                    correct = c.getInt(1)
                }
            }
            val durationMs = state.queryLong(
                """SELECT COALESCE(SUM(duration_ms), 0) FROM practice_sessions
                   WHERE profile_id = ? AND created_at >= ? AND created_at < ?""",
                PROFILE_ID, startIso, endIso,
            )
            DailyTrendPoint(
                date = day.format(dateFormatter),
                label = if (offset == 0) "今日" else "${day.monthValue}/${day.dayOfMonth}",
                answeredCount = answered,
                correctCount = correct,
                durationMinutes = (durationMs / 60_000L).toInt(),
            )
        }

        // Consecutive streak days (counting backwards from today or yesterday)
        var streak = 0
        for (i in 0 until 90) {
            val day = today.minusDays(i.toLong())
            val startIso = day.atStartOfDay(studyZone).toInstant().toString()
            val endIso = day.plusDays(1).atStartOfDay(studyZone).toInstant().toString()
            val cnt = state.queryLong(
                """SELECT COUNT(*) FROM practice_session_questions psq
                   JOIN practice_sessions ps ON ps.session_id = psq.session_id
                   WHERE ps.profile_id = ? AND psq.answered_at >= ? AND psq.answered_at < ?""",
                PROFILE_ID, startIso, endIso,
            )
            if (cnt > 0L) {
                streak++
            } else if (i > 0) {
                break
            }
        }

        val todayPoint = trend.last()
        val favCount = state.queryLong("SELECT COUNT(*) FROM study_items WHERE profile_id = ? AND kind = 'favorite'", PROFILE_ID).toInt()
        val wrongCount = state.queryLong("SELECT COUNT(*) FROM study_items WHERE profile_id = ? AND kind = 'wrong'", PROFILE_ID).toInt()
        val noteCount = state.queryLong("SELECT COUNT(*) FROM question_notes WHERE profile_id = ?", PROFILE_ID).toInt()
        val activeSessions = state.queryLong("SELECT COUNT(*) FROM practice_sessions WHERE profile_id = ? AND status = 'active' AND archived_at IS NULL", PROFILE_ID).toInt()
        val totalSessions = state.queryLong("SELECT COUNT(*) FROM practice_sessions WHERE profile_id = ? AND archived_at IS NULL", PROFILE_ID).toInt()

        TodayStudySummary(
            date = today.format(dateFormatter),
            todayAnswered = todayPoint.answeredCount,
            todayCorrect = todayPoint.correctCount,
            todayDurationMinutes = todayPoint.durationMinutes,
            streakDays = streak,
            goals = goals,
            favoriteCount = favCount,
            wrongCount = wrongCount,
            noteCount = noteCount,
            activeSessionCount = activeSessions,
            totalSessionCount = totalSessions,
            trend7Days = trend,
            updatedAt = DateTimeFormatter.ofPattern("HH:mm").withZone(studyZone).format(Instant.now()),
        )
    }

    // ==================== AI Conversations & Messages ====================

    fun listAiConversations(limit: Int = 50): List<AiConversationRecord> = lock.withLock {
        val state = ensureStateOpen()
        val list = mutableListOf<AiConversationRecord>()
        state.rawQuery(
            """SELECT c.conversation_id, c.title, c.context_occurrence_id, c.context_collection_id, c.updated_at,
                      (SELECT COUNT(*) FROM ai_messages m WHERE m.conversation_id = c.conversation_id)
               FROM ai_conversations c
               WHERE c.profile_id = ?
               ORDER BY c.updated_at DESC LIMIT ?""",
            arrayOf(PROFILE_ID, limit.coerceIn(1, 200).toString()),
        ).use { c ->
            while (c.moveToNext()) {
                list += AiConversationRecord(
                    conversationId = c.getString(0).orEmpty(),
                    title = c.getString(1).orEmpty(),
                    contextOccurrenceId = if (c.isNull(2)) null else c.getLong(2),
                    contextCollectionId = c.getString(3),
                    updatedAt = c.getString(4).orEmpty(),
                    messageCount = c.getInt(5),
                )
            }
        }
        list
    }

    fun getOrCreateOccurrenceConversation(occurrenceId: Long, collectionId: String?, title: String): AiConversationRecord = lock.withLock {
        val state = ensureStateOpen()
        state.rawQuery(
            """SELECT conversation_id, title, context_occurrence_id, context_collection_id, updated_at
               FROM ai_conversations
               WHERE profile_id = ? AND context_occurrence_id = ?
               ORDER BY updated_at DESC LIMIT 1""",
            arrayOf(PROFILE_ID, occurrenceId.toString()),
        ).use { c ->
            if (c.moveToNext()) {
                val id = c.getString(0).orEmpty()
                val msgCount = state.queryLong("SELECT COUNT(*) FROM ai_messages WHERE conversation_id = ?", id).toInt()
                return@withLock AiConversationRecord(
                    conversationId = id,
                    title = c.getString(1).orEmpty(),
                    contextOccurrenceId = occurrenceId,
                    contextCollectionId = c.getString(3),
                    updatedAt = c.getString(4).orEmpty(),
                    messageCount = msgCount,
                )
            }
        }
        createAiConversation(title = title, contextOccurrenceId = occurrenceId, contextCollectionId = collectionId)
    }

    fun createAiConversation(
        title: String = "新对话",
        contextOccurrenceId: Long? = null,
        contextCollectionId: String? = null,
    ): AiConversationRecord = lock.withLock {
        val state = ensureStateOpen()
        val id = "ai_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = nowIso()
        state.inTransaction {
            state.execSQL(
                """INSERT INTO ai_conversations(conversation_id, profile_id, title, context_occurrence_id, context_collection_id, created_at, updated_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?)""",
                arrayOf(id, PROFILE_ID, title.trim().ifBlank { "新对话" }, contextOccurrenceId, contextCollectionId, now, now),
            )
        }
        AiConversationRecord(id, title.trim().ifBlank { "新对话" }, contextOccurrenceId, contextCollectionId, now, 0)
    }

    fun renameAiConversation(conversationId: String, newTitle: String) = lock.withLock {
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL(
                "UPDATE ai_conversations SET title = ?, updated_at = ? WHERE conversation_id = ? AND profile_id = ?",
                arrayOf(newTitle.trim().take(80), nowIso(), conversationId, PROFILE_ID),
            )
        }
    }

    fun deleteAiConversation(conversationId: String) = lock.withLock {
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL(
                "DELETE FROM ai_conversations WHERE conversation_id = ? AND profile_id = ?",
                arrayOf(conversationId, PROFILE_ID),
            )
        }
    }

    fun listAiMessages(conversationId: String): List<AiMessageRecord> = lock.withLock {
        val state = ensureStateOpen()
        val list = mutableListOf<AiMessageRecord>()
        state.rawQuery(
            "SELECT message_id, role, content, citations_json, created_at FROM ai_messages WHERE conversation_id = ? ORDER BY created_at ASC, rowid ASC",
            arrayOf(conversationId),
        ).use { c ->
            while (c.moveToNext()) {
                list += AiMessageRecord(
                    messageId = c.getString(0).orEmpty(),
                    conversationId = conversationId,
                    role = c.getString(1).orEmpty(),
                    content = c.getString(2).orEmpty(),
                    citations = parseCitationsJson(c.getString(3).orEmpty()),
                    createdAt = c.getString(4).orEmpty(),
                )
            }
        }
        list
    }

    /** 仅在完整生成成功后原子写入一对 user + assistant 消息，停止或失败绝不留半截记录。 */
    fun appendAiExchange(
        conversationId: String,
        userContent: String,
        assistantContent: String,
        citations: List<AiCitation>,
    ) = lock.withLock {
        val state = ensureStateOpen()
        val now = nowIso()
        val userId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val asstId = "msg_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val citationsJson = serializeCitationsJson(citations)
        state.inTransaction {
            state.execSQL(
                "INSERT INTO ai_messages(message_id, conversation_id, role, content, citations_json, created_at) VALUES (?, ?, 'user', ?, '[]', ?)",
                arrayOf(userId, conversationId, userContent, now),
            )
            state.execSQL(
                "INSERT INTO ai_messages(message_id, conversation_id, role, content, citations_json, created_at) VALUES (?, ?, 'assistant', ?, ?, ?)",
                arrayOf(asstId, conversationId, assistantContent, citationsJson, now),
            )
            state.execSQL(
                "UPDATE ai_conversations SET updated_at = ? WHERE conversation_id = ?",
                arrayOf(now, conversationId),
            )
        }
    }

    fun replaceLastAssistantMessage(
        conversationId: String,
        assistantMessageId: String,
        newContent: String,
        citations: List<AiCitation>,
    ) = lock.withLock {
        val state = ensureStateOpen()
        val now = nowIso()
        state.inTransaction {
            state.execSQL(
                "UPDATE ai_messages SET content = ?, citations_json = ? WHERE message_id = ? AND conversation_id = ? AND role = 'assistant'",
                arrayOf(newContent, serializeCitationsJson(citations), assistantMessageId, conversationId),
            )
            state.execSQL(
                "UPDATE ai_conversations SET updated_at = ? WHERE conversation_id = ?",
                arrayOf(now, conversationId),
            )
        }
    }

    // ==================== Settings Key-Value ====================

    fun getSetting(key: String, default: String = ""): String = lock.withLock {
        ensureStateOpen().queryString("SELECT value FROM bank_settings WHERE key = ?", key) ?: default
    }

    fun putSetting(key: String, value: String) = lock.withLock {
        val state = ensureStateOpen()
        state.inTransaction {
            state.execSQL("INSERT OR REPLACE INTO bank_settings(key, value) VALUES (?, ?)", arrayOf(key, value))
        }
    }

    // ==================== Collection & Question CRUD / Builder ====================

    fun createOrGetCollection(
        relativePath: String,
        exam: String = "",
        collectionKind: String = "",
        subject: String = "",
        title: String = "",
        extension: String = ".manual",
        year: Int? = null,
    ): CollectionSummary = lock.withLock {
        val conn = ensureCatalogOpen()
        val cleanPath = relativePath.replace('\\', '/').trim('/').ifBlank {
            val parts = listOf(exam, collectionKind, subject, title.ifBlank { "自建题集" })
                .map { it.trim().replace('/', '_') }
                .filter { it.isNotEmpty() }
            parts.joinToString("/") + extension
        }
        val parts = cleanPath.split('/')
        val resolvedExam = exam.ifBlank { if (parts.size >= 2) parts[0] else "自建题库" }
        val resolvedKind = collectionKind.ifBlank { if (parts.size >= 3) parts[1] else "" }
        val resolvedSubject = subject.ifBlank { if (parts.size >= 4) parts[2] else parts.dropLast(1).lastOrNull().orEmpty() }
        val resolvedTitle = title.ifBlank { parts.last().substringBeforeLast('.') }
        val resolvedYear = year ?: Regex("(?<!\\d)((?:19|20)\\d{2})(?!\\d)").find(cleanPath)?.groupValues?.get(1)?.toIntOrNull()
        val collectionId = QuestionBankNormalizer.digest("col", cleanPath, 24)

        conn.inTransaction {
            val runId = "run_manual"
            conn.execSQL(
                "INSERT OR IGNORE INTO import_runs(run_id, snapshot_id, schema_revision, source_root, started_at, completed_at, status) VALUES (?, 'manual', 2, 'local', ?, ?, 'complete')",
                arrayOf(runId, nowIso(), nowIso()),
            )
            conn.execSQL(
                """INSERT OR IGNORE INTO source_files(run_id, relative_path, extension, sha256, size_bytes, exam, collection_kind, subject, title, year)
                   VALUES (?, ?, ?, ?, 0, ?, ?, ?, ?, ?)""",
                arrayOf(
                    runId, cleanPath, extension,
                    QuestionBankNormalizer.sha256Hex(cleanPath.toByteArray()),
                    resolvedExam, resolvedKind, resolvedSubject, resolvedTitle, resolvedYear,
                ),
            )
            val sfId = conn.queryLong("SELECT source_file_id FROM source_files WHERE relative_path = ?", cleanPath)
            conn.execSQL(
                """INSERT OR IGNORE INTO collections(collection_id, source_file_id, relative_path, extension, exam, collection_kind, subject, title, year)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf(collectionId, sfId, cleanPath, extension, resolvedExam, resolvedKind, resolvedSubject, resolvedTitle, resolvedYear),
            )
        }
        cachedCollections = null
        listAllCollections().first { it.collectionId == collectionId }
    }

    /** 批量写入题目到指定题集（含去重、多版本冲突检测、A3/A4 病例题组推断与 FTS4 增量索引）。 */
    fun addQuestionsToCollection(
        collectionId: String,
        rawQuestions: List<RawQuestionInput>,
        imagesById: Map<String, ByteArray> = emptyMap(),
    ): ImportCommitResult = lock.withLock {
        if (rawQuestions.isEmpty()) {
            return@withLock ImportCommitResult(0, 0, 0, 0, 0, 0, "没有可导入的有效题目")
        }
        val conn = ensureCatalogOpen()
        val sfId = conn.queryLong("SELECT source_file_id FROM collections WHERE collection_id = ?", collectionId)
        require(sfId > 0L) { "题集不存在：$collectionId" }

        val normalizedList = mutableListOf<Pair<RawQuestionInput, NormalizedQuestionData>>()
        var skipped = 0
        for (raw in rawQuestions) {
            val cleanedStem = QuestionBankNormalizer.displayText(raw.stem)
            if (cleanedStem.isEmpty()) {
                skipped++
                continue
            }
            normalizedList += raw to QuestionBankNormalizer.normalizeQuestion(raw)
        }
        val groupMemberships = QuestionBankNormalizer.inferQuestionGroups(normalizedList.map { it.second })

        var questionsAdded = 0
        var occurrencesAdded = 0
        var imagesAdded = 0
        var conflictsRecorded = 0

        conn.inTransaction {
            imagesById.forEach { (imgId, bytes) ->
                if (conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = ?", imgId) == 0L) {
                    conn.execSQL("INSERT OR IGNORE INTO catalog_images(image_id, content) VALUES (?, ?)", arrayOf(imgId, bytes))
                    imagesAdded++
                }
            }

            var nextPos = conn.queryLong(
                "SELECT COALESCE(MAX(position), 0) FROM collection_questions WHERE collection_id = ?",
                collectionId,
            ).toInt()
            var nextRow = conn.queryLong(
                "SELECT COALESCE(MAX(row_number), 0) FROM question_occurrences WHERE source_file_id = ?",
                sfId.toString(),
            ).toInt()

            normalizedList.forEachIndexed { idx, (raw, nq) ->
                nextPos++
                nextRow++
                val existingQuality = conn.rawQuery(
                    "SELECT canonical_version_id, quality_score, normalized_answer FROM questions WHERE question_id = ?",
                    arrayOf(nq.questionId),
                ).use { c ->
                    if (c.moveToNext()) Triple(c.getString(0).orEmpty(), c.getInt(1), c.getString(2).orEmpty()) else null
                }

                val isNewQuestion = existingQuality == null
                if (isNewQuestion) {
                    conn.execSQL(
                        """INSERT INTO questions(
                            question_id, fingerprint, canonical_type, raw_type, source_code,
                            stem, normalized_stem, answer, normalized_answer, point, explanation,
                            canonical_version_id, quality_score
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                        arrayOf(
                            nq.questionId, nq.fingerprint, nq.canonicalType, nq.rawType, nq.sourceCode,
                            nq.stem, nq.normalizedStem, nq.answer, nq.normalizedAnswer, nq.point, nq.explanation,
                            nq.versionId, nq.qualityScore,
                        ),
                    )
                    nq.options.forEachIndexed { optIdx, text ->
                        conn.execSQL(
                            "INSERT OR REPLACE INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)",
                            arrayOf(nq.questionId, optIdx + 1, ('A'.code + optIdx).toChar().toString(), text, nq.normalizedOptions[optIdx]),
                        )
                    }
                    upsertFtsRow(conn, nq.questionId, nq.stem, nq.options, nq.point, nq.explanation)
                    questionsAdded++
                } else if (nq.qualityScore > existingQuality!!.second) {
                    conn.execSQL(
                        """UPDATE questions SET answer = ?, normalized_answer = ?, point = ?, explanation = ?,
                           canonical_version_id = ?, quality_score = ? WHERE question_id = ?""",
                        arrayOf(nq.answer, nq.normalizedAnswer, nq.point, nq.explanation, nq.versionId, nq.qualityScore, nq.questionId),
                    )
                    upsertFtsRow(conn, nq.questionId, nq.stem, nq.options, nq.point, nq.explanation)
                }

                // Content version
                conn.execSQL(
                    """INSERT OR IGNORE INTO question_versions(
                        version_id, question_id, raw_type, source_code, stem, options_json,
                        answer, normalized_answer, point, explanation, quality_score
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    arrayOf(
                        nq.versionId, nq.questionId, nq.rawType, nq.sourceCode, nq.displayStem,
                        JSONArray(nq.options).toString(), nq.answer, nq.normalizedAnswer, nq.point, nq.explanation, nq.qualityScore,
                    ),
                )

                // Version images
                nq.imageIds.forEachIndexed { imgIdx, imgId ->
                    if (conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = ?", imgId) > 0L) {
                        conn.execSQL(
                            "INSERT OR IGNORE INTO question_version_images(version_id, position, image_id) VALUES (?, ?, ?)",
                            arrayOf(nq.versionId, imgIdx + 1, imgId),
                        )
                    }
                }

                // Conflict recording if answer differs across sources
                if (existingQuality != null && existingQuality.third.isNotEmpty() &&
                    nq.normalizedAnswer.isNotEmpty() && existingQuality.third != nq.normalizedAnswer
                ) {
                    val conflictId = QuestionBankNormalizer.digest("cnf", "${nq.questionId}:${existingQuality.first}:${nq.versionId}", 24)
                    conn.execSQL(
                        "INSERT OR IGNORE INTO data_conflicts(conflict_id, question_id, canonical_version_id, observed_version_id, conflict_type, details_json) VALUES (?, ?, ?, ?, 'answer_mismatch', ?)",
                        arrayOf(
                            conflictId, nq.questionId, existingQuality.first, nq.versionId,
                            JSONObject().put("canonical", existingQuality.third).put("observed", nq.normalizedAnswer).toString(),
                        ),
                    )
                    conflictsRecorded++
                }

                // A3/A4 group membership
                groupMemberships[idx]?.let { gm ->
                    conn.execSQL(
                        "INSERT OR IGNORE INTO question_groups(group_id, shared_stem, normalized_shared_stem) VALUES (?, ?, ?)",
                        arrayOf(gm.groupId, gm.sharedStem, gm.normalizedSharedStem),
                    )
                    conn.execSQL(
                        "INSERT OR IGNORE INTO question_group_members(group_id, question_id, position, sub_stem, normalized_sub_stem) VALUES (?, ?, ?, ?, ?)",
                        arrayOf(gm.groupId, gm.questionId, gm.position, gm.subStem, gm.normalizedSubStem),
                    )
                }

                // Occurrence & collection placement
                val sheetName = raw.sheetName.ifBlank { "题目" }
                conn.execSQL(
                    """INSERT INTO question_occurrences(question_id, version_id, source_file_id, sheet_name, row_number, position)
                       VALUES (?, ?, ?, ?, ?, ?)""",
                    arrayOf(nq.questionId, nq.versionId, sfId, sheetName, nextRow, nextPos),
                )
                val occId = conn.queryLong("SELECT last_insert_rowid()")
                conn.execSQL(
                    "INSERT INTO collection_questions(collection_id, occurrence_id, question_id, position) VALUES (?, ?, ?, ?)",
                    arrayOf(collectionId, occId, nq.questionId, nextPos),
                )
                occurrencesAdded++
            }
        }
        cachedCollections = null
        ImportCommitResult(
            collectionsAdded = 0,
            questionsAdded = questionsAdded,
            occurrencesAdded = occurrencesAdded,
            imagesAdded = imagesAdded,
            conflictsRecorded = conflictsRecorded,
            skippedRows = skipped,
            summary = "已写入 $occurrencesAdded 条原题（新增规范题 $questionsAdded 道）",
        )
    }

    fun updateOccurrenceQuestion(
        occurrenceId: Long,
        rawType: String,
        stem: String,
        options: List<String>,
        answer: String,
        point: String,
        explanation: String,
        sourceCode: String = "",
    ): QuestionItem = lock.withLock {
        val conn = ensureCatalogOpen()
        val existing = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = true).firstOrNull()
            ?: error("原题记录不存在：$occurrenceId")
        val nq = QuestionBankNormalizer.normalizeQuestion(
            RawQuestionInput(
                rawType = rawType,
                stem = stem,
                options = options,
                answer = answer,
                point = point,
                explanation = explanation,
                sourceCode = sourceCode,
                imageIds = existing.imageIds,
            ),
        )
        conn.inTransaction {
            conn.execSQL(
                """UPDATE question_versions
                   SET raw_type = ?, source_code = ?, stem = ?, options_json = ?,
                       answer = ?, normalized_answer = ?, point = ?, explanation = ?, quality_score = ?
                   WHERE version_id = ?""",
                arrayOf(
                    nq.rawType, nq.sourceCode, nq.displayStem, JSONArray(nq.options).toString(),
                    nq.answer, nq.normalizedAnswer, nq.point, nq.explanation, nq.qualityScore, existing.versionId,
                ),
            )
            conn.execSQL(
                """UPDATE questions
                   SET canonical_type = ?, raw_type = ?, source_code = ?, stem = ?, normalized_stem = ?,
                       answer = ?, normalized_answer = ?, point = ?, explanation = ?, quality_score = ?
                   WHERE question_id = ?""",
                arrayOf(
                    nq.canonicalType, nq.rawType, nq.sourceCode, nq.stem, nq.normalizedStem,
                    nq.answer, nq.normalizedAnswer, nq.point, nq.explanation, nq.qualityScore, existing.questionId,
                ),
            )
            conn.execSQL("DELETE FROM question_options WHERE question_id = ?", arrayOf(existing.questionId))
            nq.options.forEachIndexed { idx, text ->
                conn.execSQL(
                    "INSERT INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)",
                    arrayOf(existing.questionId, idx + 1, ('A'.code + idx).toChar().toString(), text, nq.normalizedOptions[idx]),
                )
            }
            upsertFtsRow(conn, existing.questionId, nq.stem, nq.options, nq.point, nq.explanation)
        }
        getOccurrenceQuestions(listOf(occurrenceId), includeSolution = true).first()
    }

    fun deleteOccurrence(occurrenceId: Long): Boolean = lock.withLock {
        val conn = ensureCatalogOpen()
        val info = conn.rawQuery(
            "SELECT question_id, (SELECT collection_id FROM collection_questions WHERE occurrence_id = qo.occurrence_id LIMIT 1) FROM question_occurrences qo WHERE qo.occurrence_id = ?",
            arrayOf(occurrenceId.toString()),
        ).use { c -> if (c.moveToNext()) c.getString(0).orEmpty() to c.getString(1).orEmpty() else null }
            ?: return@withLock false
        conn.inTransaction {
            conn.execSQL("DELETE FROM collection_questions WHERE occurrence_id = ?", arrayOf(occurrenceId))
            conn.execSQL("DELETE FROM question_occurrences WHERE occurrence_id = ?", arrayOf(occurrenceId))
            val remaining = conn.queryLong("SELECT COUNT(*) FROM question_occurrences WHERE question_id = ?", info.first)
            if (remaining == 0L) {
                conn.execSQL("DELETE FROM question_fts4 WHERE question_id = ?", arrayOf(info.first))
                conn.execSQL("DELETE FROM questions WHERE question_id = ?", arrayOf(info.first))
            }
        }
        cachedCollections = null
        true
    }

    fun deleteCollection(collectionId: String): Boolean = lock.withLock {
        val conn = ensureCatalogOpen()
        val sfId = conn.queryLong("SELECT source_file_id FROM collections WHERE collection_id = ?", collectionId)
        if (sfId <= 0L) return@withLock false
        conn.inTransaction {
            conn.execSQL("DELETE FROM collections WHERE collection_id = ?", arrayOf(collectionId))
            conn.execSQL("DELETE FROM source_files WHERE source_file_id = ?", arrayOf(sfId))
            // Clean orphan questions no longer referenced by any occurrence
            val orphans = mutableListOf<String>()
            conn.rawQuery(
                "SELECT q.question_id FROM questions q WHERE NOT EXISTS (SELECT 1 FROM question_occurrences qo WHERE qo.question_id = q.question_id)",
            ).use { c -> while (c.moveToNext()) orphans += c.getString(0).orEmpty() }
            orphans.chunked(400).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                val args = chunk.toTypedArray<Any?>()
                conn.execSQL("DELETE FROM question_fts4 WHERE question_id IN ($ph)", args)
                conn.execSQL("DELETE FROM questions WHERE question_id IN ($ph)", args)
            }
        }
        cachedCollections = null
        true
    }

    fun clearAllCatalogData() = lock.withLock {
        val conn = ensureCatalogOpen()
        conn.inTransaction {
            listOf(
                "question_fts4", "question_version_images", "catalog_images", "data_conflicts",
                "collection_questions", "question_occurrences", "question_group_members", "question_groups",
                "question_versions", "question_options", "questions", "collections", "source_files", "import_runs",
            ).forEach { conn.execSQL("DELETE FROM $it") }
        }
        cachedCollections = null
    }

    /**
     * 直接导入 medical-web-server 生成的只读 `catalog.sqlite3`！
     * 绝不触碰其 FTS5 虚拟表（规避部分 Android 固件缺少 trigram/fts5 的问题），流式读取全部结构化表、
     * A3/A4 病例题组与 WebP 题图，并重建本地 FTS4 中文双字检索索引。
     */
    fun importExternalMedicalCatalogSqlite(
        sourceFile: File,
        replaceExisting: Boolean = false,
        onProgress: (String) -> Unit = {},
    ): ImportCommitResult = lock.withLock {
        val src = driver.openReadOnly(sourceFile)
        val dst = ensureCatalogOpen()
        var colsAdded = 0
        var qAdded = 0
        var occAdded = 0
        var imgAdded = 0
        var conflictsAdded = 0

        try {
            require(src.hasTable("questions") && src.hasTable("collections") && src.hasTable("question_occurrences")) {
                "该 SQLite 文件不是有效的题库 catalog（缺少 questions/collections/question_occurrences 表）"
            }
            if (replaceExisting) {
                onProgress("正在清理旧题库数据…")
                clearAllCatalogData()
            }

            val existingMaxSfId = dst.queryLong("SELECT COALESCE(MAX(source_file_id), 0) FROM source_files")
            val existingMaxOccId = dst.queryLong("SELECT COALESCE(MAX(occurrence_id), 0) FROM question_occurrences")
            val sfOffset = if (replaceExisting) 0L else existingMaxSfId
            val occOffset = if (replaceExisting) 0L else existingMaxOccId

            val sfIdRemap = hashMapOf<Long, Long>()
            val newQuestionIds = hashSetOf<String>()

            dst.inTransaction {
                onProgress("正在导入来源文件与题集目录…")
                val runId = "imp_sqlite_${UUID.randomUUID().toString().take(8)}"
                dst.execSQL(
                    "INSERT OR IGNORE INTO import_runs(run_id, snapshot_id, schema_revision, source_root, started_at, completed_at, status) VALUES (?, ?, 2, ?, ?, ?, 'complete')",
                    arrayOf(runId, runId, sourceFile.name, nowIso(), nowIso()),
                )

                src.rawQuery(
                    "SELECT source_file_id, relative_path, extension, sha256, size_bytes, exam, collection_kind, subject, title, year FROM source_files",
                ).use { c ->
                    while (c.moveToNext()) {
                        val oldSfId = c.getLong(0)
                        val relPath = c.getString(1).orEmpty()
                        val existingSf = dst.queryLong("SELECT source_file_id FROM source_files WHERE relative_path = ?", relPath)
                        if (existingSf > 0L) {
                            sfIdRemap[oldSfId] = existingSf
                        } else {
                            val targetSfId = oldSfId + sfOffset
                            dst.execSQL(
                                """INSERT INTO source_files(source_file_id, run_id, relative_path, extension, sha256, size_bytes, exam, collection_kind, subject, title, year)
                                   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                                arrayOf(
                                    targetSfId, runId, relPath, c.getString(2).orEmpty(), c.getString(3).orEmpty(),
                                    c.getLong(4), c.getString(5).orEmpty(), c.getString(6).orEmpty(),
                                    c.getString(7).orEmpty(), c.getString(8).orEmpty(),
                                    if (c.isNull(9)) null else c.getInt(9),
                                ),
                            )
                            sfIdRemap[oldSfId] = targetSfId
                        }
                    }
                }

                val skippedCollectionIds = hashSetOf<String>()
                src.rawQuery(
                    "SELECT collection_id, source_file_id, relative_path, extension, exam, collection_kind, subject, title, year FROM collections",
                ).use { c ->
                    while (c.moveToNext()) {
                        val colId = c.getString(0).orEmpty()
                        val mappedSfId = sfIdRemap[c.getLong(1)] ?: continue
                        val relPath = c.getString(2).orEmpty()
                        if (dst.queryLong("SELECT COUNT(*) FROM collections WHERE collection_id = ? OR relative_path = ?", colId, relPath) > 0L) {
                            skippedCollectionIds += colId
                            continue
                        }
                        dst.execSQL(
                            """INSERT INTO collections(collection_id, source_file_id, relative_path, extension, exam, collection_kind, subject, title, year)
                               VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                            arrayOf(
                                colId, mappedSfId, relPath, c.getString(3).orEmpty(), c.getString(4).orEmpty(),
                                c.getString(5).orEmpty(), c.getString(6).orEmpty(), c.getString(7).orEmpty(),
                                if (c.isNull(8)) null else c.getInt(8),
                            ),
                        )
                        colsAdded++
                    }
                }

                onProgress("正在导入规范题与选项…")
                src.rawQuery(
                    """SELECT question_id, fingerprint, canonical_type, raw_type, source_code,
                              stem, normalized_stem, answer, normalized_answer, point, explanation,
                              canonical_version_id, quality_score
                       FROM questions""",
                ).use { c ->
                    while (c.moveToNext()) {
                        val qId = c.getString(0).orEmpty()
                        val exists = dst.queryLong("SELECT COUNT(*) FROM questions WHERE question_id = ?", qId) > 0L
                        if (!exists) {
                            dst.execSQL(
                                """INSERT OR IGNORE INTO questions(
                                    question_id, fingerprint, canonical_type, raw_type, source_code,
                                    stem, normalized_stem, answer, normalized_answer, point, explanation,
                                    canonical_version_id, quality_score
                                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                                arrayOf(
                                    qId, c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(),
                                    c.getString(4).orEmpty(), c.getString(5).orEmpty(), c.getString(6).orEmpty(),
                                    c.getString(7).orEmpty(), c.getString(8).orEmpty(), c.getString(9).orEmpty(),
                                    c.getString(10).orEmpty(), c.getString(11), c.getInt(12),
                                ),
                            )
                            newQuestionIds += qId
                            qAdded++
                        }
                    }
                }

                src.rawQuery("SELECT question_id, position, label, text, normalized_text FROM question_options").use { c ->
                    while (c.moveToNext()) {
                        val qId = c.getString(0).orEmpty()
                        if (qId in newQuestionIds) {
                            dst.execSQL(
                                "INSERT OR IGNORE INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)",
                                arrayOf(qId, c.getInt(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getString(4).orEmpty()),
                            )
                        }
                    }
                }

                onProgress("正在导入原题版本与病例题组…")
                src.rawQuery(
                    """SELECT version_id, question_id, raw_type, source_code, stem, options_json,
                              answer, normalized_answer, point, explanation, quality_score
                       FROM question_versions""",
                ).use { c ->
                    while (c.moveToNext()) {
                        dst.execSQL(
                            """INSERT OR IGNORE INTO question_versions(
                                version_id, question_id, raw_type, source_code, stem, options_json,
                                answer, normalized_answer, point, explanation, quality_score
                            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                            arrayOf(
                                c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2).orEmpty(),
                                c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty(),
                                c.getString(6).orEmpty(), c.getString(7).orEmpty(), c.getString(8).orEmpty(),
                                c.getString(9).orEmpty(), c.getInt(10),
                            ),
                        )
                    }
                }

                if (src.hasTable("question_groups")) {
                    src.rawQuery("SELECT group_id, shared_stem, normalized_shared_stem FROM question_groups").use { c ->
                        while (c.moveToNext()) {
                            dst.execSQL(
                                "INSERT OR IGNORE INTO question_groups(group_id, shared_stem, normalized_shared_stem) VALUES (?, ?, ?)",
                                arrayOf(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2).orEmpty()),
                            )
                        }
                    }
                }
                if (src.hasTable("question_group_members")) {
                    src.rawQuery("SELECT group_id, question_id, position, sub_stem, normalized_sub_stem FROM question_group_members").use { c ->
                        while (c.moveToNext()) {
                            dst.execSQL(
                                "INSERT OR IGNORE INTO question_group_members(group_id, question_id, position, sub_stem, normalized_sub_stem) VALUES (?, ?, ?, ?, ?)",
                                arrayOf(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getInt(2), c.getString(3).orEmpty(), c.getString(4).orEmpty()),
                            )
                        }
                    }
                }

                onProgress("正在导入原题位置映射…")
                val occRemap = hashMapOf<Long, Long>()
                src.rawQuery("SELECT occurrence_id, question_id, version_id, source_file_id, sheet_name, row_number, position FROM question_occurrences").use { c ->
                    while (c.moveToNext()) {
                        val oldOccId = c.getLong(0)
                        val mappedSfId = sfIdRemap[c.getLong(3)] ?: continue
                        val newOccId = oldOccId + occOffset
                        dst.execSQL(
                            """INSERT OR IGNORE INTO question_occurrences(occurrence_id, question_id, version_id, source_file_id, sheet_name, row_number, position)
                               VALUES (?, ?, ?, ?, ?, ?, ?)""",
                            arrayOf(newOccId, c.getString(1).orEmpty(), c.getString(2).orEmpty(), mappedSfId, c.getString(4).orEmpty(), c.getInt(5), c.getInt(6)),
                        )
                        occRemap[oldOccId] = newOccId
                        occAdded++
                    }
                }

                src.rawQuery("SELECT collection_id, occurrence_id, question_id, position FROM collection_questions").use { c ->
                    while (c.moveToNext()) {
                        val colId = c.getString(0).orEmpty()
                        if (colId in skippedCollectionIds) continue
                        val mappedOcc = occRemap[c.getLong(1)] ?: continue
                        dst.execSQL(
                            "INSERT OR IGNORE INTO collection_questions(collection_id, occurrence_id, question_id, position) VALUES (?, ?, ?, ?)",
                            arrayOf(colId, mappedOcc, c.getString(2).orEmpty(), c.getInt(3)),
                        )
                    }
                }

                if (src.hasTable("data_conflicts")) {
                    src.rawQuery("SELECT conflict_id, question_id, canonical_version_id, observed_version_id, conflict_type, details_json FROM data_conflicts").use { c ->
                        while (c.moveToNext()) {
                            dst.execSQL(
                                "INSERT OR IGNORE INTO data_conflicts(conflict_id, question_id, canonical_version_id, observed_version_id, conflict_type, details_json) VALUES (?, ?, ?, ?, ?, ?)",
                                arrayOf(c.getString(0).orEmpty(), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty()),
                            )
                            conflictsAdded++
                        }
                    }
                }

                if (src.hasTable("catalog_images")) {
                    onProgress("正在导入题图资源…")
                    src.rawQuery("SELECT image_id, content FROM catalog_images").use { c ->
                        while (c.moveToNext()) {
                            val bytes = c.getBlob(1) ?: continue
                            dst.execSQL(
                                "INSERT OR IGNORE INTO catalog_images(image_id, content) VALUES (?, ?)",
                                arrayOf(c.getString(0).orEmpty(), bytes),
                            )
                            imgAdded++
                        }
                    }
                }
                if (src.hasTable("question_version_images")) {
                    src.rawQuery("SELECT version_id, position, image_id FROM question_version_images").use { c ->
                        while (c.moveToNext()) {
                            dst.execSQL(
                                "INSERT OR IGNORE INTO question_version_images(version_id, position, image_id) VALUES (?, ?, ?)",
                                arrayOf(c.getString(0).orEmpty(), c.getInt(1), c.getString(2).orEmpty()),
                            )
                        }
                    }
                }
            }

            onProgress("正在构建本地极速全文索引（共 $qAdded 道新题）…")
            rebuildFtsIndex(onlyQuestionIds = if (replaceExisting) null else newQuestionIds)
            cachedCollections = null

            ImportCommitResult(
                collectionsAdded = colsAdded,
                questionsAdded = qAdded,
                occurrencesAdded = occAdded,
                imagesAdded = imgAdded,
                conflictsRecorded = conflictsAdded,
                skippedRows = 0,
                summary = "已导入 $colsAdded 个题集、$qAdded 道规范题（$occAdded 条原题，$imgAdded 张题图）",
            )
        } finally {
            runCatching { src.close() }
        }
    }

    fun rebuildFtsIndex(onlyQuestionIds: Set<String>? = null) = lock.withLock {
        val conn = ensureCatalogOpen()
        val optionsMap = hashMapOf<String, MutableList<String>>()
        conn.rawQuery("SELECT question_id, text FROM question_options ORDER BY question_id, position").use { c ->
            while (c.moveToNext()) {
                val qId = c.getString(0).orEmpty()
                if (onlyQuestionIds == null || qId in onlyQuestionIds) {
                    optionsMap.getOrPut(qId) { mutableListOf() }.add(c.getString(1).orEmpty())
                }
            }
        }
        conn.inTransaction {
            if (onlyQuestionIds == null) {
                conn.execSQL("DELETE FROM question_fts4")
            }
            conn.rawQuery("SELECT question_id, stem, point, explanation FROM questions").use { c ->
                while (c.moveToNext()) {
                    val qId = c.getString(0).orEmpty()
                    if (onlyQuestionIds != null && qId !in onlyQuestionIds) continue
                    upsertFtsRow(
                        conn = conn,
                        questionId = qId,
                        stem = c.getString(1).orEmpty(),
                        options = optionsMap[qId].orEmpty(),
                        point = c.getString(2).orEmpty(),
                        explanation = c.getString(3).orEmpty(),
                    )
                }
            }
        }
    }

    // ==================== Streaming Export Helpers ====================

    fun exportCatalogOccurrences(
        collectionId: String = "",
        onRow: (QuestionItem) -> Unit,
    ) = lock.withLock {
        val conn = ensureCatalogOpen()
        val occIds = mutableListOf<Long>()
        val sql = if (collectionId.isNotBlank()) {
            "SELECT occurrence_id FROM collection_questions WHERE collection_id = ? ORDER BY position ASC"
        } else {
            "SELECT cq.occurrence_id FROM collection_questions cq JOIN collections c ON c.collection_id = cq.collection_id ORDER BY c.relative_path ASC, cq.position ASC"
        }
        val args = if (collectionId.isNotBlank()) arrayOf(collectionId) else emptyArray()
        conn.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) occIds += c.getLong(0)
        }
        occIds.chunked(300).forEach { chunk ->
            getOccurrenceQuestions(chunk, includeSolution = true).forEach(onRow)
        }
    }

    fun inspectExternalCatalogSqlite(sourceFile: File): Pair<Int, Int> {
        val src = driver.openReadOnly(sourceFile)
        return try {
            val qCount = if (src.hasTable("questions")) src.queryLong("SELECT COUNT(*) FROM questions").toInt() else 0
            val cCount = if (src.hasTable("collections")) src.queryLong("SELECT COUNT(*) FROM collections").toInt() else 0
            qCount to cCount
        } finally {
            runCatching { src.close() }
        }
    }

    // ==================== Private Helpers ====================

    private fun upsertFtsRow(
        conn: QbConnection,
        questionId: String,
        stem: String,
        options: List<String>,
        point: String,
        explanation: String,
    ) {
        conn.execSQL("DELETE FROM question_fts4 WHERE question_id = ?", arrayOf(questionId))
        conn.execSQL(
            "INSERT INTO question_fts4(question_id, stem_tokens, options_tokens, point_tokens, explanation_tokens) VALUES (?, ?, ?, ?, ?)",
            arrayOf(
                questionId,
                QuestionBankNormalizer.tokenizeForFts(stem),
                QuestionBankNormalizer.tokenizeForFts(options.joinToString("\n")),
                QuestionBankNormalizer.tokenizeForFts(point),
                QuestionBankNormalizer.tokenizeForFts(explanation),
            ),
        )
    }

    private fun buildQuestionFilterSql(exam: String, subject: String): Pair<String, List<String>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (exam.isNotBlank() || subject.isNotBlank()) {
            val subClauses = mutableListOf<String>()
            if (exam.isNotBlank()) {
                subClauses += "(sf.exam = ? OR sf.relative_path LIKE ?)"
                args += exam
                args += "$exam/%"
            }
            if (subject.isNotBlank()) {
                subClauses += "(sf.subject = ? OR sf.relative_path LIKE ?)"
                args += subject
                args += "%$subject%"
            }
            clauses += "AND EXISTS (SELECT 1 FROM question_occurrences qo JOIN source_files sf ON sf.source_file_id = qo.source_file_id WHERE qo.question_id = q.question_id AND ${subClauses.joinToString(" AND ")})"
        }
        return clauses.joinToString(" ") to args
    }

    private fun loadGroupsForQuestions(conn: QbConnection, questionIds: Set<String>): Map<String, List<QuestionGroupInfo>> {
        if (questionIds.isEmpty()) return emptyMap()
        val map = hashMapOf<String, MutableList<QuestionGroupInfo>>()
        questionIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            conn.rawQuery(
                """SELECT qgm.question_id, qgm.group_id, qgm.position, qg.shared_stem, qgm.sub_stem
                   FROM question_group_members qgm
                   JOIN question_groups qg ON qg.group_id = qgm.group_id
                   WHERE qgm.question_id IN ($ph)
                   ORDER BY qgm.question_id, qgm.group_id, qgm.position""",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    map.getOrPut(c.getString(0).orEmpty()) { mutableListOf() }.add(
                        QuestionGroupInfo(
                            groupId = c.getString(1).orEmpty(),
                            position = c.getInt(2),
                            sharedStem = c.getString(3).orEmpty(),
                            subStem = c.getString(4).orEmpty(),
                        ),
                    )
                }
            }
        }
        return map
    }

    private fun loadImagesForVersions(conn: QbConnection, versionIds: Set<String>): Map<String, List<String>> {
        if (versionIds.isEmpty()) return emptyMap()
        val map = hashMapOf<String, MutableList<String>>()
        versionIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            conn.rawQuery(
                "SELECT version_id, image_id FROM question_version_images WHERE version_id IN ($ph) ORDER BY version_id, position",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    map.getOrPut(c.getString(0).orEmpty()) { mutableListOf() }.add(c.getString(1).orEmpty())
                }
            }
        }
        return map
    }

    private fun parseOptionsJson(raw: String): List<QuestionOption> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val text = arr.optString(i).trim()
                if (text.isEmpty()) null else QuestionOption(i + 1, ('A'.code + i).toChar().toString(), text)
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeCitationsJson(citations: List<AiCitation>): String =
        JSONArray().apply {
            citations.forEach { c ->
                put(
                    JSONObject()
                        .put("question_id", c.questionId)
                        .put("occurrence_id", c.occurrenceId)
                        .put("collection_id", c.collectionId)
                        .put("type_label", c.typeLabel)
                        .put("stem_preview", c.stemPreview)
                        .put("display_path", c.displayPath),
                )
            }
        }.toString()

    private fun parseCitationsJson(raw: String): List<AiCitation> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val obj = arr.optJSONObject(i) ?: return@mapNotNull null
                AiCitation(
                    questionId = obj.optString("question_id"),
                    occurrenceId = obj.optLong("occurrence_id"),
                    collectionId = obj.optString("collection_id"),
                    typeLabel = obj.optString("type_label"),
                    stemPreview = obj.optString("stem_preview"),
                    displayPath = obj.optString("display_path"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private data class SessionGuard(
        val collectionId: String,
        val mode: PracticeMode,
        val status: String,
        val durationMs: Long,
        val archivedAt: String?,
    )

    private fun readSessionGuard(state: QbConnection, sessionId: String): SessionGuard =
        state.rawQuery(
            "SELECT collection_id, mode, status, duration_ms, archived_at FROM practice_sessions WHERE session_id = ? AND profile_id = ?",
            arrayOf(sessionId, PROFILE_ID),
        ).use { c ->
            require(c.moveToNext()) { "练习会话不存在：$sessionId" }
            SessionGuard(
                collectionId = c.getString(0).orEmpty(),
                mode = PracticeMode.fromWire(c.getString(1)),
                status = c.getString(2).orEmpty(),
                durationMs = c.getLong(3),
                archivedAt = c.getString(4),
            )
        }

    private data class SlotGuard(val occurrenceId: Long, val answeredAt: String?)

    private fun readSessionSlot(state: QbConnection, sessionId: String, position: Int): SlotGuard? =
        state.rawQuery(
            "SELECT occurrence_id, answered_at FROM practice_session_questions WHERE session_id = ? AND position = ?",
            arrayOf(sessionId, position.toString()),
        ).use { c ->
            if (c.moveToNext()) SlotGuard(c.getLong(0), c.getString(1)) else null
        }

    private fun nowIso(): String = Instant.now().toString()

    companion object {
        const val PROFILE_ID = "local"
    }
}
