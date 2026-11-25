package com.kiyori.data.imageprocessing

import android.graphics.Color
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val CURRENT_IMAGE_EDITOR_SCHEMA_VERSION = 1

internal val imageEditorJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "layerType"
}

/** 工具分组：全断点一致的 6 组任务层级，避免 15 项等权平铺。 */
internal enum class EditorToolGroup(val title: String) {
    BASIC("基础"),
    COLOR("色彩"),
    ANNOTATE("标注"),
    PRIVACY("隐私"),
    COMPOSE("组合"),
    ENHANCE("增强"),
}

/** 统一图片编辑器主工具分类（供底部工具栏、宽屏 Rail 与旧路由初始定位复用）。 */
internal enum class EditorToolCategory(val title: String, val group: EditorToolGroup) {
    CROP("裁剪", EditorToolGroup.BASIC),
    RESIZE("尺寸", EditorToolGroup.BASIC),
    ADJUST("调节", EditorToolGroup.COLOR),
    CURVE("曲线", EditorToolGroup.COLOR),
    FILTER("滤镜", EditorToolGroup.COLOR),
    DRAW("画笔", EditorToolGroup.ANNOTATE),
    SHAPE("形状", EditorToolGroup.ANNOTATE),
    TEXT("文字", EditorToolGroup.ANNOTATE),
    LAYERS("图层", EditorToolGroup.ANNOTATE),
    MOSAIC("马赛克", EditorToolGroup.PRIVACY),
    BLUR("虚化", EditorToolGroup.PRIVACY),
    COLLAGE("拼图", EditorToolGroup.COMPOSE),
    WATERMARK("水印", EditorToolGroup.COMPOSE),
    UPSCALE("超分", EditorToolGroup.ENHANCE),
    BATCH("批量", EditorToolGroup.ENHANCE);

    companion object {
        fun toolsInGroup(group: EditorToolGroup): List<EditorToolCategory> =
            entries.filter { it.group == group }
    }
}

/** 画板扩展锚点（保持原图像素不拉伸，仅按锚点扩展或裁切四周画板空间）。 */
internal enum class ArtboardAnchor(val title: String, val alignX: Float, val alignY: Float) {
    TOP_LEFT("左上", 0f, 0f),
    TOP_CENTER("上中", 0.5f, 0f),
    TOP_RIGHT("右上", 1f, 0f),
    MIDDLE_LEFT("左中", 0f, 0.5f),
    CENTER("居中", 0.5f, 0.5f),
    MIDDLE_RIGHT("右中", 1f, 0.5f),
    BOTTOM_LEFT("左下", 0f, 1f),
    BOTTOM_CENTER("下中", 0.5f, 1f),
    BOTTOM_RIGHT("右下", 1f, 1f),
}

@Serializable
internal data class PointNorm(
    val x: Float,
    val y: Float,
)

@Serializable
internal data class CropSpec(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
    val aspectPreset: String = "FREE",
    val customAspectWidth: Float = 0f,
    val customAspectHeight: Float = 0f,
) {
    fun isFullFrame(): Boolean =
        left <= 0.0005f && top <= 0.0005f && right >= 0.9995f && bottom >= 0.9995f
}

@Serializable
internal data class PerspectiveQuad(
    val topLeft: PointNorm = PointNorm(0f, 0f),
    val topRight: PointNorm = PointNorm(1f, 0f),
    val bottomRight: PointNorm = PointNorm(1f, 1f),
    val bottomLeft: PointNorm = PointNorm(0f, 1f),
) {
    fun isIdentity(): Boolean =
        kotlin.math.abs(topLeft.x) < 1e-4f && kotlin.math.abs(topLeft.y) < 1e-4f &&
            kotlin.math.abs(topRight.x - 1f) < 1e-4f && kotlin.math.abs(topRight.y) < 1e-4f &&
            kotlin.math.abs(bottomRight.x - 1f) < 1e-4f && kotlin.math.abs(bottomRight.y - 1f) < 1e-4f &&
            kotlin.math.abs(bottomLeft.x) < 1e-4f && kotlin.math.abs(bottomLeft.y - 1f) < 1e-4f
}

@Serializable
internal data class EditorCanvas(
    val width: Int = 1080,
    val height: Int = 1080,
    val backgroundColorArgb: Int = Color.TRANSPARENT,
    val rotationQuarterTurns: Int = 0,
    val straightenDegrees: Float = 0f,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val expandOnRotate: Boolean = false,
    val crop: CropSpec = CropSpec(),
    val perspective: PerspectiveQuad = PerspectiveQuad(),
) {
    val totalRotationDegrees: Float
        get() = ((rotationQuarterTurns % 4 + 4) % 4) * 90f + straightenDegrees
}

