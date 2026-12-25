package com.kiyori.feature.files.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.feature.browser.chrome.KiyoriGroupedToolboxDrawer
import com.kiyori.feature.browser.chrome.KiyoriToolboxAction
import com.kiyori.feature.browser.chrome.KiyoriToolboxSectionGroup
import com.kiyori.feature.files.viewmodel.FileManagerViewModel

private const val FILE_TOOLBOX_SECTION_VIEW = "视图与窗口"
private const val FILE_TOOLBOX_SECTION_TRANSFER = "传输与剪贴板"
private const val FILE_TOOLBOX_SECTION_JUMP = "快捷跳转"

/** 分类页与双栏使用同一分组工具箱；每行最多 5 个图标并支持超 5 自动换行，没有双栏的页面只禁用交换窗口。 */
@Composable
internal fun FileManagerToolboxDrawer(
    manager: FileManagerViewModel,
    onDismiss: () -> Unit,
    onOpenAiDialogue: () -> Unit,
    onOpenBrowser: (() -> Unit)?,
    onHiddenFiles: () -> Unit,
    onTasks: (Boolean) -> Unit,
    onSwapPanes: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
) {
    // 保持 8 项功能角色声明顺序（与 WebSessionEntryIdentityTest 契约一致），按分组渲染到晨雾玻璃卡片。
    val actions = listOf(
        KiyoriToolboxAction(
            label = "AI 对话",
            icon = Icons.AutoMirrored.Rounded.Chat,
            role = KiyoriIconRole.AI,
            enabled = !manager.isWriting,
            sectionTitle = FILE_TOOLBOX_SECTION_JUMP,
            onClick = onOpenAiDialogue,
        ),
        KiyoriToolboxAction(
            label = "浏览器",
            icon = Icons.Rounded.Language,
            role = KiyoriIconRole.BROWSER,
            enabled = !manager.isWriting && onOpenBrowser != null,
            sectionTitle = FILE_TOOLBOX_SECTION_JUMP,
            onClick = { onOpenBrowser?.invoke() },
        ),
        KiyoriToolboxAction(
            label = "取消粘贴",
            icon = Icons.Rounded.ContentPasteOff,
            role = KiyoriIconRole.DANGER,
            enabled = manager.clipboardFiles.isNotEmpty() && !manager.isWriting,
            sectionTitle = FILE_TOOLBOX_SECTION_TRANSFER,
            onClick = manager::clearClipboard,
        ),
        KiyoriToolboxAction(
            label = "隐藏文件",
            icon = Icons.Rounded.Visibility,
            role = KiyoriIconRole.SECURITY,
            sectionTitle = FILE_TOOLBOX_SECTION_VIEW,
            onClick = onHiddenFiles,
        ),
        KiyoriToolboxAction(
            label = "交换窗口",
            icon = Icons.Rounded.SwapHoriz,
            role = KiyoriIconRole.AUTOMATION,
            enabled = !manager.isWriting && onSwapPanes != null,
            sectionTitle = FILE_TOOLBOX_SECTION_VIEW,
            onClick = { onSwapPanes?.invoke() },
        ),
        KiyoriToolboxAction(
            label = "刷新列表",
            icon = Icons.Rounded.Refresh,
            role = KiyoriIconRole.SUCCESS,
            enabled = !manager.isWriting && onRefresh != null,
            sectionTitle = FILE_TOOLBOX_SECTION_VIEW,
            onClick = { onRefresh?.invoke() },
        ),
        KiyoriToolboxAction(
            label = if (manager.transferState.running) "传输任务 · 1" else "传输任务",
            icon = Icons.Rounded.SyncAlt,
            role = KiyoriIconRole.NETWORK,
            sectionTitle = FILE_TOOLBOX_SECTION_TRANSFER,
            onClick = { onTasks(false) },
        ),
        KiyoriToolboxAction(
            label = "最近任务",
            icon = Icons.Rounded.History,
            role = KiyoriIconRole.HISTORY,
            sectionTitle = FILE_TOOLBOX_SECTION_TRANSFER,
            onClick = { onTasks(true) },
        ),
    )

    val sectionOrder = listOf(
        FILE_TOOLBOX_SECTION_VIEW,
        FILE_TOOLBOX_SECTION_TRANSFER,
        FILE_TOOLBOX_SECTION_JUMP,
    )
    KiyoriGroupedToolboxDrawer(
        title = "工具箱",
        sections = sectionOrder.map { sectionTitle ->
            KiyoriToolboxSectionGroup(
                title = sectionTitle,
                actions = actions.filter { it.sectionTitle == sectionTitle },
            )
        },
        onDismiss = onDismiss,
    )
}
