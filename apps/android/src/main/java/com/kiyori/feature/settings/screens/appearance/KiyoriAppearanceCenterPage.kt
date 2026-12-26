package com.kiyori.feature.settings.screens.appearance

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.main.MainActivity
import com.kiyori.ui.components.settings.KiyoriSpotFocusScope
import com.kiyori.ui.components.settings.LocalKiyoriSpotFocusController
import com.kiyori.ui.components.settings.kiyoriSpotAnchor
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.ui.components.settings.KiyoriSettingsNavRow
import com.kiyori.ui.components.settings.KiyoriSettingsRowDivider
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.UserPreferencesManager
import com.kiyori.design.theme.KiyoriAccentSource
import com.kiyori.design.theme.KiyoriAppAccent
import com.kiyori.design.theme.KiyoriAppearancePreviewController
import com.kiyori.design.theme.KiyoriBackdropGradient
import com.kiyori.design.theme.KiyoriBackdropPattern
import com.kiyori.design.theme.KiyoriCornerStyle
import com.kiyori.design.theme.KiyoriDynamicMediaAccentPolicy
import com.kiyori.design.theme.KiyoriFeatureIconStyle
import com.kiyori.design.theme.KiyoriGlobalAppearanceConfig
import com.kiyori.design.theme.KiyoriGlowLayout
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriResolvedAppearance
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTableTintMode
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriThemePack
import com.kiyori.design.theme.KiyoriThemePackLibrary
import com.kiyori.design.theme.KiyoriThemePackValidationException
import com.kiyori.design.theme.KiyoriThemePreviewDraft
import com.kiyori.design.theme.KiyoriThemeSurfacePreset
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveKiyoriAppearance
import com.kiyori.platform.util.LocaleUtils
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDetailDialog
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriInlineNotice
import com.kiyori.ui.components.KiyoriPrimaryButton
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStatusChip
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsNavigationIcon
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全局界面定制中心的三大支柱（对标 dsh-Go 主题 / 界面 / 语言）。
 */
internal enum class KiyoriAppearanceTab {
    THEME,
    INTERFACE,
    LANGUAGE,
}

/**
 * 主题工坊打开参数：支持从默认空白、内置模板复制，或原地编辑已有本地主题包。
 */
internal data class KiyoriThemeStudioLaunchState(
    val initialPack: KiyoriThemePack?,
    val editingExisting: Boolean,
)

/**
 * 同 ID 导入冲突等待确认载荷，保证校验拒绝或取消绝不破坏当前已应用主题。
 */
internal data class PendingZipOverwriteImport(
    val publicId: String,
    val zipBytes: ByteArray,
)

internal fun resolveAppearanceTabForAnchor(
    anchor: KiyoriSettingsAnchor?,
): KiyoriAppearanceTab? = when (anchor) {
    KiyoriSettingsAnchor.APPEARANCE_THEME,
    KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS -> KiyoriAppearanceTab.THEME
    KiyoriSettingsAnchor.APPEARANCE_INTERFACE,
    KiyoriSettingsAnchor.APPEARANCE_TABLE_TINT,
    KiyoriSettingsAnchor.APPEARANCE_ICON_STYLE,
    KiyoriSettingsAnchor.APPEARANCE_COMPACT_DENSITY,
    KiyoriSettingsAnchor.APPEARANCE_HAPTICS -> KiyoriAppearanceTab.INTERFACE
    KiyoriSettingsAnchor.APPEARANCE_LANGUAGE -> KiyoriAppearanceTab.LANGUAGE
    else -> null
}

/**
 * 全局外观与界面定制中心（DSH Go 风格重构）。
 *
 * 汇聚「主题」「界面」「语言」三大核心板块：
 * - 实时读取并持久化 [UserPreferencesManager.globalAppearanceConfigFlow]；
 * - 严格隔离预览态（[KiyoriAppearancePreviewController.previewDraft]）与已应用态，支持返回键安全取消；
 * - 记录最近一次正式应用快照（[KiyoriAppearancePreviewController.undoSnapshot]），支持一键撤销恢复；
 * - 内置主题工坊创作器与 ZIP 主题包安全导入/导出。
 */
@Composable
internal fun KiyoriAppearanceCenterPage(
    onBack: () -> Unit,
    navigationIcon: KiyoriSettingsNavigationIcon = KiyoriSettingsNavigationIcon.BACK,
    title: String = stringResource(R.string.kiyori_appearance_settings_title),
    onOpenGlobalFont: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenChatAppearance: () -> Unit,
    showChatAppearanceLink: Boolean = true,
    initialAnchor: KiyoriSettingsAnchor? = null,
    modifier: Modifier = Modifier,
) {
    val inheritedAnchor = LocalKiyoriSpotFocusController.current?.targetAnchor
    val effectiveAnchor = initialAnchor ?: inheritedAnchor
    if (initialAnchor != null && LocalKiyoriSpotFocusController.current == null) {
        KiyoriSpotFocusScope(targetAnchor = initialAnchor) {
            KiyoriAppearanceCenterPageContent(
                onBack = onBack,
                navigationIcon = navigationIcon,
                title = title,
                onOpenGlobalFont = onOpenGlobalFont,
                onOpenLanguage = onOpenLanguage,
                onOpenChatAppearance = onOpenChatAppearance,
                showChatAppearanceLink = showChatAppearanceLink,
                effectiveAnchor = effectiveAnchor,
                modifier = modifier,
            )
        }
    } else {
        KiyoriAppearanceCenterPageContent(
            onBack = onBack,
            navigationIcon = navigationIcon,
            title = title,
            onOpenGlobalFont = onOpenGlobalFont,
            onOpenLanguage = onOpenLanguage,
            onOpenChatAppearance = onOpenChatAppearance,
            showChatAppearanceLink = showChatAppearanceLink,
            effectiveAnchor = effectiveAnchor,
            modifier = modifier,
        )
    }
}

