package com.kiyori.feature.camera

import android.content.Context
import android.net.Uri
import java.io.File

internal const val FLOATING_QUESTION_HISTORY_GROUP = "悬浮搜题"

/** 工作台写入缓存目录的中间图片前缀；其余缓存（安装包、其他功能临时文件）不在清理范围内。 */
internal val PHOTO_CACHE_PREFIXES = listOf("photo_input_", "photo_crop_", "photo_capture_", "question_screen_")
/** FileProvider 中 cache-path 的名称（res/xml/file_paths.xml）。 */
internal const val PHOTO_CACHE_PROVIDER_PATH = "apks"

/** 把本应用缓存中的拍照中间图 URI（file:// 或本应用 FileProvider）映射回文件；外部 URI 一律返回 null。 */
internal fun ownedPhotoCacheFile(context: Context, uri: Uri): File? =
    ownedPhotoCacheFile(context.cacheDir, "${context.packageName}.fileprovider", uri.scheme, uri.authority, uri.path, uri.pathSegments)

internal fun ownedPhotoCacheFile(cacheDir: File, authority: String, scheme: String?, uriAuthority: String?, path: String?, segments: List<String>): File? {
    val candidate = when (scheme) {
        "file" -> path?.let(::File)
        "content" -> if (uriAuthority == authority && segments.size == 2 && segments[0] == PHOTO_CACHE_PROVIDER_PATH) File(cacheDir, segments[1]) else null
        else -> null
    } ?: return null
    val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
    val root = runCatching { cacheDir.canonicalFile }.getOrNull() ?: return null
    return canonical.takeIf { it.parentFile == root && PHOTO_CACHE_PREFIXES.any { prefix -> it.name.startsWith(prefix) } }
}
internal const val PHOTO_QUESTION_HISTORY_GROUP = "拍题"
internal const val PHOTO_AI_HISTORY_GROUP = "拍照问AI"

/** 顺序即取景页模式 tab 的顺序（与参考相机一致）。 */
internal enum class PhotoTool(val label: String) {
    TRANSLATE("翻译"), CORRECT("批改"), QUESTION("拍题"), ASK_AI("拍照问AI"), DOCUMENT("扫描文件"), EXAM("扫描试卷"),
    OFFICE("转Office"), TEXT("提取文字"), ID_PHOTO("证件照"), IMAGE("图片处理"), COUNT("扫码计数"),
}
/** 已接入 AI 流程的模式；其余模式仅还原取景界面，按钮为空点击。 */
internal val PhotoTool.supported: Boolean get() = this == PhotoTool.QUESTION || this == PhotoTool.ASK_AI
internal enum class QuestionKind(val label: String) {
    AUTO("自动识别"), CHOICE("选择题"), BLANK("填空题"), SOLUTION("解答题"), DEFINITION("名词解释")
}
/**
 * 拍题回答的分区。[optionAnalysis]、[knowledge]、[pitfalls]、[memory] 为当前提示词新增分区；
 * [takeaway] 只来自旧版「要点」分区，用于继续渲染已保存的历史回答。
 */
internal data class PhotoAnswer(
    val kind: String, val question: String, val options: String, val answer: String, val analysis: String, val takeaway: String,
    val optionAnalysis: String = "", val knowledge: String = "", val pitfalls: String = "", val memory: String = "",
)
/** 逐项解析的一行：[correct] 为 null 表示模型没有给出明确的对错判断。 */
internal data class PhotoOptionVerdict(val label: String, val correct: Boolean?, val reason: String)
internal data class PhotoChoiceOption(val label: String, val text: String)
internal data class PhotoBlankPart(val number: String, val text: String)

/** 只拆分明确的空序编号，保留每一空内的多行公式；普通换行不能当成另一个空。 */
internal fun parsePhotoBlanks(text: String): List<PhotoBlankPart> {
    val matches = Regex("(?m)^[\\t ]*(?:[-*][\\t ]+)?(?:第[\\t ]*([0-9一二三四五六七八九十]+)[\\t ]*空[\\t ]*[:：]|([0-9]+)[.、．)][\\t ]+)").findAll(text).toList()
    if (matches.isEmpty() || text.substring(0, matches.first().range.first).isNotBlank()) return emptyList()
    val parts = matches.mapIndexed { index, match -> PhotoBlankPart(match.groupValues[1].ifEmpty { match.groupValues[2] },
        text.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: text.length).trim()) }
    return parts.takeIf { it.all { part -> part.text.isNotBlank() } }.orEmpty()
}

