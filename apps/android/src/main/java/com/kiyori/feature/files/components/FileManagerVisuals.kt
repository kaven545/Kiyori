package com.kiyori.feature.files.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.ui.features.toolbox.screens.filemanager.models.*
import com.kiyori.design.theme.*
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.feature.files.models.*
import com.kiyori.feature.files.models.FileItem
import com.kiyori.feature.files.models.FileManagerFileKind
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.kiyoriIconColors

/** 白色浏览表面与彩色控件分开定义，避免中性浏览器 primary 把选择框和确认按钮染黑。 */
@Composable
internal fun FileManagerCategoryTheme(content: @Composable () -> Unit) {
    KiyoriBrowserTheme {
        val accent = KiyoriSemanticTone.BLUE.resolveColors()
        MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(
            primary = accent.icon, onPrimary = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF102A43) else Color.White,
            primaryContainer = accent.container, onPrimaryContainer = accent.icon,
            secondary = accent.icon, secondaryContainer = accent.container, onSecondaryContainer = accent.icon,
        ), content = content)
    }
}

internal fun FileManagerFileKind.iconTone(): KiyoriSemanticTone = when (this) {
    FileManagerFileKind.PARENT, FileManagerFileKind.DOCUMENT, FileManagerFileKind.TEXT, FileManagerFileKind.FILE -> KiyoriSemanticTone.BLUE
    FileManagerFileKind.FOLDER, FileManagerFileKind.PRESENTATION -> KiyoriSemanticTone.ORANGE
    FileManagerFileKind.ARCHIVE -> KiyoriSemanticTone.PURPLE
    FileManagerFileKind.IMAGE -> KiyoriSemanticTone.PURPLE
    FileManagerFileKind.AUDIO -> KiyoriSemanticTone.PINK
    FileManagerFileKind.VIDEO, FileManagerFileKind.PDF -> KiyoriSemanticTone.RED
    FileManagerFileKind.SHEET, FileManagerFileKind.PACKAGE -> KiyoriSemanticTone.GREEN
    FileManagerFileKind.CODE -> KiyoriSemanticTone.CYAN
}

/** 文件与其他入口共用功能身份；选中时前景与容器成对切换，不能再被文件夹色覆盖。 */
@Composable
fun FileManagerIconBadge(icon: ImageVector, tone: KiyoriSemanticTone, size: Dp = 40.dp, selected: Boolean = false) {
    val colors = kiyoriIconColors(icon, tone)
    Surface(
        modifier = Modifier.size(size), shape = KiyoriUiShapes.control,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else colors.container,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else colors.icon,
    ) {
        Icon(icon, null, Modifier.padding(size * if (size <= 30.dp) 0.15f else 0.24f))
    }
}

@Composable
fun FileManagerFileBadge(file: FileItem, size: Dp = 40.dp, selected: Boolean = false, thumbnailPath: String? = file.fullPath) =
    FileManagerThumbnail(file, Modifier.size(size), with(LocalDensity.current) { size.roundToPx() }, size, selected, thumbnailPath)

@Composable
internal fun FileManagerActionRow(
    title: String, subtitle: String? = null, icon: ImageVector, tone: KiyoriSemanticTone,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    Surface(onClick = onClick, enabled = enabled, color = MaterialTheme.colorScheme.surface) {
        ListItem(
            headlineContent = { Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) },
            supportingContent = subtitle?.let { { Text(it) } },
            leadingContent = { FileManagerIconBadge(icon, tone, 36.dp) },
        )
    }
}
