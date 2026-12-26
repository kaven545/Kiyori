package com.kiyori.feature.camera

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Spellcheck
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion

/** 取景页视觉令牌；数值来自参考截图（1440×3104，density 3.75），横向位置按 384dp 屏宽比例换算。 */
internal object PhotoTokens {
    val Blue = Color(0xFF2653F6)
    val ConfirmInner = Color(0xFF5660F6)
    /** 拍照问 AI 提问页的实心确认圆（参考图取色 RGB 41,85,236）。 */
    val AskConfirm = Color(0xFF2955EC)
    val Capsule = Color(0xCC1E212B)
    val GlassBorder = Color.White.copy(alpha = 0.22f)
    val Divider = Color.White.copy(alpha = 0.24f)
    val Scrim = Color(0xB8141720)
    val TabIdle = Color(0xFF999999)
    val ShutterInner = Color(0xFF353535)
    val ChipIdle = Color.White.copy(alpha = .55f)
    val Grid = Color.White.copy(alpha = .3f)
    val DarkChip = Color(0xFF2B2B2B)
    val DarkButton = Color(0xFF2B2B2B)
    const val CROP_MASK = 0x52000000
    /** 浮球截图框选：参考图框外白色压到 RGB 75，约 71% 黑色遮罩。 */
    const val CROP_MASK_SCREEN = 0xB5000000.toInt()
    const val REFERENCE_WIDTH = 384f
}

internal enum class PhotoSideMode { NONE, COLLAPSED, EXPANDED }
internal enum class PhotoOverlay { GRID, FOCUS, STARS, PORTRAIT, SCAN_LINE }

/** 取景页可点的入口；只有接线表中列出的动作有行为，其余为空点击。 */
internal enum class PhotoAction(val label: String) {
    HISTORY("历史|错题"), STUDY("学习频道"), FLOAT_SEARCH("悬浮窗搜题"), ALBUM("相册导入"),
    RECENT_SCAN("最近扫描"), ALL_TOOLS("全部工具"), PDF_IMPORT("PDF导入"), DOC_IMPORT("文档导入"),
    RECENT_CORRECT("最近批改"), CHAT_HISTORY("对话历史"), FLIP("翻转镜头"), TORCH("手电筒"),
    HD("超清模式"), SETTINGS("更多设置"),
}

internal data class PhotoChip(val label: String, val icon: ImageVector)

internal data class PhotoModeSpec(
    val segments: List<String>,
    val segmentDefault: Int,
    val side: PhotoSideMode,
    val sideActions: List<PhotoAction>,
    val chips: List<PhotoChip>,
    val chipDefault: Int,
    val left: List<PhotoAction>,
    val right: List<PhotoAction>,
    val overlay: PhotoOverlay,
)

private val SINGLE_MULTI_PAGE = listOf("拍单页", "拍多页")
private val SCAN_LEFT = listOf(PhotoAction.RECENT_SCAN, PhotoAction.ALL_TOOLS)
private val PDF_ALBUM = listOf(PhotoAction.PDF_IMPORT, PhotoAction.ALBUM)

