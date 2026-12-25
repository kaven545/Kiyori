package com.kiyori.feature.toolbox.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.chat.components.part.CustomXmlRenderer
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.stream.asStream
import com.kiyori.ui.common.markdown.StreamMarkdownRenderer
import com.kiyori.ui.components.KiyoriStatusBadge
import com.kiyori.ui.components.ToolboxForm
import com.kiyori.ui.components.ToolboxSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.first

private const val TAG = "StreamMarkdownDemo"

/** 流式Markdown演示屏幕 展示流式渲染的效果，包括字节一个一个发送时的表现和发送间隔控制 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StreamMarkdownDemoScreen(onBackClick: () -> Unit = {}) {
    // 状态
    var isStreaming by remember { mutableStateOf(false) }
    var speedFactor by remember { mutableFloatStateOf(1.0f) }
    var hasStarted by remember { mutableStateOf(false) }
    var processedChars by remember { mutableIntStateOf(0) }

    // 用于重置渲染器的键
    var streamKey by remember { mutableIntStateOf(0) }

    // 为渲染器创建通道和流，使用key确保重置时能重新创建
    val (channel, markdownStream) =
            remember(streamKey) {
                AppLogger.d(TAG, "创建新的Channel和Stream实例 (key=$streamKey)")
                val ch = Channel<Char>(Channel.UNLIMITED)
                val stream = ch.consumeAsFlow().asStream()
                ch to stream
            }

    // 缓存渲染器和事件处理器，防止不必要的重组
    val customXmlRenderer = remember { CustomXmlRenderer() }
    val linkClickHandler = remember<(String) -> Unit> { { /* 处理链接点击 */ } }

    // 在Composable销毁或streamKey改变时关闭通道以防泄漏
    DisposableEffect(streamKey) {
        onDispose {
            AppLogger.d(TAG, "关闭Channel (key=$streamKey)")
            channel.close()
        }
    }

    // 模拟的Markdown内容
    val fullMarkdownContent = stringResource(R.string.demo_complete_message)
    val totalChars = fullMarkdownContent.length

    // 以 streamKey 为生命周期发送字符；暂停时挂起等待继续，绝不提前关闭 Channel。
    LaunchedEffect(streamKey, fullMarkdownContent) {
        processedChars = 0
        try {
            for (char in fullMarkdownContent) {
                if (!isStreaming) {
                    snapshotFlow { isStreaming }.first { it }
                }
                hasStarted = true
                channel.send(char)
                processedChars++
                val delayMillis = (10f / speedFactor.coerceAtLeast(0.5f)).toLong().coerceAtLeast(1L)
                delay(delayMillis)
            }
            AppLogger.d(TAG, "流传输完成，关闭Channel")
            channel.close()
            isStreaming = false
        } catch (e: CancellationException) {
            AppLogger.d(TAG, "流传输被取消")
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "流传输异常", e)
            isStreaming = false
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ToolboxForm {
            ToolboxSection(
                title = stringResource(R.string.stream_markdown_demo_title),
                icon = Icons.Outlined.Tune,
                trailing = {
                    KiyoriStatusBadge(
                        label = "$processedChars / $totalChars",
                        containerColor = if (isStreaming) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = if (isStreaming) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            ) {
                ControlPanel(
                    isStreaming = isStreaming,
                    hasStarted = hasStarted,
                    onStreamToggle = {
                        if (!isStreaming && processedChars >= totalChars && totalChars > 0) {
                            processedChars = 0
                            hasStarted = true
                            streamKey++
                            isStreaming = true
                        } else {
                            if (!isStreaming) hasStarted = true
                            isStreaming = !isStreaming
                        }
                    },
                    onReset = {
                        isStreaming = false
                        hasStarted = false
                        processedChars = 0
                        streamKey++
                    },
                    speedFactor = speedFactor,
                    onSpeedChange = { speedFactor = it },
                )
            }

            ToolboxSection(
                title = stringResource(R.string.stream_markdown_rendering),
                icon = Icons.Outlined.Description,
            ) {
                StreamMarkdownRenderer(
                    markdownStream = markdownStream,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    onLinkClick = linkClickHandler,
                    xmlRenderer = customXmlRenderer,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ControlPanel(
    isStreaming: Boolean,
    hasStarted: Boolean,
    onStreamToggle: () -> Unit,
    onReset: () -> Unit,
    speedFactor: Float,
    onSpeedChange: (Float) -> Unit
) {
    val currentLocale = LocalConfiguration.current.locales[0]

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onStreamToggle,
                shape = KiyoriUiShapes.control,
            ) {
                Icon(
                    if (isStreaming) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isStreaming) stringResource(R.string.stream_markdown_pause) else if (hasStarted) stringResource(R.string.stream_markdown_resume) else stringResource(R.string.stream_markdown_start))
            }
            OutlinedButton(
                onClick = onReset,
                shape = KiyoriUiShapes.control,
            ) {
                Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.stream_markdown_reset))
            }
        }
        Text(stringResource(R.string.stream_markdown_speed, String.format(currentLocale, "%.1f", speedFactor)), style = MaterialTheme.typography.bodyMedium)
        com.kiyori.ui.components.KiyoriSlider(
            value = speedFactor,
            onValueChange = onSpeedChange,
            valueRange = 0.5f..80f,
            steps = 18,
        )
    }
}

@Preview
@Composable
fun StreamMarkdownDemoScreenPreview() {
    val staticContent = """
        # 静态Markdown演示
        
        这是一个**静态**的Markdown渲染示例。
        
        * 列表项1
        * 列表项2
        
        [点击这个链接](https://www.example.com)
        
        ```kotlin
        fun main() {
            println("Hello, World!")
        }
        ```
    """.trimIndent()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(stringResource(R.string.stream_markdown_demo_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(16.dp))

        HorizontalDivider()
        Spacer(modifier = Modifier.height(16.dp))

        Text(stringResource(R.string.stream_markdown_static_render), style = MaterialTheme.typography.titleMedium)
        Spacer(modifier = Modifier.height(8.dp))
        val context = LocalContext.current
        StreamMarkdownRenderer(
            content = staticContent,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onLinkClick = { url ->
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                context.startActivity(intent)
            }
        )
    }
}
