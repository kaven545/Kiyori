package com.kiyori.feature.toolbox.screens.questionbank.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.questionbank.PracticeMode
import com.kiyori.feature.toolbox.screens.questionbank.PracticeSessionItem
import com.kiyori.feature.toolbox.screens.questionbank.PracticeSessionState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankUiState
import com.kiyori.feature.toolbox.screens.questionbank.QuestionBankWorkspace
import com.kiyori.feature.toolbox.screens.questionbank.QuestionItem
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.common.displays.MarkdownTextComposable
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriStatusBarSurface
import com.kiyori.ui.components.KiyoriTopBarIconButton
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QuestionBankPracticeScreen(
    state: QuestionBankUiState,
    session: PracticeSessionState,
    workspace: QuestionBankWorkspace,
    onClose: () -> Unit,
) {
    if (state.showReviewScreen && session.status == "complete") {
        PracticeReviewScreen(
            session = session,
            onJumpToQuestion = { pos ->
                workspace.updateActiveSessionCursor(pos, session.durationMs)
                workspace.setShowReviewScreen(false)
            },
            onBack = onClose,
        )
        return
    }

    val scope = rememberCoroutineScope()
    val initialPage = (session.lastPosition - 1).coerceIn(0, (session.items.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { session.items.size })
    var elapsedMs by remember(session.sessionId) { mutableLongStateOf(session.durationMs) }
    var showSheetJump by remember { mutableStateOf(false) }
    var showAiSheetFor by remember { mutableStateOf<QuestionItem?>(null) }
    var showFinishConfirm by remember { mutableStateOf(false) }

    // 实时计时器（仅 active 状态递增）
    LaunchedEffect(session.sessionId, session.status) {
        if (session.status != "active") return@LaunchedEffect
        while (true) {
            delay(1000L)
            elapsedMs += 1000L
        }
    }

    // 切题同步防抖保存浏览位置游标
    LaunchedEffect(pagerState.currentPage, session.sessionId) {
        val pos = pagerState.currentPage + 1
        delay(250L)
        workspace.updateActiveSessionCursor(pos, elapsedMs)
    }

    val currentItem = session.items.getOrNull(pagerState.currentPage)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 固定列刷题顶栏：返回、题库标题/模式/进度、计时、交卷/复盘（切题动画绝不带动右侧控件水平位移）
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
            KiyoriStatusBarSurface()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KiyoriTopBarIconButton(onClick = {
                    workspace.updateActiveSessionCursor(pagerState.currentPage + 1, elapsedMs)
                    onClose()
                }) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = session.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.extraSmall,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = session.mode.label,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = "${session.answeredCount}/${session.totalQuestions} 已答",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Outlined.Schedule, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = formatElapsedMmSs(elapsedMs),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (session.status == "active") {
                    Surface(
                        onClick = { showFinishConfirm = true },
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(
                            text = if (session.mode == PracticeMode.MEMORIZE) "完成" else "交卷",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                } else {
                    Surface(
                        onClick = { workspace.setShowReviewScreen(true) },
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Text(
                            text = "成绩单",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }

        // 左右滑动题卡
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) { pageIndex ->
            val item = session.items[pageIndex]
            val draft = state.sessionDrafts[item.position].orEmpty()
            PracticeQuestionPage(
                session = session,
                item = item,
                draftAnswer = draft,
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
                                if (session.mode == PracticeMode.SPEED) delay(360L)
                                pagerState.animateScrollToPage(pageIndex + 1)
                            }
                        }
                    }
                },
                onOpenAiDrawer = { q ->
                    workspace.openPracticeAiSheet(q)
                    showAiSheetFor = q
                },
            )
        }

        // 底部固定操作栏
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
                                    delay(360L)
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

    // 题号跳转抽屉（支持下拉关闭，自动定位当前题号，虚线标识未交草稿）
    if (showSheetJump) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSheetJump = false },
            sheetState = sheetState,
            shape = KiyoriUiShapes.sheet,
        ) {
            PracticeJumpSheetContent(
                session = session,
                currentIndex = pagerState.currentPage,
                drafts = state.sessionDrafts,
                onSelectIndex = { idx ->
                    showSheetJump = false
                    scope.launch { pagerState.scrollToPage(idx) }
                },
            )
        }
    }

    // 题内 AI 讲题抽屉（不离开原题、不清空草稿、不改变滚动位置）
    showAiSheetFor?.let { targetQuestion ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                workspace.stopPracticeAiStreaming()
                showAiSheetFor = null
            },
            sheetState = sheetState,
            shape = KiyoriUiShapes.sheet,
        ) {
            PracticeAiDrawerContent(
                question = targetQuestion,
                state = state,
                workspace = workspace,
            )
        }
    }

    // 交卷确认弹窗
    if (showFinishConfirm) {
        val draftCount = state.sessionDrafts.count { (pos, v) ->
            v.isNotBlank() && session.items.getOrNull(pos - 1)?.answeredAt == null
        }
        val unansweredCount = (session.totalQuestions - session.answeredCount - draftCount).coerceAtLeast(0)
        val msg = when (session.mode) {
            PracticeMode.MEMORIZE -> "确认完成本次背题记录？"
            else -> buildString {
                if (draftCount > 0) append("将同时提交 $draftCount 道已暂存草稿。")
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
                workspace.finishActiveSession(elapsedMs)
            },
            onDismiss = { showFinishConfirm = false },
        )
    }
}