internal val PhotoTool.spec: PhotoModeSpec
    get() = when (this) {
        PhotoTool.TRANSLATE -> PhotoModeSpec(SINGLE_MULTI_PAGE, 0, PhotoSideMode.COLLAPSED, emptyList(),
            listOf(PhotoChip("拍照翻译", Icons.Outlined.Translate), PhotoChip("取词翻译", Icons.Outlined.TextFields)), 0,
            SCAN_LEFT, PDF_ALBUM, PhotoOverlay.GRID)
        PhotoTool.CORRECT -> PhotoModeSpec(emptyList(), 0, PhotoSideMode.EXPANDED, listOf(PhotoAction.TORCH, PhotoAction.SETTINGS),
            listOf(PhotoChip("作文批改", Icons.Outlined.Edit), PhotoChip("全科批改", Icons.Outlined.Spellcheck), PhotoChip("口算批改", Icons.Outlined.Calculate)), 1,
            listOf(PhotoAction.RECENT_CORRECT, PhotoAction.STUDY), listOf(PhotoAction.ALBUM), PhotoOverlay.GRID)
        PhotoTool.QUESTION -> PhotoModeSpec(listOf("拍整页", "拍单题", "拍教辅", "录错题"), 1, PhotoSideMode.EXPANDED,
            listOf(PhotoAction.FLOAT_SEARCH, PhotoAction.SETTINGS),
            listOf(PhotoChip("深度解题", Icons.Outlined.Psychology), PhotoChip("极速拍题", Icons.Outlined.Bolt)), 1,
            listOf(PhotoAction.HISTORY, PhotoAction.STUDY), listOf(PhotoAction.FLOAT_SEARCH, PhotoAction.ALBUM), PhotoOverlay.FOCUS)
        PhotoTool.ASK_AI -> PhotoModeSpec(listOf("拍单图", "拍多图"), 0, PhotoSideMode.COLLAPSED, emptyList(), emptyList(), 0,
            listOf(PhotoAction.CHAT_HISTORY), listOf(PhotoAction.ALBUM), PhotoOverlay.STARS)
        PhotoTool.DOCUMENT -> PhotoModeSpec(SINGLE_MULTI_PAGE, 0, PhotoSideMode.COLLAPSED, emptyList(),
            listOf(PhotoChip("扫描书籍", Icons.Outlined.AutoStories), PhotoChip("去手写", Icons.Outlined.Gesture),
                PhotoChip("扫描文件", Icons.Outlined.Description), PhotoChip("扫描证件", Icons.Outlined.Badge), PhotoChip("扫描表格", Icons.Outlined.TableChart)), 2,
            SCAN_LEFT, PDF_ALBUM, PhotoOverlay.GRID)
        PhotoTool.EXAM -> PhotoModeSpec(SINGLE_MULTI_PAGE, 0, PhotoSideMode.EXPANDED, listOf(PhotoAction.HD, PhotoAction.SETTINGS),
            listOf(PhotoChip("去除答案", Icons.Outlined.AutoFixHigh), PhotoChip("作业美化", Icons.Outlined.Favorite),
                PhotoChip("试卷擦除", Icons.Outlined.Edit), PhotoChip("提取题目", Icons.Outlined.TextFields), PhotoChip("错题本", Icons.Outlined.School)), 2,
            SCAN_LEFT, PDF_ALBUM, PhotoOverlay.GRID)
        PhotoTool.OFFICE -> PhotoModeSpec(SINGLE_MULTI_PAGE, 0, PhotoSideMode.COLLAPSED, emptyList(),
            listOf(PhotoChip("转PDF", Icons.Outlined.PictureAsPdf), PhotoChip("转Word", Icons.Outlined.Description), PhotoChip("提取表格", Icons.Outlined.TableChart)), 0,
            SCAN_LEFT, listOf(PhotoAction.DOC_IMPORT, PhotoAction.ALBUM), PhotoOverlay.GRID)
        PhotoTool.TEXT -> PhotoModeSpec(SINGLE_MULTI_PAGE, 0, PhotoSideMode.COLLAPSED, emptyList(),
            listOf(PhotoChip("提取文字", Icons.Outlined.TextFields), PhotoChip("识生僻字", Icons.Outlined.Spellcheck)), 0,
            SCAN_LEFT, PDF_ALBUM, PhotoOverlay.GRID)
        PhotoTool.ID_PHOTO -> PhotoModeSpec(emptyList(), 0, PhotoSideMode.COLLAPSED, emptyList(),
            listOf(PhotoChip("四六级照", Icons.Outlined.School), PhotoChip("签证护照", Icons.Outlined.Flight), PhotoChip("证件照", Icons.Outlined.Badge),
                PhotoChip("结婚照", Icons.Outlined.Favorite), PhotoChip("半身照", Icons.Outlined.Person)), 2,
            SCAN_LEFT, listOf(PhotoAction.FLIP, PhotoAction.ALBUM), PhotoOverlay.PORTRAIT)
        PhotoTool.IMAGE -> PhotoModeSpec(emptyList(), 0, PhotoSideMode.COLLAPSED, emptyList(),
            listOf(PhotoChip("智能消除笔", Icons.Outlined.AutoFixHigh), PhotoChip("抠图", Icons.Outlined.ContentCut)), 0,
            SCAN_LEFT, listOf(PhotoAction.ALBUM), PhotoOverlay.GRID)
        PhotoTool.COUNT -> PhotoModeSpec(emptyList(), 0, PhotoSideMode.NONE, emptyList(),
            listOf(PhotoChip("数签子", Icons.Outlined.Category), PhotoChip("数人", Icons.Outlined.People),
                PhotoChip("扫码", Icons.Outlined.QrCodeScanner), PhotoChip("识物", Icons.Outlined.Face)), 2,
            SCAN_LEFT, listOf(PhotoAction.ALBUM), PhotoOverlay.SCAN_LINE)
    }

/* ---------------- 布局工具 ---------------- */

/** 把子项中心放在父容器内 (x, y)；包装层占满父约束，但不拦截触摸，命中区域仍是子项本身。 */
internal fun Modifier.centerAt(x: Dp, y: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
    val height = if (constraints.hasBoundedHeight) constraints.maxHeight else placeable.height
    layout(width, height) { placeable.place(x.roundToPx() - placeable.width / 2, y.roundToPx() - placeable.height / 2) }
}

/** 无涟漪点击：参考相机的浮层按钮没有 Material 水波纹。 */
@Composable
internal fun Modifier.plainClick(description: String? = null, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val base = clickable(interactionSource = source, indication = null, role = role, onClick = onClick)
    return if (description == null) base else base.semantics { contentDescription = description }
}

