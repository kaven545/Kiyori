package com.kiyori.ui.engines

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.semantics.Role
import com.kiyori.capability.engines.CodexPermissionPreset
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import com.kiyori.engine.ipc.antigravity.AntigravityQuota
import com.kiyori.integration.ai.accounts.AntigravityAccountOwner
import com.kiyori.integration.ai.accounts.AntigravityOverview
import com.kiyori.integration.ai.engines.AntigravityConnectionPlugin
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.engines.DefaultEnginePreference
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AntigravitySettings(assembly: EngineAssembly, account: AntigravityOverview, onTools: () -> Unit) {
    val repo = assembly.bindingRepository
    val stored by repo.antigravityPreset.collectAsStateWithLifecycle()
    val pref = AntigravityConnectionPlugin.forAccount(stored, account)
    val catalog = account.catalog?.takeIf {
        it.registrationId == account.registrationId && it.grantEpoch == account.grantEpoch
    }
    val scope = rememberCoroutineScope()
    var error by remember(account.registrationId, account.grantEpoch) { mutableStateOf(false) }
    var saving by remember(account.registrationId, account.grantEpoch) { mutableStateOf(false) }
    fun save(change: (DefaultEnginePreference) -> DefaultEnginePreference) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.updateAntigravityPreset {
                        val live = assembly.connectionDirectory.antigravityOwner.overview.value
                        check(live.hasValidSessionIdentity && live.registrationId == account.registrationId &&
                            live.grantEpoch == account.grantEpoch)
                        check(live.catalog == account.catalog && it.revision == stored.revision)
                        change(AntigravityConnectionPlugin.forAccount(it, live))
                    }
                }
                error = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            } finally {
                saving = false
            }
        }
    }
    val model = catalog?.models?.firstOrNull { it.value == pref.modelId }
    val levels = catalog?.levelsFor(model?.value).orEmpty()
    val permission = CodexPermissionPreset.parse(pref.permissionPreset)
    var permissions by remember(account.registrationId, account.grantEpoch) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        key(account.registrationId, account.grantEpoch, catalog) {
            AntigravityPreferencePicker("默认模型", pref.modelId,
                listOf(null to "按目录排序") + catalog?.models.orEmpty().map { it.value to it.displayName },
                !saving && !account.catalogLoading && account.hasUsableCatalog) { selected ->
                save { it.copy(modelId = selected, effortId = null) }
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
                thickness = KiyoriSurfaceTokens.outlineWidth,
            )
            if (levels.isNotEmpty()) {
                AntigravityPreferencePicker("思考强度", pref.effortId,
                    listOf(null to "由模型决定") + levels.map { it.value to it.displayName },
                    !saving && !account.catalogLoading) { level -> save { it.copy(effortId = level) } }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                    thickness = KiyoriSurfaceTokens.outlineWidth,
                )
            }
        }
        SettingLink("默认权限", antigravityPermissionTitle(permission), !saving,
            warning = permission == CodexPermissionPreset.FULL_ACCESS) { permissions = true }
        if (permission == CodexPermissionPreset.AUTO_REVIEW && catalog?.supportsAuto != true) {
            Text("当前目录未确认自动审查能力，发送前将由运行时校验。", Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (error) Text("设置未保存，请重新选择。", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error)
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
            thickness = KiyoriSurfaceTokens.outlineWidth,
        )
        SettingLink("Kiyori 工具连接", if (pref.connectionEnabled) "已启用" else "未启用", !saving, onClick = onTools)
    }
    if (permissions) {
        PermissionPolicyDrawer(
            agy = true, forDefaults = true, canAuto = catalog?.supportsAuto == true, activePreset = permission,
            editable = !saving, blockMessage = "正在保存设置…", onDismiss = { permissions = false },
        ) { selected, dismiss ->
            save { it.copy(permissionPreset = selected.id) }
            dismiss()
        }
    }
}

