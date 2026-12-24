package com.kiyori.design.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext

/**
 * Kiyori 统一视觉动效令牌体系（对齐 Material 3 Expressive 物理曲线与无障碍减速偏好）。
 *
 * 设计原则：
 * 1. **空间动效（Spatial）** 采用轻度过冲弹簧（页面位移、抽屉、卡片按压），传递真实物理质感；
 * 2. **效果动效（Effects）** 采用无过冲临界阻尼或标准缓动（透明度、颜色、徽章状态），保持克制清晰；
 * 3. **尊重系统动画缩放**：当用户在系统无障碍/开发者选项关闭动画（`ANIMATOR_DURATION_SCALE == 0f`）时，
 *    自动退化为瞬时或无位移淡入，绝不强制播放多余位移动画。
 */
@Immutable
object KiyoriMotion {
    /** 按压缩放、触感起始（对齐 dsh-Go AppMotion.press）。 */
    const val DURATION_PRESS_MS = 90

    /** 淡入淡出、图标交叉切换、复制成功对勾（对齐 dsh-Go AppMotion.quick）。 */
    const val DURATION_QUICK_MS = 160

    /** 小块展开收起、列表项进出、标准界面过渡（对齐 dsh-Go AppMotion.standard）。 */
    const val DURATION_STANDARD_MS = 240

    /** 思考块 / 工具行 / 可折叠行的折叠展开（对齐 dsh-Go AppMotion.collapse）。 */
    const val DURATION_COLLAPSE_MS = 280

    /** 页面级推入/推出过渡（对齐 dsh-Go AppMotion.push）。 */
    const val DURATION_PAGE_MS = 300

    /** 胶囊变形、抽屉落位、强调空间过渡（对齐 dsh-Go AppMotion.emphasized）。 */
    const val DURATION_EMPHASIZED_MS = 340

    /** 底部弹层进入与退出（对齐 dsh-Go AppMotion.sheetIn / sheetOut）。 */
    const val DURATION_SHEET_IN_MS = 380
    const val DURATION_SHEET_OUT_MS = 260

    /** 环境呼吸周期（安装进度光晕、连接中状态点，对齐 dsh-Go AppMotion.breath）。 */
    const val DURATION_BREATH_MS = 2400

    /** 兼容别名：保留既有引用并指向 dsh-Go 定标时长。 */
    const val DURATION_SHORT_MS = DURATION_QUICK_MS
    const val DURATION_MEDIUM_MS = DURATION_STANDARD_MS
    const val DURATION_LONG_MS = DURATION_EMPHASIZED_MS