/** 把已显示的条目中心滚到视口中心；条目尚未布局时先跳到该条目。 */
internal suspend fun LazyListState.centerItem(index: Int, animate: Boolean) {
    // 读取的是上一帧的布局结果：首次进入或跳转后先等一帧，再按实际条目宽度居中。
    androidx.compose.runtime.withFrameNanos { }
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) { scrollToItem(index); androidx.compose.runtime.withFrameNanos { } }
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val center = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    val delta = (item.offset + item.size / 2 - center).toFloat()
    if (animate) animateScrollBy(delta) else scrollBy(delta)
}

private val LabelShadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 1.5f), 4f)

/* ---------------- 自绘图标 ---------------- */

internal enum class PhotoGlyph { SCAN_FRAME, FLOAT_SEARCH, HEX_SETTINGS, CHAT_HISTORY, STUDY, CLOSE, CHEVRON_DOWN, CHEVRON_UP, CHEVRON_RIGHT, CHECK, UNDO, ROTATE, POWER, ARROW_UP, BACK, CROP, PEN_SPARK, ARROW_RIGHT }

@Composable
internal fun PhotoGlyphIcon(glyph: PhotoGlyph, modifier: Modifier, color: Color = Color.White, strokeWidth: Dp = 1.8.dp) {
    Canvas(modifier) { drawPhotoGlyph(glyph, color, strokeWidth.toPx()) }
}

private fun DrawScope.drawPhotoGlyph(glyph: PhotoGlyph, color: Color, stroke: Float) {
    val w = size.width; val h = size.height
    val line = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
    fun p(x: Float, y: Float) = Offset(x * w, y * h)
    fun seg(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, p(x1, y1), p(x2, y2), stroke, StrokeCap.Round)
    fun corners(inset: Float, arm: Float) {
        val a = inset; val b = 1f - inset
        seg(a, a, a + arm, a); seg(a, a, a, a + arm)
        seg(b, a, b - arm, a); seg(b, a, b, a + arm)
        seg(a, b, a + arm, b); seg(a, b, a, b - arm)
        seg(b, b, b - arm, b); seg(b, b, b, b - arm)
    }
    when (glyph) {
        PhotoGlyph.SCAN_FRAME -> { corners(.06f, .3f); seg(.2f, .5f, .8f, .5f) }
        PhotoGlyph.FLOAT_SEARCH -> {
            corners(.08f, .26f)
            drawCircle(color, .2f * w, p(.47f, .47f), style = line)
            seg(.62f, .62f, .74f, .74f)
        }
        PhotoGlyph.HEX_SETTINGS -> {
            val path = Path()
            for (i in 0 until 6) {
                val angle = Math.toRadians((60.0 * i) - 90.0)
                val x = .5f + .42f * kotlin.math.cos(angle).toFloat(); val y = .5f + .42f * kotlin.math.sin(angle).toFloat()
                if (i == 0) path.moveTo(x * w, y * h) else path.lineTo(x * w, y * h)
            }
            path.close(); drawPath(path, color, style = line)
            drawCircle(color, .13f * w, p(.5f, .5f), style = line)
        }
        PhotoGlyph.CHAT_HISTORY -> {
            val bubble = Path().apply {
                moveTo(.18f * w, .2f * h); lineTo(.82f * w, .2f * h); lineTo(.82f * w, .7f * h)
                lineTo(.45f * w, .7f * h); lineTo(.28f * w, .84f * h); lineTo(.3f * w, .7f * h); lineTo(.18f * w, .7f * h); close()
            }
            drawPath(bubble, color, style = line)
            seg(.32f, .38f, .68f, .38f); seg(.32f, .52f, .56f, .52f)
        }
        PhotoGlyph.STUDY -> {
            seg(.14f, .86f, .42f, .16f); seg(.42f, .16f, .66f, .86f); seg(.26f, .6f, .56f, .6f)
            val star = Path().apply {
                moveTo(.82f * w, .08f * h); lineTo(.86f * w, .2f * h); lineTo(.96f * w, .24f * h)
                lineTo(.86f * w, .28f * h); lineTo(.82f * w, .4f * h); lineTo(.78f * w, .28f * h)
                lineTo(.68f * w, .24f * h); lineTo(.78f * w, .2f * h); close()
            }
            drawPath(star, color)
        }
        PhotoGlyph.CLOSE -> { seg(0f, 0f, 1f, 1f); seg(1f, 0f, 0f, 1f) }
        PhotoGlyph.CHEVRON_DOWN -> { seg(0f, 0f, .5f, 1f); seg(.5f, 1f, 1f, 0f) }
        PhotoGlyph.CHEVRON_UP -> { seg(0f, 1f, .5f, 0f); seg(.5f, 0f, 1f, 1f) }
        PhotoGlyph.CHEVRON_RIGHT -> { seg(.35f, .2f, .65f, .5f); seg(.65f, .5f, .35f, .8f) }
        PhotoGlyph.CHECK -> { seg(0f, .52f, .36f, 1f); seg(.36f, 1f, 1f, 0f) }
        PhotoGlyph.UNDO -> {
            drawArc(color, -90f, 180f, false, Offset(.22f * w, .3f * h), Size(.6f * w, .46f * h), style = line)
            seg(.52f, .3f, .2f, .3f); seg(.2f, .3f, .34f, .16f); seg(.2f, .3f, .34f, .44f)
            seg(.52f, .76f, .3f, .76f)
        }
        PhotoGlyph.ROTATE -> {
            drawRoundRect(color, Offset(.12f * w, .32f * h), Size(.6f * w, .5f * h), CornerRadius(.08f * w), style = line)
            drawCircle(color, .06f * w, p(.3f, .5f))
            seg(.2f, .76f, .42f, .58f); seg(.42f, .58f, .64f, .76f)
            drawArc(color, 200f, 120f, false, Offset(.5f * w, .06f * h), Size(.42f * w, .42f * h), style = line)
            seg(.88f, .12f, .9f, .26f); seg(.9f, .26f, .76f, .26f)
        }
        PhotoGlyph.POWER -> {
            drawArc(color, -60f, 300f, false, Offset(.15f * w, .18f * h), Size(.7f * w, .7f * h), style = line)
            seg(.5f, .08f, .5f, .48f)
        }
        PhotoGlyph.ARROW_UP -> { seg(.5f, .9f, .5f, .1f); seg(.18f, .42f, .5f, .1f); seg(.82f, .42f, .5f, .1f) }
        PhotoGlyph.BACK -> { seg(.62f, .1f, .26f, .5f); seg(.26f, .5f, .62f, .9f) }
        PhotoGlyph.ARROW_RIGHT -> { seg(.1f, .5f, .9f, .5f); seg(.56f, .16f, .9f, .5f); seg(.9f, .5f, .56f, .84f) }
        // 裁剪：两条互相嵌套的直角折线，右上与左下各带一段旋转箭头（参考图右上角的裁剪入口）。
        PhotoGlyph.CROP -> {
            seg(.3f, .08f, .3f, .7f); seg(.3f, .7f, .92f, .7f)
            seg(.08f, .3f, .7f, .3f); seg(.7f, .3f, .7f, .92f)
            drawArc(color, 200f, 70f, false, Offset(.06f * w, .04f * h), Size(.5f * w, .5f * h), style = line)
            drawArc(color, 20f, 70f, false, Offset(.44f * w, .46f * h), Size(.5f * w, .5f * h), style = line)
        }
        // 笔加星：输入框左侧「写问题」图标。
        PhotoGlyph.PEN_SPARK -> {
            val pen = Path().apply {
                moveTo(.16f * w, .84f * h); cubicTo(.2f * w, .5f * h, .44f * w, .2f * h, .8f * w, .1f * h)
                cubicTo(.74f * w, .42f * h, .5f * w, .66f * h, .16f * w, .84f * h)
            }
            drawPath(pen, color, style = line)
            seg(.16f, .84f, .5f, .5f)
            val c = p(.82f, .8f); val r = .14f * w
            val star = Path().apply {
                moveTo(c.x, c.y - r); quadraticTo(c.x, c.y, c.x + r, c.y); quadraticTo(c.x, c.y, c.x, c.y + r)
                quadraticTo(c.x, c.y, c.x - r, c.y); quadraticTo(c.x, c.y, c.x, c.y - r); close()
            }
            drawPath(star, color)
        }
    }
}