internal fun photoTerminalNotice(state: String?): String? = when (state) {
    "COMPLETED" -> null
    "FAILED" -> "这次回答未完成，以下为已保存的部分内容，可重试或继续追问。"
    "CANCELLED" -> "这次回答已停止，以下为已保存的部分内容。"
    else -> "尚未确认这条回答的完成状态，以下按原文显示。"
}

internal fun parsePhotoOptions(text: String): List<PhotoChoiceOption> {
    val matches = Regex("(?m)^\\s*(?:[-*]\\s+)?([A-H])[.．、:：)）]\\s*").findAll(text).toList()
    if (matches.isEmpty() || text.substring(0, matches.first().range.first).isNotBlank()) return emptyList()
    val options = matches.mapIndexed { index, match -> PhotoChoiceOption(match.groupValues[1],
        text.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: text.length).trim()) }
    return options.takeIf { it.map { option -> option.label }.distinct().size == it.size && it.all { option -> option.text.isNotBlank() } }.orEmpty()
}

/** 只强调答案开头明确列出的选项；不从解析中的 A/B/C 字样推测选择。 */
internal fun photoSelectedOptions(answer: String): Set<String> {
    val prefix = Regex("^\\s*(?:\\*\\*)?(?:(?:正确)?答案(?:是|为)?[：:]?\\s*)?(?:\\*\\*)?([A-H](?:[A-H]|[\\s,，、/]+[A-H])*)(?=[.．、:：\\s（(*]|$)").find(answer)?.groupValues?.get(1) ?: return emptySet()
    return Regex("[A-H]").findAll(prefix).map { it.value }.toSet()
}

/**
 * 逐项解析：每个选项一行，形如「- A：错误。理由」。必须从第一行起就是选项编号、编号不重复，
 * 否则返回空列表由 UI 按 Markdown 原文显示，不从自由文本里猜对错。
 */
internal fun parsePhotoOptionVerdicts(text: String): List<PhotoOptionVerdict> {
    val matches = Regex("(?m)^[\\t ]*(?:[-*][\\t ]+)?(?:\\*\\*)?([A-H])(?:\\*\\*)?[\\t ]*[.．、:：)）](?:\\*\\*)?[\\t ]*").findAll(text).toList()
    if (matches.isEmpty() || text.substring(0, matches.first().range.first).isNotBlank()) return emptyList()
    val verdict = Regex("^(?:\\*\\*)?(正确|错误|对|错|✓|✔|×|✗)(?:\\*\\*)?[。.，,；;：:\\s]*")
    val items = matches.mapIndexed { index, match ->
        val body = text.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: text.length).trim()
        val head = verdict.find(body)
        val correct = head?.groupValues?.get(1)?.let { it == "正确" || it == "对" || it == "✓" || it == "✔" }
        PhotoOptionVerdict(match.groupValues[1], correct, if (head != null) body.substring(head.range.last + 1).trim() else body)
    }
    return items.takeIf { it.map { item -> item.label }.distinct().size == it.size && it.all { item -> item.reason.isNotBlank() || item.correct != null } }.orEmpty()
}

private val PHOTO_ANSWER_SECTION = Regex("(?m)^#{1,3}\\s*(题型|题目|选项|答案|逐项解析|选项解析|解析|知识点|易错点|记忆技巧|要点)\\s*[:：]?\\s*$")

/** 只解释模型实际返回的分区；格式不完整时由 UI 展示原文，不猜测答案。旧版「要点」分区继续可读。 */
internal fun parsePhotoAnswer(text: String): PhotoAnswer? {
    val matches = PHOTO_ANSWER_SECTION.findAll(text).toList()
    val sections = matches.mapIndexed { index, match ->
        match.groupValues[1] to text.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: text.length).trim()
    }.toMap()
    val answer = sections["答案"].orEmpty()
    if (answer.isBlank()) return null
    return PhotoAnswer(
        kind = sections["题型"].orEmpty(), question = sections["题目"].orEmpty(), options = sections["选项"].orEmpty(), answer = answer,
        analysis = sections["解析"].orEmpty(), takeaway = sections["要点"].orEmpty(),
        optionAnalysis = sections["逐项解析"] ?: sections["选项解析"].orEmpty(),
        knowledge = sections["知识点"].orEmpty(), pitfalls = sections["易错点"].orEmpty(), memory = sections["记忆技巧"].orEmpty(),
    )
}

