package com.kiyori.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.kiyoriIconColor
import okhttp3.HttpUrl.Companion.toHttpUrl

/** 番剧、全局设置和播放面板消费同一偏好；预览也使用实际播放器的弹幕绘制层。 */
@Composable internal fun PlayerDanmakuSettingsUi(settings: PlayerSettings,store: PlayerSettingsStore,settingsPage: Boolean) {
    val value = settings.danmaku
    var shield by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(6.dp)) {
        DanmakuSettingsGroup("弹幕预览",settingsPage) {
            val entries = remember { listOf(PlayerDanmakuEntry(0.0,1,0xFFFFFF,"滚动弹幕 · 实时样式预览"),
                PlayerDanmakuEntry(0.2,5,0x80DEEA,"顶部弹幕"),PlayerDanmakuEntry(0.4,4,0xFFE082,"底部弹幕")) }
            Surface(Modifier.fillMaxWidth(),shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.scrim) {
                // 滚动容器的垂直约束无界，显式画幅才能让 Canvas 获得非零测量尺寸。
                Box(Modifier.fillMaxWidth().aspectRatio(16f/9f)) {
                    // 预览只有静态媒体时间与样本；不构造假的媒体请求或播放会话。
                    PlayerDanmakuLayer(PlayerSessionState(positionSeconds = 2.0),PlayerCompanionState(entries = entries),value)
                    if(!value.enabled || value.areaPercent == 0) Text(if(value.enabled) "显示区域为 0%" else "弹幕已关闭",Modifier.align(Alignment.Center),color = androidx.compose.ui.graphics.Color.White)
                }
            }
            DanmakuToggle("显示弹幕","已加载的弹幕按当前设置显示",value.enabled) { store.setDanmaku(value.copy(enabled = it)) }
        }
        DanmakuSettingsGroup("弹幕来源",settingsPage) {
            Text("对弹弹Play关联来源和导入的 B 站 XML 即时筛选。",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            DanmakuToggle("BiliBili","",value.sourceBilibili) { store.setDanmaku(value.copy(sourceBilibili = it)) }
            DanmakuToggle("Gamer","",value.sourceGamer) { store.setDanmaku(value.copy(sourceGamer = it)) }
            DanmakuToggle("弹弹Play 与其他来源","",value.sourceDandan) { store.setDanmaku(value.copy(sourceDandan = it)) }
            var configure by remember { mutableStateOf(false) }
            TextButton({ configure = !configure }) { Text(if(configure) "收起服务配置" else "服务与凭据"); Icon(if(configure) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,null,Modifier.size(18.dp)) }
            if(configure) DanmakuServiceSettings(value,store)
        }
        DanmakuSettingsGroup("弹幕显示",settingsPage) {
            PlayerValueSlider("显示区域",value.areaPercent,0..100,"%") { store.setDanmaku(value.copy(areaPercent = it)) }
            PlayerValueSlider("持续时间",value.durationSeconds,2..16," 秒") { store.setDanmaku(value.copy(durationSeconds = it)) }
            PlayerValueSlider("行间距",value.lineSpacingPercent,0..200,"%") { store.setDanmaku(value.copy(lineSpacingPercent = it)) }
            Text("中文转换",style = MaterialTheme.typography.bodyMedium)
            PlayerChoiceRow(listOf("原文" to 0,"简体" to 1,"繁体" to 2),value.chConvert) { store.setDanmaku(value.copy(chConvert = it)) }
            Text("中文转换在重新加载网络弹幕后生效。",style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            DanmakuToggle("跟随视频倍速","关闭后保持实际显示时长",value.followSpeed) { store.setDanmaku(value.copy(followSpeed = it)) }
            DanmakuToggle("滚动弹幕","",value.showScroll) { store.setDanmaku(value.copy(showScroll = it)) }
            DanmakuToggle("顶部弹幕","",value.showTop) { store.setDanmaku(value.copy(showTop = it)) }
            DanmakuToggle("底部弹幕","",value.showBottom) { store.setDanmaku(value.copy(showBottom = it)) }
            DanmakuToggle("海量弹幕","密集时允许叠加，每帧最多绘制 256 条",value.massive) { store.setDanmaku(value.copy(massive = it)) }
            DanmakuToggle("相同内容去重","五秒内相同内容只显示一次",value.deduplicate) { store.setDanmaku(value.copy(deduplicate = it)) }
        }
        DanmakuSettingsGroup("弹幕样式",settingsPage) {
            PlayerValueSlider("文字大小",value.textSize,10..48," sp") { store.setDanmaku(value.copy(textSize = it)) }
            PlayerValueSlider("字体字重",value.fontWeight / 100,1..9,"00") { store.setDanmaku(value.copy(fontWeight = it * 100)) }
            PlayerValueSlider("描边粗细",value.borderSize,0..5) { store.setDanmaku(value.copy(borderSize = it)) }
            PlayerValueSlider("不透明度",value.opacity,10..100,"%") { store.setDanmaku(value.copy(opacity = it)) }
            DanmakuToggle("彩色弹幕","关闭后统一显示白色",value.showColor) { store.setDanmaku(value.copy(showColor = it)) }
        }
        DanmakuSettingsGroup("屏蔽与重置",settingsPage) {
            Surface(onClick = { shield = true },color = MaterialTheme.colorScheme.surfaceContainerLow,shape = KiyoriUiShapes.card) {
                Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Block,null,Modifier.size(20.dp),tint = kiyoriIconColor(Icons.Outlined.Block))
                    Column(Modifier.weight(1f)) { Text("关键词屏蔽",style = MaterialTheme.typography.bodyMedium)
                        Text("${value.blockedWords.lines().count { it.isNotBlank() }} 条规则 · 支持 /正则/",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Icon(Icons.Outlined.ChevronRight,null,Modifier.size(20.dp))
                }
            }
            TextButton({ reset = true },Modifier.fillMaxWidth()) { Text("恢复默认弹幕设置") }
        }
    }
    if(shield) DanmakuShieldDialog(store,{ shield = false })
    if(reset) KiyoriAlertDialog(onDismissRequest = { reset = false },title = { Text("恢复默认弹幕设置？") },
        text = { Text("恢复显示、样式与来源筛选；保留屏蔽规则、服务地址和加密凭据。") },
        confirmButton = { TextButton({ store.setDanmaku(PlayerDanmakuSettings(server = value.server,blockedWords = value.blockedWords)); reset = false }) { Text("恢复默认") } },
        dismissButton = { TextButton({ reset = false }) { Text("取消") } })
}

@Composable private fun DanmakuSettingsGroup(title: String,page: Boolean,content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().then(if(page) Modifier.padding(horizontal = 12.dp) else Modifier),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title,Modifier.padding(start = 4.dp,top = 2.dp),style = MaterialTheme.typography.titleSmall,fontWeight = FontWeight.SemiBold,color = MaterialTheme.colorScheme.onSurface)
        Surface(shape = KiyoriUiShapes.card,color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 8.dp),verticalArrangement = Arrangement.spacedBy(4.dp),content = content)
        }
    }
}

