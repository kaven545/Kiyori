package com.ai.assistance.operit.ui.components

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.kiyoriFolderColors

private val folderIconNames = setOf(
    "Folder", "FolderOpen", "FolderOff", "FolderZip", "FolderCopy", "FolderSpecial",
    "CreateNewFolder", "SnippetFolder", "DriveFileMove",
)

internal fun isKiyoriFolderIcon(icon: ImageVector): Boolean =
    icon.name.substringAfterLast('.') in folderIconNames

/** 动态条目可传普通图标；仅文件夹图形统一颜色，保留调用方的禁用透明度。 */
@Composable
internal fun KiyoriFolderIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) {
    Icon(imageVector, contentDescription, modifier,
        tint = if (isKiyoriFolderIcon(imageVector)) kiyoriFolderColors().icon.copy(alpha = tint.alpha) else tint)
}
