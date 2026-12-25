package com.kiyori.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion

/**
 * 底部抽屉关闭方式约定（对标 dsh-Go SheetDismissal）：
 * - [DRAG]：以拉柄和下拉/点遮罩为主，隐藏冗余右上角叉号；
 * - [BUTTON]：显式右上角关闭键为主，隐藏拉柄并禁用下滑与遮罩误触（适合编辑表单与高风险确认）；
 * - [BOTH]：兼容既有同时显示拉柄与关闭键的抽屉。
 */
internal enum class KiyoriSheetDismissal {
    DRAG,
    BUTTON,
    BOTH,
}

internal val LocalKiyoriSheetDismissal = compositionLocalOf { KiyoriSheetDismissal.BOTH }

/** 由 [KiyoriDraggableBottomDrawer] 提供，让 [KiyoriDrawerScaffold] 标题栏同步承接下拉手势，扩大触控热区至 ≥76dp。 */
internal val LocalKiyoriSheetDragModifier = compositionLocalOf<Modifier> { Modifier }

internal val LocalKiyoriSheetCanNavigateBack = compositionLocalOf { false }
internal val LocalKiyoriSheetNavigateBack = compositionLocalOf<(() -> Unit)?> { null }

/** 轻量级面板内多步导航栈（对标 dsh-Go SheetNavigator），避免子流程再弹第二层 Dialog 叠双遮罩。 */
@Stable
internal class KiyoriSheetBackStack<T : Any>(initialRoute: T) {
    private val stack = mutableStateListOf(initialRoute)
    private var lastPop = false

    val current: T get() = stack.last()
    val depth: Int get() = stack.size
    val canPop: Boolean get() = stack.size > 1
    val isPopping: Boolean get() = lastPop

    fun push(route: T) {
        lastPop = false
        stack.add(route)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        lastPop = true
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun replaceRoot(route: T) {
        lastPop = false
        stack.clear()
        stack.add(route)
    }
}

@Composable
internal fun <T : Any> rememberKiyoriSheetBackStack(initialRoute: T): KiyoriSheetBackStack<T> =
    remember(initialRoute) { KiyoriSheetBackStack(initialRoute) }

@Composable
internal fun <T : Any> KiyoriSheetNavigator(
    backStack: KiyoriSheetBackStack<T>,
    modifier: Modifier = Modifier,
    content: @Composable (route: T) -> Unit,
) {
    val reducedMotion = rememberKiyoriReducedMotion()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dir = if (rtl) -1 else 1

    BackHandler(enabled = backStack.canPop) {
        backStack.pop()
    }

    CompositionLocalProvider(
        LocalKiyoriSheetCanNavigateBack provides backStack.canPop,
        LocalKiyoriSheetNavigateBack provides { backStack.pop() },
    ) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = KiyoriMotion.spatialSpringSpec(reducedMotion)),
        ) {
            AnimatedContent(
                targetState = backStack.current,
                transitionSpec = {
                    val sign = if (backStack.isPopping) -dir else dir
                    if (reducedMotion) {
                        fadeIn(KiyoriMotion.fastEffectsSpec(true)) togetherWith
                            fadeOut(KiyoriMotion.fastEffectsSpec(true))
                    } else {
                        (slideInHorizontally(KiyoriMotion.spatialSpringSpec(false)) { it / 4 * sign } +
                            fadeIn(KiyoriMotion.fastEffectsSpec(false))) togetherWith
                            (slideOutHorizontally(KiyoriMotion.spatialSpringSpec(false)) { -it / 6 * sign } +
                                fadeOut(KiyoriMotion.fastEffectsSpec(false)))
                    }
                },
                label = "kiyoriSheetNavigator",
            ) { route ->
                content(route)
            }
        }
    }
}