@Composable
private fun PracticeQuestionPage(
    session: PracticeSessionState,
    item: PracticeSessionItem,
    draftAnswer: String,
    workspace: QuestionBankWorkspace,
    onSelectDraft: (String) -> Unit,
    onAutoSubmitAndAdvance: (answer: String, advanceOnlyIfCorrect: Boolean) -> Unit,
    onOpenAiDrawer: (QuestionItem) -> Unit,
) {
    val q = item.question
    val isActive = session.status == "active"
    val isMemorize = session.mode == PracticeMode.MEMORIZE
    val isTestActive = session.mode == PracticeMode.TEST && isActive
    val solutionUnlocked = isMemorize || session.status == "complete" || (!isTestActive && item.answeredAt != null)
    val isMultiChoice = q.canonicalType == "多选题"
    val isObjectiveOptions = q.options.isNotEmpty()
    val canEditAnswer = isActive && !isMemorize && (item.answeredAt == null || isTestActive)

    val currentEffectiveAnswer = item.submittedAnswer ?: draftAnswer
    val selectedLetters = remember(currentEffectiveAnswer) {
        currentEffectiveAnswer.uppercase().filter { it in 'A'..'J' }.toSet()
    }
    val correctLetters = remember(q.normalizedAnswer) {
        q.normalizedAnswer.orEmpty().uppercase().filter { it in 'A'..'J' }.toSet()
    }

    var editingNote by remember(item.question.occurrenceId) { mutableStateOf(false) }
    var noteDraft by remember(item.question.occurrenceId, item.note) { mutableStateOf(item.note) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 题号与元信息（原题号与当前顺序进度清晰分离）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "第 ${q.collectionPosition.takeIf { it > 0 } ?: item.position} 题 · 当前 ${item.position}/${session.totalQuestions}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            if (q.sourceCode.isNotBlank()) {
                Text(q.sourceCode, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = KiyoriUiShapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    text = q.typeLabel,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = "${session.orderMode.label}${if (isMultiChoice) " · 多选" else ""}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // A3/A4 共享病例题干
        q.groups.firstOrNull()?.let { group ->
            Surface(
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("共用题干", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(group.sharedStem, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // 题干正文（支持 Markdown/LaTeX）
        QbMarkdownOrHighlightedText(
            text = q.groups.firstOrNull()?.subStem?.takeIf { it.isNotBlank() } ?: q.stem,
            textColor = MaterialTheme.colorScheme.onBackground,
            useMarkdown = true,
        )

        // 题目配图
        QbQuestionImagesRow(q.imageIds, workspace.db)

        // 选项或主观/填空输入
        if (isObjectiveOptions) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                q.options.forEach { opt ->
                    val letter = opt.label.first().uppercaseChar()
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

        // 解锁后的答案、考点还原、标准解析、私有笔记与问 AI 入口
        if (solutionUnlocked) {
            Spacer(Modifier.height(4.dp))
            QbSolutionSectionCard(
                title = "答案",
                backgroundColor = QbSemanticPalette.answerBg,
                borderColor = QbSemanticPalette.answerBorder,
                titleColor = QbSemanticPalette.answerTitle,
                bodyColor = QbSemanticPalette.answerText,
            ) {
                val summaryLine = buildString {
                    append("标准答案：")
                    append(q.answer.orEmpty().ifBlank { "（无）" })
                    if (!isMemorize && !item.submittedAnswer.isNullOrBlank()) {
                        append("   |   你的答案：")
                        append(item.submittedAnswer)
                    }
                }
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = QbSemanticPalette.answerText,
                )
            }

            if (!q.point.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "考点还原",
                    backgroundColor = QbSemanticPalette.pointBg,
                    borderColor = QbSemanticPalette.pointBorder,
                    titleColor = QbSemanticPalette.pointTitle,
                    bodyColor = QbSemanticPalette.pointText,
                ) {
                    QbMarkdownOrHighlightedText(q.point, QbSemanticPalette.pointText, useMarkdown = true)
                }
            }

            if (!q.explanation.isNullOrBlank()) {
                QbSolutionSectionCard(
                    title = "标准解析",
                    backgroundColor = QbSemanticPalette.explainBg,
                    borderColor = QbSemanticPalette.explainBorder,
                    titleColor = QbSemanticPalette.explainTitle,
                    bodyColor = QbSemanticPalette.explainText,
                ) {
                    QbMarkdownOrHighlightedText(q.explanation, QbSemanticPalette.explainText, useMarkdown = true)
                }
            }

            // 私有笔记卡片（位于标准解析之后）
            Surface(
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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

            // 题内 AI 讲题入口（解析解锁后出现）
            FilledTonalButton(
                onClick = { onOpenAiDrawer(q) },
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
            ) {
                Icon(Icons.Outlined.AutoAwesome, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("问 AI 深度解析本题")
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PracticeBottomActionBar(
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
    val showSubmit = isActive && session.mode != PracticeMode.MEMORIZE &&
        (item.answeredAt == null || session.mode == PracticeMode.TEST) &&
        draftAnswer.isNotBlank() &&
        (
            session.mode == PracticeMode.PRACTICE ||
                item.question.canonicalType == "多选题" ||
                item.question.options.isEmpty()
            )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onPrev,
                    enabled = hasPrev,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text("上一题", maxLines = 1)
                }

                OutlinedButton(
                    onClick = onOpenJump,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.GridView, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("题号", maxLines = 1)
                }

                if (showSubmit) {
                    Button(
                        onClick = { onSubmitCurrent(draftAnswer) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text(if (session.mode == PracticeMode.TEST) "保存" else "提交", maxLines = 1)
                    }
                } else {
                    OutlinedButton(
                        onClick = onToggleFavorite,
                        modifier = Modifier.weight(1f),
                        shape = KiyoriUiShapes.control,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            if (item.isFavorite) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            null,
                            modifier = Modifier.size(16.dp),
                            tint = if (item.isFavorite) Color(0xFFC07A12) else MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(if (item.isFavorite) "已藏" else "收藏", maxLines = 1)
                    }
                }

                if (onRemoveWrong != null && !showSubmit) {
                    IconButton(onClick = onRemoveWrong) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = "移出错题", tint = QbSemanticPalette.wrongRed)
                    }
                }

                Button(
                    onClick = onNext,
                    enabled = hasNext,
                    shape = KiyoriUiShapes.control,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text("下一题", maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PracticeJumpSheetContent(
    session: PracticeSessionState,
    currentIndex: Int,
    drafts: Map<Int, String>,
    onSelectIndex: (Int) -> Unit,
) {
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = (currentIndex - 10).coerceAtLeast(0))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 460.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("题号目录 (${session.totalQuestions} 题)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "已答 ${session.answeredCount} · 草稿 ${drafts.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Adaptive(minSize = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            items(session.items, key = { it.position }) { slot ->
                val idx = slot.position - 1
                val isCurrent = idx == currentIndex
                val hasDraft = !drafts[slot.position].isNullOrBlank() && slot.answeredAt == null
                val (bg, border, fg) = when {
                    isCurrent -> Triple(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                    slot.isCorrect == 1 -> Triple(QbSemanticPalette.correctGreenBg, QbSemanticPalette.correctGreen, QbSemanticPalette.correctGreen)
                    slot.isCorrect == 0 -> Triple(QbSemanticPalette.wrongRedBg, QbSemanticPalette.wrongRed, QbSemanticPalette.wrongRed)
                    slot.answeredAt != null -> Triple(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimaryContainer)
                    hasDraft -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), MaterialTheme.colorScheme.primary)
                    else -> Triple(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.onSurface)
                }
                Surface(
                    onClick = { onSelectIndex(idx) },
                    shape = KiyoriUiShapes.small,
                    color = bg,
                    border = BorderStroke(if (isCurrent || hasDraft) 1.5.dp else 1.dp, border),
                    modifier = Modifier.height(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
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
private fun PracticeAiDrawerContent(
    question: QuestionItem,
    state: QuestionBankUiState,
    workspace: QuestionBankWorkspace,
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
            .fillMaxWidth()
            .heightIn(min = 380.dp, max = 580.dp)
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Text("AI 讲题助手", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        // 四个快捷提问芯片
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                "请逐项剖析这道题的正确答案与各干扰项排除依据",
                "这道题有哪些常见易错点和记忆口诀？",
                "请围绕本题核心考点做系统知识点拓展",
                "请基于本题考点出一道举一反三的变式练习题",
            ).zip(listOf("深度解析", "易错点剖析", "知识点拓展", "同类变式题")).forEach { (prompt, label) ->
                Surface(
                    onClick = {
                        if (!state.sheetAiStreaming) {
                            workspace.sendPracticeAiMessage(question, prompt) { restored -> input = restored }
                        }
                    },
                    shape = KiyoriUiShapes.pill,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Text(
                        text = label,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.sheetAiMessages.isEmpty() && !state.sheetAiStreaming) {
                item {
                    Text(
                        "点选上方快捷问题，或输入你的疑问，AI 将结合本题题干、选项、答案与题库知识为你详细讲解。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(state.sheetAiMessages, key = { it.messageId }) { msg ->
                val isUser = msg.role == "user"
                Surface(
                    shape = KiyoriUiShapes.card,
                    color = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (isUser) "你" else "Kiyori 助教",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                            )
                            if (!isUser) {
                                IconButton(
                                    onClick = { context.copyPlainTextToClipboard("AI 讲题", msg.content) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = "复制", modifier = Modifier.size(16.dp))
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
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Kiyori 助教正在讲解…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KiyoriOutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("继续追问本题细节…") },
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

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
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
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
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

@Composable
private fun ReviewStatColumn(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
