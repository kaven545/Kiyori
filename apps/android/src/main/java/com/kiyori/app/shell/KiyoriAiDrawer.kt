package com.kiyori.app.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.app.ai.navigation.NavigationSurface
import com.kiyori.data.repository.WorkflowRepository
import com.kiyori.design.theme.KIYORI_DRAWER_HEADER_TOP_SPACING_DP
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.rememberKiyoriUiTokens
import com.kiyori.feature.toolbox.buildToolboxCatalog
import com.kiyori.feature.toolbox.AiDrawerToolShortcuts
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriDrawerFooter
import com.kiyori.ui.components.KiyoriDrawerNavigationRow
import com.kiyori.ui.components.KiyoriDrawerQuickAction
import com.kiyori.ui.components.KiyoriDrawerStatusHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext

private val AI_DRAWER_PLUGIN_TONES =
    listOf(
        KiyoriSemanticTone.PURPLE,
        KiyoriSemanticTone.CYAN,
        KiyoriSemanticTone.ORANGE,
        KiyoriSemanticTone.PINK,
    )

@Composable
internal fun KiyoriModalAiDrawer(
    isOpen: Boolean,
    selectedEntryId: String?,
    navigationEntries: List<NavigationEntrySpec>,
    isNetworkAvailable: Boolean,
    networkType: String,
    onDismiss: () -> Unit,
    onClose: () -> Unit,
    onEntrySelected: (NavigationEntrySpec) -> Unit,
    onOpenDocument: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenWeather: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    com.kiyori.ui.components.KiyoriModalSideDrawer(isOpen, onDismiss, modifier) {
        KiyoriAiDrawerContent(
            isOpen, selectedEntryId, navigationEntries, isNetworkAvailable, networkType,
            onEntrySelected, onOpenDocument, onOpenMusic, onOpenWeather, onDismiss, onClose,
        )
    }
}

