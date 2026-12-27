package com.kiyori.feature.toolbox.screens.questionbank

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.tools.builtin.standard.StandardQuestionBankTools
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 题库内核与 AI 工具端到端 JVM 集成测试（基于真实 SQLite JDBC + FTS4）：
 * 覆盖医学排序/路径投影、通用学科题库、A–J 选项与 A3/A4 病例题组、多格式导入导出、
 * medical-web-server catalog.sqlite3 直接迁移、四模式刷题与测试保密、以及 question_bank AI 工具桥。
 */
class QuestionBankCoreAndToolsTest {

    private lateinit var tempDir: File
    private lateinit var db: QuestionBankDatabase
    private lateinit var workspace: QuestionBankWorkspace
    private lateinit var aiTools: StandardQuestionBankTools

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("kiyori-qb-test").toFile()
        val dataDir = File(tempDir, "data")
        val cacheDir = File(tempDir, "cache")
        val exportsDir = File(tempDir, "exports")
        db = QuestionBankDatabase(dataDir, JdbcQbSqliteDriver)
        db.ensureInitialized()
        workspace = QuestionBankWorkspace(
            appContext = null,
            db = db,
            vectorIndex = QuestionBankVectorIndex(dataDir),
            cacheDirProvider = { cacheDir },
            exportsDirProvider = { exportsDir },
        )
        aiTools = StandardQuestionBankTools(
            workspaceProvider = { workspace },
            exportsDirProvider = { exportsDir },
        )
    }

    @After
    fun tearDown() {
        db.close()
        tempDir.deleteRecursively()
    }

    @Test
    fun medicalAndGeneralOrderingPreservesLearningSequence() {
        assertEquals(
            "考研/专硕考研（306临床医学综合能力）/考点顺序/生理学/第一章.xlsx",
            QuestionBankOrdering.displayLibraryPath("专硕考研/考点顺序/生理学/第一章.xlsx"),
        )
        assertEquals(
            "中级职称（主治医生）/其他主治/超声波医学主治 [346]/第一章.xlsx",
            QuestionBankOrdering.displayLibraryPath("主治医师考试/超声波医学主治 [346]/第一章.xlsx"),
        )
        // 非医学通用题库保持原路径不篡改
        assertEquals(
            "计算机科学/操作系统/进程调度.xlsx",
            QuestionBankOrdering.displayLibraryPath("计算机科学/操作系统/进程调度.xlsx"),
        )

        val subjects = listOf("人文精神", "生物化学", "外科学", "内科学", "病理学", "生理学").map {
            LibraryEntry(name = it, path = "考研/专硕考研（306临床医学综合能力）/考点顺序/$it", isFolder = true)
        }
        assertEquals(
            listOf("生理学", "病理学", "内科学", "外科学", "生物化学", "人文精神"),
            QuestionBankOrdering.sortLibraryEntries(subjects, "考研/专硕考研（306临床医学综合能力）/考点顺序").map { it.name },
        )

        val chapters = listOf("第十章 神经系统", "第二章 细胞", "第一章 绪论").map {
            LibraryEntry(name = it, path = it, isFolder = false)
        }
        assertEquals(
            listOf("第一章 绪论", "第二章 细胞", "第十章 神经系统"),
            QuestionBankOrdering.sortLibraryEntries(chapters).map { it.name },
        )

        val years = listOf("2022", "2026", "2024").map {
            LibraryEntry(name = it, path = "考研/专硕考研（306临床医学综合能力）/历年真题/$it", isFolder = true)
        }
        assertEquals(
            listOf("2026", "2024", "2022"),
            QuestionBankOrdering.sortLibraryEntries(years, "考研/专硕考研（306临床医学综合能力）/历年真题").map { it.name },
        )
    }

    @Test
    fun normalizationSupportsTenOptionsMultiAnswerPromotionAndCaseGroups() {
        // A1 标为单选但答案含多个选项：保留 rawType，canonicalType 自动升格为多选题
        val multi = QuestionBankNormalizer.normalizeQuestion(
            RawQuestionInput(
                rawType = "A1型题",
                stem = "2026A1 测试题干",
                options = (0 until 10).map { "${('A'.code + it).toChar()}. 选项$it" },
                answer = "C, A, J",
            ),
        )
        assertEquals("A1型题", multi.rawType)
        assertEquals("多选题", multi.canonicalType)
        assertEquals("ACJ", multi.normalizedAnswer)
        assertEquals(10, multi.options.size)
        assertEquals("选项0", multi.options.first())
        assertEquals("2026A1", multi.sourceCode)

        // 显式共用题干病例组识别
        val q1 = QuestionBankNormalizer.normalizeQuestion(
            RawQuestionInput(
                rawType = "A3/A4型题",
                stem = "共用题干: 男性65岁，反复咳嗽咳痰20年，加重伴呼吸困难3天。 问题: 最可能的诊断是？",
                options = listOf("COPD", "哮喘"),
                answer = "A",
            ),
        )
        val q2 = QuestionBankNormalizer.normalizeQuestion(
            RawQuestionInput(
                rawType = "A3/A4型题",
                stem = "共用题干: 男性65岁，反复咳嗽咳痰20年，加重伴呼吸困难3天。 问题: 首选检查是？",
                options = listOf("肺功能", "心电图"),
                answer = "A",
            ),
        )
        val groups = QuestionBankNormalizer.inferQuestionGroups(listOf(q1, q2))
        assertNotNull(groups[0])
        assertNotNull(groups[1])
        assertEquals(groups[0]!!.groupId, groups[1]!!.groupId)
        assertEquals(1, groups[0]!!.position)
        assertEquals(2, groups[1]!!.position)
    }

    @Test
    fun practiceModesEnforceTestSecrecyFrozenOrderAndAtomicDraftFinish() {
        QuestionBankParsers.loadDemoQuestions(db)
        val medCol = db.listAllCollections().first { it.subject == "生理学" }
        val outline = db.getCollectionOutline(medCol.collectionId)!!
        assertEquals(4, outline.items.size)

        // 测试模式：答完全部题目在交卷前严格保密答案与分数
        val testSession = db.createPracticeSession(
            collectionId = medCol.collectionId,
            mode = PracticeMode.TEST,
            orderMode = PracticeOrderMode.SEQUENTIAL,
        )
        val afterFirst = db.submitSessionAnswer(testSession.sessionId, 1, "A")
        assertEquals(1, afterFirst.answeredCount)
        assertNull(afterFirst.correctCount)
        assertNull(afterFirst.wrongCount)
        assertNull(afterFirst.items[0].isCorrect)
        assertNull(afterFirst.items[0].question.answer)
        assertEquals("active", afterFirst.status)

        // 显式交卷后解锁成绩与答案
        val finishedTest = db.finishPracticeSession(
            sessionId = testSession.sessionId,
            pendingAnswers = mapOf(2 to "B", 3 to "B"), // 第3题故意答错触发错题本
            durationMs = 45_000L,
        )
        assertEquals("complete", finishedTest.status)
        assertEquals(3, finishedTest.answeredCount)
        assertEquals(2, finishedTest.correctCount)
        assertEquals(1, finishedTest.wrongCount)
        assertEquals("A", finishedTest.items[0].question.answer)
        assertEquals(1, db.listStudyItems("wrong").size)

        // 随机顺序冻结校验
        val reversedIds = outline.items.map { it.occurrenceId }.reversed()
        val randomSession = db.createPracticeSession(
            collectionId = medCol.collectionId,
            mode = PracticeMode.PRACTICE,
            orderMode = PracticeOrderMode.RANDOM,
            frozenOccurrenceOrder = reversedIds,
        )
        assertEquals(reversedIds, randomSession.items.map { it.question.occurrenceId })

        // 重置题集只清 collection_question_progress，不删历史试卷或错题本
        db.resetCollectionProgress(medCol.collectionId)
        assertEquals(0, db.getCollectionOutline(medCol.collectionId)!!.answeredCount)
        assertEquals(1, db.listStudyItems("wrong").size)
        assertTrue(db.listSessionHistory("all").isNotEmpty())

        // 归档与永久删除仅允许已归档会话
        assertFalse(db.deleteArchivedSession(finishedTest.sessionId))
        db.setSessionArchived(finishedTest.sessionId, true)
        assertTrue(db.deleteArchivedSession(finishedTest.sessionId))
    }

    @Test
    fun parsersSupportXlsxDocxChapterJsonCsvAndExternalMedicalSqlite() {
        // 1. 测试 XLSX 解析
        val xlsxFile = File(tempDir, "sample.xlsx")
        writeMinimalXlsx(xlsxFile)
        val xlsxRes = QuestionBankParsers.parseSingleFileRecords(xlsxFile, ".xlsx")
        assertEquals(2, xlsxRes.questions.size)
        assertEquals("A1型题", xlsxRes.questions[0].rawType)
        assertEquals("动作电位上升支由哪种离子内流引起?", xlsxRes.questions[0].stem)
        assertEquals(listOf("Na+", "K+"), xlsxRes.questions[0].options)

        // 2. 测试 DOCX 解析（含医学 1.[A1型题] 格式）
        val docxFile = File(tempDir, "sample.docx")
        writeMinimalDocx(docxFile)
        val docxRes = QuestionBankParsers.parseSingleFileRecords(docxFile, ".docx")
        assertEquals(1, docxRes.questions.size)
        assertEquals("A1型题", docxRes.questions[0].rawType)
        assertEquals("B", docxRes.questions[0].answer)

        // 3. 测试 medical-web-server 章节 JSON 解析
        val chapterJson = File(tempDir, "chapter.json")
        chapterJson.writeText(
            """
            {
              "list": [
                {
                  "type_str": "A3/A4型题",
                  "public_title": "患者女性，35岁，超声示甲状腺右叶低回声结节伴微钙化。",
                  "title": "最可能的超声分级是？",
                  "option": [{"key":"A","title":"TI-RADS 2类"},{"key":"B","title":"TI-RADS 4C类"}],
                  "answer": "B",
                  "restore": "甲状腺结节TI-RADS分级",
                  "explain": "低回声伴微钙化属于高度可疑恶性征象。",
                  "number": "ZZ346001"
                }
              ]
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )
        val jsonRes = QuestionBankParsers.parseSingleFileRecords(chapterJson, ".json")
        assertEquals(1, jsonRes.questions.size)
        assertTrue(jsonRes.questions[0].stem.startsWith("共用题干:"))
        assertEquals("ZZ346001", jsonRes.questions[0].sourceCode)

        // 4. 测试直接导入外部 medical-web-server catalog.sqlite3（含题图 BLOB）
        val extSqlite = File(tempDir, "external_catalog.sqlite3")
        val extDb = QuestionBankDatabase(File(tempDir, "ext-root"), JdbcQbSqliteDriver)
        extDb.ensureInitialized()
        val imgBytes = "RIFF0000WEBPfake".toByteArray()
        val imgId = extDb.storeImageBytes(imgBytes)
        val extCol = extDb.createOrGetCollection("专硕考研/历年真题/2026/2026.xlsx", "专硕考研", "历年真题", "2026", "2026", ".xlsx", 2026)
        extDb.addQuestionsToCollection(
            extCol.collectionId,
            listOf(
                RawQuestionInput(
                    rawType = "A1型题",
                    stem = "2026A01 心室肌细胞有效不应期特别长的主要意义是？",
                    options = listOf("防止心肌发生完全强直收缩", "加快传导速度"),
                    answer = "A",
                    point = "心肌电生理特性",
                    explanation = "保证心脏交替收缩和舒张。",
                    sourceCode = "2026A01",
                    imageIds = listOf(imgId),
                ),
            ),
        )
        extDb.close()
        File(tempDir, "ext-root/catalog.sqlite3").copyTo(extSqlite, overwrite = true)

        val imported = db.importExternalMedicalCatalogSqlite(extSqlite, replaceExisting = true)
        assertEquals(1, imported.collectionsAdded)
        assertEquals(1, imported.questionsAdded)
        assertEquals(1, imported.imagesAdded)
        assertNotNull(db.getImageBytes(imgId))

        // 搜索导入的医学题（按中文关键词与原题编号均应命中）
        val byKeyword = db.searchKeyword("完全强直收缩")
        assertEquals(1, byKeyword.size)
        val byCode = db.searchKeyword("2026A01")
        assertEquals(1, byCode.size)

        // CSV 导出公式注入防护
        assertEquals("\"'=SUM(A1)\"", QuestionBankParsers.csvCell("=SUM(A1)"))
    }

    @Test
    fun aiToolBridgeCoversFullWorkflow() = runBlocking {
        // 1. AI 创建通用学科题集
        val createRes = callTool(
            JSONObject()
                .put("action", "create_collection")
                .put("title", "计算机网络精选")
                .put("exam", "计算机考研408")
                .put("subject", "计算机网络"),
        )
        assertTrue(createRes.success)
        val colId = JSONObject(createRes.result.toString()).getString("collection_id")

        // 2. AI 批量写入结构化题目
        val addRes = callTool(
            JSONObject()
                .put("action", "add_questions")
                .put("collection_id", colId)
                .put(
                    "questions",
                    JSONArray().put(
                        JSONObject()
                            .put("raw_type", "单选题")
                            .put("stem", "TCP 三次握手中第三次报文段的标志位是？")
                            .put("options", JSONArray().put("SYN=1").put("ACK=1").put("FIN=1").put("RST=1"))
                            .put("answer", "B")
                            .put("point", "传输层 · TCP连接建立")
                            .put("explanation", "第三次握手客户端向服务端发送 ACK=1 确认报文。"),
                    ),
                ),
        )
        assertTrue(addRes.success)
        assertEquals(1, JSONObject(addRes.result.toString()).getInt("occurrences_added"))

        // 3. AI 搜题
        val searchRes = callTool(
            JSONObject()
                .put("action", "search_questions")
                .put("query", "三次握手")
                .put("limit", 5),
        )
        assertTrue(searchRes.success)
        val searchJson = JSONObject(searchRes.result.toString())
        assertEquals(1, searchJson.getInt("count"))
        val occId = searchJson.getJSONArray("results").getJSONObject(0).getLong("occurrence_id")

        // 4. AI 添加收藏与私有笔记
        val favRes = callTool(JSONObject().put("action", "study_items").put("operation", "toggle_favorite").put("occurrence_id", occId))
        assertTrue(JSONObject(favRes.result.toString()).getBoolean("favorited"))
        val noteRes = callTool(
            JSONObject()
                .put("action", "study_items")
                .put("operation", "save_note")
                .put("occurrence_id", occId)
                .put("body", "重点记忆：SYN -> SYN+ACK -> ACK"),
        )
        assertTrue(JSONObject(noteRes.result.toString()).getBoolean("saved"))

        // 5. AI 读取单题详情（包含笔记）与统计
        val getQ = callTool(JSONObject().put("action", "get_question").put("occurrence_id", occId))
        assertEquals("重点记忆：SYN -> SYN+ACK -> ACK", JSONObject(getQ.result.toString()).getString("note"))

        val stats = callTool(JSONObject().put("action", "get_stats"))
        assertEquals(1, JSONObject(stats.result.toString()).getJSONObject("catalog").getInt("total_questions"))

        // 6. AI 导出题库 JSONL
        val exportRes = callTool(JSONObject().put("action", "export_data").put("target", "catalog").put("format", "jsonl"))
        assertTrue(exportRes.success)
        val outPath = JSONObject(exportRes.result.toString()).getString("output_path")
        assertTrue(File(outPath).isFile)

        // 7. 新增 AI 工具：move_or_rename_collection
        val moveRes = callTool(
            JSONObject()
                .put("action", "move_or_rename_collection")
                .put("collection_id", colId)
                .put("title", "计算机网络核心题库")
                .put("exam", "计算机408")
                .put("subject", "网络协议"),
        )
        assertTrue(moveRes.success)
        val moveJson = JSONObject(moveRes.result.toString())
        assertEquals("计算机网络核心题库", moveJson.getString("title"))
        assertTrue(moveJson.getString("display_path").contains("网络协议"))

        // 8. 新增 AI 工具：index_status & rebuild_search_index
        val idxStatus = callTool(JSONObject().put("action", "index_status"))
        assertTrue(idxStatus.success)
        assertTrue(JSONObject(idxStatus.result.toString()).has("search_index"))

        val rebuildRes = callTool(JSONObject().put("action", "rebuild_search_index").put("reset", true))
        assertTrue(rebuildRes.success)
        assertTrue(JSONObject(rebuildRes.result.toString()).getBoolean("started"))

        // 9. 新增 AI 工具：create_mock_exam（测试模式答案严格保密） & get_question 保密联动
        val mockRes = callTool(
            JSONObject()
                .put("action", "create_mock_exam")
                .put("title", "AI 模拟测验")
                .put("total_count", 5)
                .put("mode", "test")
                .put("include_solution", true), // 即使传入 true，测试模式必须强制隐藏答案
        )
        assertTrue(mockRes.success)
        val mockJson = JSONObject(mockRes.result.toString())
        assertTrue(mockJson.getBoolean("test_secrecy_enforced"))
        val firstMockQ = mockJson.getJSONArray("questions").getJSONObject(0)
        assertTrue(firstMockQ.isNull("answer") || firstMockQ.optString("answer").isEmpty())

        // 当该题处于进行中测试会话时，get_question 也必须强制保密
        val lockedGetQ = callTool(JSONObject().put("action", "get_question").put("occurrence_id", occId).put("include_solution", true))
        assertTrue(lockedGetQ.success)
        val lockedJson = JSONObject(lockedGetQ.result.toString())
        assertTrue(lockedJson.getBoolean("test_secrecy_enforced"))
        assertTrue(lockedJson.isNull("answer") || lockedJson.optString("answer").isEmpty())

        // 交卷后恢复答案读取，并触发错题统计供 get_weak_points 聚合
        val mockSessionId = mockJson.getString("session_id")
        db.finishPracticeSession(mockSessionId, pendingAnswers = mapOf(1 to "A"), durationMs = 15_000L) // 故意答错
        val weakRes = callTool(JSONObject().put("action", "get_weak_points").put("limit", 5))
        assertTrue(weakRes.success)
        val weakJson = JSONObject(weakRes.result.toString())
        assertEquals(1, weakJson.getInt("total_wrong_items"))
        assertTrue(weakJson.getJSONArray("by_subject").length() >= 1)
        assertTrue(weakJson.getJSONArray("top_wrong_points").length() >= 1)

        // 10. 新增 AI 工具：get_question_versions
        val versionsRes = callTool(JSONObject().put("action", "get_question_versions").put("occurrence_id", occId))
        assertTrue(versionsRes.success)
        val versionsJson = JSONObject(versionsRes.result.toString())
        assertEquals(1, versionsJson.getJSONArray("versions").length())
    }

    @Test
    fun largeCatalogBenchmarkVerifiesSubSecondReplaceAttachMergeAndResumableFts4() {
        val totalQuestions = 10_500
        val extFile1 = File(tempDir, "large_catalog_10k.sqlite3")
        buildSyntheticExternalCatalog(extFile1, startIndex = 1, count = totalQuestions, exam = "专硕考研", subject = "生理学")

        // 1. 原子替换快速通道导入 10,500 道题（要求 < 3000ms 且绝不阻塞建索引）
        val t0 = System.nanoTime()
        val replaceRes = db.importExternalMedicalCatalogSqlite(extFile1, replaceExisting = true)
        val replaceMs = (System.nanoTime() - t0) / 1_000_000L
        assertEquals(totalQuestions, replaceRes.questionsAdded)
        assertEquals(5, replaceRes.collectionsAdded)
        assertTrue("10,500 题原子替换导入耗时过长：${replaceMs}ms", replaceMs < 3_000L)

        // 2. 验证断点续建式分批后台 FTS4 索引（不阻塞、可分步续建、未建完期间 LIKE 回退可准确搜题）
        val statusInit = db.getSearchIndexStatus()
        if (statusInit.engine != "fts5_native") {
            assertEquals("fts4_pending", statusInit.engine)
            // 先执行两批（3,000 题）
            val (s1, more1) = db.stepBuildFts4IndexBatch(1500)
            assertTrue(more1)
            assertEquals(1500, s1.indexedCount)
            val (s2, more2) = db.stepBuildFts4IndexBatch(1500)
            assertTrue(more2)
            assertEquals(3000, s2.indexedCount)

            // 索引未完成时，第 10,499 题仍可通过回退准确搜到
            val fallbackHits = db.searchKeyword("特异标记10499")
            assertEquals(1, fallbackHits.size)

            // 续建剩余批次直至就绪
            val ftsStart = System.nanoTime()
            var hasMore = true
            while (hasMore) {
                val (_, m) = db.stepBuildFts4IndexBatch(2000)
                hasMore = m
            }
            val ftsMs = (System.nanoTime() - ftsStart) / 1_000_000L
            val statusDone = db.getSearchIndexStatus()
            assertEquals("fts4_ready", statusDone.engine)
            assertEquals(totalQuestions, statusDone.indexedCount)
            assertTrue("10,500 题 FTS4 分批索引耗时合理（${ftsMs}ms）", ftsMs < 30_000L)
        }
        assertEquals(1, db.searchKeyword("特异标记00042").size)
        assertEquals(1, db.searchKeyword("特异标记10499").size)

        // 3. SQL ATTACH 增量合并 2,000 道新题 + 500 道重复题
        val extFile2 = File(tempDir, "delta_catalog_2k.sqlite3")
        buildSyntheticExternalCatalog(extFile2, startIndex = 10_001, count = 2_500, exam = "执业医师", subject = "内科学")
        val mergeStart = System.nanoTime()
        val mergeRes = db.importExternalMedicalCatalogSqlite(extFile2, replaceExisting = false)
        val mergeMs = (System.nanoTime() - mergeStart) / 1_000_000L
        assertEquals(2_000, mergeRes.questionsAdded)
        assertEquals(5, mergeRes.collectionsAdded)
        assertEquals(12_500, db.getCatalogStats().totalQuestions)
        assertTrue("SQL ATTACH 增量合并耗时过长：${mergeMs}ms", mergeMs < 5_000L)
    }

    @Test
    fun savedLibraryTreeAutoRemoveMasteryConflictsMockExamAndCustomCsvMapping() {
        // 1. 自定义列映射 CSV 导入预检 + 落库
        val customCsv = File(tempDir, "custom_headers.csv")
        customCsv.writeText(
            """
            问句,分类名,选1,选2,参考答案,核心知识点,详解
            肺泡表面活性物质由哪种细胞分泌？,A1型题,Ⅰ型肺泡细胞,Ⅱ型肺泡细胞,B,呼吸生理·表面活性物质,由Ⅱ型肺泡细胞分泌，降低肺泡表面张力。
            ,A1型题,甲,乙,A,无效空题干,
            """.trimIndent(),
            Charsets.UTF_8,
        )
        val mapping = mapOf(
            "stem" to "问句",
            "raw_type" to "分类名",
            "option_a" to "选1",
            "option_b" to "选2",
            "answer" to "参考答案",
            "point" to "核心知识点",
            "explanation" to "详解",
        )
        val preview = QuestionBankParsers.previewFile(customCsv, customMapping = mapping)
        assertEquals(1, preview.validRows)
        assertEquals(1, preview.errorRows)
        assertEquals("II型肺泡细胞", preview.samples.first().options[1])

        val colA = db.createOrGetCollection("专硕考研/考点顺序/生理学/呼吸系统.csv", "专硕考研", "考点顺序", "生理学", "呼吸系统", ".csv", 2026)
        db.addQuestionsToCollection(colA.collectionId, QuestionBankParsers.parseSingleFileRecords(customCsv, ".csv", mapping).questions)

        // 2. 多来源版本与答案冲突检测
        val colB = db.createOrGetCollection("专硕考研/历年真题/2025/2025真题.xlsx", "专硕考研", "历年真题", "2025", "2025真题", ".xlsx", 2025)
        val conflictCommit = db.addQuestionsToCollection(
            colB.collectionId,
            listOf(
                RawQuestionInput(
                    rawType = "A1型题",
                    stem = "肺泡表面活性物质由哪种细胞分泌？",
                    options = listOf("Ⅰ型肺泡细胞", "Ⅱ型肺泡细胞"),
                    answer = "A", // 与 colA 的 B 冲突
                    point = "呼吸生理",
                    explanation = "不同来源参考答案存在分歧。",
                ),
            ),
        )
        assertEquals(1, conflictCommit.conflictsRecorded)
        val qId = db.getCollectionOutline(colA.collectionId)!!.items.first().questionId
        val conflictDetail = db.getQuestionVersions(qId)
        assertTrue(conflictDetail.hasAnswerConflict)
        assertEquals(2, conflictDetail.versions.size)
        assertEquals(1, conflictDetail.conflictCount)

        // 3. 错题本原路径目录树 + 连续答对自动移出错题本
        val session1 = db.createPracticeSession(colA.collectionId, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        db.submitSessionAnswer(session1.sessionId, 1, "A") // 答错进入错题本
        val wrongRoots = db.browseSavedLibrary("wrong", "")
        assertEquals(listOf("考研"), wrongRoots.map { it.name })
        val wrongOutline = db.getCollectionOutline(colA.collectionId, savedKind = "wrong")!!
        assertEquals(1, wrongOutline.items.size)

        // 开启连续答对 2 次自动移出错题本
        db.putSetting("wrong_auto_remove_streak", "2")
        val s2 = db.createPracticeSession(colA.collectionId, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        db.submitSessionAnswer(s2.sessionId, 1, "B") // 第1次答对，仍在错题本
        assertEquals(1, db.listStudyItems("wrong").size)
        val s3 = db.createPracticeSession(colA.collectionId, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        db.submitSessionAnswer(s3.sessionId, 1, "B") // 第2次连续答对，自动移出错题本！
        assertEquals(0, db.listStudyItems("wrong").size)

        // 4. 合并题集与去重验证
        val colC = db.createOrGetCollection("自建题库/综合/错题汇编.manual", "自建题库", "", "综合", "错题汇编", ".manual")
        val mergedCount = db.mergeCollections(listOf(colA.collectionId, colB.collectionId), colC.collectionId, deleteSources = false)
        assertEquals(1, mergedCount) // 同一规范题自动去重为 1 道

        // 5. 智能组卷（题型配额）
        val mockSession = db.createMockExamSession(
            MockExamConfig(
                title = "生理专题小测",
                examFilter = "专硕考研",
                scope = "all",
                typeQuotas = mapOf("A1型题" to 5),
                mode = PracticeMode.PRACTICE,
            ),
        )
        assertEquals(1, mockSession.totalQuestions)
    }

    @Test
    fun folderAndImportRunManagementAndCooperativeFtsPauseCancelWorkEndToEnd() {
        // 1. 导入外部 SQLite 题库，校验导入批次查询与整批一键删除
        val extFile = File(tempDir, "import_batch_catalog.sqlite3")
        buildSyntheticExternalCatalog(extFile, startIndex = 1, count = 300, exam = "专硕考研", subject = "生理学")
        val imported = db.importExternalMedicalCatalogSqlite(extFile, replaceExisting = true)
        assertEquals(300, imported.questionsAdded)
        assertEquals(5, imported.collectionsAdded)

        // 2. 校验协作式分批中断（模拟用户中途点击暂停与取消）
        val initStatus = db.getSearchIndexStatus()
        if (initStatus.engine != "fts5_native") {
            var checks = 0
            val (pausedBatch, more) = db.stepBuildFts4IndexBatch(batchSize = 200) {
                checks++
                checks < 2 // 处理前 50 题后立即中断
            }
            assertFalse(more)
            assertEquals("fts4_paused", pausedBatch.engine)
            assertTrue(pausedBatch.indexedCount in 25..100)

            val pausedState = db.setFts4UserPaused(true)
            assertEquals("fts4_paused", pausedState.engine)
            assertTrue(pausedState.paused)

            val cancelledState = db.cancelAndClearFts4Index()
            assertEquals("fts4_paused", cancelledState.engine)
            assertEquals(0, cancelledState.indexedCount)
        }

        // 3. 校验多层文件夹树完整展开（含最后一级子文件夹）
        val tree = db.browseLibraryTree("考研", maxDepth = 8)
        assertTrue(tree.isNotEmpty())
        val deepest = tree.first().children.first().children.first().children
        assertEquals(5, deepest.size)

        // 4. 校验文件夹重命名与整文件夹删除
        val renamedCols = db.renameFolder("考研/专硕考研（306临床医学综合能力）/考点顺序/生理学", "生理学精选")
        assertEquals(5, renamedCols)
        assertTrue(db.listAllCollections().all { it.displayPath.contains("生理学精选") })

        val runs = db.listImportRuns()
        assertEquals(1, runs.size)
        val (deletedCols, deletedQs) = db.deleteImportRun(runs.first().runId)
        assertEquals(5, deletedCols)
        assertEquals(300, deletedQs)
        assertEquals(0, db.getCatalogStats().totalQuestions)

        // 5. 校验文件夹删除与 clearAllCatalogData 极速重建
        val col1 = db.createOrGetCollection("计算机/操作系统/进程.manual", "计算机", "", "操作系统", "进程", ".manual")
        val col2 = db.createOrGetCollection("计算机/操作系统/内存.manual", "计算机", "", "操作系统", "内存", ".manual")
        val col3 = db.createOrGetCollection("计算机/网络/TCP.manual", "计算机", "", "网络", "TCP", ".manual")
        db.addQuestionsToCollection(col1.collectionId, listOf(RawQuestionInput("单选题", "进程切换保存什么？", listOf("PCB", "FAT"), "A")))
        db.addQuestionsToCollection(col2.collectionId, listOf(RawQuestionInput("单选题", "页表存放在哪里？", listOf("内存", "硬盘"), "A")))
        db.addQuestionsToCollection(col3.collectionId, listOf(RawQuestionInput("单选题", "TCP 面向什么？", listOf("连接", "无连接"), "A")))

        val (fCols, fQs) = db.deleteFolder("计算机/操作系统")
        assertEquals(2, fCols)
        assertEquals(2, fQs)
        assertEquals(1, db.getCatalogStats().totalCollections)

        db.clearAllCatalogData()
        assertEquals(0, db.getCatalogStats().totalQuestions)
        assertEquals(0, db.getCatalogStats().totalCollections)
        assertTrue(db.getStorageStats().catalogBytes > 0L)
    }

    private fun buildSyntheticExternalCatalog(
        targetFile: File,
        startIndex: Int,
        count: Int,
        exam: String,
        subject: String,
    ) {
        val extRoot = File(tempDir, "synth_${targetFile.nameWithoutExtension}")
        val extDb = QuestionBankDatabase(extRoot, JdbcQbSqliteDriver)
        extDb.ensureInitialized()
        extDb.close()
        // 直接用 sqlite-jdbc 快速写入 10,000+ 条结构化题库（模拟 medical-web-server build_catalog.py 产物）
        DriverManager.getConnection("jdbc:sqlite:${File(extRoot, "catalog.sqlite3").absolutePath}").use { conn ->
            conn.autoCommit = false
            conn.createStatement().use { st ->
                st.execute("DELETE FROM question_fts4")
                st.execute("INSERT OR IGNORE INTO import_runs(run_id, snapshot_id, schema_revision, source_root, started_at, completed_at, status) VALUES ('run_synth', 'snap_synth', 2, 'data', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', 'complete')")
            }
            val colCount = 5
            val insSf = conn.prepareStatement("INSERT INTO source_files(source_file_id, run_id, relative_path, extension, sha256, size_bytes, exam, collection_kind, subject, title, year) VALUES (?, 'run_synth', ?, '.xlsx', ?, 1024, ?, '考点顺序', ?, ?, 2026)")
            val insCol = conn.prepareStatement("INSERT INTO collections(collection_id, source_file_id, relative_path, extension, exam, collection_kind, subject, title, year) VALUES (?, ?, ?, '.xlsx', ?, '考点顺序', ?, ?, 2026)")
            for (c in 1..colCount) {
                val rel = "$exam/考点顺序/$subject/第${c}章_${startIndex}.xlsx"
                val colId = QuestionBankNormalizer.digest("col", rel, 24)
                insSf.setLong(1, c.toLong())
                insSf.setString(2, rel)
                insSf.setString(3, colId)
                insSf.setString(4, exam)
                insSf.setString(5, subject)
                insSf.setString(6, "第${c}章")
                insSf.executeUpdate()

                insCol.setString(1, colId)
                insCol.setLong(2, c.toLong())
                insCol.setString(3, rel)
                insCol.setString(4, exam)
                insCol.setString(5, subject)
                insCol.setString(6, "第${c}章")
                insCol.executeUpdate()
            }
            insSf.close()
            insCol.close()

            val insQ = conn.prepareStatement("INSERT INTO questions(question_id, fingerprint, canonical_type, raw_type, source_code, stem, normalized_stem, answer, normalized_answer, point, explanation, canonical_version_id, quality_score) VALUES (?, ?, '单选题', 'A1型题', ?, ?, ?, 'A', 'A', ?, ?, ?, 100500)")
            val insOpt = conn.prepareStatement("INSERT INTO question_options(question_id, position, label, text, normalized_text) VALUES (?, ?, ?, ?, ?)")
            val insVer = conn.prepareStatement("INSERT INTO question_versions(version_id, question_id, raw_type, source_code, stem, options_json, answer, normalized_answer, point, explanation, quality_score) VALUES (?, ?, 'A1型题', ?, ?, ?, 'A', 'A', ?, ?, 100500)")
            val insOcc = conn.prepareStatement("INSERT INTO question_occurrences(occurrence_id, question_id, version_id, source_file_id, sheet_name, row_number, position) VALUES (?, ?, ?, ?, 'Sheet1', ?, ?)")
            val insCq = conn.prepareStatement("INSERT INTO collection_questions(collection_id, occurrence_id, question_id, position) VALUES (?, ?, ?, ?)")

            val colIds = (1..colCount).map { c -> QuestionBankNormalizer.digest("col", "$exam/考点顺序/$subject/第${c}章_${startIndex}.xlsx", 24) }
            val perColPos = IntArray(colCount)

            for (offset in 0 until count) {
                val n = startIndex + offset
                val tag = "%05d".format(n)
                val qId = "q_synth_$tag"
                val vId = "qv_synth_$tag"
                val code = "2026S$tag"
                val stem = "关于细胞电生理特异标记$tag 的描述，正确的是？"
                val point = "高频考点$tag"
                val explain = "解析说明$tag：钠通道开放导致去极化。"
                val colIdx = offset % colCount
                perColPos[colIdx]++
                val pos = perColPos[colIdx]

                insQ.setString(1, qId)
                insQ.setString(2, "fp_synth_$tag")
                insQ.setString(3, code)
                insQ.setString(4, stem)
                insQ.setString(5, stem.lowercase())
                insQ.setString(6, point)
                insQ.setString(7, explain)
                insQ.setString(8, vId)
                insQ.executeUpdate()

                for (optIdx in 0..3) {
                    val lbl = ('A'.code + optIdx).toChar().toString()
                    val optText = "选项$lbl 内容$tag"
                    insOpt.setString(1, qId)
                    insOpt.setInt(2, optIdx + 1)
                    insOpt.setString(3, lbl)
                    insOpt.setString(4, optText)
                    insOpt.setString(5, optText.lowercase())
                    insOpt.executeUpdate()
                }

                insVer.setString(1, vId)
                insVer.setString(2, qId)
                insVer.setString(3, code)
                insVer.setString(4, stem)
                insVer.setString(5, """["选项A 内容$tag","选项B 内容$tag","选项C 内容$tag","选项D 内容$tag"]""")
                insVer.setString(6, point)
                insVer.setString(7, explain)
                insVer.executeUpdate()

                val occId = (offset + 1).toLong()
                insOcc.setLong(1, occId)
                insOcc.setString(2, qId)
                insOcc.setString(3, vId)
                insOcc.setLong(4, (colIdx + 1).toLong())
                insOcc.setInt(5, pos)
                insOcc.setInt(6, pos)
                insOcc.executeUpdate()

                insCq.setString(1, colIds[colIdx])
                insCq.setLong(2, occId)
                insCq.setString(3, qId)
                insCq.setInt(4, pos)
                insCq.executeUpdate()
            }
            insQ.close()
            insOpt.close()
            insVer.close()
            insOcc.close()
            insCq.close()
            conn.commit()
        }
        File(extRoot, "catalog.sqlite3").copyTo(targetFile, overwrite = true)
    }

    @Test
    fun `imported non cascading catalog deletion preserves shared questions and study state`() {
        val (deleted, kept) = importStrictDeletionFixture()
        val shared = db.getCollectionOutline(kept)!!.items.first()
        val deletedQuestion = db.getCollectionOutline(deleted)!!.items.last()
        db.toggleFavorite(shared.occurrenceId)
        db.saveNote(deletedQuestion.occurrenceId, "保留已删除原题的个人笔记")
        val session = db.createPracticeSession(kept, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        val before = db.getCatalogStats().totalQuestions

        val result = db.deleteFolder("待删除")
        assertEquals(1, result.first)
        assertEquals(1, result.second)
        assertEquals(before - 1, db.getCatalogStats().totalQuestions)
        assertNotNull(db.getCollectionOutline(kept))
        assertEquals(shared.questionId, db.getCollectionOutline(kept)!!.items.first().questionId)
        assertNotNull(db.getPracticeSession(session.sessionId))
        assertTrue(db.listStudyItems("favorite").any { it.occurrenceId == shared.occurrenceId })
        JdbcQbSqliteDriver.openReadOnly(db.stateFile).use { state ->
            assertEquals("保留已删除原题的个人笔记", state.queryString("SELECT body FROM question_notes WHERE occurrence_id = ?", deletedQuestion.occurrenceId.toString()))
        }
        withCatalogConnection { conn ->
            assertEquals(0L, conn.queryLong("SELECT COUNT(*) FROM questions WHERE question_id = ?", deletedQuestion.questionId))
            assertEquals(0L, conn.queryLong("SELECT COUNT(*) FROM data_conflicts WHERE question_id = ?", deletedQuestion.questionId))
            assertEquals(0L, conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = 'private-image'"))
            assertEquals(1L, conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = 'shared-image'"))
            conn.rawQuery("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
        }
    }

    @Test
    fun `single question deletion clears strict version references and keeps shared occurrence`() {
        val (deleted, kept) = importStrictDeletionFixture()
        val items = db.getCollectionOutline(deleted)!!.items
        assertTrue(db.deleteOccurrence(items.first().occurrenceId))
        assertEquals(1, db.getCollectionOutline(kept)!!.items.size)
        items.drop(1).forEach { assertTrue(db.deleteOccurrence(it.occurrenceId)) }
        withCatalogConnection { conn ->
            conn.rawQuery("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
            assertEquals(0L, conn.queryLong("SELECT COUNT(*) FROM catalog_images WHERE image_id = 'private-image'"))
        }
    }

    @Test
    fun `strict imported batch deletion keeps other import runs`() {
        val (_, kept) = importStrictDeletionFixture()
        withCatalogConnection { conn ->
            conn.execSQL("INSERT INTO import_runs SELECT 'keep_run', snapshot_id, schema_revision, source_root, started_at, completed_at, status, stats_json FROM import_runs WHERE run_id = 'run_manual'")
            conn.execSQL("UPDATE source_files SET run_id = 'keep_run' WHERE source_file_id = (SELECT source_file_id FROM collections WHERE collection_id = ?)", arrayOf(kept))
        }
        assertEquals(1 to 1, db.deleteImportRun("run_manual"))
        assertEquals(listOf(kept), db.listAllCollections().map { it.collectionId })
        withCatalogConnection { conn ->
            assertEquals(0L, conn.queryLong("SELECT COUNT(*) FROM import_runs WHERE run_id = 'run_manual'"))
            conn.rawQuery("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
        }
    }

    @Test
    fun `failed batch deletion rolls back catalog and can be retried`() {
        val (deleted, kept) = importStrictDeletionFixture()
        val stats = db.getCatalogStats()
        withCatalogConnection { conn ->
            conn.execSQL("CREATE TRIGGER block_delete BEFORE DELETE ON source_files BEGIN SELECT RAISE(ABORT, 'injected deletion failure'); END")
        }
        try {
            db.deleteCollectionsBatch(listOf(deleted, deleted, "missing"))
            throw AssertionError("Expected transactional failure")
        } catch (expected: java.sql.SQLException) {
            assertTrue(expected.message.orEmpty().contains("injected deletion failure"))
        }
        assertEquals(stats.totalQuestions, db.getCatalogStats().totalQuestions)
        assertEquals(stats.totalCollections, db.getCatalogStats().totalCollections)
        withCatalogConnection { it.execSQL("DROP TRIGGER block_delete") }
        assertEquals(1 to 1, db.deleteCollectionsBatch(listOf(deleted, deleted, "missing")))
        assertNotNull(db.getCollectionOutline(kept))
        assertEquals(0 to 0, db.deleteCollectionsBatch(listOf(deleted)))
    }

    @Test
    fun `catalog deletion removes stale active practice and search results without losing history`() = runBlocking {
        val (deleted, _) = importStrictDeletionFixture()
        val session = db.createPracticeSession(deleted, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        workspace.resumePracticeSession(session.sessionId)
        workspace.executeSearch("独有题目")
        withTimeout(5_000) {
            while (workspace.state.value.activeSession == null || workspace.state.value.searchResults.isEmpty()) {
                kotlinx.coroutines.delay(10)
            }
        }
        workspace.deleteCollectionsBatch(listOf(deleted))
        withTimeout(5_000) {
            while (workspace.state.value.catalogStats.totalCollections != 1) kotlinx.coroutines.delay(10)
        }
        assertNull(workspace.state.value.activeSession)
        assertTrue(workspace.state.value.searchResults.isEmpty())
        assertNotNull(db.getPracticeSession(session.sessionId))
    }

    @Test
    fun `deleting another collection preserves active test answer drafts`() = runBlocking {
        val (deleted, kept) = importStrictDeletionFixture()
        val session = db.createPracticeSession(kept, PracticeMode.TEST, PracticeOrderMode.SEQUENTIAL)
        workspace.resumePracticeSession(session.sessionId)
        withTimeout(5_000) {
            while (workspace.state.value.activeSession == null) kotlinx.coroutines.delay(10)
        }
        workspace.setSessionDraft(1, "B")
        workspace.deleteCollectionsBatch(listOf(deleted))
        withTimeout(5_000) {
            while (workspace.state.value.catalogStats.totalCollections != 1) kotlinx.coroutines.delay(10)
        }
        assertEquals(session.sessionId, workspace.state.value.activeSession?.sessionId)
        assertEquals("B", workspace.state.value.sessionDrafts[1])
    }

    @Test
    fun `built in examples can be deleted from a fresh catalog`() {
        assertBuiltInExamplesCanBeDeleted()
    }

    @Test
    fun `built in examples can be deleted after importing a non cascading catalog`() {
        importStrictDeletionFixture()
        assertBuiltInExamplesCanBeDeleted()
    }

    private fun assertBuiltInExamplesCanBeDeleted() {
        val originalCollections = db.listAllCollections().associate { collection ->
            collection.collectionId to db.getCollectionOutline(collection.collectionId)!!.items
        }
        val originalQuestionCount = db.getCatalogStats().totalQuestions
        // 示例沿用当前 catalog 的 schema，必须同时覆盖本地 CASCADE 和导入库 NO ACTION。
        QuestionBankParsers.loadDemoQuestions(db)
        val examples = db.listAllCollections().filter { it.collectionId !in originalCollections }
        assertEquals(2, examples.size)
        val general = examples.single { it.displayPath.startsWith("内置示例/") }
        val medical = examples.single { it.collectionId != general.collectionId }
        val generalQuestionCount = db.getCollectionOutline(general.collectionId)!!.items.size

        assertEquals(1 to generalQuestionCount, db.deleteFolder("内置示例"))
        assertNull(db.getCollectionOutline(general.collectionId))
        assertNotNull(db.getCollectionOutline(medical.collectionId))
        withCatalogConnection { conn ->
            conn.rawQuery("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
        }
        assertTrue(db.deleteCollection(medical.collectionId))
        assertFalse(db.deleteCollection(medical.collectionId))

        db.close()
        db.ensureInitialized()
        assertEquals(originalCollections.keys, db.listAllCollections().map { it.collectionId }.toSet())
        assertEquals(originalQuestionCount, db.getCatalogStats().totalQuestions)
        originalCollections.forEach { (collectionId, items) ->
            assertEquals(items, db.getCollectionOutline(collectionId)!!.items)
        }
        withCatalogConnection { conn ->
            conn.rawQuery("PRAGMA foreign_key_check").use { assertFalse(it.moveToNext()) }
        }
    }

    @Test
    fun `startup publishes library before slow statistics and coalesces repeated initialization`() = runBlocking {
        QuestionBankParsers.loadDemoQuestions(db)
        db.setFts4UserPaused(true)
        val statsEntered = CountDownLatch(1)
        val releaseStats = CountDownLatch(1)
        val statsQueries = AtomicInteger()
        observeCatalogQueries { sql ->
            if (sql.contains("GROUP BY raw_type, canonical_type")) {
                statsQueries.incrementAndGet()
                statsEntered.countDown()
                check(releaseStats.await(5, TimeUnit.SECONDS)) { "Statistics test gate timed out" }
            }
        }
        assertFalse(workspace.state.value.catalogLoaded)
        workspace.initializeAsync()
        try {
            assertTrue(statsEntered.await(5, TimeUnit.SECONDS))
            val early = workspace.state.value
            assertTrue(early.catalogLoaded)
            assertFalse(early.initialized)
            assertEquals(2, early.allCollections.size)
            assertTrue(early.libraryEntries.any { it.path == "内置示例" })
            repeat(10) { workspace.initializeAsync() }
            workspace.openFolder("内置示例")
        } finally {
            releaseStats.countDown()
        }
        withTimeout(5_000) {
            while (!workspace.state.value.initialized ||
                workspace.state.value.libraryEntries.none { it.path.startsWith("内置示例/") }
            ) kotlinx.coroutines.delay(10)
        }
        assertEquals(1, statsQueries.get())
        assertEquals("内置示例", workspace.state.value.currentFolderPath)
        assertEquals(2, workspace.state.value.catalogStats.totalCollections)
    }

    @Test
    fun `startup failure remains unloaded and explicit retry loads a genuinely empty catalog`() = runBlocking {
        val failOnce = AtomicBoolean(true)
        observeCatalogQueries { sql ->
            if (sql.contains("COUNT(cq.occurrence_id)") && failOnce.compareAndSet(true, false)) {
                throw java.sql.SQLException("injected catalog read failure")
            }
        }
        workspace.initializeAsync()
        withTimeout(5_000) {
            while (workspace.state.value.initializationError == null) kotlinx.coroutines.delay(10)
        }
        assertFalse(workspace.state.value.catalogLoaded)
        assertFalse(workspace.state.value.initialized)
        assertTrue(workspace.state.value.initializationError!!.contains("injected catalog read failure"))
        withTimeout(5_000) {
            while (!workspace.state.value.initialized) {
                workspace.initializeAsync()
                kotlinx.coroutines.delay(10)
            }
        }
        assertTrue(workspace.state.value.catalogLoaded)
        assertTrue(workspace.state.value.allCollections.isEmpty())
        assertNull(workspace.state.value.initializationError)
    }

    @Test
    fun `opening library defers FTS probing until a search consumer needs it`() {
        QuestionBankParsers.loadDemoQuestions(db)
        withCatalogConnection { conn ->
            conn.execSQL("DELETE FROM schema_meta WHERE key = 'fts5_dirty'")
        }
        val probes = AtomicInteger()
        observeCatalogQueries { sql ->
            if (sql.contains("name = 'question_fts'")) probes.incrementAndGet()
        }
        db.ensureInitialized()
        assertEquals(2, db.listAllCollections().size)
        assertEquals(0, probes.get())
        db.searchKeyword("细胞")
        assertEquals(1, probes.get())
        db.getSearchIndexStatus()
        assertEquals(1, probes.get())
    }

    private fun observeCatalogQueries(onQuery: (String) -> Unit) {
        val root = db.rootDir
        db.close()
        val driver = object : QbSqliteDriver by JdbcQbSqliteDriver {
            override fun openReadWrite(file: File): QbConnection {
                val delegate = JdbcQbSqliteDriver.openReadWrite(file)
                if (file.name != "catalog.sqlite3") return delegate
                return object : QbConnection by delegate {
                    override fun rawQuery(sql: String, selectionArgs: Array<String>): QbCursor {
                        onQuery(sql)
                        return delegate.rawQuery(sql, selectionArgs)
                    }
                }
            }
        }
        db = QuestionBankDatabase(root, driver)
        workspace = QuestionBankWorkspace(
            appContext = null,
            db = db,
            vectorIndex = QuestionBankVectorIndex(root),
            cacheDirProvider = { File(tempDir, "cache") },
            exportsDirProvider = { File(tempDir, "exports") },
        )
    }

    private fun withCatalogConnection(block: (QbConnection) -> Unit) {
        JdbcQbSqliteDriver.openReadWrite(db.catalogFile).use { conn ->
            conn.execSQL("PRAGMA foreign_keys = ON")
            block(conn)
        }
    }

    private fun importStrictDeletionFixture(): Pair<String, String> {
        // 模拟外部库的 NO ACTION 外键，不能再用本地带 CASCADE 的 schema 冒充兼容性测试。
        val strictDriver = object : QbSqliteDriver by JdbcQbSqliteDriver {
            override fun openReadWrite(file: File): QbConnection {
                val delegate = JdbcQbSqliteDriver.openReadWrite(file)
                return object : QbConnection by delegate {
                    override fun execSQL(sql: String, bindArgs: Array<Any?>) {
                        val strictSql = if (sql.startsWith("CREATE TABLE")) sql
                            .replace(" ON DELETE CASCADE", "")
                            .replace("run_id TEXT NOT NULL,", "run_id TEXT NOT NULL REFERENCES import_runs(run_id),")
                            .replace("canonical_version_id TEXT NOT NULL,", "canonical_version_id TEXT NOT NULL REFERENCES question_versions(version_id),")
                            .replace("observed_version_id TEXT NOT NULL,", "observed_version_id TEXT NOT NULL REFERENCES question_versions(version_id),")
                            else sql
                        delegate.execSQL(strictSql, bindArgs)
                    }
                }
            }
        }
        val external = QuestionBankDatabase(File(tempDir, "strict-external"), strictDriver)
        external.ensureInitialized()
        val deleted = external.createOrGetCollection("待删除/一章.manual")
        val kept = external.createOrGetCollection("保留/二章.manual")
        val shared = RawQuestionInput("单选题", "共享题目", listOf("甲", "乙"), "A", imageIds = listOf("shared-image"))
        val unique = RawQuestionInput("单选题", "独有题目", listOf("甲", "乙"), "A", imageIds = listOf("private-image"))
        external.addQuestionsToCollection(deleted.collectionId, listOf(shared, unique), mapOf("shared-image" to byteArrayOf(1), "private-image" to byteArrayOf(2)))
        external.addQuestionsToCollection(kept.collectionId, listOf(shared))
        external.addQuestionsToCollection(deleted.collectionId, listOf(unique.copy(answer = "B")))
        external.close()
        db.importExternalMedicalCatalogSqlite(external.catalogFile, replaceExisting = true)
        return deleted.collectionId to kept.collectionId
    }

    @Test
    fun `workspace cursor update and favorite set stay synchronized in memory`() = runBlocking {
        QuestionBankParsers.loadDemoQuestions(db)
        workspace.refreshAllSnapshot()
        val firstCol = workspace.state.value.allCollections.first()
        val session = db.createPracticeSession(
            collectionId = firstCol.collectionId,
            mode = PracticeMode.PRACTICE,
            orderMode = PracticeOrderMode.SEQUENTIAL,
        )
        assertTrue(session.items.size >= 2)
        val firstOccId = session.items.first().question.occurrenceId

        // 模拟复盘跳题更新游标：内存中的 activeSession.lastPosition 必须即时同步
        workspace.resumePracticeSession(session.sessionId)
        val deadline = System.currentTimeMillis() + 3000L
        while (workspace.state.value.activeSession == null && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(20L)
        }
        assertNotNull(workspace.state.value.activeSession)
        workspace.updateActiveSessionCursor(position = 2, durationMs = 15_000L)
        assertEquals(2, workspace.state.value.activeSession?.lastPosition)
        assertEquals(15_000L, workspace.state.value.activeSession?.durationMs)

        // 收藏切换后 favoriteOccurrenceIds 同步刷新，供搜题结果卡片实时展示“已藏”
        db.toggleFavorite(firstOccId)
        workspace.refreshAllSnapshot()
        assertTrue(firstOccId in workspace.state.value.favoriteOccurrenceIds)
    }

    @Test
    fun `archive all sessions and upgraded AI tools enforce test secrecy and full study loop`() = runBlocking {
        QuestionBankParsers.loadDemoQuestions(db)
        val col = db.listAllCollections().first()
        val s1 = db.createPracticeSession(col.collectionId, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        val s2 = db.createPracticeSession(col.collectionId, PracticeMode.TEST, PracticeOrderMode.SEQUENTIAL)
        val testQuestion = s2.items.first().question

        // 测试模式进行中：search_questions 和 get_practice_session 都必须严格保密答案与解析
        val searchRes = callTool(
            JSONObject()
                .put("action", "search_questions")
                .put("query", testQuestion.stem.take(6))
                .put("include_solution", true),
        )
        assertTrue(searchRes.success)
        val searchJson = JSONObject(searchRes.result.toString())
        val matched = (0 until searchJson.getJSONArray("results").length())
            .map { searchJson.getJSONArray("results").getJSONObject(it) }
            .first { it.getString("question_id") == testQuestion.questionId }
        assertTrue(matched.getBoolean("test_secrecy_enforced"))
        assertTrue(matched.isNull("answer") || matched.optString("answer").isEmpty())

        val sessRes = callTool(
            JSONObject()
                .put("action", "get_practice_session")
                .put("session_id", s2.sessionId),
        )
        assertTrue(sessRes.success)
        val sessJson = JSONObject(sessRes.result.toString())
        assertTrue(sessJson.getBoolean("test_secrecy_enforced"))
        assertTrue(sessJson.getJSONArray("items").getJSONObject(0).isNull("answer"))

        // 互动抽背记错题 + 原路径错题目录 + 每日目标更新
        val occId = s1.items.first().question.occurrenceId
        assertTrue(callTool(JSONObject().put("action", "study_items").put("operation", "add_wrong").put("occurrence_id", occId)).success)
        val treeRes = callTool(JSONObject().put("action", "study_items").put("operation", "list_saved_tree").put("kind", "wrong"))
        assertTrue(treeRes.success)
        assertTrue(JSONObject(treeRes.result.toString()).getInt("count") >= 1)

        val goalsRes = callTool(
            JSONObject()
                .put("action", "update_study_goals")
                .put("daily_question_target", 50)
                .put("daily_duration_target_minutes", 45),
        )
        assertTrue(goalsRes.success)
        assertEquals(50, db.getStudyGoals().dailyQuestionTarget)
        assertEquals(45, db.getStudyGoals().dailyDurationTargetMinutes)

        // 一键全部归档 & 全部恢复
        val archAllRes = callTool(
            JSONObject()
                .put("action", "manage_practice_sessions")
                .put("operation", "archive_all")
                .put("status", "all"),
        )
        assertTrue(archAllRes.success)
        assertEquals(2, JSONObject(archAllRes.result.toString()).getInt("archived_count"))
        assertEquals(0, db.listSessionHistory("all").size)
        assertEquals(2, db.listSessionHistory("archived").size)

        val restoreAllRes = callTool(
            JSONObject()
                .put("action", "manage_practice_sessions")
                .put("operation", "restore_all"),
        )
        assertTrue(restoreAllRes.success)
        assertEquals(2, JSONObject(restoreAllRes.result.toString()).getInt("restored_count"))
        assertEquals(2, db.listSessionHistory("all").size)
    }

    @Test
    fun `concurrent vector index build handles adaptive splitting retries caching and fast top-k search`() = runBlocking {
        QuestionBankParsers.loadDemoQuestions(db)
        val requestCount = java.util.concurrent.atomic.AtomicInteger(0)
        val injectedRateLimit = java.util.concurrent.atomic.AtomicBoolean(false)
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newFixedThreadPool(4)
        server.createContext("/v1/embeddings") { exchange ->
            val reqNum = requestCount.incrementAndGet()
            val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
            val inputs = JSONObject(body).getJSONArray("input")
            // 首次请求模拟上游 HTTP 429 限流，验证指数退避重试
            if (injectedRateLimit.compareAndSet(false, true)) {
                exchange.responseHeaders.add("Retry-After", "1")
                val err = """{"error":"rate_limited"}""".toByteArray(Charsets.UTF_8)
                exchange.sendResponseHeaders(429, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }
            // 模拟批量过大时返回 HTTP 413，验证自动二分拆批
            if (inputs.length() > 4) {
                val err = """{"error":"batch_too_large"}""".toByteArray(Charsets.UTF_8)
                exchange.sendResponseHeaders(413, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
                return@createContext
            }
            val data = JSONArray()
            for (i in 0 until inputs.length()) {
                val text = inputs.getString(i)
                val vec = FloatArray(8)
                for (ch in text) {
                    vec[ch.code and 7] += 1f
                }
                val emb = JSONArray()
                vec.forEach { emb.put(it.toDouble()) }
                data.put(JSONObject().put("index", i).put("embedding", emb))
            }
            val resp = JSONObject().put("data", data).toString().toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.start()
        try {
            val baseUrl = "http://127.0.0.1:${server.address.port}/v1"
            val vecIndex = QuestionBankVectorIndex(tempDir) { _, builder -> builder.proxy(java.net.Proxy.NO_PROXY) }
            val (dims, _) = vecIndex.testConnection(baseUrl, "", "mock-emb")
            assertEquals(8, dims)

            val status = vecIndex.buildIndex(
                db = db,
                baseUrl = baseUrl,
                apiKey = "",
                model = "mock-emb",
                batchSize = 8,
                concurrency = 4,
            ) { _, _, _ -> }
            assertTrue(status.ready)
            assertEquals(8, status.dimensions)
            assertEquals(db.getCatalogStats().totalQuestions, status.indexedCount)

            val callsBeforeSearch = requestCount.get()
            val hits1 = vecIndex.searchSemantic("动作电位 去极化 钠通道", baseUrl, "", "mock-emb", limit = 5)
            assertTrue(hits1.isNotEmpty())
            assertEquals(callsBeforeSearch + 1, requestCount.get())

            // 第二次相同查询必须命中 LRU 缓存，不发任何 HTTP 请求
            val hits2 = vecIndex.searchSemantic("动作电位 去极化 钠通道", baseUrl, "", "mock-emb", limit = 5)
            assertEquals(hits1, hits2)
            assertEquals(callsBeforeSearch + 1, requestCount.get())

            // 增量续建（无新题时零网络请求且直接返回就绪）
            val callsBeforeNoop = requestCount.get()
            val noopStatus = vecIndex.buildIndex(db, baseUrl, "", "mock-emb", batchSize = 8, concurrency = 2) { _, _, _ -> }
            assertEquals(callsBeforeNoop, requestCount.get())
            assertEquals(status.indexedCount, noopStatus.indexedCount)

            // 模拟异常中断后 embeddings.bin 存在未提交尾字节，以及删题+增题后的流式压缩与增量追加
            fun activeMatrixFile(): File {
                val generation = org.json.JSONObject(File(tempDir, "vectors/active_generation.json").readText()).getString("generation")
                return File(tempDir, "vectors/embeddings_$generation.bin")
            }
            val matrixFile = activeMatrixFile()
            matrixFile.appendBytes(ByteArray(128) { 0x55 })
            assertTrue(vecIndex.loadStatus(db.getCatalogStats().totalQuestions).ready)

            val firstCol = db.listAllCollections().first()
            val firstOcc = db.getCollectionOutline(firstCol.collectionId)!!.items.first().occurrenceId
            assertTrue(db.deleteOccurrence(firstOcc))
            db.addQuestionsToCollection(
                firstCol.collectionId,
                listOf(
                    RawQuestionInput(
                        rawType = "单选题",
                        stem = "心肌细胞平台期主要涉及哪种离子通道？",
                        options = listOf("L型钙通道", "氯通道"),
                        answer = "A",
                    ),
                ),
            )
            val totalAfterEdit = db.getCatalogStats().totalQuestions
            val rebuilt = vecIndex.buildIndex(db, baseUrl, "", "mock-emb", batchSize = 8, concurrency = 2) { _, _, _ -> }
            assertTrue(rebuilt.ready)
            assertEquals(totalAfterEdit, rebuilt.indexedCount)
            val rebuiltMatrix = activeMatrixFile()
            assertTrue("Compaction must publish a new generation", rebuiltMatrix != matrixFile)
            assertEquals(8L + totalAfterEdit.toLong() * 8L * 4L, rebuiltMatrix.length())

            val hitsAfterCompaction = vecIndex.searchSemantic("心肌细胞 平台期 L型钙通道", baseUrl, "", "mock-emb", limit = 5)
            assertTrue(hitsAfterCompaction.isNotEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `rapid navigation publishes entries for the final folder and saved kind only`() = runBlocking {
        QuestionBankParsers.loadDemoQuestions(db)
        val col = db.listAllCollections().first { it.subject == "生理学" }
        assertTrue(db.toggleFavorite(db.getCollectionOutline(col.collectionId)!!.items.first().occurrenceId))
        val roots = db.browseLibrary("")
        val favorites = db.browseSavedLibrary("favorite", "")
        assertTrue(roots.isNotEmpty() && favorites.isNotEmpty())
        workspace.openFolder("考研/子目录")
        workspace.openManageFolder("一级/二级")
        workspace.openSavedFolder("wrong", "考研")
        assertTrue(workspace.navigateUpFolder())
        assertTrue(workspace.navigateUpManageFolder())
        workspace.openSavedFolder("favorite", "考研")
        assertTrue(workspace.navigateUpFolder())
        assertTrue(workspace.navigateUpManageFolder())
        assertTrue(workspace.navigateUpSavedFolder())
        val settled = withTimeout(5_000) {
            workspace.state.first {
                it.libraryEntries == roots && it.manageFolderEntries == roots && it.savedLibraryEntries == favorites
            }
        }
        assertEquals("", settled.currentFolderPath)
        assertEquals("", settled.manageFolderPath)
        assertEquals("", settled.savedFolderPath)
        assertEquals("favorite", settled.savedLibraryKind)
    }

    @Test
    fun `synchronous folder back navigation test-mode draft override and active session deletion stay consistent`() = runBlocking {
        QuestionBankParsers.loadDemoQuestions(db)
        workspace.refreshAllSnapshot()

        // 1. 连续快速回退多级目录：同步更新路径，避免异步竞态读到过期路径
        workspace.openFolder("考研/专硕考研（306临床医学综合能力）/考点顺序/生理学")
        assertTrue(workspace.navigateUpFolder())
        assertEquals("考研/专硕考研（306临床医学综合能力）/考点顺序", workspace.state.value.currentFolderPath)
        assertTrue(workspace.navigateUpFolder())
        assertEquals("考研/专硕考研（306临床医学综合能力）", workspace.state.value.currentFolderPath)
        assertTrue(workspace.navigateUpFolder())
        assertEquals("考研", workspace.state.value.currentFolderPath)
        assertTrue(workspace.navigateUpFolder())
        assertEquals("", workspace.state.value.currentFolderPath)
        assertFalse(workspace.navigateUpFolder())

        // 同样校验管理目录与错题/收藏目录的同步连续回退
        workspace.openManageFolder("一级/二级/三级")
        assertTrue(workspace.navigateUpManageFolder())
        assertEquals("一级/二级", workspace.state.value.manageFolderPath)
        assertTrue(workspace.navigateUpManageFolder())
        assertEquals("一级", workspace.state.value.manageFolderPath)
        assertTrue(workspace.navigateUpManageFolder())
        assertEquals("", workspace.state.value.manageFolderPath)
        assertFalse(workspace.navigateUpManageFolder())

        workspace.openSavedFolder("wrong", "考研/生理学")
        assertTrue(workspace.navigateUpSavedFolder())
        assertEquals("考研", workspace.state.value.savedFolderPath)
        assertTrue(workspace.navigateUpSavedFolder())
        assertEquals("", workspace.state.value.savedFolderPath)
        assertFalse(workspace.navigateUpSavedFolder())

        // 2. 测试模式下修改已保存题目的草稿答案，交卷时必须覆盖提交最新草稿
        val col = db.listAllCollections().first { it.subject == "生理学" }
        val testSession = db.createPracticeSession(col.collectionId, PracticeMode.TEST, PracticeOrderMode.SEQUENTIAL)
        db.submitSessionAnswer(testSession.sessionId, 1, "B") // 初次误选 B（标准答案为 A）
        val finished = db.finishPracticeSession(
            sessionId = testSession.sessionId,
            pendingAnswers = mapOf(1 to "A"), // 交卷前改为 A 的本地草稿
            durationMs = 12_000L,
        )
        assertEquals("complete", finished.status)
        assertEquals("A", finished.items.first().submittedAnswer)
        assertEquals(1, finished.items.first().isCorrect)

        // 3. 刷题会话中删除当前题目后，内存中的 activeSession 必须同步移除该题
        val liveSession = db.createPracticeSession(col.collectionId, PracticeMode.PRACTICE, PracticeOrderMode.SEQUENTIAL)
        val initialCount = liveSession.items.size
        val targetOccId = liveSession.items.first().question.occurrenceId
        workspace.resumePracticeSession(liveSession.sessionId)
        val waitLoad = System.currentTimeMillis() + 3000L
        while (workspace.state.value.activeSession?.sessionId != liveSession.sessionId && System.currentTimeMillis() < waitLoad) {
            kotlinx.coroutines.delay(20L)
        }
        assertEquals(initialCount, workspace.state.value.activeSession?.items?.size)
        workspace.deleteSingleQuestion(targetOccId)
        val waitDel = System.currentTimeMillis() + 3000L
        while (workspace.state.value.activeSession?.items?.size == initialCount && System.currentTimeMillis() < waitDel) {
            kotlinx.coroutines.delay(20L)
        }
        assertEquals(initialCount - 1, workspace.state.value.activeSession?.items?.size)
        assertTrue(workspace.state.value.activeSession?.items?.none { it.question.occurrenceId == targetOccId } == true)
    }

    private suspend fun callTool(request: JSONObject) =
        aiTools.execute(AITool("question_bank", listOf(ToolParameter("request", request.toString()))))

    private fun writeMinimalXlsx(file: File) {
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun entry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                   <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                     <sheets><sheet name="生理" sheetId="1" r:id="rId1"/></sheets>
                   </workbook>""",
            )
            entry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?>
                   <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                     <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                   </Relationships>""",
            )
            entry(
                "xl/sharedStrings.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                   <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                     <si><t>题型</t></si><si><t>题目</t></si><si><t>选项A</t></si><si><t>选项B</t></si><si><t>答案</t></si>
                     <si><t>A1型题</t></si><si><t>动作电位上升支由哪种离子内流引起？</t></si><si><t>Na+</t></si><si><t>K+</t></si><si><t>A</t></si>
                     <si><t>判断题</t></si><si><t>红细胞没有细胞核。</t></si><si><t>正确</t></si>
                   </sst>""",
            )
            entry(
                "xl/worksheets/sheet1.xml",
                """<?xml version="1.0" encoding="UTF-8"?>
                   <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                     <sheetData>
                       <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c><c r="D1" t="s"><v>3</v></c><c r="E1" t="s"><v>4</v></c></row>
                       <row r="2"><c r="A2" t="s"><v>5</v></c><c r="B2" t="s"><v>6</v></c><c r="C2" t="s"><v>7</v></c><c r="D2" t="s"><v>8</v></c><c r="E2" t="s"><v>9</v></c></row>
                       <row r="3"><c r="A3" t="s"><v>10</v></c><c r="B3" t="s"><v>11</v></c><c r="E3" t="s"><v>12</v></c></row>
                     </sheetData>
                   </worksheet>""",
            )
        }
    }

    private fun writeMinimalDocx(file: File) {
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?>
                   <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                     <w:body>
                       <w:p><w:r><w:t>1.[A1型题] 正常成人静息心率范围是？</w:t></w:r></w:p>
                       <w:p><w:r><w:t>A. 40-60次/分</w:t></w:r></w:p>
                       <w:p><w:r><w:t>B. 60-100次/分</w:t></w:r></w:p>
                       <w:p><w:r><w:t>答案：B</w:t></w:r></w:p>
                       <w:p><w:r><w:t>解析：正常窦性心律60-100次/分。</w:t></w:r></w:p>
                     </w:body>
                   </w:document>""".toByteArray(Charsets.UTF_8),
            )
            zip.closeEntry()
        }
    }

    /** JVM 测试专用 sqlite-jdbc 驱动实现。 */
    private object JdbcQbSqliteDriver : QbSqliteDriver {
        override fun openReadWrite(file: File): QbConnection {
            file.parentFile?.mkdirs()
            val conn = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
            return JdbcQbConnection(conn)
        }

        override fun openReadOnly(file: File): QbConnection {
            val conn = DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}")
            return JdbcQbConnection(conn)
        }

        private class JdbcQbConnection(private val conn: Connection) : QbConnection {
            override fun execSQL(sql: String, bindArgs: Array<Any?>) {
                if (bindArgs.isEmpty()) {
                    conn.createStatement().use { it.execute(sql) }
                } else {
                    conn.prepareStatement(sql).use { ps ->
                        bindArgs.forEachIndexed { idx, arg ->
                            when (arg) {
                                null -> ps.setObject(idx + 1, null)
                                is ByteArray -> ps.setBytes(idx + 1, arg)
                                is Int -> ps.setInt(idx + 1, arg)
                                is Long -> ps.setLong(idx + 1, arg)
                                is Double -> ps.setDouble(idx + 1, arg)
                                else -> ps.setString(idx + 1, arg.toString())
                            }
                        }
                        ps.executeUpdate()
                    }
                }
            }

            override fun rawQuery(sql: String, selectionArgs: Array<String>): QbCursor {
                val ps = conn.prepareStatement(sql)
                selectionArgs.forEachIndexed { idx, arg -> ps.setString(idx + 1, arg) }
                val rs = ps.executeQuery()
                return JdbcQbCursor(ps, rs)
            }

            override fun compileStatement(sql: String): QbStatement =
                JdbcQbStatement(conn, conn.prepareStatement(sql))

            override fun <T> inTransaction(block: () -> T): T {
                val prev = conn.autoCommit
                if (!prev) return block()
                conn.autoCommit = false
                return try {
                    val res = block()
                    conn.commit()
                    res
                } catch (t: Throwable) {
                    runCatching { conn.rollback() }
                    throw t
                } finally {
                    conn.autoCommit = true
                }
            }

            override fun close() {
                if (!conn.isClosed) conn.close()
            }
        }

        private class JdbcQbStatement(
            private val conn: Connection,
            private val ps: java.sql.PreparedStatement,
        ) : QbStatement {
            override fun bindNull(index: Int) = ps.setObject(index, null)
            override fun bindLong(index: Int, value: Long) = ps.setLong(index, value)
            override fun bindDouble(index: Int, value: Double) = ps.setDouble(index, value)
            override fun bindString(index: Int, value: String) = ps.setString(index, value)
            override fun bindBlob(index: Int, value: ByteArray) = ps.setBytes(index, value)
            override fun clearBindings() = ps.clearParameters()
            override fun execute() {
                ps.executeUpdate()
            }
            override fun executeInsert(): Long {
                ps.executeUpdate()
                return conn.createStatement().use { st ->
                    st.executeQuery("SELECT last_insert_rowid()").use { rs ->
                        if (rs.next()) rs.getLong(1) else -1L
                    }
                }
            }
            override fun close() {
                runCatching { ps.close() }
            }
        }

        private class JdbcQbCursor(
            private val ps: java.sql.PreparedStatement,
            private val rs: ResultSet,
        ) : QbCursor {
            override fun moveToNext(): Boolean = rs.next()
            override fun getString(index: Int): String? = rs.getString(index + 1)
            override fun getLong(index: Int): Long = rs.getLong(index + 1)
            override fun getInt(index: Int): Int = rs.getInt(index + 1)
            override fun getDouble(index: Int): Double = rs.getDouble(index + 1)
            override fun getBlob(index: Int): ByteArray? = rs.getBytes(index + 1)
            override fun isNull(index: Int): Boolean = rs.getObject(index + 1) == null
            override fun getColumnIndex(name: String): Int = runCatching { rs.findColumn(name) - 1 }.getOrDefault(-1)
            override fun close() {
                runCatching { rs.close() }
                runCatching { ps.close() }
            }
        }
    }
}
