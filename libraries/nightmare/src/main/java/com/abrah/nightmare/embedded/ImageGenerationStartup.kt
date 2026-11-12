package com.abrah.nightmare.embedded

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/** 初始化顺序不变，但首帧与错误反馈不能等待模型目录 IO。 */
@Composable
fun ImageGenerationStartup(initialize: suspend () -> Unit, content: @Composable () -> Unit) {
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) {
        failed = false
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
            failed = true
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (ready) content() else Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("图片生成", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
            if (failed) {
                Text("准备失败，请重试", style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { attempt++ }) { Text("重试") }
            } else {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Spacer(Modifier.height(12.dp))
                Text("正在准备图片生成…", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
