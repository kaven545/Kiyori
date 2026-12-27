package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.repeatOnLifecycle
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.toolbox.screens.questionbank.PracticeComfortSettings
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.PracticeSessionItem
import com.kiyori.feature.toolbox.screens.questionbank.PracticeSessionState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.feature.toolbox.screens.questionbank.QuestionOption
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.ui.components.KiyoriTopBarIconButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun QuestionBankPracticeScreen(
    state: QuestionBankUiState,
    session: PracticeSessionState,
    workspace: QuestionBankWorkspace,
    onRegisterBackHandler: (() -> Boolean) -> () -> Unit,
    onClose: () -> Unit,
) {
    val latestOnClose by rememberUpdatedState(onClose)

    if (state.showReviewScreen && session.status == "complete") {
        // 整卷复盘页：顶栏返回与系统返回行为完全一致，直接退出本次练习回到来源页
        DisposableEffect(session.sessionId) {
            val unregister = onRegisterBackHandler {
                latestOnClose()
                true
            }
            onDispose { unregister() }
        }
        PracticeReviewScreen(
            session = session,
            onJumpToQuestion = { pos ->
                workspace.updateActiveSessionCursor(pos, session.durationMs)
                workspace.setShowReviewScreen(false)
            },
            onBack = { latestOnClose() },
        )
        return
    }

    key(session.sessionId) {
        val scope = rememberCoroutineScope()
        val initialPage = remember(session.sessionId, session.lastPosition, session.items.size) {
            val byPos = session.items.indexOfFirst { it.position == session.lastPosition }
            if (byPos >= 0) byPos
            else (session.lastPosition - 1).coerceIn(0, (session.items.size - 1).coerceAtLeast(0))
        }
        val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { session.items.size })
        // 使用 AtomicLong 保存耗时并下沉至独立计时胶囊，避免每秒触发整页 HorizontalPager 重组。
        val elapsedMsRef = remember(session.sessionId) { java.util.concurrent.atomic.AtomicLong(session.durationMs) }
        var showSheetJump by remember { mutableStateOf(false) }
        var showAiSheetFor by remember { mutableStateOf<QuestionItem?>(null) }
        var showFinishConfirm by remember { mutableStateOf(false) }
        var showComfortDialog by remember { mutableStateOf(false) }
        var editingQuestion by remember { mutableStateOf<QuestionItem?>(null) }

        fun currentPosition(): Int =
            session.items.getOrNull(pagerState.currentPage)?.position ?: (pagerState.currentPage + 1)

        fun handlePracticeBack() {
            if (session.status == "complete") {
                // 已交卷状态下从单题复盘返回，统一回到整卷成绩单
                workspace.setShowReviewScreen(true)
            } else {
                workspace.updateActiveSessionCursor(currentPosition(), elapsedMsRef.get())
                latestOnClose()
            }
        }

        DisposableEffect(session.sessionId, session.status) {
            val unregister = onRegisterBackHandler {
                handlePracticeBack()
                true
            }
            onDispose {
                unregister()
                if (session.status == "active") {
                    workspace.updateActiveSessionCursor(currentPosition(), elapsedMsRef.get())
                }
            }
        }

        LaunchedEffect(pagerState.currentPage, session.sessionId) {
            val pos = currentPosition()
            delay(250L)
            workspace.updateActiveSessionCursor(pos, elapsedMsRef.get())
        }

        val currentItem = session.items.getOrNull(pagerState.currentPage)
        val comfort = state.comfortSettings

        Column(Modifier.fillMaxSize()) {
            // B 类纯净刷题顶栏：统一 surface 从状态栏无缝延伸至分隔线，消除状态栏与顶栏两截色；窄屏压缩次级文本并保留 >=48dp 触控热区
            Surface(
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    BoxWithConstraints(
                        Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                                ),
                            ),
                    ) {
                    val narrowPhone = maxWidth < 390.dp
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        KiyoriTopBarIconButton(onClick = { handlePracticeBack() }) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                        }
                        Column(
                            Modifier.weight(1f).padding(end = if (narrowPhone) 4.dp else 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = session.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Surface(
                                    shape = KiyoriUiShapes.extraSmall,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                                ) {
                                    Text(
                                        text = session.mode.label,
                                        modifier = Modifier.padding(horizontal = if (narrowPhone) 5.dp else 6.dp, vertical = 1.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                                Text(
                                    text = if (narrowPhone) {
                                        "${session.answeredCount}/${session.totalQuestions}"
                                    } else {
                                        "· ${session.answeredCount}/${session.totalQuestions} 已完成"
                                    },
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelSmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        // 独立作用域计时胶囊（绑定 repeatOnLifecycle(STARTED)，后台暂停计时且不引发整页重组）
                        PracticeTimerPill(
                            sessionId = session.sessionId,
                            active = session.status == "active",
                            elapsedMsRef = elapsedMsRef,
                            compact = narrowPhone,
                        )
                        // >=48dp 触控热区交卷/完成/成绩单胶囊
                        val primaryActionLabel = when {
                            session.status != "active" -> "成绩单"
                            session.mode == PracticeMode.MEMORIZE -> "完成"
                            else -> "交卷"
                        }
                        val actionInteraction = remember { MutableInteractionSource() }
                        val actionBg = if (session.status == "active") {
                            QbSemanticPalette.wrongRedBg
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                        val actionFg = if (session.status == "active") {
                            QbSemanticPalette.wrongRed
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }
                        Box(
                            modifier = Modifier
                                .padding(end = 2.dp)
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .kiyoriPressScale(actionInteraction)
                                .clip(KiyoriUiShapes.control)
                                .clickable(
                                    interactionSource = actionInteraction,
                                    indication = ripple(bounded = true),
                                    role = Role.Button,
                                ) {
                                    if (session.status == "active") showFinishConfirm = true
                                    else workspace.setShowReviewScreen(true)
                                }
                                .semantics { contentDescription = primaryActionLabel },
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = KiyoriUiShapes.control,
                                color = actionBg,
                            ) {
                                Text(
                                    text = primaryActionLabel,
                                    modifier = Modifier.padding(
                                        horizontal = if (narrowPhone) 10.dp else 12.dp,
                                        vertical = 7.dp,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (session.status == "active") FontWeight.Bold else FontWeight.SemiBold,
                                    color = actionFg,
                                    maxLines = 1,
                                )
                            }
                        }
                        KiyoriTopBarIconButton(onClick = { showComfortDialog = true }) {
                            Icon(Icons.Outlined.Tune, contentDescription = "阅读设置", modifier = Modifier.size(20.dp))
                        }
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                }
            }

        // 左右滑动题卡区（仅题卡滑动，顶栏完全静止）
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = comfort.swipeEnabled,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { pageIndex ->
            val item = session.items.getOrNull(pageIndex) ?: return@HorizontalPager
            val draft = state.sessionDrafts[item.position].orEmpty()
            PracticeQuestionPage(
                session = session,
                item = item,
                draftAnswer = draft,
                comfort = comfort,
                workspace = workspace,
                onSelectDraft = { ans -> workspace.setSessionDraft(item.position, ans) },
                onAutoSubmitAndAdvance = { ans, advanceOnlyIfCorrect ->
                    workspace.submitAnswer(item.position, ans) { updated ->
                        val updatedItem = updated.items.getOrNull(pageIndex)
                        val shouldAdvance = when {
                            session.mode == PracticeMode.TEST -> pageIndex < session.items.lastIndex
                            advanceOnlyIfCorrect -> updatedItem?.isCorrect == 1 && pageIndex < session.items.lastIndex
                            else -> false
                        }
                        if (shouldAdvance) {
                            scope.launch {
                                if (session.mode == PracticeMode.SPEED && comfort.speedAdvanceDelayMs > 0L) {
                                    delay(comfort.speedAdvanceDelayMs)
                                }
                                pagerState.animateScrollToPage(pageIndex + 1)
                            }
                        }
                    }
                },
                onOpenAiDrawer = { q ->
                    workspace.openPracticeAiSheet(q)
                    showAiSheetFor = q
                },
                onEditQuestion = { q -> editingQuestion = q },
            )
        }

        // 底部平衡操作栏
        if (currentItem != null) {
            PracticeBottomActionBar(
                session = session,
                item = currentItem,
                draftAnswer = state.sessionDrafts[currentItem.position].orEmpty(),
                hasPrev = pagerState.currentPage > 0,
                hasNext = pagerState.currentPage < session.items.lastIndex,
                busy = state.sessionBusy,
                onPrev = {
                    if (pagerState.currentPage > 0) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                    }
                },
                onOpenJump = { showSheetJump = true },
                onSubmitCurrent = { ans ->
                    workspace.submitAnswer(currentItem.position, ans) { updated ->
                        if (session.mode == PracticeMode.TEST && pagerState.currentPage < session.items.lastIndex) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        } else if (session.mode == PracticeMode.SPEED) {
                            val updatedItem = updated.items.getOrNull(pagerState.currentPage)
                            if (updatedItem?.isCorrect == 1 && pagerState.currentPage < session.items.lastIndex) {
                                scope.launch {
                                    if (comfort.speedAdvanceDelayMs > 0L) delay(comfort.speedAdvanceDelayMs)
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        }
                    }
                },
                onToggleFavorite = { workspace.toggleFavoriteInSession(currentItem.question.occurrenceId) },
                onRemoveWrong = if (session.savedKind == "wrong" || currentItem.isWrong) {
                    { workspace.removeWrongInSession(currentItem.question.occurrenceId) }
                } else null,
                onNext = {
                    if (pagerState.currentPage < session.items.lastIndex) {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    }
                },
            )
        }
    }

    // 题号抽屉（与浏览器历史/下载同款三态可拖拽底部抽屉）
    if (showSheetJump) {
        KiyoriModalBottomDrawer(
            onDismissRequest = { showSheetJump = false },
        ) { dismissDrawer ->
            PracticeJumpSheetContent(
                session = session,
                currentIndex = pagerState.currentPage,
                drafts = state.sessionDrafts,
                onSelectIndex = { idx ->
                    dismissDrawer()
                    scope.launch { pagerState.scrollToPage(idx) }
                },
                onClose = dismissDrawer,
            )
        }
    }

    // 题内 AI 助手抽屉（与浏览器历史/下载同款三态可拖拽底部抽屉：半展开/全展开拖拽 + 统一顶栏样式 + 无预设问题）
    showAiSheetFor?.let { targetQuestion ->
        KiyoriModalBottomDrawer(
            onDismissRequest = {
                workspace.stopPracticeAiStreaming()
                showAiSheetFor = null
            },
        ) { dismissDrawer ->
            PracticeAiDrawerContent(
                question = targetQuestion,
                state = state,
                workspace = workspace,
                onClose = dismissDrawer,
            )
        }
    }

    // 阅读舒适度与题目快捷设置弹窗
    if (showComfortDialog) {
        PracticeComfortDialog(
            settings = comfort,
            canEditCurrentQuestion = currentItem != null && !(session.mode == PracticeMode.TEST && session.status == "active"),
            onUpdate = { workspace.updateComfortSettings(it) },
            onEditCurrentQuestion = {
                showComfortDialog = false
                editingQuestion = currentItem?.question
            },
            onDismiss = { showComfortDialog = false },
        )
    }

    editingQuestion?.let { q ->
        QbQuestionEditorDialog(
            question = q,
            workspace = workspace,
            onDismiss = { editingQuestion = null },
        )
    }

    // 交卷确认弹窗
    if (showFinishConfirm) {
        val itemsByPos = remember(session.items) { session.items.associateBy { it.position } }
        val draftCount = state.sessionDrafts.count { (pos, v) ->
            val slot = itemsByPos[pos]
            v.isNotBlank() && slot != null && (slot.answeredAt == null || session.mode == PracticeMode.TEST)
        }
        val newlyAnsweredDrafts = state.sessionDrafts.count { (pos, v) ->
            v.isNotBlank() && itemsByPos[pos]?.answeredAt == null
        }
        val unansweredCount = (session.totalQuestions - session.answeredCount - newlyAnsweredDrafts).coerceAtLeast(0)
        val msg = when (session.mode) {
            PracticeMode.MEMORIZE -> "确认完成本次背题记录？"
            else -> buildString {
                if (draftCount > 0) append("将同时原子提交 $draftCount 道本地暂存草稿。")
                if (unansweredCount > 0) append("当前还有 $unansweredCount 道未作答，未答题将保持空白。")
                if (session.mode == PracticeMode.TEST) append("交卷后立即解锁整卷正确答案、解析与成绩。")
                if (isEmpty()) append("确认现在交卷并查看整卷复盘？")
            }
        }
        KiyoriConfirmDialog(
            title = if (session.mode == PracticeMode.MEMORIZE) "完成背题" else "确认交卷",
            message = msg,
            confirmText = if (session.mode == PracticeMode.MEMORIZE) "完成" else "确认交卷",
            onConfirm = {
                showFinishConfirm = false
                workspace.finishActiveSession(elapsedMsRef.get())
            },
            onDismiss = { showFinishConfirm = false },
        )
    }
    }
}

@Composable
private fun PracticeTimerPill(
    sessionId: String,
    active: Boolean,
    elapsedMsRef: java.util.concurrent.atomic.AtomicLong,
    compact: Boolean = false,
) {
    var displayedMs by remember(sessionId) { mutableLongStateOf(elapsedMsRef.get()) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(sessionId, active, lifecycleOwner) {
        if (!active) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                delay(1000L)
                displayedMs = elapsedMsRef.addAndGet(1000L)
            }
        }
    }
    Surface(
        shape = KiyoriUiShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.padding(end = if (compact) 3.dp else 6.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 7.dp else 10.dp, vertical = if (compact) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Outlined.Schedule, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(if (compact) 3.dp else 4.dp))
            Text(
                text = formatElapsedMmSs(displayedMs),
                style = KiyoriTextStyles.tabular(if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PracticeQuestionPage(
    session: PracticeSessionState,
    item: PracticeSessionItem,
    draftAnswer: String,
    comfort: PracticeComfortSettings,
    workspace: QuestionBankWorkspace,
    onSelectDraft: (String) -> Unit,
    onAutoSubmitAndAdvance: (answer: String, advanceOnlyIfCorrect: Boolean) -> Unit,
    onOpenAiDrawer: (QuestionItem) -> Unit,
    onEditQuestion: (QuestionItem) -> Unit,
) {
    val q = item.question
    val isActive = session.status == "active"
    val isMemorize = session.mode == PracticeMode.MEMORIZE
    val isTestActive = session.mode == PracticeMode.TEST && isActive
    val solutionUnlocked = isMemorize || session.status == "complete" || (!isTestActive && item.answeredAt != null)
    val effectiveOptions = remember(q.questionId, q.options, q.canonicalType) {
        if (q.options.isNotEmpty()) q.options
        else if (q.canonicalType == "判断题") listOf(
            QuestionOption(1, "A", "正确"),
            QuestionOption(2, "B", "错误"),
        ) else emptyList()
    }
    val isMultiChoice = q.canonicalType == "多选题"
    val isObjectiveOptions = effectiveOptions.isNotEmpty()
    val canEditAnswer = isActive && !isMemorize && (item.answeredAt == null || isTestActive)

    // 本地暂存草稿优先于已提交答案，确保测试模式下修改已保存多选/填空题实时高亮生效
    val currentEffectiveAnswer = if (draftAnswer.isNotEmpty()) draftAnswer else item.submittedAnswer.orEmpty()
    val selectedLetters = remember(currentEffectiveAnswer) {
        currentEffectiveAnswer.uppercase().filter { it in 'A'..'J' }.toSet()
    }
    val correctLetters = remember(q.normalizedAnswer, q.canonicalType) {
        val norm = q.normalizedAnswer.orEmpty().uppercase()
        val letters = norm.filter { it in 'A'..'J' }.toSet()
        if (letters.isNotEmpty()) letters
        else if (q.canonicalType == "判断题") when {
            norm in setOf("对", "正确", "T", "TRUE", "√", "是") -> setOf('A')
            norm in setOf("错", "错误", "F", "FALSE", "×", "否") -> setOf('B')
            else -> emptySet()
        } else emptySet()
    }

    var editingNote by remember(item.question.occurrenceId) { mutableStateOf(false) }
    var noteDraft by remember(item.question.occurrenceId, item.note) { mutableStateOf(item.note) }
    var sharedStemExpanded by remember(item.question.occurrenceId) { mutableStateOf(true) }

    val isDarkPage = com.kiyori.design.theme.resolveKiyoriIsDarkSurface(MaterialTheme.colorScheme)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 像素级还原设计稿 2.jpg 的题头三层节奏：题号/进度 -> 排序与题型说明 -> 双精巧小胶囊（解锁答案不新增任何行，零位移）
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "第 ${q.collectionPosition.takeIf { it > 0 } ?: item.position} 题",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "· 当前 ${item.position}/${session.totalQuestions}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = session.orderMode.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = buildString {
                        append("· ${q.typeLabel}")
                        if (isMultiChoice && !q.typeLabel.contains("多")) append("（多选）")
                        if (q.sourceCode.isNotBlank()) append(" · ${q.sourceCode}")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(4.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isDarkPage) 0.55f else 0.72f),
                ) {
                    Text(
                        text = q.typeLabel + if (isMultiChoice && !q.typeLabel.contains("多")) " · 多选" else "",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                    )
                }
                if (q.sourceCode.isNotBlank()) {
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Text(
                            text = q.sourceCode,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // A3/A4 共享病例题干（可折叠高亮卡片）
        q.groups.firstOrNull()?.let { group ->
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { sharedStemExpanded = !sharedStemExpanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "共用病例题干（第 ${group.position} 问）",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            if (sharedStemExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (sharedStemExpanded) "收起病例" else "展开病例",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (sharedStemExpanded) {
                        QbMarkdownOrHighlightedText(
                            text = group.sharedStem,
                            textColor = MaterialTheme.colorScheme.onSurface,
                            useMarkdown = true,
                            fontMultiplier = comfort.fontMultiplier,
                        )
                    }
                }
            }
        }

        // 题干正文（大号醒目 19sp Bold，严格对照设计稿 2.jpg 比例，支持舒适度缩放与 Markdown/LaTeX）
        QbMarkdownOrHighlightedText(
            text = q.groups.firstOrNull()?.subStem?.takeIf { it.isNotBlank() } ?: q.stem,
            textColor = MaterialTheme.colorScheme.onBackground,
            useMarkdown = true,
            fontMultiplier = comfort.fontMultiplier,
            bold = true,
            baseFontSizeSp = 19f,
        )

        // 题目配图（点击双指缩放查看）
        QbQuestionImagesRow(q.imageIds, workspace.db)

        // 大尺寸易点选项卡片（对照设计稿 2.jpg：58dp 起跳、32dp 字母圆标、16.5sp 字号、11dp 舒展间距、零位移）
        if (isObjectiveOptions) {
            Column(
                modifier = Modifier.padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                effectiveOptions.forEachIndexed { optIdx, opt ->
                    val letter = opt.label.firstOrNull()?.uppercaseChar() ?: ('A'.code + optIdx).toChar()
                    val isSelected = letter in selectedLetters
                    val isCorrectOption = letter in correctLetters
                    val visualState = when {
                        solutionUnlocked -> when {
                            isCorrectOption -> QbOptionVisualState.CORRECT
                            isSelected && !isCorrectOption -> QbOptionVisualState.WRONG
                            else -> QbOptionVisualState.NEUTRAL
                        }
                        isSelected -> QbOptionVisualState.SELECTED
                        else -> QbOptionVisualState.NEUTRAL
                    }
                    QbOptionRow(
                        label = opt.label,
                        text = opt.text,
                        state = visualState,
                        fontMultiplier = comfort.fontMultiplier,
                        enabled = canEditAnswer,
                        onClick = {
                            if (!canEditAnswer) return@QbOptionRow
                            val nextAnswer = if (isMultiChoice) {
                                val nextSet = if (isSelected) selectedLetters - letter else selectedLetters + letter
                                nextSet.sorted().joinToString("")
                            } else {
                                letter.toString()
                            }
                            when {
                                session.mode == PracticeMode.SPEED && !isMultiChoice -> {
                                    onAutoSubmitAndAdvance(nextAnswer, true)
                                }
                                session.mode == PracticeMode.TEST && !isMultiChoice -> {
                                    onAutoSubmitAndAdvance(nextAnswer, false)
                                }
                                else -> onSelectDraft(nextAnswer)
                            }
                        },
                    )
                }
            }
        } else if (!isMemorize) {
            KiyoriOutlinedTextField(
                value = currentEffectiveAnswer,
                onValueChange = { if (canEditAnswer) onSelectDraft(it) },
                enabled = canEditAnswer,
                label = { Text("输入你的答案") },
                placeholder = { Text("填写填空或主观题作答内容…") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // 解锁后的三段柔色解析卡 + 私有笔记 + 问 AI（全部位于选项下方，绝不导致上方题干与选项位移）
        if (solutionUnlocked) {
            if (session.mode == PracticeMode.SPEED && item.isCorrect == 0) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = QbSemanticPalette.wrongRedBg,
                    border = BorderStroke(0.75.dp, QbSemanticPalette.wrongRedBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "未选中正确答案，已为你展开解析；查看后点击下方「下一题」继续。",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = QbSemanticPalette.wrongRed,
                    )
                }
            }
            QbSolutionSectionCard(
                title = "答案",
                headerColor = QbSemanticPalette.answerHeaderBg,
                bodyColor = QbSemanticPalette.answerBodyBg,
                borderColor = QbSemanticPalette.answerBorder,
                titleColor = QbSemanticPalette.answerTitle,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (q.versionCount > 1 || q.hasConflict) {
                            TextButton(
                                onClick = { workspace.loadQuestionVersions(q.questionId) },
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.CompareArrows,
                                    null,
                                    modifier = Modifier.size(14.dp),
                                    tint = if (q.hasConflict) QbSemanticPalette.pointTitle else QbSemanticPalette.answerTitle,
                                )
                                Spacer(Modifier.width(2.dp))
                                Text(
                                    if (q.hasConflict) "版本冲突(${q.versionCount})" else "${q.versionCount}版本",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (q.hasConflict) QbSemanticPalette.pointTitle else QbSemanticPalette.answerTitle,
                                )
                            }
                        }
                        TextButton(
                            onClick = { onEditQuestion(q) },
                            shape = KiyoriUiShapes.control,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) {
                            Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(14.dp), tint = QbSemanticPalette.answerTitle)
                            Spacer(Modifier.width(2.dp))
                            Text("勘误", style = MaterialTheme.typography.labelSmall, color = QbSemanticPalette.answerTitle)
                        }
                    }
                },
            ) {
                val answerTextColor = QbSemanticPalette.answerText
                val correctColor = QbSemanticPalette.correctGreen
                val wrongColor = QbSemanticPalette.wrongRed
                val annotated = buildAnnotatedString {
                    withStyle(SpanStyle(color = answerTextColor, fontWeight = FontWeight.SemiBold)) {
                        append("标准答案：")
                    }
                    withStyle(SpanStyle(color = correctColor, fontWeight = FontWeight.ExtraBold)) {
                        append(q.answer.orEmpty().ifBlank { "（无）" })
                    }
                    if (!isMemorize && !item.submittedAnswer.isNullOrBlank()) {
                        withStyle(SpanStyle(color = answerTextColor, fontWeight = FontWeight.SemiBold)) {
                            append("，你的答案：")
                        }
                        val userColor = if (item.isCorrect == 0) wrongColor else correctColor
                        withStyle(SpanStyle(color = userColor, fontWeight = FontWeight.ExtraBold)) {
                            append(item.submittedAnswer)
                        }
                    }
                }
                Text(
                    text = annotated,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            if (!q.point.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "考点还原",
                    headerColor = QbSemanticPalette.pointHeaderBg,
                    bodyColor = QbSemanticPalette.pointBodyBg,
                    borderColor = QbSemanticPalette.pointBorder,
                    titleColor = QbSemanticPalette.pointTitle,
                ) {
                    QbMarkdownOrHighlightedText(
                        text = q.point,
                        textColor = QbSemanticPalette.pointText,
                        useMarkdown = true,
                        fontMultiplier = comfort.fontMultiplier,
                    )
                }
            }

            if (!q.explanation.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "标准解析",
                    headerColor = QbSemanticPalette.explainHeaderBg,
                    bodyColor = QbSemanticPalette.explainBodyBg,
                    borderColor = QbSemanticPalette.explainBorder,
                    titleColor = QbSemanticPalette.explainTitle,
                ) {
                    QbMarkdownOrHighlightedText(
                        text = q.explanation,
                        textColor = QbSemanticPalette.explainText,
                        useMarkdown = true,
                        fontMultiplier = comfort.fontMultiplier,
                    )
                }
            }

            // 私有笔记卡片
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Outlined.EditNote, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("私有笔记", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { editingNote = !editingNote }) {
                            Text(if (editingNote) "收起" else if (item.note.isBlank()) "添加笔记" else "编辑")
                        }
                    }
                    if (editingNote) {
                        KiyoriOutlinedTextField(
                            value = noteDraft,
                            onValueChange = { noteDraft = it },
                            placeholder = { Text("记录解题思路、易错点或记忆口诀（仅本机私有保存）…") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            if (item.note.isNotBlank()) {
                                TextButton(onClick = {
                                    noteDraft = ""
                                    workspace.saveNoteInSession(q.occurrenceId, "")
                                    editingNote = false
                                }) {
                                    Text("清空", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            Button(
                                onClick = {
                                    workspace.saveNoteInSession(q.occurrenceId, noteDraft)
                                    editingNote = false
                                },
                                shape = KiyoriUiShapes.control,
                            ) {
                                Text("保存笔记")
                            }
                        }
                    } else if (item.note.isNotBlank()) {
                        Text(item.note, style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text("暂无笔记", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // 题内 AI 助手入口
            FilledTonalButton(
                onClick = { onOpenAiDrawer(q) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("问 AI 助手", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

private enum class PracticeActionId { PREVIOUS, JUMP, SUBMIT, FAVORITE, REMOVE, NEXT }

private data class PracticeAction(
    val id: PracticeActionId,
    val label: String,
    val enabled: Boolean = true,
    val bookmarked: Boolean = false,
    val onClick: () -> Unit,
) {
    val filled get() = id == PracticeActionId.SUBMIT || id == PracticeActionId.NEXT
    val weight get() = if (filled) FontWeight.SemiBold else FontWeight.Medium
}

@Composable
private fun PracticeActionButton(action: PracticeAction, modifier: Modifier) = key(action.id) {
    val padding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
    when {
        action.id == PracticeActionId.REMOVE -> {
            IconButton(onClick = action.onClick, modifier = modifier.size(48.dp)) {
                Icon(Icons.Outlined.DeleteOutline, action.label, Modifier.size(20.dp), tint = QbSemanticPalette.wrongRed)
            }
        }
        action.filled -> Button(
            onClick = action.onClick,
            enabled = action.enabled,
            modifier = modifier.heightIn(min = 48.dp),
            shape = KiyoriUiShapes.control,
            contentPadding = padding,
        ) {
            Text(action.label, maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = action.weight)
        }
        else -> OutlinedButton(
            onClick = action.onClick,
            enabled = action.enabled,
            modifier = modifier.heightIn(min = 48.dp),
            shape = KiyoriUiShapes.control,
            contentPadding = padding,
        ) {
            if (action.bookmarked) {
                Icon(Icons.Filled.Bookmark, null, Modifier.size(15.dp), tint = QbSemanticPalette.warmGold)
                Spacer(Modifier.width(3.dp))
            }
            Text(action.label, maxLines = 1, style = MaterialTheme.typography.labelLarge, fontWeight = action.weight)
        }
    }
}

@Composable
internal fun PracticeBottomActionBar(
    session: PracticeSessionState,
    item: PracticeSessionItem,
    draftAnswer: String,
    hasPrev: Boolean,
    hasNext: Boolean,
    busy: Boolean,
    onPrev: () -> Unit,
    onOpenJump: () -> Unit,
    onSubmitCurrent: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onRemoveWrong: (() -> Unit)?,
    onNext: () -> Unit,
) {
    val isActive = session.status == "active"
    val isObjective = item.question.options.isNotEmpty() || item.question.canonicalType == "判断题"
    val showSubmit = isActive && session.mode != PracticeMode.MEMORIZE &&
        (item.answeredAt == null || session.mode == PracticeMode.TEST) &&
        draftAnswer.isNotBlank() &&
        (
            session.mode == PracticeMode.PRACTICE ||
                item.question.canonicalType == "多选题" ||
                !isObjective
            )

    val actions = buildList {
        add(PracticeAction(PracticeActionId.PREVIOUS, "上一题", enabled = hasPrev, onClick = onPrev))
        add(PracticeAction(PracticeActionId.JUMP, "题号", onClick = onOpenJump))
        if (showSubmit) {
            val label = if (session.mode == PracticeMode.TEST) "保存答案" else "提交答案"
            add(PracticeAction(PracticeActionId.SUBMIT, label, enabled = !busy) {
                if (!busy) onSubmitCurrent(draftAnswer)
            })
        } else {
            add(PracticeAction(
                PracticeActionId.FAVORITE, if (item.isFavorite) "已藏" else "收藏",
                bookmarked = item.isFavorite, onClick = onToggleFavorite,
            ))
            if (onRemoveWrong != null) add(PracticeAction(PracticeActionId.REMOVE, "移出错题", onClick = onRemoveWrong))
        }
        add(PracticeAction(PracticeActionId.NEXT, "下一题", enabled = hasNext, onClick = onNext))
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            BoxWithConstraints(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                val density = LocalDensity.current
                val availableWidth = constraints.maxWidth
                val gap = with(density) { 8.dp.roundToPx() }
                val slot = with(density) { 48.dp.roundToPx() }
                val measurer = rememberTextMeasurer()
                val style = MaterialTheme.typography.labelLarge
                var rowHeight = slot
                val widths = actions.associate { action ->
                    val width = if (action.id == PracticeActionId.REMOVE) slot else {
                        val size = measurer.measure(action.label, style.copy(fontWeight = action.weight), maxLines = 1).size
                        rowHeight = maxOf(rowHeight, size.height)
                        with(density) {
                            val icon = if (action.bookmarked) 15.dp.roundToPx() + 3.dp.roundToPx() else 0
                            maxOf(slot, size.width + 2 * 6.dp.roundToPx() + icon)
                        }
                    }
                    action.id to width
                }
                val rows = mutableListOf<MutableList<PracticeAction>>()
                var used = 0
                for (action in actions) {
                    val width = widths.getValue(action.id)
                    if (rows.isEmpty() || used + gap + width > availableWidth) {
                        rows.add(mutableListOf())
                        used = 0
                    }
                    rows.last().add(action)
                    used += width + if (used == 0) 0 else gap
                }
                // 顶栏先测量，题面 Pager 最后分配剩余高度。短屏为它至少预留一行触区。
                val rowsHeight = rowHeight * rows.size + gap * (rows.size - 1)
                if (rows.size > 1 && rowsHeight + slot > constraints.maxHeight) {
                    val primary = actions.first { it.filled }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            actions.filterNot { it.id == primary.id }.forEach { action ->
                                PracticeActionButton(action, Modifier.width(with(density) { widths.getValue(action.id).toDp() }))
                            }
                        }
                        PracticeActionButton(primary, Modifier.width(with(density) { widths.getValue(primary.id).toDp() }))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rows.forEach { row ->
                            // 只均分多出的整像素，避免按权重取整时从最小触区扣掉一个像素。
                            val spare = availableWidth - gap * (row.size - 1) - row.sumOf { widths.getValue(it.id) }
                            val flexible = row.count { it.id != PracticeActionId.REMOVE }
                            val extra = if (flexible > 0) spare.coerceAtLeast(0) / flexible else 0
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                row.forEach { action ->
                                    val width = widths.getValue(action.id) + if (action.id == PracticeActionId.REMOVE) 0 else extra
                                    PracticeActionButton(action, Modifier.width(with(density) { width.toDp() }))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PracticeDrawerHeader(
    title: String,
    leadingIcon: ImageVector,
    tone: KiyoriSemanticTone,
    countText: String? = null,
    onClose: () -> Unit,
) {
    // 严格复用浏览器历史/下载抽屉头部样式：34dp 语义徽标 + titleLarge 标题 + 带边框关闭按键
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(start = 18.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KiyoriSemanticIconBadge(
                imageVector = leadingIcon,
                tone = tone,
                toneIsAuthoritative = true,
                contentDescription = null,
                containerSize = 34.dp,
                iconSize = 18.dp,
                shape = KiyoriUiShapes.control,
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!countText.isNullOrBlank()) {
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            OutlinedButton(
                onClick = onClose,
                shape = KiyoriUiShapes.control,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Text("关闭", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            }
        }
        HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@Composable
private fun PracticeJumpSheetContent(
    session: PracticeSessionState,
    currentIndex: Int,
    drafts: Map<Int, String>,
    onSelectIndex: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = (currentIndex - 10).coerceAtLeast(0))
    LaunchedEffect(currentIndex) {
        gridState.scrollToItem((currentIndex - 8).coerceAtLeast(0))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        PracticeDrawerHeader(
            title = "题号目录",
            leadingIcon = Icons.Outlined.GridView,
            tone = KiyoriSemanticTone.BLUE,
            countText = "已答 ${session.answeredCount}/${session.totalQuestions}",
            onClose = onClose,
        )
        // 题号状态图例条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            JumpLegendDot(MaterialTheme.colorScheme.primary, "当前")
            if (session.mode != PracticeMode.TEST || session.status == "complete") {
                JumpLegendDot(QbSemanticPalette.correctGreen, "正确")
                JumpLegendDot(QbSemanticPalette.wrongRed, "错误")
            } else {
                JumpLegendDot(MaterialTheme.colorScheme.primaryContainer, "已答")
            }
            JumpLegendDot(MaterialTheme.colorScheme.outlineVariant, "未答")
        }
        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            itemsIndexed(session.items, key = { _, it -> it.position }) { idx, slot ->
                val isCurrent = idx == currentIndex
                val hasDraft = !drafts[slot.position].isNullOrBlank() && slot.answeredAt == null
                val (bg, border, fg) = when {
                    isCurrent -> Triple(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                    slot.isCorrect == 1 -> Triple(QbSemanticPalette.correctGreenBg, QbSemanticPalette.correctGreenBorder, QbSemanticPalette.correctGreen)
                    slot.isCorrect == 0 -> Triple(QbSemanticPalette.wrongRedBg, QbSemanticPalette.wrongRedBorder, QbSemanticPalette.wrongRed)
                    slot.answeredAt != null -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimaryContainer)
                    hasDraft -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.onSurface)
                    else -> Triple(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.onSurface)
                }
                val itemModifier = if (hasDraft && !isCurrent) {
                    Modifier
                        .height(48.dp)
                        .clip(KiyoriUiShapes.small)
                        .qbDashedBorder(color = MaterialTheme.colorScheme.outline, strokeWidth = 1.5.dp, cornerRadius = 8.dp)
                } else {
                    Modifier.height(48.dp)
                }
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = bg,
                    border = if (hasDraft && !isCurrent) null else BorderStroke(if (isCurrent) 1.5.dp else 0.9.dp, border),
                    modifier = itemModifier,
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().clip(KiyoriUiShapes.small).clickable { onSelectIndex(idx) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = (slot.question.collectionPosition.takeIf { it > 0 } ?: slot.position).toString(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> PracticeComfortOptions(
    title: String,
    options: List<Pair<T, String>>,
    value: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (choice, label) ->
                val active = value == choice
                Surface(
                    onClick = { onSelect(choice) },
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { selected = active },
                    shape = KiyoriUiShapes.small,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Box(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
    }
}

@Composable
internal fun PracticeComfortDialog(
    settings: PracticeComfortSettings,
    canEditCurrentQuestion: Boolean,
    onUpdate: ((PracticeComfortSettings) -> PracticeComfortSettings) -> Unit,
    onEditCurrentQuestion: () -> Unit,
    onDismiss: () -> Unit,
) {
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        text = {
            // 标题也进入有界正文，避免短屏多行标题挤掉滚动视口。完成按钮仍由弹窗单独布局。
            Column(
                Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    "刷题与阅读设置",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                PracticeComfortOptions(
                    "刷题字号", listOf(0 to "小", 1 to "标准", 2 to "大", 3 to "特大"), settings.fontScaleLevel,
                ) { level -> onUpdate { it.copy(fontScaleLevel = level) } }
                PracticeComfortOptions(
                    "快刷选对后自动切题延迟",
                    listOf(0L to "立即", 350L to "0.35 秒", 800L to "0.8 秒"),
                    settings.speedAdvanceDelayMs,
                ) { delayMs -> onUpdate { it.copy(speedAdvanceDelayMs = delayMs) } }

                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("允许左右滑动切题", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text("关闭后仅通过底栏或题号抽屉切题，防止误触", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    com.kiyori.ui.components.KiyoriSwitch(
                        checked = settings.swipeEnabled,
                        modifier = Modifier.semantics { contentDescription = "允许左右滑动切题" },
                        onCheckedChange = { checked -> onUpdate { it.copy(swipeEnabled = checked) } },
                    )
                }

                if (canEditCurrentQuestion) {
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    OutlinedButton(
                        onClick = onEditCurrentQuestion,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("编辑 / 勘误当前题目")
                    }
                }
            }
        },
        confirmButton = { KiyoriDialogConfirmButton("完成", onClick = onDismiss) },
    )
}

@Composable
private fun PracticeAiDrawerContent(
    question: QuestionItem,
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.sheetAiMessages.size, state.sheetAiStreamingText.length) {
        val target = state.sheetAiMessages.size + if (state.sheetAiStreaming) 1 else 0
        if (target > 0) listState.animateScrollToItem((target - 1).coerceAtLeast(0))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        PracticeDrawerHeader(
            title = "AI 助手",
            leadingIcon = Icons.Outlined.AutoAwesome,
            tone = KiyoriSemanticTone.PURPLE,
            countText = "第 ${question.collectionPosition.takeIf { it > 0 } ?: 1} 题",
            onClose = onClose,
        )

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.sheetAiMessages.isEmpty() && !state.sheetAiStreaming) {
                item(key = "sheet-empty-hint") {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "已自动关联当前题目题干、选项、答案与解析，直接输入你的问题即可开始对话。",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            items(state.sheetAiMessages, key = { it.messageId }) { msg ->
                val isUser = msg.role == "user"
                val isLastAsst = !isUser && state.sheetAiMessages.lastOrNull()?.messageId == msg.messageId
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (isUser) "你" else "AI 助手",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                            )
                            if (!isUser) {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    IconButton(
                                        onClick = { context.copyPlainTextToClipboard("AI 回答", msg.content) },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(Icons.Outlined.ContentCopy, contentDescription = "复制 Markdown", modifier = Modifier.size(16.dp))
                                    }
                                    if (isLastAsst && !state.sheetAiStreaming) {
                                        IconButton(
                                            onClick = { workspace.regenerateLastPracticeAiAnswer(question) },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Refresh, contentDescription = "重新生成", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                        if (isUser) {
                            Text(msg.content, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        } else {
                            MarkdownTextComposable(
                                text = msg.content,
                                textColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            if (state.sheetAiStreaming) {
                item(key = "sheet-streaming") {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("AI 助手正在生成…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            if (state.sheetAiStreamingText.isNotEmpty()) {
                                MarkdownTextComposable(
                                    text = state.sheetAiStreamingText,
                                    textColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KiyoriOutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("输入问题，询问本题细节…") },
                modifier = Modifier.weight(1f),
                maxLines = 3,
            )
            if (state.sheetAiStreaming) {
                FilledTonalButton(
                    onClick = { workspace.stopPracticeAiStreaming() },
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.Stop, contentDescription = "停止")
                }
            } else {
                Button(
                    onClick = {
                        val text = input.trim()
                        if (text.isNotEmpty()) {
                            input = ""
                            workspace.sendPracticeAiMessage(question, text) { restored -> input = restored }
                        }
                    },
                    enabled = input.isNotBlank(),
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "发送")
                }
            }
        }
    }
}

@Composable
private fun PracticeReviewScreen(
    session: PracticeSessionState,
    onJumpToQuestion: (Int) -> Unit,
    onBack: () -> Unit,
) {
    var filter by remember { mutableStateOf("all") } // all | wrong | unanswered
    val correct = session.correctCount ?: 0
    val wrong = session.wrongCount ?: 0
    val accuracy = if (session.answeredCount > 0) (correct * 100 / session.answeredCount) else 0
    val filtered = remember(session.items, filter) {
        when (filter) {
            "wrong" -> session.items.filter { it.isCorrect == 0 }
            "unanswered" -> session.items.filter { it.answeredAt == null }
            else -> session.items
        }
    }

    Column(Modifier.fillMaxSize()) {
        QbTopBar(title = "整卷复盘", subtitle = session.title, onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "review-summary") {
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${session.mode.label}已完成", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            ReviewStatColumn("正确率", "$accuracy%", MaterialTheme.colorScheme.primary)
                            ReviewStatColumn("答对", "$correct", QbSemanticPalette.correctGreen)
                            ReviewStatColumn("答错", "$wrong", QbSemanticPalette.wrongRed)
                            ReviewStatColumn("用时", formatElapsedMmSs(session.durationMs), MaterialTheme.colorScheme.onSurface)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("all" to "全部(${session.items.size})", "wrong" to "错题($wrong)", "unanswered" to "未答(${session.totalQuestions - session.answeredCount})").forEach { (k, l) ->
                                Surface(
                                    onClick = { filter = k },
                                    shape = KiyoriUiShapes.control,
                                    color = if (filter == k) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                                ) {
                                    Text(
                                        l,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (filter == k) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                item(key = "review-empty") {
                    Surface(
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(28.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when (filter) {
                                    "wrong" -> "太棒了！本次练习没有错题"
                                    "unanswered" -> "所有题目均已作答"
                                    else -> "暂无题目记录"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(filtered, key = { it.position }) { item ->
                    val statusText = when {
                        item.answeredAt == null -> "未作答"
                        item.isCorrect == 1 -> "正确 (${item.submittedAnswer})"
                        item.isCorrect == 0 -> "错误 (选 ${item.submittedAnswer} · 标答 ${item.question.answer})"
                        else -> "已作答 (${item.submittedAnswer})"
                    }
                    val statusColor = when {
                        item.isCorrect == 1 -> QbSemanticPalette.correctGreen
                        item.isCorrect == 0 -> QbSemanticPalette.wrongRed
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Surface(
                        onClick = { onJumpToQuestion(item.position) },
                        shape = KiyoriUiShapes.card,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "第 ${item.question.collectionPosition.takeIf { it > 0 } ?: item.position} 题 · ${item.question.typeLabel}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusColor, fontWeight = FontWeight.Medium)
                            }
                            Text(item.question.stem, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JumpLegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReviewStatColumn(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
