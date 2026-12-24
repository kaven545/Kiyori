package com.kiyori.integration.ai.onboarding

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.AgreementPreferences
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.agreement.screens.KiyoriAgreementDocumentScreen
import com.kiyori.feature.agreement.screens.KiyoriLegalDocument
import com.kiyori.platform.logging.KiyoriLogger
import com.kiyori.runtime.tools.system.RootAuthorizer
import com.kiyori.ui.common.icons.KiyoriActionIcons
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun KiyoriOnboardingScreen(
    agreementAccepted: Boolean,
    onAgreementAccepted: () -> Unit,
    onComplete: () -> Unit,
    startFromBeginning: Boolean = false,
    onExitReview: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val preferences =
        remember(context) {
            KiyoriOnboardingPreferences(context.applicationContext)
        }
    // 重看仍沿用协议所有者的已同意事实，只隔离页码和页面临时状态。
    var agreementAcceptedState by remember { mutableStateOf(agreementAccepted) }
    // 首启与重看均创建新阅读会话。SavedState 的旧页码优先于 initialPage，故不使用
    // rememberPagerState，也不读取磁盘页码；协议同意与完成状态仍由原 owner 持有。
    val pagerState = remember {
        PagerState(
            currentPage = resolveInitialKiyoriOnboardingStep().ordinal,
            pageCount = { kiyoriOnboardingPageCount(agreementAcceptedState) },
        )
    }
    val pagerScope = rememberCoroutineScope()
    val reducedMotion = rememberKiyoriReducedMotion()
    val feedback = rememberKiyoriSnackbarFeedback()
    // 放在协议正文分支外，查看文档时仍保留各页的纵向阅读位置；不持有 Pager 页码。
    val pageStateHolder = rememberSaveableStateHolder()
    val currentStep = KiyoriOnboardingStep.entries[pagerState.settledPage]
    var navigationInFlight by remember { mutableStateOf(false) }
    val navigationBusy by remember {
        derivedStateOf { pagerState.isScrollInProgress || navigationInFlight }
    }
    val pagerFlingBehavior =
        PagerDefaults.flingBehavior(
            state = pagerState,
            pagerSnapDistance = PagerSnapDistance.atMost(1),
        )
    var agreementChecked by remember { mutableStateOf(agreementAccepted) }
    var userAgreementRead by remember { mutableStateOf(false) }
    var privacyPolicyRead by remember { mutableStateOf(false) }
    var showAgreementExitConfirmation by remember { mutableStateOf(false) }
    // 重看页码重建为第一页时，旧协议正文也不能盖住新会话的首屏。
    var selectedLegalDocument by remember {
        mutableStateOf<KiyoriLegalDocument?>(null)
    }
    val initialPermissionSnapshot =
        remember {
            readKiyoriPermissionSnapshot(context)
        }
    var permissionSnapshot by remember { mutableStateOf(initialPermissionSnapshot) }
    var selectedPermissionIds by
        remember {
            mutableStateOf(
                sanitizeKiyoriPermissionSelection(
                    snapshot = initialPermissionSnapshot,
                    selectedPermissionIds =
                        when {
                            startFromBeginning -> emptySet()
                            preferences.hasSelectedPermissionChoice() -> preferences.readSelectedPermissions()
                            else -> kiyoriNotificationAndMediaSelection(initialPermissionSnapshot)
                        },
                ),
            )
        }
    // 系统授权界面可能在进程回收后重新创建当前页面。授权队列只属于本次界面会话，
    // 用户选择则由 preferences 持久化，避免恢复后停在无法继续的处理中状态。
    var permissionQueueNames by remember { mutableStateOf(emptyList<String>()) }
    var authorizationActive by remember { mutableStateOf(false) }
    var runtimeRequestInFlight by remember { mutableStateOf(false) }
    var waitingForExternalSettings by remember { mutableStateOf(false) }
    var waitingForActivityReturn by remember { mutableStateOf(false) }
    var authorizationNeedsContinue by remember { mutableStateOf(false) }
    var authorizationGeneration by remember { mutableIntStateOf(0) }
    var completionDispatched by remember { mutableStateOf(false) }

    fun persistSelection(selection: Set<KiyoriPermissionId>) {
        if (!startFromBeginning) preferences.saveSelectedPermissions(selection)
    }
    fun moveTo(
        step: KiyoriOnboardingStep,
        sourceStep: KiyoriOnboardingStep = currentStep,
        skipIntroduction: Boolean = false,
    ) {
        if (!canNavigateKiyoriOnboarding(
                KiyoriOnboardingStep.entries[pagerState.settledPage], step, agreementAcceptedState,
                interactionLocked = authorizationActive || runtimeRequestInFlight || navigationBusy || completionDispatched,
                sourceStep = sourceStep,
                skipIntroduction = skipIntroduction,
            )) return
        navigationInFlight = true
        pagerScope.launch {
            // 单个动画任务避免快速点击争抢 Pager；动画完成前不接受另一段拖动。
            try {
                pagerState.animateScrollToPage(
                    step.ordinal,
                    animationSpec = KiyoriMotion.emphasizedEffectsSpec(reducedMotion),
                )
            } finally {
                navigationInFlight = false
            }
        }
    }

    fun refreshPermissions() {
        val updatedSnapshot = readKiyoriPermissionSnapshot(context)
        val sanitizedSelection =
            sanitizeKiyoriPermissionSelection(
                snapshot = updatedSnapshot,
                selectedPermissionIds = selectedPermissionIds,
            )
        permissionSnapshot = updatedSnapshot
        if (sanitizedSelection != selectedPermissionIds) {
            selectedPermissionIds = sanitizedSelection
            persistSelection(sanitizedSelection)
        }
    }

    fun completeOnboarding() {
        if (completionDispatched || !agreementAcceptedState || authorizationActive ||
            runtimeRequestInFlight || navigationBusy || currentStep != KiyoriOnboardingStep.PERMISSIONS) return
        completionDispatched = true
        // 重看是一段独立阅读会话，不改写初次安装的完成步骤与待授权选择。
        if (!startFromBeginning) preferences.complete()
        onComplete()
    }

    fun stopAuthorization() {
        authorizationGeneration++
        authorizationActive = false
        permissionQueueNames = emptyList()
        waitingForExternalSettings = false
        waitingForActivityReturn = false
        authorizationNeedsContinue = false
    }

    fun handlePermissionAction(permissionId: KiyoriPermissionId): Boolean {
        val generation = authorizationGeneration
        return try {
            when (
                resolveKiyoriPermissionAction(
                    permissionId = permissionId,
                    status = permissionSnapshot.status(permissionId),
                )
            ) {
                KiyoriPermissionActionKind.OPEN_APPLICATION_SETTINGS -> {
                    launchKiyoriApplicationPermissionSettings(context)
                    true
                }

                KiyoriPermissionActionKind.OPEN_RESTRICTED_SETTINGS -> {
                    launchKiyoriApplicationPermissionSettings(context)
                    true
                }

                KiyoriPermissionActionKind.OPEN_SYSTEM_SETTINGS -> {
                    launchKiyoriPermissionSettings(
                        context = context,
                        permissionId = permissionId,
                    )
                    true
                }

                KiyoriPermissionActionKind.CONFIGURE_ACCESSIBILITY -> {
                    performKiyoriAccessibilityAction(context)
                    true
                }

                KiyoriPermissionActionKind.CONFIGURE_SHIZUKU -> {
                    waitingForActivityReturn = performKiyoriShizukuAction(context) {
                        pagerScope.launch {
                            if (generation != authorizationGeneration) return@launch
                            if (it) {
                                try {
                                    activateKiyoriShizukuExecution()
                                } catch (error: Exception) {
                                    KiyoriLogger.e(
                                        "KiyoriOnboarding",
                                        "Shizuku granted but execution state activation failed",
                                        error,
                                    )
                                }
                            }
                            if (generation != authorizationGeneration) return@launch
                            waitingForExternalSettings = false
                            refreshPermissions()
                        }
                    }
                    true
                }

                KiyoriPermissionActionKind.REQUEST_ROOT -> {
                    RootAuthorizer.requestRootPermission(context.applicationContext) {
                        pagerScope.launch {
                            if (generation != authorizationGeneration) return@launch
                            waitingForExternalSettings = false
                            refreshPermissions()
                        }
                    }
                    true
                }

                KiyoriPermissionActionKind.REQUEST_RUNTIME,
                KiyoriPermissionActionKind.NONE,
                -> false
            }
        } catch (error: Exception) {
            KiyoriLogger.e(
                "KiyoriOnboarding",
                "无法打开或请求首次启动权限: $permissionId",
                error,
            )
            feedback.show(formatKiyoriPermissionActionFailure(context, permissionId))
            false
        }
    }

    val runtimePermissionLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            runtimeRequestInFlight = false
            refreshPermissions()
        }

    DisposableEffect(lifecycleOwner, context) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    refreshPermissions()
                    if (waitingForActivityReturn) {
                        waitingForActivityReturn = false
                        waitingForExternalSettings = false
                    }
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 进入权限步骤时执行一次非侵入式 Root 探测，确保首次引导与重看引导的 Root 状态实时准确。
    LaunchedEffect(currentStep, context) {
        if (currentStep == KiyoriOnboardingStep.PERMISSIONS) {
            withContext(Dispatchers.IO) {
                RootAuthorizer.checkRootStatus(context.applicationContext)
            }
            refreshPermissions()
        }
    }

    LaunchedEffect(
        authorizationActive,
        permissionQueueNames,
        runtimeRequestInFlight,
        waitingForExternalSettings,
        authorizationNeedsContinue,
    ) {
        if (!authorizationActive || runtimeRequestInFlight || waitingForExternalSettings ||
            authorizationNeedsContinue) {
            return@LaunchedEffect
        }
        val queue = permissionQueueNames.map(KiyoriPermissionId::valueOf)
            .filter(permissionSnapshot::canSelect)
        if (queue.isEmpty()) {
            permissionQueueNames = emptyList()
            authorizationActive = false
            refreshPermissions()
            return@LaunchedEffect
        }
        val runtimeIds =
            queue.filter { permissionId ->
                isKiyoriRuntimePermission(permissionId) &&
                    resolveKiyoriPermissionAction(
                        permissionId = permissionId,
                        status = permissionSnapshot.status(permissionId),
                    ) == KiyoriPermissionActionKind.REQUEST_RUNTIME
            }
        if (runtimeIds.isNotEmpty()) {
            permissionQueueNames =
                queue
                    .filterNot(::isKiyoriRuntimePermission)
                    .map(KiyoriPermissionId::name)
            runtimeRequestInFlight = true
            authorizationNeedsContinue = true
            try {
                runtimePermissionLauncher.launch(
                    kiyoriRuntimePermissionsForSdk(
                        sdkInt = Build.VERSION.SDK_INT,
                        selectedPermissionIds = runtimeIds.toSet(),
                    ).toTypedArray(),
                )
            } catch (error: Exception) {
                runtimeRequestInFlight = false
                stopAuthorization()
                KiyoriLogger.e("KiyoriOnboarding", "无法发起所选运行时权限请求", error)
                feedback.show(formatKiyoriPermissionActionFailure(context, runtimeIds.first()))
            }
            return@LaunchedEffect
        }
        val permissionId = queue.first()
        permissionQueueNames = queue.drop(1).map(KiyoriPermissionId::name)
        authorizationGeneration++
        waitingForExternalSettings = true
        waitingForActivityReturn = kiyoriPermissionReturnsViaActivity(
            resolveKiyoriPermissionAction(permissionId, permissionSnapshot.status(permissionId)),
            permissionSnapshot.status(permissionId),
        )
        // 返回后只刷新事实，下一项必须由用户继续，避免连续拉起系统设置或自动退出引导。
        authorizationNeedsContinue = true
        val launched = handlePermissionAction(permissionId)
        if (!launched) {
            waitingForActivityReturn = false
            waitingForExternalSettings = false
        }
    }

    fun startAuthorization() {
        if (authorizationActive || runtimeRequestInFlight || navigationBusy || completionDispatched ||
            currentStep != KiyoriOnboardingStep.PERMISSIONS) return
        refreshPermissions()
        val selectable =
            sanitizeKiyoriPermissionSelection(
                snapshot = permissionSnapshot,
                selectedPermissionIds = selectedPermissionIds,
            )
        if (selectable.isEmpty()) {
            completeOnboarding()
            return
        }
        persistSelection(selectable)
        authorizationGeneration++
        authorizationNeedsContinue = false
        permissionQueueNames =
            orderKiyoriPermissionIdsForAuthorization(selectable.toList()).map(KiyoriPermissionId::name)
        authorizationActive = true
    }

    val handleBack: () -> Unit = {
        when {
            selectedLegalDocument != null -> selectedLegalDocument = null
            runtimeRequestInFlight -> Unit
            authorizationActive -> stopAuthorization()
            navigationBusy -> Unit
            currentStep == KiyoriOnboardingStep.WELCOME ->
                if (onExitReview != null) onExitReview() else context.findActivity().finish()
            else -> previousKiyoriOnboardingStep(currentStep)?.let { moveTo(it) }
        }
    }

    val pagerInputEnabled =
        shouldEnableKiyoriOnboardingPagerInput(
            interactionLocked = authorizationActive || runtimeRequestInFlight ||
                navigationInFlight || completionDispatched || showAgreementExitConfirmation,
        )

    KiyoriOnboardingPresentation(reviewing = onExitReview != null, onBack = handleBack) {
        KiyoriOnboardingTheme {
            val onboardingMist = kiyoriMistBackdropColors()
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
            ) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .kiyoriMistBackdrop(onboardingMist)
                        .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            val legalDocument = selectedLegalDocument
            if (legalDocument != null) {
                KiyoriAgreementDocumentScreen(
                    document = legalDocument,
                    onBack = { selectedLegalDocument = null },
                    modifier = Modifier.weight(1f),
                )
            } else {
                OnboardingProgressHeader(
                    step = currentStep,
                    onBack = handleBack,
                    showBack = currentStep != KiyoriOnboardingStep.WELCOME || onExitReview != null,
                    reviewing = onExitReview != null,
                    // 滚动互斥在 moveTo 内校验，不让拖动反复切换按钮禁用配色。
                    enabled = !authorizationActive && !completionDispatched,
                    canStartTap = { !navigationBusy },
                    backLabel = if (currentStep == KiyoriOnboardingStep.WELCOME && onExitReview != null)
                        stringResource(R.string.kiyori_onboarding_review_return)
                    else stringResource(R.string.kiyori_onboarding_back),
                    onSkipIntroduction = { sourceStep ->
                        moveTo(KiyoriOnboardingStep.AGREEMENT, sourceStep, skipIntroduction = true)
                    },
                )
                pageStateHolder.SaveableStateProvider("onboarding_pages") {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.weight(1f).widthIn(max = 1080.dp).fillMaxWidth(),
                        userScrollEnabled = pagerInputEnabled,
                        flingBehavior = pagerFlingBehavior,
                        beyondViewportPageCount = 1,
                        key = { pageIndex -> KiyoriOnboardingStep.entries[pageIndex].name },
                    ) { pageIndex ->
                        when (KiyoriOnboardingStep.entries[pageIndex]) {
                            KiyoriOnboardingStep.WELCOME ->
                                KiyoriWelcomePage(
                                    navigationEnabled = !completionDispatched,
                                    canStartTap = { !navigationBusy && pagerState.settledPage == pageIndex },
                                    onNext = {
                                        moveTo(KiyoriOnboardingStep.BROWSER_AND_MEDIA, KiyoriOnboardingStep.WELCOME)
                                    },
                                )

                            KiyoriOnboardingStep.BROWSER_AND_MEDIA ->
                                FeatureIntroductionPage(
                                    navigationEnabled = !completionDispatched,
                                    canStartTap = { !navigationBusy && pagerState.settledPage == pageIndex },
                                    eyebrow = stringResource(R.string.onb_p2_eyebrow),
                                    title = stringResource(R.string.onb_p2_headline),
                                    description = stringResource(R.string.onb_p2_lede),
                                    featureCards =
                                        listOf(
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.Shield,
                                                role = KiyoriIconRole.SECURITY,
                                                title = stringResource(R.string.onb_card_adblock_title),
                                                description = stringResource(R.string.onb_card_adblock_line1) + "\n" +
                                                    stringResource(R.string.onb_card_adblock_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.Download,
                                                role = KiyoriIconRole.DOWNLOAD,
                                                title = stringResource(R.string.onb_card_download_title),
                                                description = stringResource(R.string.onb_card_download_line1) + "\n" +
                                                    stringResource(R.string.onb_card_download_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.PlayCircle,
                                                role = KiyoriIconRole.VIDEO,
                                                title = stringResource(R.string.onb_card_video_title),
                                                description = stringResource(R.string.onb_card_video_line1) + "\n" +
                                                    stringResource(R.string.onb_card_video_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.Audiotrack,
                                                role = KiyoriIconRole.AUDIO,
                                                title = stringResource(R.string.onb_card_music_title),
                                                description = stringResource(R.string.onb_card_music_line1) + "\n" +
                                                    stringResource(R.string.onb_card_music_line2),
                                            ),
                                        ),
                                    step = KiyoriOnboardingStep.BROWSER_AND_MEDIA,
                                    onNext = {
                                        moveTo(KiyoriOnboardingStep.AI_ASSISTANT, KiyoriOnboardingStep.BROWSER_AND_MEDIA)
                                    },
                                    nextLabel = stringResource(R.string.onb_p2_cta),
                                )

                            KiyoriOnboardingStep.AI_ASSISTANT ->
                                FeatureIntroductionPage(
                                    navigationEnabled = !completionDispatched,
                                    canStartTap = { !navigationBusy && pagerState.settledPage == pageIndex },
                                    eyebrow = stringResource(R.string.onb_p3_eyebrow),
                                    title = stringResource(R.string.onb_p3_headline),
                                    description = stringResource(R.string.onb_p3_lede),
                                    featureCards =
                                        listOf(
                                            OnboardingFeatureCard(
                                                badge = stringResource(R.string.onb_badge_setup),
                                                icon = Icons.Outlined.Tune,
                                                role = KiyoriIconRole.AI,
                                                title = stringResource(R.string.onb_card_model_title),
                                                description = stringResource(R.string.onb_card_model_line1) + "\n" +
                                                    stringResource(R.string.onb_card_model_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                badge = stringResource(R.string.onb_badge_setup),
                                                icon = Icons.Outlined.Mic,
                                                role = KiyoriIconRole.AUDIO,
                                                title = stringResource(R.string.onb_card_voice_title),
                                                description = stringResource(R.string.onb_card_voice_line1) + "\n" +
                                                    stringResource(R.string.onb_card_voice_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.Memory,
                                                role = KiyoriIconRole.MEMORY,
                                                title = stringResource(R.string.onb_card_memory_title),
                                                description = stringResource(R.string.onb_card_memory_line1) + "\n" +
                                                    stringResource(R.string.onb_card_memory_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = KiyoriActionIcons.toolbox,
                                                role = KiyoriIconRole.TOOLS,
                                                title = stringResource(R.string.onb_card_toolbox_title),
                                                description = stringResource(R.string.onb_card_toolbox_line1) + "\n" +
                                                    stringResource(R.string.onb_card_toolbox_line2),
                                            ),
                                        ),
                                    step = KiyoriOnboardingStep.AI_ASSISTANT,
                                    onNext = {
                                        moveTo(KiyoriOnboardingStep.FILES_AND_TOOLS, KiyoriOnboardingStep.AI_ASSISTANT)
                                    },
                                    nextLabel = stringResource(R.string.onb_p3_cta),
                                )

                            KiyoriOnboardingStep.FILES_AND_TOOLS ->
                                FeatureIntroductionPage(
                                    navigationEnabled = !completionDispatched,
                                    canStartTap = { !navigationBusy && pagerState.settledPage == pageIndex },
                                    eyebrow = stringResource(R.string.onb_p4_eyebrow),
                                    title = stringResource(R.string.onb_p4_headline),
                                    description = stringResource(R.string.onb_p4_lede),
                                    featureCards =
                                        listOf(
                                            OnboardingFeatureCard(
                                                badge = stringResource(R.string.onb_badge_setup),
                                                icon = Icons.Outlined.Terminal,
                                                role = KiyoriIconRole.TERMINAL,
                                                title = stringResource(R.string.onb_card_terminal_title),
                                                description = stringResource(R.string.onb_card_terminal_line1) + "\n" +
                                                    stringResource(R.string.onb_card_terminal_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.AccountTree,
                                                role = KiyoriIconRole.AUTOMATION,
                                                title = stringResource(R.string.onb_card_workflow_title),
                                                description = stringResource(R.string.onb_card_workflow_line1) + "\n" +
                                                    stringResource(R.string.onb_card_workflow_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.Palette,
                                                role = KiyoriIconRole.APPEARANCE,
                                                title = stringResource(R.string.onb_card_theme_title),
                                                description = stringResource(R.string.onb_card_theme_line1) + "\n" +
                                                    stringResource(R.string.onb_card_theme_line2),
                                            ),
                                            OnboardingFeatureCard(
                                                icon = Icons.Outlined.Backup,
                                                role = KiyoriIconRole.BACKUP,
                                                title = stringResource(R.string.onb_card_backup_title),
                                                description = stringResource(R.string.onb_card_backup_line1) + "\n" +
                                                    stringResource(R.string.onb_card_backup_line2),
                                            ),
                                        ),
                                    step = KiyoriOnboardingStep.FILES_AND_TOOLS,
                                    onNext = {
                                        moveTo(KiyoriOnboardingStep.AGREEMENT, KiyoriOnboardingStep.FILES_AND_TOOLS)
                                    },
                                    nextLabel = stringResource(R.string.onb_p4_cta),
                                )

                            KiyoriOnboardingStep.AGREEMENT ->
                                KiyoriOnboardingAgreementPage(
                                    checked = agreementChecked,
                                    userAgreementRead = userAgreementRead,
                                    privacyPolicyRead = privacyPolicyRead,
                                    onCheckedChange = {
                                        if (!agreementAcceptedState) agreementChecked = it
                                    },
                                    onOpenUserAgreement = {
                                        if (!navigationBusy && currentStep == KiyoriOnboardingStep.AGREEMENT) {
                                            userAgreementRead = true
                                            selectedLegalDocument = KiyoriLegalDocument.USER_AGREEMENT
                                        }
                                    },
                                    onOpenPrivacyPolicy = {
                                        if (!navigationBusy && currentStep == KiyoriOnboardingStep.AGREEMENT) {
                                            privacyPolicyRead = true
                                            selectedLegalDocument = KiyoriLegalDocument.PRIVACY_POLICY
                                        }
                                    },
                                    onDecline = {
                                        if (navigationBusy || currentStep != KiyoriOnboardingStep.AGREEMENT) return@KiyoriOnboardingAgreementPage
                                        if (onExitReview != null) onExitReview() else showAgreementExitConfirmation = true
                                    },
                                    onAccept = {
                                        if (navigationBusy || currentStep != KiyoriOnboardingStep.AGREEMENT) return@KiyoriOnboardingAgreementPage
                                        if (!agreementAcceptedState) {
                                            onAgreementAccepted()
                                            agreementAcceptedState = true
                                            agreementChecked = true
                                        }
                                        moveTo(KiyoriOnboardingStep.PERMISSIONS, KiyoriOnboardingStep.AGREEMENT)
                                    },
                                    agreementAlreadyAccepted = agreementAcceptedState,
                                    interactionEnabled = !completionDispatched,
                                    reviewing = onExitReview != null,
                                    canStartTap = { !navigationBusy && pagerState.settledPage == pageIndex },
                                )

                            KiyoriOnboardingStep.PERMISSIONS ->
                                KiyoriPermissionAuthorizationPage(
                                    snapshot = permissionSnapshot,
                                    selectedPermissionIds = selectedPermissionIds,
                                    authorizationActive = authorizationActive,
                                    waitingForExternalSettings = waitingForExternalSettings || runtimeRequestInFlight,
                                    navigationEnabled = !completionDispatched && !runtimeRequestInFlight,
                                    canStartTap = { !navigationBusy && pagerState.settledPage == pageIndex },
                                    reviewing = onExitReview != null,
                                    authorizationNeedsContinue = authorizationNeedsContinue,
                                    remainingCount = permissionQueueNames.count {
                                        permissionSnapshot.canSelect(KiyoriPermissionId.valueOf(it))
                                    },
                                    onContinueAuthorization = { authorizationNeedsContinue = false },
                                    onStopAuthorization = ::stopAuthorization,
                                    onFinish = ::completeOnboarding,
                                    onTogglePermission = { permissionId ->
                                        if (!authorizationActive && !navigationBusy &&
                                            currentStep == KiyoriOnboardingStep.PERMISSIONS &&
                                            permissionSnapshot.canSelect(permissionId)
                                        ) {
                                            selectedPermissionIds =
                                                if (permissionId in selectedPermissionIds) {
                                                    selectedPermissionIds - permissionId
                                                } else {
                                                    selectedPermissionIds + permissionId
                                                }
                                            persistSelection(selectedPermissionIds)
                                        }
                                    },
                                    onClearSelection = {
                                        if (!authorizationActive && !navigationBusy &&
                                            currentStep == KiyoriOnboardingStep.PERMISSIONS) {
                                            selectedPermissionIds = emptySet()
                                            persistSelection(emptySet())
                                        }
                                    },
                                    onSelectAll = {
                                        if (!authorizationActive && !navigationBusy &&
                                            currentStep == KiyoriOnboardingStep.PERMISSIONS
                                        ) {
                                            selectedPermissionIds = permissionSnapshot.selectable.toSet()
                                            persistSelection(selectedPermissionIds)
                                        }
                                    },
                                    onAuthorize = ::startAuthorization,
                                )
                        }
                    }
                }
            }
            }
            SnackbarHost(
                hostState = feedback.hostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 12.dp),
            )
            if (showAgreementExitConfirmation) {
                KiyoriConfirmDialog(
                    title = stringResource(R.string.onb_p5_exit_title),
                    message = stringResource(R.string.onb_p5_exit_body),
                    confirmText = stringResource(R.string.onb_p5_exit_confirm),
                    dismissText = stringResource(R.string.onb_p5_exit_cancel),
                    destructive = true,
                    onConfirm = {
                        showAgreementExitConfirmation = false
                        context.findActivity().finish()
                    },
                    onDismiss = { showAgreementExitConfirmation = false },
                )
            }
            }
            }
        }
    }
}

