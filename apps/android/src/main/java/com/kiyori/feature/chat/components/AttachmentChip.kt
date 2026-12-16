package com.kiyori.feature.chat.components

import android.net.Uri
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AttachmentInfo
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.platform.services.core.AttachmentDelegate
import com.kiyori.ui.components.kiyoriIconColor
import java.io.File

@Composable
fun AttachmentChip(attachmentInfo: AttachmentInfo, onRemove: () -> Unit, onInsert: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val isImage = attachmentInfo.mimeType.startsWith("image/")
    val isConversationRef =
        attachmentInfo.mimeType == AttachmentDelegate.CONVERSATION_REF_MIME_TYPE ||
            attachmentInfo.filePath.startsWith(AttachmentDelegate.CONVERSATION_REF_ATTACHMENT_PREFIX)
    val icon: ImageVector = when {
        isImage -> Icons.Default.Image
        isConversationRef -> Icons.Outlined.Forum
        else -> Icons.Default.Description
    }
    val chipShape = KiyoriUiShapes.control
    val imageModel =
        remember(attachmentInfo.filePath, isImage) {
            if (isImage) {
                Uri.fromFile(File(attachmentInfo.filePath))
            } else {
                null
            }
        }

    if (isImage) {
        Box(
            modifier =
                Modifier.size(72.dp)
                    .clip(KiyoriUiShapes.control)
        ) {
            AsyncImage(
                model = imageModel,
                contentDescription = attachmentInfo.fileName,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )

            Surface(
                modifier =
                    Modifier.align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(40.dp),
                shape = KiyoriUiShapes.pill,
                color = Color.Black.copy(alpha = 0.55f),
            ) {
                IconButton(onClick = onRemove, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = localizedResources.getString(R.string.remove_attachment) + ": " + attachmentInfo.fileName,
                        modifier = Modifier.size(16.dp),
                        tint = Color.White,
                    )
                }
            }
        }
    } else {
        Surface(
            modifier =
                Modifier.heightIn(min = 40.dp)
                    .border(
                        width = 1.dp,
                        color = if (isConversationRef) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                        },
                        shape = chipShape,
                    ),
            shape = chipShape,
            color = if (isConversationRef) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = if (isConversationRef) MaterialTheme.colorScheme.primary else kiyoriIconColor(icon),
                )

                Spacer(modifier = Modifier.width(4.dp))

                Text(
                    text = attachmentInfo.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )

                Spacer(modifier = Modifier.width(2.dp))

                IconButton(onClick = onRemove, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = localizedResources.getString(R.string.remove_attachment) + ": " + attachmentInfo.fileName,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
