package com.kiyori.feature.toolbox.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.kiyori.ui.components.KiyoriDraggableBottomDrawer
import com.kiyori.ui.components.resolveKiyoriBottomDrawerPartialFraction

/**
 * 同窗口底部抽屉宿主控制器：让音乐页内的全部底部抽屉在同一个 Window 图层内挂载与退场，
 * 避免在全屏 Music Dialog 之上再嵌套第二层 Android Dialog Window 导致唤起/回退时窗口焦点切换与闪烁。
 */
internal class MusicOverlaySheetController {
    internal class SheetEntry(
        val token: Any,
        val instanceId: Long,
        partialVisibleFraction: Float?,
        gesturesEnabled: Boolean,
        var onDismiss: () -> Unit,
        var onBackIntercept: (() -> Boolean)?,
        content: @Composable ColumnScope.(close: () -> Unit, closeThen: (() -> Unit) -> Unit) -> Unit,
    ) {
        var partialVisibleFraction by mutableStateOf(partialVisibleFraction)
        var gesturesEnabled by mutableStateOf(gesturesEnabled)
        var content by mutableStateOf(content)
    }

    private var nextInstanceId = 1L
    private val entries = mutableStateListOf<SheetEntry>()
    private var pendingAfterDismiss: (() -> Unit)? = null

    /** 当前正在显示的顶层抽屉（含退场动画期间保留的实例）。 */
    var activeEntry by mutableStateOf<SheetEntry?>(null)
        private set

    /** 驱动共享三态抽屉进退场动画的可见态。 */
    var isVisible by mutableStateOf(false)
        private set

    val hasActiveSheet: Boolean
        get() = activeEntry != null

    fun attachOrUpdate(
        token: Any,
        partialVisibleFraction: Float?,
        gesturesEnabled: Boolean,
        onDismiss: () -> Unit,
        onBackIntercept: (() -> Boolean)?,
        content: @Composable ColumnScope.(close: () -> Unit, closeThen: (() -> Unit) -> Unit) -> Unit,
    ) {
        val existing = entries.firstOrNull { it.token === token }
        if (existing != null) {
            existing.partialVisibleFraction = partialVisibleFraction
            existing.gesturesEnabled = gesturesEnabled
            existing.onDismiss = onDismiss
            existing.onBackIntercept = onBackIntercept
            existing.content = content
        } else {
            val created = SheetEntry(
                token = token,
                instanceId = nextInstanceId++,
                partialVisibleFraction = partialVisibleFraction,
                gesturesEnabled = gesturesEnabled,
                onDismiss = onDismiss,
                onBackIntercept = onBackIntercept,
                content = content,
            )
            entries.add(created)
            activeEntry = created
            isVisible = true
        }
    }

    fun detach(token: Any) {
        val removed = entries.removeAll { it.token === token }
        if (!removed) return
        if (activeEntry?.token === token) {
            val next = entries.lastOrNull()
            activeEntry = next
            isVisible = next != null
        }
    }

    /** 触发平滑退场动画；可在完全收起后再执行下一个动作（例如打开评论/下载/弹窗），避免双层冲突闪烁。 */
    fun requestClose(afterDismiss: (() -> Unit)? = null) {
        if (activeEntry == null) {
            afterDismiss?.invoke()
            return
        }
        if (afterDismiss != null) {
            pendingAfterDismiss = afterDismiss
        }
        isVisible = false
    }

    /** 系统返回键优先交给当前抽屉内部子页拦截，其次平滑收起抽屉。 */
    fun handleBack(): Boolean {
        val current = activeEntry ?: return false
        if (!isVisible) return true
        if (current.onBackIntercept?.invoke() == true) return true
        requestClose()
        return true
    }

    /** 共享抽屉完成 Hidden 动画后卸载调用方状态，并执行排队的后续动作。 */
    fun notifyHidden(instanceId: Long) {
        val current = activeEntry ?: return
        if (current.instanceId != instanceId || isVisible) return
        val dismiss = current.onDismiss
        val followUp = pendingAfterDismiss
        pendingAfterDismiss = null
        entries.removeAll { it.instanceId == instanceId }
        val remaining = entries.lastOrNull()
        activeEntry = remaining
        isVisible = remaining != null
        dismiss()
        followUp?.invoke()
    }
}

internal val LocalMusicOverlaySheetHost = staticCompositionLocalOf<MusicOverlaySheetController?> { null }

/** 音乐页同窗口底部抽屉覆盖层：与浏览器/媒体工作台一致，零嵌套 Dialog，零回退闪烁。 */
@Composable
internal fun MusicOverlaySheetHost(
    controller: MusicOverlaySheetController,
    modifier: Modifier = Modifier,
) {
    val entry = controller.activeEntry ?: return
    BackHandler(enabled = true) { controller.handleBack() }
    key(entry.instanceId) {
        BoxWithConstraints(modifier = modifier.fillMaxSize()) {
            val partial = entry.partialVisibleFraction ?: resolveKiyoriBottomDrawerPartialFraction(
                widthDp = maxWidth.value,
                heightDp = maxHeight.value,
            )
            KiyoriDraggableBottomDrawer(
                isVisible = controller.isVisible,
                partialVisibleFraction = partial,
                onDismissRequest = { controller.requestClose() },
                onHidden = { controller.notifyHidden(entry.instanceId) },
                gesturesEnabled = entry.gesturesEnabled,
            ) {
                val close = remember(controller) { { controller.requestClose() } }
                val closeThen = remember(controller) { { action: () -> Unit -> controller.requestClose(action) } }
                entry.content(this, close, closeThen)
            }
        }
    }
}

/** 供底层页面在抽屉可见时屏蔽无障碍焦点穿透。 */
internal fun Modifier.musicSheetBackgroundSemantics(hasSheet: Boolean): Modifier =
    if (hasSheet) this.clearAndSetSemantics {} else this