@Composable
private fun KiyoriAppearanceCenterPageContent(
    onBack: () -> Unit,
    navigationIcon: KiyoriSettingsNavigationIcon,
    title: String,
    onOpenGlobalFont: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenChatAppearance: () -> Unit,
    showChatAppearanceLink: Boolean,
    effectiveAnchor: KiyoriSettingsAnchor?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()
    val listState = rememberLazyListState()
    val reducedMotion = rememberKiyoriReducedMotion()

    val preferencesManager = remember(context) {
        UserPreferencesManager.getInstance(context.applicationContext)
    }
    val displayPreferencesManager = remember(context) {
        DisplayPreferencesManager.getInstance(context.applicationContext)
    }
    val packLibrary = remember(context) {
        KiyoriThemePackLibrary.getInstance(context.applicationContext)
    }

    val appliedConfig by preferencesManager.globalAppearanceConfigFlow.collectAsState(
        initial = KiyoriGlobalAppearanceConfig(),
    )
    val previewDraft by KiyoriAppearancePreviewController.previewDraft.collectAsState()
    val undoSnapshot by KiyoriAppearancePreviewController.undoSnapshot.collectAsState()

    val fontScale by preferencesManager.fontScale.collectAsState(initial = 1.0f)
    val statusBarHidden by preferencesManager.statusBarHidden.collectAsState(initial = false)
    val enableNavigationAnimation by displayPreferencesManager.enableNavigationAnimation.collectAsState(initial = true)
    val showFpsCounter by displayPreferencesManager.showFpsCounter.collectAsState(initial = false)

    var selectedTab by rememberSaveable {
        mutableStateOf(resolveAppearanceTabForAnchor(effectiveAnchor) ?: KiyoriAppearanceTab.THEME)
    }
    var anchorScrolled by rememberSaveable(effectiveAnchor) { mutableStateOf(false) }
    LaunchedEffect(effectiveAnchor, anchorScrolled) {
        if (!anchorScrolled && effectiveAnchor != null) {
            val targetTab = resolveAppearanceTabForAnchor(effectiveAnchor)
            if (targetTab != null) {
                anchorScrolled = true
                selectedTab = targetTab
                val targetIndex = when (effectiveAnchor) {
                    KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS -> 5
                    else -> 4
                }
                listState.animateScrollToItem(targetIndex)
            }
        }
    }
    var packsRevision by remember { mutableIntStateOf(0) }
    var userPacks by remember { mutableStateOf<List<KiyoriThemePack>>(emptyList()) }

    var studioLaunch by remember { mutableStateOf<KiyoriThemeStudioLaunchState?>(null) }
    var showLiquidGlassPage by rememberSaveable { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var pendingDeletePack by remember { mutableStateOf<KiyoriThemePack?>(null) }
    var pendingOverwriteImport by remember { mutableStateOf<PendingZipOverwriteImport?>(null) }
    var inspectingPackJson by remember { mutableStateOf<KiyoriThemePack?>(null) }
    var isChangingLanguage by remember { mutableStateOf(false) }

    LaunchedEffect(packsRevision, packLibrary) {
        userPacks = withContext(Dispatchers.IO) {
            packLibrary.listUserPacks()
        }
    }

    val preferredLanguageCode = remember(context) { LocaleUtils.getPreferredLanguageCode(context) }
    val resolvedLanguageCode = remember(context) { LocaleUtils.getCurrentLanguage(context) }
    val supportedLanguages = remember { LocaleUtils.getSupportedLanguages() }
    val resolvedLanguageName = remember(resolvedLanguageCode, supportedLanguages) {
        supportedLanguages.firstOrNull { it.code == resolvedLanguageCode }?.nativeName
            ?: resolvedLanguageCode
    }
    val activeLanguageSummary = if (preferredLanguageCode == LocaleUtils.LanguageCodes.AUTO) {
        "跟随系统（$resolvedLanguageName）"
    } else {
        supportedLanguages.firstOrNull { it.code == preferredLanguageCode }?.nativeName
            ?: resolvedLanguageName
    }

    val systemDark = isSystemInDarkTheme()
    val effectiveConfig = previewDraft?.config ?: appliedConfig
    val effectiveDark = effectiveConfig.resolveDarkTheme(systemDark)
    val effectivePack = remember(previewDraft, effectiveConfig.activeThemePackId, userPacks) {
        previewDraft?.previewPack ?: effectiveConfig.activeThemePackId?.let { id ->
            KiyoriThemePack.builtInById(id) ?: userPacks.firstOrNull { it.id == id }
        }
    }
    val effectiveAppearance = remember(effectiveConfig, effectiveDark, effectivePack, previewDraft != null) {
        resolveKiyoriAppearance(
            config = effectiveConfig,
            isDark = effectiveDark,
            activePack = effectivePack,
            isPreview = previewDraft != null,
        )
    }

    fun applyConfig(
        next: KiyoriGlobalAppearanceConfig,
        recordUndo: Boolean = true,
        notice: String? = null,
    ) {
        if (next == appliedConfig && previewDraft == null) return
        if (recordUndo) {
            KiyoriAppearancePreviewController.recordUndoSnapshot(appliedConfig)
        }
        KiyoriAppearancePreviewController.clearPreview()
        scope.launch {
            preferencesManager.saveGlobalAppearanceConfig(next)
            if (!notice.isNullOrBlank()) {
                feedback.show(notice)
            }
        }
    }

    fun startPackPreview(pack: KiyoriThemePack) {
        val draftConfig = appliedConfig.copy(activeThemePackId = pack.id)
        KiyoriAppearancePreviewController.startPreview(
            KiyoriThemePreviewDraft(
                config = draftConfig,
                previewPack = pack,
                label = pack.displayName("zh"),
            ),
        )
        feedback.show("正在实时预览「${pack.displayName("zh")}」，尚未保存")
    }

    fun cancelPreview(showNotice: Boolean = true) {
        if (KiyoriAppearancePreviewController.previewDraft.value != null) {
            KiyoriAppearancePreviewController.clearPreview()
            if (showNotice) {
                feedback.show("已取消预览，恢复原外观")
            }
        }
    }

    fun applyCurrentPreview() {
        val draft = previewDraft ?: return
        val draftPack = draft.previewPack
        val needsCustomPersist = draftPack != null &&
            !draftPack.builtIn &&
            userPacks.none { it.id == draftPack.id }
        if (needsCustomPersist && draftPack != null) {
            scope.launch {
                val savedResult = runCatching {
                    withContext(Dispatchers.IO) {
                        packLibrary.saveCustomPack(draftPack, replaceExisting = true)
                    }
                }
                savedResult.onSuccess { saved ->
                    packsRevision += 1
                    KiyoriAppearancePreviewController.recordUndoSnapshot(appliedConfig)
                    KiyoriAppearancePreviewController.clearPreview()
                    preferencesManager.saveGlobalAppearanceConfig(
                        draft.config.copy(activeThemePackId = saved.id),
                    )
                    feedback.show("已保存并应用「${saved.displayName("zh")}」")
                }.onFailure { err ->
                    val msg = (err as? KiyoriThemePackValidationException)
                        ?.let(::themePackValidationMessage)
                        ?: (err.message ?: "保存主题包失败")
                    feedback.show(msg)
                }
            }
        } else {
            applyConfig(
                next = draft.config,
                recordUndo = true,
                notice = if (draft.label.isNotBlank()) "已应用「${draft.label}」" else "已应用预览外观",
            )
        }
    }

    fun undoLastApply() {
        val previous = KiyoriAppearancePreviewController.consumeUndoSnapshot() ?: return
        KiyoriAppearancePreviewController.clearPreview()
        scope.launch {
            preferencesManager.saveGlobalAppearanceConfig(previous)
            feedback.show("已撤销上次外观更改")
        }
    }

    fun handleTopBarBack() {
        if (isChangingLanguage) return
        if (previewDraft != null) {
            cancelPreview(showNotice = false)
        }
        onBack()
    }

    // 返回键拦截：语言切换重启期间禁止退出；实时预览期间先取消未保存预览还原原貌。
    BackHandler(enabled = isChangingLanguage || previewDraft != null) {
        if (isChangingLanguage) return@BackHandler
        if (previewDraft != null) {
            cancelPreview(showNotice = true)
        }
    }

    if (showLiquidGlassPage) {
        KiyoriLiquidGlassSettingsPage(
            glassConfig = effectiveConfig.liquidGlass,
            onUpdateGlass = { nextGlass ->
                applyConfig(
                    next = effectiveConfig.copy(liquidGlass = nextGlass.normalized()),
                    recordUndo = false,
                    notice = null,
                )
            },
            onBack = { showLiquidGlassPage = false },
            modifier = modifier,
        )
        return
    }

    KiyoriCollapsingSettingsPage(
        title = title,
        onBack = ::handleTopBarBack,
        navigationIcon = navigationIcon,
        listState = listState,
        snackbarHostState = feedback.hostState,
        modifier = modifier,
    ) {
        // 1. 顶部当前外观总览条
        item(key = "appearance_active_summary_strip") {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                AppearanceActiveSummaryStrip(
                    appearance = effectiveAppearance,
                    activePack = effectivePack,
                    languageSummary = resolvedLanguageName,
                    isPreviewing = previewDraft != null,
                )
            }
        }

        // 2. 实时预览横幅（显式「应用」/「取消」，保障预览与已应用严格隔离）
        item(key = "appearance_live_preview_banner") {
            AnimatedVisibility(
                visible = previewDraft != null,
                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    expandVertically(KiyoriMotion.standardEffectsSpec(reducedMotion)),
                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    shrinkVertically(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            ) {
                val draft = previewDraft
                if (draft != null) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        AppearanceLivePreviewBanner(
                            draft = draft,
                            onApply = ::applyCurrentPreview,
                            onCancel = { cancelPreview(showNotice = true) },
                        )
                    }
                }
            }
        }

        // 3. 最近一次正式应用的轻量撤销提示条
        item(key = "appearance_undo_banner") {
            AnimatedVisibility(
                visible = undoSnapshot != null && previewDraft == null,
                enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    expandVertically(KiyoriMotion.standardEffectsSpec(reducedMotion)),
                exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)) +
                    shrinkVertically(KiyoriMotion.fastEffectsSpec(reducedMotion)),
            ) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    KiyoriInlineNotice(
                        title = "已应用新外观",
                        message = "若不满意当前视觉效果，可随时一键撤销恢复至上次配置。",
                        icon = Icons.AutoMirrored.Outlined.Undo,
                        tone = KiyoriSemanticTone.BLUE,
                        actionLabel = "撤销更改",
                        onAction = ::undoLastApply,
                        onDismiss = { KiyoriAppearancePreviewController.consumeUndoSnapshot() },
                    )
                }
            }
        }

        // 4. 三大支柱分段切换器（主题 / 界面 / 语言）
        item(key = "appearance_pillar_segmented_switcher") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                KiyoriSegmentedPill(
                    segments = listOf(
                        KiyoriAppearanceTab.THEME to "主题",
                        KiyoriAppearanceTab.INTERFACE to "界面",
                        KiyoriAppearanceTab.LANGUAGE to "语言",
                    ),
                    selected = selectedTab,
                    enabled = !isChangingLanguage,
                    onSelect = { tab -> selectedTab = tab },
                )
            }
        }

        // 5. 各标签页正文内容
        when (selectedTab) {
            KiyoriAppearanceTab.THEME -> {
                item(key = "appearance_theme_customization_section") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_THEME, cornerRadius = 20.dp),
                    ) {
                        KiyoriThemeCustomizationSection(
                            config = effectiveConfig,
                            activePack = effectivePack,
                            isDark = effectiveDark,
                            onUpdateConfig = { next, recordUndo, notice ->
                                applyConfig(next = next, recordUndo = recordUndo, notice = notice)
                            },
                            onOpenLiquidGlassSettings = { showLiquidGlassPage = true },
                            onRequestResetDefault = { showResetConfirm = true },
                        )
                    }
                }

                item(key = "appearance_theme_packs_section") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_THEME_PACKS, cornerRadius = 20.dp),
                    ) {
                        KiyoriThemePacksSection(
                            appliedConfig = appliedConfig,
                            previewDraft = previewDraft,
                            userPacks = userPacks,
                            packLibrary = packLibrary,
                            onApplyPackId = { packId, label ->
                                applyConfig(
                                    next = appliedConfig.copy(activeThemePackId = packId),
                                    recordUndo = true,
                                    notice = if (packId == null) {
                                        "已恢复为晨雾玻璃（默认）"
                                    } else {
                                        "已启用主题包「$label」"
                                    },
                                )
                            },
                            onPreviewPack = ::startPackPreview,
                            onCancelPreview = { cancelPreview(showNotice = true) },
                            onOpenStudio = { initialPack, editing ->
                                studioLaunch = KiyoriThemeStudioLaunchState(
                                    initialPack = initialPack,
                                    editingExisting = editing,
                                )
                            },
                            onInspectJson = { pack -> inspectingPackJson = pack },
                            onRequestDeletePack = { pack -> pendingDeletePack = pack },
                            onImportSuccess = { imported, replaced ->
                                packsRevision += 1
                                applyConfig(
                                    next = appliedConfig.copy(activeThemePackId = imported.id),
                                    recordUndo = true,
                                    notice = if (replaced) {
                                        "主题包「${imported.displayName("zh")}」已覆盖更新并启用"
                                    } else {
                                        "已导入并启用主题包「${imported.displayName("zh")}」"
                                    },
                                )
                            },
                            onImportRequiresOverwrite = { publicId, bytes ->
                                pendingOverwriteImport = PendingZipOverwriteImport(
                                    publicId = publicId,
                                    zipBytes = bytes,
                                )
                            },
                            onMessage = { msg -> feedback.show(msg) },
                        )
                    }
                }
            }

            KiyoriAppearanceTab.INTERFACE -> {
                item(key = "appearance_interface_customization_section") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_INTERFACE, cornerRadius = 20.dp),
                    ) {
                        KiyoriInterfaceCustomizationSection(
                            config = effectiveConfig,
                            fontScale = fontScale,
                            statusBarHidden = statusBarHidden,
                            enableNavigationAnimation = enableNavigationAnimation,
                            showFpsCounter = showFpsCounter,
                            showChatAppearanceLink = showChatAppearanceLink,
                            onUpdateConfig = { next, recordUndo, notice ->
                                applyConfig(next = next, recordUndo = recordUndo, notice = notice)
                            },
                            onStatusBarHiddenChange = { hidden ->
                                scope.launch { preferencesManager.saveThemeSettings(statusBarHidden = hidden) }
                            },
                            onNavigationAnimationChange = { enabled ->
                                scope.launch {
                                    displayPreferencesManager.saveDisplaySettings(enableNavigationAnimation = enabled)
                                }
                            },
                            onShowFpsCounterChange = { enabled ->
                                scope.launch {
                                    displayPreferencesManager.saveDisplaySettings(showFpsCounter = enabled)
                                }
                            },
                            onOpenGlobalFont = onOpenGlobalFont,
                            onOpenChatAppearance = onOpenChatAppearance,
                        )
                    }
                }
            }

            KiyoriAppearanceTab.LANGUAGE -> {
                item(key = "appearance_language_customization_section") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .kiyoriSpotAnchor(KiyoriSettingsAnchor.APPEARANCE_LANGUAGE, cornerRadius = 20.dp),
                    ) {
                        KiyoriEmbeddedLanguageSection(
                            preferredLanguageCode = preferredLanguageCode,
                            resolvedLanguageCode = resolvedLanguageCode,
                            resolvedLanguageName = resolvedLanguageName,
                            activeLanguageSummary = activeLanguageSummary,
                            supportedLanguages = supportedLanguages,
                            isChangingLanguage = isChangingLanguage,
                            onSelectLanguage = { targetCode ->
                                if (targetCode == preferredLanguageCode || isChangingLanguage) return@KiyoriEmbeddedLanguageSection
                                isChangingLanguage = true
                                KiyoriAppearancePreviewController.clearPreview()
                                LocaleUtils.setAppLanguage(context, targetCode)
                                feedback.show("正在切换应用语言，即将重新加载界面…")
                                scope.launch {
                                    delay(450)
                                    val intent = Intent(context, MainActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    }
                                    context.startActivity(intent)
                                }
                            },
                            onOpenFullLanguagePage = onOpenLanguage,
                        )
                    }
                }
            }
        }
    }

    // 主题工坊创作器（模态抽屉，带未保存脏改动保护）
    studioLaunch?.let { launch ->
        KiyoriThemeStudioSheet(
            initialPack = launch.initialPack,
            editingExisting = launch.editingExisting,
            existingPublicIds = remember(userPacks) {
                userPacks.map { KiyoriThemePack.publicThemeIdFor(it.id) }.toSet()
            },
            appliedConfig = appliedConfig,
            packLibrary = packLibrary,
            onSavedAndApplied = { savedPack ->
                studioLaunch = null
                packsRevision += 1
                applyConfig(
                    next = appliedConfig.copy(activeThemePackId = savedPack.id),
                    recordUndo = true,
                    notice = "已保存并启用「${savedPack.displayName("zh")}」",
                )
            },
            onDismiss = {
                studioLaunch = null
                KiyoriAppearancePreviewController.clearPreview()
            },
            onMessage = { msg -> feedback.show(msg) },
        )
    }

    // 恢复默认外观确认弹窗
    if (showResetConfirm) {
        KiyoriConfirmDialog(
            title = "恢复默认外观",
            message = "将重置深浅模式、配色方案、主题包、表面材质、圆角倍率及界面密度为 Kiyori 默认晨雾玻璃。您的语言、账号、对话记录和工具数据不会受任何影响。",
            confirmText = "恢复默认",
            dismissText = "取消",
            destructive = true,
            icon = {
                Icon(
                    imageVector = Icons.Outlined.RestartAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            onConfirm = {
                showResetConfirm = false
                KiyoriAppearancePreviewController.recordUndoSnapshot(appliedConfig)
                KiyoriAppearancePreviewController.clearPreview()
                scope.launch {
                    preferencesManager.resetGlobalAppearanceToDefault()
                    feedback.show("已恢复默认晨雾玻璃外观，可随时撤销")
                }
            },
            onDismiss = { showResetConfirm = false },
        )
    }

    // 导入同 ID 主题包覆盖确认弹窗
    pendingOverwriteImport?.let { pending ->
        KiyoriConfirmDialog(
            title = "覆盖已有主题包？",
            message = "本地主题库已存在标识为「${pending.publicId}」的主题包。是否用新导入的压缩包覆盖原文件并立即启用？取消将保留原主题不变。",
            confirmText = "覆盖并启用",
            dismissText = "取消",
            onConfirm = {
                pendingOverwriteImport = null
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            packLibrary.installZipBytes(pending.zipBytes, replaceExisting = true)
                        }
                    }
                    result.onSuccess { installed ->
                        packsRevision += 1
                        applyConfig(
                            next = appliedConfig.copy(activeThemePackId = installed.id),
                            recordUndo = true,
                            notice = "已覆盖更新并启用「${installed.displayName("zh")}」",
                        )
                    }.onFailure { err ->
                        val msg = (err as? KiyoriThemePackValidationException)
                            ?.let(::themePackValidationMessage)
                            ?: (err.message ?: "覆盖导入失败")
                        feedback.show(msg)
                    }
                }
            },
            onDismiss = { pendingOverwriteImport = null },
        )
    }

    // 删除本地主题包确认弹窗（若正被应用则安全回退至默认晨雾）
    pendingDeletePack?.let { target ->
        val isCurrentlyApplied = appliedConfig.activeThemePackId == target.id
        KiyoriConfirmDialog(
            title = "删除本地主题包？",
            message = buildString {
                append("确定要移除本地主题包「${target.displayName("zh")}」吗？该操作不可撤销。")
                if (isCurrentlyApplied) {
                    append("\n\n当前正在使用此主题包，删除后将自动安全回退至「晨雾玻璃（默认）」。")
                }
            },
            confirmText = "确认删除",
            dismissText = "取消",
            destructive = true,
            onConfirm = {
                pendingDeletePack = null
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) {
                        packLibrary.deleteUserPack(target.id)
                    }
                    if (deleted) {
                        packsRevision += 1
                        if (previewDraft?.previewPack?.id == target.id ||
                            previewDraft?.config?.activeThemePackId == target.id
                        ) {
                            KiyoriAppearancePreviewController.clearPreview()
                        }
                        if (isCurrentlyApplied) {
                            val fallback = resolveConfigAfterPackDeletion(appliedConfig, target.id)
                            preferencesManager.saveGlobalAppearanceConfig(fallback)
                        }
                        feedback.show("已移除「${target.displayName("zh")}」")
                    } else {
                        feedback.show("无法移除该主题包")
                    }
                }
            },
            onDismiss = { pendingDeletePack = null },
        )
    }

    // 查看主题包完整 Schema 1 JSON
    inspectingPackJson?.let { pack ->
        KiyoriDetailDialog(
            title = "${pack.displayName("zh")} · theme.json",
            detail = remember(pack) { pack.toPrettyJson() },
            onDismiss = { inspectingPackJson = null },
            monospace = true,
            copyLabel = "theme.json",
        )
    }
}

