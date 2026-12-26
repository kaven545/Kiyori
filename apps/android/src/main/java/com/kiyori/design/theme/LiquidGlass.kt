package com.kiyori.design.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow

val LocalLiquidGlassBackdrop = compositionLocalOf<Backdrop?> { null }

private const val LiquidGlassMinApi = Build.VERSION_CODES.TIRAMISU

internal interface LiquidGlassPowerSource {
    fun isPowerSaveMode(): Boolean
    fun register(onChanged: (Boolean) -> Unit): Boolean
    fun unregister()
}

private class AndroidLiquidGlassPowerSource(
    private val appContext: Context,
) : LiquidGlassPowerSource {
    private val powerManager: PowerManager? =
        runCatching { appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()
    private var receiver: BroadcastReceiver? = null

    override fun isPowerSaveMode(): Boolean =
        runCatching { powerManager?.isPowerSaveMode == true }.getOrDefault(false)

    override fun register(onChanged: (Boolean) -> Unit): Boolean {
        if (powerManager == null) return false
        val br = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                onChanged(isPowerSaveMode())
            }
        }
        return runCatching {
            ContextCompat.registerReceiver(
                appContext,
                br,
                IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiver = br
            true
        }.onFailure { err ->
            Log.w("LiquidGlass", "Power save receiver register failed: type=${err.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    override fun unregister() {
        val br = receiver ?: return
        receiver = null
        runCatching { appContext.unregisterReceiver(br) }
            .onFailure { err ->
                Log.w("LiquidGlass", "Power save receiver unregister failed: type=${err.javaClass.simpleName}")
            }
    }
}

/**
 * 进程级引用计数省电模式观察者（XA2 + B08 共用唯一 owner）：
 * - 仅持 `applicationContext`；0→1 注册并立即重读真实功耗态，1→0 注销且仅在注册成功时执行；
 * - 单调 `generation` 使注销后晚到的旧回调自动失效；
 * - 生产端与消费端共用同一真相源。
 */
internal object LiquidGlassPowerSaveObserver {
    private val lock = Any()
    private var subscriberCount = 0
    private var generation = 0L
    private var activeSource: LiquidGlassPowerSource? = null
    private var activeRegistered = false

    @Volatile
    internal var apiLevelProvider: () -> Int = { Build.VERSION.SDK_INT }

    @Volatile
    internal var sourceFactoryForTest: ((Context) -> LiquidGlassPowerSource)? = null

    private val _isPowerSave = MutableStateFlow(false)
    val isPowerSave: StateFlow<Boolean> = _isPowerSave.asStateFlow()

    fun acquire(context: Context): Long {
        val appCtx = context.applicationContext ?: context
        synchronized(lock) {
            subscriberCount += 1
            if (subscriberCount == 1) {
                val gen = ++generation
                val source = sourceFactoryForTest?.invoke(appCtx) ?: AndroidLiquidGlassPowerSource(appCtx)
                activeSource = source
                // 冷订阅首值取真实 PowerManager 状态
                _isPowerSave.value = source.isPowerSaveMode()
                val registered = source.register { next ->
                    synchronized(lock) {
                        if (generation == gen && subscriberCount > 0) {
                            _isPowerSave.value = next
                        }
                    }
                }
                activeRegistered = registered
                // 0→1 注册后立即重读，闭合注册前瞬间切换窗口
                _isPowerSave.value = source.isPowerSaveMode()
            }
            return generation
        }
    }

    fun release() {
        synchronized(lock) {
            if (subscriberCount <= 0) return
            subscriberCount -= 1
            if (subscriberCount == 0) {
                generation += 1
                val source = activeSource
                val shouldUnregister = activeRegistered
                activeSource = null
                activeRegistered = false
                if (source != null && shouldUnregister) {
                    source.unregister()
                }
            }
        }
    }

    internal fun subscriberCountForTest(): Int = synchronized(lock) { subscriberCount }

    internal fun resetForTest() {
        synchronized(lock) {
            generation += 1
            val source = activeSource
            val shouldUnregister = activeRegistered
            activeSource = null
            activeRegistered = false
            subscriberCount = 0
            if (source != null && shouldUnregister) {
                source.unregister()
            }
            sourceFactoryForTest = null
            apiLevelProvider = { Build.VERSION.SDK_INT }
            _isPowerSave.value = false
        }
    }
}

fun isLiquidGlassSupported(): Boolean =
    LiquidGlassPowerSaveObserver.apiLevelProvider() >= LiquidGlassMinApi

internal fun evaluateRealtimeLiquidGlass(
    glassConfig: KiyoriLiquidGlassConfig,
    reduceTransparency: Boolean,
    isPowerSave: Boolean,
    apiLevel: Int = LiquidGlassPowerSaveObserver.apiLevelProvider(),
): Boolean {
    if (!glassConfig.enabled || reduceTransparency || apiLevel < LiquidGlassMinApi) return false
    return !(glassConfig.reduceInPowerSave && isPowerSave)
}

/** 实时监听 Android 省电模式，进程内按引用计数共享唯一广播接收器。 */
@Composable
fun rememberIsPowerSaveMode(): Boolean {
    val context = LocalContext.current
    DisposableEffect(context.applicationContext) {
        LiquidGlassPowerSaveObserver.acquire(context)
        onDispose { LiquidGlassPowerSaveObserver.release() }
    }
    val powerSave by LiquidGlassPowerSaveObserver.isPowerSave.collectAsState()
    return powerSave
}

/** 当前是否应激活实时 AGSL 模糊与折射（未降透明、开关开启、硬件支持且未受省电模式限制）。 */
@Composable
fun rememberShouldRenderRealtimeLiquidGlass(
    glassConfig: KiyoriLiquidGlassConfig = LocalKiyoriResolvedAppearance.current?.config?.liquidGlass
        ?: KiyoriLiquidGlassConfig(),
): Boolean {
    val reduceTransparency = LocalKiyoriResolvedAppearance.current?.config?.reduceTransparency == true
    val powerSave = rememberIsPowerSaveMode()
    return evaluateRealtimeLiquidGlass(
        glassConfig = glassConfig,
        reduceTransparency = reduceTransparency,
        isPowerSave = powerSave,
    )
}

/**
 * 统一实底液态玻璃采样层：在绘制真实内容前先铺满不透明背景底色，
 * 从根源杜绝透明通道穿透导致的“底栏/圆钮完全透明”问题。
 */
@Composable
fun rememberKiyoriSolidLayerBackdrop(
    baseColor: Color = androidx.compose.material3.MaterialTheme.colorScheme.background,
): LayerBackdrop = rememberLayerBackdrop {
    drawRect(baseColor)
    drawContent()
}

/**
 * 兄弟层级液态玻璃采样容器：
 * - [content]（背景/滚动内容）挂载 `Modifier.layerBackdrop(backdrop)` 作为采样源；
 * - [overlay]（悬浮胶囊底栏、顶栏悬浮圆钮/胶囊、FAB）作为兄弟层级消费 [LocalLiquidGlassBackdrop]，
 *   严禁将采样源挂在包含消费者自身的祖先上，从根源杜绝循环采样与黑屏。
 */
@Composable
fun KiyoriLiquidGlassBackdropBox(
    modifier: Modifier = Modifier,
    glassConfig: KiyoriLiquidGlassConfig = LocalKiyoriResolvedAppearance.current?.config?.liquidGlass
        ?: KiyoriLiquidGlassConfig(),
    baseColor: Color = androidx.compose.material3.MaterialTheme.colorScheme.background,
    content: @Composable BoxScope.() -> Unit,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val shouldCapture = rememberShouldRenderRealtimeLiquidGlass(glassConfig)
    if (!shouldCapture) {
        Box(modifier = modifier) {
            content()
            overlay()
        }
        return
    }
    val backdrop = rememberKiyoriSolidLayerBackdrop(baseColor)
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
            content = content,
        )
        CompositionLocalProvider(LocalLiquidGlassBackdrop provides backdrop) {
            overlay()
        }
    }
}

