package io.legado.app.embedded

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat

/**
 * 晨雾玻璃（Mist Glass）无状态设计令牌：由宿主按明暗模式注入，阅读模块不反向依赖宿主。
 * 未注入时提供与 Kiyori 晨雾玻璃完全一致的默认浅色 / 深色色阶。
 */
@Immutable
data class ReaderMistTokens(
    val backdropTop: Color,
    val backdropBottom: Color,
    val backdropTopGlow: Color,
    val backdropBottomGlow: Color,
    val cardFill: Color,
    val cardHairline: Color,
    val cardTopHighlight: Color,
    val chromeFill: Color,
    val chromeHairline: Color,
    val sheetFill: Color,
    val sheetHairline: Color,
    val sunkenFill: Color,
    val rowDivider: Color,
    /** 跨窗 DropdownMenu / AlertDialog 使用的 L2 零透字高实度晨雾面，杜绝透字重影。 */
    val sheetFallbackFill: Color = sheetFill.copy(alpha = 1f),
) {
    companion object {
        fun light(): ReaderMistTokens {
            val ink = Color(0xFF0B152D)
            val mistLow = Color(0xFFF6F9FE)
            return ReaderMistTokens(
                backdropTop = Color(0xFFEBF1FE),
                backdropBottom = Color(0xFFF6F7FC),
                backdropTopGlow = Color(0xFFABC3FC).copy(alpha = 0.42f),
                backdropBottomGlow = Color(0xFFD5CBEB).copy(alpha = 0.38f),
                cardFill = Color.White.copy(alpha = 0.62f),
                cardHairline = ink.copy(alpha = 0.06f),
                cardTopHighlight = Color.White.copy(alpha = 0.70f),
                chromeFill = Color.White.copy(alpha = 0.70f),
                chromeHairline = ink.copy(alpha = 0.08f),
                sheetFill = mistLow.copy(alpha = 0.82f),
                sheetHairline = ink.copy(alpha = 0.07f),
                sunkenFill = Color(0xFF1E232E).copy(alpha = 0.05f),
                rowDivider = ink.copy(alpha = 0.06f),
                sheetFallbackFill = mistLow,
            )
        }

        fun dark(): ReaderMistTokens {
            val smoke = Color(0xFF292E39)
            val sheetDark = Color(0xFF232730)
            return ReaderMistTokens(
                backdropTop = Color(0xFF1D222C),
                backdropBottom = Color(0xFF1B1C23),
                backdropTopGlow = Color(0xFF51679D).copy(alpha = 0.28f),
                backdropBottomGlow = Color(0xFF514765).copy(alpha = 0.24f),
                cardFill = Color.White.copy(alpha = 0.05f),
                cardHairline = Color.White.copy(alpha = 0.07f),
                cardTopHighlight = Color.White.copy(alpha = 0.06f),
                chromeFill = smoke.copy(alpha = 0.72f),
                chromeHairline = Color.White.copy(alpha = 0.09f),
                sheetFill = sheetDark.copy(alpha = 0.86f),
                sheetHairline = Color.White.copy(alpha = 0.08f),
                sunkenFill = Color.White.copy(alpha = 0.07f),
                rowDivider = Color.White.copy(alpha = 0.07f),
                sheetFallbackFill = sheetDark,
            )
        }

        fun forDarkTheme(darkTheme: Boolean): ReaderMistTokens =
            if (darkTheme) dark() else light()
    }
}

