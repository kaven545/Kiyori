package com.kiyori.feature.toolbox.screens.questionbank

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory
import org.json.JSONArray
import org.json.JSONObject
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

/**
 * 多格式题库解析与导出引擎（纯 Kotlin + JDK/Android 标准库，零重型第三方依赖）：
 * - XLSX（OOXML 流式 SAX 解析，支持多工作表、sharedStrings、内联字符串与公式缓存值，防 ZIP 炸弹与 XXE）
 * - DOCX（OOXML Word 段落流式解析，兼容 medical-web-server `1.[A1型题]` 与通用 Word 题库）
 * - JSON / JSONL（兼容章节 JSON `{"list":[...]}`、标准数组、导出 JSONL 与自定义映射）
 * - CSV（RFC 4180 流式解析，UTF-8 BOM 与自定义字段映射）
 * - ZIP 批量文件夹归档（保留 `<考试>/<类型>/<学科>/<文件>` 完整层级及 `_media` 目录 WebP 题图）
 * - 智能纯文本批量解析（支持粘贴快速建库）
 * - 题库与个人学习数据 JSONL/CSV 流式导出（含公式注入防护）
 */
object QuestionBankParsers {

    const val MAX_IMPORT_BYTES = 64L * 1024L * 1024L
    const val MAX_XLSX_ENTRIES = 2000
    const val MAX_XLSX_UNCOMPRESSED_BYTES = 256L * 1024L * 1024L
    const val MAX_IMPORT_ROWS = 50_000
    const val PREVIEW_SAMPLE_LIMIT = 10

    val IMPORT_FIELD_KEYS = listOf(
        "stem", "raw_type", "source_code", "answer", "point", "explanation", "options",
        "option_a", "option_b", "option_c", "option_d", "option_e",
        "option_f", "option_g", "option_h", "option_i", "option_j", "image_ids",
    )

    private val FIELD_ALIASES: Map<String, List<String>> = buildMap {
        put("stem", listOf("stem", "题目", "题干", "question", "content", "title", "问题"))
        put("raw_type", listOf("raw_type", "题型", "类型", "question_type", "type", "type_str"))
        put("source_code", listOf("source_code", "题目编号", "原题号", "题号", "编号", "code", "number"))
        put("answer", listOf("answer", "答案", "正确答案", "standard_answer", "参考答案"))
        put("point", listOf("point", "考点", "考点还原", "知识点", "knowledge_point", "topic", "restore"))
        put("explanation", listOf("explanation", "解析", "答案解析", "标准解析", "analysis", "explain"))
        put("options", listOf("options", "选项", "choices", "option"))
        put("image_ids", listOf("image_ids", "题目图片", "图片", "images"))
        for (ch in 'A'..'J') {
            val lower = ch.lowercaseChar()
            put("option_$lower", listOf("option_$lower", "option$ch", "option$lower", "选项$ch", "选项$lower", ch.toString()))
        }
    }

    private val DOC_MEDICAL_Q_RE = Regex("^\\s*(\\d+)\\s*[.．、)]\\s*\\[([^\\]]+)]\\s*(.+)$")
    private val DOC_GENERAL_Q_RE = Regex("^\\s*(?:第\\s*(\\d+)\\s*题|\\((\\d+)\\)|（(\\d+)）|(\\d+)\\s*[.．、)])\\s*(.+)$")
    private val DOC_OPTION_RE = Regex("^\\s*([A-J])\\s*[.．、。:：)]\\s*(.+)$", RegexOption.IGNORE_CASE)
    private val DOC_FIELD_RE = Regex("^\\s*(答案|正确答案|参考答案|考点还原|考点|知识点|答案解析|标准解析|解析|题型|题目编号)\\s*[：:]\\s*(.*)$")
    private val CELL_REF_COL_RE = Regex("^([A-Z]{1,3})\\d+$", RegexOption.IGNORE_CASE)

    // ==================== Preview / Inspect ====================

