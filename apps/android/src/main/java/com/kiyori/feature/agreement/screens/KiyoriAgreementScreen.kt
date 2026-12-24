package com.kiyori.feature.agreement.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.kiyori.data.preferences.AgreementPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriTopBarGeometry
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriScrollHandle
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class KiyoriLegalDocument(
    @StringRes val titleResId: Int,
    @StringRes val summaryResId: Int,
    @StringRes val contentResId: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    USER_AGREEMENT(
        titleResId = R.string.kiyori_onboarding_user_agreement_title,
        summaryResId = R.string.kiyori_onboarding_user_agreement_summary,
        contentResId = R.string.kiyori_onboarding_user_agreement_content,
        icon = Icons.Default.Description,
    ),
    PRIVACY_POLICY(
        titleResId = R.string.kiyori_onboarding_privacy_policy_title,
        summaryResId = R.string.kiyori_onboarding_privacy_policy_summary,
        contentResId = R.string.kiyori_onboarding_privacy_policy_content,
        icon = Icons.Default.Security,
    ),
}

internal fun canAcceptKiyoriAgreement(
    checked: Boolean,
): Boolean = checked

@Composable
internal fun KiyoriAgreementConfirmationScreen(
    onAccepted: () -> Unit,
    onDeclined: () -> Unit,
) {
    var checked by rememberSaveable { mutableStateOf(false) }
    var selectedDocument by rememberSaveable {
        mutableStateOf<KiyoriLegalDocument?>(null)
    }

    BackHandler(enabled = selectedDocument != null) {
        selectedDocument = null
    }

    val document = selectedDocument
    val mist = kiyoriMistBackdropColors()
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .kiyoriMistBackdrop(mist)
                    .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            if (document != null) {
                KiyoriAgreementDocumentScreen(
                    document = document,
                    onBack = { selectedDocument = null },
                )
            } else {
                KiyoriAgreementSummary(
                    checked = checked,
                    onCheckedChange = { checked = it },
                    onOpenUserAgreement = {
                        selectedDocument = KiyoriLegalDocument.USER_AGREEMENT
                    },
                    onOpenPrivacyPolicy = {
                        selectedDocument = KiyoriLegalDocument.PRIVACY_POLICY
                    },
                    onDecline = onDeclined,
                    onAccept = onAccepted,
                )
            }
        }
    }
}

