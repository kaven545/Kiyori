package com.kiyori.feature.toolbox.screens.questionbank

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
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
    @Volatile
    private var cachedCollectionsById: Map<String, CollectionSummary>? = null
    @Volatile
    private var fts5Probed: Boolean = false
    @Volatile
    private var fts5Usable: Boolean = false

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
        cachedCollectionsById = null
        fts5Probed = false
        fts5Usable = false
    }

    private fun ensureCatalogOpen(): QbConnection {
        com.kiyori.data.backup.DataMaintenanceCoordinator.assertDatabaseOpenAllowed("question_bank_catalog_open")
        catalogConn?.let { return it }
        val conn = driver.openReadWrite(catalogFile)
        conn.execSQL("PRAGMA foreign_keys = ON")
        runCatching { conn.execSQL("PRAGMA journal_mode = WAL") }
        runCatching { conn.execSQL("PRAGMA synchronous = NORMAL") }
        runCatching { conn.execSQL("PRAGMA temp_store = MEMORY") }
        runCatching { conn.execSQL("PRAGMA cache_size = -16000") }
        initCatalogSchema(conn)
        // 首次浏览只打开目录；全文索引的计数/可用性探测留给搜索与索引消费者。
        catalogConn = conn
        return conn
    }

    /** 探测当前设备 SQLite 是否原生支持并可直接复用 medical-web-server 自带的 FTS5 trigram 虚表 `question_fts`。 */
    private fun probeFts5SupportLocked(conn: QbConnection): Boolean {
        val dirty = conn.queryString("SELECT value FROM schema_meta WHERE key = 'fts5_dirty'") == "1"
        if (dirty) {
            fts5Probed = true
            fts5Usable = false
            return false
        }
        val hasFts5Table = conn.queryLong(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'question_fts'",
        ) > 0L
        if (!hasFts5Table) {
            fts5Probed = true
            fts5Usable = false
            return false
        }
        val usable = runCatching {
            val qCount = conn.queryLong("SELECT COUNT(*) FROM questions")
            if (qCount <= 0L) return@runCatching false
            // 安全探针：验证设备 SQLite 编译了 fts5 与 trigram 分词器且虚表可读
            conn.rawQuery("SELECT question_id FROM question_fts WHERE question_fts MATCH '\"test\"' LIMIT 1").use { it.moveToNext() }
            val ftsCount = conn.queryLong("SELECT COUNT(*) FROM question_fts")
            ftsCount >= qCount
        }.getOrDefault(false)
        fts5Probed = true
        fts5Usable = usable
        return usable
    }

    private fun markCatalogMutatedForSearchLocked(conn: QbConnection) {
        if (fts5Usable) {
            fts5Usable = false
        }
        conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts5_dirty', '1')")
    }

    private fun ensureStateOpen(): QbConnection {
        com.kiyori.data.backup.DataMaintenanceCoordinator.assertDatabaseOpenAllowed("question_bank_state_open")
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
            // BANK-13: 为已有数据库幂等补齐试卷槽位冻结快照列，保证历史试卷与评分不随题库替换/编辑漂移。
            val psqCols = hashSetOf<String>()
            conn.rawQuery("PRAGMA table_info(practice_session_questions)").use { c ->
                while (c.moveToNext()) psqCols += c.getString(1).orEmpty().lowercase()
            }
            listOf(
                "snapshot_stem" to "TEXT",
                "snapshot_options_json" to "TEXT",
                "snapshot_answer" to "TEXT",
                "snapshot_normalized_answer" to "TEXT",
                "snapshot_point" to "TEXT",
                "snapshot_explanation" to "TEXT",
                "snapshot_canonical_type" to "TEXT",
                "snapshot_collection_id" to "TEXT",
            ).forEach { (col, colType) ->
                if (col !in psqCols) {
                    conn.execSQL("ALTER TABLE practice_session_questions ADD COLUMN $col $colType")
                }
            }
            // BANK-12: 为题目 AI 对话补齐 context_question_id，防止替换题库复用 occurrence_id 导致串用旧对话。
            val aiCols = hashSetOf<String>()
            conn.rawQuery("PRAGMA table_info(ai_conversations)").use { c ->
                while (c.moveToNext()) aiCols += c.getString(1).orEmpty().lowercase()
            }
            if ("context_question_id" !in aiCols) {
                conn.execSQL("ALTER TABLE ai_conversations ADD COLUMN context_question_id TEXT")
            }
            conn.execSQL("INSERT OR REPLACE INTO study_meta(key, value) VALUES ('schema_revision', '8')")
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
        cachedCollectionsById = list.associateBy { it.collectionId }
        list
    }

    fun invalidateCollectionCache() = lock.withLock {
        cachedCollections = null
        cachedCollectionsById = null
    }

    /** 按原题库目录层级浏览错题本或收藏夹（完整兼容 medical-web-server `/api/study/{wrong,favorites}/library`）。 */
    fun browseSavedLibrary(kind: String, parentPath: String = ""): List<LibraryEntry> = lock.withLock {
        val state = ensureStateOpen()
        // BANK-17: 在收藏/错题子集内统计已答数与错题数，避免直接借用整个题集的 answeredCount 造成“共 2 题已答 80 题”。
        data class SavedSubsetStats(val total: Int, val answered: Int, val wrong: Int)
        val statsByCollection = hashMapOf<String, SavedSubsetStats>()
        state.rawQuery(
            """SELECT si.collection_id,
                      COUNT(*) AS total_cnt,
                      SUM(CASE WHEN COALESCE(cqp.attempts, 0) > 0 THEN 1 ELSE 0 END) AS answered_cnt,
                      SUM(CASE WHEN COALESCE(cqp.wrong_count, 0) > 0 OR si.kind = 'wrong' THEN 1 ELSE 0 END) AS wrong_cnt
               FROM study_items si
               LEFT JOIN collection_question_progress cqp
                 ON cqp.profile_id = si.profile_id
                AND cqp.collection_id = si.collection_id
                AND cqp.occurrence_id = si.occurrence_id
               WHERE si.profile_id = ? AND si.kind = ? AND si.collection_id != ''
               GROUP BY si.collection_id""",
            arrayOf(PROFILE_ID, kind),
        ).use { c ->
            while (c.moveToNext()) {
                val cid = c.getString(0).orEmpty()
                if (cid.isNotEmpty()) {
                    statsByCollection[cid] = SavedSubsetStats(
                        total = c.getInt(1),
                        answered = c.getInt(2),
                        wrong = c.getInt(3),
                    )
                }
            }
        }
        if (statsByCollection.isEmpty()) return@withLock emptyList()

        val normalizedParent = QuestionBankOrdering.normalizeLibraryParent(parentPath)
        val collections = listAllCollections().filter { it.collectionId in statsByCollection }
        val folders = linkedMapOf<String, MutableList<Pair<CollectionSummary, SavedSubsetStats>>>()
        val files = mutableListOf<LibraryEntry>()

        for (col in collections) {
            val subset = statsByCollection[col.collectionId] ?: continue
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
                folders.getOrPut(childName) { mutableListOf() }.add(col to subset)
            } else {
                files += LibraryEntry(
                    name = QuestionBankOrdering.displayCollectionName(rel),
                    path = dp,
                    isFolder = false,
                    collectionId = col.collectionId,
                    questionCount = subset.total,
                    answeredCount = subset.answered,
                    wrongCount = if (kind == "wrong") subset.total else subset.wrong,
                    collectionCount = 1,
                    extension = col.extension,
                    rawRelativePath = col.relativePath,
                    year = col.year,
                )
            }
        }

        val folderEntries = folders.map { (name, items) ->
            val path = if (normalizedParent.isEmpty()) name else "$normalizedParent/$name"
            val totalSaved = items.sumOf { it.second.total }
            LibraryEntry(
                name = name,
                path = path,
                isFolder = true,
                questionCount = totalSaved,
                answeredCount = items.sumOf { it.second.answered },
                wrongCount = if (kind == "wrong") totalSaved else items.sumOf { it.second.wrong },
                collectionCount = items.size,
            )
        }
        QuestionBankOrdering.sortLibraryEntries(folderEntries, normalizedParent) +
            QuestionBankOrdering.sortLibraryEntries(files, normalizedParent)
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
        listAllCollections()
        val col = cachedCollectionsById?.get(collectionId) ?: return@withLock null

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
            val versionMetaMap = loadVersionMetaForQuestions(conn, qIds)

            for (row in rows) {
                val options = parseOptionsJson(row.optionsJson)
                val vMeta = versionMetaMap[row.questionId]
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
                    versionCount = vMeta?.first ?: 1,
                    hasConflict = vMeta?.second ?: false,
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
            val versionMetaMap = loadVersionMetaForQuestions(conn, chunk.toSet())

            for (r in qRows) {
                val sources = sourcesMap[r.questionId].orEmpty()
                val firstSource = sources.firstOrNull()
                val scorePair = scores[r.questionId]
                val vMeta = versionMetaMap[r.questionId]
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
                    versionCount = vMeta?.first ?: 1,
                    hasConflict = vMeta?.second ?: false,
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
        if (!fts5Probed) probeFts5SupportLocked(conn)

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

        // 3. 优先原生 FTS5 (trigram) 零重建检索；否则走本地 FTS4 中文双字索引
        val ftsTokens = QuestionBankNormalizer.buildFtsQueryTokens(queryBody)
        var usedFts = false
        if (fts5Usable && normalizedQuery.length >= 3 && candidates.size < safeLimit * 3) {
            val fts5Cols = buildList {
                if (SearchField.STEM in activeFields) {
                    add("stem")
                    add("options")
                }
                if (SearchField.POINT in activeFields) add("point")
                if (SearchField.EXPLANATION in activeFields) add("explanation")
            }
            if (fts5Cols.isNotEmpty()) {
                val safePhrase = queryBody.replace("\"", " ").trim()
                val rawTerms = safePhrase.split(Regex("\\s+")).filter { it.length >= 3 }.take(8)
                val baseExpr = if (rawTerms.isEmpty()) {
                    "\"$safePhrase\""
                } else {
                    rawTerms.joinToString(" AND ") { "\"$it\"" }
                }
                val matchExpr = if (fts5Cols.size == 4) {
                    baseExpr
                } else {
                    "{${fts5Cols.joinToString(" ")}} : ($baseExpr)"
                }
                runCatching {
                    conn.rawQuery(
                        """SELECT q.question_id, bm25(question_fts, 0.0, 8.0, 4.0, 2.0, 1.0) AS rank
                           FROM question_fts
                           JOIN questions q ON q.question_id = question_fts.question_id
                           WHERE question_fts MATCH ? $filterSql
                           ORDER BY rank, q.question_id
                           LIMIT ?""",
                        arrayOf(matchExpr, *filterArgs.toTypedArray(), (safeLimit * 5).coerceAtLeast(80).toString()),
                    ).use { c ->
                        var rank = 0
                        while (c.moveToNext()) {
                            rank++
                            addCandidate(c.getString(0).orEmpty(), 0.90 / (1.0 + rank * 0.03), "fts5")
                        }
                    }
                    usedFts = true
                }
            }
        }

        if (!usedFts) {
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
                            addCandidate(c.getString(0).orEmpty(), 0.85 / (1.0 + rank * 0.04), "fts4")
                        }
                    }
                }
            }
        }

        // 4. Answer 字段 / 短查询 / 后台建索引期间的无缝 LIKE 回退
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

    /** 读取所有规范题的 ID（轻量，供向量索引流式增量构建使用，避免一次性载入全部题干与选项导致 OOM）。 */
    fun loadAllEmbeddingQuestionIds(): List<String> = lock.withLock {
        val conn = ensureCatalogOpen()
        val ids = mutableListOf<String>()
        conn.rawQuery("SELECT question_id FROM questions ORDER BY question_id").use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0).orEmpty()
                if (id.isNotEmpty()) ids += id
            }
        }
        ids
    }

    /** 按批次读取指定规范题 ID 的嵌入文本（题型 + 题干 + 有序选项；不含答案/考点/解析）。 */
    fun loadEmbeddingInputsForIds(questionIds: List<String>): Map<String, String> = lock.withLock {
        if (questionIds.isEmpty()) return@withLock emptyMap()
        val conn = ensureCatalogOpen()
        val optionsMap = hashMapOf<String, MutableList<String>>()
        val result = LinkedHashMap<String, String>(questionIds.size)
        questionIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = chunk.toTypedArray()
            conn.rawQuery(
                "SELECT question_id, label, text FROM question_options WHERE question_id IN ($ph) ORDER BY question_id, position",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    optionsMap.getOrPut(c.getString(0).orEmpty()) { mutableListOf() }
                        .add("${c.getString(1)}. ${c.getString(2)}")
                }
            }
            conn.rawQuery(
                "SELECT question_id, raw_type, canonical_type, stem FROM questions WHERE question_id IN ($ph)",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0).orEmpty()
                    val label = QuestionBankOrdering.questionTypeLabel(c.getString(1), c.getString(2))
                    val stem = c.getString(3).orEmpty()
                    val opts = optionsMap[id].orEmpty().joinToString("\n")
                    result[id] = buildString {
                        append("[$label] ")
                        append(stem)
                        if (opts.isNotEmpty()) {
                            append("\n")
                            append(opts)
                        }
                    }
                }
            }
        }
        result
    }

    /** 读取所有规范题的嵌入文本（题型 + 题干 + 有序选项；不含答案/考点/解析）。 */
    fun loadAllEmbeddingInputs(): List<Pair<String, String>> = lock.withLock {
        val ids = loadAllEmbeddingQuestionIds()
        val map = loadEmbeddingInputsForIds(ids)
        ids.mapNotNull { id -> map[id]?.let { id to it } }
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

        // BANK-13: 建卷时冻结每道题的题面、选项、答案、解析与来源题集，防止后续替换题库或改题篡改历史卷。
        val slotSnapshots = getOccurrenceQuestions(orderedSlots.map { it.occurrenceId }, includeSolution = true)
            .associateBy { it.occurrenceId }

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
                val snap = slotSnapshots[slot.occurrenceId]
                val optionsJson = snap?.let { JSONArray(it.options.map { opt -> opt.text }).toString() }
                state.execSQL(
                    """INSERT INTO practice_session_questions(
                        session_id, position, question_id, occurrence_id, collection_position,
                        snapshot_stem, snapshot_options_json, snapshot_answer, snapshot_normalized_answer,
                        snapshot_point, snapshot_explanation, snapshot_canonical_type, snapshot_collection_id
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    arrayOf(
                        sessionId, idx + 1, slot.questionId, slot.occurrenceId, slot.collectionPosition,
                        snap?.stem, optionsJson, snap?.answer, snap?.normalizedAnswer,
                        snap?.point, snap?.explanation, snap?.canonicalType, snap?.collectionId?.ifBlank { collectionId } ?: collectionId,
                    ),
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
                val optionsJson = JSONArray(q.options.map { it.text }).toString()
                state.execSQL(
                    """INSERT INTO practice_session_questions(
                        session_id, position, question_id, occurrence_id, collection_position,
                        snapshot_stem, snapshot_options_json, snapshot_answer, snapshot_normalized_answer,
                        snapshot_point, snapshot_explanation, snapshot_canonical_type, snapshot_collection_id
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                    arrayOf(
                        sessionId, idx + 1, q.questionId, q.occurrenceId, q.collectionPosition,
                        q.stem, optionsJson, q.answer, q.normalizedAnswer,
                        q.point, q.explanation, q.canonicalType, q.collectionId,
                    ),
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
            val snapshotStem: String?,
            val snapshotOptionsJson: String?,
            val snapshotAnswer: String?,
            val snapshotNormalizedAnswer: String?,
            val snapshotPoint: String?,
            val snapshotExplanation: String?,
            val snapshotCanonicalType: String?,
            val snapshotCollectionId: String?,
        )
        val rows = mutableListOf<SlotRow>()
        state.rawQuery(
            """SELECT position, question_id, occurrence_id, collection_position,
                      submitted_answer, normalized_submitted_answer, is_correct, answered_at, elapsed_ms,
                      snapshot_stem, snapshot_options_json, snapshot_answer, snapshot_normalized_answer,
                      snapshot_point, snapshot_explanation, snapshot_canonical_type, snapshot_collection_id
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
                    snapshotStem = c.getString(9),
                    snapshotOptionsJson = c.getString(10),
                    snapshotAnswer = c.getString(11),
                    snapshotNormalizedAnswer = c.getString(12),
                    snapshotPoint = c.getString(13),
                    snapshotExplanation = c.getString(14),
                    snapshotCanonicalType = c.getString(15),
                    snapshotCollectionId = c.getString(16),
                )
            }
        }

        val occIds = rows.map { it.occurrenceId }
        val loadedQuestions = getOccurrenceQuestions(occIds, includeSolution = true).associateBy { it.occurrenceId }
        // BANK-12: 同时按 (occurrence_id, question_id) 匹配收藏/错题/笔记，防止替换题库后复用旧 occurrence_id 串用记录。
        val favKeys = hashSetOf<Pair<Long, String>>()
        val wrongKeys = hashSetOf<Pair<Long, String>>()
        val noteMap = hashMapOf<Pair<Long, String>, String>()

        occIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = arrayOf(PROFILE_ID, *chunk.map { it.toString() }.toTypedArray())
            state.rawQuery(
                "SELECT kind, occurrence_id, question_id FROM study_items WHERE profile_id = ? AND occurrence_id IN ($ph)",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    val key = c.getLong(1) to c.getString(2).orEmpty()
                    when (c.getString(0)) {
                        "favorite" -> favKeys += key
                        "wrong" -> wrongKeys += key
                    }
                }
            }
            state.rawQuery(
                "SELECT occurrence_id, question_id, body FROM question_notes WHERE profile_id = ? AND occurrence_id IN ($ph)",
                args,
            ).use { c ->
                while (c.moveToNext()) noteMap[c.getLong(0) to c.getString(1).orEmpty()] = c.getString(2).orEmpty()
            }
        }

        // 测试模式未交卷前严格保密答案、解析与对错计数
        val hideTestResults = header.mode == PracticeMode.TEST && header.status != "complete"

        fun frozenQuestionFor(row: SlotRow, live: QuestionItem?): QuestionItem? {
            val matchedLive = live?.takeIf { row.questionId.isBlank() || it.questionId == row.questionId }
            // BANK-13: 已交卷历史卷始终按建卷快照冻结还原；
            // 进行中会话若题目已被用户主动删除（live == null）则同步移除，若原槽位被替换或写时复制导致 questionId 漂移（live != null && matchedLive == null）则使用冻结快照。
            val hasSnapshot = !row.snapshotStem.isNullOrBlank()
            val shouldUseSnapshot = hasSnapshot && (
                header.status == "complete" || (live != null && matchedLive == null)
            )
            if (shouldUseSnapshot) {
                val snapOpts = parseSnapshotOptions(row.snapshotOptionsJson)
                val canonicalType = row.snapshotCanonicalType?.ifBlank { matchedLive?.canonicalType.orEmpty() } ?: matchedLive?.canonicalType.orEmpty()
                return (matchedLive ?: QuestionItem(
                    questionId = row.questionId,
                    occurrenceId = row.occurrenceId,
                    versionId = "",
                    canonicalType = canonicalType,
                    rawType = canonicalType,
                    typeLabel = canonicalType.ifBlank { "未知题型" },
                    typeOrder = QuestionBankOrdering.questionTypeOrder(canonicalType, canonicalType),
                    questionYear = null,
                    sourceCode = "",
                    stem = row.snapshotStem.orEmpty(),
                    options = snapOpts,
                    answer = row.snapshotAnswer,
                    normalizedAnswer = row.snapshotNormalizedAnswer,
                    point = row.snapshotPoint,
                    explanation = row.snapshotExplanation,
                    collectionId = row.snapshotCollectionId?.ifBlank { header.collectionId } ?: header.collectionId,
                    collectionPosition = row.collectionPosition,
                )).copy(
                    stem = row.snapshotStem.orEmpty(),
                    options = snapOpts,
                    answer = row.snapshotAnswer,
                    normalizedAnswer = row.snapshotNormalizedAnswer,
                    point = row.snapshotPoint,
                    explanation = row.snapshotExplanation,
                    canonicalType = canonicalType,
                    collectionId = row.snapshotCollectionId?.ifBlank { matchedLive?.collectionId ?: header.collectionId } ?: header.collectionId,
                )
            }
            return matchedLive
        }

        val items = rows.mapNotNull { row ->
            val fullQ = frozenQuestionFor(row, loadedQuestions[row.occurrenceId]) ?: return@mapNotNull null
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
            val identityKey = row.occurrenceId to fullQ.questionId
            PracticeSessionItem(
                position = row.position,
                question = safeQ,
                submittedAnswer = row.submittedAnswer,
                normalizedSubmittedAnswer = row.normalizedSubmitted,
                isCorrect = if (hideTestResults) null else row.isCorrect,
                answeredAt = row.answeredAt,
                elapsedMs = row.elapsedMs,
                isFavorite = identityKey in favKeys,
                isWrong = identityKey in wrongKeys,
                note = noteMap[identityKey].orEmpty(),
            )
        }

        // BANK-14: 统计与渲染集合一致，防止删题后出现“已答 2 / 共 1 题”或把末题游标压回前面。
        val renderedPositions = items.mapTo(HashSet()) { it.position }
        val renderedRows = rows.filter { it.position in renderedPositions }
        val answeredCount = renderedRows.count { it.answeredAt != null }
        val correctCount = if (hideTestResults) null else renderedRows.count { it.isCorrect == 1 }
        val wrongCount = if (hideTestResults) null else renderedRows.count { it.isCorrect == 0 }
        val ungradedCount = if (hideTestResults) null else renderedRows.count { it.answeredAt != null && it.isCorrect == null }
        val resolvedLastPosition = when {
            items.isEmpty() -> 1
            header.lastPosition in renderedPositions -> header.lastPosition
            else -> items.firstOrNull { it.position >= header.lastPosition }?.position ?: items.last().position
        }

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
            lastPosition = resolvedLastPosition,
            items = items,
        )
    }

    private fun parseSnapshotOptions(optionsJson: String?): List<QuestionOption> {
        if (optionsJson.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(optionsJson)
            List(arr.length()) { idx ->
                QuestionOption(
                    position = idx + 1,
                    label = ('A'.code + idx).toChar().toString(),
                    text = arr.optString(idx).orEmpty(),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun resolveSlotQuestionForGrading(slot: SlotGuard, sessionCollectionId: String): QuestionItem {
        val live = getOccurrenceQuestions(listOf(slot.occurrenceId), includeSolution = true).firstOrNull()
        val matchedLive = live?.takeIf { slot.questionId.isBlank() || it.questionId == slot.questionId }
        // BANK-13: 评分优先核对槽位冻结快照或匹配同一 question_id 的题目，绝不按替换后的无关新题给分。
        if (!slot.snapshotStem.isNullOrBlank()) {
            val snapOpts = parseSnapshotOptions(slot.snapshotOptionsJson)
            val canonicalType = slot.snapshotCanonicalType?.ifBlank { matchedLive?.canonicalType.orEmpty() } ?: matchedLive?.canonicalType.orEmpty()
            return (matchedLive ?: QuestionItem(
                questionId = slot.questionId,
                occurrenceId = slot.occurrenceId,
                versionId = "",
                canonicalType = canonicalType,
                rawType = canonicalType,
                typeLabel = canonicalType.ifBlank { "未知题型" },
                typeOrder = QuestionBankOrdering.questionTypeOrder(canonicalType, canonicalType),
                questionYear = null,
                sourceCode = "",
                stem = slot.snapshotStem,
                options = snapOpts,
                answer = slot.snapshotAnswer,
                normalizedAnswer = slot.snapshotNormalizedAnswer,
                point = slot.snapshotPoint,
                explanation = slot.snapshotExplanation,
                collectionId = slot.snapshotCollectionId?.ifBlank { sessionCollectionId } ?: sessionCollectionId,
            )).copy(
                stem = slot.snapshotStem,
                options = snapOpts,
                answer = slot.snapshotAnswer,
                normalizedAnswer = slot.snapshotNormalizedAnswer,
                point = slot.snapshotPoint,
                explanation = slot.snapshotExplanation,
                canonicalType = canonicalType,
                collectionId = slot.snapshotCollectionId?.ifBlank { matchedLive?.collectionId ?: sessionCollectionId } ?: sessionCollectionId,
            )
        }
        return matchedLive ?: error("原题记录已被替换或删除，无法安全评分（occurrenceId=${slot.occurrenceId}）")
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
        val fullQuestion = resolveSlotQuestionForGrading(slot, meta.collectionId)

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
            for ((pos, rawAns) in pendingAnswers) {
                if (rawAns.isBlank()) continue
                val slot = readSessionSlot(state, sessionId, pos)
                    ?: error("草稿题号超出范围：$pos")
                if (slot.answeredAt == null || meta.mode == PracticeMode.TEST) {
                    resolvedQuestions[pos] = resolveSlotQuestionForGrading(slot, meta.collectionId)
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
        // BANK-16: 跨题集错题/收藏练习中优先归属每道题自身的 collectionId，而非会话头的首个题集。
        val effectiveColId = question.collectionId.ifBlank { collectionId }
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

        // Auto-record wrong answer into wrong book; or auto-remove after N consecutive correct answers if configured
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
        } else if (isCorrect == 1) {
            val autoRemoveThreshold = state.queryString("SELECT value FROM bank_settings WHERE key = 'wrong_auto_remove_streak'")
                ?.toIntOrNull()?.coerceIn(0, 10) ?: 0
            if (autoRemoveThreshold > 0 && qStreak >= autoRemoveThreshold) {
                state.execSQL(
                    "DELETE FROM study_items WHERE profile_id = ? AND kind = 'wrong' AND occurrence_id = ?",
                    arrayOf(PROFILE_ID, question.occurrenceId),
                )
            }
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

    /** 一键归档当前未归档练习记录（statusFilter: all | active | complete）。 */
    fun archiveAllSessions(statusFilter: String = "all"): Int = lock.withLock {
        val state = ensureStateOpen()
        val now = nowIso()
        val statusClause = when (statusFilter.trim().lowercase()) {
            "active" -> "AND status = 'active'"
            "complete" -> "AND status = 'complete'"
            else -> ""
        }
        val count = state.queryLong(
            "SELECT COUNT(*) FROM practice_sessions WHERE profile_id = ? AND archived_at IS NULL $statusClause",
            PROFILE_ID,
        ).toInt()
        if (count > 0) {
            state.inTransaction {
                state.execSQL(
                    "UPDATE practice_sessions SET archived_at = ? WHERE profile_id = ? AND archived_at IS NULL $statusClause",
                    arrayOf(now, PROFILE_ID),
                )
            }
        }
        count
    }

    /** 一键恢复全部已归档练习记录。 */
    fun restoreAllArchivedSessions(): Int = lock.withLock {
        val state = ensureStateOpen()
        val count = state.queryLong(
            "SELECT COUNT(*) FROM practice_sessions WHERE profile_id = ? AND archived_at IS NOT NULL",
            PROFILE_ID,
        ).toInt()
        if (count > 0) {
            state.inTransaction {
                state.execSQL(
                    "UPDATE practice_sessions SET archived_at = NULL WHERE profile_id = ? AND archived_at IS NOT NULL",
                    arrayOf(PROFILE_ID),
                )
            }
        }
        count
    }

    /** 精确读取单道原题的私有笔记（不依赖分页遍历，并校验 question_id 防止换库串用）。 */
    fun getNoteForOccurrence(occurrenceId: Long): String = lock.withLock {
        val state = ensureStateOpen()
        val currentQId = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = false).firstOrNull()?.questionId
        if (!currentQId.isNullOrBlank()) {
            state.queryString(
                "SELECT body FROM question_notes WHERE profile_id = ? AND occurrence_id = ? AND question_id = ?",
                PROFILE_ID, occurrenceId.toString(), currentQId,
            ).orEmpty()
        } else {
            state.queryString(
                "SELECT body FROM question_notes WHERE profile_id = ? AND occurrence_id = ?",
                PROFILE_ID, occurrenceId.toString(),
            ).orEmpty()
        }
    }

    /** 将指定原题显式加入错题本（用于 AI 互动抽背答错自动记错题）。 */
    fun addWrongItem(occurrenceId: Long): Boolean = lock.withLock {
        val q = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = false).firstOrNull()
            ?: return@withLock false
        val state = ensureStateOpen()
        val itemKey = "occ:$occurrenceId"
        val now = nowIso()
        val prevWrong = state.queryLong(
            "SELECT wrong_count FROM study_items WHERE profile_id = ? AND kind = 'wrong' AND item_key = ?",
            PROFILE_ID, itemKey,
        ).toInt()
        state.inTransaction {
            state.execSQL(
                """INSERT INTO study_items(
                    profile_id, kind, item_key, occurrence_id, question_id, collection_id, relative_path, wrong_count, created_at, updated_at
                ) VALUES (?, 'wrong', ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(profile_id, kind, item_key) DO UPDATE SET
                    wrong_count = excluded.wrong_count,
                    updated_at = excluded.updated_at""",
                arrayOf(
                    PROFILE_ID,
                    itemKey,
                    occurrenceId,
                    q.questionId,
                    q.collectionId,
                    q.sources.firstOrNull()?.relativePath.orEmpty(),
                    prevWrong + 1,
                    now,
                    now,
                ),
            )
        }
        true
    }

    /** 返回所有正在进行中的测试会话关联的规范题 ID 集合，用于批量执行测试保密边界。 */
    fun getActiveTestQuestionIds(): Set<String> = lock.withLock {
        val state = ensureStateOpen()
        val ids = HashSet<String>()
        state.rawQuery(
            """SELECT DISTINCT psq.question_id
               FROM practice_session_questions psq
               JOIN practice_sessions ps ON ps.session_id = psq.session_id
               WHERE ps.profile_id = ? AND ps.mode = 'test' AND ps.status = 'active' AND ps.archived_at IS NULL""",
            arrayOf(PROFILE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                c.getString(0)?.takeIf { it.isNotBlank() }?.let(ids::add)
            }
        }
        ids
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
        val q = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = false).firstOrNull()
        val legacyKey = "occ:$occurrenceId"
        val scopedKey = q?.let { "occ:$occurrenceId:${it.questionId}" }
        // BANK-12: 仅当已有收藏记录的 question_id 与当前原题一致时才视为已收藏并取消，避免换库后点击收藏误删旧题记录。
        val matchedKey = if (q != null) {
            state.queryString(
                """SELECT item_key FROM study_items
                   WHERE profile_id = ? AND kind = 'favorite' AND occurrence_id = ? AND question_id = ?
                   LIMIT 1""",
                PROFILE_ID, occurrenceId.toString(), q.questionId,
            )
        } else {
            state.queryString(
                "SELECT item_key FROM study_items WHERE profile_id = ? AND kind = 'favorite' AND item_key = ? LIMIT 1",
                PROFILE_ID, legacyKey,
            )
        }
        if (matchedKey != null) {
            state.inTransaction {
                state.execSQL(
                    "DELETE FROM study_items WHERE profile_id = ? AND kind = 'favorite' AND item_key = ?",
                    arrayOf(PROFILE_ID, matchedKey),
                )
            }
            return@withLock false
        }
        val currentQ = q ?: error("找不到题目记录：$occurrenceId")
        val now = nowIso()
        val hasDifferentLegacy = state.queryLong(
            "SELECT COUNT(*) FROM study_items WHERE profile_id = ? AND kind = 'favorite' AND item_key = ? AND question_id != ?",
            PROFILE_ID, legacyKey, currentQ.questionId,
        ) > 0L
        val insertKey = if (hasDifferentLegacy && scopedKey != null) scopedKey else legacyKey
        state.inTransaction {
            state.execSQL(
                """INSERT OR REPLACE INTO study_items(
                    profile_id, kind, item_key, occurrence_id, question_id, collection_id, relative_path, wrong_count, created_at, updated_at
                ) VALUES (?, 'favorite', ?, ?, ?, ?, ?, 0, ?, ?)""",
                arrayOf(PROFILE_ID, insertKey, occurrenceId, currentQ.questionId, currentQ.collectionId, currentQ.sources.firstOrNull()?.relativePath.orEmpty(), now, now),
            )
        }
        true
    }

    /** BANK-17: 轻量全量查询已保存原题 ID（不受 listStudyItems 的 1000 条截断限制），且按当前题库身份过滤。 */
    fun listStudyItemOccurrenceIds(kind: String): Set<Long> = lock.withLock {
        val state = ensureStateOpen()
        val pairs = mutableListOf<Pair<Long, String>>()
        state.rawQuery(
            "SELECT occurrence_id, question_id FROM study_items WHERE profile_id = ? AND kind = ?",
            arrayOf(PROFILE_ID, kind),
        ).use { c ->
            while (c.moveToNext()) pairs += c.getLong(0) to c.getString(1).orEmpty()
        }
        if (pairs.isEmpty()) return@withLock emptySet()
        val conn = ensureCatalogOpen()
        val activeOccQId = hashMapOf<Long, String>()
        pairs.map { it.first }.distinct().chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            conn.rawQuery(
                "SELECT occurrence_id, question_id FROM question_occurrences WHERE occurrence_id IN ($ph)",
                chunk.map { it.toString() }.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) activeOccQId[c.getLong(0)] = c.getString(1).orEmpty()
            }
        }
        pairs.mapNotNull { (occId, qId) ->
            val liveQId = activeOccQId[occId]
            if (liveQId != null && (qId.isBlank() || liveQId == qId)) occId else null
        }.toHashSet()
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

    fun clearAllStudyItems(kind: String): Int = lock.withLock {
        val state = ensureStateOpen()
        val count = state.queryLong(
            "SELECT COUNT(*) FROM study_items WHERE profile_id = ? AND kind = ?",
            PROFILE_ID, kind,
        ).toInt()
        if (count > 0) {
            state.inTransaction {
                state.execSQL(
                    "DELETE FROM study_items WHERE profile_id = ? AND kind = ?",
                    arrayOf(PROFILE_ID, kind),
                )
            }
        }
        count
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
            // BANK-12: 仅当当前原题 question_id 与记录一致时才展示当前题干，避免换库后把新题题干套在旧记录上。
            val q = questions[item.occurrenceId]?.takeIf { item.questionId.isBlank() || it.questionId == item.questionId }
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
                   ON CONFLICT(profile_id, occurrence_id) DO UPDATE SET question_id = excluded.question_id, body = excluded.body, updated_at = excluded.updated_at""",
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
        val currentQId = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = false).firstOrNull()?.questionId
        val querySql = if (!currentQId.isNullOrBlank()) {
            """SELECT conversation_id, title, context_occurrence_id, context_collection_id, updated_at
               FROM ai_conversations
               WHERE profile_id = ? AND context_occurrence_id = ? AND (context_question_id IS NULL OR context_question_id = ?)
               ORDER BY updated_at DESC LIMIT 1"""
        } else {
            """SELECT conversation_id, title, context_occurrence_id, context_collection_id, updated_at
               FROM ai_conversations
               WHERE profile_id = ? AND context_occurrence_id = ?
               ORDER BY updated_at DESC LIMIT 1"""
        }
        val queryArgs = if (!currentQId.isNullOrBlank()) arrayOf(PROFILE_ID, occurrenceId.toString(), currentQId)
            else arrayOf(PROFILE_ID, occurrenceId.toString())
        state.rawQuery(querySql, queryArgs).use { c ->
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
        createAiConversation(title = title, contextOccurrenceId = occurrenceId, contextCollectionId = collectionId, contextQuestionId = currentQId)
    }

    fun createAiConversation(
        title: String = "新对话",
        contextOccurrenceId: Long? = null,
        contextCollectionId: String? = null,
        contextQuestionId: String? = null,
    ): AiConversationRecord = lock.withLock {
        val state = ensureStateOpen()
        val id = "ai_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = nowIso()
        state.inTransaction {
            state.execSQL(
                """INSERT INTO ai_conversations(conversation_id, profile_id, title, context_occurrence_id, context_collection_id, context_question_id, created_at, updated_at)
                   VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf(id, PROFILE_ID, title.trim().ifBlank { "新对话" }, contextOccurrenceId, contextCollectionId, contextQuestionId, now, now),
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

    /** 批量写入题目到指定题集（使用预编译语句 + 分块事务，含去重、多版本冲突检测、A3/A4 病例题组推断与 FTS4 增量索引）。 */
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

        val normalizedList = ArrayList<Pair<RawQuestionInput, NormalizedQuestionData>>(rawQuestions.size)
        var skipped = 0
        for (raw in rawQuestions) {
            val cleanedStem = QuestionBankNormalizer.displayText(raw.stem)
            if (cleanedStem.isEmpty()) {
                skipped++
                continue
            }
            normalizedList += raw to QuestionBankNormalizer.normalizeQuestion(raw)
        }
        if (normalizedList.isEmpty()) {
            return@withLock ImportCommitResult(0, 0, 0, 0, 0, skipped, "没有可导入的有效题目")
        }
        val groupMemberships = QuestionBankNormalizer.inferQuestionGroups(normalizedList.map { it.second })

        var questionsAdded = 0
        var occurrencesAdded = 0
        var imagesAdded = 0
        var conflictsRecorded = 0

        if (imagesById.isNotEmpty()) {
            conn.inTransaction {
                conn.compileStatement("INSERT OR IGNORE INTO catalog_images(image_id, content) VALUES (?, ?)").use { imgStmt ->
                    imagesById.forEach { (imgId, bytes) ->
                        if (conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = ?", imgId) == 0L) {
                            imgStmt.clearBindings()
                            imgStmt.bindString(1, imgId)
                            imgStmt.bindBlob(2, bytes)
                            imgStmt.execute()
                            imagesAdded++
                        }
                    }
                }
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

        val insertQuestionStmt = conn.compileStatement(
            """INSERT INTO questions(
                question_id, fingerprint, canonical_type, raw_type, source_code,
                stem, normalized_stem, answer, normalized_answer, point, explanation,
                canonical_version_id, quality_score
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        )
        val updateQuestionStmt = conn.compileStatement(
            """UPDATE questions SET answer = ?, normalized_answer = ?, point = ?, explanation = ?,
               canonical_version_id = ?, quality_score = ? WHERE question_id = ?""",
        )
        val insertOptionStmt = conn.compileStatement(
            "INSERT OR REPLACE INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)",
        )
        val insertVersionStmt = conn.compileStatement(
            """INSERT OR IGNORE INTO question_versions(
                version_id, question_id, raw_type, source_code, stem, options_json,
                answer, normalized_answer, point, explanation, quality_score
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
        )
        val insertVersionImgStmt = conn.compileStatement(
            "INSERT OR IGNORE INTO question_version_images(version_id, position, image_id) VALUES (?, ?, ?)",
        )
        val insertConflictStmt = conn.compileStatement(
            "INSERT OR IGNORE INTO data_conflicts(conflict_id, question_id, canonical_version_id, observed_version_id, conflict_type, details_json) VALUES (?, ?, ?, ?, 'answer_mismatch', ?)",
        )
        val insertGroupStmt = conn.compileStatement(
            "INSERT OR IGNORE INTO question_groups(group_id, shared_stem, normalized_shared_stem) VALUES (?, ?, ?)",
        )
        val insertGroupMemberStmt = conn.compileStatement(
            "INSERT OR IGNORE INTO question_group_members(group_id, question_id, position, sub_stem, normalized_sub_stem) VALUES (?, ?, ?, ?, ?)",
        )
        val insertOccStmt = conn.compileStatement(
            "INSERT INTO question_occurrences(question_id, version_id, source_file_id, sheet_name, row_number, position) VALUES (?, ?, ?, ?, ?, ?)",
        )
        val insertColQStmt = conn.compileStatement(
            "INSERT INTO collection_questions(collection_id, occurrence_id, question_id, position) VALUES (?, ?, ?, ?)",
        )
        val delFtsStmt = conn.compileStatement("DELETE FROM question_fts4 WHERE docid = ?")
        val insFtsStmt = conn.compileStatement(
            "INSERT INTO question_fts4(docid, question_id, stem_tokens, options_tokens, point_tokens, explanation_tokens) VALUES (?, ?, ?, ?, ?, ?)",
        )

        try {
            val chunkSize = 1500
            var offset = 0
            while (offset < normalizedList.size) {
                val end = minOf(offset + chunkSize, normalizedList.size)
                conn.inTransaction {
                    markCatalogMutatedForSearchLocked(conn)
                    for (idx in offset until end) {
                        val (raw, nq) = normalizedList[idx]
                        nextPos++
                        nextRow++
                        val existingQuality = conn.rawQuery(
                            "SELECT rowid, canonical_version_id, quality_score, normalized_answer FROM questions WHERE question_id = ?",
                            arrayOf(nq.questionId),
                        ).use { c ->
                            if (c.moveToNext()) {
                                arrayOf<Any>(c.getLong(0), c.getString(1).orEmpty(), c.getInt(2), c.getString(3).orEmpty())
                            } else null
                        }

                        if (existingQuality == null) {
                            insertQuestionStmt.clearBindings()
                            insertQuestionStmt.bindString(1, nq.questionId)
                            insertQuestionStmt.bindString(2, nq.fingerprint)
                            insertQuestionStmt.bindString(3, nq.canonicalType)
                            insertQuestionStmt.bindString(4, nq.rawType)
                            insertQuestionStmt.bindString(5, nq.sourceCode)
                            insertQuestionStmt.bindString(6, nq.stem)
                            insertQuestionStmt.bindString(7, nq.normalizedStem)
                            insertQuestionStmt.bindString(8, nq.answer)
                            insertQuestionStmt.bindString(9, nq.normalizedAnswer)
                            insertQuestionStmt.bindString(10, nq.point)
                            insertQuestionStmt.bindString(11, nq.explanation)
                            insertQuestionStmt.bindString(12, nq.versionId)
                            insertQuestionStmt.bindLong(13, nq.qualityScore.toLong())
                            val insertedRowId = insertQuestionStmt.executeInsert()

                            nq.options.forEachIndexed { optIdx, text ->
                                insertOptionStmt.clearBindings()
                                insertOptionStmt.bindString(1, nq.questionId)
                                insertOptionStmt.bindLong(2, (optIdx + 1).toLong())
                                insertOptionStmt.bindString(3, ('A'.code + optIdx).toChar().toString())
                                insertOptionStmt.bindString(4, text)
                                insertOptionStmt.bindString(5, nq.normalizedOptions[optIdx])
                                insertOptionStmt.execute()
                            }
                            if (insertedRowId > 0L) {
                                upsertFtsRowPreparedByDocId(
                                    delStmt = null,
                                    insStmt = insFtsStmt,
                                    docId = insertedRowId,
                                    questionId = nq.questionId,
                                    stem = nq.stem,
                                    optionsJoined = nq.options.joinToString("\n"),
                                    point = nq.point,
                                    explanation = nq.explanation,
                                )
                            }
                            questionsAdded++
                        } else if (nq.qualityScore > (existingQuality[2] as Int)) {
                            val existingRowId = existingQuality[0] as Long
                            updateQuestionStmt.clearBindings()
                            updateQuestionStmt.bindString(1, nq.answer)
                            updateQuestionStmt.bindString(2, nq.normalizedAnswer)
                            updateQuestionStmt.bindString(3, nq.point)
                            updateQuestionStmt.bindString(4, nq.explanation)
                            updateQuestionStmt.bindString(5, nq.versionId)
                            updateQuestionStmt.bindLong(6, nq.qualityScore.toLong())
                            updateQuestionStmt.bindString(7, nq.questionId)
                            updateQuestionStmt.execute()
                            upsertFtsRowPreparedByDocId(
                                delStmt = delFtsStmt,
                                insStmt = insFtsStmt,
                                docId = existingRowId,
                                questionId = nq.questionId,
                                stem = nq.stem,
                                optionsJoined = nq.options.joinToString("\n"),
                                point = nq.point,
                                explanation = nq.explanation,
                            )
                        }

                        insertVersionStmt.clearBindings()
                        insertVersionStmt.bindString(1, nq.versionId)
                        insertVersionStmt.bindString(2, nq.questionId)
                        insertVersionStmt.bindString(3, nq.rawType)
                        insertVersionStmt.bindString(4, nq.sourceCode)
                        insertVersionStmt.bindString(5, nq.displayStem)
                        insertVersionStmt.bindString(6, JSONArray(nq.options).toString())
                        insertVersionStmt.bindString(7, nq.answer)
                        insertVersionStmt.bindString(8, nq.normalizedAnswer)
                        insertVersionStmt.bindString(9, nq.point)
                        insertVersionStmt.bindString(10, nq.explanation)
                        insertVersionStmt.bindLong(11, nq.qualityScore.toLong())
                        insertVersionStmt.execute()

                        nq.imageIds.forEachIndexed { imgIdx, imgId ->
                            if (conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = ?", imgId) > 0L) {
                                insertVersionImgStmt.clearBindings()
                                insertVersionImgStmt.bindString(1, nq.versionId)
                                insertVersionImgStmt.bindLong(2, (imgIdx + 1).toLong())
                                insertVersionImgStmt.bindString(3, imgId)
                                insertVersionImgStmt.execute()
                            }
                        }

                        if (existingQuality != null && (existingQuality[3] as String).isNotEmpty() &&
                            nq.normalizedAnswer.isNotEmpty() && (existingQuality[3] as String) != nq.normalizedAnswer
                        ) {
                            val canonicalVerId = existingQuality[1] as String
                            val existingNormAns = existingQuality[3] as String
                            val conflictId = QuestionBankNormalizer.digest("cnf", "${nq.questionId}:$canonicalVerId:${nq.versionId}", 24)
                            insertConflictStmt.clearBindings()
                            insertConflictStmt.bindString(1, conflictId)
                            insertConflictStmt.bindString(2, nq.questionId)
                            insertConflictStmt.bindString(3, canonicalVerId)
                            insertConflictStmt.bindString(4, nq.versionId)
                            insertConflictStmt.bindString(
                                5,
                                JSONObject().put("canonical", existingNormAns).put("observed", nq.normalizedAnswer).toString(),
                            )
                            insertConflictStmt.execute()
                            conflictsRecorded++
                        }

                        groupMemberships[idx]?.let { gm ->
                            insertGroupStmt.clearBindings()
                            insertGroupStmt.bindString(1, gm.groupId)
                            insertGroupStmt.bindString(2, gm.sharedStem)
                            insertGroupStmt.bindString(3, gm.normalizedSharedStem)
                            insertGroupStmt.execute()

                            insertGroupMemberStmt.clearBindings()
                            insertGroupMemberStmt.bindString(1, gm.groupId)
                            insertGroupMemberStmt.bindString(2, gm.questionId)
                            insertGroupMemberStmt.bindLong(3, gm.position.toLong())
                            insertGroupMemberStmt.bindString(4, gm.subStem)
                            insertGroupMemberStmt.bindString(5, gm.normalizedSubStem)
                            insertGroupMemberStmt.execute()
                        }

                        val sheetName = raw.sheetName.ifBlank { "题目" }
                        insertOccStmt.clearBindings()
                        insertOccStmt.bindString(1, nq.questionId)
                        insertOccStmt.bindString(2, nq.versionId)
                        insertOccStmt.bindLong(3, sfId)
                        insertOccStmt.bindString(4, sheetName)
                        insertOccStmt.bindLong(5, nextRow.toLong())
                        insertOccStmt.bindLong(6, nextPos.toLong())
                        val occId = insertOccStmt.executeInsert()

                        insertColQStmt.clearBindings()
                        insertColQStmt.bindString(1, collectionId)
                        insertColQStmt.bindLong(2, occId)
                        insertColQStmt.bindString(3, nq.questionId)
                        insertColQStmt.bindLong(4, nextPos.toLong())
                        insertColQStmt.execute()
                        occurrencesAdded++
                    }
                }
                offset = end
            }
        } finally {
            runCatching { insertQuestionStmt.close() }
            runCatching { updateQuestionStmt.close() }
            runCatching { insertOptionStmt.close() }
            runCatching { insertVersionStmt.close() }
            runCatching { insertVersionImgStmt.close() }
            runCatching { insertConflictStmt.close() }
            runCatching { insertGroupStmt.close() }
            runCatching { insertGroupMemberStmt.close() }
            runCatching { insertOccStmt.close() }
            runCatching { insertColQStmt.close() }
            runCatching { delFtsStmt.close() }
            runCatching { insFtsStmt.close() }
        }
        cachedCollections = null
        cachedCollectionsById = null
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
        imageIds: List<String>? = null,
    ): QuestionItem = lock.withLock {
        val conn = ensureCatalogOpen()
        val existing = getOccurrenceQuestions(listOf(occurrenceId), includeSolution = true).firstOrNull()
            ?: error("原题记录不存在：$occurrenceId")
        val targetImageIds = imageIds ?: existing.imageIds
        val nq = QuestionBankNormalizer.normalizeQuestion(
            RawQuestionInput(
                rawType = rawType,
                stem = stem,
                options = options,
                answer = answer,
                point = point,
                explanation = explanation,
                sourceCode = sourceCode,
                imageIds = targetImageIds,
            ),
        )
        conn.inTransaction {
            markCatalogMutatedForSearchLocked(conn)
            // BANK-15: 写时复制新规范题与新版本（保留准确指纹），仅重绑本原题引用，绝不原地篡改其他题集共享的版本。
            val sharedVersionRefs = conn.queryLong(
                "SELECT COUNT(*) FROM question_occurrences WHERE version_id = ? AND occurrence_id != ?",
                existing.versionId, occurrenceId.toString(),
            )
            val sharedQuestionRefs = conn.queryLong(
                "SELECT COUNT(*) FROM question_occurrences WHERE question_id = ? AND occurrence_id != ?",
                existing.questionId, occurrenceId.toString(),
            )
            val optionsJson = JSONArray(nq.options).toString()
            val targetQuestionExists = conn.queryLong(
                "SELECT COUNT(*) FROM questions WHERE question_id = ?",
                nq.questionId,
            ) > 0L
            if (!targetQuestionExists) {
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
                nq.options.forEachIndexed { idx, text ->
                    conn.execSQL(
                        "INSERT OR REPLACE INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)",
                        arrayOf(nq.questionId, idx + 1, ('A'.code + idx).toChar().toString(), text, nq.normalizedOptions[idx]),
                    )
                }
            } else if (nq.questionId == existing.questionId && sharedQuestionRefs == 0L) {
                conn.execSQL(
                    """UPDATE questions
                       SET canonical_type = ?, raw_type = ?, source_code = ?, stem = ?, normalized_stem = ?,
                           answer = ?, normalized_answer = ?, point = ?, explanation = ?, canonical_version_id = ?, quality_score = ?
                       WHERE question_id = ?""",
                    arrayOf(
                        nq.canonicalType, nq.rawType, nq.sourceCode, nq.stem, nq.normalizedStem,
                        nq.answer, nq.normalizedAnswer, nq.point, nq.explanation, nq.versionId, nq.qualityScore, nq.questionId,
                    ),
                )
                conn.execSQL("DELETE FROM question_options WHERE question_id = ?", arrayOf(nq.questionId))
                nq.options.forEachIndexed { idx, text ->
                    conn.execSQL(
                        "INSERT INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)",
                        arrayOf(nq.questionId, idx + 1, ('A'.code + idx).toChar().toString(), text, nq.normalizedOptions[idx]),
                    )
                }
            }
            conn.execSQL(
                """INSERT OR REPLACE INTO question_versions(
                    version_id, question_id, raw_type, source_code, stem, options_json,
                    answer, normalized_answer, point, explanation, quality_score
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""",
                arrayOf(
                    nq.versionId, nq.questionId, nq.rawType, nq.sourceCode, nq.displayStem, optionsJson,
                    nq.answer, nq.normalizedAnswer, nq.point, nq.explanation, nq.qualityScore,
                ),
            )
            if (imageIds != null || nq.versionId != existing.versionId) {
                conn.execSQL("DELETE FROM question_version_images WHERE version_id = ?", arrayOf(nq.versionId))
                targetImageIds.forEachIndexed { idx, imgId ->
                    if (conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = ?", imgId) > 0L) {
                        conn.execSQL(
                            "INSERT OR IGNORE INTO question_version_images(version_id, position, image_id) VALUES (?, ?, ?)",
                            arrayOf(nq.versionId, idx + 1, imgId),
                        )
                    }
                }
            }
            if (nq.questionId != existing.questionId || nq.versionId != existing.versionId) {
                conn.execSQL(
                    "UPDATE question_occurrences SET question_id = ?, version_id = ? WHERE occurrence_id = ?",
                    arrayOf(nq.questionId, nq.versionId, occurrenceId),
                )
                conn.execSQL(
                    "UPDATE collection_questions SET question_id = ? WHERE occurrence_id = ?",
                    arrayOf(nq.questionId, occurrenceId),
                )
                if (sharedVersionRefs == 0L && existing.versionId != nq.versionId) {
                    conn.execSQL("DELETE FROM question_version_images WHERE version_id = ?", arrayOf(existing.versionId))
                    conn.execSQL("DELETE FROM question_versions WHERE version_id = ?", arrayOf(existing.versionId))
                }
                if (sharedQuestionRefs == 0L && existing.questionId != nq.questionId) {
                    val oldRowId = conn.queryLong("SELECT rowid FROM questions WHERE question_id = ?", existing.questionId)
                    if (oldRowId > 0L) conn.execSQL("DELETE FROM question_fts4 WHERE docid = ?", arrayOf(oldRowId))
                    deleteQuestionDependenciesLocked(conn, "question_id = ?", arrayOf(existing.questionId))
                }
            }
            upsertFtsRow(conn, nq.questionId, nq.stem, nq.options, nq.point, nq.explanation)
        }
        getOccurrenceQuestions(listOf(occurrenceId), includeSolution = true).first()
    }

    fun deleteOccurrence(occurrenceId: Long): Boolean = lock.withLock {
        val conn = ensureCatalogOpen()
        val info = conn.rawQuery(
            "SELECT question_id, (SELECT rowid FROM questions WHERE question_id = qo.question_id LIMIT 1) FROM question_occurrences qo WHERE qo.occurrence_id = ?",
            arrayOf(occurrenceId.toString()),
        ).use { c -> if (c.moveToNext()) c.getString(0).orEmpty() to c.getLong(1) else null }
            ?: return@withLock false
        conn.inTransaction {
            markCatalogMutatedForSearchLocked(conn)
            conn.execSQL("DELETE FROM collection_questions WHERE occurrence_id = ?", arrayOf(occurrenceId))
            conn.execSQL("DELETE FROM question_occurrences WHERE occurrence_id = ?", arrayOf(occurrenceId))
            val remaining = conn.queryLong("SELECT COUNT(*) FROM question_occurrences WHERE question_id = ?", info.first)
            if (remaining == 0L) {
                if (info.second > 0L) {
                    conn.execSQL("DELETE FROM question_fts4 WHERE docid = ?", arrayOf(info.second))
                }
                deleteQuestionDependenciesLocked(conn, "question_id = ?", arrayOf(info.first))
                pruneUnusedCatalogAssetsLocked(conn)
            }
        }
        cachedCollections = null
        cachedCollectionsById = null
        true
    }

    fun deleteCollection(collectionId: String): Boolean = deleteCollectionsBatch(listOf(collectionId)).first > 0

    /**
     * 批量删除指定题集并按 rowid O(log N) 清理孤立题目与 FTS4 词条，避免全表扫描卡顿。
     * @return Pair(实际删除的题集数, 清理的孤立题目数)
     */
    fun deleteCollectionsBatch(collectionIds: List<String>): Pair<Int, Int> = lock.withLock {
        val uniqueIds = collectionIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueIds.isEmpty()) return@withLock 0 to 0
        val conn = ensureCatalogOpen()

        val sfIds = mutableListOf<Long>()
        val existingColIds = mutableListOf<String>()
        uniqueIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            conn.rawQuery(
                "SELECT collection_id, source_file_id FROM collections WHERE collection_id IN ($ph)",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    existingColIds += c.getString(0).orEmpty()
                    sfIds += c.getLong(1)
                }
            }
        }
        if (existingColIds.isEmpty()) return@withLock 0 to 0

        // 若本次删除覆盖全部现有题集，直接走文件级极速重建以立即释放全部磁盘空间
        val totalCols = conn.queryLong("SELECT COUNT(*) FROM collections").toInt()
        if (existingColIds.size >= totalCols) {
            val totalQ = conn.queryLong("SELECT COUNT(*) FROM questions").toInt()
            clearAllCatalogDataLocked()
            return@withLock existingColIds.size to totalQ
        }

        var orphansDeleted = 0
        conn.inTransaction {
            markCatalogMutatedForSearchLocked(conn)
            // 仅检查本次来源涉及的题目，避免删除一个小题集也扫描整个百万题库。
            conn.execSQL("CREATE TEMP TABLE qb_deletion_candidates (question_rowid INTEGER PRIMARY KEY)")
            // 外部 catalog 保留自己的 schema；medical-web-server 的 source_file_id
            // 外键没有 ON DELETE CASCADE，不能依赖本地 CREATE TABLE IF NOT EXISTS 补齐。
            // 先删原题关联，再删原题、题集和来源，整个操作保持在同一事务中。
            sfIds.distinct().chunked(400).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                val args = chunk.toTypedArray<Any?>()
                conn.execSQL("INSERT OR IGNORE INTO qb_deletion_candidates SELECT q.rowid FROM questions q JOIN question_occurrences qo ON qo.question_id = q.question_id WHERE qo.source_file_id IN ($ph)", args)
                conn.execSQL("DELETE FROM collection_questions WHERE occurrence_id IN (SELECT occurrence_id FROM question_occurrences WHERE source_file_id IN ($ph))", args)
                conn.execSQL("DELETE FROM collection_questions WHERE collection_id IN (SELECT collection_id FROM collections WHERE source_file_id IN ($ph))", args)
                conn.execSQL("DELETE FROM question_occurrences WHERE source_file_id IN ($ph)", args)
                conn.execSQL("DELETE FROM collections WHERE source_file_id IN ($ph)", args)
                conn.execSQL("DELETE FROM source_files WHERE source_file_id IN ($ph)", args)
            }
            val orphanRowIds = mutableListOf<Long>()
            conn.rawQuery(
                "SELECT q.rowid FROM qb_deletion_candidates d JOIN questions q ON q.rowid = d.question_rowid WHERE NOT EXISTS (SELECT 1 FROM question_occurrences qo WHERE qo.question_id = q.question_id)",
            ).use { c -> while (c.moveToNext()) orphanRowIds += c.getLong(0) }
            orphansDeleted = orphanRowIds.size
            orphanRowIds.chunked(400).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                val args = chunk.toTypedArray<Any?>()
                conn.execSQL("DELETE FROM question_fts4 WHERE docid IN ($ph)", args)
                deleteQuestionDependenciesLocked(conn, "rowid IN ($ph)", args)
            }
            pruneUnusedCatalogAssetsLocked(conn)
            conn.execSQL("DROP TABLE qb_deletion_candidates")
            // 同步清理空导入批次记录
            conn.execSQL("DELETE FROM import_runs WHERE NOT EXISTS (SELECT 1 FROM source_files sf WHERE sf.run_id = import_runs.run_id)")
        }
        cachedCollections = null
        cachedCollectionsById = null
        existingColIds.size to orphansDeleted
    }

    /** 先解除外部库中不级联的题图/冲突版本引用，再删除规范题；学习库完全不参与。 */
    private fun deleteQuestionDependenciesLocked(conn: QbConnection, predicate: String, args: Array<Any?>) {
        val questions = "SELECT question_id FROM questions WHERE $predicate"
        val versions = "SELECT version_id FROM question_versions WHERE question_id IN ($questions)"
        conn.execSQL("DELETE FROM question_version_images WHERE version_id IN ($versions)", args)
        conn.execSQL("DELETE FROM data_conflicts WHERE question_id IN ($questions)", args)
        conn.execSQL("DELETE FROM question_group_members WHERE question_id IN ($questions)", args)
        conn.execSQL("DELETE FROM question_options WHERE question_id IN ($questions)", args)
        conn.execSQL("DELETE FROM question_versions WHERE question_id IN ($questions)", args)
        conn.execSQL("DELETE FROM questions WHERE $predicate", args)
    }

    private fun pruneUnusedCatalogAssetsLocked(conn: QbConnection) {
        conn.execSQL("DELETE FROM question_groups WHERE NOT EXISTS (SELECT 1 FROM question_group_members m WHERE m.group_id = question_groups.group_id)")
        conn.execSQL("DELETE FROM catalog_images WHERE image_id NOT IN (SELECT image_id FROM question_version_images)")
    }

    /** 按文件夹路径整目录删除其下所有题集与孤立题目。 */
    fun deleteFolder(folderPath: String): Pair<Int, Int> = lock.withLock {
        val normalized = QuestionBankOrdering.normalizeLibraryParent(folderPath)
        if (normalized.isEmpty()) return@withLock 0 to 0
        val prefix = "$normalized/"
        val matchingIds = listAllCollections()
            .filter { col ->
                val dp = col.displayPath.trim('/')
                dp == normalized || dp.startsWith(prefix)
            }
            .map { it.collectionId }
        deleteCollectionsBatch(matchingIds)
    }

    /** 重命名文件夹（同步更新其下全部题集的路径、分类元数据及学习状态引用）。 */
    fun renameFolder(oldFolderPath: String, newFolderName: String): Int = lock.withLock {
        val normalizedOld = QuestionBankOrdering.normalizeLibraryParent(oldFolderPath)
        val cleanedNew = newFolderName.trim().replace('/', '_')
        require(normalizedOld.isNotEmpty() && cleanedNew.isNotEmpty()) { "文件夹名称不能为空" }
        val parentPath = normalizedOld.substringBeforeLast('/', "")
        val newFolderPath = if (parentPath.isEmpty()) cleanedNew else "$parentPath/$cleanedNew"
        if (newFolderPath == normalizedOld) return@withLock 0

        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()
        val prefix = "$normalizedOld/"
        val targets = listAllCollections().filter { col ->
            val dp = col.displayPath.trim('/')
            dp == normalizedOld || dp.startsWith(prefix)
        }
        if (targets.isEmpty()) return@withLock 0

        var updated = 0
        conn.inTransaction {
            state.inTransaction {
                for (col in targets) {
                    val dp = col.displayPath.trim('/')
                    val suffix = dp.removePrefix(normalizedOld)
                    val nextDisplay = "$newFolderPath$suffix"
                    val ext = col.extension.ifBlank { ".manual" }
                    val parts = nextDisplay.split('/').filter { it.isNotBlank() }
                    val fileName = parts.lastOrNull()?.let {
                        if (it.endsWith(ext, ignoreCase = true)) it else "$it$ext"
                    } ?: "${col.title}$ext"
                    val nextRelPath = (parts.dropLast(1) + fileName).joinToString("/")
                    val nextExam = parts.getOrNull(0).orEmpty()
                    val nextKind = if (parts.size >= 4) parts[1] else ""
                    val nextSubject = when {
                        parts.size >= 4 -> parts[2]
                        parts.size == 3 -> parts[1]
                        else -> ""
                    }
                    val sfId = conn.queryLong("SELECT source_file_id FROM collections WHERE collection_id = ?", col.collectionId)
                    if (sfId <= 0L) continue
                    conn.execSQL(
                        "UPDATE source_files SET relative_path = ?, exam = ?, collection_kind = ?, subject = ? WHERE source_file_id = ?",
                        arrayOf(nextRelPath, nextExam, nextKind, nextSubject, sfId),
                    )
                    conn.execSQL(
                        "UPDATE collections SET relative_path = ?, exam = ?, collection_kind = ?, subject = ? WHERE collection_id = ?",
                        arrayOf(nextRelPath, nextExam, nextKind, nextSubject, col.collectionId),
                    )
                    state.execSQL(
                        "UPDATE study_items SET relative_path = ? WHERE profile_id = ? AND collection_id = ?",
                        arrayOf(nextRelPath, PROFILE_ID, col.collectionId),
                    )
                    state.execSQL(
                        "UPDATE practice_sessions SET display_path = ? WHERE profile_id = ? AND collection_id = ?",
                        arrayOf(QuestionBankOrdering.displayLibraryPath(nextRelPath), PROFILE_ID, col.collectionId),
                    )
                    updated++
                }
            }
        }
        cachedCollections = null
        cachedCollectionsById = null
        updated
    }

    /** 列出所有导入/构建来源批次（便于一键整包删除导入的 catalog.sqlite3 / ZIP / 单文件）。 */
    fun listImportRuns(): List<ImportRunSummary> = lock.withLock {
        val conn = ensureCatalogOpen()
        val lastCatalogName = conn.queryString("SELECT value FROM schema_meta WHERE key = 'last_imported_catalog_name'").orEmpty()
        val runs = mutableListOf<ImportRunSummary>()
        conn.rawQuery(
            """SELECT sf.run_id,
                      COALESCE(ir.source_root, ''),
                      COALESCE(ir.started_at, ''),
                      COUNT(DISTINCT c.collection_id) AS col_cnt,
                      COUNT(DISTINCT cq.question_id) AS q_cnt
               FROM source_files sf
               JOIN collections c ON c.source_file_id = sf.source_file_id
               LEFT JOIN import_runs ir ON ir.run_id = sf.run_id
               LEFT JOIN collection_questions cq ON cq.collection_id = c.collection_id
               GROUP BY sf.run_id
               ORDER BY COALESCE(ir.started_at, '') DESC, col_cnt DESC""",
        ).use { c ->
            while (c.moveToNext()) {
                val runId = c.getString(0).orEmpty()
                val rawSource = c.getString(1).orEmpty()
                val startedAt = c.getString(2).orEmpty()
                val colCnt = c.getInt(3)
                val qCnt = c.getInt(4)
                val friendlyName = when {
                    runId == "manual" -> "自建与手动导入题库"
                    rawSource.isNotBlank() && rawSource != "data" -> rawSource
                    lastCatalogName.isNotBlank() -> lastCatalogName
                    else -> "外部 SQLite 题库包 ($runId)"
                }
                runs += ImportRunSummary(
                    runId = runId,
                    sourceName = friendlyName,
                    startedAt = startedAt,
                    collectionCount = colCnt,
                    questionCount = qCnt,
                )
            }
        }
        runs
    }

    /** 一键删除某个导入来源批次的全部题集与独有题目。 */
    fun deleteImportRun(runId: String): Pair<Int, Int> = lock.withLock {
        val colIds = run {
            val conn = ensureCatalogOpen()
            val list = mutableListOf<String>()
            conn.rawQuery(
                """SELECT c.collection_id
                   FROM collections c
                   JOIN source_files sf ON sf.source_file_id = c.source_file_id
                   WHERE sf.run_id = ?""",
                arrayOf(runId),
            ).use { c -> while (c.moveToNext()) list += c.getString(0).orEmpty() }
            list
        }
        deleteCollectionsBatch(colIds)
    }

    /** 极速清空全部题库文件并立刻回收磁盘空间（不触碰个人学习记录 study_state.sqlite3）。 */
    fun clearAllCatalogData() = lock.withLock {
        clearAllCatalogDataLocked()
    }

    private fun clearAllCatalogDataLocked() {
        runCatching { catalogConn?.close() }
        catalogConn = null
        cachedCollections = null
        cachedCollectionsById = null
        fts5Probed = false
        fts5Usable = false

        runCatching { File(rootDir, "catalog.sqlite3-wal").delete() }
        runCatching { File(rootDir, "catalog.sqlite3-shm").delete() }
        val deleted = !catalogFile.exists() || catalogFile.delete()
        if (!deleted) {
            // 极端文件系统锁场景回退到表级清空
            val conn = ensureCatalogOpen()
            conn.inTransaction {
                listOf(
                    "question_fts4", "question_version_images", "catalog_images", "data_conflicts",
                    "collection_questions", "question_occurrences", "question_group_members", "question_groups",
                    "question_versions", "question_options", "questions", "collections", "source_files", "import_runs",
                ).forEach { conn.execSQL("DELETE FROM $it") }
                conn.execSQL("DELETE FROM schema_meta WHERE key IN ('fts4_indexed_rowid', 'fts4_indexed_count', 'fts4_target_count', 'fts4_user_paused', 'fts5_dirty', 'last_imported_catalog_name')")
            }
        } else {
            ensureCatalogOpen()
        }
    }

    fun getStorageStats(vectorBytes: Long = 0L): QuestionBankStorageStats {
        fun dbSize(base: File): Long {
            var sum = 0L
            if (base.isFile) sum += base.length()
            val wal = File(base.parentFile, "${base.name}-wal")
            val shm = File(base.parentFile, "${base.name}-shm")
            if (wal.isFile) sum += wal.length()
            if (shm.isFile) sum += shm.length()
            return sum
        }
        return QuestionBankStorageStats(
            catalogBytes = dbSize(catalogFile),
            stateBytes = dbSize(stateFile),
            vectorBytes = vectorBytes.coerceAtLeast(0L),
        )
    }

    // ==================== Collection Management, Multi-Version Conflicts, Mock Exam & Weak Points ====================

    /** 查询某道规范题在全部来源文件中的多版本内容与答案冲突详情。 */
    fun getQuestionVersions(questionId: String): QuestionConflictDetail = lock.withLock {
        val conn = ensureCatalogOpen()
        val canonicalVersionId = conn.queryString(
            "SELECT COALESCE(canonical_version_id, '') FROM questions WHERE question_id = ?",
            questionId,
        ).orEmpty()
        val conflictCount = conn.queryLong(
            "SELECT COUNT(*) FROM data_conflicts WHERE question_id = ?",
            questionId,
        ).toInt()

        val sourcesByVersion = hashMapOf<String, MutableList<QuestionSourceRef>>()
        conn.rawQuery(
            """SELECT qo.version_id, qo.occurrence_id, qo.sheet_name, qo.row_number,
                      COALESCE(cq.collection_id, ''), COALESCE(cq.position, qo.position),
                      sf.relative_path, sf.exam, sf.collection_kind, sf.subject, sf.title, sf.year
               FROM question_occurrences qo
               JOIN source_files sf ON sf.source_file_id = qo.source_file_id
               LEFT JOIN collection_questions cq ON cq.occurrence_id = qo.occurrence_id
               WHERE qo.question_id = ?
               ORDER BY qo.occurrence_id ASC""",
            arrayOf(questionId),
        ).use { c ->
            while (c.moveToNext()) {
                val vId = c.getString(0).orEmpty()
                val rel = c.getString(6).orEmpty()
                sourcesByVersion.getOrPut(vId) { mutableListOf() }.add(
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

        val versions = mutableListOf<QuestionVersionRecord>()
        conn.rawQuery(
            """SELECT version_id, raw_type, source_code, stem, options_json,
                      answer, normalized_answer, point, explanation, quality_score
               FROM question_versions
               WHERE question_id = ?
               ORDER BY CASE WHEN version_id = ? THEN 0 ELSE 1 END, quality_score DESC""",
            arrayOf(questionId, canonicalVersionId),
        ).use { c ->
            while (c.moveToNext()) {
                val vId = c.getString(0).orEmpty()
                versions += QuestionVersionRecord(
                    versionId = vId,
                    questionId = questionId,
                    rawType = c.getString(1).orEmpty(),
                    sourceCode = c.getString(2).orEmpty(),
                    stem = c.getString(3).orEmpty(),
                    options = parseOptionsJson(c.getString(4).orEmpty()),
                    answer = c.getString(5).orEmpty(),
                    normalizedAnswer = c.getString(6).orEmpty(),
                    point = c.getString(7).orEmpty(),
                    explanation = c.getString(8).orEmpty(),
                    qualityScore = c.getInt(9),
                    isCanonical = vId == canonicalVersionId,
                    sources = sourcesByVersion[vId].orEmpty(),
                )
            }
        }
        val distinctAnswers = versions.map { it.normalizedAnswer }.filter { it.isNotBlank() }.toSet()
        QuestionConflictDetail(
            questionId = questionId,
            canonicalVersionId = canonicalVersionId,
            versions = versions,
            conflictCount = conflictCount,
            hasAnswerConflict = conflictCount > 0 || distinctAnswers.size > 1,
        )
    }

    /** 重命名或移动题集目录路径，并同步维护学习状态中的路径引用。 */
    fun renameOrMoveCollection(
        collectionId: String,
        newTitle: String,
        newExam: String = "",
        newKind: String = "",
        newSubject: String = "",
    ): CollectionSummary = lock.withLock {
        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()
        listAllCollections()
        val existing = cachedCollectionsById?.get(collectionId) ?: error("题集不存在：$collectionId")
        val resolvedTitle = newTitle.trim().ifBlank { existing.title }
        val resolvedExam = newExam.trim().ifBlank { existing.exam.ifBlank { "自建题库" } }
        val resolvedKind = newKind.trim()
        val resolvedSubject = newSubject.trim()
        val ext = existing.extension.ifBlank { ".manual" }
        val safeFileName = resolvedTitle.replace('/', '_').let {
            if (it.endsWith(ext, ignoreCase = true)) it else "$it$ext"
        }
        val newRelPath = listOf(resolvedExam, resolvedKind, resolvedSubject, safeFileName)
            .map { it.trim().trim('/') }
            .filter { it.isNotEmpty() }
            .joinToString("/")

        val sfId = conn.queryLong("SELECT source_file_id FROM collections WHERE collection_id = ?", collectionId)
        require(sfId > 0L) { "题集源文件记录缺失：$collectionId" }
        val collision = conn.queryLong(
            "SELECT COUNT(*) FROM source_files WHERE relative_path = ? AND source_file_id != ?",
            newRelPath, sfId.toString(),
        )
        require(collision == 0L) { "目标路径已存在同名题集：$newRelPath" }

        conn.inTransaction {
            conn.execSQL(
                """UPDATE source_files
                   SET relative_path = ?, exam = ?, collection_kind = ?, subject = ?, title = ?
                   WHERE source_file_id = ?""",
                arrayOf(newRelPath, resolvedExam, resolvedKind, resolvedSubject, resolvedTitle, sfId),
            )
            conn.execSQL(
                """UPDATE collections
                   SET relative_path = ?, exam = ?, collection_kind = ?, subject = ?, title = ?
                   WHERE collection_id = ?""",
                arrayOf(newRelPath, resolvedExam, resolvedKind, resolvedSubject, resolvedTitle, collectionId),
            )
        }
        state.inTransaction {
            state.execSQL(
                "UPDATE study_items SET relative_path = ? WHERE profile_id = ? AND collection_id = ?",
                arrayOf(newRelPath, PROFILE_ID, collectionId),
            )
            state.execSQL(
                "UPDATE practice_sessions SET display_path = ? WHERE profile_id = ? AND collection_id = ?",
                arrayOf(QuestionBankOrdering.displayLibraryPath(newRelPath), PROFILE_ID, collectionId),
            )
        }
        cachedCollections = null
        cachedCollectionsById = null
        listAllCollections().first { it.collectionId == collectionId }
    }

    /** 合并多个源题集到目标题集（按题干指纹去重，保留目标原题顺序，可选删除源题集）。 */
    fun mergeCollections(
        sourceCollectionIds: List<String>,
        targetCollectionId: String,
        deleteSources: Boolean = false,
    ): Int = lock.withLock {
        val conn = ensureCatalogOpen()
        val distinctSources = sourceCollectionIds.distinct().filter { it != targetCollectionId && it.isNotBlank() }
        require(distinctSources.isNotEmpty()) { "请至少选择一个源题集" }
        val targetSfId = conn.queryLong("SELECT source_file_id FROM collections WHERE collection_id = ?", targetCollectionId)
        require(targetSfId > 0L) { "目标题集不存在：$targetCollectionId" }

        val existingQIds = hashSetOf<String>()
        conn.rawQuery(
            "SELECT question_id FROM collection_questions WHERE collection_id = ?",
            arrayOf(targetCollectionId),
        ).use { c -> while (c.moveToNext()) existingQIds += c.getString(0).orEmpty() }

        var nextPos = conn.queryLong(
            "SELECT COALESCE(MAX(position), 0) FROM collection_questions WHERE collection_id = ?",
            targetCollectionId,
        ).toInt()
        var nextRow = conn.queryLong(
            "SELECT COALESCE(MAX(row_number), 0) FROM question_occurrences WHERE source_file_id = ?",
            targetSfId.toString(),
        ).toInt()

        var added = 0
        val toAdd = mutableListOf<Pair<String, String>>() // questionId to versionId
        for (srcColId in distinctSources) {
            conn.rawQuery(
                """SELECT cq.question_id, qo.version_id
                   FROM collection_questions cq
                   JOIN question_occurrences qo ON qo.occurrence_id = cq.occurrence_id
                   WHERE cq.collection_id = ?
                   ORDER BY cq.position ASC""",
                arrayOf(srcColId),
            ).use { c ->
                while (c.moveToNext()) {
                    val qId = c.getString(0).orEmpty()
                    val vId = c.getString(1).orEmpty()
                    if (existingQIds.add(qId)) {
                        toAdd += qId to vId
                    }
                }
            }
        }

        if (toAdd.isNotEmpty()) {
            conn.inTransaction {
                val insOcc = conn.compileStatement(
                    "INSERT INTO question_occurrences(question_id, version_id, source_file_id, sheet_name, row_number, position) VALUES (?, ?, ?, '合并', ?, ?)",
                )
                val insCq = conn.compileStatement(
                    "INSERT INTO collection_questions(collection_id, occurrence_id, question_id, position) VALUES (?, ?, ?, ?)",
                )
                try {
                    for ((qId, vId) in toAdd) {
                        nextPos++
                        nextRow++
                        insOcc.clearBindings()
                        insOcc.bindString(1, qId)
                        insOcc.bindString(2, vId)
                        insOcc.bindLong(3, targetSfId)
                        insOcc.bindLong(4, nextRow.toLong())
                        insOcc.bindLong(5, nextPos.toLong())
                        val occId = insOcc.executeInsert()

                        insCq.clearBindings()
                        insCq.bindString(1, targetCollectionId)
                        insCq.bindLong(2, occId)
                        insCq.bindString(3, qId)
                        insCq.bindLong(4, nextPos.toLong())
                        insCq.execute()
                        added++
                    }
                } finally {
                    runCatching { insOcc.close() }
                    runCatching { insCq.close() }
                }
            }
        }
        if (deleteSources) {
            distinctSources.forEach { deleteCollection(it) }
        }
        cachedCollections = null
        cachedCollectionsById = null
        added
    }

    /** 智能组卷：按多题集/分类/学科、抽题范围（全部/仅未做/优先错题/仅收藏）与题型配额生成专属模拟考卷。 */
    fun createMockExamSession(config: MockExamConfig): PracticeSessionState = lock.withLock {
        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()

        val targetCollectionIds: List<String> = when {
            config.collectionIds.isNotEmpty() -> config.collectionIds.distinct()
            config.examFilter.isNotBlank() || config.subjectFilter.isNotBlank() -> {
                listAllCollections().filter { c ->
                    (config.examFilter.isBlank() || c.exam.contains(config.examFilter, ignoreCase = true) || c.displayPath.contains(config.examFilter, ignoreCase = true)) &&
                        (config.subjectFilter.isBlank() || c.subject.contains(config.subjectFilter, ignoreCase = true) || c.displayPath.contains(config.subjectFilter, ignoreCase = true))
                }.map { it.collectionId }
            }
            else -> emptyList()
        }

        val wrongOccIds = hashSetOf<Long>()
        val favOccIds = hashSetOf<Long>()
        val answeredOccIds = hashSetOf<Long>()
        state.rawQuery(
            "SELECT kind, occurrence_id FROM study_items WHERE profile_id = ?",
            arrayOf(PROFILE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                when (c.getString(0)) {
                    "wrong" -> wrongOccIds += c.getLong(1)
                    "favorite" -> favOccIds += c.getLong(1)
                }
            }
        }
        if (config.scope == "unanswered") {
            state.rawQuery(
                "SELECT occurrence_id FROM collection_question_progress WHERE profile_id = ? AND attempts > 0",
                arrayOf(PROFILE_ID),
            ).use { c -> while (c.moveToNext()) answeredOccIds += c.getLong(0) }
        }

        data class CandidateSlot(
            val occurrenceId: Long,
            val questionId: String,
            val collectionPosition: Int,
            val typeLabel: String,
            val typeOrder: Int,
            val isWrong: Boolean,
        )

        val candidatesByQuestion = linkedMapOf<String, CandidateSlot>()
        fun loadFromSql(sql: String, args: Array<String>) {
            conn.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    val occId = c.getLong(0)
                    val qId = c.getString(1).orEmpty()
                    if (qId in candidatesByQuestion) continue
                    when (config.scope) {
                        "unanswered" -> if (occId in answeredOccIds) continue
                        "favorite" -> if (occId !in favOccIds) continue
                    }
                    val pos = c.getInt(2)
                    val canonical = c.getString(3).orEmpty()
                    val rawType = c.getString(4).orEmpty()
                    candidatesByQuestion[qId] = CandidateSlot(
                        occurrenceId = occId,
                        questionId = qId,
                        collectionPosition = pos,
                        typeLabel = QuestionBankOrdering.questionTypeLabel(rawType, canonical),
                        typeOrder = QuestionBankOrdering.questionTypeOrder(rawType, canonical),
                        isWrong = occId in wrongOccIds,
                    )
                }
            }
        }

        if (targetCollectionIds.isNotEmpty()) {
            targetCollectionIds.chunked(300).forEach { chunk ->
                val ph = chunk.joinToString(",") { "?" }
                loadFromSql(
                    """SELECT cq.occurrence_id, cq.question_id, cq.position, q.canonical_type, qv.raw_type
                       FROM collection_questions cq
                       JOIN question_occurrences qo ON qo.occurrence_id = cq.occurrence_id
                       JOIN questions q ON q.question_id = cq.question_id
                       JOIN question_versions qv ON qv.version_id = qo.version_id
                       WHERE cq.collection_id IN ($ph)
                       ORDER BY RANDOM()
                       LIMIT 4000""",
                    chunk.toTypedArray(),
                )
            }
        } else if (config.examFilter.isBlank() && config.subjectFilter.isBlank()) {
            loadFromSql(
                """SELECT cq.occurrence_id, cq.question_id, cq.position, q.canonical_type, qv.raw_type
                   FROM collection_questions cq
                   JOIN question_occurrences qo ON qo.occurrence_id = cq.occurrence_id
                   JOIN questions q ON q.question_id = cq.question_id
                   JOIN question_versions qv ON qv.version_id = qo.version_id
                   ORDER BY RANDOM()
                   LIMIT 4000""",
                emptyArray(),
            )
        }

        val pool = candidatesByQuestion.values.toList()
        require(pool.isNotEmpty()) { "所选范围内暂无符合条件的题目，请放宽筛选范围" }

        fun prioritize(list: List<CandidateSlot>): List<CandidateSlot> =
            if (config.scope == "wrong_first") {
                list.filter { it.isWrong }.shuffled() + list.filterNot { it.isWrong }.shuffled()
            } else {
                list.shuffled()
            }

        val activeQuotas = config.typeQuotas.filterValues { it > 0 }
        val selected: List<CandidateSlot> = if (activeQuotas.isNotEmpty()) {
            val picked = mutableListOf<CandidateSlot>()
            val usedQ = hashSetOf<String>()
            for ((rawTypeKey, quota) in activeQuotas) {
                val targetLabel = QuestionBankOrdering.questionTypeLabel(rawTypeKey, rawTypeKey)
                val matching = prioritize(pool.filter { it.questionId !in usedQ && (it.typeLabel == targetLabel || it.typeLabel.contains(rawTypeKey, ignoreCase = true)) })
                matching.take(quota).forEach { slot ->
                    if (usedQ.add(slot.questionId)) picked += slot
                }
            }
            require(picked.isNotEmpty()) { "按指定题型配额未抽到匹配题目，请检查题型设置" }
            picked.sortedWith(compareBy<CandidateSlot> { it.typeOrder }.thenBy { it.occurrenceId })
        } else {
            val targetCount = config.totalCount.coerceIn(1, 300)
            prioritize(pool).take(targetCount).sortedWith(compareBy<CandidateSlot> { it.typeOrder }.thenBy { it.occurrenceId })
        }

        val sessionId = "ps_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val now = nowIso()
        val finalTitle = config.title.trim().ifBlank { "智能模拟考卷 (${selected.size}题)" }
        val displayPath = buildString {
            append("智能组卷")
            if (config.examFilter.isNotBlank()) append(" / ${config.examFilter}")
            if (config.subjectFilter.isNotBlank()) append(" / ${config.subjectFilter}")
            append(" · ${selected.size}题")
        }
        val filtersJson = JSONObject()
            .put("order_mode", "type")
            .put("scope", config.scope)
            .put("mock_exam", true)
            .toString()

        state.inTransaction {
            state.execSQL(
                """INSERT INTO practice_sessions(
                    session_id, profile_id, collection_id, title, display_path, mode, order_mode,
                    filters_json, total_questions, status, created_at, duration_ms, saved_kind, last_position, last_visited_at
                ) VALUES (?, ?, '', ?, ?, ?, 'type', ?, ?, 'active', ?, 0, '', 1, ?)""",
                arrayOf(sessionId, PROFILE_ID, finalTitle, displayPath, config.mode.wire, filtersJson, selected.size, now, now),
            )
            state.compileStatement(
                "INSERT INTO practice_session_questions(session_id, position, question_id, occurrence_id, collection_position) VALUES (?, ?, ?, ?, ?)",
            ).use { stmt ->
                selected.forEachIndexed { idx, slot ->
                    stmt.clearBindings()
                    stmt.bindString(1, sessionId)
                    stmt.bindLong(2, (idx + 1).toLong())
                    stmt.bindString(3, slot.questionId)
                    stmt.bindLong(4, slot.occurrenceId)
                    stmt.bindLong(5, slot.collectionPosition.toLong())
                    stmt.execute()
                }
            }
        }
        getPracticeSession(sessionId) ?: error("创建智能模拟卷失败")
    }

    /** 聚合分析用户薄弱项：按学科、题型与高频错题考点统计错题数与正确率。 */
    fun getWeakPointsAnalysis(limit: Int = 10): WeakPointSummary = lock.withLock {
        val conn = ensureCatalogOpen()
        val state = ensureStateOpen()
        val safeLimit = limit.coerceIn(1, 30)

        var totalAnswered = 0
        var totalCorrect = 0
        var totalAttemptsSum = 0
        val qStats = hashMapOf<String, Pair<Int, Int>>() // questionId -> (attempts, wrongCount)
        state.rawQuery(
            "SELECT question_id, attempts, correct_count, wrong_count FROM question_progress WHERE profile_id = ?",
            arrayOf(PROFILE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                val qId = c.getString(0).orEmpty()
                val att = c.getInt(1)
                val cor = c.getInt(2)
                val wrg = c.getInt(3)
                if (att > 0) {
                    totalAnswered++
                    totalCorrect += cor
                    totalAttemptsSum += att
                    qStats[qId] = att to wrg
                }
            }
        }

        val wrongItemCount = state.queryLong(
            "SELECT COUNT(*) FROM study_items WHERE profile_id = ? AND kind = 'wrong'",
            PROFILE_ID,
        ).toInt()
        val wrongByQ = hashMapOf<String, Int>()
        state.rawQuery(
            "SELECT question_id, SUM(wrong_count) FROM study_items WHERE profile_id = ? AND kind = 'wrong' GROUP BY question_id",
            arrayOf(PROFILE_ID),
        ).use { c ->
            while (c.moveToNext()) {
                wrongByQ[c.getString(0).orEmpty()] = c.getInt(1).coerceAtLeast(1)
            }
        }

        val allQIds = (qStats.keys + wrongByQ.keys).toList()
        val subjectAgg = hashMapOf<String, IntArray>() // [wrong, attempts]
        val typeAgg = hashMapOf<String, IntArray>()
        val pointAgg = hashMapOf<String, IntArray>()

        allQIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val qInfo = hashMapOf<String, Pair<String, String>>() // qId -> (typeLabel, point)
            conn.rawQuery(
                "SELECT question_id, raw_type, canonical_type, point FROM questions WHERE question_id IN ($ph)",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    val qId = c.getString(0).orEmpty()
                    val label = QuestionBankOrdering.questionTypeLabel(c.getString(1), c.getString(2))
                    val pt = c.getString(3).orEmpty().trim()
                    qInfo[qId] = label to pt
                }
            }

            val qSubject = hashMapOf<String, String>()
            conn.rawQuery(
                """SELECT qo.question_id, sf.subject, sf.exam
                   FROM question_occurrences qo
                   JOIN source_files sf ON sf.source_file_id = qo.source_file_id
                   WHERE qo.question_id IN ($ph)
                   GROUP BY qo.question_id""",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    val qId = c.getString(0).orEmpty()
                    val subj = c.getString(1).orEmpty().ifBlank { c.getString(2).orEmpty().ifBlank { "未分类" } }
                    qSubject[qId] = subj
                }
            }

            for (qId in chunk) {
                val (att, progWrong) = qStats[qId] ?: (0 to 0)
                val wrg = maxOf(progWrong, wrongByQ[qId] ?: 0)
                val effAtt = maxOf(att, wrg)
                val (typeLabel, pt) = qInfo[qId] ?: ("未知题型" to "")
                val subj = qSubject[qId] ?: "未分类"

                subjectAgg.getOrPut(subj) { IntArray(2) }.let { it[0] += wrg; it[1] += effAtt }
                typeAgg.getOrPut(typeLabel) { IntArray(2) }.let { it[0] += wrg; it[1] += effAtt }
                if (wrg > 0 && pt.isNotBlank()) {
                    pointAgg.getOrPut(pt) { IntArray(2) }.let { it[0] += wrg; it[1] += effAtt }
                }
            }
        }

        fun toRanked(map: Map<String, IntArray>): List<WeakStatEntry> =
            map.entries
                .filter { it.value[0] > 0 }
                .sortedWith(compareByDescending<Map.Entry<String, IntArray>> { it.value[0] }.thenBy { it.key })
                .take(safeLimit)
                .map { (name, arr) ->
                    val wrg = arr[0]
                    val att = arr[1].coerceAtLeast(wrg)
                    val acc = if (att > 0) ((att - wrg).coerceAtLeast(0) * 100 / att) else 0
                    WeakStatEntry(name = name, wrongCount = wrg, totalAttempts = att, accuracyPercent = acc)
                }

        val overallAcc = if (totalAttemptsSum > 0) (totalCorrect * 100 / totalAttemptsSum).coerceIn(0, 100) else 0
        WeakPointSummary(
            totalWrongItems = wrongItemCount,
            totalAnsweredQuestions = totalAnswered,
            overallAccuracyPercent = overallAcc,
            bySubject = toRanked(subjectAgg),
            byType = toRanked(typeAgg),
            topWrongPoints = toRanked(pointAgg),
        )
    }

    /** 检查某题是否正处于未交卷的测试模式会话中（供 AI 工具遵守答案保密边界）。 */
    fun isQuestionInActiveTestSession(questionId: String, occurrenceId: Long): Boolean = lock.withLock {
        val state = ensureStateOpen()
        val count = if (occurrenceId > 0L) {
            state.queryLong(
                """SELECT COUNT(*)
                   FROM practice_session_questions psq
                   JOIN practice_sessions ps ON ps.session_id = psq.session_id
                   WHERE ps.profile_id = ? AND ps.mode = 'test' AND ps.status = 'active' AND ps.archived_at IS NULL
                     AND (psq.occurrence_id = ? OR psq.question_id = ?)""",
                PROFILE_ID, occurrenceId.toString(), questionId,
            )
        } else {
            state.queryLong(
                """SELECT COUNT(*)
                   FROM practice_session_questions psq
                   JOIN practice_sessions ps ON ps.session_id = psq.session_id
                   WHERE ps.profile_id = ? AND ps.mode = 'test' AND ps.status = 'active' AND ps.archived_at IS NULL
                     AND psq.question_id = ?""",
                PROFILE_ID, questionId,
            )
        }
        count > 0L
    }

    // ==================== Ultra-Fast External SQLite Import & Zero-Blocking Resumable FTS Index ====================

    /**
     * 极速导入 medical-web-server 生成的 `catalog.sqlite3`（7万+ 题 < 3 秒立即可用）：
     * - **替换模式或本地空库快速通道**：只读校验合法性后原子拷贝替换本地 `catalog.sqlite3` 并补齐扩展表/索引；
     *   若设备原生支持 FTS5 且原库 `question_fts` 完整可用，直接零耗时启用；否则不阻塞导入，交由后台分批续建 FTS4。
     * - **增量合并模式**：通过 SQLite 原生 `ATTACH DATABASE ? AS ext` 在 C 引擎内部完成批量 `INSERT OR IGNORE ... SELECT ...`，
     *   彻底消除 Kotlin 逐行循环与逐行 `COUNT(*)`。
     */
    fun importExternalMedicalCatalogSqlite(
        sourceFile: File,
        replaceExisting: Boolean = false,
        onProgress: (String) -> Unit = {},
        checkActive: () -> Unit = {},
    ): ImportCommitResult = lock.withLock {
        checkActive()
        require(sourceFile.isFile && sourceFile.canRead()) { "外部题库文件不存在或不可读：${sourceFile.absolutePath}" }
        onProgress("正在校验外部 SQLite 题库完整性…")
        val inspected = inspectExternalCatalogSqliteDetailed(sourceFile)
        require(inspected.valid) {
            "该 SQLite 文件不是有效的题库 catalog（缺少必需的题库表或列结构）"
        }

        val currentQuestions = if (catalogFile.isFile) {
            ensureCatalogOpen().queryLong("SELECT COUNT(*) FROM questions")
        } else 0L
        val currentCollections = if (catalogFile.isFile) {
            ensureCatalogOpen().queryLong("SELECT COUNT(*) FROM collections")
        } else 0L

        // BANK-01: 仅当显式替换或现有库完全无题且无题集时才走原子替换，不静默清空已有空题集目录。
        val useFastAtomicReplace = replaceExisting || (currentQuestions == 0L && currentCollections == 0L)
        if (useFastAtomicReplace) {
            onProgress("正在校验并准备候选 SQLite 题库…")
            rootDir.mkdirs()
            val tmpFile = File(rootDir, "catalog.sqlite3.importing.${UUID.randomUUID().toString().take(8)}.tmp")
            val prevBackupFile = File(rootDir, "catalog.sqlite3.prev.bak")
            if (tmpFile.exists()) tmpFile.delete()
            try {
                // BANK-03: 先 flush 包装流并在关闭 fos 前执行 fd.sync()，且不吞掉同步失败。
                BufferedInputStream(FileInputStream(sourceFile), 256 * 1024).use { input ->
                    FileOutputStream(tmpFile).use { fos ->
                        val out = BufferedOutputStream(fos, 256 * 1024)
                        val buf = ByteArray(256 * 1024)
                        while (true) {
                            checkActive()
                            val read = input.read(buf)
                            if (read < 0) break
                            out.write(buf, 0, read)
                        }
                        out.flush()
                        fos.fd.sync()
                    }
                }
                checkActive()
                // BANK-01: 覆盖旧库前，先在隔离的候选文件上完整执行 initCatalogSchema 与读取验证。
                onProgress("正在隔离验证候选库结构与索引兼容性…")
                val candidateConn = driver.openReadWrite(tmpFile)
                try {
                    candidateConn.execSQL("PRAGMA foreign_keys = ON")
                    initCatalogSchema(candidateConn)
                    candidateConn.queryLong("SELECT COUNT(*) FROM questions")
                    runCatching { candidateConn.execSQL("PRAGMA wal_checkpoint(TRUNCATE)") }
                } finally {
                    candidateConn.close()
                }
                File(tmpFile.absolutePath + "-wal").delete()
                File(tmpFile.absolutePath + "-shm").delete()

                checkActive()
                // BANK-02: 严格关闭旧连接，将旧库移至同目录备份而不是先删除，替换或打开失败时完整恢复旧库。
                onProgress("正在原子切换题库文件…")
                catalogConn?.close()
                catalogConn = null
                cachedCollections = null
                cachedCollectionsById = null
                fts5Probed = false
                fts5Usable = false

                val hadPrevious = catalogFile.exists()
                if (prevBackupFile.exists()) check(prevBackupFile.delete()) { "无法清理上次题库切换残留备份" }
                if (hadPrevious) {
                    check(catalogFile.renameTo(prevBackupFile)) { "无法保护旧题库文件，已中止替换" }
                }
                try {
                    val oldWal = File(rootDir, "catalog.sqlite3-wal")
                    val oldShm = File(rootDir, "catalog.sqlite3-shm")
                    if (oldWal.exists()) check(oldWal.delete()) { "无法清理旧题库 WAL 文件" }
                    if (oldShm.exists()) check(oldShm.delete()) { "无法清理旧题库 SHM 文件" }
                    check(tmpFile.renameTo(catalogFile)) { "原子替换 catalog.sqlite3 失败" }
                    val conn = ensureCatalogOpen()
                    if (!fts5Probed) probeFts5SupportLocked(conn)
                    val ftsReady = fts5Usable
                    conn.inTransaction {
                        conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('last_imported_catalog_name', ?)", arrayOf(sourceFile.name))
                        conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '0')")
                        if (!ftsReady) {
                            val fts4Existing = conn.queryLong("SELECT COUNT(*) FROM question_fts4").toInt()
                            val totalQ = inspected.questionCount
                            if (fts4Existing >= totalQ && totalQ > 0) {
                                val maxRowId = conn.queryLong("SELECT COALESCE(MAX(rowid), 0) FROM questions")
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', ?)", arrayOf(maxRowId.toString()))
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', ?)", arrayOf(totalQ.toString()))
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
                            } else {
                                conn.execSQL("DELETE FROM question_fts4")
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', '0')")
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', '0')")
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
                                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_docid_aligned', '1')")
                            }
                        }
                    }
                    if (prevBackupFile.exists()) prevBackupFile.delete()
                    cachedCollections = null
                    cachedCollectionsById = null
                    val ftsHint = if (ftsReady) "，已原生零耗时启用 FTS5 极速检索" else "，全文索引将在后台静默优化"
                    return@withLock ImportCommitResult(
                        collectionsAdded = inspected.collectionCount,
                        questionsAdded = inspected.questionCount,
                        occurrencesAdded = inspected.occurrenceCount,
                        imagesAdded = inspected.imageCount,
                        conflictsRecorded = inspected.conflictCount,
                        skippedRows = 0,
                        summary = "极速导入完成：${inspected.collectionCount} 个题集、${inspected.questionCount} 道规范题（${inspected.occurrenceCount} 条原题，${inspected.imageCount} 张题图）$ftsHint",
                    )
                } catch (swapError: Throwable) {
                    runCatching { catalogConn?.close() }
                    catalogConn = null
                    if (hadPrevious && prevBackupFile.exists()) {
                        if (catalogFile.exists()) catalogFile.delete()
                        prevBackupFile.renameTo(catalogFile)
                    }
                    throw swapError
                }
            } catch (t: Throwable) {
                tmpFile.delete()
                File(tmpFile.absolutePath + "-wal").delete()
                File(tmpFile.absolutePath + "-shm").delete()
                throw t
            }
        }

        // 增量合并模式：SQLite 原生 ATTACH DATABASE + 纯 SQL 批量合并
        val dst = ensureCatalogOpen()
        val beforeCols = dst.queryLong("SELECT COUNT(*) FROM collections").toInt()
        val beforeQs = dst.queryLong("SELECT COUNT(*) FROM questions").toInt()
        val beforeOccs = dst.queryLong("SELECT COUNT(*) FROM question_occurrences").toInt()
        val beforeImgs = dst.queryLong("SELECT COUNT(*) FROM catalog_images").toInt()
        val beforeConflicts = dst.queryLong("SELECT COUNT(*) FROM data_conflicts").toInt()

        // BANK-08: 偏移量取当前表最大值与 sqlite_sequence 历史分配上限的最大值，避免重新分配已删除的原题编号。
        val sfSeq = runCatching { dst.queryLong("SELECT COALESCE(seq, 0) FROM sqlite_sequence WHERE name = 'source_files'") }.getOrDefault(0L)
        val occSeq = runCatching { dst.queryLong("SELECT COALESCE(seq, 0) FROM sqlite_sequence WHERE name = 'question_occurrences'") }.getOrDefault(0L)
        val sfOffset = maxOf(dst.queryLong("SELECT COALESCE(MAX(source_file_id), 0) FROM source_files"), sfSeq)
        val occOffset = maxOf(dst.queryLong("SELECT COALESCE(MAX(occurrence_id), 0) FROM question_occurrences"), occSeq)
        val prevMaxQRowId = dst.queryLong("SELECT COALESCE(MAX(rowid), 0) FROM questions")

        onProgress("正在通过 SQLite 原生引擎批量合并题库…")
        checkActive()
        dst.execSQL("ATTACH DATABASE ? AS ext", arrayOf(sourceFile.absolutePath))
        try {
            fun extHasTable(name: String): Boolean =
                dst.queryLong("SELECT COUNT(*) FROM ext.sqlite_master WHERE type = 'table' AND name = ?", name) > 0L

            val hasGroups = extHasTable("question_groups") && extHasTable("question_group_members")
            val hasConflicts = extHasTable("data_conflicts")
            val hasImages = extHasTable("catalog_images")
            val hasVersionImages = extHasTable("question_version_images")

            dst.inTransaction {
                val runId = "imp_sqlite_${UUID.randomUUID().toString().take(8)}"
                val now = nowIso()
                dst.execSQL(
                    "INSERT OR IGNORE INTO import_runs(run_id, snapshot_id, schema_revision, source_root, started_at, completed_at, status) VALUES (?, ?, 2, ?, ?, ?, 'complete')",
                    arrayOf(runId, runId, sourceFile.name, now, now),
                )

                dst.execSQL("CREATE TEMP TABLE IF NOT EXISTS _ext_sf_map (old_id INTEGER PRIMARY KEY, new_id INTEGER NOT NULL)")
                dst.execSQL("CREATE TEMP TABLE IF NOT EXISTS _ext_col_skip (col_id TEXT PRIMARY KEY)")
                dst.execSQL("CREATE TEMP TABLE IF NOT EXISTS _ext_accepted_occ (occ_id INTEGER PRIMARY KEY, question_id TEXT NOT NULL, version_id TEXT NOT NULL)")
                dst.execSQL("DELETE FROM _ext_sf_map")
                dst.execSQL("DELETE FROM _ext_col_skip")
                dst.execSQL("DELETE FROM _ext_accepted_occ")

                dst.execSQL(
                    """INSERT OR IGNORE INTO source_files(
                           source_file_id, run_id, relative_path, extension, sha256, size_bytes,
                           exam, collection_kind, subject, title, year
                       )
                       SELECT e.source_file_id + ?, ?, e.relative_path, e.extension, e.sha256, e.size_bytes,
                              e.exam, e.collection_kind, e.subject, e.title, e.year
                       FROM ext.source_files e
                       WHERE NOT EXISTS (SELECT 1 FROM source_files d WHERE d.relative_path = e.relative_path)""",
                    arrayOf(sfOffset, runId),
                )
                dst.execSQL(
                    """INSERT OR REPLACE INTO _ext_sf_map(old_id, new_id)
                       SELECT e.source_file_id, d.source_file_id
                       FROM ext.source_files e
                       JOIN source_files d ON d.relative_path = e.relative_path""",
                )
                dst.execSQL(
                    """INSERT OR IGNORE INTO _ext_col_skip(col_id)
                       SELECT e.collection_id
                       FROM ext.collections e
                       WHERE EXISTS (
                           SELECT 1 FROM collections d
                           WHERE d.collection_id = e.collection_id OR d.relative_path = e.relative_path
                       )""",
                )
                dst.execSQL(
                    """INSERT OR IGNORE INTO collections(
                           collection_id, source_file_id, relative_path, extension,
                           exam, collection_kind, subject, title, year
                       )
                       SELECT e.collection_id, m.new_id, e.relative_path, e.extension,
                              e.exam, e.collection_kind, e.subject, e.title, e.year
                       FROM ext.collections e
                       JOIN _ext_sf_map m ON m.old_id = e.source_file_id
                       WHERE e.collection_id NOT IN (SELECT col_id FROM _ext_col_skip)""",
                )
                // BANK-07: 先确定本批接受（非跳过题集）的原题集合，由它统一驱动 questions/versions/occurrences 写入，避免孤立不可达原题。
                dst.execSQL(
                    """INSERT OR IGNORE INTO _ext_accepted_occ(occ_id, question_id, version_id)
                       SELECT qo.occurrence_id, qo.question_id, qo.version_id
                       FROM ext.question_occurrences qo
                       JOIN ext.collection_questions cq ON cq.occurrence_id = qo.occurrence_id
                       WHERE cq.collection_id NOT IN (SELECT col_id FROM _ext_col_skip)""",
                )

                dst.execSQL(
                    """INSERT OR IGNORE INTO questions(
                           question_id, fingerprint, canonical_type, raw_type, source_code,
                           stem, normalized_stem, answer, normalized_answer, point, explanation,
                           canonical_version_id, quality_score
                       )
                       SELECT q.question_id, q.fingerprint, q.canonical_type, q.raw_type, q.source_code,
                              q.stem, q.normalized_stem, q.answer, q.normalized_answer, q.point, q.explanation,
                              q.canonical_version_id, q.quality_score
                       FROM ext.questions q
                       WHERE EXISTS (SELECT 1 FROM _ext_accepted_occ a WHERE a.question_id = q.question_id)""",
                )
                dst.execSQL(
                    """INSERT OR IGNORE INTO question_options(question_id, position, label, text, normalized_text)
                       SELECT o.question_id, o.position, o.label, o.text, o.normalized_text
                       FROM ext.question_options o
                       WHERE EXISTS (SELECT 1 FROM questions q WHERE q.question_id = o.question_id)""",
                )
                dst.execSQL(
                    """INSERT OR IGNORE INTO question_versions(
                           version_id, question_id, raw_type, source_code, stem, options_json,
                           answer, normalized_answer, point, explanation, quality_score
                       )
                       SELECT v.version_id, v.question_id, v.raw_type, v.source_code, v.stem, v.options_json,
                              v.answer, v.normalized_answer, v.point, v.explanation, v.quality_score
                       FROM ext.question_versions v
                       WHERE EXISTS (SELECT 1 FROM _ext_accepted_occ a WHERE a.version_id = v.version_id)
                         AND EXISTS (SELECT 1 FROM questions q WHERE q.question_id = v.question_id)""",
                )

                if (hasGroups) {
                    dst.execSQL(
                        """INSERT OR IGNORE INTO question_groups(group_id, shared_stem, normalized_shared_stem)
                           SELECT g.group_id, g.shared_stem, g.normalized_shared_stem
                           FROM ext.question_groups g
                           WHERE EXISTS (
                               SELECT 1 FROM ext.question_group_members m
                               JOIN _ext_accepted_occ a ON a.question_id = m.question_id
                               WHERE m.group_id = g.group_id
                           )""",
                    )
                    dst.execSQL(
                        """INSERT OR IGNORE INTO question_group_members(group_id, question_id, position, sub_stem, normalized_sub_stem)
                           SELECT m.group_id, m.question_id, m.position, m.sub_stem, m.normalized_sub_stem
                           FROM ext.question_group_members m
                           WHERE EXISTS (SELECT 1 FROM question_groups g WHERE g.group_id = m.group_id)
                             AND EXISTS (SELECT 1 FROM questions q WHERE q.question_id = m.question_id)""",
                    )
                }

                dst.execSQL(
                    """INSERT OR IGNORE INTO question_occurrences(
                           occurrence_id, question_id, version_id, source_file_id, sheet_name, row_number, position
                       )
                       SELECT e.occurrence_id + ?, e.question_id, e.version_id, m.new_id, e.sheet_name, e.row_number, e.position
                       FROM ext.question_occurrences e
                       JOIN _ext_accepted_occ a ON a.occ_id = e.occurrence_id
                       JOIN _ext_sf_map m ON m.old_id = e.source_file_id
                       WHERE EXISTS (SELECT 1 FROM questions q WHERE q.question_id = e.question_id)
                         AND EXISTS (SELECT 1 FROM question_versions v WHERE v.version_id = e.version_id)""",
                    arrayOf(occOffset),
                )
                dst.execSQL(
                    """INSERT OR IGNORE INTO collection_questions(collection_id, occurrence_id, question_id, position)
                       SELECT e.collection_id, e.occurrence_id + ?, e.question_id, e.position
                       FROM ext.collection_questions e
                       WHERE e.collection_id NOT IN (SELECT col_id FROM _ext_col_skip)
                         AND EXISTS (SELECT 1 FROM collections c WHERE c.collection_id = e.collection_id)
                         AND EXISTS (SELECT 1 FROM question_occurrences qo WHERE qo.occurrence_id = e.occurrence_id + ?)""",
                    arrayOf(occOffset, occOffset),
                )

                if (hasConflicts) {
                    dst.execSQL(
                        """INSERT OR IGNORE INTO data_conflicts(
                               conflict_id, question_id, canonical_version_id, observed_version_id, conflict_type, details_json
                           )
                           SELECT c.conflict_id, c.question_id, c.canonical_version_id, c.observed_version_id, c.conflict_type, c.details_json
                           FROM ext.data_conflicts c
                           WHERE EXISTS (SELECT 1 FROM questions q WHERE q.question_id = c.question_id)""",
                    )
                }
                if (hasImages) {
                    dst.execSQL(
                        """INSERT OR IGNORE INTO catalog_images(image_id, content)
                           SELECT image_id, content FROM ext.catalog_images""",
                    )
                }
                if (hasVersionImages) {
                    dst.execSQL(
                        """INSERT OR IGNORE INTO question_version_images(version_id, position, image_id)
                           SELECT vi.version_id, vi.position, vi.image_id
                           FROM ext.question_version_images vi
                           WHERE EXISTS (SELECT 1 FROM question_versions v WHERE v.version_id = vi.version_id)
                             AND EXISTS (SELECT 1 FROM catalog_images i WHERE i.image_id = vi.image_id)""",
                    )
                }

                markCatalogMutatedForSearchLocked(dst)
                val newTotalQ = dst.queryLong("SELECT COUNT(*) FROM questions")
                val currentCursor = dst.queryString("SELECT value FROM schema_meta WHERE key = 'fts4_indexed_rowid'")?.toLongOrNull() ?: 0L
                val existingFts4Count = dst.queryLong("SELECT COUNT(*) FROM question_fts4")
                if (existingFts4Count == 0L || currentCursor > prevMaxQRowId) {
                    dst.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', ?)", arrayOf(if (existingFts4Count == 0L) "0" else prevMaxQRowId.toString()))
                }
                if (existingFts4Count == 0L) {
                    dst.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_docid_aligned', '1')")
                }
                dst.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '0')")
                dst.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', ?)", arrayOf(existingFts4Count.toString()))
                dst.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(newTotalQ.toString()))
                dst.execSQL("DROP TABLE IF EXISTS _ext_sf_map")
                dst.execSQL("DROP TABLE IF EXISTS _ext_col_skip")
                dst.execSQL("DROP TABLE IF EXISTS _ext_accepted_occ")
            }
        } finally {
            runCatching { dst.execSQL("DETACH DATABASE ext") }
        }

        val colsAdded = (dst.queryLong("SELECT COUNT(*) FROM collections").toInt() - beforeCols).coerceAtLeast(0)
        val qAdded = (dst.queryLong("SELECT COUNT(*) FROM questions").toInt() - beforeQs).coerceAtLeast(0)
        val occAdded = (dst.queryLong("SELECT COUNT(*) FROM question_occurrences").toInt() - beforeOccs).coerceAtLeast(0)
        val imgAdded = (dst.queryLong("SELECT COUNT(*) FROM catalog_images").toInt() - beforeImgs).coerceAtLeast(0)
        val conflictsAdded = (dst.queryLong("SELECT COUNT(*) FROM data_conflicts").toInt() - beforeConflicts).coerceAtLeast(0)

        cachedCollections = null
        cachedCollectionsById = null

        ImportCommitResult(
            collectionsAdded = colsAdded,
            questionsAdded = qAdded,
            occurrencesAdded = occAdded,
            imagesAdded = imgAdded,
            conflictsRecorded = conflictsAdded,
            skippedRows = 0,
            summary = "已快速合并 $colsAdded 个新题集、$qAdded 道新规范题（$occAdded 条原题，$imgAdded 张题图），全文索引后台优化中",
        )
    }

    /** 查询当前全文检索索引引擎状态（零阻塞）。 */
    fun getSearchIndexStatus(building: Boolean = false, lastError: String? = null): SearchIndexStatus = lock.withLock {
        val conn = ensureCatalogOpen()
        val totalQ = conn.queryLong("SELECT COUNT(*) FROM questions").toInt()
        if (totalQ <= 0) {
            return@withLock SearchIndexStatus(engine = "empty", indexedCount = 0, totalQuestions = 0, building = false, paused = false)
        }
        if (!fts5Probed) probeFts5SupportLocked(conn)
        if (fts5Usable) {
            return@withLock SearchIndexStatus(
                engine = "fts5_native",
                indexedCount = totalQ,
                totalQuestions = totalQ,
                building = false,
                paused = false,
            )
        }
        val maxRowId = conn.queryLong("SELECT COALESCE(MAX(rowid), 0) FROM questions")
        val cursorRowId = conn.queryString("SELECT value FROM schema_meta WHERE key = 'fts4_indexed_rowid'")?.toLongOrNull() ?: 0L
        val userPaused = conn.queryString("SELECT value FROM schema_meta WHERE key = 'fts4_user_paused'") == "1"
        val fts4Count = conn.queryLong("SELECT COUNT(*) FROM question_fts4").toInt()
        val ready = fts4Count >= totalQ && (cursorRowId >= maxRowId || cursorRowId == 0L)
        if (ready && cursorRowId < maxRowId) {
            conn.inTransaction {
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', ?)", arrayOf(maxRowId.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', ?)", arrayOf(totalQ.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '0')")
            }
        }
        val engine = when {
            ready -> "fts4_ready"
            building -> "fts4_building"
            userPaused -> "fts4_paused"
            else -> "fts4_pending"
        }
        SearchIndexStatus(
            engine = engine,
            indexedCount = fts4Count.coerceAtMost(totalQ),
            totalQuestions = totalQ,
            building = building && !ready,
            paused = !ready && !building && userPaused,
            lastError = lastError,
        )
    }

    fun setFts4UserPaused(paused: Boolean): SearchIndexStatus = lock.withLock {
        val conn = ensureCatalogOpen()
        conn.inTransaction {
            conn.execSQL(
                "INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', ?)",
                arrayOf(if (paused) "1" else "0"),
            )
        }
        getSearchIndexStatus(building = false)
    }

    /** 取消全文索引构建并清空未完成的半截 FTS4 索引，同时标记为手动暂停不再自动重启。 */
    fun cancelAndClearFts4Index(): SearchIndexStatus = lock.withLock {
        val conn = ensureCatalogOpen()
        val totalQ = conn.queryLong("SELECT COUNT(*) FROM questions").toInt()
        conn.inTransaction {
            markCatalogMutatedForSearchLocked(conn)
            conn.execSQL("DELETE FROM question_fts4")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', '0')")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', '0')")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '1')")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_docid_aligned', '1')")
        }
        getSearchIndexStatus(building = false)
    }

    /** 重置 FTS4 游标以便从头重建全文索引（不清空业务表）。 */
    fun resetFts4IndexProgress(): SearchIndexStatus = lock.withLock {
        val conn = ensureCatalogOpen()
        val totalQ = conn.queryLong("SELECT COUNT(*) FROM questions").toInt()
        conn.inTransaction {
            markCatalogMutatedForSearchLocked(conn)
            conn.execSQL("DELETE FROM question_fts4")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', '0')")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', '0')")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '0')")
            conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_docid_aligned', '1')")
        }
        getSearchIndexStatus(building = false)
    }

    /**
     * 极速断点续建式分批构建 FTS4 索引：
     * - 使用 `docid = questions.rowid` 绑定主键 B 树，彻底消除 `notindexed=question_id` 上的 O(N²) 全表扫描；
     * - 批次保持轻量（默认 400 题，约 15–40ms），批内每 25 题检测 [shouldContinue]，暂停/取消毫秒级响应且不丢进度；
     * - 批间释放锁，绝不阻塞前台刷题与目录浏览。
     *
     * @return Pair(最新索引状态, 是否还有剩余批次待处理)
     */
    fun stepBuildFts4IndexBatch(
        batchSize: Int = 400,
        shouldContinue: () -> Boolean = { true },
    ): Pair<SearchIndexStatus, Boolean> = lock.withLock {
        val conn = ensureCatalogOpen()
        if (!fts5Probed) probeFts5SupportLocked(conn)
        val totalQ = conn.queryLong("SELECT COUNT(*) FROM questions").toInt()
        if (totalQ <= 0) {
            return@withLock SearchIndexStatus(engine = "empty", indexedCount = 0, totalQuestions = 0, building = false) to false
        }
        if (fts5Usable) {
            return@withLock SearchIndexStatus(engine = "fts5_native", indexedCount = totalQ, totalQuestions = totalQ, building = false) to false
        }

        // 旧版本未对齐 docid 的存量半截表在续建前自动一次性对齐，避免 docid 冲突
        val docidAligned = conn.queryString("SELECT value FROM schema_meta WHERE key = 'fts4_docid_aligned'") == "1"
        var cursorRowId = conn.queryString("SELECT value FROM schema_meta WHERE key = 'fts4_indexed_rowid'")?.toLongOrNull() ?: 0L
        if (!docidAligned) {
            conn.inTransaction {
                conn.execSQL("DELETE FROM question_fts4")
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', '0')")
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', '0')")
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_docid_aligned', '1')")
            }
            cursorRowId = 0L
        }

        val safeBatch = batchSize.coerceIn(100, 2000)

        data class FtsRowBatchItem(
            val rowId: Long,
            val questionId: String,
            val stem: String,
            val optionsJoined: String,
            val point: String,
            val explanation: String,
        )

        val batch = ArrayList<FtsRowBatchItem>(safeBatch)
        conn.rawQuery(
            """SELECT q.rowid, q.question_id, q.stem, q.point, q.explanation,
                      COALESCE(GROUP_CONCAT(o.text, char(10)), '')
               FROM (
                   SELECT rowid, question_id, stem, point, explanation
                   FROM questions
                   WHERE rowid > ?
                   ORDER BY rowid ASC
                   LIMIT ?
               ) q
               LEFT JOIN question_options o ON o.question_id = q.question_id
               GROUP BY q.rowid
               ORDER BY q.rowid ASC""",
            arrayOf(cursorRowId.toString(), safeBatch.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                batch += FtsRowBatchItem(
                    rowId = c.getLong(0),
                    questionId = c.getString(1).orEmpty(),
                    stem = c.getString(2).orEmpty(),
                    point = c.getString(3).orEmpty(),
                    explanation = c.getString(4).orEmpty(),
                    optionsJoined = c.getString(5).orEmpty(),
                )
            }
        }

        if (batch.isEmpty()) {
            val maxRowId = conn.queryLong("SELECT COALESCE(MAX(rowid), 0) FROM questions")
            conn.inTransaction {
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', ?)", arrayOf(maxRowId.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', ?)", arrayOf(totalQ.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '0')")
            }
            return@withLock SearchIndexStatus(
                engine = "fts4_ready",
                indexedCount = totalQ,
                totalQuestions = totalQ,
                building = false,
                paused = false,
            ) to false
        }

        val delStmt = conn.compileStatement("DELETE FROM question_fts4 WHERE docid = ?")
        val insStmt = conn.compileStatement(
            "INSERT INTO question_fts4(docid, question_id, stem_tokens, options_tokens, point_tokens, explanation_tokens) VALUES (?, ?, ?, ?, ?, ?)",
        )
        var lastProcessedRowId = cursorRowId
        var processedInBatch = 0
        var interrupted = false
        val prevIndexed = conn.queryString("SELECT value FROM schema_meta WHERE key = 'fts4_indexed_count'")?.toIntOrNull()
            ?: conn.queryLong("SELECT COUNT(*) FROM question_fts4").toInt()
        try {
            conn.inTransaction {
                for (item in batch) {
                    if (processedInBatch > 0 && processedInBatch % 25 == 0 && !shouldContinue()) {
                        interrupted = true
                        break
                    }
                    delStmt.clearBindings()
                    delStmt.bindLong(1, item.rowId)
                    delStmt.execute()

                    insStmt.clearBindings()
                    insStmt.bindLong(1, item.rowId)
                    insStmt.bindString(2, item.questionId)
                    insStmt.bindString(3, QuestionBankNormalizer.tokenizeForFts(item.stem))
                    insStmt.bindString(4, QuestionBankNormalizer.tokenizeForFts(item.optionsJoined))
                    insStmt.bindString(5, QuestionBankNormalizer.tokenizeForFts(item.point))
                    insStmt.bindString(6, QuestionBankNormalizer.tokenizeForFts(item.explanation))
                    insStmt.execute()

                    lastProcessedRowId = item.rowId
                    processedInBatch++
                }
                val estimatedIndexed = (prevIndexed + processedInBatch).coerceAtMost(totalQ)
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_rowid', ?)", arrayOf(lastProcessedRowId.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', ?)", arrayOf(estimatedIndexed.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_target_count', ?)", arrayOf(totalQ.toString()))
            }
        } finally {
            runCatching { delStmt.close() }
            runCatching { insStmt.close() }
        }

        val maxRowId = conn.queryLong("SELECT COALESCE(MAX(rowid), 0) FROM questions")
        val hasMore = lastProcessedRowId < maxRowId
        val indexedNow = if (!hasMore) {
            val exact = conn.queryLong("SELECT COUNT(*) FROM question_fts4").toInt().coerceAtMost(totalQ)
            conn.inTransaction {
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_indexed_count', ?)", arrayOf(exact.toString()))
                conn.execSQL("INSERT OR REPLACE INTO schema_meta(key, value) VALUES ('fts4_user_paused', '0')")
            }
            exact
        } else {
            (prevIndexed + processedInBatch).coerceAtMost(totalQ)
        }
        SearchIndexStatus(
            engine = when {
                !hasMore -> "fts4_ready"
                interrupted -> "fts4_paused"
                else -> "fts4_building"
            },
            indexedCount = indexedNow,
            totalQuestions = totalQ,
            building = hasMore && !interrupted,
            paused = interrupted && hasMore,
        ) to (hasMore && !interrupted)
    }

    /** 同步完整重建 FTS4 索引（保留兼容入口，内部采用低内存分批流式构建）。 */
    fun rebuildFtsIndex(onlyQuestionIds: Set<String>? = null) {
        if (onlyQuestionIds == null) {
            resetFts4IndexProgress()
            while (true) {
                val (_, hasMore) = stepBuildFts4IndexBatch(400)
                if (!hasMore) break
            }
            return
        }
        if (onlyQuestionIds.isEmpty()) return
        lock.withLock {
            val conn = ensureCatalogOpen()
            val delStmt = conn.compileStatement("DELETE FROM question_fts4 WHERE docid = ?")
            val insStmt = conn.compileStatement(
                "INSERT INTO question_fts4(docid, question_id, stem_tokens, options_tokens, point_tokens, explanation_tokens) VALUES (?, ?, ?, ?, ?, ?)",
            )
            try {
                onlyQuestionIds.chunked(400).forEach { chunk ->
                    val ph = chunk.joinToString(",") { "?" }
                    val rows = mutableListOf<Pair<Long, Array<String>>>()
                    conn.rawQuery(
                        """SELECT q.rowid, q.question_id, q.stem, q.point, q.explanation,
                                  COALESCE(GROUP_CONCAT(o.text, char(10)), '')
                           FROM questions q
                           LEFT JOIN question_options o ON o.question_id = q.question_id
                           WHERE q.question_id IN ($ph)
                           GROUP BY q.rowid""",
                        chunk.toTypedArray(),
                    ).use { c ->
                        while (c.moveToNext()) {
                            rows += c.getLong(0) to arrayOf(
                                c.getString(1).orEmpty(),
                                c.getString(2).orEmpty(),
                                c.getString(3).orEmpty(),
                                c.getString(4).orEmpty(),
                                c.getString(5).orEmpty(),
                            )
                        }
                    }
                    conn.inTransaction {
                        for ((rowId, r) in rows) {
                            upsertFtsRowPreparedByDocId(delStmt, insStmt, rowId, r[0], r[1], r[4], r[2], r[3])
                        }
                    }
                }
            } finally {
                runCatching { delStmt.close() }
                runCatching { insStmt.close() }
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
        val d = inspectExternalCatalogSqliteDetailed(sourceFile)
        return d.questionCount to d.collectionCount
    }

    fun inspectExternalCatalogSqliteDetailed(sourceFile: File): ExternalSqliteInspectResult {
        val src = try {
            driver.openReadOnly(sourceFile)
        } catch (_: Exception) {
            return ExternalSqliteInspectResult(valid = false)
        }
        return try {
            // BANK-01 / BANK-04: 同时校验 6 张核心表及必需列契约，避免缺列库通过预检并在替换后崩溃。
            val requiredSchema = mapOf(
                "source_files" to setOf("source_file_id", "relative_path"),
                "collections" to setOf("collection_id", "source_file_id", "relative_path"),
                "questions" to setOf("question_id", "fingerprint", "canonical_type", "stem", "normalized_stem"),
                "question_versions" to setOf("version_id", "question_id", "stem", "options_json"),
                "question_occurrences" to setOf("occurrence_id", "question_id", "version_id", "source_file_id", "sheet_name", "row_number", "position"),
                "collection_questions" to setOf("collection_id", "occurrence_id", "question_id", "position"),
            )
            val valid = requiredSchema.all { (table, cols) ->
                if (!src.hasTable(table)) return@all false
                val actualCols = hashSetOf<String>()
                src.rawQuery("PRAGMA table_info($table)").use { c ->
                    while (c.moveToNext()) actualCols += c.getString(1).orEmpty().lowercase()
                }
                cols.all { it in actualCols }
            }
            if (!valid) {
                ExternalSqliteInspectResult(valid = false)
            } else {
                val qCount = src.queryLong("SELECT COUNT(*) FROM questions").toInt()
                val cCount = src.queryLong("SELECT COUNT(*) FROM collections").toInt()
                val occCount = src.queryLong("SELECT COUNT(*) FROM question_occurrences").toInt()
                val imgCount = if (src.hasTable("catalog_images")) src.queryLong("SELECT COUNT(*) FROM catalog_images").toInt() else 0
                val cnfCount = if (src.hasTable("data_conflicts")) src.queryLong("SELECT COUNT(*) FROM data_conflicts").toInt() else 0
                ExternalSqliteInspectResult(
                    valid = true,
                    questionCount = qCount,
                    collectionCount = cCount,
                    occurrenceCount = occCount,
                    imageCount = imgCount,
                    conflictCount = cnfCount,
                )
            }
        } catch (_: Exception) {
            ExternalSqliteInspectResult(valid = false)
        } finally {
            runCatching { src.close() }
        }
    }

    /** BANK-09: 在单一事务内原子导入整个 ZIP 批次，任一文件失败则整批回滚，避免重试重复追加。 */
    fun <T> runCatalogAtomicBatch(block: () -> T): T = lock.withLock {
        val conn = ensureCatalogOpen()
        var result: T? = null
        conn.inTransaction {
            result = block()
        }
        cachedCollections = null
        cachedCollectionsById = null
        @Suppress("UNCHECKED_CAST")
        result as T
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
        val rowId = conn.queryLong("SELECT rowid FROM questions WHERE question_id = ?", questionId)
        if (rowId <= 0L) return
        conn.execSQL("DELETE FROM question_fts4 WHERE docid = ?", arrayOf(rowId))
        conn.execSQL(
            "INSERT INTO question_fts4(docid, question_id, stem_tokens, options_tokens, point_tokens, explanation_tokens) VALUES (?, ?, ?, ?, ?, ?)",
            arrayOf(
                rowId,
                questionId,
                QuestionBankNormalizer.tokenizeForFts(stem),
                QuestionBankNormalizer.tokenizeForFts(options.joinToString("\n")),
                QuestionBankNormalizer.tokenizeForFts(point),
                QuestionBankNormalizer.tokenizeForFts(explanation),
            ),
        )
    }

    private fun upsertFtsRowPreparedByDocId(
        delStmt: QbStatement?,
        insStmt: QbStatement,
        docId: Long,
        questionId: String,
        stem: String,
        optionsJoined: String,
        point: String,
        explanation: String,
    ) {
        if (delStmt != null) {
            delStmt.clearBindings()
            delStmt.bindLong(1, docId)
            delStmt.execute()
        }

        insStmt.clearBindings()
        insStmt.bindLong(1, docId)
        insStmt.bindString(2, questionId)
        insStmt.bindString(3, QuestionBankNormalizer.tokenizeForFts(stem))
        insStmt.bindString(4, QuestionBankNormalizer.tokenizeForFts(optionsJoined))
        insStmt.bindString(5, QuestionBankNormalizer.tokenizeForFts(point))
        insStmt.bindString(6, QuestionBankNormalizer.tokenizeForFts(explanation))
        insStmt.execute()
    }

    private fun loadVersionMetaForQuestions(conn: QbConnection, questionIds: Set<String>): Map<String, Pair<Int, Boolean>> {
        if (questionIds.isEmpty()) return emptyMap()
        val versionCounts = hashMapOf<String, Int>()
        val conflictIds = hashSetOf<String>()
        questionIds.chunked(400).forEach { chunk ->
            val ph = chunk.joinToString(",") { "?" }
            val args = chunk.toTypedArray()
            conn.rawQuery(
                "SELECT question_id, COUNT(*) FROM question_versions WHERE question_id IN ($ph) GROUP BY question_id",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    versionCounts[c.getString(0).orEmpty()] = c.getInt(1)
                }
            }
            conn.rawQuery(
                "SELECT DISTINCT question_id FROM data_conflicts WHERE question_id IN ($ph)",
                args,
            ).use { c ->
                while (c.moveToNext()) {
                    conflictIds += c.getString(0).orEmpty()
                }
            }
        }
        return questionIds.associateWith { qId ->
            (versionCounts[qId] ?: 1) to (qId in conflictIds)
        }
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

    private data class SlotGuard(
        val occurrenceId: Long,
        val questionId: String,
        val answeredAt: String?,
        val snapshotStem: String? = null,
        val snapshotOptionsJson: String? = null,
        val snapshotAnswer: String? = null,
        val snapshotNormalizedAnswer: String? = null,
        val snapshotPoint: String? = null,
        val snapshotExplanation: String? = null,
        val snapshotCanonicalType: String? = null,
        val snapshotCollectionId: String? = null,
    )

    private fun readSessionSlot(state: QbConnection, sessionId: String, position: Int): SlotGuard? =
        state.rawQuery(
            """SELECT occurrence_id, question_id, answered_at,
                      snapshot_stem, snapshot_options_json, snapshot_answer, snapshot_normalized_answer,
                      snapshot_point, snapshot_explanation, snapshot_canonical_type, snapshot_collection_id
               FROM practice_session_questions WHERE session_id = ? AND position = ?""",
            arrayOf(sessionId, position.toString()),
        ).use { c ->
            if (c.moveToNext()) {
                SlotGuard(
                    occurrenceId = c.getLong(0),
                    questionId = c.getString(1).orEmpty(),
                    answeredAt = c.getString(2),
                    snapshotStem = c.getString(3),
                    snapshotOptionsJson = c.getString(4),
                    snapshotAnswer = c.getString(5),
                    snapshotNormalizedAnswer = c.getString(6),
                    snapshotPoint = c.getString(7),
                    snapshotExplanation = c.getString(8),
                    snapshotCanonicalType = c.getString(9),
                    snapshotCollectionId = c.getString(10),
                )
            } else null
        }

    private fun nowIso(): String = Instant.now().toString()

    companion object {
        const val PROFILE_ID = "local"
    }
}
