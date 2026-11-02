package com.kiyori.feature.toolbox.screens.imagegeneration

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.kiyori.app.ai.shell.KiyoriSettingsGroupCard
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.data.imagegeneration.currentLocalImageSoc
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.toolbox.screens.anima.*
import com.kiyori.ui.components.kiyoriIconColors

/** 只持有详情导航；保存授权、诊断和设备资源仍由既有面板及其 owner 管理。 */
@Composable
internal fun LocalImageSettingsPage(busy: Boolean, onLogs: () -> Unit = {},
    lanEnabled: Boolean = false, lan: LocalImageLanState = LocalImageLanState(), onLanEnabled: (Boolean) -> Unit = {},
    onHarem: () -> Unit) {
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    val uri = LocalUriHandler.current
    BackHandler(page != null) { page = null }
    KiyoriSettingsTheme {
        val colors = LocalKiyoriSettingsColors.current
        Column(Modifier.fillMaxSize().background(colors.pageBackground)) {
            if (page != null) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { page = null }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回图片生成设置") }
                Text(page.orEmpty(), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (page == null) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("图片生成设置", style = MaterialTheme.typography.headlineSmall, color = colors.primaryText)
                        Text("性能、连接与作品保存", style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
                    }
                    KiyoriSettingsGroupCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        LocalImageSettingsEntry("性能与内存", "按模型设置加载策略与色彩校正", Icons.Outlined.Speed) { page = "性能与内存" }
                        KiyoriSettingsDivider()
                        LocalImageSettingsEntry("局域网访问", if (lan.active) "已开启 · 仅工作台前台运行" else "浏览器连接手机生图", Icons.Outlined.Wifi) { page = "局域网访问" }
                        KiyoriSettingsDivider()
                        LocalImageSettingsEntry("保存位置", "作品库与自动保存副本", Icons.Outlined.Folder) { page = "保存位置" }
                        KiyoriSettingsDivider()
                        LocalImageSettingsEntry("设备与运行", "内存、存储和系统热状态", Icons.Outlined.Memory) { page = "设备与运行" }
                    }
                    KiyoriSettingsGroupCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        LocalImageSettingsEntry("Harem 模型管理", "下载源、模型文件与校验", Icons.Outlined.Download, onHarem)
                        KiyoriSettingsDivider()
                        LocalImageSettingsEntry("诊断日志", "查看、复制或导出本地诊断", Icons.Outlined.BugReport, onLogs)
                        KiyoriSettingsDivider()
                        LocalImageSettingsEntry("引擎与许可", "运行方式与开源来源", Icons.Outlined.Info) { page = "引擎与许可" }
                    }
                } else Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (page) {
                        "性能与内存" -> LocalImagePerformancePanel(busy)
                        "局域网访问" -> LocalImageLanPanel(lanEnabled, busy, lan, onLanEnabled)
                        "保存位置" -> AnimaOutputSettingsPanel(busy)
                        "设备与运行" -> {
                            AnimaResourceCard()
                            Text("${Build.MANUFACTURER} ${Build.MODEL}\n${currentLocalImageSoc().ifBlank { "系统未提供芯片型号" }} · Android ${Build.VERSION.RELEASE}", style = MaterialTheme.typography.bodyMedium)
                            Text("应用记录热状态，不因发热主动限制或取消生成。系统自身的温控和进程管理仍然生效。", style = MaterialTheme.typography.bodyMedium)
                        }
                        "引擎与许可" -> KiyoriSettingsGroupCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Local Dream", style = MaterialTheme.typography.titleMedium)
                                Text("3.0.0-alpha.6 · QNN 2.51.0.260929", style = MaterialTheme.typography.bodyMedium)
                                Text("推理引擎监听本机随机端口，任务结束释放模型。可单独开启带会话密钥的前台局域网工作台；离开应用即关闭访问。", style = MaterialTheme.typography.bodyMedium)
                                Text("Local Dream 原生组件：CC BY-NC 4.0 非商业许可。Solium 前端与提示词适配保留 GPL-3.0 来源。模型另遵守各自许可。", style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { uri.openUri("https://github.com/xororz/local-dream/tree/db162df4d9bb6efc6595250423d8df26241f4c27") }) { Text("查看源码与许可") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalImageSettingsEntry(title: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    val colors = LocalKiyoriSettingsColors.current
    val tone = kiyoriIconColors(icon)
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(34.dp).background(tone.container, KiyoriUiShapes.control), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = tone.icon)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = colors.primaryText)
            Text(description, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.mutedIcon)
    }
}
