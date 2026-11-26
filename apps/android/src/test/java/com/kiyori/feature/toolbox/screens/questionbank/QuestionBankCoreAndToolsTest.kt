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
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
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
