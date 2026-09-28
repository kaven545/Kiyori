package com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.components

import com.kiyori.design.theme.KiyoriSearchGeometry

import com.ai.assistance.operit.ui.components.KiyoriSearchField

import com.ai.assistance.operit.ui.components.kiyoriIconColor

import com.kiyori.capability.files.FileManagerCategory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.ui.components.KiyoriActionRole
import com.ai.assistance.operit.ui.components.KiyoriToolbarAction
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuIconBadge
import com.ai.assistance.operit.ui.features.websession.browser.WebSessionBrowserMenuTone
import com.ai.assistance.operit.ui.features.websession.browser.chrome.*
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.design.theme.kiyoriFolderColors

/** 图片分类页的浏览顶栏：与文件管理器右上角相同的四个语义色动作，选择从长按进入。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileManagerCategoryBrowseTopBar(category: FileManagerCategory, grid: Boolean, hasQuery: Boolean, hasFilter: Boolean,
    onBack: () -> Unit, onSearch: () -> Unit, onFilter: () -> Unit, onSort: () -> Unit, onToggleView: () -> Unit, label: String = category.label,
) {
    TopAppBar(
        windowInsets = WindowInsets.statusBars,
        expandedHeight = TopAppBarDefaults.TopAppBarExpandedHeight,
        title = { Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回上一级", Modifier.size(KiyoriSearchGeometry.icon.dp)) } },
        actions = {
            KiyoriToolbarAction(Icons.Outlined.Search, "搜索${label}", KiyoriActionRole.NAVIGATE, badge = hasQuery, onClick = onSearch)
            KiyoriToolbarAction(Icons.Outlined.Tune, "筛选${label}", KiyoriActionRole.ORGANIZE, selected = hasFilter, badge = hasFilter, onClick = onFilter)
            KiyoriToolbarAction(Icons.AutoMirrored.Outlined.Sort, "排序${label}", KiyoriActionRole.ARRANGE, onClick = onSort)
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
@OptIn(ExperimentalMaterial3Api::class)
internal fun FileManagerCategorySelectionTopBar(count: Int, onSelectAll: () -> Unit, onCancel: () -> Unit,
    canSelectAll: Boolean = true, containerColor: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = contentColorFor(containerColor)) {
    val accent = kiyoriFolderColors().icon
    Surface(color = containerColor, contentColor = contentColor) {
        // 与普通 TopAppBar 使用同一个高度和系统 inset，切换选择态时下方内容不移动。
        Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
            .height(TopAppBarDefaults.TopAppBarExpandedHeight).padding(horizontal = 4.dp)) {
            TextButton(onClick = onSelectAll, enabled = canSelectAll, modifier = Modifier.align(Alignment.CenterStart)) {
                Text("全选", color = accent.copy(alpha = if (canSelectAll) 1f else 0.38f), fontSize = 16.sp)
            }
            Text("已选择 $count 项", Modifier.align(Alignment.Center).padding(horizontal = 80.dp), style = MaterialTheme.typography.titleMedium,
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.CenterEnd)) { Text("取消", color = accent, fontSize = 16.sp) }
        }
    }
}

/** 两个范围切换：黑色当前项、灰色其他项、蓝色指示线，且不使用点击涟漪或底色。 */
@Composable
internal fun FileManagerCategoryScopeTabs(category: FileManagerCategory, folders: Boolean, label: String = category.label, onSelect: (Boolean) -> Unit) {
    val indicator = KiyoriSemanticTone.BLUE.resolveColors().icon
    Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        listOf(false to "全部${label}", true to "文件夹").forEach { (value, title) ->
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
internal fun FileManagerCategoryPathBar(directory: String, countLabel: String, rootLabel: String = "内部存储", onNavigate: (String) -> Unit) {
    val scroll = rememberScrollState()
    val segments = directory.split('/').filter { it.isNotEmpty() }
    // 末级在最右侧：等新路径完成测量、maxValue 更新后再贴到末尾，否则会停在上一级的宽度上。
    LaunchedEffect(directory) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    Row(Modifier.fillMaxWidth().heightIn(min = 34.dp).padding(start = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
            FileManagerCategoryCrumb(rootLabel, segments.isEmpty()) { onNavigate("") }
            segments.forEachIndexed { index, segment ->
                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                FileManagerCategoryCrumb(segment, index == segments.lastIndex) {
                    onNavigate(segments.take(index + 1).joinToString("/"))
                }
            }
        }
        Text(countLabel, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelSmall,
            maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FileManagerCategoryCrumb(label: String, current: Boolean, onClick: () -> Unit) {
    Text(label, Modifier.clip(KiyoriUiShapes.control)
        .then(if (current) Modifier else Modifier.clickable(role = Role.Button, onClickLabel = "跳转到 $label", onClick = onClick))
        .padding(horizontal = 6.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium, maxLines = 1,
        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
        color = if (current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
}

internal data class FileManagerCategoryBarAction(val label: String, val icon: ImageVector,
    val tone: WebSessionBrowserMenuTone, val enabled: Boolean, val onClick: () -> Unit)

/** 保持文件管理器五等分横向位置，增高以容纳图标下的文字，彩色图标使用菜单徽标。 */
@Composable
internal fun FileManagerCategorySelectionBar(actions: List<FileManagerCategoryBarAction>) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(
            start = WEB_SESSION_BROWSER_BOTTOM_HORIZONTAL_PADDING_DP.dp,
            top = WEB_SESSION_BROWSER_BOTTOM_TOP_PADDING_DP.dp,
            end = WEB_SESSION_BROWSER_BOTTOM_HORIZONTAL_PADDING_DP.dp,
            bottom = WEB_SESSION_BROWSER_BOTTOM_BOTTOM_PADDING_DP.dp,
        ), verticalAlignment = Alignment.CenterVertically) {
            actions.forEach { action ->
                Column(Modifier.weight(1f).heightIn(min = 62.dp).clip(KiyoriUiShapes.control)
                    .clickable(enabled = action.enabled, role = Role.Button, onClickLabel = action.label, onClick = action.onClick)
                    .alpha(if (action.enabled) 1f else 0.38f).padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    WebSessionBrowserMenuIconBadge(imageVector = action.icon, tone = action.tone, contentDescription = null,
                        containerSize = WEB_SESSION_BROWSER_MENU_ICON_CONTAINER_SIZE_DP.dp,
                        iconSize = WEB_SESSION_BROWSER_MENU_ICON_SIZE_DP.dp)
                    Spacer(Modifier.height(3.dp))
                    Text(action.label, color = MaterialTheme.colorScheme.onBackground,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

/** 图片搜索只编辑局部草稿，关闭动画结束后一次应用。 */
@Composable
internal fun FileManagerCategorySearchDrawer(category: FileManagerCategory, query: String, location: String, onDismiss: () -> Unit, label: String = category.label, onApply: (String) -> Unit) {
    var draft by remember { mutableStateOf(query) }
    var submit by remember { mutableStateOf<String?>(null) }
    FileManagerBrowseDrawer("搜索${label}", location, onDismiss = { onDismiss(); submit?.let(onApply) }, footer = { dismiss ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { draft = "" }, modifier = Modifier.weight(1f)) { Text("清空输入") }
            Button(onClick = { submit = draft.trim(); dismiss() }, modifier = Modifier.weight(1f), enabled = submit == null) {
                Text(if (draft.isBlank() && query.isNotEmpty()) "清除搜索" else "应用搜索")
            }
        }
    }) { dismiss ->
        FileManagerFormSection("名称或路径", "匹配当前范围及子文件夹中的${label}，不区分大小写。")
        KiyoriSearchField(draft, { draft = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("名称或路径包含") }, placeholder = { Text(if (label == "文件") "例如文件名或 Download" else "例如名称或 .${category.formats.first()}") },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = kiyoriIconColor(Icons.Outlined.Search)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (submit == null) { submit = draft.trim(); dismiss() } }))
        Text("使用已建立的${label}索引，并保留当前筛选条件。留空后应用可清除搜索；返回不保存修改。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun FileManagerCategoryFilterDrawer(category: FileManagerCategory, draft: FileManagerFilterDraft, location: String,
    onDismiss: () -> Unit, mixed: Boolean = false, onApply: (FileManagerFilterDraft) -> Unit,
) = FileManagerFilterFormDrawer(if (mixed) "筛选文件" else "筛选${category.label}", location, draft, true, onDismiss, onApply,
    if (mixed) listOf("jpg", "png", "mp4", "mp3", "pdf", "txt", "zip", "apk") else category.formats,
    allowNoExtension = mixed, scopeDescription = if (mixed)
        "筛选关联目录及子文件夹中的所有类型文件；文件夹视图只显示含匹配文件的目录。重置后恢复空文件夹。"
        else "只筛选当前分类已索引的文件，不重新扫描或修改文件。")

@Composable
internal fun FileManagerCategorySortDrawer(category: FileManagerCategory, sort: FileManagerSortMode, descending: Boolean,
    onDismiss: () -> Unit, label: String = category.label, onApply: (FileManagerSortMode, Boolean) -> Unit,
) {
    var mode by remember { mutableStateOf(sort) }
    var order by remember { mutableStateOf(descending) }
    var submitted by remember { mutableStateOf<Pair<FileManagerSortMode, Boolean>?>(null) }
    FileManagerBrowseDrawer("排序${label}", "应用于全部${label}和文件夹视图中的${label}", onDismiss = { onDismiss(); submitted?.let { onApply(it.first, it.second) } },
        footer = { dismiss -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { dismiss() }, modifier = Modifier.weight(1f)) { Text("取消") }
            Button({ submitted = mode to order; dismiss() }, Modifier.weight(1f), enabled = submitted == null) { Text("应用排序") }
        } }) { _ ->
        FileManagerSortOptions(mode, order, { mode = it }, { order = it })
        FileManagerFormSection("保存范围", "记住${label}分类的排序偏好，不修改双栏文件管理器的排序。")
        Text("文件夹仍按名称升序排列。返回或取消不改变排序。", style = MaterialTheme.typography.bodySmall)
    }
}
