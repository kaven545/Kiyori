package com.kiyori.app.shell

import android.text.format.Formatter
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Cookie
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.BrowserCredentialVault
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionHistoryEntryKey
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.WebSessionSearchRecord
import com.ai.assistance.operit.core.tools.defaultTool.websession.browser.entryKey
import com.kiyori.app.ai.shell.KiyoriCacheSweeper
import com.kiyori.app.ai.shell.KiyoriCleanupCategory
import com.kiyori.app.ai.shell.KiyoriCleanupOutcome
import com.kiyori.app.ai.shell.kiyoriDefaultCleanupSelection
import com.kiyori.app.ai.shell.summarizeKiyoriCleanup
import com.kiyori.data.preferences.SettingsSearchHistoryStore
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveKiyoriIconColors
import com.kiyori.feature.documents.DocumentWorkspace
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.browser.browser.WebSessionHistoryStore
import com.kiyori.runtime.player.MusicWorkspace
import com.kiyori.runtime.tools.builtin.standard.CookiePrivacyManager
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CLEANUP_TAG = "DataCleanup"

/** 仅在确认弹窗存活期间持有，不进入 savedInstanceState。类别和浏览器记录均在打开时冻结。 */
internal data class KiyoriCleanupRequest(
    val categories: List<KiyoriCleanupCategory>,
    val visits: Set<WebSessionHistoryEntryKey>,
    val searches: Set<WebSessionSearchRecord>,
) {
    fun stillAvailable(available: List<KiyoriCleanupCategory>): Boolean =
        categories.isNotEmpty() && available.containsAll(categories)
}

/**
 * 负一屏“清理”页：集中管理本机缓存、浏览痕迹与网站登录数据。
 *
 * 每个类别都直接调用其唯一 owner 的清除接口（历史库、搜索库、文档/音乐工作区、Cookie、密码保险库），
 * 页面只负责选择、确认与结果汇总，不复制任何记录。
 */
