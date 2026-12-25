package com.kiyori.feature.floating.ui.ball

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.floating.FloatContext
import com.kiyori.feature.floating.FloatingMode

/**
 * 显示结果的悬浮组件
 * 目前只显示一个简单的"你好"气泡
 */
@Composable
fun FloatingResultDisplay(floatContext: FloatContext) {
    // 获取最后一条消息的内容
    val lastMessage = floatContext.messages.lastOrNull()
    val displayText = if (lastMessage != null && lastMessage.sender == "ai") {
        lastMessage.content
    } else {
        stringResource(R.string.floating_hello)
    }

    Box(
        modifier = Modifier.clickable {
            // 点击切回球模式
            floatContext.onModeChange(FloatingMode.BALL)
        },
        contentAlignment = Alignment.Center
    ) {
        com.kiyori.ui.components.KiyoriGlassCard(
            tier = com.kiyori.design.theme.KiyoriSurfaceTier.CHROME,
            cornerRadius = 16.dp,
        ) {
            Text(
                text = displayText,
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}
