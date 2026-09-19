package com.ai.assistance.operit.ui.components

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.kiyori.design.theme.kiyoriFolderColors

private val folderIconNames = setOf(
    "Folder", "FolderOpen", "FolderCopy", "FolderSpecial",
    "CreateNewFolder", "SnippetFolder", "DriveFileMove",
)

internal fun isKiyoriFolderIcon(icon: ImageVector): Boolean =
    icon.name.substringAfterLast('.') in folderIconNames

/** 普通目录统一金色；FolderOff 是失败状态，必须保留调用方错误色。 */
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
