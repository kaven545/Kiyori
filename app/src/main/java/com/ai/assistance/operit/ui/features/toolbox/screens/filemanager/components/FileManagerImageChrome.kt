package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.ai.assistance.operit.R
import com.ai.assistance.operit.ui.components.KiyoriActionRole
import com.ai.assistance.operit.ui.components.KiyoriToolbarAction
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuIconBadge
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuTone
import com.ai.assistance.operit.ui.features.websession.browser.chrome.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.resolveColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 图片分类页的浏览顶栏：与文件管理器右上角相同的四个语义色动作，选择从长按进入。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileManagerImageBrowseTopBar(grid: Boolean, hasQuery: Boolean, hasFilter: Boolean,
    onBack: () -> Unit, onSearch: () -> Unit, onFilter: () -> Unit, onSort: () -> Unit, onToggleView: () -> Unit,
) {
    TopAppBar(
        windowInsets = WindowInsets.statusBars,
        title = { Text("图片", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回文件管理首页") } },
        actions = {
            KiyoriToolbarAction(Icons.Outlined.Search, "搜索图片", KiyoriActionRole.NAVIGATE, badge = hasQuery, onClick = onSearch)
            KiyoriToolbarAction(Icons.Outlined.Tune, "过滤图片", KiyoriActionRole.ORGANIZE, selected = hasFilter, badge = hasFilter, onClick = onFilter)
            KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序图片", KiyoriActionRole.ARRANGE, onClick = onSort)
            // 刷新交给下拉手势；扫描只在下拉指示器上体现，不占用动作位也不禁用视图切换。
            KiyoriToolbarAction(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                if (grid) "切换详细列表" else "切换四列图标", KiyoriActionRole.CONFIGURE, onClick = onToggleView)
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
            navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
            actionIconContentColor = MaterialTheme.colorScheme.onBackground,
        ),
    )
}

/** 选择态顶栏：左“全选”、中“已选择 N 项”、右“取消”，三个槽位独立对齐使标题保持真正居中。 */
@Composable
internal fun FileManagerImageSelectionTopBar(count: Int, onSelectAll: () -> Unit, onCancel: () -> Unit) {
    val accent = KiyoriSemanticTone.ORANGE.resolveColors().icon
    Surface(color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp)) {
            TextButton(onClick = onSelectAll, modifier = Modifier.align(Alignment.CenterStart)) { Text("全选", color = accent) }
            Text("已选择 $count 项", Modifier.align(Alignment.Center), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.CenterEnd)) { Text("取消", color = accent) }
        }
    }
}

/** 两个范围切换：黑色当前项、灰色其他项、蓝色指示线，且不使用点击涟漪或底色。 */
@Composable
internal fun FileManagerImageScopeTabs(folders: Boolean, onSelect: (Boolean) -> Unit) {
    val indicator = KiyoriSemanticTone.BLUE.resolveColors().icon
    Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        listOf(false to "全部图片", true to "文件夹").forEach { (value, title) ->
            val active = folders == value
            val interaction = remember { MutableInteractionSource() }
            Column(
                Modifier.weight(1f).semantics { selected = active; role = Role.Tab }
                    .clickable(interactionSource = interaction, indication = null, onClickLabel = title) { if (!active) onSelect(value) }
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(5.dp))
                Box(Modifier.width(28.dp).height(2.5.dp).clip(CircleShape)
                    .background(if (active) indicator else androidx.compose.ui.graphics.Color.Transparent))
            }
        }
    }
}