@Serializable
internal data class EditorAsset(
    val assetId: String,
    val relativePath: String,
    val displayName: String,
    val width: Int,
    val height: Int,
    val sourceFormat: String,
    val bytes: Long,
    val sha256: String,
    val hasAlpha: Boolean = false,
    val isAnimatedSource: Boolean = false,
    val colorSpaceName: String = "sRGB",
    val isDerivedFromAi: Boolean = false,
    val sourceAssetId: String? = null,
) {
    val size: ImageSize get() = ImageSize(width, height)
}

/** 15 项互相独立的真实图像调节参数；全部默认值 0f 表示严格中性无损。 */
@Serializable
internal data class ImageAdjustments(
    val exposure: Float = 0f,      // -2.0 .. +2.0 EV stops (2^ev)
    val brightness: Float = 0f,    // -1.0 .. +1.0 midtone lift
    val contrast: Float = 0f,      // -1.0 .. +1.0 S-curve / pivot contrast
    val highlights: Float = 0f,    // -1.0 .. +1.0 luminance-weighted highlights
    val shadows: Float = 0f,       // -1.0 .. +1.0 luminance-weighted shadows
    val whites: Float = 0f,        // -1.0 .. +1.0 upper tonal shoulder
    val blacks: Float = 0f,        // -1.0 .. +1.0 lower tonal toe
    val saturation: Float = 0f,    // -1.0 .. +1.0 linear chroma
    val vibrance: Float = 0f,      // -1.0 .. +1.0 selective chroma protecting high-sat
    val temperature: Float = 0f,   // -1.0 .. +1.0 warm/cool R-B shift
    val tint: Float = 0f,          // -1.0 .. +1.0 green/magenta shift
    val clarity: Float = 0f,       // -1.0 .. +1.0 local midtone contrast
    val sharpen: Float = 0f,       // 0.0 .. +1.0 unsharp mask
    val denoise: Float = 0f,       // 0.0 .. +1.0 edge-preserving bilateral smooth
    val vignette: Float = 0f,      // -1.0 .. +1.0 radial corner darken/lighten
) {
    fun isNeutral(): Boolean =
        exposure == 0f && brightness == 0f && contrast == 0f &&
            highlights == 0f && shadows == 0f && whites == 0f && blacks == 0f &&
            saturation == 0f && vibrance == 0f && temperature == 0f && tint == 0f &&
            clarity == 0f && sharpen == 0f && denoise == 0f && vignette == 0f

    fun hasPointOperations(): Boolean =
        exposure != 0f || brightness != 0f || contrast != 0f ||
            highlights != 0f || shadows != 0f || whites != 0f || blacks != 0f ||
            saturation != 0f || vibrance != 0f || temperature != 0f || tint != 0f
}

@Serializable
internal data class CurvePoint(
    val x: Float,
    val y: Float,
)

@Serializable
internal data class ToneCurveSpec(
    val master: List<CurvePoint> = defaultCurvePoints(),
    val red: List<CurvePoint> = defaultCurvePoints(),
    val green: List<CurvePoint> = defaultCurvePoints(),
    val blue: List<CurvePoint> = defaultCurvePoints(),
) {
    fun isNeutral(): Boolean =
        isChannelNeutral(master) && isChannelNeutral(red) && isChannelNeutral(green) && isChannelNeutral(blue)

    companion object {
        fun defaultCurvePoints(): List<CurvePoint> = listOf(CurvePoint(0f, 0f), CurvePoint(1f, 1f))
        fun isChannelNeutral(points: List<CurvePoint>): Boolean {
            if (points.size < 2) return true
            return points.all { kotlin.math.abs(it.x - it.y) < 1e-4f }
        }
    }
}

@Serializable
internal data class HslBand(
    val hueShiftDegrees: Float = 0f, // -30 .. +30
    val saturationDelta: Float = 0f, // -1 .. +1
    val luminanceDelta: Float = 0f,  // -1 .. +1
) {
    fun isNeutral(): Boolean = hueShiftDegrees == 0f && saturationDelta == 0f && luminanceDelta == 0f
}

@Serializable
internal data class HslAdjustmentSpec(
    val red: HslBand = HslBand(),
    val orange: HslBand = HslBand(),
    val yellow: HslBand = HslBand(),
    val green: HslBand = HslBand(),
    val blue: HslBand = HslBand(),
    val purple: HslBand = HslBand(),
) {
    fun isNeutral(): Boolean =
        red.isNeutral() && orange.isNeutral() && yellow.isNeutral() &&
            green.isNeutral() && blue.isNeutral() && purple.isNeutral()
}

internal enum class BuiltInFilterPreset(val id: String, val title: String) {
    ORIGINAL("original", "原图"),
    NATURAL("natural", "自然"),
    VIVID("vivid", "鲜明"),
    SOFT("soft", "柔和"),
    WARM("warm", "暖调"),
    COOL("cool", "冷调"),
    VINTAGE("vintage", "复古"),
    FILM("film", "胶片"),
    BW("bw", "黑白"),
    HIGH_CONTRAST("high_contrast", "高反差");