/**
 * 顶部外观状态总览卡片：实时反映当前主题包、强调色、明暗、表面材质、圆角倍率与语言。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceActiveSummaryStrip(
    appearance: KiyoriResolvedAppearance,
    activePack: KiyoriThemePack?,
    languageSummary: String,
    isPreviewing: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    val mist = kiyoriMistBackdropColors()
    val seedColor = appearance.accent.seedFor(appearance.isDark)
    val packTitle = activePack?.displayName("zh") ?: "晨雾玻璃（默认）"
    val modeLabel = when {
        appearance.config.useSystemTheme -> "跟随系统"
        appearance.config.darkTheme -> "深色"
        else -> "浅色"
    }
    val accentSourceLabel = when {
        activePack != null -> "主题包配色"
        appearance.config.accentSource == KiyoriAccentSource.WALLPAPER -> "壁纸取色"
        appearance.config.accentSource == KiyoriAccentSource.CUSTOM -> "自定义色相"
        else -> appearance.accent.labelZh
    }
    val cornerLabel = String.format(Locale.US, "%.1fx 圆角", appearance.config.cornerScale)

    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 实时主题色球（含大气渐变底与强调色内芯）
            Box(
                modifier = Modifier.size(46.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(46.dp)) {
                    val radius = size.minDimension / 2f
                    drawCircle(
                        brush = Brush.linearGradient(
                            colors = listOf(mist.backdropTop, mist.backdropBottom),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height),
                        ),
                        radius = radius,
                    )
                    drawCircle(
                        color = seedColor,
                        radius = radius * 0.52f,
                    )
                    drawCircle(
                        color = seedColor.copy(alpha = 0.55f),
                        radius = radius - 1.dp.toPx(),
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = packTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isPreviewing) {
                        KiyoriStatusChip(
                            text = "预览中",
                            tone = KiyoriSemanticTone.ORANGE,
                            showDot = true,
                        )
                    }
                }
                Text(
                    text = "$accentSourceLabel · $modeLabel · $languageSummary",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KiyoriStatusChip(
                text = surfacePresetLabel(appearance.surfacePreset),
                tone = KiyoriSemanticTone.BLUE,
            )
            KiyoriStatusChip(
                text = cornerLabel,
                tone = KiyoriSemanticTone.PURPLE,
            )
            if (appearance.backdropPattern != KiyoriBackdropPattern.NONE) {
                KiyoriStatusChip(
                    text = backdropPatternLabel(appearance.backdropPattern),
                    tone = KiyoriSemanticTone.CYAN,
                )
            }
            if (appearance.config.reduceTransparency) {
                KiyoriStatusChip(
                    text = "低透明高对比",
                    tone = KiyoriSemanticTone.GREEN,
                )
            }
        }
    }
}

/**
 * 实时预览浮动横幅：提供显式「应用」与「取消」按钮。
 */