@Composable
internal fun KiyoriDataCleanupPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val historyStore = remember(appContext) { WebSessionHistoryStore.getInstance(appContext) }
    val settingsSearchStore = remember(appContext) { SettingsSearchHistoryStore(appContext) }
    val vault = remember(appContext) { BrowserCredentialVault.getInstance(appContext) }
    val documents = remember(appContext) { DocumentWorkspace.getInstance(appContext) }
    val music = remember(appContext) { MusicWorkspace.getInstance(appContext) }
    val sweeper = remember { KiyoriCacheSweeper() }
    LaunchedEffect(documents) { documents.prepareSettings() }

    val webHistory by historyStore.historySnapshotFlow.collectAsState(initial = emptyList())
    val webSearches by historyStore.searchSnapshotFlow.collectAsState(initial = emptyList())
    // 浏览器损坏时保留原值。设置搜索仍遵循设置模块自己的显式清理规则。
    val settingsSearchCountResult by remember(settingsSearchStore) {
        settingsSearchStore.history.map { Result.success(it.size) }.catch { emit(Result.failure(it)) }
    }.collectAsState(initial = null)
    val settingsSearchCount = settingsSearchCountResult?.getOrNull()
    val vaultState by vault.state.collectAsState()
    val miniAppHistoryCount = documents.recent.count { !it.historyRemoved } + music.history.size
    val searchCount = webSearches?.let { rows ->
        settingsSearchCount?.let { rows.size + it + music.searches.size }
    }

    var cacheRefresh by remember { mutableIntStateOf(0) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(cacheRefresh) {
        cacheBytes = withContext(Dispatchers.IO) { sweeper.measure(cacheRoots(appContext)) }
    }

    var selectedNames by rememberSaveable {
        mutableStateOf(kiyoriDefaultCleanupSelection.map { it.name })
    }
    val selected = selectedNames.mapNotNullTo(linkedSetOf()) { name -> KiyoriCleanupCategory.entries.firstOrNull { it.name == name } }
    var confirming by remember { mutableStateOf<KiyoriCleanupRequest?>(null) }
    var running by remember { mutableStateOf(false) }
    var lastOutcomes by remember { mutableStateOf<List<KiyoriCleanupOutcome>?>(null) }

    fun available(category: KiyoriCleanupCategory): Boolean = when (category) {
        KiyoriCleanupCategory.CACHE -> (cacheBytes ?: 0L) > 0L
        KiyoriCleanupCategory.WEB_HISTORY -> !webHistory.isNullOrEmpty()
        KiyoriCleanupCategory.MINI_APP_HISTORY -> miniAppHistoryCount > 0
        KiyoriCleanupCategory.SEARCH_HISTORY ->
            webSearches != null && settingsSearchCountResult != null &&
                ((searchCount ?: 0) > 0 || settingsSearchCountResult?.isFailure == true)
        // Cookie 数量无法廉价读取，始终允许清除。
        KiyoriCleanupCategory.COOKIES -> true
        KiyoriCleanupCategory.PASSWORDS -> vaultState.isAvailable && vaultState.credentials.isNotEmpty()
    }
    val actionable = selected.filter(::available)

    fun toggle(category: KiyoriCleanupCategory) {
        selectedNames = if (category in selected) selectedNames - category.name else selectedNames + category.name
    }

    suspend fun clear(category: KiyoriCleanupCategory, request: KiyoriCleanupRequest): KiyoriCleanupOutcome = try {
        when (category) {
            KiyoriCleanupCategory.CACHE -> {
                val freed = withContext(Dispatchers.IO) { sweeper.sweep(cacheRoots(appContext), System.currentTimeMillis()) }
                // WebView 磁盘缓存由 Chromium 自己维护索引，只能经 WebView 接口清除；临时实例用完立即销毁。
                withContext(Dispatchers.Main) { WebView(context).apply { clearCache(true); destroy() } }
                KiyoriCleanupOutcome(category, true, Formatter.formatShortFileSize(context, freed))
            }
            KiyoriCleanupCategory.WEB_HISTORY -> {
                val count = historyStore.removeHistorySnapshot(request.visits)
                KiyoriCleanupOutcome(category, true, "$count 条")
            }
            KiyoriCleanupCategory.MINI_APP_HISTORY -> withContext(Dispatchers.Main) {
                val count = miniAppHistoryCount
                // 收藏的文档只隐藏历史行而保留收藏；音乐收藏位于独立列表，不受影响。
                documents.removeHistoryRecords(documents.recent.filter { !it.historyRemoved })
                music.clearHistory()
                val remaining = documents.recent.count { !it.historyRemoved } + music.history.size
                if (remaining == 0) KiyoriCleanupOutcome(category, true, "$count 条")
                else KiyoriCleanupOutcome(category, false, music.error ?: documents.settingsError ?: "资料仍在读取，请稍后重试")
            }
            KiyoriCleanupCategory.SEARCH_HISTORY -> {
                // 音乐与设置沿用各自的清理接口。浏览器只提交确认时的精确记录。
                val count = settingsSearchCount?.let { it + music.searches.size }
                val removed = historyStore.removeSearchSnapshot(request.searches)
                settingsSearchStore.clear()
                withContext(Dispatchers.Main) { music.clearSearches() }
                if (music.searches.isEmpty()) KiyoriCleanupOutcome(category, true, count?.let { "${it + removed} 条" } ?: "原记录数量未知")
                else KiyoriCleanupOutcome(category, false, music.error ?: "音乐搜索记录未清除")
            }
            KiyoriCleanupCategory.COOKIES -> {
                CookiePrivacyManager.clearAllCookies()
                withContext(Dispatchers.Main) {
                    // 多数网站把登录令牌放在 localStorage / IndexedDB，只清 Cookie 仍会保持登录。
                    WebStorage.getInstance().deleteAllData()
                    WebViewDatabase.getInstance(context).clearHttpAuthUsernamePassword()
                }
                KiyoriCleanupOutcome(category, true)
            }
            KiyoriCleanupCategory.PASSWORDS -> KiyoriCleanupOutcome(category, true, "${vault.clearAll()} 个")
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        KiyoriLogger.e(CLEANUP_TAG, "清理 ${category.name} 失败：${error.javaClass.simpleName}")
        KiyoriCleanupOutcome(category, false, "请重试")
    }

    fun runCleanup(request: KiyoriCleanupRequest) {
        if (!request.stillAvailable(actionable) || running) return
        running = true
        lastOutcomes = null
        scope.launch {
            try {
                val outcomes = request.categories.map { clear(it, request) }
                lastOutcomes = outcomes
                feedback.show(summarizeKiyoriCleanup(outcomes))
            } finally {
                running = false
                cacheRefresh++
            }
        }
    }

    // 始终注册：清理进行中必须吞掉 Back，否则 Shell 的返回处理会在半途关闭页面。
    BackHandler { if (!running) onBack() }

    KiyoriCollapsingSettingsPage(title = "清理", onBack = { if (!running) onBack() }, modifier = modifier,
        snackbarHostState = feedback.hostState) {
        item {
            KiyoriCleanupSummaryCard(
                cacheText = cacheBytes?.let { Formatter.formatShortFileSize(context, it) } ?: "计算中…",
                selectedCount = actionable.size,
                running = running,
                onClean = {
                    val categories = actionable.toList()
                    confirming = KiyoriCleanupRequest(
                        categories,
                        visits = if (KiyoriCleanupCategory.WEB_HISTORY in categories) {
                            webHistory.orEmpty().mapTo(hashSetOf()) { it.entryKey() }
                        } else emptySet(),
                        searches = if (KiyoriCleanupCategory.SEARCH_HISTORY in categories) {
                            webSearches.orEmpty().toSet()
                        } else emptySet(),
                    )
                },
            )
        }
        lastOutcomes?.let { outcomes -> item {
            KiyoriSettingsSection(title = "最近清理结果", footer = summarizeKiyoriCleanup(outcomes)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    outcomes.forEach { outcome ->
                        Text("${outcome.category.title} · ${if (outcome.succeeded) "已清理" else "失败"}" +
                            outcome.detail?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodyMedium),
                            color = if (outcome.succeeded) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    }
                }
            }
        } }
        item {
            KiyoriSettingsSection(title = "存储空间", footer = "保留下载文件、文档、对话与 5 分钟内仍在使用的临时文件；扩展运行缓存由各模块自行回收。") {
                KiyoriCleanupRow(
                    category = KiyoriCleanupCategory.CACHE,
                    icon = Icons.Rounded.CleaningServices,
                    role = KiyoriIconRole.DOWNLOAD,
                    description = "临时文件、网页缓存与预览缩略图",
                    value = cacheBytes?.let { Formatter.formatShortFileSize(context, it) },
                    checked = KiyoriCleanupCategory.CACHE in selected,
                    enabled = !running && available(KiyoriCleanupCategory.CACHE),
                    onToggle = ::toggle,
                )
            }
        }
        item {
            KiyoriSettingsSection(title = "浏览痕迹", footer = "收藏、书签与下载记录不受影响。") {
                KiyoriCleanupRow(
                    category = KiyoriCleanupCategory.WEB_HISTORY,
                    icon = Icons.Rounded.History,
                    role = KiyoriIconRole.BROWSER,
                    description = "浏览器访问过的网页与在线播放记录",
                    value = webHistory?.let { "${it.size} 条" } ?: "读取失败，已保留",
                    checked = KiyoriCleanupCategory.WEB_HISTORY in selected,
                    enabled = !running && available(KiyoriCleanupCategory.WEB_HISTORY),
                    onToggle = ::toggle,
                )
                KiyoriSettingsRowDivider(hasLeadingIcon = true)
                KiyoriCleanupRow(
                    category = KiyoriCleanupCategory.MINI_APP_HISTORY,
                    icon = Icons.Rounded.Apps,
                    role = KiyoriIconRole.EXTENSION,
                    description = "文档最近打开与音乐播放记录",
                    value = "$miniAppHistoryCount 条",
                    checked = KiyoriCleanupCategory.MINI_APP_HISTORY in selected,
                    enabled = !running && available(KiyoriCleanupCategory.MINI_APP_HISTORY),
                    onToggle = ::toggle,
                )
                KiyoriSettingsRowDivider(hasLeadingIcon = true)
                KiyoriCleanupRow(
                    category = KiyoriCleanupCategory.SEARCH_HISTORY,
                    icon = Icons.AutoMirrored.Rounded.ManageSearch,
                    role = KiyoriIconRole.LINK,
                    description = when {
                        webSearches == null -> "浏览器搜索记录读取失败，本次不清理搜索记录"
                        settingsSearchCountResult?.isFailure == true -> "设置搜索记录读取失败，仍可主动清除"
                        else -> "网页搜索、设置搜索与音乐搜索记录"
                    },
                    value = when {
                        webSearches == null || settingsSearchCountResult?.isFailure == true -> "部分数量未知"
                        searchCount == null -> "读取中…"
                        else -> "$searchCount 条"
                    },
                    checked = KiyoriCleanupCategory.SEARCH_HISTORY in selected,
                    enabled = !running && available(KiyoriCleanupCategory.SEARCH_HISTORY),
                    onToggle = ::toggle,
                )
            }
        }
        item {
            KiyoriSettingsSection(title = "账号与登录", footer = "清除后网站需要重新登录；密码删除后无法恢复。应用内的 GitHub、哔哩哔哩等产品账号不受影响。") {
                KiyoriCleanupRow(
                    category = KiyoriCleanupCategory.COOKIES,
                    icon = Icons.Rounded.Cookie,
                    role = KiyoriIconRole.WARNING,
                    description = "网站 Cookie、本地存储与 HTTP 认证",
                    value = null,
                    checked = KiyoriCleanupCategory.COOKIES in selected,
                    enabled = !running,
                    onToggle = ::toggle,
                )
                KiyoriSettingsRowDivider(hasLeadingIcon = true)
                KiyoriCleanupRow(
                    category = KiyoriCleanupCategory.PASSWORDS,
                    icon = Icons.Rounded.Key,
                    role = KiyoriIconRole.DANGER,
                    description = vaultState.errorMessage ?: if (vaultState.isLoading) "正在读取密码保险库…" else "浏览器保存的网站账号与密码",
                    value = if (vaultState.isAvailable) "${vaultState.credentials.size} 个" else null,
                    checked = KiyoriCleanupCategory.PASSWORDS in selected,
                    enabled = !running && available(KiyoriCleanupCategory.PASSWORDS),
                    onToggle = ::toggle,
                )
            }
        }
        item { Spacer(Modifier.heightIn(min = 24.dp)) }
    }

    confirming?.let { request ->
        val sensitive = request.categories.filter { it.sensitive }
        val ready = request.stillAvailable(actionable)
        KiyoriConfirmDialog(
            onDismiss = { confirming = null },
            title = "清理所选数据？",
            message = request.categories.joinToString("、") { item ->
                if (item == KiyoriCleanupCategory.WEB_HISTORY) "${item.title}（${request.visits.size} 条）" else item.title
            },
            destructive = sensitive.isNotEmpty(),
            confirmEnabled = ready && !running,
            confirmText = "清理",
            onConfirm = {
                confirming = null
                runCleanup(request)
            },
            extraContent = {
                if (!ready) Text("所选项目已变化，请取消后重新选择", color = MaterialTheme.colorScheme.error)
                if (sensitive.isNotEmpty()) Text(
                    "${sensitive.joinToString("、") { it.title }}清除后无法恢复，网站需要重新登录。",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            },
        )
    }
}

private fun cacheRoots(context: android.content.Context): List<java.io.File> =
    listOfNotNull(context.cacheDir, context.externalCacheDir)

@Composable
private fun KiyoriCleanupSummaryCard(
    cacheText: String,
    selectedCount: Int,
    running: Boolean,
    onClean: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    KiyoriSettingsSection {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp)) {
            Text("可释放缓存", style = MaterialTheme.typography.bodyMedium, color = colors.secondaryText)
            Text(
                cacheText,
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.headlineMedium),
                fontWeight = FontWeight.Bold,
                color = colors.primaryText,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                if (selectedCount == 0) "未选择可清理的项目" else "已选择 $selectedCount 项",
                style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall),
                color = colors.secondaryText,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.size(16.dp))
            Button(
                onClick = onClean,
                enabled = selectedCount > 0 && !running,
                shape = KiyoriUiShapes.control,
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.accentContent),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                if (running) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accentContent)
                    Spacer(Modifier.width(10.dp))
                    Text("正在清理…")
                } else {
                    Text("清理所选项目", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun KiyoriCleanupRow(
    category: KiyoriCleanupCategory,
    icon: ImageVector,
    role: KiyoriIconRole,
    description: String,
    value: String?,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (KiyoriCleanupCategory) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle(category) })
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.alpha(if (enabled) 1f else 0.5f)) {
            KiyoriSemanticIconBadge(
                imageVector = icon,
                tone = KiyoriSemanticTone.BLUE,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
                shape = androidx.compose.foundation.shape.CircleShape,
                colorsOverride = resolveKiyoriIconColors(role, MaterialTheme.colorScheme.background.luminance() < 0.5f),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                category.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) colors.primaryText else colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        value?.let {
            Text(it, style = KiyoriTextStyles.tabular(MaterialTheme.typography.bodySmall), color = colors.secondaryText, modifier = Modifier.padding(start = 8.dp))
        }
        Checkbox(
            checked = checked && enabled,
            onCheckedChange = null,
            enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = colors.accent, checkmarkColor = colors.accentContent),
            modifier = Modifier.padding(start = 4.dp).size(40.dp),
        )
    }
}