@Composable
private fun KiyoriOnboardingPresentation(
    reviewing: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (reviewing) {
        // 独立窗口隔离设置页的触摸与焦点，不消费子级 Final pass（那会取消拖动）。
        // Dialog 的系统 Back 必须经 onDismissRequest 回到同一个步骤处理器，
        // 不能依赖 Activity 的 BackHandler，否则会整段退出或吞掉返回。
        Dialog(
            onDismissRequest = onBack,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
            ),
            content = content,
        )
    } else {
        BackHandler(onBack = onBack)
        content()
    }
}

@Composable
private fun OnboardingProgressHeader(
    step: KiyoriOnboardingStep,
    onBack: () -> Unit,
    showBack: Boolean,
    reviewing: Boolean,
    enabled: Boolean,
    canStartTap: () -> Boolean,
    backLabel: String,
    onSkipIntroduction: (KiyoriOnboardingStep) -> Unit,
) {
    val backGesture = remember { KiyoriOnboardingTapGesture() }
    val skipInteractionSource = remember { MutableInteractionSource() }
    val latestSkip = rememberUpdatedState(onSkipIntroduction)
    val latestCanStartTap = rememberUpdatedState(canStartTap)
    val palette = currentKiyoriOnboardingColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val pageAnnouncement = stringResource(
        R.string.kiyori_onboarding_page_announcement,
        step.ordinal + 1,
        KiyoriOnboardingStep.entries.size,
        stringResource(step.onboardingLabelResId),
    )
    Column(
        Modifier.widthIn(max = 1080.dp).fillMaxWidth()
            // 只有稳定的当前页播报；预组合页不能各自声明 paneTitle 抢焦点。
            .semantics { paneTitle = pageAnnouncement }
            .padding(horizontal = 8.dp),
    ) {
        // 六页共用参考稿的 48dp 顶栏；返回槽位始终保留，避免页间横向抖动。
        Row(
            Modifier.fillMaxWidth().height(KiyoriOnboardingMetrics.TopBarHeight.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) {
                IconButton(
                    onClick = onBack,
                    enabled = enabled,
                    modifier = Modifier.size(48.dp).onboardingTapOnly(backGesture) { latestCanStartTap.value() },
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, backLabel)
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
            Row(
                Modifier.weight(1f).padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(step.onboardingLabelResId),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (reviewing) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = palette.primaryWeak,
                    ) {
                        Text(
                            text = "重看",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onPrimaryWeak,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1,
                        )
                    }
                }
                Text(
                    stringResource(R.string.kiyori_onboarding_progress, step.ordinal + 1, KiyoriOnboardingStep.entries.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (step.ordinal < KiyoriOnboardingStep.AGREEMENT.ordinal) {
                TextButton(
                    // 仅键盘/无障碍经过原生 onClick；触摸由下方唯一识别器完整校验。
                    onClick = { if (latestCanStartTap.value()) onSkipIntroduction(step) },
                    enabled = enabled,
                    interactionSource = skipInteractionSource,
                    modifier = Modifier.onboardingSkipTap(
                        step = step,
                        enabled = enabled,
                        interactionSource = skipInteractionSource,
                        canStartTap = { latestCanStartTap.value() },
                        onTap = { latestSkip.value(step) },
                    ),
                ) {
                    Text(
                        stringResource(R.string.onb_skip),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 2.dp)
                .clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(KiyoriOnboardingMetrics.ProgressGap.dp),
        ) {
            KiyoriOnboardingStep.entries.forEach { item ->
                val isActive = item.ordinal <= step.ordinal
                val segmentColor by animateColorAsState(
                    targetValue = if (isActive) MaterialTheme.colorScheme.primary else palette.outline,
                    animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                    label = "onboardingProgressSegment",
                )
                Box(
                    Modifier
                        .weight(1f)
                        .height(KiyoriOnboardingMetrics.ProgressHeight.dp)
                        .clip(CircleShape)
                        .background(segmentColor)
                )
            }
        }
    }
}

// 跳过是唯一跨页动作，不能与 Material clickable 同时识别同一触摸。
// 在 Initial pass 接管 down，使原生 clickable 不再排队发送延迟 click；仍保留它的
// 键盘、TalkBack、焦点与语义。只有同一页内完整且未移动的 down/up 才执行跨页。
private fun Modifier.onboardingSkipTap(
    step: KiyoriOnboardingStep,
    enabled: Boolean,
    interactionSource: MutableInteractionSource,
    canStartTap: () -> Boolean,
    onTap: () -> Unit,
): Modifier = pointerInput(step, enabled, interactionSource) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val gesture = KiyoriOnboardingTapGesture()
        fun inBounds(position: androidx.compose.ui.geometry.Offset): Boolean =
            position.x >= 0f && position.y >= 0f && position.x < size.width && position.y < size.height
        gesture.begin(enabled && canStartTap() && !down.isConsumed && inBounds(down.position))
        down.consume()
        val press = PressInteraction.Press(down.position)
        if (enabled) interactionSource.tryEmit(press)
        var clicked = false
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pointer = event.changes.firstOrNull { it.id == down.id }
                // Android 可合并 MOVE；只比较最终位置会把“滑出再折返”误认为点击。
                val positions = pointer?.let { it.historical.map { sample -> sample.position } + it.position }
                    ?: emptyList()
                gesture.update(
                    distance = positions.maxOfOrNull { (it - down.position).getDistance() } ?: 0f,
                    touchSlop = viewConfiguration.touchSlop,
                    singlePointer = event.changes.size == 1 && pointer != null,
                    pressed = event.changes.any { it.pressed },
                    inBounds = positions.isNotEmpty() && positions.all(::inBounds),
                    consumed = event.changes.any { it.isConsumed },
                    allowed = enabled && canStartTap(),
                )
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            clicked = gesture.allowsClick
            if (clicked) onTap()
        } finally {
            gesture.end()
            if (enabled) interactionSource.tryEmit(
                if (clicked) PressInteraction.Release(press) else PressInteraction.Cancel(press),
            )
        }
    }
}

// 固定操作栏没有纵向滚动父级替它取消拖动。必须在原生 clickable 看到抬起之前
// 消费无效的 up：onClick 可能异步派发，不能在 Final pass 后重置资格并让它复活。
// 不消费移动事件，Pager 仍持有横向拖动；键盘和无障碍走原生 onClick，不受旧触摸影响。
private fun Modifier.onboardingTapOnly(
    gesture: KiyoriOnboardingTapGesture,
    canStartTap: () -> Boolean = { true },
): Modifier = pointerInput(gesture) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        gesture.begin(allowed = canStartTap())
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pointer = event.changes.firstOrNull { it.id == down.id }
                gesture.update(
                    distance = pointer?.let {
                        (it.historical.map { sample -> sample.position } + it.position)
                            .maxOf { position -> (position - down.position).getDistance() }
                    } ?: 0f,
                    touchSlop = viewConfiguration.touchSlop,
                    singlePointer = event.changes.size == 1 && pointer != null,
                    pressed = event.changes.any { it.pressed },
                    allowed = canStartTap(),
                )
                if (!gesture.allowsClick) {
                    event.changes.filter { it.previousPressed && !it.pressed }.forEach { it.consume() }
                }
                awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
        } finally {
            gesture.end()
        }
    }
}

