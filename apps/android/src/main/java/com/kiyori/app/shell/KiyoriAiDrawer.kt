package com.kiyori.app.shell

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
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

private const val AI_DRAWER_ANIMATION_MILLIS = 280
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
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val drawerTopInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val separatingFoldLeftPx = rememberSeparatingVerticalFoldLeftPx()
    val visibilityFraction by
        animateFloatAsState(
            targetValue = if (isOpen) 1f else 0f,
            animationSpec = tween(durationMillis = AI_DRAWER_ANIMATION_MILLIS),
            label = "kiyoriAiDrawerVisibility",
        )
    val isVisible = isOpen || visibilityFraction > 0.001f

    BackHandler(enabled = isVisible) {
        if (isOpen) {
            onDismiss()
        }
    }

    if (!isVisible) {
        return
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val foldLeftDp =
            separatingFoldLeftPx?.let { foldLeftPx ->
                foldLeftPx / density.density
            }
        val drawerWidth =
            calculateKiyoriAiDrawerWidthDp(
                windowWidthDp = maxWidth.value,
                separatingFoldLeftDp = foldLeftDp,
            ).dp
        val backgroundInteractionSource = remember { MutableInteractionSource() }
        val drawerInteractionSource = remember { MutableInteractionSource() }

        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(
                        MaterialTheme.colorScheme.scrim.copy(alpha = 0.32f * visibilityFraction),
                    )
                    .clickable(
                        interactionSource = backgroundInteractionSource,
                        indication = null,
                        onClick = { if (isOpen) onDismiss() },
                    ),
        )

        Box(
            modifier =
                Modifier
                    .width(drawerWidth)
                    .padding(top = drawerTopInset)
                    .fillMaxHeight()
                    .graphicsLayer {
                        translationX = -drawerWidth.toPx() * (1f - visibilityFraction)
                    }
                    .clickable(
                        interactionSource = drawerInteractionSource,
                        indication = null,
                        onClick = {},
                    )
                    .zIndex(1f),
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                shape =
                    RoundedCornerShape(
                        topStart = 0.dp,
                        topEnd = 16.dp,
                        bottomEnd = 16.dp,
                        bottomStart = 0.dp,
                    ),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp,
            ) {
                KiyoriAiDrawerContent(
                    isOpen = isOpen,
                    selectedEntryId = selectedEntryId,
                    navigationEntries = navigationEntries,
                    isNetworkAvailable = isNetworkAvailable,
                    networkType = networkType,
                    onEntrySelected = onEntrySelected,
                    onOpenDocument = onOpenDocument,
                    onOpenMusic = onOpenMusic,
                    onCollapse = onDismiss,
                    onClose = onClose,
                )
            }
        }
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
                        workflowRepository.getAllWorkflows().getOrThrow().size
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
            }
            AiDrawerToolShortcuts(enabled = isOpen, selectedEntryId = selectedEntryId,
                onOpenTool = { tool -> tool.entry?.let(onEntrySelected) },
                onOpenDocument = onOpenDocument, onOpenMusic = onOpenMusic)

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
        style = MaterialTheme.typography.titleSmall,
        color = uiTokens.colors.secondaryText,
        fontWeight = FontWeight.SemiBold,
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

@Composable
private fun rememberSeparatingVerticalFoldLeftPx(): Int? {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val foldLeftPx by
        produceState<Int?>(initialValue = null, activity) {
            WindowInfoTracker.getOrCreate(context)
                .windowLayoutInfo(activity)
                .collect { layoutInfo ->
                    value =
                        layoutInfo.displayFeatures
                            .filterIsInstance<FoldingFeature>()
                            .filter { feature ->
                                feature.isSeparating &&
                                    feature.orientation == FoldingFeature.Orientation.VERTICAL &&
                                    feature.bounds.left > 0
                            }
                            .minOfOrNull { feature -> feature.bounds.left }
                }
        }
    return foldLeftPx
}

private tailrec fun Context.findActivity(): Activity =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> error("KiyoriModalAiDrawer must be hosted by an Activity")
    }
