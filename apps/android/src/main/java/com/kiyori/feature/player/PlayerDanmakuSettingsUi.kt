package com.kiyori.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ai.assistance.operit.core.player.PlayerDanmakuSettings
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.runtime.player.*
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
import okhttp3.HttpUrl.Companion.toHttpUrl

/** 番剧、全局设置和播放面板消费同一偏好；预览也使用实际播放器的弹幕绘制层。 */
@Composable internal fun PlayerDanmakuSettingsUi(settings: PlayerSettings, store: PlayerSettingsStore, settingsPage: Boolean) {
    val value = settings.danmaku
    val reducedMotion = rememberKiyoriReducedMotion()
    var shield by rememberSaveable { mutableStateOf(false) }
    var reset by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (settingsPage) 4.dp else 6.dp)) {
        DanmakuSettingsGroup("弹幕预览", settingsPage) {
            val entries = remember {
                listOf(
                    PlayerDanmakuEntry(0.0, 1, 0xFFFFFF, "滚动弹幕 · 实时样式预览"),
                    PlayerDanmakuEntry(0.2, 5, 0x80DEEA, "顶部弹幕"),
                    PlayerDanmakuEntry(0.4, 4, 0xFFE082, "底部弹幕"),
                )
            }
            Surface(Modifier.fillMaxWidth(), shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.scrim) {
                // 滚动容器的垂直约束无界，显式画幅才能让 Canvas 获得非零测量尺寸。
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    // 预览只有静态媒体时间与样本；不构造假的媒体请求或播放会话。
                    PlayerDanmakuLayer(PlayerSessionState(positionSeconds = 2.0), PlayerCompanionState(entries = entries), value)
                    if (!value.enabled || value.areaPercent == 0) {
                        Text(
                            if (value.enabled) "显示区域为 0%" else "弹幕已关闭",
                            Modifier.align(Alignment.Center),
                            color = androidx.compose.ui.graphics.Color.White,
                        )
                    }
                }
            }
            DanmakuToggle("显示弹幕", "已加载的弹幕按当前设置显示", value.enabled, settingsPage) {
                store.setDanmaku(value.copy(enabled = it))
            }
        }
        DanmakuSettingsGroup("弹幕来源", settingsPage) {
            Text(
                "对弹弹Play关联来源和导入的 B 站 XML 即时筛选。",
                style = MaterialTheme.typography.bodySmall,
                color = if (settingsPage) LocalKiyoriSettingsColors.current.secondaryText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DanmakuToggle("BiliBili", "", value.sourceBilibili, settingsPage) { store.setDanmaku(value.copy(sourceBilibili = it)) }
            DanmakuToggle("Gamer", "", value.sourceGamer, settingsPage) { store.setDanmaku(value.copy(sourceGamer = it)) }
            DanmakuToggle("弹弹Play 与其他来源", "", value.sourceDandan, settingsPage) { store.setDanmaku(value.copy(sourceDandan = it)) }
            var configure by rememberSaveable { mutableStateOf(false) }
            val draft = remember { DanmakuCredentialDraft() }
            DisposableEffect(draft) { onDispose { draft.clear() } }
            TextButton({
                // 退出动画仍会保留输入框，收起时立即丢弃草稿，快速重开也从空值开始。
                draft.clear()
                configure = !configure
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (configure) "收起服务配置" else "服务与凭据")
                Icon(
                    if (configure) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    null,
                    Modifier.size(18.dp),
                )
            }
            AnimatedVisibility(
                visible = configure,
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DanmakuServiceSettings(value, store, draft, editing = configure)
                }
            }
        }
        DanmakuSettingsGroup("弹幕显示", settingsPage) {
            PlayerSettingSliderRow("显示区域", value.areaPercent, 0..100, "%", settingsPage) {
                store.setDanmaku(value.copy(areaPercent = it))
            }
            PlayerSettingSliderRow("持续时间", value.durationSeconds, 2..16, " 秒", settingsPage) {
                store.setDanmaku(value.copy(durationSeconds = it))
            }
            PlayerSettingSliderRow("行间距", value.lineSpacingPercent, 0..200, "%", settingsPage) {
                store.setDanmaku(value.copy(lineSpacingPercent = it))
            }
            Text(
                "中文转换",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (settingsPage) FontWeight.Medium else FontWeight.Normal,
                color = if (settingsPage) LocalKiyoriSettingsColors.current.primaryText else MaterialTheme.colorScheme.onSurface,
            )
            PlayerSettingChoiceRow(listOf("原文" to 0, "简体" to 1, "繁体" to 2), value.chConvert, settingsPage) {
                store.setDanmaku(value.copy(chConvert = it))
            }
            Text(
                "中文转换在重新加载网络弹幕后生效。",
                style = MaterialTheme.typography.labelSmall,
                color = if (settingsPage) LocalKiyoriSettingsColors.current.secondaryText else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            DanmakuToggle("跟随视频倍速", "关闭后保持实际显示时长", value.followSpeed, settingsPage) { store.setDanmaku(value.copy(followSpeed = it)) }
            DanmakuToggle("滚动弹幕", "", value.showScroll, settingsPage) { store.setDanmaku(value.copy(showScroll = it)) }
            DanmakuToggle("顶部弹幕", "", value.showTop, settingsPage) { store.setDanmaku(value.copy(showTop = it)) }
            DanmakuToggle("底部弹幕", "", value.showBottom, settingsPage) { store.setDanmaku(value.copy(showBottom = it)) }
            DanmakuToggle("海量弹幕", "密集时允许叠加，每帧最多绘制 256 条", value.massive, settingsPage) { store.setDanmaku(value.copy(massive = it)) }
            DanmakuToggle("相同内容去重", "五秒内相同内容只显示一次", value.deduplicate, settingsPage) { store.setDanmaku(value.copy(deduplicate = it)) }
        }
        DanmakuSettingsGroup("弹幕样式", settingsPage) {
            PlayerSettingSliderRow("文字大小", value.textSize, 10..48, " sp", settingsPage) {
                store.setDanmaku(value.copy(textSize = it))
            }
            PlayerSettingSliderRow("字体字重", value.fontWeight / 100, 1..9, "00", settingsPage) {
                store.setDanmaku(value.copy(fontWeight = it * 100))
            }
            PlayerSettingSliderRow("描边粗细", value.borderSize, 0..5, "", settingsPage) {
                store.setDanmaku(value.copy(borderSize = it))
            }
            PlayerSettingSliderRow("不透明度", value.opacity, 10..100, "%", settingsPage) {
                store.setDanmaku(value.copy(opacity = it))
            }
            DanmakuToggle("彩色弹幕", "关闭后统一显示白色", value.showColor, settingsPage) {
                store.setDanmaku(value.copy(showColor = it))
            }
        }
        DanmakuSettingsGroup("屏蔽与重置", settingsPage) {
            Surface(
                onClick = { shield = true },
                color = if (settingsPage) LocalKiyoriSettingsColors.current.pageBackground else MaterialTheme.colorScheme.surfaceContainerLow,
                shape = KiyoriUiShapes.control,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.Block, null, Modifier.size(20.dp), tint = kiyoriIconColor(Icons.Outlined.Block))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "关键词屏蔽",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "${value.blockedWords.lines().count { it.isNotBlank() }} 条规则 · 支持 /正则/",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (settingsPage) LocalKiyoriSettingsColors.current.secondaryText else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(Icons.Outlined.ChevronRight, null, Modifier.size(20.dp))
                }
            }
            TextButton({ reset = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("恢复默认弹幕设置") }
        }
    }
    if (shield) DanmakuShieldDialog(store, { shield = false })
    if (reset) {
        KiyoriAlertDialog(
            onDismissRequest = { reset = false },
            title = { Text("恢复默认弹幕设置？") },
            text = { Text("恢复显示、样式与来源筛选；保留屏蔽规则、服务地址和加密凭据。") },
            confirmButton = {
                TextButton({
                    store.setDanmaku(PlayerDanmakuSettings(server = value.server, blockedWords = value.blockedWords))
                    reset = false
                }) { Text("恢复默认") }
            },
            dismissButton = { TextButton({ reset = false }) { Text("取消") } },
        )
    }
}

