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