    companion object {
        fun byId(id: String): BuiltInFilterPreset = entries.firstOrNull { it.id == id } ?: ORIGINAL
    }
}

@Serializable
internal data class FilterPresetSpec(
    val presetId: String = BuiltInFilterPreset.ORIGINAL.id,
    val intensity: Float = 1f, // 0..1; 0 == identity
) {
    fun isNeutral(): Boolean = presetId == BuiltInFilterPreset.ORIGINAL.id || intensity <= 0.0001f
}

@Serializable
internal enum class DepthBlurMode {
    NONE,
    GLOBAL,
    RADIAL,
    LINEAR,
}

@Serializable
internal data class DepthBlurSpec(
    val mode: DepthBlurMode = DepthBlurMode.NONE,
    val radiusDocUnits: Float = 16f, // relative to 1000-unit canvas reference
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val innerRadius: Float = 0.22f,
    val outerRadius: Float = 0.50f,
    val angleDegrees: Float = 0f,
    val inverted: Boolean = false,
) {
    fun isNeutral(): Boolean = mode == DepthBlurMode.NONE || radiusDocUnits <= 0.05f
}

@Serializable
internal enum class WatermarkMode { TEXT, IMAGE }

@Serializable
internal enum class WatermarkAnchor(val title: String, val normX: Float, val normY: Float) {
    TOP_LEFT("左上", 0f, 0f),
    TOP_CENTER("上中", 0.5f, 0f),
    TOP_RIGHT("右上", 1f, 0f),
    MIDDLE_LEFT("左中", 0f, 0.5f),
    CENTER("居中", 0.5f, 0.5f),
    MIDDLE_RIGHT("右中", 1f, 0.5f),
    BOTTOM_LEFT("左下", 0f, 1f),
    BOTTOM_CENTER("下中", 0.5f, 1f),
    BOTTOM_RIGHT("右下", 1f, 1f),
}

@Serializable
internal data class WatermarkSpec(
    val enabled: Boolean = false,
    val mode: WatermarkMode = WatermarkMode.TEXT,
    val text: String = "",
    val imageAssetId: String? = null,
    val anchor: WatermarkAnchor = WatermarkAnchor.BOTTOM_RIGHT,
    val offsetXNorm: Float = 0f,
    val offsetYNorm: Float = 0f,
    val scale: Float = 1f,
    val fontSizeDocUnits: Float = 36f,
    val rotationDegrees: Float = 0f,
    val opacity: Float = 0.65f,
    val marginRatio: Float = 0.04f,
    val tiled: Boolean = false,
    val tileDensity: Float = 3f, // 2..6 columns
    val colorArgb: Int = Color.WHITE,
    val strokeColorArgb: Int = Color.argb(128, 0, 0, 0),
    val relativeSizing: Boolean = true,
    val includeTimestamp: Boolean = false,
    val frozenTimestampText: String = "",
)

@Serializable
internal data class WatermarkPreset(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val spec: WatermarkSpec,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val imageAsset: EditorAsset? = null,
)

@Serializable
internal enum class CollageMode(val title: String) {
    NONE("单图"),
    LONG_VERTICAL("纵向长图"),
    LONG_HORIZONTAL("横向拼接"),
    GRID("网格拼图"),
}

@Serializable
internal enum class CollageGridTemplate(val title: String, val minImages: Int, val maxImages: Int) {
    GRID_1X2("左右双图", 2, 2),
    GRID_2X1("上下双图", 2, 2),
    GRID_1_2("左一右二", 3, 3),
    GRID_2_1("上二下一", 3, 3),
    GRID_2X2("四宫格", 2, 4),
    GRID_3X1("三列横排", 3, 3),
    GRID_1X3("三行竖排", 3, 3),
    GRID_3X2("六宫格", 4, 6),
    GRID_3X3("九宫格", 5, 9),
}

@Serializable
internal data class CollageCell(
    val assetId: String,
    val panX: Float = 0f, // -1..1
    val panY: Float = 0f, // -1..1
    val zoom: Float = 1f, // 1..4
    val rotationDegrees: Float = 0f,
)

@Serializable
internal data class CollageSpec(
    val mode: CollageMode = CollageMode.NONE,
    val template: CollageGridTemplate = CollageGridTemplate.GRID_2X2,
    val uniformEdge: Boolean = true,
    val gapPx: Int = 8,
    val marginPx: Int = 12,
    val cornerRadiusPx: Int = 0,
    val aspectWidth: Int = 1,
    val aspectHeight: Int = 1,
    val backgroundColorArgb: Int = Color.WHITE,
    val cells: List<CollageCell> = emptyList(),
)

@Serializable
internal enum class BlendModeKind(val title: String) {
    NORMAL("正常"),
    MULTIPLY("正片叠底"),
    SCREEN("滤色"),
    OVERLAY("叠加"),
    DARKEN("变暗"),
    LIGHTEN("变亮"),
}