@Composable private fun DanmakuSettingsGroup(title: String, page: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (page) {
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                KiyoriSettingsGroupCard(Modifier.fillMaxWidth()) {
                    Text(
                        title,
                        color = colors.accent,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp).semantics { heading() },
                    )
                    HorizontalDivider(color = colors.divider, thickness = 0.6.dp)
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = content,
                    )
                }
            }
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.padding(start = 4.dp, top = 2.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Surface(shape = KiyoriUiShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
            }
        }
    }
}

@Composable private fun DanmakuToggle(title: String, description: String, checked: Boolean, settingsPage: Boolean, onChange: (Boolean) -> Unit) {
    PlayerSettingToggleRow(title, description, checked, settingsPage, onChange)
}

private class DanmakuCredentialDraft {
    var appId by mutableStateOf("")
    var secret by mutableStateOf("")

    fun clear() {
        appId = ""
        secret = ""
    }
}

@Composable private fun DanmakuServiceSettings(
    value: PlayerDanmakuSettings,
    store: PlayerSettingsStore,
    draft: DanmakuCredentialDraft,
    editing: Boolean,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    var server by rememberSaveable(value.server) { mutableStateOf(value.server.ifBlank { "https://api.dandanplay.net" }) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    Text(
        "兼容服务使用 HTTPS；官方服务需要你为 Kiyori 申请的 AppId / AppSecret，凭据仅加密保存在本机。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    KiyoriOutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), label = { Text("弹幕服务器") }, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium)
    OutlinedButton({
        try {
            val url = server.trim().toHttpUrl()
            require(url.isHttps && url.username.isBlank() && url.password.isBlank())
            store.setDanmaku(store.current.danmaku.copy(server = url.toString().trimEnd('/')))
            message = "服务地址已保存"
        } catch (_: IllegalArgumentException) {
            message = "请输入不含凭据的有效 HTTPS 地址"
        }
    }, Modifier.fillMaxWidth()) { Text("保存服务地址") }
    // 同时隔离底层文本框的编辑状态，避免它们另行注册可恢复副本。
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        KiyoriOutlinedTextField(
            draft.appId, { draft.appId = it }, Modifier.fillMaxWidth(),
            enabled = editing, label = { Text("AppId") }, singleLine = true,
        )
        KiyoriOutlinedTextField(
            draft.secret, { draft.secret = it }, Modifier.fillMaxWidth(),
            enabled = editing, label = { Text("AppSecret") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                try {
                    require(draft.appId.isNotBlank() && draft.secret.isNotBlank())
                    store.setDanmakuCredentials(draft.appId, draft.secret)
                    draft.clear()
                    message = "凭据已加密保存"
                } catch (_: Exception) {
                    message = "凭据保存失败，请核对输入和系统密钥库"
                }
            },
            modifier = Modifier.weight(1f),
            enabled = editing && draft.appId.isNotBlank() && draft.secret.isNotBlank(),
        ) { Text("保存凭据") }
        OutlinedButton(
            onClick = {
                draft.clear()
                try {
                    store.setDanmakuCredentials("", "")
                    message = "已清除本机凭据"
                } catch (_: Exception) {
                    message = "清除凭据失败"
                }
            },
            modifier = Modifier.weight(1f),
            enabled = editing,
        ) { Text("清除凭据") }
    }
    AnimatedVisibility(
        visible = message != null,
        enter = KiyoriMotion.panelEnter(reducedMotion),
        exit = KiyoriMotion.panelExit(reducedMotion),
    ) {
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable private fun DanmakuShieldDialog(store: PlayerSettingsStore, onClose: () -> Unit) {
    val settings by store.state.collectAsState()
    val reducedMotion = rememberKiyoriReducedMotion()
    val rules = settings.danmaku.blockedWords.lines().map(String::trim).filter(String::isNotEmpty).distinct()
    var draft by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val close = { if (draft.isNotBlank()) discard = true else onClose() }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        KiyoriDialogOwnsScrim()
        val mist = kiyoriMistBackdropColors()
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .kiyoriMistBackdrop(mist),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .imePadding(),
            ) {
                com.kiyori.ui.components.KiyoriCompactTopBar(
                    title = "屏蔽规则",
                    onBack = close,
                    backContentDescription = "返回屏蔽设置",
                )
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DanmakuSettingsGroup("添加规则", false) {
                        KiyoriSearchField(
                            draft,
                            { draft = it; error = null },
                            Modifier.fillMaxWidth(),
                            placeholder = "关键词或 /正则表达式/",
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        try {
                                            val next = (rules + draft.trim()).distinct().joinToString("\n")
                                            store.setDanmaku(store.current.danmaku.copy(blockedWords = next))
                                            draft = ""
                                            error = null
                                        } catch (e: IllegalArgumentException) {
                                            error = "规则无效：${e.message}"
                                        }
                                    },
                                    enabled = draft.isNotBlank(),
                                ) { Icon(Icons.Outlined.Add, "添加屏蔽规则", Modifier.size(20.dp)) }
                            },
                        )
                        Text(
                            "包含关键词的弹幕会隐藏；正则用 / / 包裹，保存前验证。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        AnimatedVisibility(
                            visible = error != null,
                            enter = KiyoriMotion.panelEnter(reducedMotion),
                            exit = KiyoriMotion.panelExit(reducedMotion),
                        ) {
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    KiyoriSearchField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "搜索已添加的屏蔽规则")
                    DanmakuSettingsGroup("已添加 · ${rules.size}", false) {
                        val visible = rules.filter { it.contains(query, true) }
                        if (visible.isEmpty()) {
                            Text(
                                if (rules.isEmpty()) "还没有屏蔽规则" else "没有匹配的规则",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        visible.forEachIndexed { index, rule ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(rule, style = MaterialTheme.typography.bodyMedium)
                                    if (rule.startsWith('/') && rule.endsWith('/')) {
                                        Text("正则表达式", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                IconButton({
                                    store.setDanmaku(store.current.danmaku.copy(blockedWords = rules.filterNot { it == rule }.joinToString("\n")))
                                }) { Icon(Icons.Outlined.Close, "删除屏蔽规则 $rule", Modifier.size(18.dp)) }
                            }
                            if (index != visible.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
        BackHandler { close() }
    }
    if (discard) {
        KiyoriAlertDialog(
            onDismissRequest = { discard = false },
            title = { Text("放弃尚未添加的规则？") },
            confirmButton = { TextButton(onClose) { Text("放弃") } },
            dismissButton = { TextButton({ discard = false }) { Text("继续编辑") } },
        )
    }
}
