package com.kiyori.app.ai.shell

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.capability.settings.navigation.KiyoriSettingsAnchor
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import kotlinx.coroutines.delay

/**
 * Highlight mode for DSH Go-style exact settings search targeting (`spot_anchor.dart` port).
 */
internal enum class KiyoriSpotHighlightMode {
    NONE,
    FLASH_ANIMATED,
    STATIC_REDUCED_MOTION,
}

/**
 * Immutable highlight timing & alpha specification for unit-testable verification.
 */
internal data class KiyoriSpotHighlightSpec(
    val mode: KiyoriSpotHighlightMode,
    val durationMs: Int,
    val peakAlpha: Float,
    val keyframeProgressAlpha: List<Pair<Float, Float>>,
)

/**
 * One-shot spot-focus state machine ported from DSH Go `spot_anchor.dart`.
 *
 * Guarantees:
 * - Each non-null [targetAnchor] assignment is claimed at most ONCE via [tryConsume].
 * - Recomposition never re-triggers scrolling or flashing for an already-consumed anchor.
 * - Null or mismatched anchors return `null` without mutating consumed state.
 * - Updating [updateTarget] to a new anchor resets the one-shot gate cleanly.
 */
internal class KiyoriSpotFocusController(
    initialTarget: KiyoriSettingsAnchor? = null,
) {
    var targetAnchor: KiyoriSettingsAnchor? by mutableStateOf(initialTarget)
        private set

    private var consumedAnchor: KiyoriSettingsAnchor? = null
    private var generation: Int = 0

    val isConsumed: Boolean
        get() = targetAnchor != null && consumedAnchor == targetAnchor

    val currentGeneration: Int
        get() = generation

    fun updateTarget(anchor: KiyoriSettingsAnchor?) {
        if (anchor != targetAnchor) {
            targetAnchor = anchor
            consumedAnchor = null
            generation++
        }
    }

    /**
     * Attempts to claim the one-shot reveal + highlight for [anchor].
     * Returns a non-null claim generation token on the first match, or `null` on mismatch,
     * null target, or subsequent recomposition calls.
     */
    fun tryConsume(anchor: KiyoriSettingsAnchor): Int? {
        val target = targetAnchor ?: return null
        if (target != anchor) return null
        if (consumedAnchor == anchor) return null
        consumedAnchor = anchor
        return generation
    }

    fun clear() {
        targetAnchor = null
        consumedAnchor = null
        generation++
    }

    companion object {
        const val ANIMATED_DURATION_MS: Int = 1600
        const val REDUCED_MOTION_DURATION_MS: Int = 1000
        const val PEAK_ALPHA: Float = 0.48f
        const val EXPAND_SETTLE_DELAY_MS: Long = 64L

        fun resolveHighlightSpec(reducedMotion: Boolean): KiyoriSpotHighlightSpec =
            if (reducedMotion) {
                KiyoriSpotHighlightSpec(
                    mode = KiyoriSpotHighlightMode.STATIC_REDUCED_MOTION,
                    durationMs = REDUCED_MOTION_DURATION_MS,
                    peakAlpha = PEAK_ALPHA,
                    keyframeProgressAlpha = listOf(
                        0f to PEAK_ALPHA,
                        1f to PEAK_ALPHA,
                    ),
                )
            } else {
                KiyoriSpotHighlightSpec(
                    mode = KiyoriSpotHighlightMode.FLASH_ANIMATED,
                    durationMs = ANIMATED_DURATION_MS,
                    peakAlpha = PEAK_ALPHA,
                    keyframeProgressAlpha = listOf(
                        0f to 0f,
                        0.25f to PEAK_ALPHA,
                        0.50f to 0f,
                        0.75f to PEAK_ALPHA,
                        1f to 0f,
                    ),
                )
            }
    }
}

internal val LocalKiyoriSpotFocusController =
    compositionLocalOf<KiyoriSpotFocusController?> { null }

/**
 * Establishes a scoped [KiyoriSpotFocusController] for a settings destination page so any
 * descendant marked with [Modifier.kiyoriSpotAnchor] can automatically expand its collapsible
 * parent, scroll into view once, and play a one-shot highlight overlay.
 */
@Composable
internal fun KiyoriSpotFocusScope(
    targetAnchor: KiyoriSettingsAnchor?,
    content: @Composable () -> Unit,
) {
    val controller = remember { KiyoriSpotFocusController(targetAnchor) }
    LaunchedEffect(targetAnchor) {
        controller.updateTarget(targetAnchor)
    }
    CompositionLocalProvider(LocalKiyoriSpotFocusController provides controller) {
        content()
    }
}

/**
 * Exact search-target reveal & one-shot highlight modifier (DSH Go `SpotAnchor` Compose port).
 *
 * Behavior when `LocalKiyoriSpotFocusController.current?.targetAnchor == anchor`:
 * 1. Invokes [onRevealExpand] (if provided) to auto-expand any collapsed parent group.
 * 2. Brings the exact target composable into viewport once via [BringIntoViewRequester].
 * 3. Paints a one-shot overlay in `drawWithContent` using `MaterialTheme.colorScheme.primaryContainer`
 *    without altering row measurement or layout size:
 *    - Standard motion: double-flash `0 -> 0.48 -> 0 -> 0.48 -> 0` over 1600ms.
 *    - Reduced motion ([rememberKiyoriReducedMotion]): steady `0.48` highlight for 1000ms.
 */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.kiyoriSpotAnchor(
    anchor: KiyoriSettingsAnchor,
    cornerRadius: Dp = 14.dp,
    onRevealExpand: (() -> Unit)? = null,
): Modifier = composed {
    val controller = LocalKiyoriSpotFocusController.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val highlightColor = MaterialTheme.colorScheme.primaryContainer
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val overlayAlpha = remember { Animatable(0f) }
    val latestOnRevealExpand by rememberUpdatedState(onRevealExpand)

    val currentTarget = controller?.targetAnchor
    LaunchedEffect(controller, currentTarget, anchor) {
        val activeController = controller ?: return@LaunchedEffect
        val claimedGeneration = activeController.tryConsume(anchor) ?: return@LaunchedEffect
        val expandAction = latestOnRevealExpand
        if (expandAction != null) {
            expandAction.invoke()
            delay(KiyoriSpotFocusController.EXPAND_SETTLE_DELAY_MS)
        }
        bringIntoViewRequester.bringIntoView()

        if (reducedMotion) {
            overlayAlpha.snapTo(KiyoriSpotFocusController.PEAK_ALPHA)
            delay(KiyoriSpotFocusController.REDUCED_MOTION_DURATION_MS.toLong())
            overlayAlpha.snapTo(0f)
        } else {
            overlayAlpha.snapTo(0f)
            overlayAlpha.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = KiyoriSpotFocusController.ANIMATED_DURATION_MS
                    0f at 0
                    KiyoriSpotFocusController.PEAK_ALPHA at 400
                    0f at 800
                    KiyoriSpotFocusController.PEAK_ALPHA at 1200
                    0f at 1600
                },
            )
        }
        // Keep generation reference meaningful for debugging and suppress unused warning.
        check(claimedGeneration >= 0)
    }

    this
        .bringIntoViewRequester(bringIntoViewRequester)
        .drawWithContent {
            drawContent()
            val alpha = overlayAlpha.value
            if (alpha > 0.001f) {
                val radiusPx = cornerRadius.toPx()
                drawRoundRect(
                    color = highlightColor.copy(alpha = alpha),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                )
            }
        }
}