@Composable
private fun AppearanceLivePreviewBanner(
    draft: KiyoriThemePreviewDraft,
    onApply: () -> Unit,
    onCancel: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val titleLabel = if (draft.label.isNotBlank()) "实时预览 · ${draft.label}" else "正在实时预览草稿外观"

    KiyoriGlassCard(
        modifier = Modifier.fillMaxWidth(),
        tier = KiyoriSurfaceTier.CARD,
        cornerRadius = 18.dp,
        containerColor = scheme.primaryContainer.copy(alpha = 0.55f),
        borderColor = scheme.primary.copy(alpha = 0.38f),
        contentPadding = PaddingValues(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(scheme.primary.copy(alpha = 0.16f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = titleLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "仅内存态临时呈现，尚未写入配置；按返回键或取消将立即还原。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onCancel,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp),
                shape = KiyoriUiShapes.control,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = scheme.surface.copy(alpha = 0.72f),
                    contentColor = scheme.onSurface,
                ),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("取消", fontWeight = FontWeight.Medium)
            }
            KiyoriPrimaryButton(
                text = "应用",
                onClick = onApply,
                icon = Icons.Outlined.Check,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 嵌入界面定制中心的完整语言选择器（对标 dsh-Go `language_tile.dart` + Kiyori `LocaleUtils`）。
 * 使用原生语言文字展示所有已验证语言，支持一键切换与跟随系统解析预览。
 */
@Composable
private fun KiyoriEmbeddedLanguageSection(
    preferredLanguageCode: String,
    resolvedLanguageCode: String,
    resolvedLanguageName: String,
    activeLanguageSummary: String,
    supportedLanguages: List<LocaleUtils.Language>,
    isChangingLanguage: Boolean,
    onSelectLanguage: (String) -> Unit,
    onOpenFullLanguagePage: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalKiyoriSettingsColors.current
    val isFollowingSystem = preferredLanguageCode == LocaleUtils.LanguageCodes.AUTO
    val autoOption = remember(supportedLanguages) {
        supportedLanguages.firstOrNull { it.code == LocaleUtils.LanguageCodes.AUTO }
    }
    val explicitLanguages = remember(supportedLanguages) {
        supportedLanguages.filterNot { it.code == LocaleUtils.LanguageCodes.AUTO }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 当前语言状态说明卡
        KiyoriSettingsSection(title = "当前语言状态") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriSemanticIconBadge(
                    imageVector = Icons.Outlined.Language,
                    tone = KiyoriSemanticTone.BLUE,
                    contentDescription = null,
                    containerSize = 40.dp,
                    iconSize = 20.dp,
                    shape = CircleShape,
                    toneIsAuthoritative = true,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = if (isFollowingSystem) "当前模式：跟随系统" else "当前模式：手动指定语言",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primaryText,
                    )
                    Text(
                        text = "实际生效：$activeLanguageSummary（$resolvedLanguageCode）",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.secondaryText,
                    )
                }
                KiyoriStatusChip(
                    text = resolvedLanguageName,
                    tone = if (isFollowingSystem) KiyoriSemanticTone.GREEN else KiyoriSemanticTone.BLUE,
                    showDot = true,
                )
            }
        }

        if (isChangingLanguage) {
            KiyoriSettingsSection(title = "正在切换语言") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
                    Text(
                        text = "正在应用语言设置并重新加载应用…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurface,
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup(),
            ) {
                autoOption?.let { sysLang ->
                    KiyoriSettingsSection(title = "系统自适应") {
                        EmbeddedLanguageOptionRow(
                            title = sysLang.nativeName,
                            subtitle = "跟随设备系统语言 · 当前解析为 $resolvedLanguageName",
                            badge = "推荐",
                            selected = isFollowingSystem,
                            onClick = { onSelectLanguage(LocaleUtils.LanguageCodes.AUTO) },
                        )
                    }
                }

                KiyoriSettingsSection(
                    title = "全部支持语言（原生书写）",
                    footer = "切换语言后会安全刷新主界面与隔离进程上下文，不会影响外观配色或本地数据。",
                ) {
                    explicitLanguages.forEachIndexed { index, lang ->
                        if (index > 0) {
                            KiyoriSettingsRowDivider(hasLeadingIcon = false)
                        }
                        val sub = lang.displayName.takeIf { it != lang.nativeName }
                        EmbeddedLanguageOptionRow(
                            title = lang.nativeName,
                            subtitle = sub,
                            badge = lang.code,
                            selected = !isFollowingSystem && preferredLanguageCode == lang.code,
                            onClick = { onSelectLanguage(lang.code) },
                        )
                    }
                }
            }
        }

        KiyoriSettingsSection(title = "独立语言页面") {
            KiyoriSettingsNavRow(
                title = "打开独立语言设置页",
                subtitle = "查看完整语言说明与传统切换入口",
                icon = Icons.AutoMirrored.Outlined.OpenInNew,
                tinted = false,
                onClick = onOpenFullLanguagePage,
            )
        }
    }
}

@Composable
private fun EmbeddedLanguageOptionRow(
    title: String,
    subtitle: String?,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalKiyoriSettingsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .background(if (selected) scheme.primary.copy(alpha = 0.08f) else Color.Transparent)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                stateDescription = if (selected) "已选中" else "未选中"
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) colors.accent else colors.primaryText,
                )
                if (!badge.isNullOrBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.extraSmall,
                        color = if (selected) scheme.primaryContainer else scheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = badge,
                            style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                            color = if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = "已选中",
                tint = colors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

// ── 公共纯函数与展示文案格式化工具（兼供单元测试覆盖） ────────────────────────

/**
 * 删除指定本地主题包后的安全配置回退：若当前激活的正是被删主题包，安全回退至默认晨雾，
 * 同时完整保留用户的明暗、材质、圆角、触感与密度等全部其余外观设置。
 */
internal fun resolveConfigAfterPackDeletion(
    current: KiyoriGlobalAppearanceConfig,
    deletedLocalId: String,
): KiyoriGlobalAppearanceConfig =
    if (current.activeThemePackId == deletedLocalId) {
        current.copy(activeThemePackId = null)
    } else {
        current
    }

/**
 * 将用户输入的中文或混合名称转换为符合 schema 1 约束（`^[a-z0-9]+(?:-[a-z0-9]+)*$`，最长 40 字符）的合法 ID。
 */
internal fun slugifyThemePackId(raw: String, fallbackPrefix: String = "custom-theme"): String {
    val ascii = raw.lowercase(Locale.ROOT)
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(40)
        .trimEnd('-')
    if (KiyoriThemePack.isValidThemeId(ascii)) return ascii
    val hash = (raw.hashCode() and 0xFFFF).toString(16).padStart(4, '0')
    val candidate = "${fallbackPrefix.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9-]+"), "-").trim('-')}-$hash"
        .take(40)
        .trimEnd('-')
    return if (KiyoriThemePack.isValidThemeId(candidate)) candidate else "custom-theme-$hash"
}

