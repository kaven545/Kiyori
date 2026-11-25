package com.abrah.nightmare.embedded

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/** 初始化顺序不变，但首帧与错误反馈不能等待模型目录 IO。 */
@Composable
fun ImageGenerationStartup(initialize: suspend () -> Unit, content: @Composable () -> Unit) {
    var ready by remember { mutableStateOf(false) }
    var failedMessage by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failedMessage = null
        // 先提交 loading 帧，避免 VM/目录初始化占用首帧预算。
        withFrameNanos { }
        withFrameNanos { }
        try {
            initialize()
            ready = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.e("ImageGenerationStartup", "Image generation initialization failed", error)
            failedMessage = error.message?.take(180)?.takeIf { it.isNotBlank() } ?: "初始化未能完成，请重试"
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (ready) content() else Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text("图片生成", style = MaterialTheme.typography.titleLarge)
            val err = failedMessage
            if (err != null) {
                Icon(
                    Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(32.dp),
                )
                Text("准备失败", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                Text(
                    err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                FilledTonalButton(onClick = { attempt++ }) { Text("重新准备") }
            } else {
                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                Text("正在准备图片生成…", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