@Serializable
internal data class LayerTransform(
    val x: Float = 0f,          // document coordinates (center or origin depending on layer)
    val y: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val rotationDegrees: Float = 0f,
)

@Serializable
internal enum class BrushKind(val title: String) {
    FREEHAND("画笔"),
    HIGHLIGHTER("荧光笔"),
    ERASER("橡皮"),
    LINE("直线"),
    ARROW("箭头"),
    RECT("矩形"),
    OVAL("椭圆"),
}

@Serializable
internal data class BrushStroke(
    val id: String = UUID.randomUUID().toString(),
    val kind: BrushKind = BrushKind.FREEHAND,
    val points: List<PointNorm>, // stored in document pixel coordinates
    val colorArgb: Int = Color.RED,
    val widthDocUnits: Float = 12f,
    val opacity: Float = 1f,
    val hardness: Float = 0.85f,
    val filled: Boolean = false,
)

@Serializable
internal enum class ShapeKind(val title: String) {
    LINE("直线"),
    ARROW("箭头"),
    RECT("矩形"),
    ROUND_RECT("圆角矩形"),
    OVAL("椭圆"),
}

@Serializable
internal enum class TextAlignKind(val title: String) {
    LEFT("左对齐"),
    CENTER("居中"),
    RIGHT("右对齐"),
}

@Serializable
internal enum class PrivacyEffectMode(val title: String) {
    MOSAIC("马赛克"),
    BLUR("局部虚化"),
    SOLID_REDACT("纯色遮挡"),
}

@Serializable
internal enum class PrivacyMaskShapeKind { BRUSH, RECT, OVAL }

@Serializable
internal data class PrivacyMaskRegion(
    val id: String = UUID.randomUUID().toString(),
    val kind: PrivacyMaskShapeKind = PrivacyMaskShapeKind.BRUSH,
    val points: List<PointNorm> = emptyList(), // doc coordinates; for RECT/OVAL: [topLeft, bottomRight]
    val brushWidthDocUnits: Float = 36f,
    val erase: Boolean = false,
)

@Serializable
internal enum class LocalMaskKind(val title: String) {
    BRUSH("画笔遮罩"),
    RADIAL("径向遮罩"),
    LINEAR("线性遮罩"),
}

@Serializable
internal sealed class EditorLayer {
    abstract val id: String
    abstract val name: String
    abstract val visible: Boolean
    abstract val locked: Boolean
    abstract val opacity: Float
    abstract val blendMode: BlendModeKind
    abstract val transform: LayerTransform

    @Serializable
    @SerialName("base_image")
    data class BaseImageLayer(
        override val id: String = "layer-base",
        override val name: String = "底图",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val assetId: String,
        /** 底图在文档画板中的真实像素逻辑宽高（0 表示兼容旧草稿占满画板；>0 时扩展画板绝不拉伸底图）。 */
        val contentWidthDocUnits: Float = 0f,
        val contentHeightDocUnits: Float = 0f,
        val offsetXDocUnits: Float = 0f,
        val offsetYDocUnits: Float = 0f,
    ) : EditorLayer()

    @Serializable
    @SerialName("image_overlay")
    data class ImageOverlayLayer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "贴图",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val assetId: String,
        val widthDocUnits: Float,
        val heightDocUnits: Float,
        val cornerRadiusDocUnits: Float = 0f,
    ) : EditorLayer()

    @Serializable
    @SerialName("text")
    data class TextLayer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "文字",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val text: String,
        val fontSizeDocUnits: Float = 48f,
        val colorArgb: Int = Color.WHITE,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val alignment: TextAlignKind = TextAlignKind.CENTER,
        val lineSpacingMultiplier: Float = 1.2f,
        val maxWidthDocUnits: Float = 600f,
        val strokeColorArgb: Int = Color.TRANSPARENT,
        val strokeWidthDocUnits: Float = 0f,
        val shadowColorArgb: Int = Color.argb(140, 0, 0, 0),
        val shadowRadiusDocUnits: Float = 4f,
        val backgroundColorArgb: Int = Color.TRANSPARENT,
        val fontFamilyName: String = "sans-serif",
    ) : EditorLayer()

    @Serializable
    @SerialName("draw")
    data class DrawLayer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "涂鸦",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val strokes: List<BrushStroke> = emptyList(),
    ) : EditorLayer()

    @Serializable
    @SerialName("shape")
    data class ShapeLayer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "形状",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val kind: ShapeKind = ShapeKind.RECT,
        val widthDocUnits: Float = 240f,
        val heightDocUnits: Float = 160f,
        val strokeColorArgb: Int = Color.RED,
        val strokeWidthDocUnits: Float = 8f,
        val fillColorArgb: Int = Color.TRANSPARENT,
        val cornerRadiusDocUnits: Float = 16f,
    ) : EditorLayer()

    @Serializable
    @SerialName("privacy_effect")
    data class PrivacyEffectLayer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "隐私遮挡",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val mode: PrivacyEffectMode = PrivacyEffectMode.MOSAIC,
        val blockSizeDocUnits: Float = 20f,
        val blurRadiusDocUnits: Float = 18f,
        val solidColorArgb: Int = Color.BLACK,
        val regions: List<PrivacyMaskRegion> = emptyList(),
        val inverted: Boolean = false,
    ) : EditorLayer()

    @Serializable
    @SerialName("local_adjustment")
    data class LocalAdjustmentLayer(
        override val id: String = UUID.randomUUID().toString(),
        override val name: String = "局部调节",
        override val visible: Boolean = true,
        override val locked: Boolean = false,
        override val opacity: Float = 1f,
        override val blendMode: BlendModeKind = BlendModeKind.NORMAL,
        override val transform: LayerTransform = LayerTransform(),
        val maskKind: LocalMaskKind = LocalMaskKind.RADIAL,
        val centerX: Float = 0.5f,
        val centerY: Float = 0.5f,
        val radiusX: Float = 0.3f,
        val radiusY: Float = 0.3f,
        val feather: Float = 0.35f,
        val inverted: Boolean = false,
        val brushRegions: List<PrivacyMaskRegion> = emptyList(),
        val exposure: Float = 0f,
        val brightness: Float = 0f,
        val contrast: Float = 0f,
        val saturation: Float = 0f,
        val temperature: Float = 0f,
    ) : EditorLayer()
}

