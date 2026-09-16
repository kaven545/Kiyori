package com.ai.assistance.operit.ui.main.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.capability.settings.navigation.KiyoriSettingsRoute
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.storage.KiyoriExportPreferences
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 统一发现入口，不另建下载、工作区或 AI 输出偏好。 */
@Composable
internal fun KiyoriStoragePathsPage(onBack: () -> Unit, onNavigate: (KiyoriSettingsRoute) -> Unit) {
    val context = LocalContext.current
    val settings by remember(context) { FileManagerPreferences.getInstance(context) }.state.collectAsState()
    val scope = rememberCoroutineScope()
    var exports by remember { mutableStateOf(KiyoriExportPreferences.savedInput(context)) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(exports) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val artifactInputs = KiyoriArtifactStoragePolicy.savedInputs(context)
    val defaults = KiyoriArtifactStoragePolicy.normalizeRoots(null, null)
    KiyoriSettingsTheme {
        KiyoriCollapsingSettingsPage(title = "存储与路径", onBack = onBack) {
            item {
                KiyoriSettingsGroupSection("工作区", "用于文件管理入口；不会自动更改已有 AI 对话的工作区绑定。") {
                    StoragePathRow("Android工作区", settings.defaultWorkspacePath.ifBlank { defaults.android }) { onNavigate(KiyoriSettingsRoute.FILE_MANAGER) }
                    KiyoriSettingsDivider()
                    StoragePathRow("Linux工作区", settings.linuxWorkspacePath) { onNavigate(KiyoriSettingsRoute.FILE_MANAGER) }
                }
            }
            item {
                KiyoriSettingsGroupSection("下载与媒体", "系统下载、内置下载与播放器各有明确目标；配置只影响新任务。") {
                    StoragePathRow("文件下载位置", "查看当前引擎、应用目录、公开目录或已授权的自定义目录") { onNavigate(KiyoriSettingsRoute.DOWNLOAD) }
                    KiyoriSettingsDivider()
                    StoragePathRow("播放器截图与视频", "跟随下载设置，或使用播放器独立授权目录") { onNavigate(KiyoriSettingsRoute.PLAYER) }
                }
            }
            item {
                KiyoriSettingsGroupSection("主动导出", "浏览器、配置、备份、审计与工作区打包使用此根目录，并保留分类子目录。图片保存仍使用图片集合或播放器设置。") {
                    StoragePathRow("导出根目录", exports) { draft = exports; error = null; editing = true }
                }
            }
            item {
                KiyoriSettingsGroupSection("AI 与工具生成文件", "显式输出目标和调用所属对话的工作区优先；默认值不重定向读写、删除或第三方远端文件。") {
                    StoragePathRow("Android 默认产物目录", artifactInputs.android.ifBlank { defaults.android }) { onNavigate(KiyoriSettingsRoute.ARTIFACT_STORAGE) }
                    KiyoriSettingsDivider()
                    StoragePathRow("Linux 默认产物目录", artifactInputs.linux.ifBlank { defaults.linux }) { onNavigate(KiyoriSettingsRoute.ARTIFACT_STORAGE) }
                }
            }
            item {
                KiyoriSettingsGroupSection("生效规则", "修改路径不会移动、合并或删除已有文件，也不会自动取得存储授权。") {
                    Text("运行环境、依赖缓存、模型、ToolPkg 私有数据与应用备份内部暂存由各模块管理；这些目录不属于可交付文件，不随输出路径变更。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (editing) AlertDialog(onDismissRequest = { if (!saving) editing = false }, title = { Text("导出根目录") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(draft, { draft = it; error = null }, Modifier.fillMaxWidth(), enabled = !saving,
                    label = { Text("绝对路径") }, isError = error != null)
                Text("使用公共 Download 下的专用目录，以保持 Android MediaStore 导出兼容。只影响之后的导出。", style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !saving, onClick = { draft = KiyoriExportPreferences.defaultRoot(); error = null }) { Text("填入默认路径") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            } }, confirmButton = { TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { KiyoriExportPreferences.save(context, draft) }
                        exports = KiyoriExportPreferences.root(context); editing = false
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
                    } catch (failure: Exception) { error = failure.message ?: "保存失败"
                    } finally { saving = false }
                }
            }) { Text(if (saving) "保存中…" else "保存") } },
            dismissButton = { TextButton(enabled = !saving, onClick = { editing = false }) { Text("取消") } })
    }
}

@Composable
private fun StoragePathRow(title: String, description: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