@Composable
internal fun KiyoriAgreementSummary(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpenUserAgreement: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onDecline: () -> Unit,
    onAccept: () -> Unit,
    modifier: Modifier = Modifier,
    agreementAlreadyAccepted: Boolean = false,
    interactionEnabled: Boolean = true,
    reviewing: Boolean = false,
    acceptModifier: Modifier = Modifier,
    declineModifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.kiyori_onboarding_agreement_title),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                lineHeight = 31.sp,
            )
            Text(
                text = stringResource(
                    if (reviewing) R.string.kiyori_onboarding_agreement_review_hint
                    else R.string.kiyori_onboarding_agreement_subtitle,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 22.sp,
            )
            AgreementHighlights()
            AgreementVersionChip()
            Text(
                text = stringResource(R.string.kiyori_onboarding_agreement_read_prompt),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            LegalDocumentEntry(
                document = KiyoriLegalDocument.USER_AGREEMENT,
                onClick = onOpenUserAgreement,
            )
            LegalDocumentEntry(
                document = KiyoriLegalDocument.PRIVACY_POLICY,
                onClick = onOpenPrivacyPolicy,
            )
            // 勾选说明随正文滚动，窄屏横屏或大字体下不挤占整个正文视口；底部仅固定操作。
            Surface(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = checked, enabled = !agreementAlreadyAccepted && interactionEnabled,
                            role = Role.Checkbox, onValueChange = onCheckedChange),
                shape = KiyoriUiShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                        enabled = !agreementAlreadyAccepted && interactionEnabled,
                    )
                    Text(
                        text = stringResource(R.string.kiyori_onboarding_agreement_checkbox),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 20.sp,
                    )
                }
            }
            if (!agreementAlreadyAccepted) Text(
                text = stringResource(R.string.kiyori_onboarding_agreement_checked_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))

        Button(
            onClick = onAccept,
            enabled = interactionEnabled && canAcceptKiyoriAgreement(checked),
            shape = KiyoriUiShapes.control,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            modifier =
                acceptModifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
        ) {
            Text(
                text = stringResource(
                    if (agreementAlreadyAccepted) R.string.kiyori_onboarding_agreement_continue
                    else R.string.kiyori_onboarding_agreement_accept,
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        TextButton(
            onClick = onDecline,
            enabled = interactionEnabled,
            modifier = declineModifier.fillMaxWidth().heightIn(min = 48.dp),
            colors =
                ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
        ) {
            Text(stringResource(
                if (reviewing) R.string.kiyori_onboarding_review_return
                else R.string.kiyori_onboarding_agreement_decline,
            ))
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun AgreementVersionChip() {
    Surface(
        shape = KiyoriUiShapes.control,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(
            text =
                stringResource(
                    R.string.kiyori_onboarding_agreement_version,
                    AgreementPreferences.CURRENT_AGREEMENT_VERSION,
                ),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
internal fun KiyoriLegalDocumentsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedDocument by rememberSaveable {
        mutableStateOf<KiyoriLegalDocument?>(null)
    }

    BackHandler(enabled = selectedDocument != null) {
        selectedDocument = null
    }

    val document = selectedDocument
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        if (document != null) {
            KiyoriAgreementDocumentScreen(
                document = document,
                onBack = { selectedDocument = null },
            )
        } else {
            KiyoriCollapsingSettingsPage(
                title = stringResource(R.string.kiyori_onboarding_legal_documents_title),
                onBack = onBack,
                body = {
                    HorizontalDivider()
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.kiyori_onboarding_legal_documents_desc),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text =
                                stringResource(
                                    R.string.kiyori_onboarding_agreement_version,
                                    AgreementPreferences.CURRENT_AGREEMENT_VERSION,
                                ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        AgreementHighlights()
                        LegalDocumentEntry(
                            document = KiyoriLegalDocument.USER_AGREEMENT,
                            onClick = {
                                selectedDocument = KiyoriLegalDocument.USER_AGREEMENT
                            },
                        )
                        LegalDocumentEntry(
                            document = KiyoriLegalDocument.PRIVACY_POLICY,
                            onClick = {
                                selectedDocument = KiyoriLegalDocument.PRIVACY_POLICY
                            },
                        )
                    }
                },
            )
        }
    }
}

@Composable
internal fun KiyoriLegalDocumentScreen(
    document: KiyoriLegalDocument,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    KiyoriAgreementDocumentScreen(document, onBack, modifier)
}

@Composable
internal fun KiyoriAgreementDocumentScreen(
    document: KiyoriLegalDocument,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 首启和设置复用一个正文与滚动 owner；切换文档/修订不能继承另一份正文的位置。
    key(document.name, AgreementPreferences.CURRENT_AGREEMENT_VERSION) {
        val raw = stringResource(document.contentResId, AgreementPreferences.CURRENT_AGREEMENT_VERSION)
        val contentKey = document.contentResId to AgreementPreferences.CURRENT_AGREEMENT_VERSION
        val sections = remember(contentKey, raw) { parseKiyoriLegalSections(raw) }
        val requesters = remember(contentKey, sections.size) { sections.map { BringIntoViewRequester() } }
        val scope = rememberCoroutineScope()
        var showContents by rememberSaveable(document.name) { mutableStateOf(false) }
        var pendingSection by remember(contentKey) { mutableStateOf<Int?>(null) }
        val scrollState = rememberScrollState()
        val showScrollHandle by remember(scrollState) { derivedStateOf { scrollState.maxValue > 0 } }
        // 两字动作随字体缩放扩宽，仍保留统一高度；大字体不能挤成两行或裁切。
        val contentsActionWidth = maxOf(KiyoriTopBarGeometry.action.dp, (32f * LocalDensity.current.fontScale + 16f).dp)
        // 拉链只更新真实 ScrollState；合并连续拖动，避免每个像素启动协程并在松手后积压。
        val seeks = remember(contentKey) { Channel<Float>(Channel.CONFLATED) }
        DisposableEffect(seeks) { onDispose { seeks.close() } }
        LaunchedEffect(scrollState, seeks) {
            for (fraction in seeks) scrollState.scrollTo(kiyoriLegalScrollTarget(fraction, scrollState.maxValue))
        }
        val context = LocalContext.current
        val documentTitle = stringResource(document.titleResId)
        val documentSummary = stringResource(document.summaryResId)
        val documentTone = if (document == KiyoriLegalDocument.USER_AGREEMENT) KiyoriSemanticTone.BLUE else KiyoriSemanticTone.PURPLE
        var copied by remember(contentKey) { mutableStateOf(false) }
        LaunchedEffect(copied) {
            if (copied) {
                delay(2000L)
                copied = false
            }
        }
        KiyoriCollapsingSettingsPage(
            title = documentTitle,
            onBack = onBack,
            modifier = modifier,
            headerActionWidth = contentsActionWidth,
            headerAction = {
                TextButton(onClick = { showContents = true }, contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(contentsActionWidth).height(KiyoriTopBarGeometry.action.dp).semantics {
                        stateDescription = if (showContents) "目录已打开" else "打开目录"
                    }) {
                    Text("目录", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
                }
            },
            body = {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    SelectionContainer(Modifier.fillMaxSize().verticalScroll(scrollState)) {
                        Column(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 24.dp, top = 12.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = KiyoriUiShapes.card,
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        KiyoriSemanticIconBadge(
                                            imageVector = document.icon,
                                            tone = documentTone,
                                            contentDescription = null,
                                            containerSize = 40.dp,
                                            iconSize = 21.dp,
                                            toneIsAuthoritative = true,
                                        )
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(
                                                text = documentTitle,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = "修订 ${AgreementPreferences.CURRENT_AGREEMENT_VERSION} · 共 ${(sections.size - 1).coerceAtLeast(1)} 条",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        TextButton(
                                            onClick = {
                                                val plainText = sections.joinToString("\n\n") { "${it.title}\n${it.body}" }
                                                context.copyPlainTextToClipboard(documentTitle, plainText)
                                                copied = true
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text(if (copied) "已复制" else "复制全文", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    Text(
                                        text = documentSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            sections.forEachIndexed { index, section ->
                                val isPreamble = index == 0
                                val paragraphs = remember(section.body) {
                                    section.body.split("\n\n").filter(String::isNotBlank)
                                }
                                Surface(
                                    shape = KiyoriUiShapes.card,
                                    color = if (isPreamble) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = BorderStroke(
                                        0.6.dp,
                                        if (isPreamble) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        },
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.bringIntoViewRequester(requesters[index]).semantics { heading() },
                                        ) {
                                            Surface(
                                                shape = KiyoriUiShapes.small,
                                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                            ) {
                                                Text(
                                                    text = if (isPreamble) "总则" else index.toString().padStart(2, '0'),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                )
                                            }
                                            Text(
                                                text = if (isPreamble) section.title else section.title.substringAfter(". ", section.title),
                                                modifier = Modifier.weight(1f),
                                                style = if (isPreamble) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                        HorizontalDivider(
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        )
                                        // 按自然段逐段排版：每段独立首行缩进与清晰段距，不向原文插入空格，复制仍保持规范纯文本。
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            paragraphs.forEachIndexed { pIdx, paragraphText ->
                                                val isMetaLine = isPreamble && pIdx == 0
                                                Text(
                                                    text = paragraphText,
                                                    style = if (isMetaLine) {
                                                        MaterialTheme.typography.labelMedium.copy(
                                                            fontWeight = FontWeight.Medium,
                                                        )
                                                    } else {
                                                        MaterialTheme.typography.bodyMedium.copy(
                                                            textIndent = TextIndent(firstLine = 2.em, restLine = 0.em),
                                                        )
                                                    },
                                                    textAlign = if (isMetaLine) TextAlign.Start else TextAlign.Justify,
                                                    lineHeight = if (isMetaLine) 20.sp else 25.sp,
                                                    color = if (isMetaLine) {
                                                        MaterialTheme.colorScheme.primary
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (showScrollHandle) KiyoriScrollHandle(
                        fraction = { scrollState.value.toFloat() / scrollState.maxValue.coerceAtLeast(1) },
                        onSeek = { seeks.trySend(it) },
                        description = "正文阅读进度，拖动快速定位",
                        modifier = Modifier.align(Alignment.CenterEnd).width(32.dp).fillMaxHeight(),
                    )
                }
                if (showContents) KiyoriModalBottomDrawer(onDismissRequest = {
                    showContents = false
                    // 与浏览器共用三态抽屉：退场动画结束再卸载和定位，Back 不穿透正文宿主。
                    pendingSection?.let { index -> scope.launch { requesters[index].bringIntoView() } }
                    pendingSection = null
                }) { dismissDrawer ->
                    KiyoriDrawerScaffold(title = "目录 · 共 ${sections.size} 章", onClose = dismissDrawer, scrollableContent = false) {
                        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                            itemsIndexed(sections, key = { index, _ -> index }) { index, section ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .clickable(
                                            enabled = pendingSection == null,
                                            role = Role.Button,
                                            onClickLabel = "定位章节",
                                        ) {
                                            pendingSection = index
                                            dismissDrawer()
                                        }
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        shape = KiyoriUiShapes.small,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            text = if (index == 0) "总则" else index.toString().padStart(2, '0'),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                        )
                                    }
                                    Text(
                                        text = if (index == 0) section.title else section.title.substringAfter(". ", section.title),
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (index != sections.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 20.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    )
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}

/** 按真实滚动范围定位；无可滚动正文时不产生越界值，非法进度保持首部。 */
internal fun kiyoriLegalScrollTarget(fraction: Float, maxValue: Int): Int =
    if (maxValue <= 0 || !fraction.isFinite()) 0
    else (fraction.coerceIn(0f, 1f).toDouble() * maxValue).toInt().coerceIn(0, maxValue)

internal data class KiyoriLegalSection(val title: String, val body: String)

/** 只解析随包发布的受控正文，不渲染远程 HTML；标题和正文均保留供选择复制。 */
internal fun parseKiyoriLegalSections(html: String): List<KiyoriLegalSection> {
    val paragraph = Regex("<p><b>(.*?)</b><br>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
    // 受控格式有误就明确失败，不能只显示成功匹配的部分而漏掉法律正文。
    require(paragraph.replace(html, "").isBlank()) { "Bundled legal document contains an unparsed section" }
    return paragraph.findAll(html).map { match ->
        KiyoriLegalSection(match.groupValues[1], match.groupValues[2].replace("<br>", "\n\n"))
    }.toList().also { sections ->
        require(sections.isNotEmpty() && sections.all { it.title.isNotBlank() && it.body.isNotBlank() }) {
            "Bundled legal document must contain complete sections"
        }
    }
}

@Composable
private fun AgreementHighlights() {
    Surface(
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Security, null, tint = kiyoriIconColor(Icons.Default.Security))
                Text("开始前，了解这三件事", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            listOf(
                "数据去向有边界" to "浏览网站、调用模型或联网扩展时，相关内容会发送给对应服务；本地保存不等于所有处理都离线。",
                "授权是独立选择" to "同意协议不会开启设备权限。你可以暂不授权，使用具体功能时再决定。",
                "重要操作请核验" to "AI 可能出错；脚本与自动化可能修改文件或设备。第三方服务可能收费，重要数据请先备份。",
            ).forEach { (title, body) ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(body, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 20.sp)
                }
            }
            Text("这里是阅读提示，完整权利与责任以以下两份文档为准。",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun LegalDocumentEntry(
    document: KiyoriLegalDocument,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = KiyoriUiShapes.field,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = document.icon,
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(document.titleResId),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(document.summaryResId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