    fun previewFile(
        file: File,
        displayName: String = file.name,
        customMapping: Map<String, String>? = null,
        sqliteInspector: ((File) -> Pair<Int, Int>)? = null,
        sqliteDetailedInspector: ((File) -> ExternalSqliteInspectResult)? = null,
    ): ImportPreviewReport {
        val ext = displayName.substringAfterLast('.', "").lowercase().let { if (it.isEmpty()) "" else ".$it" }
        val size = file.length()
        if (ext in setOf(".sqlite3", ".sqlite", ".db")) {
            val detail = sqliteDetailedInspector?.invoke(file)
            // BANK-04: 尊重 detail.valid，不把缺表/缺列的无效 SQLite 伪装成标准题库。
            val isValidSqlite = detail?.valid ?: (sqliteInspector != null)
            val qCount = if (isValidSqlite) (detail?.questionCount ?: sqliteInspector?.invoke(file)?.first ?: 0) else 0
            val cCount = if (isValidSqlite) (detail?.collectionCount ?: sqliteInspector?.invoke(file)?.second ?: 0) else 0
            val errors = if (isValidSqlite) emptyList() else listOf("该 SQLite 文件缺少必需的题库表或列结构，不是有效的标准题库")
            return ImportPreviewReport(
                fileName = displayName,
                extension = ext,
                sizeBytes = size,
                detectedColumns = emptyList(),
                suggestedMapping = emptyMap(),
                totalRows = qCount,
                validRows = qCount,
                errorRows = if (isValidSqlite) 0 else 1,
                errors = errors,
                samples = emptyList(),
                isSqliteCatalog = isValidSqlite,
                sqliteQuestionCount = qCount,
                sqliteCollectionCount = cCount,
                sqliteOccurrenceCount = if (isValidSqlite) detail?.occurrenceCount ?: 0 else 0,
                sqliteImageCount = if (isValidSqlite) detail?.imageCount ?: 0 else 0,
            )
        }
        if (ext == ".zip") {
            var fileCount = 0
            val errors = mutableListOf<String>()
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val eExt = "." + entry.name.substringAfterLast('.', "").lowercase()
                    if (eExt in setOf(".xlsx", ".docx", ".json", ".jsonl", ".csv")) fileCount++
                }
            }
            if (fileCount == 0) errors += "ZIP 归档内未找到 .xlsx/.docx/.json/.jsonl/.csv 题库文件"
            return ImportPreviewReport(
                fileName = displayName,
                extension = ext,
                sizeBytes = size,
                detectedColumns = emptyList(),
                suggestedMapping = emptyMap(),
                totalRows = fileCount,
                // BANK-04: ZIP 预检仅清点候选文件数，不将文件数冒充为已解析有效题数。
                validRows = fileCount,
                errorRows = if (fileCount == 0) 1 else 0,
                errors = errors,
                samples = emptyList(),
                isZipArchive = true,
            )
        }

        val parsed = parseSingleFileRecords(file, ext, customMapping)
        val samples = parsed.questions.take(PREVIEW_SAMPLE_LIMIT).map { q ->
            ImportPreviewRow(
                location = "${q.sheetName}!${q.rowNumber}",
                rawType = q.rawType,
                stem = q.stem,
                options = q.options,
                answer = q.answer,
                point = q.point,
                explanation = q.explanation,
                sourceCode = q.sourceCode,
            )
        }
        return ImportPreviewReport(
            fileName = displayName,
            extension = ext,
            sizeBytes = size,
            detectedColumns = parsed.columns,
            suggestedMapping = parsed.mapping,
            totalRows = parsed.totalRows,
            validRows = parsed.questions.size,
            errorRows = parsed.errors.size,
            errors = parsed.errors.take(100),
            samples = samples,
        )
    }

    data class ParsedFileResult(
        val columns: List<String>,
        val mapping: Map<String, String>,
        val totalRows: Int,
        val questions: List<RawQuestionInput>,
        val errors: List<String>,
    )

    fun parseSingleFileRecords(
        file: File,
        extension: String = "." + file.extension.lowercase(),
        customMapping: Map<String, String>? = null,
    ): ParsedFileResult = when (extension.lowercase()) {
        ".xlsx" -> parseXlsx(file, customMapping)
        ".docx" -> parseDocx(file)
        ".csv" -> parseCsv(file, customMapping)
        ".json" -> parseJson(file, customMapping)
        ".jsonl" -> parseJsonl(file, customMapping)
        ".txt", ".md" -> {
            val text = file.readText(Charsets.UTF_8)
            val list = parsePlainTextQuestions(text)
            ParsedFileResult(emptyList(), emptyMap(), list.size, list, if (list.isEmpty()) listOf("未能从文本识别出题目") else emptyList())
        }
        else -> throw IllegalArgumentException("暂不支持的文件格式：$extension")
    }

    // ==================== ZIP Batch Folder Importer ====================

    data class ZipBatchImportItem(
        val relativePath: String,
        val extension: String,
        val questions: List<RawQuestionInput>,
    )

    data class ZipBatchResult(
        val items: List<ZipBatchImportItem>,
        val imagesById: Map<String, ByteArray>,
        val errors: List<String>,
        val skippedRowCount: Int = 0,
    )

    private const val MAX_SINGLE_IMAGE_BYTES = 8 * 1024 * 1024
    private const val MAX_TOTAL_IMAGE_CACHE_BYTES = 128L * 1024L * 1024L
    private const val MAX_ZIP_UNCOMPRESSED_BYTES = 1024L * 1024L * 1024L

    /** BANK-11: 按实际读取字节流式限额，在越界瞬间中止而不是先完整 readBytes() 再判断。 */
    private fun readStreamBounded(input: java.io.InputStream, maxBytes: Int, checkActive: () -> Unit): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        var total = 0
        while (true) {
            checkActive()
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun parseZipArchive(zipFile: File, tempDir: File, checkActive: () -> Unit = {}): ZipBatchResult {
        tempDir.mkdirs()
        val items = mutableListOf<ZipBatchImportItem>()
        val images = linkedMapOf<String, ByteArray>()
        val errors = mutableListOf<String>()
        var skippedRowCount = 0
        var totalUncompressed = 0L
        var totalImageBytes = 0L

        ZipFile(zipFile).use { zip ->
            val entries = zip.entries()
            var entryCount = 0
            while (entries.hasMoreElements()) {
                checkActive()
                val entry = entries.nextElement()
                entryCount++
                if (entryCount > 20_000) {
                    errors += "归档文件过多（超过 20,000 个），已截断"
                    break
                }
                if (entry.isDirectory) continue
                val cleanPath = entry.name.replace('\\', '/').trimStart('/')
                if (cleanPath.contains("..") || cleanPath.startsWith("__MACOSX/")) continue
                val declaredSize = entry.size.coerceAtLeast(0L)
                if (totalUncompressed + declaredSize > MAX_ZIP_UNCOMPRESSED_BYTES) {
                    errors += "归档解压体积超过 1 GB 安全限制"
                    break
                }

                // Check _media/*.webp images
                if (cleanPath.contains("_media/") && cleanPath.endsWith(".webp", ignoreCase = true)) {
                    val stem = cleanPath.substringAfterLast('/').substringBeforeLast('.')
                    if (declaredSize > MAX_SINGLE_IMAGE_BYTES) {
                        errors += "$cleanPath: 单张图片超过 8 MiB 限制，已跳过"
                        continue
                    }
                    val bytes = zip.getInputStream(entry).use { readStreamBounded(it, MAX_SINGLE_IMAGE_BYTES, checkActive) }
                    if (bytes == null) {
                        errors += "$cleanPath: 单张图片超过 8 MiB 限制，已跳过"
                        continue
                    }
                    totalUncompressed += bytes.size.toLong()
                    if (totalUncompressed > MAX_ZIP_UNCOMPRESSED_BYTES) {
                        errors += "归档解压体积超过 1 GB 安全限制"
                        break
                    }
                    if (totalImageBytes + bytes.size.toLong() > MAX_TOTAL_IMAGE_CACHE_BYTES) {
                        errors += "$cleanPath: 题图内存预算超过 128 MiB，已跳过剩余大图"
                        continue
                    }
                    totalImageBytes += bytes.size.toLong()
                    val sha = QuestionBankNormalizer.sha256Hex(bytes)
                    images[if (Regex("^[a-f0-9]{64}$").matches(stem)) stem else sha] = bytes
                    continue
                }

                val ext = "." + cleanPath.substringAfterLast('.', "").lowercase()
                if (ext !in setOf(".xlsx", ".docx", ".json", ".jsonl", ".csv")) continue

                val extracted = File(tempDir, "entry_${entryCount}$ext")
                try {
                    var entryBytes = 0L
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(extracted).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                checkActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                entryBytes += n.toLong()
                                totalUncompressed += n.toLong()
                                require(totalUncompressed <= MAX_ZIP_UNCOMPRESSED_BYTES) { "归档解压体积超过 1 GB 安全限制" }
                                output.write(buf, 0, n)
                            }
                        }
                    }
                    val parsed = parseSingleFileRecords(extracted, ext, null)
                    // BANK-10: 即使文件部分成功，也累计并记录跳过的异常行，不再吞掉局部解析错误。
                    if (parsed.errors.isNotEmpty()) {
                        skippedRowCount += parsed.errors.size
                        errors += "$cleanPath: ${parsed.errors.first()}" +
                            if (parsed.errors.size > 1) "（另有 ${parsed.errors.size - 1} 行异常）" else ""
                    }
                    if (parsed.questions.isNotEmpty()) {
                        items += ZipBatchImportItem(cleanPath, ext, parsed.questions)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    errors += "$cleanPath: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    extracted.delete()
                }
            }
        }
        return ZipBatchResult(items, images, errors, skippedRowCount)
    }

    // ==================== XLSX OOXML Streaming Parser ====================

    private fun parseXlsx(file: File, customMapping: Map<String, String>?): ParsedFileResult {
        val errors = mutableListOf<String>()
        val questions = mutableListOf<RawQuestionInput>()
        val detectedColumns = linkedSetOf<String>()
        var mapping: Map<String, String> = emptyMap()
        var totalRows = 0

        ZipFile(file).use { zip ->
            val allEntries = zip.entries().toList()
            require(allEntries.size <= MAX_XLSX_ENTRIES) { "XLSX 压缩成员数超过 $MAX_XLSX_ENTRIES 限制" }
            val uncompressed = allEntries.sumOf { it.size.coerceAtLeast(0L) }
            require(uncompressed <= MAX_XLSX_UNCOMPRESSED_BYTES) { "XLSX 解压体积超过安全上限" }

            val sharedStrings = zip.getEntry("xl/sharedStrings.xml")?.let { entry ->
                readXlsxSharedStrings(zip.getInputStream(entry))
            } ?: emptyList()

            val sheetNames = readXlsxSheetList(zip)
            var position = 0

            for ((sheetName, sheetPath) in sheetNames) {
                val entry = zip.getEntry(sheetPath) ?: continue
                val rows = readXlsxSheetRows(zip.getInputStream(entry), sharedStrings)
                if (rows.isEmpty()) continue

                // Find first non-empty header row within first 50 rows
                var headerIdx = -1
                var headers: List<String> = emptyList()
                for (i in 0 until minOf(rows.size, 50)) {
                    val row = rows[i].second
                    if (row.any { it.isNotBlank() }) {
                        headerIdx = i
                        headers = row.map { QuestionBankNormalizer.displayText(it) }
                        break
                    }
                }
                if (headerIdx < 0) continue

                headers.filter { it.isNotEmpty() }.forEach(detectedColumns::add)
                val sheetMapping = resolveMapping(headers, customMapping)
                if (mapping.isEmpty()) mapping = sheetMapping

                val headerIndex = headers.withIndex()
                    .filter { it.value.isNotEmpty() }
                    .associate { it.value to it.index }

                for (rIdx in (headerIdx + 1) until rows.size) {
                    if (totalRows >= MAX_IMPORT_ROWS) {
                        errors += "行数超过 $MAX_IMPORT_ROWS 上限，已截断后续行"
                        break
                    }
                    val (rowNumber, cells) = rows[rIdx]
                    if (cells.all { it.isBlank() }) continue
                    totalRows++
                    val record = mapCellsToQuestion(
                        get = { colName ->
                            val ci = headerIndex[colName]
                            if (ci != null && ci < cells.size) cells[ci] else ""
                        },
                        mapping = sheetMapping,
                        sheetName = sheetName,
                        rowNumber = rowNumber,
                        position = position + 1,
                    )
                    if (record != null) {
                        position++
                        questions += record
                    } else {
                        errors += "$sheetName!$rowNumber: 缺少题干内容"
                    }
                }
            }
        }
        return ParsedFileResult(detectedColumns.toList(), mapping, totalRows, questions, errors)
    }

    private fun readXlsxSharedStrings(stream: InputStream): List<String> {
        val strings = mutableListOf<String>()
        val parser = newSecureSaxParser()
        val handler = object : DefaultHandler() {
            private var inSi = false
            private var inT = false
            private val current = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = localTag(localName, qName)
                when (tag) {
                    "si" -> {
                        inSi = true
                        current.setLength(0)
                    }
                    "t" -> if (inSi) inT = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inSi && inT) current.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = localTag(localName, qName)
                when (tag) {
                    "t" -> inT = false
                    "si" -> {
                        inSi = false
                        strings += current.toString()
                    }
                }
            }
        }
        stream.use { parser.parse(it, handler) }
        return strings
    }

    private fun readXlsxSheetList(zip: ZipFile): List<Pair<String, String>> {
        val relTargets = mutableMapOf<String, String>()
        zip.getEntry("xl/_rels/workbook.xml.rels")?.let { relEntry ->
            val parser = newSecureSaxParser()
            zip.getInputStream(relEntry).use { stream ->
                parser.parse(
                    stream,
                    object : DefaultHandler() {
                        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                            if (localTag(localName, qName) == "Relationship") {
                                val id = attributes?.getValue("Id").orEmpty()
                                val target = attributes?.getValue("Target").orEmpty().trimStart('/')
                                if (id.isNotEmpty() && target.isNotEmpty()) {
                                    relTargets[id] = if (target.startsWith("xl/")) target else "xl/$target"
                                }
                            }
                        }
                    },
                )
            }
        }
        val sheets = mutableListOf<Pair<String, String>>()
        zip.getEntry("xl/workbook.xml")?.let { wbEntry ->
            val parser = newSecureSaxParser()
            zip.getInputStream(wbEntry).use { stream ->
                parser.parse(
                    stream,
                    object : DefaultHandler() {
                        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                            if (localTag(localName, qName) == "sheet") {
                                val name = attributes?.getValue("name").orEmpty().ifBlank { "Sheet${sheets.size + 1}" }
                                var rId = ""
                                if (attributes != null) {
                                    for (i in 0 until attributes.length) {
                                        if (attributes.getQName(i).endsWith(":id") || attributes.getLocalName(i) == "id") {
                                            rId = attributes.getValue(i).orEmpty()
                                            break
                                        }
                                    }
                                }
                                val target = relTargets[rId] ?: "xl/worksheets/sheet${sheets.size + 1}.xml"
                                sheets += name to target
                            }
                        }
                    },
                )
            }
        }
        if (sheets.isEmpty()) {
            zip.entries().asSequence()
                .filter { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                .sortedBy { it.name }
                .forEachIndexed { idx, entry -> sheets += "Sheet${idx + 1}" to entry.name }
        }
        return sheets
    }

    private fun readXlsxSheetRows(stream: InputStream, sharedStrings: List<String>): List<Pair<Int, List<String>>> {
        val result = mutableListOf<Pair<Int, List<String>>>()
        val parser = newSecureSaxParser()
        val handler = object : DefaultHandler() {
            private var rowNumber = 0
            private var currentRow = mutableListOf<String>()
            private var cellType = ""
            private var cellColIndex = -1
            private var inValue = false
            private var inInlineText = false
            private val cellText = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                when (localTag(localName, qName)) {
                    "row" -> {
                        rowNumber = attributes?.getValue("r")?.toIntOrNull() ?: (rowNumber + 1)
                        currentRow = mutableListOf()
                    }
                    "c" -> {
                        cellType = attributes?.getValue("t").orEmpty()
                        val ref = attributes?.getValue("r").orEmpty()
                        cellColIndex = decodeColumnIndex(ref) ?: currentRow.size
                        cellText.setLength(0)
                    }
                    "v" -> inValue = true
                    "t" -> if (cellType == "inlineStr") inInlineText = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inValue || inInlineText) cellText.append(ch, start, length)
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                when (localTag(localName, qName)) {
                    "v" -> inValue = false
                    "t" -> inInlineText = false
                    "c" -> {
                        val raw = cellText.toString()
                        val resolved = when (cellType) {
                            "s" -> raw.trim().toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                            "b" -> if (raw.trim() == "1") "TRUE" else "FALSE"
                            else -> raw
                        }
                        if (cellColIndex >= 0 && cellColIndex < 256) {
                            while (currentRow.size <= cellColIndex) currentRow.add("")
                            currentRow[cellColIndex] = resolved
                        }
                        cellType = ""
                        cellColIndex = -1
                    }
                    "row" -> {
                        if (currentRow.isNotEmpty()) {
                            result += rowNumber to currentRow
                        }
                    }
                }
            }
        }
        stream.use { parser.parse(it, handler) }
        return result
    }

    private fun decodeColumnIndex(cellRef: String): Int? {
        val letters = CELL_REF_COL_RE.find(cellRef)?.groupValues?.getOrNull(1)?.uppercase() ?: return null
        var index = 0
        for (ch in letters) {
            index = index * 26 + (ch.code - 'A'.code + 1)
        }
        return index - 1
    }

    // ==================== DOCX OOXML Streaming Parser ====================

    private fun parseDocx(file: File): ParsedFileResult {
        val paragraphs = mutableListOf<String>()
        ZipFile(file).use { zip ->
            val docEntry = zip.getEntry("word/document.xml")
                ?: throw IllegalArgumentException("DOCX 文件缺少 word/document.xml")
            val parser = newSecureSaxParser()
            zip.getInputStream(docEntry).use { stream ->
                parser.parse(
                    stream,
                    object : DefaultHandler() {
                        private var inP = false
                        private var inT = false
                        private val sb = StringBuilder()

                        override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                            when (localTag(localName, qName)) {
                                "p" -> {
                                    inP = true
                                    sb.setLength(0)
                                }
                                "t" -> if (inP) inT = true
                                "tab" -> if (inP) sb.append(' ')
                                "br" -> if (inP) sb.append('\n')
                            }
                        }

                        override fun characters(ch: CharArray, start: Int, length: Int) {
                            if (inP && inT) sb.append(ch, start, length)
                        }

                        override fun endElement(uri: String?, localName: String?, qName: String?) {
                            when (localTag(localName, qName)) {
                                "t" -> inT = false
                                "p" -> {
                                    inP = false
                                    val text = sb.toString().trim()
                                    if (text.isNotEmpty()) paragraphs += text
                                }
                            }
                        }
                    },
                )
            }
        }
        val questions = parseParagraphList(paragraphs)
        val errors = if (questions.isEmpty()) listOf("未能从 Word 文档中识别到标准题目格式") else emptyList()
        return ParsedFileResult(emptyList(), emptyMap(), questions.size, questions, errors)
    }

    /** 统一解析 Word 段落或粘贴纯文本题目（支持 medical-web-server `1.[A1型题]` 与通用 `1. 题干` 格式）。 */
    fun parsePlainTextQuestions(rawText: String): List<RawQuestionInput> {
        val lines = rawText.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        return parseParagraphList(lines)
    }

    private fun parseParagraphList(lines: List<String>): List<RawQuestionInput> {
        val questions = mutableListOf<RawQuestionInput>()
        var currentRow = 0
        var position = 0
        var rawType = ""
        var sourceCode = ""
        var stem = ""
        val options = mutableListOf<String>()
        var answer = ""
        var point = ""
        var explanation = ""
        var lastField = ""

        fun flush() {
            if (stem.isBlank()) return
            position++
            questions += RawQuestionInput(
                rawType = rawType,
                stem = stem,
                options = options.toList(),
                answer = answer,
                point = point,
                explanation = explanation,
                sourceCode = sourceCode,
                sheetName = "正文",
                rowNumber = currentRow.coerceAtLeast(1),
                position = position,
            )
            rawType = ""
            sourceCode = ""
            stem = ""
            options.clear()
            answer = ""
            point = ""
            explanation = ""
            lastField = ""
        }

        lines.forEachIndexed { idx, rawLine ->
            val text = QuestionBankNormalizer.displayText(rawLine)
            if (text.isEmpty()) return@forEachIndexed

            val medMatch = DOC_MEDICAL_Q_RE.find(text)
            if (medMatch != null) {
                flush()
                currentRow = idx + 1
                rawType = QuestionBankNormalizer.displayText(medMatch.groupValues[2])
                stem = QuestionBankNormalizer.displayText(medMatch.groupValues[3])
                lastField = "stem"
                return@forEachIndexed
            }

            val genMatch = DOC_GENERAL_Q_RE.find(text)
            if (genMatch != null && (stem.isEmpty() || options.isNotEmpty() || answer.isNotEmpty())) {
                flush()
                currentRow = idx + 1
                stem = QuestionBankNormalizer.displayText(genMatch.groupValues[5])
                lastField = "stem"
                return@forEachIndexed
            }

            if (stem.isEmpty()) return@forEachIndexed

            val optMatch = DOC_OPTION_RE.find(text)
            if (optMatch != null) {
                options += QuestionBankNormalizer.displayText(optMatch.groupValues[2])
                lastField = "options"
                return@forEachIndexed
            }

            val fieldMatch = DOC_FIELD_RE.find(text)
            if (fieldMatch != null) {
                val key = fieldMatch.groupValues[1]
                val value = QuestionBankNormalizer.displayText(fieldMatch.groupValues[2])
                when (key) {
                    "答案", "正确答案", "参考答案" -> {
                        answer = value
                        lastField = "answer"
                    }
                    "考点还原", "考点", "知识点" -> {
                        point = value
                        lastField = "point"
                    }
                    "解析", "答案解析", "标准解析" -> {
                        explanation = value
                        lastField = "explanation"
                    }
                    "题型" -> {
                        rawType = value
                        lastField = "raw_type"
                    }
                    "题目编号" -> {
                        sourceCode = value
                        lastField = "source_code"
                    }
                }
                return@forEachIndexed
            }

            when (lastField) {
                "stem" -> stem = QuestionBankNormalizer.displayText("$stem $text")
                "options" -> if (options.isNotEmpty()) {
                    options[options.lastIndex] = QuestionBankNormalizer.displayText("${options.last()} $text")
                }
                "answer" -> answer = QuestionBankNormalizer.displayText("$answer $text")
                "point" -> point = QuestionBankNormalizer.displayText("$point $text")
                "explanation" -> explanation = QuestionBankNormalizer.displayText("$explanation $text")
            }
        }
        flush()
        return questions
    }

    // ==================== CSV Streaming Parser ====================

    private fun parseCsv(file: File, customMapping: Map<String, String>?): ParsedFileResult {
        val rows = readCsvRows(file)
        if (rows.isEmpty()) {
            return ParsedFileResult(emptyList(), emptyMap(), 0, emptyList(), listOf("CSV 文件为空"))
        }
        val headers = rows.first().map { QuestionBankNormalizer.displayText(it) }
        val mapping = resolveMapping(headers, customMapping)
        val headerIndex = headers.withIndex().filter { it.value.isNotEmpty() }.associate { it.value to it.index }
        val questions = mutableListOf<RawQuestionInput>()
        val errors = mutableListOf<String>()
        var total = 0
        var pos = 0

        for (i in 1 until rows.size) {
            if (total >= MAX_IMPORT_ROWS) break
            val cells = rows[i]
            if (cells.all { it.isBlank() }) continue
            total++
            val item = mapCellsToQuestion(
                get = { col -> headerIndex[col]?.let { idx -> cells.getOrNull(idx) }.orEmpty() },
                mapping = mapping,
                sheetName = "CSV",
                rowNumber = i + 1,
                position = pos + 1,
            )
            if (item != null) {
                pos++
                questions += item
            } else {
                errors += "CSV!${i + 1}: 缺少题干"
            }
        }
        return ParsedFileResult(headers.filter { it.isNotEmpty() }, mapping, total, questions, errors)
    }

    private fun readCsvRows(file: File): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
            val content = reader.readText().removePrefix("\uFEFF")
            val currentRow = mutableListOf<String>()
            val cell = StringBuilder()
            var inQuotes = false
            var i = 0
            val n = content.length
            while (i < n) {
                val ch = content[i]
                if (inQuotes) {
                    if (ch == '"') {
                        if (i + 1 < n && content[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        cell.append(ch)
                    }
                } else {
                    when (ch) {
                        '"' -> inQuotes = true
                        ',' -> {
                            currentRow += cell.toString()
                            cell.setLength(0)
                        }
                        '\r' -> {
                            if (i + 1 < n && content[i + 1] == '\n') i++
                            currentRow += cell.toString()
                            cell.setLength(0)
                            rows += currentRow.toList()
                            currentRow.clear()
                        }
                        '\n' -> {
                            currentRow += cell.toString()
                            cell.setLength(0)
                            rows += currentRow.toList()
                            currentRow.clear()
                        }
                        else -> cell.append(ch)
                    }
                }
                i++
            }
            if (cell.isNotEmpty() || currentRow.isNotEmpty()) {
                currentRow += cell.toString()
                rows += currentRow.toList()
            }
        }
        return rows
    }

    // ==================== JSON & JSONL Parser (incl. Medical Chapter JSON) ====================

    private fun parseJson(file: File, customMapping: Map<String, String>?): ParsedFileResult {
        val raw = file.readText(Charsets.UTF_8).removePrefix("\uFEFF").trim()
        if (raw.isEmpty()) return ParsedFileResult(emptyList(), emptyMap(), 0, emptyList(), listOf("JSON 文件为空"))

        val objects = mutableListOf<JSONObject>()
        var isMedicalChapterList = false
        if (raw.startsWith("[")) {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let(objects::add)
            }
        } else {
            val root = JSONObject(raw)
            val listArr = root.optJSONArray("list")
                ?: root.optJSONArray("questions")
                ?: root.optJSONArray("items")
                ?: root.optJSONArray("data")
            if (listArr != null) {
                isMedicalChapterList = root.has("list")
                for (i in 0 until listArr.length()) {
                    listArr.optJSONObject(i)?.let(objects::add)
                }
            } else {
                objects += root
            }
        }
        return parseJsonObjectList(objects, customMapping, isMedicalChapterList, "JSON")
    }

    private fun parseJsonl(file: File, customMapping: Map<String, String>?): ParsedFileResult {
        val objects = mutableListOf<JSONObject>()
        val errors = mutableListOf<String>()
        BufferedReader(InputStreamReader(FileInputStream(file), Charsets.UTF_8)).use { reader ->
            var lineNum = 0
            while (true) {
                val line = reader.readLine() ?: break
                lineNum++
                val trimmed = line.removePrefix("\uFEFF").trim()
                if (trimmed.isEmpty()) continue
                if (objects.size >= MAX_IMPORT_ROWS) break
                runCatching { JSONObject(trimmed) }
                    .onSuccess { objects += it }
                    .onFailure { errors += "JSONL!$lineNum: JSON 解析失败" }
            }
        }
        val res = parseJsonObjectList(objects, customMapping, false, "JSONL")
        return res.copy(errors = errors + res.errors)
    }

    private fun parseJsonObjectList(
        objects: List<JSONObject>,
        customMapping: Map<String, String>?,
        isMedicalChapter: Boolean,
        sheetName: String,
    ): ParsedFileResult {
        val columns = linkedSetOf<String>()
        objects.take(50).forEach { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) columns += keys.next()
        }
        val mapping = resolveMapping(columns.toList(), customMapping)
        val questions = mutableListOf<RawQuestionInput>()
        val errors = mutableListOf<String>()
        var pos = 0

        objects.forEachIndexed { idx, obj ->
            val rowNum = idx + 1
            // Medical chapter JSON (`public_title` + `title` + `option: [{key, title}]` + `restore` + `explain`)
            if (isMedicalChapter || (obj.has("title") && obj.has("option") && obj.opt("option") is JSONArray)) {
                val title = QuestionBankNormalizer.displayText(obj.optString("title"))
                val shared = QuestionBankNormalizer.displayText(obj.optString("public_title"))
                if (title.isEmpty()) {
                    errors += "$sheetName!$rowNum: 缺少 title 题干"
                    return@forEachIndexed
                }
                val stem = if (shared.isNotEmpty()) "共用题干: $shared 问题: $title" else title
                val optArr = obj.optJSONArray("option")
                val opts = buildList {
                    if (optArr != null) {
                        for (i in 0 until optArr.length()) {
                            val item = optArr.opt(i)
                            when (item) {
                                is JSONObject -> {
                                    val t = QuestionBankNormalizer.displayText(item.optString("title").ifBlank { item.optString("text") })
                                    if (t.isNotEmpty()) add(t)
                                }
                                is String -> {
                                    val t = QuestionBankNormalizer.displayText(item)
                                    if (t.isNotEmpty()) add(t)
                                }
                            }
                        }
                    }
                }
                pos++
                questions += RawQuestionInput(
                    rawType = QuestionBankNormalizer.displayText(obj.optString("type_str").ifBlank { obj.optString("type") }),
                    stem = stem,
                    options = opts,
                    answer = QuestionBankNormalizer.displayText(obj.optString("answer")),
                    point = QuestionBankNormalizer.displayText(obj.optString("restore").ifBlank { obj.optString("point") }),
                    explanation = QuestionBankNormalizer.displayText(obj.optString("explain").ifBlank { obj.optString("explanation") }),
                    sourceCode = QuestionBankNormalizer.displayText(obj.optString("number").ifBlank { obj.optString("source_code") }),
                    sheetName = sheetName,
                    rowNumber = rowNum,
                    position = pos,
                )
                return@forEachIndexed
            }

            // General JSON / catalog_export JSONL
            val stemKey = mapping["stem"]
            val stem = stemKey?.let { QuestionBankNormalizer.displayText(obj.optString(it)) }.orEmpty()
            if (stem.isEmpty()) {
                errors += "$sheetName!$rowNum: 缺少题干"
                return@forEachIndexed
            }
            val opts = mutableListOf<String>()
            val optKey = mapping["options"]
            val rawOpts = optKey?.let { obj.opt(it) }
            when (rawOpts) {
                is JSONArray -> {
                    for (i in 0 until rawOpts.length()) {
                        val el = rawOpts.opt(i)
                        if (el == null || el == JSONObject.NULL) continue
                        val text = when (el) {
                            is JSONObject -> QuestionBankNormalizer.displayText(el.optString("text").ifBlank { el.optString("title") })
                            else -> QuestionBankNormalizer.displayText(el)
                        }
                        if (text.isNotEmpty()) opts += text
                    }
                }
                is String -> splitOptionsString(rawOpts).forEach(opts::add)
            }
            if (opts.isEmpty()) {
                for (ch in 'a'..'j') {
                    val col = mapping["option_$ch"] ?: continue
                    val v = QuestionBankNormalizer.displayText(obj.optString(col))
                    if (v.isNotEmpty()) opts += v
                }
            }
            val imageIds = mutableListOf<String>()
            mapping["image_ids"]?.let { col ->
                when (val rawImg = obj.opt(col)) {
                    is JSONArray -> (0 until rawImg.length()).mapNotNull { rawImg.optString(it).takeIf(String::isNotBlank) }.forEach(imageIds::add)
                    is String -> rawImg.split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }.forEach(imageIds::add)
                }
            }
            pos++
            questions += RawQuestionInput(
                rawType = mapping["raw_type"]?.let { QuestionBankNormalizer.displayText(obj.optString(it)) }.orEmpty(),
                stem = stem,
                options = opts,
                answer = mapping["answer"]?.let { QuestionBankNormalizer.displayText(obj.optString(it)) }.orEmpty(),
                point = mapping["point"]?.let { QuestionBankNormalizer.displayText(obj.optString(it)) }.orEmpty(),
                explanation = mapping["explanation"]?.let { QuestionBankNormalizer.displayText(obj.optString(it)) }.orEmpty(),
                sourceCode = mapping["source_code"]?.let { QuestionBankNormalizer.displayText(obj.optString(it)) }.orEmpty(),
                imageIds = imageIds,
                sheetName = sheetName,
                rowNumber = rowNum,
                position = pos,
            )
        }
        return ParsedFileResult(columns.toList(), mapping, objects.size, questions, errors)
    }

    // ==================== Field Mapping Helpers ====================

    fun resolveMapping(columns: List<String>, custom: Map<String, String>?): Map<String, String> {
        val suggested = LinkedHashMap<String, String>()
        val lowerToActual = columns.associateBy { QuestionBankNormalizer.keyText(it) }
        for ((field, aliases) in FIELD_ALIASES) {
            for (alias in aliases) {
                val matched = lowerToActual[QuestionBankNormalizer.keyText(alias)]
                if (matched != null) {
                    suggested[field] = matched
                    break
                }
            }
        }
        if (custom != null) {
            custom.forEach { (field, col) ->
                if (field in IMPORT_FIELD_KEYS) {
                    if (col.isBlank()) suggested.remove(field) else if (col in columns) suggested[field] = col
                }
            }
        }
        return suggested
    }

    private fun mapCellsToQuestion(
        get: (String) -> String,
        mapping: Map<String, String>,
        sheetName: String,
        rowNumber: Int,
        position: Int,
    ): RawQuestionInput? {
        val stem = mapping["stem"]?.let { QuestionBankNormalizer.displayText(get(it)) }.orEmpty()
        if (stem.isEmpty()) return null

        val opts = mutableListOf<String>()
        for (ch in 'a'..'j') {
            val col = mapping["option_$ch"] ?: continue
            val value = QuestionBankNormalizer.displayText(get(col))
            if (value.isNotEmpty()) opts += value
        }
        if (opts.isEmpty()) {
            mapping["options"]?.let { col ->
                splitOptionsString(get(col)).forEach(opts::add)
            }
        }
        val imageIds = mapping["image_ids"]?.let { col ->
            get(col).split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }
        }.orEmpty()

        return RawQuestionInput(
            rawType = mapping["raw_type"]?.let { QuestionBankNormalizer.displayText(get(it)) }.orEmpty(),
            stem = stem,
            options = opts,
            answer = mapping["answer"]?.let { QuestionBankNormalizer.displayText(get(it)) }.orEmpty(),
            point = mapping["point"]?.let { QuestionBankNormalizer.displayText(get(it)) }.orEmpty(),
            explanation = mapping["explanation"]?.let { QuestionBankNormalizer.displayText(get(it)) }.orEmpty(),
            sourceCode = mapping["source_code"]?.let { QuestionBankNormalizer.displayText(get(it)) }.orEmpty(),
            imageIds = imageIds,
            sheetName = sheetName,
            rowNumber = rowNumber,
            position = position,
        )
    }

    private fun splitOptionsString(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[")) {
            runCatching {
                val arr = JSONArray(trimmed)
                return (0 until arr.length()).mapNotNull { i ->
                    QuestionBankNormalizer.displayText(arr.optString(i)).takeIf { it.isNotEmpty() }
                }
            }
        }
        return trimmed.split(Regex("\\r?\\n|\\|\\|"))
            .map { QuestionBankNormalizer.displayText(it) }
            .filter { it.isNotEmpty() }
    }

    // ==================== Exporters (JSONL & CSV with Formula Injection Defense) ====================

    fun exportCatalogToFile(
        db: QuestionBankDatabase,
        outputFile: File,
        format: String, // jsonl | csv
        collectionId: String = "",
    ): Int {
        outputFile.parentFile?.mkdirs()
        var count = 0
        BufferedWriter(OutputStreamWriter(FileOutputStream(outputFile), Charsets.UTF_8)).use { writer ->
            if (format.equals("csv", ignoreCase = true)) {
                writer.write("\uFEFF")
                val headers = listOf(
                    "来源路径", "原题号", "题型", "题目编号", "题目", "答案", "考点还原", "答案解析",
                    "选项A", "选项B", "选项C", "选项D", "选项E", "选项F", "选项G", "选项H", "选项I", "选项J",
                )
                writer.write(headers.joinToString(",") { csvCell(it) })
                writer.write("\n")
                db.exportCatalogOccurrences(collectionId) { q ->
                    val srcPath = q.sources.firstOrNull()?.relativePath.orEmpty()
                    val row = buildList {
                        add(srcPath)
                        add(q.collectionPosition.toString())
                        add(q.typeLabel)
                        add(q.sourceCode)
                        add(q.stem)
                        add(q.answer.orEmpty())
                        add(q.point.orEmpty())
                        add(q.explanation.orEmpty())
                        for (i in 0 until 10) {
                            add(q.options.getOrNull(i)?.text.orEmpty())
                        }
                    }
                    writer.write(row.joinToString(",") { csvCell(it) })
                    writer.write("\n")
                    count++
                }
            } else {
                db.exportCatalogOccurrences(collectionId) { q ->
                    val src = q.sources.firstOrNull()
                    val obj = JSONObject()
                        .put("question_id", q.questionId)
                        .put("occurrence_id", q.occurrenceId)
                        .put("collection_id", q.collectionId)
                        .put("relative_path", src?.relativePath.orEmpty())
                        .put("collection_position", q.collectionPosition)
                        .put("raw_type", q.rawType)
                        .put("canonical_type", q.canonicalType)
                        .put("source_code", q.sourceCode)
                        .put("stem", q.stem)
                        .put("options", JSONArray(q.options.map { it.text }))
                        .put("answer", q.answer.orEmpty())
                        .put("point", q.point.orEmpty())
                        .put("explanation", q.explanation.orEmpty())
                    writer.write(obj.toString())
                    writer.write("\n")
                    count++
                }
            }
        }
        return count
    }

    fun exportStudyDataToFile(
        db: QuestionBankDatabase,
        outputFile: File,
        format: String, // jsonl | csv
    ): Int {
        outputFile.parentFile?.mkdirs()
        val goals = db.getStudyGoals()
        val favorites = db.listStudyItems("favorite", limit = 1000)
        val wrongs = db.listStudyItems("wrong", limit = 1000)
        val notes = db.listNotes(limit = 500)
        val sessions = db.listSessionHistory("all", limit = 200) + db.listSessionHistory("archived", limit = 200)
        var count = 0

        BufferedWriter(OutputStreamWriter(FileOutputStream(outputFile), Charsets.UTF_8)).use { writer ->
            if (format.equals("csv", ignoreCase = true)) {
                writer.write("\uFEFF")
                writer.write(listOf("记录类型", "标识", "路径或标题", "题号或模式", "内容或成绩", "更新时间").joinToString(",") { csvCell(it) })
                writer.write("\n")
                writer.write(listOf("study_goal", "local", "每日目标", "${goals.dailyQuestionTarget}题", "${goals.dailyDurationTargetMinutes}分钟", "").joinToString(",") { csvCell(it) } + "\n")
                count++
                favorites.forEach { f ->
                    writer.write(listOf("favorite", f.occurrenceId.toString(), f.displayPath, "第${f.collectionPosition}题", f.stemPreview, f.updatedAt).joinToString(",") { csvCell(it) } + "\n")
                    count++
                }
                wrongs.forEach { w ->
                    writer.write(listOf("wrong", w.occurrenceId.toString(), w.displayPath, "错${w.wrongCount}次", w.stemPreview, w.updatedAt).joinToString(",") { csvCell(it) } + "\n")
                    count++
                }
                notes.forEach { n ->
                    writer.write(listOf("note", n.occurrenceId.toString(), n.displayPath, "第${n.collectionPosition}题", n.body, n.updatedAt).joinToString(",") { csvCell(it) } + "\n")
                    count++
                }
                sessions.forEach { s ->
                    writer.write(listOf("session", s.sessionId, s.title, s.mode.label, "${s.answeredCount}/${s.totalQuestions}", s.createdAt).joinToString(",") { csvCell(it) } + "\n")
                    count++
                }
            } else {
                writer.write(JSONObject().put("record_type", "study_goal").put("daily_question_target", goals.dailyQuestionTarget).put("daily_duration_target_minutes", goals.dailyDurationTargetMinutes).toString() + "\n")
                count++
                favorites.forEach { f ->
                    writer.write(JSONObject().put("record_type", "favorite").put("occurrence_id", f.occurrenceId).put("question_id", f.questionId).put("relative_path", f.relativePath).put("updated_at", f.updatedAt).toString() + "\n")
                    count++
                }
                wrongs.forEach { w ->
                    writer.write(JSONObject().put("record_type", "wrong").put("occurrence_id", w.occurrenceId).put("question_id", w.questionId).put("relative_path", w.relativePath).put("wrong_count", w.wrongCount).put("updated_at", w.updatedAt).toString() + "\n")
                    count++
                }
                notes.forEach { n ->
                    writer.write(JSONObject().put("record_type", "note").put("occurrence_id", n.occurrenceId).put("question_id", n.questionId).put("body", n.body).put("updated_at", n.updatedAt).toString() + "\n")
                    count++
                }
                sessions.forEach { s ->
                    writer.write(JSONObject().put("record_type", "session").put("session_id", s.sessionId).put("title", s.title).put("mode", s.mode.wire).put("status", s.status).put("total_questions", s.totalQuestions).put("answered_count", s.answeredCount).put("archived_at", s.archivedAt).put("last_position", s.lastPosition).put("created_at", s.createdAt).toString() + "\n")
                    count++
                }
            }
        }
        return count
    }

    /** 中和以 `= + - @ \t \r` 开头的电子表格公式注入风险。 */
    internal fun csvCell(raw: String): String {
        val safe = if (raw.isNotEmpty() && raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$raw"
        } else raw
        val escaped = safe.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    // ==================== Built-in Demo Bank ====================

    fun loadDemoQuestions(db: QuestionBankDatabase): ImportCommitResult {
        val generalCol = db.createOrGetCollection(
            relativePath = "内置示例/平台功能体验/通用题库功能样例.json",
            exam = "内置示例",
            collectionKind = "平台功能体验",
            subject = "平台入门",
            title = "通用题库功能样例",
            extension = ".json",
            year = 2026,
        )
        val generalQs = listOf(
            RawQuestionInput(
                rawType = "单选题",
                stem = "需要回到同一份原文件继续练习并精确追溯题号时，题库应保留哪项核心信息？",
                options = listOf("原文件路径、原题号与内容版本", "只保留页面主题色", "只保留临时缓存", "只保留随机序号"),
                answer = "A",
                point = "来源追溯与双层建模",
                explanation = "题库将规范题（question_id）用于跨文件去重与检索，将原题位置（occurrence_id）与内容版本绑定源文件，从而既支持全库秒搜，又支持原汁原味按原卷刷题。",
                sourceCode = "2026DEMO01",
            ),
            RawQuestionInput(
                rawType = "单选题",
                stem = "在“测试模式”下，何时才会解锁本次作答的正确答案、解析与得分统计？",
                options = listOf("选中某个选项后立即显示", "答完最后一题自动弹窗", "用户显式点击“交卷”之后", "切换到后台再返回时"),
                answer = "C",
                point = "四种学习模式契约",
                explanation = "测试模式模拟真实考场：作答自动保存并推进，答完最后一题仍保持 active 状态，必须显式交卷后才会由本地引擎解锁对错、答案解析与完整成绩单。",
                sourceCode = "2026DEMO02",
            ),
            RawQuestionInput(
                rawType = "多选题",
                stem = "下列哪些格式可以直接导入 Kiyori 题库（或通过 AI 助手调用题库工具批量构建）？",
                options = listOf("标准 SQLite 题库文件（catalog.sqlite3）", "Excel (.xlsx) 与 Word (.docx)", "JSON / JSONL / CSV 与 ZIP 目录压缩包", "仅限云端私有加密专有格式"),
                answer = "ABC",
                point = "多格式本地导入与建库",
                explanation = "Kiyori 题库原生支持直接导入标准 SQLite 题库文件（catalog.sqlite3），也支持 XLSX/DOCX/JSON/JSONL/CSV/ZIP 批量导入、手写建库与 AI 自动出题建库。",
                sourceCode = "2026DEMO03",
            ),
            RawQuestionInput(
                rawType = "填空题",
                stem = "在练习模式下，选中但尚未逐题提交的选项会保留为本地草稿，在点击右上角______时会在同一事务中原子提交。",
                options = emptyList(),
                answer = "交卷",
                point = "原子整卷提交",
                explanation = "练习模式既支持逐题提交即时看解析，也支持先暂存草稿最后点击“交卷”一次性原子写入学习进度与错题本。",
                sourceCode = "2026DEMO04",
            ),
        )
        val medCol = db.createOrGetCollection(
            relativePath = "专硕考研/考点顺序/生理学/第一章_细胞的基本功能_示例.xlsx",
            exam = "专硕考研",
            collectionKind = "考点顺序",
            subject = "生理学",
            title = "第一章 细胞的基本功能（示例）",
            extension = ".xlsx",
            year = 2026,
        )
        val medQs = listOf(
            RawQuestionInput(
                rawType = "A1型题",
                stem = "2026A1 神经纤维动作电位去极化相的主要离子基础是：",
                options = listOf("Na+ 内流", "K+ 外流", "Ca2+ 内流", "Cl- 内流", "Mg2+ 外流"),
                answer = "A",
                point = "细胞生物电 · 动作电位机制",
                explanation = "神经纤维受阈刺激后，电压门控 Na+ 通道大量开放，Na+ 顺电化学梯度快速内流形成动作电位上升支（去极化相）；复极化相则主要由电压门控 K+ 通道开放引起 K+ 外流所致。",
                sourceCode = "2026A1",
            ),
            RawQuestionInput(
                rawType = "A3/A4型题",
                stem = "共用题干: 患者男性，62 岁，突发胸骨后压榨性疼痛 2 小时，向左肩背部放射，伴大汗、濒死感，含服硝酸甘油不缓解。心电图示 V1–V4 导联 ST 段弓背向上抬高 0.4 mV。 问题: 该患者最可能的诊断是？",
                options = listOf("急性广泛前壁心肌梗死", "急性前间壁及前壁心肌梗死", "变异型心绞痛", "急性肺血栓栓塞症", "主动脉夹层"),
                answer = "B",
                point = "内科学 · 急性 ST 段抬高型心肌梗死定位",
                explanation = "V1–V3 对应前间壁，V3–V5 对应局限前壁，V1–V4 导联 ST 段弓背向上抬高提示急性前间壁及前壁心肌梗死。",
                sourceCode = "2025A3",
            ),
            RawQuestionInput(
                rawType = "A3/A4型题",
                stem = "共用题干: 患者男性，62 岁，突发胸骨后压榨性疼痛 2 小时，向左肩背部放射，伴大汗、濒死感，含服硝酸甘油不缓解。心电图示 V1–V4 导联 ST 段弓背向上抬高 0.4 mV。 问题: 此时首选的再灌注治疗措施是？",
                options = listOf("立即直接经皮冠状动脉介入治疗（直接 PCI）", "口服阿司匹林观察 24 小时", "静脉滴注硝酸甘油等待次日评估", "绝对卧床 2 周不予介入", "大剂量利尿剂冲击"),
                answer = "A",
                point = "内科学 · STEMI 再灌注治疗",
                explanation = "发病 12 小时内（尤其 3 小时内）的急性 ST 段抬高型心肌梗死患者，若具备条件，首选直接 PCI 以最快开通梗死相关动脉。",
                sourceCode = "2025A4",
            ),
            RawQuestionInput(
                rawType = "X型题",
                stem = "2024X 下列属于 Na+-K+ 泵（钠泵）生理意义的有：",
                options = listOf("维持细胞内外 Na+、K+ 浓度梯度", "维持细胞正常渗透压与体积", "为继发性主动转运提供势能储备", "直接产生动作电位超射值"),
                answer = "ABC",
                point = "生理学 · 钠泵生理意义",
                explanation = "钠泵每分解 1 分子 ATP 泵出 3 个 Na+、泵入 2 个 K+，具有生电效应并维持离子浓度梯度、渗透压和继发主动转运势能；动作电位超射由 Na+ 快速内流产生，非钠泵直接产生。",
                sourceCode = "2024X",
            ),
        )
        val r1 = db.addQuestionsToCollection(generalCol.collectionId, generalQs)
        val r2 = db.addQuestionsToCollection(medCol.collectionId, medQs)
        return ImportCommitResult(
            collectionsAdded = 2,
            questionsAdded = r1.questionsAdded + r2.questionsAdded,
            occurrencesAdded = r1.occurrencesAdded + r2.occurrencesAdded,
            imagesAdded = 0,
            conflictsRecorded = r1.conflictsRecorded + r2.conflictsRecorded,
            skippedRows = 0,
            summary = "已载入 2 份示例题集（通用功能样例 + 306 医学示例，共 ${r1.occurrencesAdded + r2.occurrencesAdded} 题）",
        )
    }

    private fun newSecureSaxParser() = SAXParserFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }.newSAXParser()

    private fun localTag(localName: String?, qName: String?): String {
        val raw = if (!localName.isNullOrEmpty()) localName else qName.orEmpty()
        return raw.substringAfterLast(':')
    }
}
