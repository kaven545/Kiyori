package com.kiyori.feature.camera

import org.junit.Assert.*
import org.junit.Test

class PhotoQuestionPresentationTest {
    @Test fun `numbered blanks retain multiline equations and their original order`() {
        val parts = parsePhotoBlanks("第1空：2 m\n第2空：\\[\nx^2+1\n\\]\n第3空：3")
        assertEquals(listOf("1", "2", "3"), parts.map { it.number })
        assertEquals("2 m", parts[0].text)
        assertEquals("\\[\nx^2+1\n\\]", parts[1].text)
        assertEquals(listOf("1", "2"), parsePhotoBlanks("1. 甲\n2. 乙").map { it.number })
    }
    @Test fun `plain answer line breaks do not invent additional blanks`() {
        assertTrue(parsePhotoBlanks("答案为 2\n单位为 m").isEmpty())
        assertTrue(parsePhotoBlanks("说明：\n第1空：2").isEmpty())
    }
    @Test fun `persisted partial or unknown answer is never presented as confirmed completion`() {
        assertNull(photoTerminalNotice("COMPLETED"))
        assertTrue(photoTerminalNotice("FAILED")!!.contains("未完成"))
        assertTrue(photoTerminalNotice("CANCELLED")!!.contains("已停止"))
        assertNotNull(photoTerminalNotice(null))
        assertNotNull(photoTerminalNotice("IN_PROGRESS"))
    }
    @Test fun `structured answer preserves equations and separates copyable conclusion from analysis`() {
        val text = "## 题型\n解答题\n## 题目\n求解\n## 答案\n\\(x = 2\\) 或 \\(x = 3\\)\n## 解析\n1. 分解\n\n\\[x^2-5x+6=(x-2)(x-3)\\]\n## 要点\n检查符号"
        val parsed = requireNotNull(parsePhotoAnswer(text))
        assertEquals("\\(x = 2\\) 或 \\(x = 3\\)", parsed.answer)
        assertTrue(parsed.analysis.contains("\n\n\\["))
        assertEquals("检查符号", parsed.takeaway)
        assertFalse(parsed.answer.contains("分解"))
    }
    @Test fun `unstructured reply is never guessed into a copyable answer`() {
        assertNull(parsePhotoAnswer("看不清题目，请重拍。"))
        assertNull(parsePhotoAnswer("这是解析中提到的答案：B"))
        assertNull(parsePhotoAnswer("## 题目\n看不清\n## 答案\n\n## 解析\n请补充清晰图片"))
    }
    @Test fun `CRLF heading variation and numbered blanks remain intact`() {
        val answer = parsePhotoAnswer("### 题型：\r\n填空题\r\n### 答案\r\n第1空：2\r\n第2空：3\r\n### 解析\r\n逐空计算")!!
        assertEquals("填空题", answer.kind)
        assertEquals("第1空：2\r\n第2空：3", answer.answer)
    }
    @Test fun `definitions retain their conditions in the answer`() {
        val answer = parsePhotoAnswer("## 题型\n名词解释\n## 答案\n一元二次方程：ax²+bx+c=0，a≠0。\n## 解析\n系数条件保证二次项存在。")!!
        assertTrue(answer.answer.contains("a≠0"))
    }
    @Test fun `multiline options are preserved without dropping continuation text`() {
        val options = parsePhotoOptions("A. 第一项\n包含第二行及公式 x²\nB．第二项\nC、第三项")
        assertEquals(listOf("A", "B", "C"), options.map { it.label })
        assertEquals("第一项\n包含第二行及公式 x²", options.first().text)
    }
    @Test fun `unrecognized or duplicate option layout requests original rendering`() {
        assertTrue(parsePhotoOptions("选项不清晰\nA. 某项").isEmpty())
        assertTrue(parsePhotoOptions("A. 一\nA. 二").isEmpty())
        assertTrue(parsePhotoOptions("A.\nB. 第二项").isEmpty())
    }
    @Test fun `selected options come only from explicit answer prefix`() {
        assertEquals(setOf("B"), photoSelectedOptions("B．正确选项"))
        assertEquals(setOf("A", "C"), photoSelectedOptions("A、C（多选）"))
        assertEquals(setOf("A", "B"), photoSelectedOptions("AB 正确"))
        assertTrue(photoSelectedOptions("分析 A 与 B 后，可以选择 C").isEmpty())
    }
    @Test fun `all specialized prompts require uncertain input to be acknowledged`() {
        QuestionKind.entries.forEach { kind ->
            val prompt = photoQuestionPrompt(kind, "保留单位")
            assertTrue(prompt.contains(kind.label))
            assertTrue(prompt.contains("禁止编造"))
            assertTrue(prompt.contains("## 答案"))
            assertTrue(prompt.contains("## 解析"))
            assertTrue(prompt.contains("用户补充：保留单位"))
        }
    }
    @Test fun `current prompt asks for per option verdicts knowledge and pitfalls`() {
        val prompt = photoQuestionPrompt(QuestionKind.CHOICE, "")
        listOf("## 逐项解析", "## 知识点", "## 易错点", "## 记忆技巧", "- A：正确。理由").forEach { assertTrue(it, prompt.contains(it)) }
        // 结果抽屉按这个前缀识别拍题请求并只显示补充要求，前缀不能随提示词改写。
        assertTrue(prompt.startsWith("请仔细阅读这张图片，只解答框选的题目"))
    }
    @Test fun `new sectioned answer exposes verdicts knowledge pitfalls and memory`() {
        val text = "## 题型\n单选题\n## 题目\n错误的是\n## 选项\nA. 甲\nB. 乙\n## 答案\nB．乙\n" +
            "## 逐项解析\n- A：正确。符合定义\n- **B**：**错误**。偷换概念\n续行说明\n## 解析\n思路\n## 知识点\n- 定义\n## 易错点\n- 混淆\n## 记忆技巧\n口诀"
        val parsed = requireNotNull(parsePhotoAnswer(text))
        assertEquals("思路", parsed.analysis)
        assertEquals("- 定义", parsed.knowledge)
        assertEquals("- 混淆", parsed.pitfalls)
        assertEquals("口诀", parsed.memory)
        assertEquals("", parsed.takeaway)
        val verdicts = parsePhotoOptionVerdicts(parsed.optionAnalysis)
        assertEquals(listOf("A", "B"), verdicts.map { it.label })
        assertEquals(listOf(true, false), verdicts.map { it.correct })
        assertEquals("符合定义", verdicts[0].reason)
        assertEquals("偷换概念\n续行说明", verdicts[1].reason)
    }
    @Test fun `legacy saved answers keep rendering through takeaway`() {
        val parsed = requireNotNull(parsePhotoAnswer("## 题型\n选择题\n## 答案\nC\n## 解析\n旧解析\n## 要点\n旧要点"))
        assertEquals("旧要点", parsed.takeaway)
        assertEquals("", parsed.optionAnalysis)
        assertEquals("", parsed.knowledge)
    }
    @Test fun `option verdicts fall back to original text when layout is not explicit`() {
        assertTrue(parsePhotoOptionVerdicts("先看题干\n- A：正确。").isEmpty())
        assertTrue(parsePhotoOptionVerdicts("- A：正确。一\n- A：错误。二").isEmpty())
        val unknown = parsePhotoOptionVerdicts("A. 需要结合图示判断")
        assertNull(unknown.single().correct)
        assertEquals("需要结合图示判断", unknown.single().reason)
    }
    @Test fun `bold or prefixed answers still mark selected options`() {
        assertEquals(setOf("C"), photoSelectedOptions("**C**. 压电材料"))
        assertEquals(setOf("B"), photoSelectedOptions("正确答案：B"))
    }
    @Test fun `display ratio swaps for quarter turns`() {
        assertEquals(4f / 3f, photoDisplayAspectRatio(4000, 3000, 0), 1e-4f)
        assertEquals(3f / 4f, photoDisplayAspectRatio(4000, 3000, 90), 1e-4f)
        assertEquals(4f / 3f, photoDisplayAspectRatio(4000, 3000, 180), 1e-4f)
        assertEquals(3f / 4f, photoDisplayAspectRatio(4000, 3000, -90), 1e-4f)
    }
    @Test fun `initial crop maps display fractions back to unrotated image coordinates`() {
        val display = floatArrayOf(.1f, .4f, .9f, .7f)
        assertArrayEquals(intArrayOf(100, 400, 900, 700), photoCropRectForDisplay(1000, 1000, 0, display))
        // 顺时针 90°：显示的上下对应原图左右，显示的左右对应原图下上。
        assertArrayEquals(intArrayOf(400, 100, 700, 900), photoCropRectForDisplay(1000, 1000, 90, display))
        assertArrayEquals(intArrayOf(100, 300, 900, 600), photoCropRectForDisplay(1000, 1000, 180, display))
        assertArrayEquals(intArrayOf(300, 100, 600, 900), photoCropRectForDisplay(1000, 1000, 270, display))
    }
    @Test fun `photo question keeps user question separate and requires uncertainty disclosure`() {
        val prompt = photoAskPrompt("  图里的原理是什么？  ")
        assertTrue(prompt.endsWith("\n\n图里的原理是什么？"))
        assertTrue(prompt.contains("不要编造"))
    }

