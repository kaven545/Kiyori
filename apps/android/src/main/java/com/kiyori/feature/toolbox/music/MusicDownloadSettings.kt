package com.kiyori.feature.toolbox.music

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.kiyori.app.ai.shell.*
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.app.ai.shell.KiyoriSettingsSelection
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionOption
import com.kiyori.app.ai.shell.KiyoriSettingsSelectionSheet
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import com.kiyori.runtime.browser.browser.BrowserDownloadSettingsStore
import com.kiyori.runtime.player.MusicWorkspace

@Composable
internal fun MusicDownloadSettings(workspace: MusicWorkspace) {
    val context = LocalContext.current
    val store = remember(context) { BrowserDownloadSettingsStore.getInstance(context) }
    val settings by store.state.collectAsState()
    var selection by remember { mutableStateOf<KiyoriSettingsSelection?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val editable = workspace.canEdit && !workspace.importing
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            val directory = checkNotNull(DocumentFile.fromTreeUri(context, uri))
            check(directory.isDirectory && directory.canWrite())
            store.setMusicDirectory(uri.toString(), directory.name ?: "音乐目录")
            error = null
        } catch (_: Exception) {
            BrowserDownloadManager.getInstance(context).releasePersistedDirectoryPermissionIfUnused(uri.toString())
            error = "无法使用所选目录，请选择可写入的文件夹"
        }
    }
    fun choose(title: String, current: String, values: List<Pair<String, String>>, action: (String) -> Unit) {
        selection = KiyoriSettingsSelection(title, values.firstOrNull { it.first == current }?.second ?: current,
            values.map { (id, label) -> KiyoriSettingsSelectionOption(label, selected = current == id, onSelect = { action(id) }) })
    }
    val quality = workspace.text("download.quality", workspace.text("player.quality", "320k"))
    val qualities = listOf(
        "128k" to "标准 · 128k", "320k" to "高品质 · 320k", "flac" to "无损 · FLAC", "flac24bit" to "24 bit · FLAC",
        "hires" to "Hi-Res", "atmos" to "杜比全景声", "atmos_plus" to "臻品全景声", "master" to "母带 · Master",
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KiyoriSettingsGroupSection("下载与文件", "设置用于新任务；正在下载的歌曲保留原目录和选项") {
            KiyoriSettingsRow("下载路径", if (settings.musicDirectoryUri.isBlank()) "沿用应用下载设置" else settings.musicDirectoryUri.let {
                runCatching { android.provider.DocumentsContract.getTreeDocumentId(Uri.parse(it)) }.getOrDefault(settings.musicDirectoryName)
            }, KiyoriSettingsRowKind.NAVIGATION, value = settings.musicDirectoryName.ifBlank { "跟随应用" }, enabled = editable) {
                selection = KiyoriSettingsSelection("音乐下载路径", settings.musicDirectoryName.ifBlank { "跟随应用" }, listOf(
                    KiyoriSettingsSelectionOption("选择文件夹", selected = settings.musicDirectoryUri.isNotBlank(), onSelect = {
                        picker.launch(settings.musicDirectoryUri.takeIf(String::isNotBlank)?.let(Uri::parse))
                    }),
                    KiyoriSettingsSelectionOption("跟随应用下载设置", selected = settings.musicDirectoryUri.isBlank(), onSelect = {
                        try { store.setMusicDirectory("", ""); error = null } catch (_: Exception) { error = "保存目录设置失败，请重试" }
                    }),
                ))
            }
            KiyoriSettingsDivider()
            KiyoriSettingsRow("下载音质", "平台与当前音源需支持所选音质", KiyoriSettingsRowKind.NAVIGATION,
                value = qualities.firstOrNull { it.first == quality }?.second ?: quality, enabled = editable) {
                choose("下载音质", quality, qualities) { workspace.setting("download.quality", it) }
            }
            KiyoriSettingsDivider()
            val names = listOf("title-artist" to "歌名 - 歌手", "artist-title" to "歌手 - 歌名", "title" to "歌名")
            KiyoriSettingsRow("文件命名", "同名文件自动编号，保留原有文件", KiyoriSettingsRowKind.NAVIGATION,
                value = names.firstOrNull { it.first == workspace.text("download.name", "title-artist") }?.second.orEmpty(), enabled = editable) {
                choose("文件命名", workspace.text("download.name", "title-artist"), names) { workspace.setting("download.name", it) }
            }
            error?.let { Text(it, Modifier.padding(18.dp), color = MaterialTheme.colorScheme.error) }
        }
        KiyoriSettingsGroupSection("下载附加选项", "标签写入不重新编码音频；处理结果可在下载任务中查看") {
            DownloadToggle("写入标签", "保存歌曲名、歌手和专辑", "download.tags", true, workspace)
            DownloadToggle("写入别名", "将平台提供的歌曲别名附加到标题标签", "download.alias", false, workspace,
                enabled = workspace.flag("download.tags"))
            DownloadToggle("下载歌词文件", "在音频旁保存同名 LRC 文件", "download.lyric", false, workspace)
            DownloadToggle("写入内嵌歌词", "将歌词保存在音频文件内", "download.embedded", true, workspace)
            DownloadToggle("写入罗马音歌词", "平台提供时合并到 LRC 和内嵌歌词", "download.romanized", false, workspace,
                enabled = workspace.flag("download.lyric", false) || workspace.flag("download.embedded"))
            DownloadToggle("写入封面", "将专辑封面嵌入音频文件；WAV 不支持", "download.cover", true, workspace, divider = false)
        }
    }
    selection?.let { KiyoriSettingsSelectionSheet(it, onDismiss = { selection = null }, onSelect = { it.onSelect() }) }
}

@Composable
private fun DownloadToggle(title: String, description: String, key: String, default: Boolean,
    workspace: MusicWorkspace, enabled: Boolean = true, divider: Boolean = true) {
    KiyoriSettingsRow(title, description, KiyoriSettingsRowKind.TOGGLE, checked = workspace.flag(key, default), enabled = workspace.canEdit && !workspace.importing && enabled) {
        workspace.setting(key, !workspace.flag(key, default))
    }
    if (divider) KiyoriSettingsDivider()
}
