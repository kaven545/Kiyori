package com.webtoapp.embedded

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.webtoapp.R
import com.webtoapp.core.i18n.Strings
import com.webtoapp.ui.design.WtaLoadingIndicator
import com.webtoapp.ui.design.WtaRadius
import kotlinx.coroutines.launch

/** 首页实测浮层高度（FAB + 底栏或仅底栏）传给列表末尾留白，避免写死 96dp / 80dp。 */
internal val LocalStudioOverlayBottomPaddingDp = compositionLocalOf<Dp> { 96.dp }

/** 仅由首页显式启用，防止 WtaScaffold 与宿主 BottomBar 重复消费底部导航栏安全区。 */
internal val LocalWtaScaffoldConsumeInsets = compositionLocalOf { false }

@Composable
internal fun studioString(@StringRes id: Int, vararg args: Any): String {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val langTag = WebToAppDesign.currentHostLanguageTag
    val readyLang = StudioStartupLanguage.ready.value
    return remember(context, config, langTag, readyLang, id, args.contentHashCode()) {
        StudioStartupLanguage.studioString(context, id, *args)
    }
}

/**
 * 带关闭门禁的底部抽屉统一分发：安装宿主时交由 Kiyori GuardedDrawer，
 * 独立预览或无宿主测试回退原 ModalBottomSheet，绝不触碰 checkNotNull(chrome)。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioGuardedDrawer(
    onDismiss: () -> Unit,
    dismissEnabled: Boolean,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    if (WebToAppDesign.isInstalled) {
        WebToAppDesign.GuardedDrawer(
            onDismiss = onDismiss,
            enabled = dismissEnabled,
            body = content,
        )
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = { if (dismissEnabled) onDismiss() },
        sheetGesturesEnabled = dismissEnabled,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissEnabled,
            shouldDismissOnClickOutside = dismissEnabled,
        ),
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = WtaRadius.Dialog, topEnd = WtaRadius.Dialog),
    ) {
        val dismiss: () -> Unit = {
            if (dismissEnabled) {
                scope.launch {
                    sheetState.hide()
                    if (!sheetState.isVisible) onDismiss()
                }
            }
        }
        content(dismiss)
    }
}

/** 默认可关闭底部抽屉统一分发：宿主安装态复用 KiyoriModalBottomDrawer，无宿主回退原 ModalBottomSheet。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioModalDrawer(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    if (WebToAppDesign.isInstalled) {
        WebToAppDesign.ModalBottomDrawer(
            onDismissRequest = onDismiss,
            gesturesEnabled = true,
            content = content,
        )
        return
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = WtaRadius.Dialog, topEnd = WtaRadius.Dialog),
    ) {
        val dismiss: () -> Unit = {
            scope.launch {
                sheetState.hide()
                if (!sheetState.isVisible) onDismiss()
            }
        }
        content(dismiss)
    }
}

/** 宿主安装态统一委托 KiyoriSwitchImpl（对比度 1.6 与自定义 thumb 优先），触感由调用方 onChange 单点持有。 */
@Composable
fun StudioSwitchControl(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    thumbContent: (@Composable () -> Unit)? = null,
    interactionSource: MutableInteractionSource,
) {
    if (WebToAppDesign.isInstalled) {
        WebToAppDesign.StudioSwitch(
            checked = checked,
            change = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            thumb = thumbContent,
            source = interactionSource,
        )
        return
    }
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        thumbContent = thumbContent,
        interactionSource = interactionSource,
    )
}