    private val authority = "com.example.fileprovider"
    private fun cacheDir(): java.io.File = java.nio.file.Files.createTempDirectory("photo_cache").toFile().apply { deleteOnExit() }

    @Test fun `owned cache file accepts workbench file uri inside cache directory`() {
        val cache = cacheDir()
        val file = java.io.File(cache, "photo_capture_1.jpg")
        assertEquals(file.canonicalFile, ownedPhotoCacheFile(cache, authority, "file", null, file.path, emptyList()))
    }
    @Test fun `owned cache file rejects other cache files and foreign schemes`() {
        val cache = cacheDir()
        val other = java.io.File(cache, "update.apk")
        assertNull(ownedPhotoCacheFile(cache, authority, "file", null, other.path, emptyList()))
        assertNull(ownedPhotoCacheFile(cache, authority, "https", "example.com", "/photo_crop_1.jpg", listOf("photo_crop_1.jpg")))
        assertNull(ownedPhotoCacheFile(cache, authority, null, null, null, emptyList()))
    }
    @Test fun `owned cache file maps own file provider cache path`() {
        val cache = cacheDir()
        val mapped = ownedPhotoCacheFile(cache, authority, "content", authority, "/apks/photo_crop_2.jpg", listOf("apks", "photo_crop_2.jpg"))
        assertEquals(java.io.File(cache, "photo_crop_2.jpg").canonicalFile, mapped)
        assertNull(ownedPhotoCacheFile(cache, authority, "content", authority, "/files/photo_crop_2.jpg", listOf("files", "photo_crop_2.jpg")))
    }
    @Test fun `owned cache file never deletes gallery or other provider content`() {
        val cache = cacheDir()
        assertNull(ownedPhotoCacheFile(cache, authority, "content", "media", "/apks/photo_crop_3.jpg", listOf("apks", "photo_crop_3.jpg")))
        assertNull(ownedPhotoCacheFile(cache, authority, "content", "com.other.fileprovider", "/apks/photo_input_3.img", listOf("apks", "photo_input_3.img")))
    }
    @Test fun `owned cache file rejects traversal outside cache directory`() {
        val cache = cacheDir()
        val escaped = java.io.File(cache, "../photo_crop_4.jpg")
        assertNull(ownedPhotoCacheFile(cache, authority, "file", null, escaped.path, emptyList()))
        assertNull(ownedPhotoCacheFile(cache, authority, "content", authority, "/apks/../photo_crop_4.jpg", listOf("apks", "..", "photo_crop_4.jpg")))
        assertNull(ownedPhotoCacheFile(cache, authority, "content", authority, "/apks/x", listOf("apks", "../photo_crop_4.jpg")))
        val nested = java.io.File(java.io.File(cache, "sub"), "photo_crop_5.jpg")
        assertNull(ownedPhotoCacheFile(cache, authority, "file", null, nested.path, emptyList()))
    }
    @Test fun `only question and ask ai modes are wired and tab order follows reference camera`() {
        assertEquals(setOf(PhotoTool.QUESTION, PhotoTool.ASK_AI), PhotoTool.entries.filter { it.supported }.toSet())
        assertEquals(listOf("翻译", "批改", "拍题", "拍照问AI", "扫描文件", "扫描试卷", "转Office", "提取文字", "证件照", "图片处理", "扫码计数"), PhotoTool.entries.map { it.label })
    }
    @Test fun `every mode spec keeps defaults inside its own options`() {
        PhotoTool.entries.forEach { tool ->
            val spec = tool.spec
            if (spec.segments.isNotEmpty()) assertTrue(tool.name, spec.segmentDefault in spec.segments.indices)
            if (spec.chips.isNotEmpty()) assertTrue(tool.name, spec.chipDefault in spec.chips.indices)
            assertTrue(tool.name, spec.left.size in 1..2 && spec.right.size in 1..2)
        }
        assertEquals("拍单题", PhotoTool.QUESTION.spec.segments[PhotoTool.QUESTION.spec.segmentDefault])
        assertEquals("极速拍题", PhotoTool.QUESTION.spec.chips[PhotoTool.QUESTION.spec.chipDefault].label)
    }
}
