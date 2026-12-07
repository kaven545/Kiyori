package com.kiyori.feature.documents

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriScrollHandle

/** 非破坏性办公画布护眼与背景滤镜；只作用于呈现叠加层，不修改原文档色彩。 */
internal enum class DocumentCanvasTint(val label: String, val swatchArgb: Long, val overlayArgb: Long) {
    NONE("原色", 0xFFFFFFFFL, 0x00000000L),
    WARM("暖黄护眼", 0xFFF4E6C3L, 0x22F2DFB4L),
    GREEN("豆沙护眼绿", 0xFFCDE2CEL, 0x229CC8A0L),
    BLUE("柔和淡蓝", 0xFFD9E7F4L, 0x1E9AC0E8L),
    NIGHT("夜读柔灰", 0xFF3A4458L, 0x4D1A1F2CL),
}

/** 只投影画布事实和命令，不持有另一个页码或视口。失效/离开画布时撤销投影。 */
internal data class DocumentCellJumpResult(val success: Boolean, val message: String? = null)
internal class DocumentCanvasNavigation {
    var snapshot by mutableStateOf(DocumentCanvasNavigationSnapshot())
}
internal data class DocumentCanvasNavigationSnapshot(
    val facts: DocumentNavigationFacts = DocumentNavigationFacts(),
    val partNames: List<String> = emptyList(),
    val invoke: (DocumentNavigationAction) -> Unit = {},
    val seek: (Float) -> Unit = {},
    val jumpToPage: (Int) -> Unit = {},
    val setZoomRatio: (Double) -> Unit = {},
    val zoomPercent: Int = 100,
    val selectPart: (Int) -> Unit = {},
    val usedRange: String? = null,
    val locate: (String) -> DocumentCellJumpResult = { DocumentCellJumpResult(false, "页面尚未就绪，请等待加载完成") },
    val canSelectText: Boolean = false,
    val selectionEdge: DocumentOfficeSelectionEdge? = null,
    val selectTextMode: (DocumentOfficeSelectionEdge?) -> Unit = {},
    val showHeaders: Boolean = true,
    val toggleHeaders: () -> Unit = {},
    val eyeCareFilter: Boolean = false,
    val toggleEyeCareFilter: () -> Unit = {},
    val canvasTint: DocumentCanvasTint = DocumentCanvasTint.NONE,
    val setCanvasTint: (DocumentCanvasTint) -> Unit = {},
    val preRenderedPages: Int = 0,
    val totalPages: Int = 0,
)

@Composable
internal fun DocumentViewerNavigationRow(kind: DocumentKind, navigation: DocumentCanvasNavigation, onBlocked: (String) -> Unit) {
    var jumping by remember { mutableStateOf(false) }
    val snapshot = navigation.snapshot
    val items = documentViewerNavigationItems(snapshot.facts).associateBy { it.action }
    Column(Modifier.fillMaxWidth()) {
        if (documentViewerHasCellNavigation(kind)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val jump = items.getValue(DocumentNavigationAction.GO_TO_CELL)
                AssistChip(
                    onClick = { jump.blockedReason?.let(onBlocked) ?: run { jumping = true } },
                    label = { Text("定位单元格", maxLines = 1) },
                    leadingIcon = { Icon(Icons.Outlined.MyLocation, null, Modifier.size(16.dp)) },
                    enabled = jump.enabled,
                )
                Text(
                    snapshot.usedRange ?: "读取数据区…",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val headers = items.getValue(DocumentNavigationAction.HEADERS)
                FilterChip(
                    selected = snapshot.showHeaders && headers.enabled,
                    onClick = { headers.blockedReason?.let(onBlocked) ?: snapshot.toggleHeaders() },
                    label = { Text("行列标题", maxLines = 1) },
                    leadingIcon = if (snapshot.showHeaders && headers.enabled) {
                        { Icon(Icons.Outlined.GridOn, null, Modifier.size(16.dp)) }
                    } else null,
                )
                val fit = items.getValue(DocumentNavigationAction.FIT)
                IconButton(
                    onClick = { fit.blockedReason?.let(onBlocked) ?: snapshot.invoke(DocumentNavigationAction.FIT) },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Outlined.FitScreen, "适应视口", Modifier.size(20.dp))
                }
            }
        }
    }
    if (jumping) DocumentViewerCellDialog(snapshot, onDismiss = { jumping = false }, onNotice = onBlocked)
}

@Composable
internal fun DocumentViewerCellDialog(snapshot: DocumentCanvasNavigationSnapshot, onDismiss: () -> Unit, onNotice: (String) -> Unit) {
    var address by remember(snapshot.facts.index) { mutableStateOf("") }
    var error by remember(snapshot.facts.index) { mutableStateOf<String?>(null) }
    val item = documentViewerNavigationItems(snapshot.facts).single { it.action == DocumentNavigationAction.GO_TO_CELL }
    KiyoriAlertDialog(onDismissRequest = onDismiss, title = { Text("跳转到单元格") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            snapshot.usedRange?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            KiyoriOutlinedTextField(address, { address = it; error = null }, singleLine = true, label = { Text("例如 A1 或 C24") },
                isError = error != null, supportingText = { Text(error ?: item.blockedReason ?: "支持已用范围及向外一个视口内的任意单元格") })
        }
    }, confirmButton = { TextButton(enabled = item.enabled, onClick = {
        val result = snapshot.locate(address)
        if (result.success) { result.message?.let(onNotice); onDismiss() } else error = result.message
    }) { Text("定位") } }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

/** WPS 风格工作表标签栏：高亮下划线 + 简洁紧凑高度。 */
@Composable
internal fun DocumentViewerPartTabs(snapshot: DocumentCanvasNavigationSnapshot, onBlocked: (String) -> Unit) {
    val item = documentViewerNavigationItems(snapshot.facts).single { it.action == DocumentNavigationAction.PART }
    if (snapshot.partNames.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        LazyRow(
            Modifier.fillMaxWidth().height(38.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(snapshot.partNames) { index, name ->
                val selected = index == snapshot.facts.index
                Column(
                    Modifier
                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                        .clickable { item.blockedReason?.let(onBlocked) ?: snapshot.selectPart(index) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            selected -> MaterialTheme.colorScheme.primary
                            item.enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = .38f)
                        },
                    )
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(2.5.dp)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
}

@Composable
internal fun DocumentViewerZipper(fraction: Float, item: DocumentNavigationItem, onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier) {
    if (!item.enabled) return
    KiyoriScrollHandle({ fraction }, onSeek, "文档右侧快速定位", modifier.width(32.dp).fillMaxHeight())
}