@Composable
private fun PhotoActionIcon(action: PhotoAction, modifier: Modifier, torchOn: Boolean = false) {
    val vector: ImageVector? = when (action) {
        PhotoAction.HISTORY -> Icons.Outlined.Folder
        PhotoAction.ALBUM -> Icons.Outlined.Image
        PhotoAction.RECENT_SCAN, PhotoAction.RECENT_CORRECT -> Icons.Outlined.History
        PhotoAction.ALL_TOOLS -> Icons.Outlined.Apps
        PhotoAction.PDF_IMPORT -> Icons.Outlined.PictureAsPdf
        PhotoAction.DOC_IMPORT -> Icons.Outlined.Description
        PhotoAction.FLIP -> Icons.Outlined.Cameraswitch
        PhotoAction.TORCH -> Icons.Outlined.FlashlightOn
        PhotoAction.HD -> Icons.Outlined.Hd
        else -> null
    }
    if (vector != null) Icon(vector, null, modifier, tint = if (action == PhotoAction.TORCH && torchOn) Color(0xFFFFD54F) else Color.White)
    else Box(modifier, contentAlignment = Alignment.Center) {
        val glyph = when (action) {
            PhotoAction.STUDY -> PhotoGlyph.STUDY
            PhotoAction.FLOAT_SEARCH -> PhotoGlyph.FLOAT_SEARCH
            PhotoAction.CHAT_HISTORY -> PhotoGlyph.CHAT_HISTORY
            else -> PhotoGlyph.HEX_SETTINGS
        }
        PhotoGlyphIcon(glyph, Modifier.size(21.dp))
    }
}

/* ---------------- 取景页 ---------------- */

/**
 * 参考相机取景页：标题栏 + 3:4 预览 + 固定 160dp 底部区。
 * 只负责还原界面与选中态；动作通过 [onAction] / [onShutter] 交给工作台，未接入的动作由调用方空处理。
 */