internal fun surfacePresetLabel(preset: KiyoriThemeSurfacePreset): String = when (preset) {
    KiyoriThemeSurfacePreset.GLASS -> "毛玻璃"
    KiyoriThemeSurfacePreset.PAPER -> "宣纸"
    KiyoriThemeSurfacePreset.FLAT -> "平面"
    KiyoriThemeSurfacePreset.OUTLINED -> "线框"
    KiyoriThemeSurfacePreset.ELEVATED -> "浮雕"
}

internal fun surfacePresetShortCode(preset: KiyoriThemeSurfacePreset): String = when (preset) {
    KiyoriThemeSurfacePreset.GLASS -> "GLASS"
    KiyoriThemeSurfacePreset.PAPER -> "PAPER"
    KiyoriThemeSurfacePreset.FLAT -> "FLAT"
    KiyoriThemeSurfacePreset.OUTLINED -> "OUTLINED"
    KiyoriThemeSurfacePreset.ELEVATED -> "ELEVATED"
}

internal fun backdropPatternLabel(pattern: KiyoriBackdropPattern): String = when (pattern) {
    KiyoriBackdropPattern.NONE -> "无底纹"
    KiyoriBackdropPattern.DOTS -> "点阵"
    KiyoriBackdropPattern.GRID -> "网格"
    KiyoriBackdropPattern.LINES -> "横线"
    KiyoriBackdropPattern.DIAGONAL -> "斜纹"
    KiyoriBackdropPattern.GRAIN -> "颗粒"
    KiyoriBackdropPattern.CROSS -> "十字"
    KiyoriBackdropPattern.WAVES -> "水波"
}

