package com.kiyori.feature.extensions.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

@Composable
fun PackageItem(
        name: String,
        description: String,
        isImported: Boolean,
        onClick: () -> Unit,
        onToggleImport: (Boolean) -> Unit
) {
    val colors = KiyoriSemanticTone.PURPLE.resolveColors()
    KiyoriSettingsGroupCard(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onClick),
    ) {
                Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
                ) {
            // 确定性身份首字方徽章（移植自 dsh-Go PluginAvatar）
            com.kiyori.ui.components.KiyoriIdentityAvatar(
                identity = name,
                title = name,
                size = 40.dp,
            )
            
            Spacer(modifier = Modifier.width(12.dp))

            // 文本内容 - 添加右侧边距防止撞到开关
                        Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
                        ) {
                                Text(
                                        text = name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                        text = description,
                                        style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                                )
                        }

            // 开关
                        com.kiyori.ui.components.KiyoriSwitch(
                                checked = isImported,
                                onCheckedChange = onToggleImport,
                                accentColor = colors.icon,
                        )
                }
        }
}