@Serializable
internal data class ExportSettings(
    val format: ImageOutputFormat = ImageOutputFormat.PNG,
    val quality: Int = 90,
    val webpLossless: Boolean = false,
    val resizeMode: ImageResizeMode = ImageResizeMode.PIXELS,
    /** 是否由用户显式指定输出重采样尺寸；false 时严格跟随裁剪/旋转/拼图后的自然像素，绝不隐式放大。 */
    val explicitResize: Boolean = false,
    val targetWidth: Int? = null,
    val targetHeight: Int? = null,
    val targetPercent: Int = 100,
    val ratioLocked: Boolean = true,
    val widthChanged: Boolean = true,
    val backgroundColorArgb: Int = Color.WHITE,
    val targetMaxBytes: Long? = null,
    val keepBasicExif: Boolean = false,
    val outputName: String = "",
)

internal data class MissingAssetInfo(
    val assetId: String,
    val roleLabel: String,
    val displayName: String,
)

@Serializable
internal data class ImageEditorDocument(
    val schemaVersion: Int = CURRENT_IMAGE_EDITOR_SCHEMA_VERSION,
    val documentId: String = UUID.randomUUID().toString(),
    val revision: Long = 0L,
    /** 单调递增的持久化写入代际，用于同 revision 合法更新（如导出参数/记账）与乱序写入隔离。 */
    val persistGeneration: Long = 0L,
    val name: String = "未命名图片",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = createdAtMs,
    val canvas: EditorCanvas = EditorCanvas(),
    val assets: Map<String, EditorAsset> = emptyMap(),
    val layers: List<EditorLayer> = emptyList(),
    val adjustments: ImageAdjustments = ImageAdjustments(),
    val curve: ToneCurveSpec = ToneCurveSpec(),
    val hsl: HslAdjustmentSpec = HslAdjustmentSpec(),
    val filter: FilterPresetSpec = FilterPresetSpec(),
    val depthBlur: DepthBlurSpec = DepthBlurSpec(),
    val watermark: WatermarkSpec = WatermarkSpec(),
    val collage: CollageSpec = CollageSpec(),
    val exportSettings: ExportSettings = ExportSettings(),
    val lastExportedRevision: Long? = null,
    val lastExportedContentHash: String? = null,
) {
    /** 仅对视觉与导出相关内容求摘要，排除 revision/persistGeneration/updatedAtMs/导出记账，使撤销回到已导出状态仍可准确识别。 */
    fun contentHash(): String {
        val canonical = copy(
            revision = 0L,
            persistGeneration = 0L,
            createdAtMs = 0L,
            updatedAtMs = 0L,
            lastExportedRevision = null,
            lastExportedContentHash = null,
        )
        val bytes = imageEditorJson.encodeToString(canonical).toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    /** 用于滤镜缩略图缓存键：排除滤镜本身、导出设置与元数据，避免拖滤镜强度时重复重算 10 张缩略图。 */
    fun filterPreviewBaseHash(): String {
        val canonical = copy(
            revision = 0L,
            persistGeneration = 0L,
            createdAtMs = 0L,
            updatedAtMs = 0L,
            filter = FilterPresetSpec(),
            exportSettings = ExportSettings(),
            lastExportedRevision = null,
            lastExportedContentHash = null,
        )
        val bytes = imageEditorJson.encodeToString(canonical).toByteArray(Charsets.UTF_8)
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    val isExportedUpToDate: Boolean
        get() = lastExportedContentHash != null && lastExportedContentHash == contentHash()

    fun referencedAssetIds(): Set<String> = buildSet {
        layers.forEach { layer ->
            when (layer) {
                is EditorLayer.BaseImageLayer -> add(layer.assetId)
                is EditorLayer.ImageOverlayLayer -> add(layer.assetId)
                else -> Unit
            }
        }
        watermark.imageAssetId?.let(::add)
        collage.cells.forEach { add(it.assetId) }
    }

    /** 校验当前可见渲染/导出所需的全部素材文件是否真实存在，绝不静默跳过缺失原图或图片水印。 */
    fun findMissingAssets(resolveFile: (EditorAsset) -> java.io.File): List<MissingAssetInfo> = buildList {
        fun check(assetId: String, roleLabel: String) {
            val asset = assets[assetId]
            if (asset == null) {
                add(MissingAssetInfo(assetId, roleLabel, assetId))
                return
            }
            val file = runCatching { resolveFile(asset) }.getOrNull()
            if (file == null || !file.isFile || file.length() <= 0L) {
                add(MissingAssetInfo(assetId, roleLabel, asset.displayName))
            }
        }
        if (collage.mode != CollageMode.NONE && collage.cells.size >= 2) {
            collage.cells.forEachIndexed { idx, cell -> check(cell.assetId, "拼图第 ${idx + 1} 张") }
        } else {
            layers.filter { it.visible }.forEach { layer ->
                if (layer is EditorLayer.BaseImageLayer) check(layer.assetId, "底图")
            }
        }
        layers.filter { it.visible }.forEach { layer ->
            if (layer is EditorLayer.ImageOverlayLayer) check(layer.assetId, "贴图“${layer.name}”")
        }
        if (watermark.enabled && watermark.mode == WatermarkMode.IMAGE && watermark.imageAssetId != null) {
            check(watermark.imageAssetId, "图片水印")
        }
    }

    fun baseLayer(): EditorLayer.BaseImageLayer? =
        layers.firstOrNull { it is EditorLayer.BaseImageLayer } as? EditorLayer.BaseImageLayer

    /** 按偏移量平移画板内所有底图与叠加标注坐标（用于扩展/裁切画板而不拉伸底图）。 */
    fun shiftArtboardContent(dx: Float, dy: Float, newWidth: Int, newHeight: Int, backgroundColorArgb: Int): ImageEditorDocument {
        val oldW = canvas.width.coerceAtLeast(1).toFloat()
        val oldH = canvas.height.coerceAtLeast(1).toFloat()
        val shiftedLayers = layers.map { layer ->
            when (layer) {
                is EditorLayer.BaseImageLayer -> {
                    val contentW = if (layer.contentWidthDocUnits > 0f) layer.contentWidthDocUnits else oldW
                    val contentH = if (layer.contentHeightDocUnits > 0f) layer.contentHeightDocUnits else oldH
                    layer.copy(
                        contentWidthDocUnits = contentW,
                        contentHeightDocUnits = contentH,
                        offsetXDocUnits = layer.offsetXDocUnits + dx,
                        offsetYDocUnits = layer.offsetYDocUnits + dy,
                    )
                }
                is EditorLayer.ImageOverlayLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x + dx, y = layer.transform.y + dy),
                )
                is EditorLayer.TextLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x + dx, y = layer.transform.y + dy),
                )
                is EditorLayer.ShapeLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x + dx, y = layer.transform.y + dy),
                )
                is EditorLayer.DrawLayer -> layer.copy(
                    strokes = layer.strokes.map { s ->
                        s.copy(points = s.points.map { p -> PointNorm(p.x + dx, p.y + dy) })
                    },
                )
                is EditorLayer.PrivacyEffectLayer -> layer.copy(
                    regions = layer.regions.map { r ->
                        r.copy(points = r.points.map { p -> PointNorm(p.x + dx, p.y + dy) })
                    },
                )
                is EditorLayer.LocalAdjustmentLayer -> {
                    val cxDoc = layer.centerX * oldW + dx
                    val cyDoc = layer.centerY * oldH + dy
                    layer.copy(
                        centerX = (cxDoc / newWidth.coerceAtLeast(1)).coerceIn(-0.5f, 1.5f),
                        centerY = (cyDoc / newHeight.coerceAtLeast(1)).coerceIn(-0.5f, 1.5f),
                        radiusX = (layer.radiusX * oldW / newWidth.coerceAtLeast(1)).coerceIn(0.02f, 2f),
                        radiusY = (layer.radiusY * oldH / newHeight.coerceAtLeast(1)).coerceIn(0.02f, 2f),
                        brushRegions = layer.brushRegions.map { r ->
                            r.copy(points = r.points.map { p -> PointNorm(p.x + dx, p.y + dy) })
                        },
                    )
                }
            }
        }
        return copy(
            canvas = canvas.copy(width = newWidth, height = newHeight, backgroundColorArgb = backgroundColorArgb),
            layers = shiftedLayers,
        )
    }

    /** 将全部图层、笔迹、隐私区域与景深半径按比例缩放，确保仅超分底图后叠加标注保持完全一致的相对几何。 */
    fun scaleDocumentCoordinates(scaleX: Float, scaleY: Float): ImageEditorDocument {
        val avgScale = kotlin.math.sqrt((scaleX * scaleY).toDouble()).toFloat().coerceAtLeast(1e-3f)
        val scaledLayers = layers.map { layer ->
            when (layer) {
                is EditorLayer.BaseImageLayer -> layer.copy(
                    contentWidthDocUnits = if (layer.contentWidthDocUnits > 0f) layer.contentWidthDocUnits * scaleX else 0f,
                    contentHeightDocUnits = if (layer.contentHeightDocUnits > 0f) layer.contentHeightDocUnits * scaleY else 0f,
                    offsetXDocUnits = layer.offsetXDocUnits * scaleX,
                    offsetYDocUnits = layer.offsetYDocUnits * scaleY,
                )
                is EditorLayer.ImageOverlayLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x * scaleX, y = layer.transform.y * scaleY),
                    widthDocUnits = layer.widthDocUnits * scaleX,
                    heightDocUnits = layer.heightDocUnits * scaleY,
                    cornerRadiusDocUnits = layer.cornerRadiusDocUnits * avgScale,
                )
                is EditorLayer.TextLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x * scaleX, y = layer.transform.y * scaleY),
                    fontSizeDocUnits = layer.fontSizeDocUnits * avgScale,
                    maxWidthDocUnits = layer.maxWidthDocUnits * scaleX,
                    strokeWidthDocUnits = layer.strokeWidthDocUnits * avgScale,
                    shadowRadiusDocUnits = layer.shadowRadiusDocUnits * avgScale,
                )
                is EditorLayer.ShapeLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x * scaleX, y = layer.transform.y * scaleY),
                    widthDocUnits = layer.widthDocUnits * scaleX,
                    heightDocUnits = layer.heightDocUnits * scaleY,
                    strokeWidthDocUnits = layer.strokeWidthDocUnits * avgScale,
                    cornerRadiusDocUnits = layer.cornerRadiusDocUnits * avgScale,
                )
                is EditorLayer.DrawLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x * scaleX, y = layer.transform.y * scaleY),
                    strokes = layer.strokes.map { s ->
                        s.copy(
                            points = s.points.map { p -> PointNorm(p.x * scaleX, p.y * scaleY) },
                            widthDocUnits = s.widthDocUnits * avgScale,
                        )
                    },
                )
                is EditorLayer.PrivacyEffectLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x * scaleX, y = layer.transform.y * scaleY),
                    blockSizeDocUnits = layer.blockSizeDocUnits * avgScale,
                    blurRadiusDocUnits = layer.blurRadiusDocUnits * avgScale,
                    regions = layer.regions.map { r ->
                        r.copy(
                            points = r.points.map { p -> PointNorm(p.x * scaleX, p.y * scaleY) },
                            brushWidthDocUnits = r.brushWidthDocUnits * avgScale,
                        )
                    },
                )
                is EditorLayer.LocalAdjustmentLayer -> layer.copy(
                    transform = layer.transform.copy(x = layer.transform.x * scaleX, y = layer.transform.y * scaleY),
                    brushRegions = layer.brushRegions.map { r ->
                        r.copy(
                            points = r.points.map { p -> PointNorm(p.x * scaleX, p.y * scaleY) },
                            brushWidthDocUnits = r.brushWidthDocUnits * avgScale,
                        )
                    },
                )
            }
        }
        return copy(
            layers = scaledLayers,
            depthBlur = depthBlur.copy(radiusDocUnits = depthBlur.radiusDocUnits * avgScale),
        )
    }
}