internal fun backdropGradientLabel(gradient: KiyoriBackdropGradient): String = when (gradient) {
    KiyoriBackdropGradient.VERTICAL -> "竖向渐变"
    KiyoriBackdropGradient.DIAGONAL -> "斜向渐变"
    KiyoriBackdropGradient.HORIZONTAL -> "横向渐变"
    KiyoriBackdropGradient.RADIAL -> "径向渐变"
}

internal fun glowLayoutLabel(layout: KiyoriGlowLayout): String = when (layout) {
    KiyoriGlowLayout.CORNERS -> "对角光晕"
    KiyoriGlowLayout.TOP -> "顶部光晕"
    KiyoriGlowLayout.BOTTOM -> "底部光晕"
    KiyoriGlowLayout.CENTER -> "居中光晕"
}

internal fun cornerStyleLabel(style: KiyoriCornerStyle): String = when (style) {
    KiyoriCornerStyle.SQUIRCLE -> "超椭圆"
    KiyoriCornerStyle.ROUND -> "标准圆角"
    KiyoriCornerStyle.BEVEL -> "切角"
}

internal fun fontRoleLabel(role: String): String = when (role) {
    "system" -> "系统默认"
    "serif" -> "衬线体"
    "mono", "monospace", "JetBrainsMono" -> "等宽体"
    else -> role
}