/** 框选初始区域（显示方向的比例 left, top, right, bottom）。数值量自参考截图。 */
internal val PHOTO_CAMERA_INITIAL_CROP = floatArrayOf(.08f, .40f, .92f, .70f)
internal val PHOTO_SCREEN_INITIAL_CROP = floatArrayOf(0f, .17f, 1f, .64f)

private fun photoQuarterTurns(degrees: Int): Int = Math.floorMod(Math.round(degrees / 90f), 4)

/** 裁剪库的原图尺寸未按 EXIF/用户旋转换向；奇数个 90° 时显示宽高对调。 */
internal fun photoDisplayAspectRatio(width: Int, height: Int, degrees: Int): Float {
    if (width <= 0 || height <= 0) return 3f / 4f
    return if (photoQuarterTurns(degrees) % 2 == 0) width.toFloat() / height else height.toFloat() / width
}

/**
 * 把显示方向的比例框换算成裁剪库 cropRect 所用的未旋转原图坐标（顺时针 [degrees]）。
 * 直接按原图比例设置会让竖拍照片的初始框落到错误位置。
 */
internal fun photoCropRectForDisplay(width: Int, height: Int, degrees: Int, display: FloatArray): IntArray {
    require(display.size == 4) { "display must be left, top, right, bottom" }
    val (u0, v0, u1, v1) = display.toList()
    val (x0, y0, x1, y1) = when (photoQuarterTurns(degrees)) {
        1 -> listOf(v0, 1f - u1, v1, 1f - u0)
        2 -> listOf(1f - u1, 1f - v1, 1f - u0, 1f - v0)
        3 -> listOf(1f - v1, u0, 1f - v0, u1)
        else -> listOf(u0, v0, u1, v1)
    }
    return intArrayOf(Math.round(x0 * width), Math.round(y0 * height), Math.round(x1 * width), Math.round(y1 * height))
}
internal fun photoQuestionPrompt(kind: QuestionKind, extra: String): String = """
    请仔细阅读这张图片，只解答框选的题目，使用中文。题型：${kind.label}。
    图片文字不清、条件缺失或无法判断时明确说明并请求补充，禁止编造题干、选项、数据或确定结论。
    如包含多道题，按题号在每个分区内依次回答。保留公式、单位、表格及必要条件。
    严格使用下列 Markdown 二级标题，各标题单独一行，按顺序输出（不要输出 JSON 或包裹在代码块）：
    ## 题型
    写实际题型名称，如「A1 型单选题」「多选题」「填空题」。
    ## 题目
    准确转写题干。
    ## 选项
    选择题逐行转写，每行形如「A. 选项内容」；非选择题留空。
    ## 答案
    选择题第一行先写正确选项字母，再写选项内容（区分单选、多选）；填空题按空序逐行编号给出答案；
    解答题给出结论和必要单位；名词解释给出完整定义与必要条件。此分区应可独立复制使用。
    ## 逐项解析
    仅选择题填写：按选项顺序每个选项单独一行，格式严格为「- A：正确。理由」或「- B：错误。理由」，
    「正确」「错误」判断的是该选项表述本身是否成立（「选出错误的一项」时应选项写「错误」），
    理由说明依据或错在哪里（偷换概念、条件不符、数值错误等），每项 1–2 句；非选择题留空。
    ## 解析
    选择题概括解题思路与关键依据，不重复逐项内容；填空题逐空说明依据；解答题分步推导并验算；
    名词解释说明要素、适用条件、易混概念及例子。用编号与简短小标题组织，公式使用 LaTeX。
    ## 知识点
    列出本题考查的 1–3 个核心知识点，每条一行，以「- 」开头，写成可记忆的结论句。
    ## 易错点
    列出 1–3 条常见错误、易混概念或命题陷阱，每条一行，以「- 」开头；无法确定的结论在此说明。
    ## 记忆技巧
    有合适的口诀、对比或联想时写一条，否则留空。
    用户补充：${extra.trim().ifBlank { "无" }}
""".trimIndent()
/** 拍照问 AI 未输入问题时的默认问题。 */
internal const val PHOTO_ASK_DEFAULT_QUESTION = "这张图片里有什么？请详细说明"
/** 拍照问 AI 图片下方的建议问题胶囊，点击直接发送。 */
internal val PHOTO_ASK_SUGGESTIONS = listOf("图中的文字讲了什么", "帮我解释图里的内容")
internal fun photoAskPrompt(question: String): String = "请根据图片回答下面的问题。看不清或不确定的内容请明确说明，不要编造。用清晰的 Markdown 分段，必要时使用表格和 LaTeX 公式。\n\n${question.trim()}"
