package com.kiyori.ui.engines

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
    val catalog = account.catalog
    val scope = rememberCoroutineScope()
    var error by remember(account.registrationId, account.grantEpoch) { mutableStateOf(false) }
    fun save(change: (DefaultEnginePreference) -> DefaultEnginePreference) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    repo.updateAntigravityPreset {
                        val live = assembly.connectionDirectory.antigravityOwner.overview.value
                        check(live.hasValidSessionIdentity && live.registrationId == account.registrationId &&
                            live.grantEpoch == account.grantEpoch)
                        change(AntigravityConnectionPlugin.forAccount(it, live))
                    }
                }
                error = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = true
            }
        }
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("新对话偏好", style = MaterialTheme.typography.titleMedium)
        Text("首选模型排在列表顶部。原生联网搜索和图片生成由 Antigravity 提供，可能消耗账号额度。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val model = catalog?.models?.firstOrNull { it.value == pref.modelId }
        ChoiceMenu("首选模型", model?.displayName ?: if (pref.modelId == null) "按目录排序" else "已不可用",
            listOf(null to "按目录排序") + catalog?.models.orEmpty().map { it.value to it.displayName }) { selected ->
            save { it.copy(modelId = selected, effortId = null) }
        }
        val levels = catalog?.levelsFor(model?.value).orEmpty()
        if (levels.isNotEmpty()) {
            ChoiceMenu("思考强度", levels.firstOrNull { it.value == pref.effortId }?.displayName ?: "由模型决定",
                listOf(null to "由模型决定") + levels.map { it.value to it.displayName }) { level ->
                save { it.copy(effortId = level) }
            }
        }
        val automatic = pref.permissionPreset == "auto_review"
        ChoiceMenu("默认权限", if (automatic) "自动" else "请求人工审查", buildList {
            add("ask" to "请求人工审查")
            if (catalog?.supportsAuto == true) add("auto_review" to "自动")
        }) { mode -> save { it.copy(permissionPreset = requireNotNull(mode)) } }
        Text(if (catalog?.supportsAuto == true) "无限制仅可在单个对话中确认启用。"
            else "当前目录未提供自动模式。可在对话中单独确认启用无限制。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (error) Text("偏好未保存，请重试。", color = MaterialTheme.colorScheme.error)
        HorizontalDivider()
        TextButton(onClick = onTools, modifier = Modifier.fillMaxWidth()) {
            Text("Antigravity 工具连接 · " + if (pref.connectionEnabled) "已启用" else "未启用")
        }
    }
}

@Composable
private fun ChoiceMenu(label: String, value: String, options: List<Pair<String?, String>>, select: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(label, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurface)
            Text(value, Modifier.weight(0.6f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (key, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { open = false; select(key) })
            }
        }
    }
}

@Composable
internal fun AntigravityQuotaPanel(owner: AntigravityAccountOwner, registration: String?, epoch: Long, busy: Boolean) {
    key(registration, epoch) {
        var rows by remember { mutableStateOf(emptyList<AntigravityQuota>()) }
        var refresh by remember { mutableIntStateOf(0) }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var updated by remember { mutableStateOf<Instant?>(null) }
        val time = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault()) }
        LaunchedEffect(refresh, busy) {
            if (registration.isNullOrBlank() || epoch <= 0 || busy) return@LaunchedEffect
            loading = true
            error = null
            try {
                val snapshot = owner.readQuota(registration, epoch, force = refresh > 0)
                rows = snapshot.rows
                updated = snapshot.observedAt
                if (rows.isEmpty()) error = "当前账号未返回分组额度。"
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                rows = emptyList()
                updated = null
                error = when (e.message) {
                    "COMPONENT_REQUIRED" -> "请更新 Antigravity 配套组件后重试。"
                    "IDENTITY_EPOCH_MISMATCH" -> "此对话绑定的 Google 登录已失效。"
                    "RUNTIME_BUSY" -> "组件正在执行任务，结束后可刷新。"
                    else -> "暂时无法读取额度，请检查网络和登录状态后重试。"
                }
            } finally {
                loading = false
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("账号剩余额度", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(enabled = !busy && !loading && !registration.isNullOrBlank(), onClick = { refresh++ }) {
                    Text("刷新")
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            val notice = when {
                registration.isNullOrBlank() || epoch <= 0 -> "请先核对当前对话绑定的 Google 账号。"
                busy -> "任务结束后自动更新额度。"
                else -> error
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
                        fraction != null -> NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }.format(fraction)
                        else -> "剩余 ${limit.amount} 次"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(window, style = MaterialTheme.typography.bodyMedium)
                            limit.reset?.let { runCatching { time.format(Instant.parse(it)) }.getOrNull() }?.let {
                                Text("$it 重置", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(remaining, style = MaterialTheme.typography.labelLarge)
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