/** 路径分段导航：根与每一级都可点击回跳，末级只读；返回键承担“上一级”，不再另设按钮。 */
@Composable
internal fun FileManagerImagePathBar(directory: String, countLabel: String, onNavigate: (String) -> Unit) {
    val scroll = rememberScrollState()
    val segments = directory.split('/').filter { it.isNotEmpty() }
    // 末级在最右侧：等新路径完成测量、maxValue 更新后再贴到末尾，否则会停在上一级的宽度上。
    LaunchedEffect(directory) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            FileManagerImageCrumb("内部存储", segments.isEmpty()) { onNavigate("") }
            segments.forEachIndexed { index, segment ->
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                FileManagerImageCrumb(segment, index == segments.lastIndex) {
                    onNavigate(segments.take(index + 1).joinToString("/"))
                }
            }
        }
        Text(countLabel, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall,
            maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FileManagerImageCrumb(label: String, current: Boolean, onClick: () -> Unit) {
    Text(label, Modifier.clip(KiyoriUiShapes.control)
        .then(if (current) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "跳转到 $label", onClick = onClick))
        .padding(horizontal = 6.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium, maxLines = 1,
        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
}

internal data class FileManagerImageBarAction(val label: String, val icon: ImageVector, val enabled: Boolean, val onClick: () -> Unit)

/** 选择态浮动操作条：等宽五格，图标在上、文案在下，禁用项保留位置以免布局在写入期间跳动。 */
@Composable
internal fun FileManagerImageSelectionBar(actions: List<FileManagerImageBarAction>) {
    Surface(shape = RoundedCornerShape(22.dp), color = kiyoriSurfaceColors().sheet,
        shadowElevation = KiyoriSurfaceTokens.sheetElevation,
        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            actions.forEach { action ->
                Column(Modifier.weight(1f).clip(KiyoriUiShapes.control)
                    .clickable(enabled = action.enabled, role = Role.Button, onClickLabel = action.label, onClick = action.onClick)
                    .alpha(if (action.enabled) 1f else 0.38f).padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(action.icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(5.dp))
                    Text(action.label, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

internal data class FileManagerImageMenuAction(val label: String, val icon: ImageVector,
    val tone: WebSessionBrowserMenuTone, val enabled: Boolean, val onClick: () -> Unit)

/** 与文件管理器长按菜单同款的底部抽屉：同一几何、同一动画与遮罩，仅承载图片可用的动作。 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun FileManagerImageActionMenu(summary: String, location: String, actions: List<FileManagerImageMenuAction>,
    onDismissRequest: () -> Unit, onSettings: () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    fun close(action: (() -> Unit)? = null) {
        if (closing) return
        closing = true; visible = false
        scope.launch { delay(140); latestDismiss(); action?.invoke() }
    }
    LaunchedEffect(Unit) { visible = true }
    com.kiyori.design.theme.KiyoriBrowserTheme {
        Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false,
            dismissOnBackPress = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect { window?.setDimAmount(0f) }
            BackHandler { close() }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                AnimatedVisibility(visible, enter = fadeIn(tween(140)), exit = fadeOut(tween(120))) {
                    Box(Modifier.fillMaxSize().background(kiyoriSurfaceColors().modalScrim).clickable { close() })
                }
                val maximumHeight = maxHeight * 0.85f
                AnimatedVisibility(visible, Modifier.align(Alignment.BottomCenter),
                    enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 4 },
                    exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { it / 4 }) {
                    Surface(shape = KiyoriUiShapes.sheet, color = kiyoriSurfaceColors().sheet,
                        shadowElevation = KiyoriSurfaceTokens.sheetElevation,
                        modifier = Modifier.fillMaxWidth().heightIn(max = maximumHeight)) {
                        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                            .padding(start = WEB_SESSION_BROWSER_MENU_START_PADDING_DP.dp, top = WEB_SESSION_BROWSER_MENU_TOP_PADDING_DP.dp,
                                end = WEB_SESSION_BROWSER_MENU_END_PADDING_DP.dp, bottom = WEB_SESSION_BROWSER_MENU_BOTTOM_PADDING_DP.dp),
                            verticalArrangement = Arrangement.spacedBy(WEB_SESSION_BROWSER_MENU_ROW_SPACING_DP.dp)) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                                Text(summary, style = MaterialTheme.typography.labelMedium)
                                Text(location, maxLines = 1, overflow = TextOverflow.StartEllipsis, style = MaterialTheme.typography.bodySmall)
                            }
                            actions.chunked(5).forEach { row ->
                                Row(Modifier.fillMaxWidth()) {
                                    row.forEach { action ->
                                        Surface(onClick = { close(action.onClick) }, enabled = action.enabled && !closing,
                                            color = kiyoriSurfaceColors().sheet, shape = KiyoriUiShapes.control,
                                            modifier = Modifier.weight(1f).alpha(if (action.enabled) 1f else 0.38f)) {
                                            Column(Modifier.padding(horizontal = WEB_SESSION_BROWSER_MENU_CELL_HORIZONTAL_PADDING_DP.dp,
                                                vertical = WEB_SESSION_BROWSER_MENU_CELL_VERTICAL_PADDING_DP.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally) {
                                                WebSessionBrowserMenuIconBadge(imageVector = action.icon, tone = action.tone, contentDescription = null,
                                                    containerSize = WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP.dp,
                                                    iconSize = WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP.dp)
                                                Spacer(Modifier.height(WEB_SESSION_BROWSER_MENU_ICON_LABEL_SPACING_DP.dp))
                                                Text(action.label, Modifier.fillMaxWidth().height(WEB_SESSION_BROWSER_MENU_LABEL_HEIGHT_DP.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = WEB_SESSION_BROWSER_MENU_LABEL_SIZE_SP.sp, lineHeight = 12.sp, maxLines = 2,
                                                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(
                                start = WEB_SESSION_BROWSER_MENU_BOTTOM_ROW_HORIZONTAL_PADDING_DP.dp,
                                top = WEB_SESSION_BROWSER_MENU_BOTTOM_ROW_TOP_PADDING_DP.dp,
                                end = WEB_SESSION_BROWSER_MENU_BOTTOM_ROW_HORIZONTAL_PADDING_DP.dp,
                            ), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    BottomMenuAction("收起", R.drawable.ic_kiyori_tool_collapse, { close() }, WebSessionBrowserMenuTone.COLLAPSE)
                                }
                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    BottomMenuAction("设置", R.drawable.ic_kiyori_tool_settings, { close(onSettings) }, WebSessionBrowserMenuTone.SETTINGS)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 搜索抽屉：草稿在抽屉内维护，关闭动画结束后才落到目录状态，避免半途过滤当前网格。 */
@Composable
internal fun FileManagerImageSearchDrawer(query: String, onDismiss: () -> Unit, onApply: (String) -> Unit) {
    var draft by remember { mutableStateOf(query) }
    var submit by remember { mutableStateOf<String?>(null) }
    FileManagerBrowseDrawer("搜索图片", "内部存储 · 按名称或相对路径匹配",
        onDismiss = { onDismiss(); submit?.let(onApply) }, footer = { dismiss ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { submit = ""; dismiss() }, modifier = Modifier.weight(1f)) { Text("清除搜索") }
                Button(onClick = { submit = draft; dismiss() }, modifier = Modifier.weight(1f)) { Text("开始搜索") }
            }
        }) { dismiss ->
        OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true, shape = KiyoriUiShapes.field,
            label = { Text("名称或路径包含") }, placeholder = { Text("例如 Camera、截屏、.png") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit = draft; dismiss() }))
        Text("搜索范围是已建立的图片索引，含当前文件夹的所有子文件夹；不区分大小写。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 过滤抽屉：与文件管理器同一份 [FileManagerFilterDraft] 校验规则，只去掉对图片无意义的类型选项。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerImageFilterDrawer(draft: FileManagerFilterDraft, onDismiss: () -> Unit, onApply: (FileManagerFilterDraft) -> Unit) {
    var working by remember { mutableStateOf(draft) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmed by remember { mutableStateOf<FileManagerFilterDraft?>(null) }
    FileManagerBrowseDrawer("过滤图片", "内部存储", onDismiss = { onDismiss(); confirmed?.let(onApply) }, footer = { dismiss ->
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { confirmed = FileManagerFilterDraft(); dismiss() }, modifier = Modifier.weight(1f)) { Text("清除过滤") }
            Button(onClick = {
                try { working.compile(); confirmed = working; dismiss() }
                catch (failure: IllegalArgumentException) { error = failure.message }
            }, modifier = Modifier.weight(1f)) { Text("应用过滤") }
        }
    }) { _ ->
        Text("多个条件同时满足；多种格式任选其一。确认后才更新列表。", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(working.name, { working = working.copy(name = it) }, Modifier.fillMaxWidth(),
            label = { Text("文件名包含") }, singleLine = true, shape = KiyoriUiShapes.field)
        Text("图片格式", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("jpg", "jpeg", "png", "gif", "webp", "heic", "avif", "bmp").forEach { format ->
                val chosen = working.formats.split(',', '，', ';', '；', ' ').filter { it.isNotBlank() }.map { it.trim() }.toSet()
                FilterChip(format in chosen, {
                    working = working.copy(formats = (if (format in chosen) chosen - format else chosen + format).joinToString(", "))
                }, label = { Text(format.uppercase()) })
            }
        }
        OutlinedTextField(working.formats, { working = working.copy(formats = it) }, Modifier.fillMaxWidth(),
            label = { Text("扩展名，逗号分隔") }, placeholder = { Text("留空表示全部图片格式") }, singleLine = true, shape = KiyoriUiShapes.field)
        Text("文件大小", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileManagerSizeUnit.entries.forEach { unit -> FilterChip(working.unit == unit, { working = working.copy(unit = unit) }, label = { Text(unit.name) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(working.minimum, { working = working.copy(minimum = it) }, Modifier.weight(1f), label = { Text("最小值") },
                singleLine = true, shape = KiyoriUiShapes.field, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            OutlinedTextField(working.maximum, { working = working.copy(maximum = it) }, Modifier.weight(1f), label = { Text("最大值") },
                singleLine = true, shape = KiyoriUiShapes.field, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        }
        Text("拍摄或修改时间", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "不限", 1 to "一天", 7 to "七天", 30 to "三十天", -1 to "自定义").forEach { (days, label) ->
                FilterChip(working.days == days, { working = working.copy(days = days) }, label = { Text(label) })
            }
        }
        if (working.days < 0) {
            OutlinedTextField(working.from, { working = working.copy(from = it) }, Modifier.fillMaxWidth(),
                label = { Text("起始日期 yyyy-MM-dd") }, singleLine = true, shape = KiyoriUiShapes.field)
            OutlinedTextField(working.to, { working = working.copy(to = it) }, Modifier.fillMaxWidth(),
                label = { Text("结束日期 yyyy-MM-dd（含当天）") }, singleLine = true, shape = KiyoriUiShapes.field)
        }
        Text("过滤只作用于列表，不改变索引范围；时间不可用的图片不匹配时间条件。", style = MaterialTheme.typography.bodySmall)
    }
}

/** 排序抽屉：与文件管理器相同的“选好再应用”，避免每次点选都重排大列表。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileManagerImageSortDrawer(sort: FileManagerSortMode, descending: Boolean,
    onDismiss: () -> Unit, onApply: (FileManagerSortMode, Boolean) -> Unit,
) {
    var mode by remember { mutableStateOf(sort) }
    var order by remember { mutableStateOf(descending) }
    var apply by remember { mutableStateOf(false) }
    FileManagerBrowseDrawer("排序图片", "内部存储", onDismiss = { onDismiss(); if (apply) onApply(mode, order) },
        footer = { dismiss -> Button({ apply = true; dismiss() }, Modifier.fillMaxWidth(), enabled = !apply) { Text("应用排序") } }) { _ ->
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FileManagerSortMode.entries.forEach { item -> FilterChip(mode == item, { mode = item }, label = { Text(sortLabel(item)) }) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!order, { order = false }, label = { Text(if (mode == FileManagerSortMode.MODIFIED) "最早在前" else "升序") })
            FilterChip(order, { order = true }, label = { Text(if (mode == FileManagerSortMode.MODIFIED) "最新在前" else "降序") })
        }
        Text("文件夹始终按名称升序排列；此处只影响图片本身。", style = MaterialTheme.typography.bodySmall)
    }
}