@Composable
private fun SettingLink(
    label: String, value: String, enabled: Boolean, warning: Boolean = false, onClick: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(0.42f), style = MaterialTheme.typography.bodyLarge)
        Text(value, Modifier.weight(0.58f), style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun AntigravityPreferencePicker(
    label: String, selected: String?, options: List<Pair<String?, String>>,
    enabled: Boolean, select: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    SettingLink(label, options.firstOrNull { it.first == selected }?.second ?: "已不可用", enabled) { open = true }
    if (open) KiyoriModalBottomDrawer(onDismissRequest = { open = false }) { dismiss ->
        KiyoriDrawerScaffold(title = label, onClose = dismiss, compact = true) {
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                options.forEach { (id, title) ->
                    val checked = selected == id
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .selectable(checked, enabled = enabled, role = Role.RadioButton) {
                            if (!checked) select(id)
                            dismiss()
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RadioButton(checked, onClick = null, enabled = enabled)
                        Text(title, style = MaterialTheme.typography.bodyLarge,
                            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
internal fun AntigravityQuotaPanel(owner: AntigravityAccountOwner, registration: String?, epoch: Long, busy: Boolean) {
    key(registration, epoch) {
        val account by owner.overview.collectAsStateWithLifecycle()
        val latest by owner.lastQuota.collectAsStateWithLifecycle()
        val valid = account.hasValidSessionIdentity && account.registrationId == registration && account.grantEpoch == epoch
        val snapshot = latest?.takeIf { valid && it.registration == registration && it.epoch == epoch }
        val rows = snapshot?.rows.orEmpty()
        val updated = snapshot?.observedAt
        var refresh by remember { mutableIntStateOf(0) }
        var consumed by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val percentage = remember { NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 } }
        val time = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneId.systemDefault()) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val ready = valid && !account.catalogLoading
        var wasRunning by remember { mutableStateOf(false) }
        LaunchedEffect(lifecycle, refresh, busy, ready) {
            if (!ready || registration.isNullOrBlank()) return@LaunchedEffect
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                do {
                    val force = consumed != refresh || (wasRunning && !busy)
                    wasRunning = busy
                    consumed = refresh
                    loading = true
                    error = null
                    try {
                        val result = owner.readQuota(registration, epoch, force)
                        if (result.rows.isEmpty()) error = "账号未提供分组额度。"
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (e: Exception) {
                        error = when (e.message) {
                            "COMPONENT_REQUIRED" -> "请更新 Antigravity 配套组件后重试。"
                            "IDENTITY_EPOCH_MISMATCH" -> "此对话绑定的 Google 登录已失效。"
                            "RUNTIME_BUSY" -> "组件暂时忙碌。若对话期间无法刷新，请更新配套组件。"
                            else -> "刷新失败，请检查网络和登录状态。"
                        }
                    } finally {
                        loading = false
                    }
                    if (busy) delay(60_000L)
                } while (busy)
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("账号剩余额度", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(enabled = ready && !loading, onClick = { refresh++ }) {
                    Text(if (loading) "刷新中…" else "刷新")
                }
            }
            if (loading && rows.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
            val notice = when {
                !valid -> "请先核对当前对话绑定的 Google 账号。"
                account.catalogLoading -> "正在读取模型目录…"
                error != null -> error
                busy -> "对话期间每分钟检查一次，结束后再次刷新。"
                else -> null
            }
            if (notice != null) Text(notice, style = MaterialTheme.typography.bodySmall)
            rows.groupBy { it.group }.forEach { (group, limits) ->
                Text(when (group.lowercase()) {
                    "gemini models" -> "Gemini 模型"
                    "claude and gpt models" -> "Claude 与 GPT 模型"
                    else -> group
                }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                limits.sortedBy { it.window != "5h" }.forEach { limit ->
                    val window = when (limit.window.lowercase()) {
                        "5h" -> "5 小时额度"
                        "weekly" -> "每周额度"
                        else -> limit.name.ifBlank { limit.window }
                    }
                    val fraction = limit.remaining
                    val remaining = when {
                        limit.disabled -> "已停用"
                        fraction != null -> percentage.format(fraction)
                        else -> "剩余 ${limit.amount} 次"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(window, style = MaterialTheme.typography.bodyMedium)
                            limit.reset?.let { runCatching { time.format(Instant.parse(it)) }.getOrNull() }?.let {
                                Text(
                                    "$it 重置",
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(remaining, style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelLarge))
                    }
                    if (fraction != null && !limit.disabled) {
                        LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            updated?.let { Text("更新于 ${time.format(it)} · 本地时间", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
