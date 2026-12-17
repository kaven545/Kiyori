package com.kiyori.feature.toolbox.music

import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriCompactTextField

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.app.ai.shell.*
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MUSIC_PLATFORMS
import com.kiyori.runtime.player.MusicSourceException
import com.kiyori.runtime.player.MusicSourceFailure
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.musicSourceImportError
import com.kiyori.runtime.player.readBytesBounded
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
internal fun MusicSourceSettings(workspace: MusicWorkspace) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detailId by remember { mutableStateOf<String?>(null) }
    var replacementId by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf<String?>(null) }
    var showLink by remember { mutableStateOf(false) }
    var removeId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var testNotice by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    val editable = workspace.canEdit && !working && !workspace.importing
    fun run(action: suspend () -> Unit) {
        if (working) return
        working = true; error = null; testNotice = null
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = musicSourceImportError(failure) }
            finally { working = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) run {
            if (replacementId != null && uris.size != 1) {
                error = "更新音源时请选择一个脚本文件"
            } else if (uris.size > 20) {
                error = "一次最多导入 20 个脚本文件"
            } else {
                var imported = 0
                val failures = mutableListOf<String>()
                for (uri in uris) {
                    try {
                        val content = withContext(Dispatchers.IO) {
                            context.contentResolver.openInputStream(uri)?.use { it.readBytesBounded(512 * 1024).toString(Charsets.UTF_8) }
                                ?: throw MusicSourceException(MusicSourceFailure.INPUT)
                        }
                        workspace.importSource(content, replacementId); imported++
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { failures += musicSourceImportError(failure) }
                }
                if (failures.isNotEmpty()) error = if (uris.size == 1) failures.first()
                    else "已导入 $imported 个，失败 ${failures.size} 个：${failures.distinct().joinToString("；")}"
            }
        }
    }
    KiyoriSettingsGroupSection("音源管理", "完整支持 LX Music 2.0.0 标准（含 lx.utils 加密与会话复用）；可导入多个音源并测试连通性") {
        KiyoriSettingsRow("当前音源", "切换后用于下一次播放或下载地址解析", KiyoriSettingsRowKind.NAVIGATION,
            value = workspace.sourceName.ifBlank { "未启用" }, enabled = editable && workspace.sourceLibrary.items.isNotEmpty()) {
            selection = KiyoriSettingsSelection("切换音源", workspace.sourceName.ifBlank { "未启用" },
                (listOf("" to "停用音源") + workspace.sourceLibrary.items.map { it.id to it.name }).map { (id, name) ->
                    KiyoriSettingsSelectionOption(name, selected = id == workspace.sourceLibrary.activeId,
                        onSelect = { run { workspace.selectSource(id) } })
                })
        }
        if (workspace.sourceEnabled) {
            KiyoriSettingsDivider()
            KiyoriSettingsRow("测试当前音源", "探测一条公开歌曲地址，验证音源与网络代理是否正常", KiyoriSettingsRowKind.NAVIGATION,
                value = if (working) "测试中…" else "立即测试", enabled = editable) {
                working = true; error = null; testNotice = null
                scope.launch {
                    try { testNotice = workspace.testActiveSource() }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) {
                        error = failure.message?.takeUnless { it.contains("http") || it.contains("key", ignoreCase = true) }
                            ?: musicSourceImportError(failure)
                    }
                    finally { working = false }
                }
            }
        }
        KiyoriSettingsDivider()
        KiyoriSettingsRow("在线导入", "保存 HTTPS 链接，之后可在音源详情中更新", KiyoriSettingsRowKind.NAVIGATION,
            enabled = editable) { replacementId = null; error = null; showLink = false; url = "" }
        KiyoriSettingsDivider()
        KiyoriSettingsRow("本地导入", "可多选 LX 脚本，单个最大 512 KiB", KiyoriSettingsRowKind.NAVIGATION,
            enabled = editable) { replacementId = null; picker.launch(arrayOf("*/*")) }
        workspace.sourceLibrary.items.forEach { item ->
            KiyoriSettingsDivider()
            val caps = runCatching { JSONObject(item.capabilities) }.getOrNull()
            val supportedPlatforms = MUSIC_PLATFORMS.entries.filter { (k, _) -> caps?.has(k) == true }.joinToString("/") { it.value }
            KiyoriSettingsRow(item.name,
                listOfNotNull(
                    item.version.takeIf(String::isNotBlank)?.let { "v$it" },
                    supportedPlatforms.takeIf(String::isNotBlank),
                    if (item.url.isBlank()) "本地" else "在线",
                ).joinToString(" · "),
                KiyoriSettingsRowKind.NAVIGATION, value = if (workspace.sourceLibrary.activeId == item.id) "使用中" else "",
                enabled = editable) { error = null; showLink = false; detailId = item.id }
        }
        if (working || workspace.importing) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 18.dp))
        testNotice?.let { Text(it, Modifier.padding(horizontal = 18.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        if (detailId == null && url == null) error?.let { SourceMessage(it) }
    }
    selection?.let { KiyoriSettingsSelectionSheet(it, onDismiss = { selection = null }, onSelect = { it.onSelect() }) }
    workspace.sourceLibrary.items.firstOrNull { it.id == detailId }?.let { item ->
        KiyoriAlertDialog(onDismissRequest = { if (!working) detailId = null }, title = { Text(item.name) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOf("版本：${item.version.ifBlank { "未声明" }}", "作者：${item.author.ifBlank { "未声明" }}",
                    "状态：${if (item.id == workspace.sourceLibrary.activeId) "当前使用" else "未启用"}").joinToString("\n"))
                if (item.description.isNotBlank()) Text(item.description)
                val capabilities = JSONObject(item.capabilities)
                Text(MUSIC_PLATFORMS.mapNotNull { (id, name) -> capabilities.optJSONObject(id)?.let { platform ->
                    val qualities = platform.optJSONArray("qualitys")
                    "$name · " + (qualities?.let { a -> List(a.length()) { a.optString(it) }.joinToString(" / ") } ?: "未声明音质")
                } }.joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                if (item.url.isNotBlank()) {
                    Text("导入链接保存在本机加密资料中，可能包含密钥。", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { showLink = !showLink }) { Text(if (showLink) "隐藏链接" else "查看导入链接") }
                    if (showLink) SelectionContainer { Text(item.url, style = MaterialTheme.typography.bodySmall) }
                } else Text("本地导入的音源没有在线链接；可选择新文件更新。", style = MaterialTheme.typography.bodySmall)
                val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
                if (item.importedAt > 0) Text("导入：${format.format(Date(item.importedAt))}\n更新：${format.format(Date(item.updatedAt))}", style = MaterialTheme.typography.bodySmall)
                Text("SHA-256：${item.fingerprint}", style = MaterialTheme.typography.bodySmall)
                if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (item.id != workspace.sourceLibrary.activeId) OutlinedButton(enabled = editable, onClick = {
                    run { workspace.selectSource(item.id) }
                }, modifier = Modifier.fillMaxWidth()) { Text("使用此音源") }
                OutlinedButton(enabled = editable, onClick = {
                    if (item.url.isNotBlank()) run { workspace.updateSource(item.id) }
                    else { replacementId = item.id; picker.launch(arrayOf("*/*")) }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (item.url.isBlank()) "从文件更新" else "立即更新") }
                OutlinedButton(enabled = editable, onClick = {
                    replacementId = item.id; showLink = false; url = item.url; detailId = null
                }, modifier = Modifier.fillMaxWidth()) { Text("修改链接并更新") }
                TextButton(enabled = editable, onClick = { error = null; removeId = item.id }, modifier = Modifier.fillMaxWidth()) {
                    Text("移除此音源", color = MaterialTheme.colorScheme.error)
                }
            }
        }, confirmButton = { TextButton(enabled = !working, onClick = { detailId = null }) { Text("完成") } })
    }
    removeId?.let { id -> KiyoriAlertDialog(onDismissRequest = { if (!working) removeId = null }, title = { Text("移除音源？") },
        text = { Column {
            Text("仅移除此音源的脚本和链接，收藏与列表保留。若移除当前音源，需要手动选择其他音源。")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = editable, onClick = { run { workspace.removeSource(id); detailId = null; removeId = null } }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) { Text("移除") } },
        dismissButton = { TextButton(enabled = !working, onClick = { removeId = null }) { Text("取消") } }) }
    url?.let { input -> KiyoriAlertDialog(onDismissRequest = { if (!working) url = null }, title = { Text(if (replacementId == null) "在线导入音源" else "更新音源链接") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("输入 HTTPS 脚本链接。链接与脚本加密保存在本机，更新失败会保留原版本。")
            KiyoriCompactTextField(input, { url = it }, Modifier.fillMaxWidth(), label = { Text("音源链接") },
                visualTransformation = if (showLink) VisualTransformation.None else PasswordVisualTransformation(), singleLine = true, enabled = !working)
            TextButton(onClick = { showLink = !showLink }) { Text(if (showLink) "隐藏链接" else "显示链接") }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = editable && input.isNotBlank(), onClick = {
        run { workspace.importSourceUrl(input, replacementId); url = null }
    }) { Text(if (working) "正在校验" else if (replacementId == null) "导入" else "更新") } },
        dismissButton = { TextButton(enabled = !working, onClick = { url = null }) { Text("取消") } }) }
}

@Composable
private fun SourceMessage(message: String) {
    Text(message, Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