/** 由宿主「设置 - 界面定制」统一下发的跨进程全局外观快照（带单调修订号防旧 Intent 倒退）。 */
@Immutable
data class ReaderHostAppearance(
    val revision: Long = 0L,
    val useSystemTheme: Boolean = false,
    val darkTheme: Boolean = false,
    val amoledPureBlack: Boolean = false,
    val useCustomFont: Boolean = false,
    val fontType: String = "system",
    val systemFontName: String = "default",
    val customFontPath: String? = null,
    val fontScale: Float = 1f,
    val statusBarHidden: Boolean = false,
    val languageCode: String = "auto",
    val accentSource: String = "preset",
    val accentPresetId: String = "mist",
    val customAccentArgb: Int = 0xFF256DB0.toInt(),
    val wallpaperAccentArgb: Int = 0,
    val activeThemePackId: String? = null,
    val surfacePreset: String = "glass",
    val cornerScale: Float = 1.0f,
    val reduceTransparency: Boolean = false,
    val reduceMotion: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val featureIconStyle: String = "soft_tinted",
    val featureIconColorMode: String = "semantic_multi",
    val topBarIconTintMode: String = "theme_tinted",
    val liquidGlassEnabled: Boolean = true,
    val liquidGlassPresetId: String = "mist_frost",
    val liquidGlassOpacityPercent: Int = 42,
    val liquidGlassBlurDp: Float = 18f,
    val liquidGlassRefractionHeightDp: Float = 16f,
    val liquidGlassRefractionAmountDp: Float = 20f,
    val liquidGlassDepthEffect: Boolean = true,
    val liquidGlassChromaticAberration: Boolean = true,
    val liquidGlassReduceInPowerSave: Boolean = true,
    val compactDensity: Boolean = false,
    val themePackFingerprint: String? = null,
    val customFontFingerprint: String? = null,
) {
    fun resolveDarkTheme(systemDark: Boolean): Boolean =
        if (useSystemTheme) systemDark else darkTheme
}

/** 只传入无状态设计值；阅读进程不能为获取主题而启动宿主的数据或网络 owner。 */
class ReaderDesign(
    val colorScheme: (darkTheme: Boolean) -> ColorScheme,
    val typography: Typography,
    val shapes: Shapes,
    /** 同一 APK 内的宿主 Material View 主题，供尚未迁至 Compose 的阅读页面使用。 */
    val legacyTheme: Int = 0,
    val chrome: ReaderChrome? = null,
    val legacySheetTheme: Int = 0,
    val typographyFactory: ((Context, ReaderHostAppearance) -> Typography)? = null,
    val mistTokens: ((darkTheme: Boolean) -> ReaderMistTokens)? = null,
    val resolvedColorScheme: ((darkTheme: Boolean, appearance: ReaderHostAppearance?) -> ColorScheme)? = null,
    val resolvedMistTokens: ((darkTheme: Boolean, appearance: ReaderHostAppearance?) -> ReaderMistTokens)? = null,
    val resolvedShapes: ((appearance: ReaderHostAppearance?) -> Shapes)? = null,
) {
    fun resolveColorScheme(darkTheme: Boolean, appearance: ReaderHostAppearance? = ReaderDesignOwner.appearance): ColorScheme =
        resolvedColorScheme?.invoke(darkTheme, appearance) ?: colorScheme(darkTheme)

    fun resolveMistTokens(darkTheme: Boolean, appearance: ReaderHostAppearance? = ReaderDesignOwner.appearance): ReaderMistTokens =
        resolvedMistTokens?.invoke(darkTheme, appearance)
            ?: mistTokens?.invoke(darkTheme)
            ?: ReaderMistTokens.forDarkTheme(darkTheme)

    fun resolveShapes(appearance: ReaderHostAppearance? = ReaderDesignOwner.appearance): Shapes =
        resolvedShapes?.invoke(appearance) ?: shapes

    companion object {
        /** 与主进程协议一致的修订号防倒退守卫（拒绝旧 revision 及 0 覆写正 revision）。 */
        fun shouldAcceptRevision(currentRevision: Long?, incomingRevision: Long): Boolean =
            ReaderDesignOwner.shouldAcceptRevision(currentRevision, incomingRevision)

        /** 供跨模块集成测试验证 [ReaderDesignOwner.accept] 行为的稳定入口。 */
        fun acceptHostAppearance(intent: Intent?): ReaderHostAppearance? {
            ReaderDesignOwner.accept(intent)
            return ReaderDesignOwner.appearance
        }

        fun currentHostAppearance(): ReaderHostAppearance? = ReaderDesignOwner.appearance

        fun resetHostAppearanceForTest() {
            ReaderDesignOwner.resetForTest()
        }
    }
}

/** 宿主整帧投影：仅携带 Material 主题值、阅读晨雾令牌与实时液态玻璃门控，不泄露宿主内部类型。 */
@Immutable
data class ReaderFrame(
    val colors: ColorScheme,
    val shapes: Shapes,
    val typography: Typography,
    val mist: ReaderMistTokens,
    val realtime: Boolean,
)

