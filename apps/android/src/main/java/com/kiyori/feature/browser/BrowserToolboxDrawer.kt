package com.kiyori.feature.browser

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AddToHomeScreen
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.Composable
import com.kiyori.app.ai.components.LocalKiyoriOpenBrowserPasswords
import com.kiyori.app.ai.components.LocalKiyoriOpenFileManager
import com.kiyori.design.theme.KiyoriIconRole
import com.kiyori.feature.browser.chrome.KiyoriToolboxAction
import com.kiyori.feature.browser.chrome.KiyoriToolboxDrawer
import com.kiyori.ui.common.icons.KiyoriActionIcons

@Composable
internal fun BrowserToolboxDrawer(
    onDismiss: () -> Unit,
    onOpenAiDialogue: () -> Unit,
    pageTools: BrowserPageTools,
    onImageMode: () -> Unit,
    onToggleTheme: () -> Unit,
    dark: Boolean,
    onSharePage: (() -> Unit)? = null,
    onCopyUrl: (() -> Unit)? = null,
) {
    val openFiles = LocalKiyoriOpenFileManager.current
    val openPasswords = LocalKiyoriOpenBrowserPasswords.current
    KiyoriToolboxDrawer(onDismiss = onDismiss, actions = listOf(
        KiyoriToolboxAction("AI对话", Icons.AutoMirrored.Outlined.Chat, KiyoriIconRole.AI, onClick = onOpenAiDialogue),
        KiyoriToolboxAction("文件管理", Icons.Outlined.Folder, KiyoriIconRole.FOLDER, openFiles != null, onClick = { openFiles?.invoke() }),
        KiyoriToolboxAction("阅读模式", KiyoriActionIcons.reader, KiyoriIconRole.READING, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.READER) }),
        KiyoriToolboxAction("无图模式", Icons.Outlined.HideImage, KiyoriIconRole.READING, onClick = onImageMode),
        KiyoriToolboxAction(if (dark) "日间模式" else "夜间模式", if (dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, KiyoriIconRole.READING, onClick = onToggleTheme),
        KiyoriToolboxAction("密码管理", Icons.Outlined.Key, KiyoriIconRole.SECURITY, openPasswords != null, onClick = { openPasswords?.invoke() }),
        KiyoriToolboxAction("网页翻译", Icons.Outlined.Translate, KiyoriIconRole.READING, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.TRANSLATE) }),
        KiyoriToolboxAction("网页朗读", Icons.Outlined.RecordVoiceOver, KiyoriIconRole.AUDIO, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.SPEAK) }),
        KiyoriToolboxAction("页内查找", Icons.Outlined.FindInPage, KiyoriIconRole.BROWSER, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.FIND) }),
        KiyoriToolboxAction("控制台", Icons.Outlined.Terminal, KiyoriIconRole.TOOLS, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.CONSOLE) }),
        KiyoriToolboxAction("保存网页", Icons.Outlined.SaveAlt, KiyoriIconRole.DOWNLOAD, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.SAVE_ARCHIVE) }),
        KiyoriToolboxAction("保存PDF", Icons.Outlined.PictureAsPdf, KiyoriIconRole.DANGER, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.PDF) }),
        KiyoriToolboxAction("添加桌面", Icons.AutoMirrored.Outlined.AddToHomeScreen, KiyoriIconRole.ACCOUNT, pageTools.hasPage, onClick = { pageTools.open(BrowserPageTool.SHORTCUT) }),
        KiyoriToolboxAction("分享网页", Icons.Outlined.Share, KiyoriIconRole.LINK, pageTools.hasPage && onSharePage != null, onClick = { onSharePage?.invoke() }),
        KiyoriToolboxAction("复制链接", Icons.Outlined.ContentCopy, KiyoriIconRole.LINK, pageTools.hasPage && onCopyUrl != null, onClick = { onCopyUrl?.invoke() }),
    ))
}