@Composable
private fun KiyoriAiDrawerContent(
    isOpen: Boolean,
    selectedEntryId: String?,
    navigationEntries: List<NavigationEntrySpec>,
    isNetworkAvailable: Boolean,
    networkType: String,
    onEntrySelected: (NavigationEntrySpec) -> Unit,
    onOpenDocument: () -> Unit,
    onOpenMusic: () -> Unit,
    onOpenWeather: () -> Unit,
    onCollapse: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val uiTokens = rememberKiyoriUiTokens()
    val navigationModel =
        checkNotNull(LocalAppNavigationModel.current) {
            "Kiyori AI drawer requires the AppNavigationModel provider"
        }
    val quickActionEntries =
        navigationEntries.filter { entry ->
            entry.surface == NavigationSurface.MAIN_SIDEBAR_TOOLS
        }
    val aiEntries =
        navigationEntries.filter { entry ->
            entry.surface == NavigationSurface.MAIN_SIDEBAR_AI
        }
    val pluginEntries =
        navigationEntries.filter { entry ->
            entry.surface == NavigationSurface.MAIN_SIDEBAR_PLUGINS
        }
    val settingsEntry =
        navigationEntries.single { entry -> entry.entryId == "main.settings" }
    val packageManager =
        remember(context) {
            PackageManager.getInstance(context, AIToolHandler.getInstance(context))
        }
    val workflowRepository = remember(context) { WorkflowRepository(context) }
    val toolboxEntryCount =
        remember(navigationModel) {
            countKiyoriAiDrawerToolboxEntries(navigationModel.navigationEntries)
        }
    val activePackageCount by
        produceState<Int?>(initialValue = null, isOpen) {
            if (isOpen) {
                value = withContext(Dispatchers.IO) { packageManager.getEnabledPackageNames().size }
            }
        }
    val workflowCount by
        produceState<Int?>(initialValue = null, isOpen) {
            if (isOpen) {
                value =
                    withContext(Dispatchers.IO) {
                        workflowRepository.getAllWorkflows()
                            .onFailure { error ->
                                android.util.Log.w(
                                    "KiyoriAiDrawer",
                                    "Failed to load workflow count for AI drawer",
                                    error,
                                )
                            }
                            .getOrElse { emptyList() }
                            .size
                    }
            }
        }
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                    ),
                )
                .padding(end = 8.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            Spacer(modifier = Modifier.height(KIYORI_DRAWER_HEADER_TOP_SPACING_DP.dp))
            KiyoriDrawerStatusHeader(
                section = stringResource(R.string.kiyori_ai_settings_title),
                isNetworkAvailable = isNetworkAvailable,
                networkType = networkType,
            )
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                quickActionEntries.forEach { entry ->
                    val badgeText =
                        when (entry.entryId) {
                            "main.packages" -> activePackageCount?.toString() ?: "..."
                            "main.toolbox" -> toolboxEntryCount.toString()
                            "main.workflow" -> workflowCount?.toString() ?: "..."
                            else -> error("Unexpected AI drawer quick action ${entry.entryId}")
                        }
                    KiyoriDrawerQuickAction(
                        modifier = Modifier.weight(1f),
                        icon = entry.icon,
                        tone = resolveKiyoriAiDrawerTone(entry),
                        toneIsAuthoritative = entry.entryId == "main.packages",
                        label = entry.title,
                        badgeText = badgeText,
                        selected = selectedEntryId == entry.entryId,
                        enabled = isOpen,
                        onClick = { onEntrySelected(entry) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            aiEntries.forEach { entry ->
                KiyoriDrawerNavigationRow(
                    icon = entry.icon,
                    tone = resolveKiyoriAiDrawerTone(entry),
                    toneIsAuthoritative = entry.entryId == "main.packages",
                    label =
                        if (entry.entryId == "main.ai_chat") {
                            stringResource(R.string.kiyori_ai_settings_title)
                        } else {
                            entry.title
                        },
                    selected = selectedEntryId == entry.entryId,
                    enabled = isOpen,
                    onClick = { onEntrySelected(entry) },
                )
                if (entry.entryId == "main.ai_chat") {
                    AiDrawerToolShortcuts(enabled = isOpen, selectedEntryId = selectedEntryId,
                        onOpenTool = { tool -> tool.entry?.let(onEntrySelected) },
                        onOpenDocument = onOpenDocument, onOpenMusic = onOpenMusic, onOpenWeather = onOpenWeather)
                }
            }

            if (pluginEntries.isNotEmpty()) {
                Spacer(modifier = Modifier.height(14.dp))
                KiyoriAiDrawerGroupTitle(stringResource(R.string.nav_group_plugins))
                pluginEntries.forEach { entry ->
                    KiyoriDrawerNavigationRow(
                        icon = entry.icon,
                        tone = resolveKiyoriAiDrawerTone(entry),
                        toneIsAuthoritative = entry.entryId == "main.packages",
                        label = entry.title,
                        selected = selectedEntryId == entry.entryId,
                        enabled = isOpen,
                        onClick = { onEntrySelected(entry) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }

        KiyoriDrawerFooter(
            enabled = isOpen,
            closeLabel = "关闭AI对话并返回软件首页",
            onCollapse = onCollapse,
            onClose = onClose,
            onSettings = { onEntrySelected(settingsEntry) },
        )
    }
}

@Composable
private fun KiyoriAiDrawerGroupTitle(title: String) {
    val uiTokens = rememberKiyoriUiTokens()
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = uiTokens.colors.secondaryText,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 28.dp, end = 20.dp, bottom = 6.dp),
    )
}

internal fun resolveKiyoriAiDrawerTone(entry: NavigationEntrySpec): KiyoriSemanticTone =
    when (entry.entryId) {
        "main.ai_chat" -> KiyoriSemanticTone.BLUE
        "main.memory_base" -> KiyoriSemanticTone.PURPLE
        "main.packages" -> KiyoriSemanticTone.PINK
        "main.workflow" -> KiyoriSemanticTone.CYAN
        "main.settings" -> KiyoriSemanticTone.BLUE
        "main.toolbox" -> KiyoriSemanticTone.CYAN
        else -> {
            val stableIndex = (entry.entryId.hashCode() and Int.MAX_VALUE) % AI_DRAWER_PLUGIN_TONES.size
            AI_DRAWER_PLUGIN_TONES[stableIndex]
        }
    }

internal fun countKiyoriAiDrawerToolboxEntries(
    navigationEntries: List<NavigationEntrySpec>,
): Int =
    buildToolboxCatalog(navigationEntries).size

/** 宿主共享同一抽屉目录，包含底部设置及快捷工具路由，避免独立窗口漏掉必需入口。 */
internal fun selectKiyoriAiDrawerEntries(
    navigationEntries: List<NavigationEntrySpec>,
): List<NavigationEntrySpec> =
    navigationEntries.filter { entry ->
        entry.surface == NavigationSurface.MAIN_SIDEBAR_AI ||
            entry.surface == NavigationSurface.TOOLBOX ||
            entry.surface == NavigationSurface.MAIN_SIDEBAR_TOOLS ||
            entry.surface == NavigationSurface.MAIN_SIDEBAR_PLUGINS ||
            entry.entryId == "main.settings"
    }