@Composable
private fun Modifier.onboardingTapOnly(canStartTap: () -> Boolean): Modifier {
    val gesture = remember { KiyoriOnboardingTapGesture() }
    val latestCanStartTap = rememberUpdatedState(canStartTap)
    return onboardingTapOnly(gesture) { latestCanStartTap.value() }
}

private val KiyoriOnboardingStep.onboardingLabelResId: Int
    get() =
        when (this) {
            KiyoriOnboardingStep.WELCOME -> R.string.onb_p1_nav
            KiyoriOnboardingStep.BROWSER_AND_MEDIA -> R.string.onb_p2_nav
            KiyoriOnboardingStep.AI_ASSISTANT -> R.string.onb_p3_nav
            KiyoriOnboardingStep.FILES_AND_TOOLS -> R.string.onb_p4_nav
            KiyoriOnboardingStep.AGREEMENT -> R.string.onb_p5_nav
            KiyoriOnboardingStep.PERMISSIONS -> R.string.onb_p6_nav
        }

@Composable
private fun OnboardingEyebrow(
    text: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .width(16.dp)
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private data class OnboardingFeatureCard(
    val icon: ImageVector,
    val role: KiyoriIconRole,
    val title: String,
    val description: String,
    val badge: String? = null,
)

@Composable
private fun OnboardingFeatureGrid(cards: List<OnboardingFeatureCard>) {
    Box(Modifier.fillMaxWidth()) {
        // 四张卡片始终保持 2×2；大字体只增加行高和卡片高度，正文通过纵向滚动完整阅读。
        val columns = 2
        Column(verticalArrangement = Arrangement.spacedBy(KiyoriOnboardingMetrics.GridGap.dp)) {
            cards.chunked(columns).forEach { rowCards ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(KiyoriOnboardingMetrics.GridGap.dp),
                ) {
                    rowCards.forEach { card ->
                        OnboardingFeatureCardSurface(card, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingFeatureCardSurface(
    card: OnboardingFeatureCard,
    modifier: Modifier = Modifier,
) {
    val palette = currentKiyoriOnboardingColors()
    val colors = onboardingIconColors(card.role)
    val descriptionLines = card.description.split('\n', limit = 2)
    Surface(
        modifier =
            modifier
                .defaultMinSize(minHeight = KiyoriOnboardingMetrics.CardMinHeight.dp)
                .shadow(1.dp, KiyoriUiShapes.card, clip = false)
                .semantics(mergeDescendants = true) {},
        shape = KiyoriUiShapes.card,
        color = palette.surface,
        border = BorderStroke(1.dp, palette.outline),
    ) {
        Column(
            modifier = Modifier.padding(KiyoriOnboardingMetrics.CardPadding.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    modifier = Modifier.size(KiyoriOnboardingMetrics.IconBox.dp),
                    shape = KiyoriUiShapes.control,
                    color = colors.container,
                    contentColor = colors.icon,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        com.kiyori.ui.components.KiyoriFolderIcon(
                            imageVector = card.icon,
                            contentDescription = null,
                            modifier = Modifier.size(KiyoriOnboardingMetrics.IconSize.dp),
                        )
                    }
                }
                card.badge?.let { badge ->
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = palette.primaryWeak,
                    ) {
                        Text(
                            badge,
                            Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.onPrimaryWeak,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                card.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(5.dp))
            Text(
                text = descriptionLines.first(),
                style = MaterialTheme.typography.bodySmall,
                color = palette.onSurfaceVariant,
            )
            if (descriptionLines.size > 1) {
                Text(
                    text = descriptionLines[1],
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun KiyoriWelcomePage(
    onNext: () -> Unit,
    navigationEnabled: Boolean,
    canStartTap: () -> Boolean,
) {
    val featureCards =
        listOf(
            OnboardingFeatureCard(
                icon = Icons.Outlined.Language,
                role = KiyoriIconRole.BROWSER,
                title = stringResource(R.string.onb_card_browser_title),
                description = stringResource(R.string.onb_card_browser_line1) + "\n" +
                    stringResource(R.string.onb_card_browser_line2),
            ),
            OnboardingFeatureCard(
                icon = KiyoriActionIcons.aiAssistant,
                role = KiyoriIconRole.AI,
                title = stringResource(R.string.onb_card_ai_title),
                description = stringResource(R.string.onb_card_ai_line1) + "\n" +
                    stringResource(R.string.onb_card_ai_line2),
            ),
            OnboardingFeatureCard(
                icon = Icons.Outlined.Apps,
                role = KiyoriIconRole.TOOLS,
                title = stringResource(R.string.onb_card_miniapp_title),
                description = stringResource(R.string.onb_card_miniapp_line1) + "\n" +
                    stringResource(R.string.onb_card_miniapp_line2),
            ),
            OnboardingFeatureCard(
                icon = Icons.Outlined.Folder,
                role = KiyoriIconRole.FOLDER,
                title = stringResource(R.string.onb_card_files_title),
                description = stringResource(R.string.onb_card_files_line1) + "\n" +
                    stringResource(R.string.onb_card_files_line2),
            ),
        )
    FeatureIntroductionPage(
        navigationEnabled = navigationEnabled,
        canStartTap = canStartTap,
        eyebrow = stringResource(R.string.onb_p1_eyebrow),
        title = stringResource(R.string.onb_p1_headline),
        description = stringResource(R.string.onb_p1_lede),
        featureCards = featureCards,
        step = KiyoriOnboardingStep.WELCOME,
        onNext = onNext,
        nextLabel = stringResource(R.string.onb_p1_cta),
    )
}

@Composable
private fun OnboardingFeatureIntroduction(
    eyebrow: String?,
    title: String,
    description: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (eyebrow != null) {
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 22.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                OnboardingEyebrow(
                    text = eyebrow,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(),
        ) {
            Text(
                text = title,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = resolveKiyoriOnboardingTitleAlignment(eyebrow),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier =
                Modifier
                    .fillMaxWidth(),
        ) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal fun resolveKiyoriOnboardingTitleAlignment(eyebrow: String?): TextAlign =
    if (eyebrow == null) {
        TextAlign.Center
    } else {
        TextAlign.Start
    }

@Composable
private fun FeatureIntroductionPage(
    navigationEnabled: Boolean,
    canStartTap: () -> Boolean,
    eyebrow: String?,
    title: String,
    description: String,
    featureCards: List<OnboardingFeatureCard>,
    step: KiyoriOnboardingStep,
    onNext: () -> Unit,
    nextLabel: String,
) {
    check(featureCards.size == 4) {
        "Every Kiyori onboarding introduction page must contain exactly four feature cards"
    }
    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 20.dp),
    ) {
        val useTwoColumns = maxWidth >= 720.dp && LocalDensity.current.fontScale < 1.3f
        val showMap = maxWidth >= 300.dp && maxHeight >= 440.dp && LocalDensity.current.fontScale < 1.3f
        val titleBlock: @Composable () -> Unit = {
            if (showMap) {
                OnboardingNavigationMap(step)
                Spacer(Modifier.height(16.dp))
            }
            OnboardingFeatureIntroduction(eyebrow, title, description)
        }
        Column(modifier = Modifier.fillMaxSize()) {
            // 正文与固定操作栏分配实际高度，不用固定 96dp 覆盖层猜测按钮在大字体下的高度。
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(top = 12.dp, bottom = 20.dp),
            ) {
                if (useTwoColumns) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(Modifier.weight(1f)) { titleBlock() }
                        Box(Modifier.weight(1f)) { OnboardingFeatureGrid(featureCards) }
                    }
                } else {
                    titleBlock()
                    Spacer(Modifier.height(14.dp))
                    OnboardingFeatureGrid(featureCards)
                }
                Spacer(Modifier.height(11.dp))
                Text(
                    stringResource(when (step) {
                        KiyoriOnboardingStep.WELCOME -> R.string.onb_p1_note
                        KiyoriOnboardingStep.BROWSER_AND_MEDIA -> R.string.onb_p2_note
                        KiyoriOnboardingStep.AI_ASSISTANT -> R.string.onb_p3_note
                        else -> R.string.onb_p4_note
                    }),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OnboardingBottomActions {
                OnboardingPrimaryButton(
                    text = nextLabel,
                    onClick = onNext,
                    enabled = navigationEnabled,
                    canStartTap = canStartTap,
                )
            }
        }
    }
}

@Composable
private fun OnboardingPrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    loading: Boolean = false,
    canStartTap: () -> Boolean = { true },
) {
    val palette = currentKiyoriOnboardingColors()
    val gesture = remember { KiyoriOnboardingTapGesture() }
    val latestCanStartTap = rememberUpdatedState(canStartTap)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = palette.onPrimary,
                disabledContainerColor = palette.outline,
                disabledContentColor = palette.onSurfaceVariant,
            ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = KiyoriOnboardingMetrics.PrimaryButtonHeight.dp)
                .onboardingTapOnly(gesture) { latestCanStartTap.value() },
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f),
                strokeWidth = 2.dp,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun OnboardingBottomActions(content: @Composable () -> Unit) {
    val palette = currentKiyoriOnboardingColors()
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to palette.background.copy(alpha = 0f),
                        0.42f to palette.background,
                        1f to palette.background,
                    ),
                )
                .padding(top = 16.dp, bottom = 16.dp),
    ) {
        content()
    }
}

@Composable
private fun OnboardingNavigationMap(step: KiyoriOnboardingStep) {
    val palette = currentKiyoriOnboardingColors()
    val panelStates =
        when (step) {
            KiyoriOnboardingStep.WELCOME -> listOf(true, true, true)
            KiyoriOnboardingStep.BROWSER_AND_MEDIA -> listOf(true, false, false)
            KiyoriOnboardingStep.AI_ASSISTANT,
            KiyoriOnboardingStep.FILES_AND_TOOLS,
            -> listOf(false, false, true)
            else -> listOf(false, false, false)
        }
    val barStates =
        when (step) {
            KiyoriOnboardingStep.WELCOME -> setOf(0, 1, 2, 3, 4)
            KiyoriOnboardingStep.BROWSER_AND_MEDIA -> setOf(1, 2)
            KiyoriOnboardingStep.FILES_AND_TOOLS -> setOf(2, 3, 4)
            else -> emptySet()
        }
    val panels =
        listOf(
            Triple(Icons.Outlined.Download, stringResource(R.string.kiyori_onboarding_map_left), false),
            Triple(Icons.Outlined.Home, stringResource(R.string.kiyori_onboarding_map_home), true),
            Triple(KiyoriActionIcons.aiAssistant, stringResource(R.string.kiyori_onboarding_map_ai), false),
        )
    Surface(
        modifier = Modifier.fillMaxWidth().height(KiyoriOnboardingMetrics.MapHeight.dp),
        shape = KiyoriUiShapes.card,
        color = palette.surface,
        border = BorderStroke(1.dp, palette.outline),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                panels.forEachIndexed { index, (icon, label, isMiddle) ->
                    OnboardingNavigationPanel(
                        icon = icon,
                        label = label,
                        active = panelStates[index],
                        isMiddle = isMiddle,
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(
                modifier =
                    Modifier
                        .width(104.dp)
                        .height(15.dp)
                        .clip(KiyoriUiShapes.extraSmall)
                        .drawBehind {
                            drawRoundRect(
                                color = palette.outline,
                                cornerRadius = CornerRadius(4.dp.toPx()),
                                style = Stroke(width = 1.dp.toPx()),
                            )
                        }
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                repeat(5) { index ->
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(KiyoriUiShapes.extraSmall)
                            .background(if (index in barStates) palette.primary else palette.outline),
                    )
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                stringResource(when (step) {
                    KiyoriOnboardingStep.WELCOME -> R.string.onb_p1_map_cap
                    KiyoriOnboardingStep.BROWSER_AND_MEDIA -> R.string.onb_p2_map_cap
                    KiyoriOnboardingStep.AI_ASSISTANT -> R.string.onb_p3_map_cap
                    else -> R.string.onb_p4_map_cap
                }),
                style = MaterialTheme.typography.labelSmall,
                color = palette.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OnboardingNavigationPanel(
    icon: ImageVector,
    label: String,
    active: Boolean,
    isMiddle: Boolean,
) {
    val palette = currentKiyoriOnboardingColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val shape = KiyoriUiShapes.small
    val bgColor by animateColorAsState(
        targetValue = if (active) palette.primaryWeak else palette.surface,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "onboardingPanelBg",
    )
    val strokeColor by animateColorAsState(
        targetValue = if (active) palette.primary else palette.outline,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "onboardingPanelStroke",
    )
    val iconColor by animateColorAsState(
        targetValue = if (active) palette.primary else palette.onSurfaceVariant,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "onboardingPanelIcon",
    )
    Box(
        modifier =
            Modifier
                .width(if (isMiddle) 104.dp else 74.dp)
                .height(if (isMiddle) 56.dp else 50.dp)
                .clip(shape)
                .background(bgColor)
                .drawBehind {
                    drawRoundRect(
                        color = strokeColor,
                        cornerRadius = CornerRadius(8.dp.toPx()),
                        style =
                            Stroke(
                                width = if (active) 1.3.dp.toPx() else 1.dp.toPx(),
                                pathEffect =
                                    if (active) null else PathEffect.dashPathEffect(
                                        floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                                    ),
                            ),
                    )
                },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = iconColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) palette.onPrimaryWeak else palette.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun KiyoriOnboardingAgreementPage(
    checked: Boolean,
    userAgreementRead: Boolean,
    privacyPolicyRead: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenUserAgreement: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onDecline: () -> Unit,
    onAccept: () -> Unit,
    agreementAlreadyAccepted: Boolean,
    interactionEnabled: Boolean,
    reviewing: Boolean,
    canStartTap: () -> Boolean,
) {
    val palette = currentKiyoriOnboardingColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = KiyoriOnboardingMetrics.PagePadding.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 14.dp, bottom = 20.dp),
        ) {
            OnboardingFeatureIntroduction(
                eyebrow = stringResource(R.string.onb_p5_eyebrow),
                title = stringResource(R.string.onb_p5_headline),
                description = stringResource(R.string.onb_p5_lede),
            )
            Spacer(Modifier.height(12.dp))
            AgreementNotice()
            Spacer(Modifier.height(8.dp))
            AgreementDocumentCard(
                document = KiyoriLegalDocument.USER_AGREEMENT,
                description = stringResource(R.string.onb_p5_doc_terms_desc),
                read = userAgreementRead || agreementAlreadyAccepted,
                enabled = interactionEnabled,
                onClick = onOpenUserAgreement,
            )
            Spacer(Modifier.height(8.dp))
            AgreementDocumentCard(
                document = KiyoriLegalDocument.PRIVACY_POLICY,
                description = stringResource(R.string.onb_p5_doc_privacy_desc),
                read = privacyPolicyRead || agreementAlreadyAccepted,
                enabled = interactionEnabled,
                onClick = onOpenPrivacyPolicy,
            )
            Spacer(Modifier.height(9.dp))
            val checkboxContainer by animateColorAsState(
                targetValue = if (checked) palette.primaryWeak.copy(alpha = 0.55f) else palette.surface,
                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                label = "onboardingAgreeBg",
            )
            val checkboxBorder by animateColorAsState(
                targetValue = if (checked) palette.primary.copy(alpha = 0.5f) else palette.outline,
                animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
                label = "onboardingAgreeBorder",
            )
            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = checked,
                            enabled = !agreementAlreadyAccepted && interactionEnabled,
                            role = Role.Checkbox,
                            onValueChange = onCheckedChange,
                        ),
                shape = KiyoriUiShapes.control,
                color = checkboxContainer,
                border = BorderStroke(1.dp, checkboxBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                        enabled = !agreementAlreadyAccepted && interactionEnabled,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = stringResource(R.string.onb_p5_checkbox),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text =
                    stringResource(
                        R.string.onb_p5_version_line,
                        AgreementPreferences.CURRENT_AGREEMENT_VERSION,
                    ),
                style = MaterialTheme.typography.labelSmall,
                color = palette.onSurfaceVariant,
            )
        }
        OnboardingBottomActions {
            OnboardingPrimaryButton(
                text =
                    stringResource(
                        if (agreementAlreadyAccepted) R.string.onb_p5_cta_replay
                        else R.string.onb_p5_cta,
                    ),
                onClick = onAccept,
                enabled = interactionEnabled && checked,
                canStartTap = canStartTap,
            )
            TextButton(
                onClick = onDecline,
                enabled = interactionEnabled,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = KiyoriOnboardingMetrics.SecondaryButtonHeight.dp)
                        .onboardingTapOnly(canStartTap),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.onSurfaceVariant),
            ) {
                Text(
                    text =
                        stringResource(
                            if (reviewing) R.string.onb_p5_secondary_replay
                            else R.string.onb_p5_secondary,
                        ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun AgreementNotice() {
    val palette = currentKiyoriOnboardingColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = palette.info.copy(alpha = 0.6f),
        border = BorderStroke(0.8.dp, palette.primary.copy(alpha = 0.16f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AgreementNoticeItem(1, R.string.onb_p5_point1_title, R.string.onb_p5_point1_body)
            HorizontalDivider(thickness = 0.5.dp, color = palette.outline.copy(alpha = 0.5f))
            AgreementNoticeItem(2, R.string.onb_p5_point2_title, R.string.onb_p5_point2_body)
            HorizontalDivider(thickness = 0.5.dp, color = palette.outline.copy(alpha = 0.5f))
            AgreementNoticeItem(3, R.string.onb_p5_point3_title, R.string.onb_p5_point3_body)
        }
    }
}

@Composable
private fun AgreementNoticeItem(
    index: Int,
    titleResId: Int,
    bodyResId: Int,
) {
    val palette = currentKiyoriOnboardingColors()
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Surface(
            modifier = Modifier.padding(top = 1.dp).size(20.dp),
            shape = CircleShape,
            color = palette.primary.copy(alpha = 0.14f),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = index.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.primary,
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(titleResId),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(bodyResId),
                style = MaterialTheme.typography.bodySmall,
                color = palette.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AgreementDocumentCard(
    document: KiyoriLegalDocument,
    description: String,
    read: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = currentKiyoriOnboardingColors()
    val tone = onboardingIconColors(
        if (document == KiyoriLegalDocument.USER_AGREEMENT) KiyoriIconRole.DOCUMENT
        else KiyoriIconRole.SECURITY,
    )
    val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        shape = KiyoriUiShapes.control,
        color = palette.surface,
        border = BorderStroke(1.dp, if (read) greenColors.icon.copy(alpha = 0.35f) else palette.outline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(38.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(tone.container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector =
                        if (document == KiyoriLegalDocument.USER_AGREEMENT) {
                            Icons.Outlined.Description
                        } else {
                            Icons.Outlined.Security
                        },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = tone.icon,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(document.titleResId),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onSurfaceVariant,
                )
            }
            Surface(
                shape = KiyoriUiShapes.small,
                color = if (read) greenColors.container else MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (read) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = greenColors.icon,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                    Text(
                        text = stringResource(if (read) R.string.onb_doc_read else R.string.onb_doc_unread),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (read) greenColors.icon else palette.onSurfaceVariant,
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun KiyoriPermissionAuthorizationPage(
    snapshot: KiyoriPermissionSnapshot,
    selectedPermissionIds: Set<KiyoriPermissionId>,
    authorizationActive: Boolean,
    waitingForExternalSettings: Boolean,
    navigationEnabled: Boolean,
    canStartTap: () -> Boolean,
    reviewing: Boolean,
    authorizationNeedsContinue: Boolean,
    remainingCount: Int,
    onContinueAuthorization: () -> Unit,
    onStopAuthorization: () -> Unit,
    onFinish: () -> Unit,
    onTogglePermission: (KiyoriPermissionId) -> Unit,
    onClearSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onAuthorize: () -> Unit,
) {
    val palette = currentKiyoriOnboardingColors()
    val reducedMotion = rememberKiyoriReducedMotion()
    val selectedCount =
        selectedPermissionIds.count { permissionId ->
            snapshot.canSelect(permissionId)
        }
    val groupedPermissionIds =
        remember {
            kiyoriPermissionGroups.flatMap(KiyoriPermissionGroupSpec::permissionIds)
        }
    check(groupedPermissionIds.size == KiyoriPermissionId.entries.size &&
        groupedPermissionIds.toSet() == KiyoriPermissionId.entries.toSet()) {
        "Onboarding and Settings must render the same ordered permission catalog"
    }
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = KiyoriOnboardingMetrics.PagePadding.dp),
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp),
        ) {
            item {
                OnboardingFeatureIntroduction(
                    eyebrow = stringResource(R.string.onb_p6_eyebrow),
                    title = stringResource(R.string.onb_p6_headline),
                    description = stringResource(R.string.onb_p6_lede),
                )
                Spacer(Modifier.height(12.dp))
                KiyoriPermissionSummaryCard(snapshot = snapshot) {
                    Text(stringResource(R.string.onb_p6_summary, selectedCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OnboardingChoiceChip(
                            text = stringResource(R.string.onb_p6_chip_all),
                            emphasized = true,
                            enabled = !authorizationActive && navigationEnabled &&
                                snapshot.selectable.any { it !in selectedPermissionIds },
                            onClick = onSelectAll,
                        )
                        OnboardingChoiceChip(
                            text = stringResource(R.string.onb_p6_chip_none),
                            emphasized = false,
                            enabled = !authorizationActive && navigationEnabled && selectedCount > 0,
                            onClick = onClearSelection,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.onb_p6_catalog_title),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.onb_p6_advanced_hint),
                    Modifier.padding(top = 4.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant)
            }
            kiyoriPermissionGroups.forEach { group ->
                item(key = "onboarding_permission_group_${group.id.name}") {
                    KiyoriPermissionDisclosure(
                        group = group,
                        snapshot = snapshot,
                        selectedCount = group.permissionIds.count { it in selectedPermissionIds },
                        autoExpandWhenSelected = false,
                        modifier = Modifier.padding(top = 10.dp),
                    ) {
                        val lastIdx = group.permissionIds.lastIndex
                        group.permissionIds.forEachIndexed { idx, permissionId ->
                            KiyoriPermissionItem(
                                permissionId = permissionId,
                                status = snapshot.status(permissionId),
                                selected = permissionId in selectedPermissionIds,
                                enabled = !authorizationActive && navigationEnabled,
                                onClick = { onTogglePermission(permissionId) },
                                showDivider = idx != lastIdx,
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(10.dp))
                KiyoriPermissionScopeNote()
            }
        }
        val canContinue = authorizationActive && authorizationNeedsContinue && !waitingForExternalSettings
        AnimatedVisibility(
            visible = authorizationActive,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                shape = KiyoriUiShapes.control,
                color = palette.primaryWeak.copy(alpha = 0.65f),
                border = BorderStroke(0.6.dp, palette.primary.copy(alpha = 0.24f)),
            ) {
                Text(
                    text = if (waitingForExternalSettings) "请完成系统授权确认，返回后决定是否继续下一项。"
                        else stringResource(
                            if (remainingCount == 0) R.string.kiyori_onboarding_permissions_result_hint
                            else R.string.kiyori_onboarding_permissions_continue_hint,
                            remainingCount,
                        ),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.onPrimaryWeak,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        OnboardingBottomActions {
            OnboardingPrimaryButton(
                text =
                    stringResource(
                        when {
                            canContinue && remainingCount == 0 ->
                                if (reviewing) R.string.onb_p6_cta_replay else R.string.onb_p6_cta_zero
                            canContinue -> R.string.kiyori_onboarding_permissions_continue
                            authorizationActive ->
                                R.string.kiyori_onboarding_permissions_processing
                            shouldAuthorizeKiyoriOnboardingSelection(selectedCount) -> R.string.onb_p6_cta
                            reviewing -> R.string.onb_p6_cta_replay
                            else -> R.string.onb_p6_cta_zero
                        },
                        selectedCount,
                    ),
                onClick =
                    when {
                        canContinue && remainingCount == 0 -> {
                            {
                                onStopAuthorization()
                                onFinish()
                            }
                        }
                        canContinue -> onContinueAuthorization
                        shouldAuthorizeKiyoriOnboardingSelection(selectedCount) -> onAuthorize
                        else -> onFinish
                    },
                enabled = navigationEnabled && !waitingForExternalSettings && (!authorizationActive || canContinue),
                canStartTap = canStartTap,
                loading = authorizationActive && !canContinue,
            )
            if (authorizationActive || selectedCount > 0) TextButton(
                onClick = {
                    when {
                        authorizationActive -> onStopAuthorization()
                        reviewing -> onFinish()
                        else -> {
                            onClearSelection()
                            onFinish()
                        }
                    }
                },
                enabled = authorizationActive || navigationEnabled,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = KiyoriOnboardingMetrics.SecondaryButtonHeight.dp)
                        .onboardingTapOnly(canStartTap),
                colors = ButtonDefaults.textButtonColors(contentColor = palette.onSurfaceVariant),
            ) {
                Text(
                    text =
                        stringResource(
                            when {
                                authorizationActive -> R.string.kiyori_onboarding_permissions_stop
                                reviewing -> R.string.onb_p5_secondary_replay
                                else -> R.string.onb_p6_secondary
                            },
                        ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun OnboardingChoiceChip(
    text: String,
    emphasized: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val palette = currentKiyoriOnboardingColors()
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = KiyoriUiShapes.control,
        color = if (emphasized && enabled) palette.primaryWeak else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            0.6.dp,
            if (emphasized && enabled) palette.primary.copy(alpha = 0.28f) else palette.outline,
        ),
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (emphasized) Icons.Default.DoneAll else Icons.Default.Clear,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = when {
                    !enabled -> palette.onSurfaceVariant.copy(alpha = 0.42f)
                    emphasized -> palette.primary
                    else -> palette.onSurfaceVariant
                },
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    !enabled -> palette.onSurfaceVariant.copy(alpha = 0.42f)
                    emphasized -> palette.onPrimaryWeak
                    else -> palette.onSurfaceVariant
                },
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> error("Kiyori onboarding requires an Activity context")
    }

internal fun formatKiyoriPermissionActionFailure(
    context: Context,
    permissionId: KiyoriPermissionId,
): String =
    context.getString(
        R.string.kiyori_onboarding_permission_action_failed,
        kiyoriPermissionMetadata(permissionId).title(context),
    )

// 保留给尚未切入 Snackbar 的同包设置页调用方；引导页内部已统一使用 rememberKiyoriSnackbarFeedback。
internal fun showKiyoriPermissionActionFailure(
    context: Context,
    permissionId: KiyoriPermissionId,
) {
    Toast.makeText(context, formatKiyoriPermissionActionFailure(context, permissionId), Toast.LENGTH_LONG).show()
}
