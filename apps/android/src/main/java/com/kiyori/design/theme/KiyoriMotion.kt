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
    /** 快速微反馈（图标切换、状态徽章、按压回弹）。 */
    const val DURATION_SHORT_MS = 150

    /** 标准界面过渡（标签页切换、内联卡片展开、提示条）。 */
    const val DURATION_MEDIUM_MS = 220

    /** 强调空间过渡（抽屉滑入、认证流切换、重要状态演进）。 */
    const val DURATION_LONG_MS = 320

    /** Material 3 Expressive 标准加速与减速贝塞尔曲线。 */
    val StandardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerateEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerateEasing: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    fun <T> fastEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_SHORT_MS, easing = StandardEasing)

    fun <T> standardEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_MEDIUM_MS, easing = StandardEasing)

    fun <T> emphasizedEffectsSpec(reducedMotion: Boolean = false): FiniteAnimationSpec<T> =
        if (reducedMotion) snap() else tween(durationMillis = DURATION_LONG_MS, easing = EmphasizedDecelerateEasing)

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
            fadeIn(tween(DURATION_MEDIUM_MS, easing = EmphasizedDecelerateEasing)) +
                slideInHorizontally(tween(DURATION_MEDIUM_MS, easing = EmphasizedDecelerateEasing)) { width ->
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
 * 为卡片与主操作容器提供克制的按压物理微缩放（默认 0.982f），
 * 不叠加手绘透明遮罩、不干扰 Material ripple，且自动遵守系统减弱动效偏好。
 */
fun Modifier.kiyoriPressScale(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.982f,
): Modifier =
    composed {
        val reducedMotion = rememberKiyoriReducedMotion()
        val pressed by interactionSource.collectIsPressedAsState()
        val scale by animateFloatAsState(
            targetValue = if (enabled && pressed && !reducedMotion) pressedScale else 1f,
            animationSpec = KiyoriMotion.tactileSpringSpec(reducedMotion),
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