internal fun featureIconStyleLabel(style: KiyoriFeatureIconStyle): String = when (style) {
    KiyoriFeatureIconStyle.SOFT_TINTED -> "柔彩底色"
    KiyoriFeatureIconStyle.MONOCHROME -> "单色极简"
    KiyoriFeatureIconStyle.OUTLINED -> "线框描边"
    KiyoriFeatureIconStyle.VIBRANT_SOLID -> "饱和胶囊"
}

internal fun tableTintModeLabel(mode: KiyoriTableTintMode): String = when (mode) {
    KiyoriTableTintMode.FOLLOW -> "跟随主题"
    KiyoriTableTintMode.FILL -> "表头与隔行填充"
    KiyoriTableTintMode.NONE -> "极简无填充"
}

internal fun dynamicMediaAccentLabel(policy: KiyoriDynamicMediaAccentPolicy): String = when (policy) {
    KiyoriDynamicMediaAccentPolicy.FOLLOW_GLOBAL -> "跟随全局配色"
    KiyoriDynamicMediaAccentPolicy.SUBTLE_AMBIENT -> "柔和封面氛围"
    KiyoriDynamicMediaAccentPolicy.OFF -> "关闭动态取色"
}

internal fun themePackValidationMessage(error: KiyoriThemePackValidationException): String = when (error.code) {
    "archive-too-many-entries" -> "导入被拒绝：压缩包内文件数量超过上限（最多 64 项）。"
    "archive-unsafe-path" -> "导入被拒绝：检测到不安全的路径（${error.detail ?: "路径穿越"}）。"
    "archive-duplicate-entry" -> "导入被拒绝：压缩包内存在重复条目（${error.detail ?: ""}）。"
    "archive-unsupported-file" -> "导入被拒绝：包含不支持的文件类型（${error.detail ?: ""}）。"
    "archive-theme-count" -> "导入被拒绝：压缩包内必须且只能包含一个 theme.json 清单。"
    "theme-json-utf8" -> "导入被拒绝：theme.json 不是有效的 UTF-8 编码文本。"
    "theme-json-syntax" -> "导入被拒绝：theme.json 语法格式错误（${error.detail ?: "JSON 解析失败"}）。"
    "theme-json-object" -> "导入被拒绝：theme.json 根节点必须为 JSON 对象。"
    "theme-schema" -> "主题配置校验未通过：${error.detail ?: "字段不满足 schema 1 规范"}。"
    "theme-asset-missing" -> "缺少主题引用的素材文件：${error.detail ?: ""}。"
    "theme-asset-alias" -> "存在同名或大小写冲突的素材文件：${error.detail ?: ""}。"
    "theme-asset-too-large" -> "主题包或单个素材超出体积上限（${error.detail ?: ""}）。"
    "theme-asset-total-size" -> "主题包全部素材总大小超过 32 MB 上限。"
    "theme-image-header" -> "图片文件头校验失败（文件可能损坏或扩展名伪装：${error.detail ?: ""}）。"
    "theme-image-dimensions" -> "图片分辨率超出限制（${error.detail ?: "最大 4096px / 16MB 解码上限"}）。"
    "theme-font-invalid" -> "字体文件头无效，仅支持标准 TTF / OTF 字体（${error.detail ?: ""}）。"
    "theme-size" -> "theme.json 体积超过 128 KB 上限。"
    "theme-exists" -> "本地已存在同 ID 主题包（${error.detail ?: ""}）。"
    "theme-storage" -> "写入本地主题存储失败（${error.detail ?: ""}），原主题未受影响。"
    else -> "主题包校验失败（${error.code}${error.detail?.let { ": $it" } ?: ""}）。"
}