@Composable
internal fun PhotoCameraScreen(
    tool: PhotoTool,
    onToolSelected: (PhotoTool) -> Unit,
    onClose: () -> Unit,
    onAction: (PhotoAction) -> Unit,
    onShutter: () -> Unit,
    capturing: Boolean,
    torchOn: Boolean,
    preview: @Composable BoxScope.() -> Unit,
) {
    val spec = tool.spec
    var segment by rememberSaveable(tool) { mutableIntStateOf(spec.segmentDefault) }
    var chip by rememberSaveable(tool) { mutableIntStateOf(spec.chipDefault) }
    var expanded by rememberSaveable(tool) { mutableStateOf(spec.side == PhotoSideMode.EXPANDED) }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        PhotoTitleBar(tool, onClose)
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false).aspectRatio(3f / 4f).clipToBounds()) {
            val width = maxWidth
            preview()
            PhotoViewfinderOverlay(spec.overlay)
            if (tool == PhotoTool.ID_PHOTO) PhotoIdSpecCapsule(Modifier.centerAt(width / 2, 36.dp))
            else if (spec.segments.isNotEmpty()) PhotoSegmentBar(spec.segments, segment, { segment = it }, width)
            if (spec.side != PhotoSideMode.NONE) PhotoSideColumn(spec.sideActions, expanded, { expanded = !expanded }, onAction, torchOn, width)
            if (spec.chips.isNotEmpty()) PhotoChipRow(spec.chips, chip, { chip = it }, Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
        }
        PhotoBottomArea(tool, spec, onToolSelected, onAction, onShutter, capturing)
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
internal fun PhotoScannerTitle(onClose: () -> Unit) = PhotoTitleBar(PhotoTool.COUNT, onClose)

@Composable
internal fun PhotoScannerModes(onToolSelected: (PhotoTool) -> Unit, onUnavailable: (String) -> Unit) {
    val tool = PhotoTool.COUNT
    val spec = tool.spec
    PhotoChipRow(spec.chips, spec.chipDefault, { index ->
        if (index != spec.chipDefault) onUnavailable(spec.chips[index].label)
    }, Modifier)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        PhotoModeTabs(tool, onToolSelected, Modifier, maxWidth)
    }
}