/** 宿主无状态 UI 插槽；阅读仍持有导航、弹层与配置，库不反向依赖宿主模块。 */
interface ReaderChrome {
    @Composable fun ProvideFrame(
        dark: Boolean,
        appearance: ReaderHostAppearance?,
        content: @Composable (ReaderFrame?) -> Unit,
    ) {
        ProvideHostAppearance(dark, appearance) { content(null) }
    }
    @Composable fun ProvideHostAppearance(
        darkTheme: Boolean,
        appearance: ReaderHostAppearance?,
        content: @Composable () -> Unit,
    ) {
        content()
    }
    @Composable fun ProvideLiquidGlassBackdrop(
        backdrop: com.kyant.backdrop.Backdrop?,
        content: @Composable () -> Unit,
    ) {
        content()
    }
    @Composable fun SettingsIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
        androidx.compose.material3.Icon(icon, contentDescription = null)
    }
    fun styleLegacySheet(dialog: com.google.android.material.bottomsheet.BottomSheetDialog)
    @Composable fun NavigationBar(modifier: Modifier, content: @Composable RowScope.() -> Unit)
    @Composable fun RowScope.NavigationItem(selected: Boolean, onClick: () -> Unit, label: String,
        modifier: Modifier, icon: @Composable () -> Unit)
    @Composable fun Sheet(visible: Boolean, onDismiss: () -> Unit, gesturesEnabled: Boolean,
        content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit)
}

internal object ReaderDesignOwner {
    private const val ACTION_APPEARANCE_CHANGED = "com.kiyori.action.APPEARANCE_CHANGED"

    var design: ReaderDesign? = null
        private set

    var appearance by mutableStateOf<ReaderHostAppearance?>(null)
        private set

    private var liveReceiverRegistered = false

    fun install(design: ReaderDesign) {
        check(this.design == null) { "阅读设计只能在进程初始化时安装一次" }
        this.design = design
    }

