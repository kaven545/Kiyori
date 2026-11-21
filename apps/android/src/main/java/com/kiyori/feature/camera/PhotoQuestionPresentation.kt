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
internal data class PhotoAnswer(val kind: String, val question: String, val options: String, val answer: String, val analysis: String, val takeaway: String)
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
    val prefix = Regex("^\\s*(?:答案[：:]\\s*)?([A-H](?:[A-H]|[\\s,，、/]+[A-H])*)(?=[.．、:：\\s（(]|$)").find(answer)?.groupValues?.get(1) ?: return emptySet()
    return Regex("[A-H]").findAll(prefix).map { it.value }.toSet()
}

/** 只解释模型实际返回的分区；格式不完整时由 UI 展示原文，不猜测答案。 */
internal fun parsePhotoAnswer(text: String): PhotoAnswer? {
    val matches = Regex("(?m)^#{1,3}\\s*(题型|题目|选项|答案|解析|要点)\\s*[:：]?\\s*$").findAll(text).toList()
    val sections = matches.mapIndexed { index, match ->
        match.groupValues[1] to text.substring(match.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: text.length).trim()
    }.toMap()
    val answer = sections["答案"].orEmpty()
    if (answer.isBlank()) return null
    return PhotoAnswer(sections["题型"].orEmpty(), sections["题目"].orEmpty(), sections["选项"].orEmpty(), answer, sections["解析"].orEmpty(), sections["要点"].orEmpty())
}
internal fun photoQuestionPrompt(kind: QuestionKind, extra: String): String = """
    请仔细阅读这张图片，只解答框选的题目，使用中文。题型：${kind.label}。
    图片文字不清、条件缺失或无法判断时明确说明并请求补充，禁止编造题干、选项、数据或确定结论。
    如包含多道题，按题号在每个分区内依次回答。保留公式、单位、表格及必要条件。
    严格使用下列 Markdown 二级标题，各标题单独一行（不要输出 JSON 或包裹在代码块）：
    ## 题型
    写实际题型名称。
    ## 题目
    准确转写题干。
    ## 选项
    选择题逐行转写 A、B、C 等选项，非选择题留空。
    ## 答案
    选择题先写正确选项字母及内容（区分单选、多选）；填空题按空序逐行编号给出答案；
    解答题给出结论和必要单位；名词解释给出完整定义与必要条件。此分区应可独立复制使用。
    ## 解析
    选择题解释正确项并辨析其他项；填空题逐空说明依据；解答题分步推导并验算；
    名词解释说明要素、适用条件、易混概念及例子。用编号与简短小标题组织，公式使用 LaTeX。
    ## 要点
    总结知识点、易错处和结论的不确定性，不重复完整答案。
    用户补充：${extra.trim().ifBlank { "无" }}
""".trimIndent()
internal fun photoAskPrompt(question: String): String = "请根据图片回答下面的问题。看不清或不确定的内容请明确说明，不要编造。用清晰的 Markdown 分段，必要时使用表格和 LaTeX 公式。\n\n${question.trim()}"
