package com.kiyori.feature.files.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.kiyoriIconColor

/**
 * 文件操作按钮组件，显示一个带有图标和文本的按钮
 * 
 * @param icon 按钮图标
 * @param text 按钮文本
 * @param onClick 点击回调函数
 */
@Composable
fun FileActionButton(icon: ImageVector, text: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick),
        color = MaterialTheme.colorScheme.surface,
        shape = KiyoriUiShapes.control,
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 图标背景
            val badgeStyle = com.kiyori.ui.components.resolveIconBadgeStyle(
                colors = com.kiyori.ui.components.kiyoriIconColors(icon),
            )
            Surface(
                modifier = Modifier.size(40.dp),
                shape = KiyoriUiShapes.control,
                color = badgeStyle.containerColor,
                border = badgeStyle.border,
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = text,
                        tint = badgeStyle.iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