@Composable
private fun PhotoTitleBar(tool: PhotoTool, onClose: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().statusBarsPadding().height(82.dp)) {
        val scale = maxWidth / PhotoTokens.REFERENCE_WIDTH
        Text("Kiyori相机", Modifier.align(Alignment.CenterStart).padding(start = 20.dp), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (tool == PhotoTool.TRANSLATE) {
            Row(Modifier.centerAt(scale * 206.5f, 41.dp).plainClick("选择翻译语言") {}, verticalAlignment = Alignment.CenterVertically) {
                Text("自", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                PhotoGlyphIcon(PhotoGlyph.CHEVRON_DOWN, Modifier.padding(start = 4.dp).size(7.dp, 4.5.dp), strokeWidth = 1.4.dp)
                Text("⇄", Modifier.padding(horizontal = 12.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("中", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        val closeOnly = tool == PhotoTool.COUNT
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 16.dp)
                .size(if (closeOnly) 48.dp else 96.dp, 48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(if (closeOnly) 36.dp else 76.dp, 34.dp)
                    .background(PhotoTokens.Capsule, KiyoriUiShapes.pill)
                    .border(KiyoriSurfaceTokens.outlineWidth, PhotoTokens.GlassBorder, KiyoriUiShapes.pill),
            )
            if (!closeOnly) {
                Box(Modifier.align(Alignment.CenterStart).size(48.dp).plainClick("扫一扫") {}, contentAlignment = Alignment.Center) {
                    PhotoGlyphIcon(PhotoGlyph.SCAN_FRAME, Modifier.size(16.dp))
                }
                Box(Modifier.align(Alignment.Center).size(KiyoriSurfaceTokens.outlineWidth, 14.dp).background(PhotoTokens.Divider))
            }
            Box(
                Modifier
                    .align(if (closeOnly) Alignment.Center else Alignment.CenterEnd)
                    .size(48.dp)
                    .plainClick("关闭相机", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                PhotoGlyphIcon(PhotoGlyph.CLOSE, Modifier.size(10.dp), strokeWidth = 2.2.dp)
            }
        }
    }
}

@Composable
private fun BoxScope.PhotoSegmentBar(items: List<String>, selected: Int, onSelect: (Int) -> Unit, width: Dp) {
    val four = items.size > 2
    val itemWidth = if (four) 48.dp else 60.dp
    val itemHeight = if (four) 30.dp else 32.dp
    val centerY = if (four) 16.dp + 36.5.dp / 2 else 20.3.dp + 39.5.dp / 2
    Row(
        Modifier
            .centerAt(width / 2, centerY)
            .background(PhotoTokens.Scrim, KiyoriUiShapes.pill)
            .border(KiyoriSurfaceTokens.outlineWidth, PhotoTokens.GlassBorder, KiyoriUiShapes.pill)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(if (four) 0.dp else 2.dp),
    ) {
        items.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier
                    .size(itemWidth, itemHeight)
                    .background(if (active) PhotoTokens.Blue else Color.Transparent, KiyoriUiShapes.pill)
                    .semantics { this.selected = active }
                    .plainClick(label, Role.Tab) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Color.White, fontSize = if (four) 12.sp else 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PhotoIdSpecCapsule(modifier: Modifier) {
    Row(
        modifier
            .size(220.dp, 34.dp)
            .background(PhotoTokens.Scrim, CircleShape)
            .border(KiyoriSurfaceTokens.outlineWidth, PhotoTokens.GlassBorder, CircleShape)
            .plainClick("证件照规格") {}
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("一寸照 25x35mm", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Box(Modifier.padding(horizontal = 9.dp).size(1.dp, 13.dp).background(Color.White.copy(alpha = .4f)))
        Text("全部规格", Modifier.weight(1f), color = Color.White, fontSize = 14.sp, maxLines = 1)
        Box(Modifier.size(20.dp).background(PhotoTokens.Blue, CircleShape), contentAlignment = Alignment.Center) {
            PhotoGlyphIcon(PhotoGlyph.CHEVRON_RIGHT, Modifier.size(12.dp), strokeWidth = 1.6.dp)
        }
    }
}

@Composable
private fun BoxScope.PhotoSideColumn(actions: List<PhotoAction>, expanded: Boolean, onToggle: () -> Unit, onAction: (PhotoAction) -> Unit, torchOn: Boolean, width: Dp) {
    val x = width - 38.dp
    val labelStyle = TextStyle(color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, shadow = LabelShadow)
    Box(
        Modifier
            .centerAt(x, 35.5.dp)
            .size(48.dp)
            .plainClick(if (expanded) "收起工具" else "展开全部工具", onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .background(PhotoTokens.Scrim, CircleShape)
                .border(KiyoriSurfaceTokens.outlineWidth, PhotoTokens.GlassBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            PhotoGlyphIcon(if (expanded) PhotoGlyph.CHEVRON_UP else PhotoGlyph.CHEVRON_DOWN, Modifier.size(9.6.dp, 6.1.dp), strokeWidth = 1.6.dp)
        }
    }
    if (!expanded) {
        Text("展开全部", Modifier.centerAt(x, 60.dp).plainClick("展开全部工具", onClick = onToggle), style = labelStyle)
        return
    }
    actions.forEachIndexed { index, action ->
        val iconY = (76 + 56 * index).dp
        Box(Modifier.centerAt(x, iconY).size(48.dp).plainClick(action.label) { onAction(action) }, contentAlignment = Alignment.Center) {
            PhotoActionIcon(action, Modifier.size(22.dp), torchOn)
        }
        Text(action.label, Modifier.centerAt(x, iconY + 21.dp), style = labelStyle, maxLines = 1)
    }
}

@Composable
private fun PhotoChipRow(chips: List<PhotoChip>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier) {
    val reducedMotion = rememberKiyoriReducedMotion()
    BoxWithConstraints(modifier.fillMaxWidth().height(44.dp)) {
        val state = rememberLazyListState()
        val half = maxWidth / 2
        LaunchedEffect(selected, chips, reducedMotion) { state.centerItem(selected, animate = !reducedMotion) }
        LazyRow(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(horizontal = half), verticalAlignment = Alignment.CenterVertically) {
            itemsIndexed(chips, key = { _, item -> item.label }) { index, item ->
                val active = index == selected
                val color = if (active) Color.White else PhotoTokens.ChipIdle
                Box(Modifier.fillMaxHeight().semantics { this.selected = active }.plainClick(item.label, Role.Tab) { onSelect(index) },
                    contentAlignment = Alignment.Center) {
                    Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(item.icon, null, Modifier.size(14.dp), tint = color)
                        Spacer(Modifier.width(7.dp))
                        Text(item.label, color = color, fontSize = 12.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                            style = TextStyle(shadow = LabelShadow), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoBottomArea(tool: PhotoTool, spec: PhotoModeSpec, onToolSelected: (PhotoTool) -> Unit, onAction: (PhotoAction) -> Unit, onShutter: () -> Unit, capturing: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(160.dp)) {
        val width = maxWidth
        val scale = width / PhotoTokens.REFERENCE_WIDTH
        PhotoModeTabs(tool, onToolSelected, Modifier.centerAt(width / 2, 27.3.dp), width)
        val leftX = if (spec.left.size >= 2) listOf(52f, 112f) else listOf(71.5f)
        val rightX = if (spec.right.size >= 2) listOf(272f, 332f) else listOf(312.5f)
        (spec.left.zip(leftX) + spec.right.zip(rightX)).forEach { (action, x) ->
            val cx = scale * x
            Box(Modifier.centerAt(cx, 107.7.dp).size(48.dp).plainClick(action.label) { onAction(action) }, contentAlignment = Alignment.Center) {
                PhotoActionIcon(action, Modifier.size(24.dp))
            }
            Text(action.label, Modifier.centerAt(cx, 133.9.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        PhotoShutter(Modifier.centerAt(width / 2, 119.dp), enabled = tool != PhotoTool.COUNT, capturing = capturing, label = "拍摄${tool.label}", onClick = onShutter)
    }
}

@Composable
private fun PhotoModeTabs(tool: PhotoTool, onToolSelected: (PhotoTool) -> Unit, modifier: Modifier, width: Dp) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val state = rememberLazyListState()
    val tools = PhotoTool.entries
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(tool, reducedMotion) { state.centerItem(tools.indexOf(tool), animate = !first && !reducedMotion); first = false }
    LazyRow(modifier.width(width).height(40.dp), state = state, contentPadding = PaddingValues(horizontal = width / 2), verticalAlignment = Alignment.CenterVertically) {
        itemsIndexed(tools, key = { _, item -> item.name }) { _, item ->
            val active = item == tool
            val text = buildAnnotatedString {
                if (item == PhotoTool.ASK_AI) {
                    append("拍照问")
                    withStyle(SpanStyle(brush = Brush.linearGradient(listOf(Color(0xFF6E8BFF), PhotoTokens.Blue, Color(0xFFA66BFF))))) { append("AI") }
                    withStyle(SpanStyle(color = Color(0xFF8FA6FF), fontSize = 9.sp)) { append("✦") }
                } else append(item.label)
            }
            Box(Modifier.fillMaxHeight().semantics { selected = active }.plainClick(item.label, Role.Tab) { onToolSelected(item) },
                contentAlignment = Alignment.Center) {
                Text(text, Modifier.padding(horizontal = 14.4.dp), color = if (active) Color.White else PhotoTokens.TabIdle,
                    fontSize = 16.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PhotoShutter(modifier: Modifier, enabled: Boolean, capturing: Boolean, label: String, onClick: () -> Unit) {
    Canvas(modifier.size(64.dp).plainClick(label, onClick = onClick)) {
        val ring = 4.dp.toPx()
        drawCircle(if (enabled) Color.White else Color.White.copy(alpha = .5f), (size.minDimension - ring) / 2, style = Stroke(ring))
        drawCircle(if (capturing) Color(0xFF5A5A5A) else PhotoTokens.ShutterInner, 28.dp.toPx())
    }
}

/* ---------------- 取景叠加层 ---------------- */

@Composable
private fun BoxScope.PhotoViewfinderOverlay(kind: PhotoOverlay) {
    val reducedMotion = rememberKiyoriReducedMotion()
    when (kind) {
        PhotoOverlay.GRID -> Canvas(Modifier.matchParentSize()) {
            val px = 1f
            for (i in 1..2) {
                drawLine(PhotoTokens.Grid, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), px)
                drawLine(PhotoTokens.Grid, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), px)
            }
        }
        PhotoOverlay.FOCUS -> Box(Modifier.padding(start = 18.9.dp, end = 18.9.dp, top = 206.4.dp).fillMaxWidth().height(168.dp)
            .border(2.dp, Color.White.copy(alpha = .8f), RoundedCornerShape(14.dp))) {
            Canvas(Modifier.align(Alignment.Center).size(18.7.dp)) {
                val s = 1.6.dp.toPx()
                drawLine(Color.White, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), s)
                drawLine(Color.White, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), s)
            }
            Text("拍题秒解 又快又准", Modifier.align(Alignment.BottomCenter).padding(bottom = 18.dp), color = Color.White,
                fontSize = 16.sp, fontWeight = FontWeight.Bold, style = TextStyle(shadow = LabelShadow))
        }
        PhotoOverlay.STARS -> {
            val twinkle = if (reducedMotion) {
                0.75f
            } else {
                val transition = rememberInfiniteTransition(label = "photo-stars")
                transition.animateFloat(.35f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Reverse), label = "twinkle").value
            }
            Canvas(Modifier.matchParentSize()) {
                listOf(Triple(.22f, .3f, 7f), Triple(.7f, .22f, 5f), Triple(.82f, .55f, 8f), Triple(.3f, .66f, 5f), Triple(.55f, .42f, 4f)).forEachIndexed { index, (fx, fy, r) ->
                    val alpha = if (index % 2 == 0) twinkle else 1.35f - twinkle
                    val c = Offset(fx * size.width, fy * size.height); val radius = r.dp.toPx()
                    val diamond = Path().apply {
                        moveTo(c.x, c.y - radius); quadraticTo(c.x, c.y, c.x + radius * .55f, c.y); quadraticTo(c.x, c.y, c.x, c.y + radius)
                        quadraticTo(c.x, c.y, c.x - radius * .55f, c.y); quadraticTo(c.x, c.y, c.x, c.y - radius); close()
                    }
                    drawPath(diamond, Color.White.copy(alpha = alpha.coerceIn(0f, 1f) * .85f))
                }
            }
        }
        PhotoOverlay.PORTRAIT -> Canvas(Modifier.matchParentSize()) {
            val unit = size.width / PhotoTokens.REFERENCE_WIDTH
            val cx = size.width / 2
            val stroke = Stroke(1.5.dp.toPx())
            drawOval(Color.White, Offset(cx - 72 * unit, 81.dp.toPx()), Size(144 * unit, 274.dp.toPx() - 81.dp.toPx()), style = stroke)
            val neck = 250.dp.toPx(); val shoulder = 389.dp.toPx()
            val left = Path().apply { moveTo(cx - 40 * unit, neck); cubicTo(cx - 40 * unit, 310.dp.toPx(), 40 * unit, 315.dp.toPx(), 15 * unit, shoulder) }
            val right = Path().apply { moveTo(cx + 40 * unit, neck); cubicTo(cx + 40 * unit, 310.dp.toPx(), 344 * unit, 315.dp.toPx(), 370 * unit, shoulder) }
            drawPath(left, Color.White, style = stroke); drawPath(right, Color.White, style = stroke)
            val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            val headCenterY = (81.dp.toPx() + 274.dp.toPx()) / 2
            drawLine(Color.White.copy(alpha = .7f), Offset(cx, 81.dp.toPx() - 16.dp.toPx()), Offset(cx, shoulder), 1.dp.toPx(), pathEffect = dash)
            drawLine(Color.White.copy(alpha = .7f), Offset(cx - 96 * unit, headCenterY), Offset(cx + 96 * unit, headCenterY), 1.dp.toPx(), pathEffect = dash)
        }
        PhotoOverlay.SCAN_LINE -> {
            val progress = if (reducedMotion) {
                0.5f
            } else {
                val transition = rememberInfiniteTransition(label = "photo-scan")
                transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart), label = "scan").value
            }
            Canvas(Modifier.matchParentSize()) {
                val y = progress * size.height
                val glow = 40.dp.toPx()
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x333EE6E0)), startY = y - glow, endY = y), Offset(0f, y - glow), Size(size.width, glow))
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF3EE6E0), PhotoTokens.Blue, Color.Transparent)), Offset(0f, y), Size(size.width, 2.dp.toPx()))
            }
        }
    }
}

/** 相机权限被拒时的预览区提示。 */
@Composable
internal fun BoxScope.PhotoPermissionPrompt(onOpenSettings: () -> Unit) {
    Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("需要相机权限才能拍照\n也可以通过「相册导入」选择图片", color = Color.White, fontSize = 14.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Box(Modifier.border(1.dp, Color.White, RoundedCornerShape(18.dp)).plainClick("去开启相机权限", onClick = onOpenSettings)
            .padding(horizontal = 22.dp, vertical = 8.dp)) {
            Text("去开启", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/* ---------------- 框选页、结果页共用控件 ---------------- */

/** 框选确认按钮：白环 2.7dp + 2dp 黑隙 + 蓝色内圆 + 白色对勾。 */
@Composable
internal fun PhotoConfirmButton(modifier: Modifier, outer: Dp, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Canvas(modifier.size(outer).plainClick(if (busy) "正在裁剪" else "确认选区") { if (enabled && !busy) onClick() }) {
        val ring = 2.7.dp.toPx(); val gap = 2.dp.toPx()
        val radius = size.minDimension / 2
        drawCircle(Color.White, radius - ring / 2, style = Stroke(ring))
        drawCircle(if (enabled && !busy) PhotoTokens.ConfirmInner else PhotoTokens.ConfirmInner.copy(alpha = .5f), radius - ring - gap)
        val w = 21.dp.toPx(); val h = 14.4.dp.toPx()
        val origin = Offset(center.x - w / 2, center.y - h / 2)
        val path = Path().apply { moveTo(origin.x, origin.y + h * .52f); lineTo(origin.x + w * .36f, origin.y + h); lineTo(origin.x + w, origin.y) }
        drawPath(path, Color.White, style = Stroke(3.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** 深色或蓝色胶囊按钮（结果页底部）。 */
@Composable
internal fun PhotoPillButton(text: String, primary: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.height(46.dp).background(if (primary) PhotoTokens.Blue.copy(alpha = if (enabled) 1f else .5f) else PhotoTokens.DarkButton, RoundedCornerShape(23.dp))
        .plainClick(text) { if (enabled) onClick() }, contentAlignment = Alignment.Center) {
        Text(text, color = Color.White.copy(alpha = if (enabled) 1f else .5f), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** 顶部深灰错误条。 */
@Composable
internal fun PhotoErrorBar(message: String, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().background(Color(0xF0333333), KiyoriUiShapes.control).padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = Color.White, fontSize = 13.sp)
        Box(Modifier.size(48.dp).plainClick("关闭提示", onClick = onDismiss), contentAlignment = Alignment.Center) {
            PhotoGlyphIcon(PhotoGlyph.CLOSE, Modifier.size(10.dp), strokeWidth = 1.8.dp)
        }
    }
}