    /** dsh-Go / Material 3 标准与强调贝塞尔曲线。 */
    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerateEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerateEasing: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val CollapseEasing: Easing = CubicBezierEasing(0.65f, 0f, 0.35f, 1f)
    val GlideEasing: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)
    val SheetRiseEasing: Easing = CubicBezierEasing(0.2f, 0.9f, 0.25f, 1f)

    fun <T> pressEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_PRESS_MS, easing = StandardEasing)

    fun <T> fastEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_QUICK_MS, easing = StandardEasing)

    fun <T> standardEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_STANDARD_MS, easing = StandardEasing)

    fun <T> collapseEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_COLLAPSE_MS, easing = CollapseEasing)

    fun <T> emphasizedEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_EMPHASIZED_MS, easing = EmphasizedDecelerateEasing)

    fun <T> sheetEnterSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_SHEET_IN_MS, easing = SheetRiseEasing)

    fun <T> sheetExitSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_SHEET_OUT_MS, easing = EmphasizedAccelerateEasing)

    fun <T> tactileSpringSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
        }

    fun <T> spatialSpringSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
        }

    /** 侧滑/内容切换共享轴过渡（forward = true 表示前进/展开，false 表示返回）。 */
    fun sharedHorizontalTransition(
        forward: Boolean = true,
        reducedMotion: Boolean = false,
    ): ContentTransform {
        if (reducedMotion) {
            return fadeIn(snap()) togetherWith fadeOut(snap())
        }
        val sign = if (forward) 1 else -1
        val enter =
            fadeIn(tween(DURATION_PAGE_MS, easing = EmphasizedDecelerateEasing)) +
                slideInHorizontally(tween(DURATION_PAGE_MS, easing = EmphasizedDecelerateEasing)) { width ->
                    (width * 0.08f * sign).toInt()
                }
        val exit =
            fadeOut(tween(DURATION_SHORT_MS, easing = EmphasizedAccelerateEasing)) +
                slideOutHorizontally(tween(DURATION_SHORT_MS, easing = EmphasizedAccelerateEasing)) { width ->
                    (-width * 0.06f * sign).toInt()
                }
        return enter togetherWith exit
    }

    /** 纵向柔和浮现（用于状态横幅、验证表单附加区、解锁提示卡片）。 */
    fun panelEnter(reducedMotion: Boolean = false): EnterTransition =
        if (reducedMotion) {
            fadeIn(snap())
        } else {
            fadeIn(tween(DURATION_MEDIUM_MS, easing = EmphasizedDecelerateEasing)) +
                slideInVertically(tween(DURATION_MEDIUM_MS, easing = EmphasizedDecelerateEasing)) { height ->
                    (height * 0.08f).toInt().coerceAtMost(24)
                }
        }

    fun panelExit(reducedMotion: Boolean = false): ExitTransition =
        if (reducedMotion) {
            fadeOut(snap())
        } else {
            fadeOut(tween(DURATION_SHORT_MS, easing = EmphasizedAccelerateEasing)) +
                slideOutVertically(tween(DURATION_SHORT_MS, easing = EmphasizedAccelerateEasing)) { height ->
                    -(height * 0.05f).toInt().coerceAtMost(16)
                }
        }

    /** 胶囊/徽章平滑淡入淡出 + 轻微缩放（适合授权状态、在线/离线状态切换）。 */
    fun badgeContentTransform(reducedMotion: Boolean = false): ContentTransform =
        if (reducedMotion) {
            fadeIn(snap()) togetherWith fadeOut(snap())
        } else {
            (
                fadeIn(tween(DURATION_SHORT_MS, easing = StandardEasing)) +
                    scaleIn(tween(DURATION_SHORT_MS, easing = StandardEasing), initialScale = 0.94f)
            ) togetherWith (
                fadeOut(tween(110, easing = EmphasizedAccelerateEasing)) +
                    scaleOut(tween(110, easing = EmphasizedAccelerateEasing), targetScale = 0.96f)
            )
        }

    fun isSystemReducedMotion(context: Context): Boolean =
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
}

/** 当前界面是否处于系统「减弱动效」模式。 */
val LocalKiyoriReducedMotion = staticCompositionLocalOf { false }

@Composable
fun rememberKiyoriReducedMotion(): Boolean {
    val override = LocalKiyoriReducedMotion.current
    if (override) return true
    val context = LocalContext.current
    return remember(context) { KiyoriMotion.isSystemReducedMotion(context) }
}

@Composable
fun ProvideKiyoriReducedMotion(
    reducedMotion: Boolean,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalKiyoriReducedMotion provides reducedMotion, content = content)
}

/**
 * 为卡片与主操作容器提供克制的按压物理微缩放（对齐 dsh-Go pressScale = 0.97f），
 * 不叠加手绘透明遮罩、不干扰 Material ripple，且自动遵守系统减弱动效偏好。
 */
fun Modifier.kiyoriPressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
): Modifier =
    composed {
        val reducedMotion = rememberKiyoriReducedMotion()
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (enabled && pressed && !reducedMotion) pressedScale else 1f,
            animationSpec = if (pressed) KiyoriMotion.pressEffectsSpec(reducedMotion) else KiyoriMotion.tactileSpringSpec(reducedMotion),
            label = "kiyoriPressScale",
        )
        if (scale == 1f) {
            this
        } else {
            this.graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
        }
    }