/**
 * 统一悬浮控件液态磨砂玻璃修饰符（服务全站悬浮胶囊底栏、分体圆钮、顶栏悬浮圆钮/胶囊与悬浮 FAB）：
 * - 实时 AGSL 路径：默认呈细腻液态磨砂玻璃质感 + 0.45dp 极细发丝玻璃切边，完整响应透明度、模糊、折射、景深与色散调节；
 * - 省电模式或低版本 Android 回退：关闭实时模糊与折射，保留通透悬浮布局与柔和微霜质感。
 */
@Composable
fun Modifier.kiyoriFloatingLiquidGlass(
    shape: CornerBasedShape,
    containerColor: Color,
    glassConfig: KiyoriLiquidGlassConfig = LocalKiyoriResolvedAppearance.current?.config?.liquidGlass
        ?: KiyoriLiquidGlassConfig(),
    shadowElevation: Dp = 10.dp,
    borderWidth: Dp = 0.5.dp,
    enableLens: Boolean = true,
    backdropOverride: Backdrop? = null,
): Modifier {
    val reduceTransparency = LocalKiyoriResolvedAppearance.current?.config?.reduceTransparency == true
    val normalized = glassConfig.normalized()
    if (!normalized.enabled || reduceTransparency) {
        return this
    }
    val realtimeEnabled = rememberShouldRenderRealtimeLiquidGlass(normalized)
    val backdrop = if (realtimeEnabled) backdropOverride ?: LocalLiquidGlassBackdrop.current else null
    val isLightGlass = containerColor.luminance() >= 0.5f
    val opacityFraction = (normalized.opacityPercent / 100f).coerceIn(0f, 0.72f)
    val fineHairlineColor = if (isLightGlass) {
        Color(0x140F172A)
    } else {
        Color.White.copy(alpha = 0.14f)
    }

    if (backdrop == null) {
        // 省电模式 / Android < 13 / 无兄弟采样层时的微霜优雅回退，仍尊重用户透明度参数与极细发丝描边。
        val fallbackTintAlpha = (opacityFraction + if (isLightGlass) 0.44f else 0.42f).coerceIn(0.55f, 0.94f)
        val fallbackGlossTop = if (isLightGlass) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.08f)
        val fallbackGlossBottom = if (isLightGlass) Color.White.copy(alpha = 0.03f) else Color.White.copy(alpha = 0.01f)
        return this
            .shadow(
                elevation = shadowElevation.coerceAtLeast(5.dp),
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (isLightGlass) 0.07f else 0.22f),
                spotColor = Color.Black.copy(alpha = if (isLightGlass) 0.09f else 0.24f),
            )
            .border(width = borderWidth.coerceIn(0.45.dp, 0.6.dp), color = fineHairlineColor, shape = shape)
            .background(color = containerColor.copy(alpha = fallbackTintAlpha), shape = shape)
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                val sheenBrush = Brush.verticalGradient(listOf(fallbackGlossTop, fallbackGlossBottom))
                onDrawWithContent {
                    drawContent()
                    drawOutline(outline = outline, brush = sheenBrush)
                }
            }
    }

    val surfaceTint = containerColor.copy(alpha = opacityFraction.coerceIn(0.04f, 0.72f))
    val highlightWidth = borderWidth.coerceIn(0.35.dp, 0.5.dp)
    val shadowRadius = shadowElevation.coerceAtLeast(8.dp)
    val shadowColor = if (isLightGlass) Color.Black.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.20f)

    return this
        .drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                val effectiveBlurPx = normalized.blurDp.dp.toPx().coerceAtLeast(0f)
                if (effectiveBlurPx > 0.25f) {
                    blur(effectiveBlurPx)
                }
                val minDimension = size.minDimension
                if (enableLens && minDimension > 2f && normalized.refractionHeightDp > 0f && normalized.refractionAmountDp > 0f) {
                    // 限制折射高度不超过短边比例，防止极矮或动画过渡中的容器传入退化参数给 AGSL 透镜着色器。
                    val effectiveRefractionHeight = normalized.refractionHeightDp.dp.toPx().coerceAtMost(minDimension * 0.42f)
                    val effectiveRefractionAmount = normalized.refractionAmountDp.dp.toPx().coerceAtMost(minDimension * 0.50f)
                    if (effectiveRefractionHeight > 0.5f && effectiveRefractionAmount > 0.5f) {
                        lens(
                            refractionHeight = effectiveRefractionHeight,
                            refractionAmount = effectiveRefractionAmount,
                            depthEffect = normalized.depthEffect,
                            chromaticAberration = normalized.chromaticAberration,
                        )
                    }
                }
            },
            highlight = {
                // 极细发丝高光：彻底消除粗白边，呈现精致通透的玻璃切面光晕。
                Highlight(
                    width = highlightWidth,
                    blurRadius = 0.55.dp,
                    alpha = if (isLightGlass) 0.34f else 0.22f,
                )
            },
            shadow = {
                Shadow(
                    radius = shadowRadius,
                    color = shadowColor,
                )
            },
            onDrawSurface = {
                drawRect(surfaceTint)
            },
        )
        .border(width = 0.5.dp, color = fineHairlineColor, shape = shape)
}

