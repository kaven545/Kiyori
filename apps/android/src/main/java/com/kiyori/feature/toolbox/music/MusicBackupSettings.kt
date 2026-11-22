package com.kiyori.feature.toolbox.music

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.app.ai.shell.*
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.MUSIC_BACKUP_MAX_BYTES
import com.kiyori.runtime.player.MusicListBackup
import com.kiyori.runtime.player.MusicListBackups
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.player.readBytesBounded
import com.kiyori.ui.components.KiyoriAlertDialog
import kotlinx.coroutines.*

/** SAF 只读入选定备份、写出用户选择的文档；预览之前不会改动音乐资料。 */
@Composable
internal fun MusicBackupSettings(workspace: MusicWorkspace) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<MusicListBackup?>(null) }
    var exportConfirm by remember { mutableStateOf(false) }
    var exportBytes by remember { mutableStateOf<ByteArray?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    fun runBackup(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            try { action() } finally { busy = false }
        }
    }
    val enabled = workspace.canEdit && !workspace.importing && !busy && exportBytes == null
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runBackup {
            try {
                preview = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use {
                        MusicListBackups.decode(it.readBytesBounded(MUSIC_BACKUP_MAX_BYTES))
                    } ?: error("备份文件不可读")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "备份读取失败：请检查格式、平台、重复歌曲及容量限制。原资料未修改。" }
        }
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val bytes = exportBytes
        exportBytes = null
        if (uri != null && bytes == null) message = "页面已重建，导出内容已释放，请重新选择导出。"
        if (uri != null && bytes != null) runBackup {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes); it.flush() }
                        ?: error("导出文件不可写")
                }
                message = "LX 列表已导出"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "导出失败，请检查所选位置和存储空间；目标文件可能不完整。" }
        }
    }
    KiyoriSettingsGroupSection("列表备份", "通过系统文件选择器迁移 LX 在线收藏和自建列表") {
        KiyoriSettingsRow("导入 LX 列表", "支持 JSON 与 gzip .lxmc，最大 12 MiB；先预览再确认", KiyoriSettingsRowKind.NAVIGATION,
            enabled = enabled) { importPicker.launch(arrayOf("*/*")) }
        KiyoriSettingsDivider()
        KiyoriSettingsRow("导出 LX 列表", "导出在线收藏和列表为兼容 JSON，不含账号、脚本或设置", KiyoriSettingsRowKind.NAVIGATION,
            enabled = enabled) { exportConfirm = true }
        if (workspace.canUndoListImport) {
            KiyoriSettingsDivider()
            KiyoriSettingsRow("撤销上次导入", "本次会话有效；修改资料或新增历史后撤销记录失效", KiyoriSettingsRowKind.NAVIGATION,
                enabled = enabled) { runBackup {
                    try { workspace.undoListImport(); message = "已撤销上次导入" }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { message = "撤销未保存，请检查存储空间后重试" }
                } }
        }
        if (busy || workspace.restoringLists) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(it, Modifier.padding(18.dp), style = MaterialTheme.typography.bodySmall) }
    }
    preview?.let { backup ->
        val conflicts = backup.lists.count { imported -> imported.id == "love" || workspace.playlists.any { it.id == imported.id } }
        KiyoriAlertDialog(onDismissRequest = { if (!busy) preview = null }, title = { Text("导入列表预览") }, text = {
            // 整份备份仍保留；逐行测量，避免大量列表与系统大字体撑爆单个弹窗文本布局。
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text("格式：${backup.format}\n${backup.lists.size} 个列表 · ${backup.trackCount} 首在线歌曲\n$conflicts 个列表 ID 与本机相同") }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                item { Text("本地文件记录 ${backup.omittedLocalTracks} 首不导入。账户、设置、历史、下载状态、音源脚本、歌词附件、音质缓存、带参数地址和列表云关联均不导入；歌曲播放地址需重新解析。") }
                item { Text("合并按平台歌曲身份去重，保留本机顺序；替换只覆盖同 ID 列表内容。其他本机列表保留。确认后可在本次会话撤销，修改资料或新增历史后撤销失效。") }
                items(backup.lists) { Text("${it.name} · ${it.tracks.size} 首", style = MaterialTheme.typography.bodySmall) }
                message?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            }
        }, confirmButton = {
            FlowRow {
                listOf(false to "合并", true to "替换同 ID").forEach { (replace, label) ->
                    TextButton(enabled = enabled, onClick = { runBackup {
                        try { workspace.importLists(backup, replace); preview = null; message = "列表导入完成" }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { message = "导入未保存，请检查列表容量和存储空间。原资料已保留。" }
                    } }) { Text(label) }
                }
            }
        }, dismissButton = { TextButton(enabled = !busy, onClick = { preview = null }) { Text("取消") } })
    }
    if (exportConfirm) KiyoriAlertDialog(onDismissRequest = { if (!busy) exportConfirm = false }, title = { Text("导出 LX 在线列表") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("导出收藏及 ${workspace.playlists.size} 个自建列表，保留歌曲平台、身份、顺序和基本元数据。")
            Text("此为 LX 兼容列表子集，不含账户、脚本、设置、历史、下载记录、歌词附件、音质缓存或列表云关联。含本地文件或直链时整批拒绝，不静默漏掉歌曲。")
            message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = enabled, onClick = { runBackup {
        val favorites = workspace.favorites
        val lists = workspace.playlists
        try {
            exportBytes = withContext(Dispatchers.Default) { MusicListBackups.encode(favorites, lists) }
            exportConfirm = false
            exportPicker.launch("kiyori-lx-lists.json")
        } catch (cancelled: CancellationException) { exportBytes = null; throw cancelled }
        catch (_: Exception) { exportBytes = null; message = "无法完整导出：请检查是否含本地文件、直链或超出 12 MiB。" }
    } }) { Text("选择保存位置") } }, dismissButton = { TextButton(enabled = !busy, onClick = { exportConfirm = false }) { Text("取消") } })
}
