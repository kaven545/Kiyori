package com.abrah.nightmare.embedded

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.Family
import com.abrah.nightmare.MainView
import com.abrah.nightmare.ModelSpec
import com.abrah.nightmare.R
import com.abrah.nightmare.ui.*

/** 常用操作与 AI 第二行使用相同的轻量层级；模型列表只消费 owner 的安装快照。 */
@Composable
fun InstalledModelPicker(label: String, rows: List<ModelRow>, busy: Boolean, onSelect: (ModelSpec) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val installed = remember(rows) { rows.filter { it.installed } }
    val menuWidth = (LocalConfiguration.current.screenWidthDp.dp - 32.dp).coerceIn(1.dp, 360.dp)
    Box(Modifier.fillMaxWidth()) {
        TextButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .semantics { contentDescription = "切换模型"; stateDescription = label },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface)) {
            Icon(Icons.Outlined.ViewInAr, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(6.dp))
            Text(label.ifBlank { "选择模型" }, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(menuWidth).heightIn(max = 360.dp),
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 8.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        ) {
            Text("已安装模型 · ${installed.size}", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) Text("任务进行中，完成或停止后可切换", Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (installed.isEmpty()) Text("暂无已安装的模型，请从左抽屉的模型页下载或导入。",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            installed.forEach { row ->
                DropdownMenuItem(
                    text = { Column {
                        Text(row.spec.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(installedModelDetails(row), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } },
                    leadingIcon = { Icon(Icons.Outlined.ViewInAr, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary) },
                    trailingIcon = { if (row.selected) Icon(Icons.Outlined.Check, "当前模型", Modifier.size(20.dp)) },
                    enabled = !busy,
                    modifier = Modifier.semantics { selected = row.selected },
                    onClick = { expanded = false; if (!busy && !row.selected) onSelect(row.spec) },
                )
            }
        }
    }
}

@Composable
fun ImageGenerationViewPicker(selected: MainView, onPick: (MainView) -> Unit, hideChat: Boolean) {
    val views = listOfNotNull(MainView.NODES, MainView.GRAPH, MainView.AGENT.takeUnless { hideChat })
    val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    val colors = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = RoundedCornerShape(28.dp),
        color = colors.surfaceVariant.copy(alpha = .65f)) {
        Row(Modifier.selectableGroup().padding(3.dp).height(IntrinsicSize.Min)) {
            views.forEach { view ->
                val active = view == selected
                Surface(Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(24.dp),
                    color = if (active) colors.surface else androidx.compose.ui.graphics.Color.Transparent) {
                    Box(Modifier.selectable(active, role = Role.Tab) { if (!active) onPick(view) }
                        .heightIn(min = 48.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(when (view) {
                            MainView.NODES -> R.string.nightmare_view_nodes
                            MainView.AGENT -> R.string.nightmare_agent_title
                            else -> R.string.nightmare_view_graph
                        }), style = if (largeText) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = if (active) colors.primary else colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 三行固定筛选区在 LazyColumn 外，字号增大时随文字增长，触控区域不压缩。 */
@Composable
fun ModelBrowserHeader(query: String, onQuery: (String) -> Unit,
    kinds: List<ModelKind>, kind: ModelKind, onKind: (ModelKind) -> Unit,
    families: List<Family>, family: Family?, onFamily: (Family?) -> Unit) {
    val focus = LocalFocusManager.current
    val chrome = ImageGenerationDesign.chrome
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (chrome != null) {
            chrome.SearchField(query, onQuery, Modifier.fillMaxWidth(), "搜索模型")
        } else {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(query, onQuery, singleLine = true,
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp).semantics { contentDescription = "搜索模型" },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                        decorationBox = { field -> Box {
                            if (query.isEmpty()) Text("搜索模型", style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            field()
                        } })
                    if (query.isNotEmpty()) IconButton({ onQuery("") }, Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, "清除搜索", Modifier.size(20.dp))
                    } else Spacer(Modifier.width(8.dp))
                }
            }
        }
        CompactFilterRow(kinds, kind, { kindLabel(it) }, "模型用途", onKind)
        CompactFilterRow(listOf<Family?>(null) + families, family,
            { it?.let(::pageLabel) ?: "全部系列" }, "模型系列", onFamily)
    }
}

@Composable
private fun <T> CompactFilterRow(items: List<T>, selected: T, label: @Composable (T) -> String,
    description: String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
        .semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            val isSelected = item == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(item) },
                label = { Text(label(item), style = MaterialTheme.typography.labelLarge, maxLines = 1) },
                leadingIcon = if (isSelected) {
                    { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else null,
            )
        }
    }
}

@Composable
fun ModelSearchEmpty() {
    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.nightmare_mb_no_match), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.kiyori_model_empty_hint), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