/** 宿主安装态委托 KiyoriSettingsNavRow（带镜像箭头与统一行反馈），无宿主单测回退紧凑行。 */
@Composable
fun StudioToolRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    if (WebToAppDesign.isInstalled) {
        WebToAppDesign.ToolRow(icon = icon, title = title, subtitle = subtitle, onClick = onClick)
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

data class StudioQuickActionItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

/**
 * 实测文案宽度的项目操作网格：优先 4 列，宽不足改 2×2，再不足改单列列表，每槽至少 48dp。
 */
@Composable
fun StudioResponsiveQuickActions(
    items: List<StudioQuickActionItem>,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labelStyle = MaterialTheme.typography.labelMedium
    val gap = 8.dp
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val horizontalPaddingPx = with(density) { 16.dp.toPx() }
        val maxLabelWidthPx = remember(items, labelStyle, density.fontScale, density.density) {
            items.maxOfOrNull { item ->
                measurer.measure(text = item.label, style = labelStyle, maxLines = 1).size.width.toFloat()
            } ?: 0f
        }
        val minItemWidthDp = with(density) { (maxLabelWidthPx + horizontalPaddingPx).toDp() }.coerceAtLeast(48.dp)
        val availWidth = maxWidth
        val fitsFour = items.size == 4 && (minItemWidthDp * 4 + gap * 3) <= availWidth
        val fitsTwo = (minItemWidthDp * 2 + gap) <= availWidth

        when {
            fitsFour -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items.forEach { item ->
                        StudioQuickActionTile(item, Modifier.weight(1f))
                    }
                }
            }
            fitsTwo -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            row.forEach { item ->
                                StudioQuickActionTile(item, Modifier.weight(1f))
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    items.forEach { item ->
                        Surface(
                            onClick = item.onClick,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(WtaRadius.Control),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(item.icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(item.label, style = labelStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioQuickActionTile(
    item: StudioQuickActionItem,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = item.onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(WtaRadius.Control),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(item.icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(item.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 网页创建向导底栏（W03-01）：零投影、0.5dp 发丝线、单次 navigationBarsPadding、按实测宽度决定并排或堆叠。
 */
@Composable
fun StudioCreateAppBottomBar(
    canPreview: Boolean,
    isPreviewSaving: Boolean,
    isSaving: Boolean,
    onPreview: () -> Unit,
    onSave: () -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = MaterialTheme.typography.labelLarge
    val previewLabel = Strings.btnPreview
    val saveLabel = Strings.btnSave
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                val chromeExtraPx = with(density) { (18.dp + 8.dp + 32.dp).toPx() }
                val previewNeeded = with(density) {
                    (measurer.measure(previewLabel, style = textStyle, maxLines = 1).size.width + chromeExtraPx).toDp()
                }
                val saveNeeded = with(density) {
                    (measurer.measure(saveLabel, style = textStyle, maxLines = 1).size.width + chromeExtraPx).toDp()
                }
                val singleRow = (previewNeeded + saveNeeded + 12.dp) <= maxWidth

                if (singleRow) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CreatePreviewButton(canPreview, isPreviewSaving, previewLabel, onPreview, Modifier.weight(1f))
                        CreateSaveButton(isSaving, saveLabel, onSave, Modifier.weight(1f))
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CreateSaveButton(isSaving, saveLabel, onSave, Modifier.fillMaxWidth())
                        CreatePreviewButton(canPreview, isPreviewSaving, previewLabel, onPreview, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun CreatePreviewButton(
    canPreview: Boolean,
    isPreviewSaving: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = canPreview,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(WtaRadius.Control),
    ) {
        if (isPreviewSaving) {
            WtaLoadingIndicator(size = 18.dp)
        } else {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CreateSaveButton(
    isSaving: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Button(
        onClick = onClick,
        enabled = !isSaving,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(WtaRadius.Control),
    ) {
        if (isSaving) {
            WtaLoadingIndicator(size = 18.dp)
        } else {
            Icon(Icons.Outlined.Save, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * APK 构建底栏（W02-01）：实测主操作与次操作所需宽度，窄屏优先完整显示构建/重试/安装主操作，
 * 次行放 AAB 与可选打开按钮；忙态仅显示原取消按钮并保持 isCancelling。
 */
@Composable
fun StudioBuildBottomBar(
    isBuilding: Boolean,
    isCancelling: Boolean,
    hasBuiltApk: Boolean,
    isFailed: Boolean,
    targetInstalled: Boolean,
    onCancelBuild: () -> Unit,
    onExportAab: () -> Unit,
    onOpenInstalled: () -> Unit,
    onPrimaryAction: () -> Unit,
) {
    val cancelLabel = if (isCancelling) {
        studioString(R.string.wta_studio_build_cancelling)
    } else {
        studioString(R.string.wta_studio_build_cancel)
    }
    val aabLabel = studioString(R.string.wta_studio_build_aab)
    val openLabel = studioString(R.string.wta_studio_build_open)
    val primaryLabel = when {
        hasBuiltApk -> studioString(R.string.wta_studio_build_install_apk)
        isFailed -> studioString(R.string.wta_studio_build_rebuild_apk)
        else -> studioString(R.string.wta_studio_build_start_apk)
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val textStyle = MaterialTheme.typography.labelLarge

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (isBuilding) {
                    OutlinedButton(
                        onClick = onCancelBuild,
                        enabled = !isCancelling,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(WtaRadius.Control),
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(cancelLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    val aabWidth = with(density) {
                        measurer.measure(aabLabel, style = textStyle, maxLines = 1).size.width.toDp() + 32.dp
                    }
                    val openWidth = if (targetInstalled) {
                        with(density) {
                            measurer.measure(openLabel, style = textStyle, maxLines = 1).size.width.toDp() + 52.dp
                        }
                    } else 0.dp
                    val primaryWidth = with(density) {
                        measurer.measure(primaryLabel, style = textStyle, maxLines = 1).size.width.toDp() + 62.dp
                    }
                    val gaps = if (targetInstalled) 16.dp else 8.dp
                    val singleRow = (aabWidth + openWidth + primaryWidth + gaps) <= maxWidth

                    if (singleRow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onExportAab,
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(WtaRadius.Control),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                            ) {
                                Text(aabLabel, maxLines = 1)
                            }
                            if (targetInstalled) {
                                OutlinedButton(
                                    onClick = onOpenInstalled,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(WtaRadius.Control),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(openLabel, maxLines = 1)
                                }
                            }
                            Button(
                                onClick = onPrimaryAction,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                shape = RoundedCornerShape(WtaRadius.Control),
                            ) {
                                Icon(
                                    imageVector = if (hasBuiltApk) Icons.Outlined.GetApp else Icons.Outlined.Build,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onPrimaryAction,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                shape = RoundedCornerShape(WtaRadius.Control),
                            ) {
                                Icon(
                                    imageVector = if (hasBuiltApk) Icons.Outlined.GetApp else Icons.Outlined.Build,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onExportAab,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(WtaRadius.Control),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                ) {
                                    Text(aabLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (targetInstalled) {
                                    OutlinedButton(
                                        onClick = onOpenInstalled,
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                        shape = RoundedCornerShape(WtaRadius.Control),
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                    ) {
                                        Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(openLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
