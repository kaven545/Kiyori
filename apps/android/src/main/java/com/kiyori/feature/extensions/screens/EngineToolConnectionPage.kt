package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.components.LocalKiyoriEmbeddedSettingsNavigation
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.engines.CodexConnectionPlugin
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Decluttered Codex Host Tool Connection page.
 *
 * Strictly owns ONLY the Kiyori host-tool bridge toggles for Codex:
 * - Master bridge switch ("连接 Kiyori 工具")
 * - Per-category host tool permission switches
 * - Link to global Tool Permissions
 *
 * Account logins live exclusively in "我的账号 → OpenAI → Codex";
 * Codex native web search & native image generation live exclusively in "智能体运行时 → Codex".
 */
@Composable
internal fun EngineToolConnectionPage(
    onOpenToolPermissions: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onOpenAccount: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val navigation = LocalKiyoriEmbeddedSettingsNavigation.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val assembly = remember(context) { EngineAssembly.getInstance(context) }
    val pref by assembly.bindingRepository.codexPreset.collectAsStateWithLifecycle()

    var error by remember { mutableStateOf<String?>(null) }
    val enabled = pref.connectionEnabled
    val groups = CodexConnectionPlugin.expanded(pref.tools)

    fun save(transform: (DefaultEnginePreference) -> DefaultEnginePreference) {
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    assembly.bindingRepository.updateCodexPreset { old ->
                        transform(old.copy(tools = CodexConnectionPlugin.expanded(old.tools)))
                            .copy(toolsExplicitlyConfigured = true)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                error = "设置未保存，请重试。"
            }
        }
    }

    KiyoriCollapsingSettingsPage(
        title = stringResource(R.string.codex_connection_title),
        onBack = navigation.onClick,
        navigationIcon = navigation.icon,
        modifier = modifier,
    ) {
        item(key = "bridge_status") {
            ConnectionCard(
                title = "宿主工具桥接",
                subtitle = "关闭后仅暂停向 Codex 开放 Kiyori 宿主工具，不影响 Codex 原生联网搜索和原生图片生成。",
                icon = Icons.Outlined.Extension,
                tone = KiyoriSemanticTone.BLUE,
            ) {
                ConnectionSwitch(
                    label = "连接 Kiyori 工具",
                    detail = if (enabled) "已启用 · 仅向已授权的 Codex 会话开放所选类别" else "已暂停 · 账号与设置均保留",
                    checked = enabled,
                ) { on ->
                    save { it.copy(connectionEnabled = on) }
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        item(key = "host_tool_categories") {
            ConnectionCard(
                title = "允许 Codex 调用的宿主能力",
                subtitle = "关闭立即限制后续调用；新增类别仅对新建 Codex 对话生效。",
                icon = Icons.Outlined.Security,
                tone = KiyoriSemanticTone.ORANGE,
            ) {
                listOf(
                    Triple("files", "文件与工作区", "读取文件、分段写入、提出补丁并保留撤销记录"),
                    Triple("terminal", "终端", "在内置 Ubuntu 环境执行受控命令"),
                    Triple("plan", "任务计划", "同步目标与任务进度"),
                    Triple("memory", "记忆库", "查询和保存当前空间的记忆"),
                    Triple("web_open", "读取指定网页", "通过共享浏览器打开指定网址"),
                    Triple("extensions", "调用其他扩展", "仅暴露已启用且有权限的工具与扩展"),
                ).forEach { (id, label, detail) ->
                    ConnectionSwitch(
                        label = label,
                        detail = detail,
                        checked = id in groups,
                        enabled = enabled,
                    ) { on ->
                        save { it.copy(tools = if (on) it.tools + id else it.tools - id) }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                OutlinedButton(
                    onClick = onOpenToolPermissions,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text("管理全局工具权限")
                }
            }
        }
    }
}

@Composable
private fun ConnectionSwitch(
    label: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    toggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toggleable(checked, enabled, Role.Switch, onValueChange = toggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val colors = MaterialTheme.colorScheme
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant,
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun ConnectionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tone: KiyoriSemanticTone,
    content: @Composable () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = KiyoriUiShapes.card,
        color = colors.cardBackground,
        border = BorderStroke(0.6.dp, colors.divider),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = icon,
                    tone = tone,
                    contentDescription = null,
                    containerSize = 40.dp,
                    iconSize = 22.dp,
                    toneIsAuthoritative = true,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
            }
            content()
        }
    }
}
