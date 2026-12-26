package com.kiyori.ui.components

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

/**
 * 普通目录默认走统一功能配色（并随全局 [com.kiyori.design.theme.KiyoriFeatureIconColorMode] 联动）；
 * 当调用方（例如 [KiyoriSettingsIconBadge] 或告警态）显式传入 [tint] 时，严格尊重调用方着色，不再劫持覆盖。
 */
@Composable
internal fun KiyoriFolderIcon(
    imageVector: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
) {
    val resolvedTint = when {
        tint != Color.Unspecified -> tint
        isKiyoriFolderIcon(imageVector) -> kiyoriResolvedFeatureIconColors(kiyoriIconColors(imageVector)).icon
        else -> LocalContentColor.current
    }
    Icon(imageVector, contentDescription, modifier, tint = resolvedTint)
}