    /** 注册仅限本包的实时外观广播接收器，确保已打开的阅读窗口在宿主换肤或改语言时即时同步。 */
    fun registerLiveReceiver(context: Context) {
        if (liveReceiverRegistered) return
        liveReceiverRegistered = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == ACTION_APPEARANCE_CHANGED) {
                    val previousLang = appearance?.languageCode
                    accept(intent)
                    val nextLang = appearance?.languageCode
                    if (nextLang != null && nextLang != previousLang) {
                        runCatching { ReaderLocale.applyToProcessResources() }
                    }
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                IntentFilter(ACTION_APPEARANCE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
    }

    internal fun shouldAcceptRevision(currentRevision: Long?, incomingRevision: Long): Boolean {
        if (incomingRevision < 0L) return false
        if (currentRevision == null) return true
        if (incomingRevision == 0L && currentRevision == 0L) return true
        return incomingRevision >= currentRevision
    }

    fun accept(intent: Intent?) {
        if (intent == null) return
        if (!intent.hasExtra("kiyori.appearance.system") &&
            !intent.hasExtra("kiyori.appearance.dark") &&
            !intent.hasExtra("kiyori.appearance.revision")
        ) return
        val incomingRevision = intent.getLongExtra("kiyori.appearance.revision", 0L)
        val currentRevision = appearance?.revision
        if (!shouldAcceptRevision(currentRevision, incomingRevision)) {
            return
        }
        val defaults = ReaderHostAppearance()
        val nextAppearance = ReaderHostAppearance(
            revision = incomingRevision,
            useSystemTheme = intent.getBooleanExtra("kiyori.appearance.system", false),
            darkTheme = intent.getBooleanExtra("kiyori.appearance.dark", false),
            amoledPureBlack = intent.getBooleanExtra("kiyori.appearance.amoledPureBlack", false),
            useCustomFont = intent.getBooleanExtra("kiyori.appearance.custom", false),
            fontType = intent.getStringExtra("kiyori.appearance.fontType") ?: "system",
            systemFontName = intent.getStringExtra("kiyori.appearance.systemFont") ?: "default",
            customFontPath = intent.getStringExtra("kiyori.appearance.fontPath"),
            fontScale = intent.getFloatExtra("kiyori.appearance.scale", 1f).coerceIn(0.75f, 2.0f),
            statusBarHidden = intent.getBooleanExtra("kiyori.appearance.hideStatus", false),
            languageCode = intent.getStringExtra("kiyori.appearance.language") ?: "auto",
            accentSource = intent.getStringExtra("kiyori.appearance.accentSource") ?: "preset",
            accentPresetId = intent.getStringExtra("kiyori.appearance.accentPreset") ?: "mist",
            customAccentArgb = intent.getIntExtra("kiyori.appearance.customAccentArgb", 0xFF256DB0.toInt()),
            wallpaperAccentArgb = intent.getIntExtra("kiyori.appearance.wallpaperAccentArgb", 0),
            activeThemePackId = intent.getStringExtra("kiyori.appearance.themePackId"),
            surfacePreset = intent.getStringExtra("kiyori.appearance.surfacePreset") ?: "glass",
            cornerScale = intent.getFloatExtra("kiyori.appearance.cornerScale", 1.0f).coerceIn(0f, 1.6f),
            reduceTransparency = intent.getBooleanExtra("kiyori.appearance.reduceTransparency", false),
            reduceMotion = intent.getBooleanExtra("kiyori.appearance.reduceMotion", false),
            hapticsEnabled = intent.getBooleanExtra("kiyori.appearance.hapticsEnabled", true),
            featureIconStyle = intent.getStringExtra("kiyori.appearance.featureIconStyle") ?: "soft_tinted",
            featureIconColorMode = intent.getStringExtra("kiyori.appearance.featureIconColorMode") ?: "semantic_multi",
            topBarIconTintMode = intent.getStringExtra("kiyori.appearance.topBarIconTintMode") ?: "theme_tinted",
            liquidGlassEnabled = intent.getBooleanExtra("kiyori.appearance.liquidGlassEnabled", defaults.liquidGlassEnabled),
            liquidGlassPresetId = intent.getStringExtra("kiyori.appearance.liquidGlassPresetId") ?: defaults.liquidGlassPresetId,
            liquidGlassOpacityPercent = intent.getIntExtra("kiyori.appearance.liquidGlassOpacity", defaults.liquidGlassOpacityPercent).coerceIn(0, 70),
            liquidGlassBlurDp = intent.getFloatExtra("kiyori.appearance.liquidGlassBlur", defaults.liquidGlassBlurDp).coerceIn(0f, 24f),
            liquidGlassRefractionHeightDp = intent.getFloatExtra("kiyori.appearance.liquidGlassRefractionHeight", defaults.liquidGlassRefractionHeightDp).coerceIn(0f, 32f),
            liquidGlassRefractionAmountDp = intent.getFloatExtra("kiyori.appearance.liquidGlassRefractionAmount", defaults.liquidGlassRefractionAmountDp).coerceIn(0f, 48f),
            liquidGlassDepthEffect = intent.getBooleanExtra("kiyori.appearance.liquidGlassDepth", defaults.liquidGlassDepthEffect),
            liquidGlassChromaticAberration = intent.getBooleanExtra("kiyori.appearance.liquidGlassDispersion", defaults.liquidGlassChromaticAberration),
            liquidGlassReduceInPowerSave = intent.getBooleanExtra("kiyori.appearance.liquidGlassPowerSave", defaults.liquidGlassReduceInPowerSave),
            compactDensity = intent.getBooleanExtra("kiyori.appearance.compactDensity", false),
            themePackFingerprint = intent.getStringExtra("kiyori.appearance.themePackFingerprint"),
            customFontFingerprint = intent.getStringExtra("kiyori.appearance.customFontFingerprint"),
        )
        // 相同 revision 内容未变化时跳过重复写入，内容有变化（如主题包或字体指纹替换）则即时生效。
        if (nextAppearance != appearance) {
            appearance = nextAppearance
        }
    }

    internal fun resetForTest() {
        design = null
        appearance = null
        liveReceiverRegistered = false
    }
}

internal val LocalReaderDesign = staticCompositionLocalOf { ReaderDesignOwner.design }

/** 仅在嵌入模式下提供非空晨雾玻璃令牌；独立运行模式下为 null。 */
internal val LocalReaderMistTokens = staticCompositionLocalOf<ReaderMistTokens?> { null }

/** 宿主按单一异步校验帧注入的当前完整主题与实时玻璃决策；无宿主/旧替身回退为 null。 */
internal val LocalReaderFrame = compositionLocalOf<ReaderFrame?> { null }

/** 仅在“我的”入口使用设置首页图标，不改变正文工具图标。 */
internal val LocalReaderSettingsIcons = staticCompositionLocalOf { false }
