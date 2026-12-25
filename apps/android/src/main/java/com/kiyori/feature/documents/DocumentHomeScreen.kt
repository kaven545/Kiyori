package com.kiyori.feature.documents

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.ui.components.KiyoriInlineNotice

internal fun documentIcon(kind: DocumentKind?): ImageVector = when (kind) {
    DocumentKind.CODE -> Icons.Outlined.DataObject
    DocumentKind.PDF -> Icons.Outlined.PictureAsPdf
    DocumentKind.XLSX -> Icons.Outlined.TableChart
    DocumentKind.PPTX -> Icons.Outlined.Slideshow
    DocumentKind.EPUB -> Icons.AutoMirrored.Outlined.MenuBook
    else -> Icons.Outlined.Description
}

@Composable
internal fun DocumentIconButton(label: String, icon: ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
        Icon(icon, contentDescription = label)
    }
}

@Composable
internal fun DocumentFeedback(text: String, error: Boolean, onDismiss: () -> Unit) {
    KiyoriInlineNotice(
        title = text,
        tone = if (error) KiyoriSemanticTone.RED else KiyoriSemanticTone.GREEN,
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        actionLabel = "关闭",
        onAction = onDismiss,
    )
}