internal val EditorLayer.supportsTransform: Boolean
    get() = when (this) {
        is EditorLayer.ImageOverlayLayer,
        is EditorLayer.TextLayer,
        is EditorLayer.ShapeLayer,
        is EditorLayer.DrawLayer,
        is EditorLayer.PrivacyEffectLayer,
        -> true
        is EditorLayer.BaseImageLayer,
        is EditorLayer.LocalAdjustmentLayer,
        -> false
    }

internal val EditorLayer.supportsBlendMode: Boolean
    get() = when (this) {
        is EditorLayer.ImageOverlayLayer,
        is EditorLayer.TextLayer,
        is EditorLayer.ShapeLayer,
        is EditorLayer.DrawLayer,
        -> true
        is EditorLayer.BaseImageLayer,
        is EditorLayer.PrivacyEffectLayer,
        is EditorLayer.LocalAdjustmentLayer,
        -> false
    }

internal val EditorLayer.supportsReorder: Boolean
    get() = this !is EditorLayer.BaseImageLayer

internal fun EditorLayer.withBlendMode(blendMode: BlendModeKind): EditorLayer = when (this) {
    is EditorLayer.BaseImageLayer -> this
    is EditorLayer.ImageOverlayLayer -> copy(blendMode = blendMode)
    is EditorLayer.TextLayer -> copy(blendMode = blendMode)
    is EditorLayer.DrawLayer -> copy(blendMode = blendMode)
    is EditorLayer.ShapeLayer -> copy(blendMode = blendMode)
    is EditorLayer.PrivacyEffectLayer -> this
    is EditorLayer.LocalAdjustmentLayer -> this
}