@Composable private fun DanmakuToggle(title: String,description: String,checked: Boolean,onChange: (Boolean) -> Unit) {
    PlayerPanelToggle(title,description,checked,onChange)
}

@Composable private fun DanmakuServiceSettings(value: PlayerDanmakuSettings,store: PlayerSettingsStore) {
    var server by remember(value.server) { mutableStateOf(value.server.ifBlank { "https://api.dandanplay.net" }) }
    var appId by remember { mutableStateOf("") }; var secret by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    Text("兼容服务使用 HTTPS；官方服务需要你为 Kiyori 申请的 AppId / AppSecret，凭据仅加密保存在本机。",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
    KiyoriOutlinedTextField(server,{ server = it },Modifier.fillMaxWidth(),label = { Text("弹幕服务器") },singleLine = true,textStyle = MaterialTheme.typography.bodyMedium)
    OutlinedButton({ try {
        val url = server.trim().toHttpUrl()
        require(url.isHttps && url.username.isBlank() && url.password.isBlank())
        store.setDanmaku(store.current.danmaku.copy(server = url.toString().trimEnd('/'))); message = "服务地址已保存"
    } catch(_: IllegalArgumentException) { message = "请输入不含凭据的有效 HTTPS 地址" } },Modifier.fillMaxWidth()) { Text("保存服务地址") }
    KiyoriOutlinedTextField(appId,{ appId = it },Modifier.fillMaxWidth(),label = { Text("AppId") },singleLine = true)
    KiyoriOutlinedTextField(secret,{ secret = it },Modifier.fillMaxWidth(),label = { Text("AppSecret") },singleLine = true,visualTransformation = PasswordVisualTransformation())
    OutlinedButton({ try { require(appId.isNotBlank() && secret.isNotBlank()); store.setDanmakuCredentials(appId,secret); appId = ""; secret = ""; message = "凭据已加密保存" }
        catch(_: Exception) { message = "凭据保存失败，请核对输入和系统密钥库" } },Modifier.fillMaxWidth(),enabled = appId.isNotBlank() && secret.isNotBlank()) { Text("保存凭据") }
    message?.let { Text(it,style = MaterialTheme.typography.bodySmall) }
}

@Composable private fun DanmakuShieldDialog(store: PlayerSettingsStore,onClose: () -> Unit) {
    val settings by store.state.collectAsState()
    val rules = settings.danmaku.blockedWords.lines().map(String::trim).filter(String::isNotEmpty).distinct()
    var draft by remember { mutableStateOf("") }; var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    val close = { if(draft.isNotBlank()) discard = true else onClose() }
    Dialog(close,properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(),color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),verticalAlignment = Alignment.CenterVertically) {
                    IconButton(close) { Icon(Icons.AutoMirrored.Outlined.ArrowBack,"返回屏蔽设置") }
                    Text("屏蔽规则",style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DanmakuSettingsGroup("添加规则",false) {
                        KiyoriSearchField(draft,{ draft = it; error = null },Modifier.fillMaxWidth(),placeholder = { Text("关键词或 /正则表达式/") },trailingIcon = {
                            IconButton({ try {
                                val next = (rules + draft.trim()).distinct().joinToString("\n")
                                store.setDanmaku(store.current.danmaku.copy(blockedWords = next)); draft = ""; error = null
                            } catch(e: IllegalArgumentException) { error = "规则无效：${e.message}" } },enabled = draft.isNotBlank()) { Icon(Icons.Outlined.Add,"添加屏蔽规则",Modifier.size(20.dp)) }
                        })
                        Text("包含关键词的弹幕会隐藏；正则用 / / 包裹，保存前验证。",style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                        error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
                    }
                    KiyoriSearchField(query,{ query = it },Modifier.fillMaxWidth(),placeholder = { Text("搜索已添加的屏蔽规则") })
                    DanmakuSettingsGroup("已添加 · ${rules.size}",false) {
                        val visible = rules.filter { it.contains(query,true) }
                        if(visible.isEmpty()) Text(if(rules.isEmpty()) "还没有屏蔽规则" else "没有匹配的规则",style = MaterialTheme.typography.bodyMedium)
                        visible.forEach { rule -> Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(rule,style = MaterialTheme.typography.bodyMedium)
                                if(rule.startsWith('/') && rule.endsWith('/')) Text("正则表达式",style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            IconButton({ store.setDanmaku(store.current.danmaku.copy(blockedWords = rules.filterNot { it == rule }.joinToString("\n"))) }) { Icon(Icons.Outlined.Close,"删除屏蔽规则 $rule",Modifier.size(18.dp)) }
                        } }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        BackHandler { close() }
    }
    if(discard) KiyoriAlertDialog(onDismissRequest = { discard = false },title = { Text("放弃尚未添加的规则？") },
        confirmButton = { TextButton(onClose) { Text("放弃") } },dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } })
}
