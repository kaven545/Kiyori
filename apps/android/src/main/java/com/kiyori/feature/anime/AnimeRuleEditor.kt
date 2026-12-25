package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriModalDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import org.json.JSONObject

/** 表单与 JSON 操作同一个草稿，未展示的旧字段和未知字段无损保留。 */
@Composable internal fun AnimeRuleEditor(initial: String,existingKey: String?,onClose: () -> Unit,saveError: String? = null,onSave: (String) -> Unit) {
    var raw by rememberSaveable(initial) { mutableStateOf(initial) }
    var jsonMode by rememberSaveable(initial) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var invalidFields by remember { mutableStateOf(emptySet<String>()) }
    var section by rememberSaveable(initial) { mutableStateOf("基础") }
    val close = { if(raw != initial) discard = true else onClose() }
    val parsed = try { JSONObject(raw) } catch(_: Exception) { null }
    fun write(path: List<String>,value: Any) {
        val root = JSONObject(raw); var target = root
        path.dropLast(1).forEach { key -> target = target.optJSONObject(key) ?: JSONObject().also { target.put(key,it) } }
        target.put(path.last(),value); raw = root.toString(2); error = null
    }
    fun value(path: List<String>): String {
        var target = parsed ?: return ""
        path.dropLast(1).forEach { target = target.optJSONObject(it) ?: return "" }
        val current = target.opt(path.last())
        return if(current == null || current == JSONObject.NULL) "" else if(current is JSONObject) current.toString(2) else current.toString()
    }
    @Composable fun field(label: String,vararg path: String,multiline: Boolean = false,json: Boolean = false,monospace: Boolean = json || multiline) {
        val source = value(path.toList())
        var draft by rememberSaveable(path.joinToString("."), source) { mutableStateOf(source) }
        val fieldStyle = if (monospace) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else LocalTextStyle.current
        KiyoriOutlinedTextField(draft,{ text ->
            draft = text
            if(!json) write(path.toList(),text)
            else try { write(path.toList(),JSONObject(text.ifBlank { "{}" })); invalidFields = invalidFields - path.joinToString(".") }
            catch(_: Exception) { invalidFields = invalidFields + path.joinToString("."); error = "$label 需要 JSON 对象" }
        },Modifier.fillMaxWidth(),label = { Text(label) },textStyle = fieldStyle,singleLine = !multiline,minLines = if(multiline) 3 else 1)
    }
    @Composable fun choice(label: String,choices: List<String>,vararg path: String,default: String) {
        Text(label,style = MaterialTheme.typography.labelLarge)
        AnimeChoiceMenu(value(path.toList()).ifBlank { default },choices,{ write(path.toList(),it) })
    }
    KiyoriModalDialog(onDismissRequest = close) {
        Surface(Modifier.fillMaxSize(), shape = KiyoriUiShapes.dialog, color = kiyoriSurfaceColors().popup) {
            Column(Modifier.padding(16.dp).imePadding(),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if(existingKey == null) "新建规则" else "编辑规则", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                (error ?: saveError)?.let { AnimeErrorBanner(it) }
                TextButton({ if(parsed != null && invalidFields.isEmpty()) { jsonMode = !jsonMode; error = null } else error = "请先修正 JSON 字段" }, shape = KiyoriUiShapes.control) { Text(if(jsonMode) "切换表单" else "切换原始 JSON") }
                if(jsonMode) KiyoriOutlinedTextField(raw,{ raw = it; error = null },Modifier.fillMaxWidth().weight(1f),textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // JSON 子字段无效时不能卸载其输入草稿，否则会留下无法修复的校验标记。
                    AnimeFilterStrip(listOf("基础","搜索","选集","解析与验证"),section) {
                        if(invalidFields.isEmpty()) section = it else error = "请先修正当前 JSON 字段"
                    }
                    if(section == "基础") {
                    if(existingKey == null) field("规则名称","name") else Text("规则名称：${parsed?.optString("name")}")
                    field("版本","version"); field("基础地址","baseURL",monospace = true); field("User-Agent","userAgent",monospace = true); field("Referer","referer",monospace = true)
                    }
                    for(prefix in listOf("search","chapter")) {
                        val label = if(prefix == "search") "搜索" else "选集"
                        if(section == label) {
                        HorizontalDivider(); Text("$label 配置",style = MaterialTheme.typography.titleSmall)
                        choice("$label 模式",listOf("xpath","api"),"${prefix}Mode",default = "xpath")
                        if(value(listOf("${prefix}Mode")) == "api") {
                            val config = "${prefix}ApiConfig"
                            field("请求地址",config,"request","url",monospace = true); choice("请求方法",listOf("GET","POST"),config,"request","method",default = "GET")
                            field("请求头 JSON",config,"request","headers",multiline = true,json = true)
                            field("查询参数 JSON",config,"request","query",multiline = true,json = true)
                            choice("请求体类型",listOf("none","json","form"),config,"request","bodyType",default = "none")
                            if(value(listOf(config,"request","bodyType")) in listOf("json","form")) field("请求体 JSON",config,"request","body",multiline = true,json = true)
                            if(prefix == "search") {
                                field("结果列表路径",config,"listPath",monospace = true); field("名称路径",config,"namePath",monospace = true); field("来源路径",config,"sourcePath",monospace = true)
                                field("详情页地址模板（可选，含 @source）",config,"sourceTemplate",monospace = true)
                            } else {
                                choice("选集格式",listOf("nested","delimited"),config,"format",default = "nested")
                                val fields = if(value(listOf(config,"format")) == "delimited") listOf("roadNamesPath","roadEpisodesPath","roadSeparator","episodeSeparator","fieldSeparator")
                                    else listOf("roadsPath","roadNamePath","episodesPath","episodeNamePath","episodeUrlPath")
                                fields.forEach { field(it,config,it,monospace = true) }
                                field("响应变量 JSON",config,"variables",multiline = true,json = true)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("使用播放页地址模板",Modifier.weight(1f))
                                    com.kiyori.ui.components.KiyoriSwitch(parsed?.optJSONObject(config)?.optJSONObject("episodePage") != null,{ enabled ->
                                        val root = JSONObject(raw)
                                        val chapter = root.optJSONObject(config) ?: JSONObject().also { root.put(config,it) }
                                        if(enabled) chapter.put("episodePage",JSONObject().put("url","@episodeUrl").put("query",JSONObject())) else chapter.remove("episodePage")
                                        raw = root.toString(2); invalidFields = invalidFields - "$config.episodePage.query"; error = null
                                    })
                                }
                                if(parsed?.optJSONObject(config)?.optJSONObject("episodePage") != null) {
                                    field("播放页地址模板",config,"episodePage","url",monospace = true); field("播放页参数 JSON",config,"episodePage","query",multiline = true,json = true)
                                    Text("可用 @source、@episodeUrl、@roadIndex / @episodeIndex（从 0 起）、@roadNumber / @episodeNumber（从 1 起）及响应变量。",style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        } else {
                            val fields = if(prefix == "search") listOf("searchURL","searchList","searchName","searchResult") else listOf("chapterRoads","chapterResult")
                            fields.forEach { field(it,it,monospace = true) }
                        }
                        }
                    }
                    if(section == "解析与验证") {
                    for(key in listOf("usePost","useLegacyParser","adBlocker")) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(when(key) { "usePost" -> "传统搜索使用 POST"; "adBlocker" -> "HLS 广告过滤"; else -> "简易 iframe 解析" },Modifier.weight(1f))
                        com.kiyori.ui.components.KiyoriSwitch(parsed?.optBoolean(key) == true,{ write(listOf(key),it) })
                    }
                    Text("反爬虫配置",style = MaterialTheme.typography.titleSmall)
                    Row(verticalAlignment = Alignment.CenterVertically) { Text("启用验证",Modifier.weight(1f)); com.kiyori.ui.components.KiyoriSwitch(parsed?.optJSONObject("antiCrawlerConfig")?.optBoolean("enabled") == true,{ write(listOf("antiCrawlerConfig","enabled"),it) }) }
                    for(key in listOf("captchaType","captchaDetectType")) {
                        AnimeChoiceMenu(value(listOf("antiCrawlerConfig",key)).ifBlank { "1" },listOf("1","2","3"),{ write(listOf("antiCrawlerConfig",key),it.toInt()) })
                        Text(if(key == "captchaType") "验证：1 图片 / 2 按钮 / 3 脚本" else "检测：1 XPath / 2 文本 / 3 正则",style = MaterialTheme.typography.bodySmall)
                    }
                    for(key in listOf("captchaDetectValue","captchaImage","captchaInput","captchaButton","captchaScript")) field(key,"antiCrawlerConfig",key,multiline = key == "captchaScript",monospace = true)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(close, shape = KiyoriUiShapes.control) { Text("取消") }
                    Spacer(Modifier.weight(1f))
                    Button({
                        try {
                            check(invalidFields.isEmpty()) { "请修正 JSON 字段：${invalidFields.joinToString()}" }
                            val rule = AnimeRule.parse(JSONObject(raw)); require(existingKey == null || rule.key == existingKey) { "编辑不能修改规则名称" }
                            onSave(rule.raw)
                        } catch(e: Exception) { error = e.message ?: "规则无效" }
                    }, shape = KiyoriUiShapes.control) { Text("保存") }
                }
            }
        }
    }
    if(discard) KiyoriAlertDialog(onDismissRequest = { discard = false },title = { Text("放弃未保存的规则修改？") },confirmButton = { TextButton(onClose) { Text("放弃修改") } },dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } })
}