internal fun EditorLayer.withVisibility(visible: Boolean): EditorLayer = when (this) {
    is EditorLayer.BaseImageLayer -> copy(visible = visible)
    is EditorLayer.ImageOverlayLayer -> copy(visible = visible)
    is EditorLayer.TextLayer -> copy(visible = visible)
    is EditorLayer.DrawLayer -> copy(visible = visible)
    is EditorLayer.ShapeLayer -> copy(visible = visible)
    is EditorLayer.PrivacyEffectLayer -> copy(visible = visible)
    is EditorLayer.LocalAdjustmentLayer -> copy(visible = visible)
}

internal fun EditorLayer.withLocked(locked: Boolean): EditorLayer = when (this) {
    is EditorLayer.BaseImageLayer -> copy(locked = locked)
    is EditorLayer.ImageOverlayLayer -> copy(locked = locked)
    is EditorLayer.TextLayer -> copy(locked = locked)
    is EditorLayer.DrawLayer -> copy(locked = locked)
    is EditorLayer.ShapeLayer -> copy(locked = locked)
    is EditorLayer.PrivacyEffectLayer -> copy(locked = locked)
    is EditorLayer.LocalAdjustmentLayer -> copy(locked = locked)
}

internal fun EditorLayer.withOpacity(opacity: Float): EditorLayer {
    val clamped = opacity.coerceIn(0f, 1f)
    return when (this) {
        is EditorLayer.BaseImageLayer -> copy(opacity = clamped)
        is EditorLayer.ImageOverlayLayer -> copy(opacity = clamped)
        is EditorLayer.TextLayer -> copy(opacity = clamped)
        is EditorLayer.DrawLayer -> copy(opacity = clamped)
        is EditorLayer.ShapeLayer -> copy(opacity = clamped)
        is EditorLayer.PrivacyEffectLayer -> copy(opacity = clamped)
        is EditorLayer.LocalAdjustmentLayer -> copy(opacity = clamped)
    }
}

