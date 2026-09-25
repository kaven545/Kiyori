package com.ai.assistance.operit.ui.features.documents

import android.view.WindowManager
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider

/** Legado ReadStyleDialog：底部 wrap-content、正文不变暗，调节时可直接观察阅读效果。 */
@Composable
internal fun DocumentNovelStyleDialog(workspace: DocumentWorkspace, onExit: () -> Unit, onDismiss: () -> Unit) {
    DocumentNovelBottomDialog(workspace, onDismiss) { DocumentNovelStyleDrawer(workspace, onExit, onDismiss) }
}

/** 阅读面板共用无暗幕底部窗口；不参与正文尺寸，也不以抽屉拖动抢占滑杆手势。 */
@Composable
internal fun DocumentNovelBottomDialog(workspace: DocumentWorkspace, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DocumentReaderDialogStyle(workspace)
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            Surface(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * .85f),
                onClick = {}, shadowElevation = androidx.compose.ui.unit.Dp(8f)) {
                Box(Modifier.navigationBarsPadding().imePadding()) {
                    content()
                }
            }
        }
    }
}