@Composable
fun Modifier.liquidGlass(
    enabled: Boolean,
    shape: CornerBasedShape = RoundedCornerShape(0.dp),
    containerColor: Color,
    shadowElevation: Dp = 14.dp,
    borderWidth: Dp = 1.dp,
    blurRadius: Dp = 10.dp,
    overlayAlphaBoost: Float = 0f,
    enableLens: Boolean = true,
): Modifier {
    if (!enabled) {
        return this
    }
    // 联动全局液态玻璃光学参数（如 AI 对话输入框与气泡开启液态玻璃时共享同一套模糊、折射、景深与色散配置）。
    val globalGlass = LocalKiyoriResolvedAppearance.current?.config?.liquidGlass?.normalized()
        ?: KiyoriLiquidGlassConfig(
            enabled = true,
            opacityPercent = 20,
            blurDp = blurRadius.value,
            refractionHeightDp = 12f,
            refractionAmountDp = 18f,
            depthEffect = false,
            chromaticAberration = true,
        )
    val effectiveOpacity = (globalGlass.opacityPercent + (overlayAlphaBoost * 100f).toInt()).coerceIn(4, 60)
    return kiyoriFloatingLiquidGlass(
        shape = shape,
        containerColor = containerColor,
        glassConfig = globalGlass.copy(
            enabled = true,
            opacityPercent = effectiveOpacity,
        ),
        shadowElevation = shadowElevation,
        borderWidth = borderWidth,
        enableLens = enableLens,
    )
}