internal fun EditorLayer.withTransform(transform: LayerTransform): EditorLayer = when (this) {
    is EditorLayer.BaseImageLayer -> copy(transform = transform)
    is EditorLayer.ImageOverlayLayer -> copy(transform = transform)
    is EditorLayer.TextLayer -> copy(transform = transform)
    is EditorLayer.DrawLayer -> copy(transform = transform)
    is EditorLayer.ShapeLayer -> copy(transform = transform)
    is EditorLayer.PrivacyEffectLayer -> copy(transform = transform)
    is EditorLayer.LocalAdjustmentLayer -> copy(transform = transform)
}

internal fun EditorLayer.duplicateWithNewId(): EditorLayer {
    val newId = UUID.randomUUID().toString()
    val shifted = transform.copy(x = transform.x + 24f, y = transform.y + 24f)
    return when (this) {
        is EditorLayer.BaseImageLayer -> {
            val w = if (contentWidthDocUnits > 0f) contentWidthDocUnits else 400f
            val h = if (contentHeightDocUnits > 0f) contentHeightDocUnits else 400f
            EditorLayer.ImageOverlayLayer(
                id = newId, name = "$name 副本", visible = visible, locked = false,
                opacity = opacity, blendMode = blendMode,
                transform = LayerTransform(x = offsetXDocUnits + w * 0.5f + 24f, y = offsetYDocUnits + h * 0.5f + 24f),
                assetId = assetId, widthDocUnits = w, heightDocUnits = h,
            )
        }
        is EditorLayer.ImageOverlayLayer -> copy(id = newId, name = "$name 副本", locked = false, transform = shifted)
        is EditorLayer.TextLayer -> copy(id = newId, name = "$name 副本", locked = false, transform = shifted)
        is EditorLayer.DrawLayer -> copy(id = newId, name = "$name 副本", locked = false, transform = shifted)
        is EditorLayer.ShapeLayer -> copy(id = newId, name = "$name 副本", locked = false, transform = shifted)
        is EditorLayer.PrivacyEffectLayer -> copy(id = newId, name = "$name 副本", locked = false, transform = shifted)
        is EditorLayer.LocalAdjustmentLayer -> copy(
            id = newId, name = "$name 副本", locked = false,
            centerX = (centerX + 0.05f).coerceIn(0f, 1f),
            centerY = (centerY + 0.05f).coerceIn(0f, 1f),
        )
    }
}
