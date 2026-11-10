package com.kiyori.feature.toolbox.screens.ffmpegtoolbox

import android.content.ClipData
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.FFmpegResultData
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.ui.components.ToolboxSection
import com.kiyori.ui.components.ToolboxTextOutput
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.KiyoriCompactTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalResources

@Composable
fun FFmpegToolboxScreen(navController: NavController) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val state: FFmpegWorkbenchViewModel = viewModel {
        val handler = AIToolHandler.getInstance(context.applicationContext)
        FFmpegWorkbenchViewModel { tool -> withContext(Dispatchers.IO) { handler.executeTool(tool) } }
    }
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var templates by rememberSaveable { mutableStateOf(false) }
    var help by rememberSaveable { mutableStateOf(false) }
    var operation by rememberSaveable { mutableStateOf(MediaOperation.COMPRESS) }
    var input by rememberSaveable { mutableStateOf("") }
    var outputPath by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf("0") }
    var duration by rememberSaveable { mutableStateOf("10") }
    var builderError by remember { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(state.command.isNotBlank()) }
    val commands = listOf(
        // 产品运行时的合格 H.264 编码器是 libopenh264；x264/CRF/preset 不在制品合同中。
        CommandTemplate(stringResource(R.string.ffmpeg_video_conversion), stringResource(R.string.ffmpeg_video_conversion_desc), "-i input.mp4 -c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -c:a aac output.mp4"),
        CommandTemplate(stringResource(R.string.ffmpeg_video_compression), stringResource(R.string.ffmpeg_video_compression_desc), "-i input.mp4 -vf scale=1280:-2 -c:v libopenh264 -profile:v constrained_baseline -pix_fmt yuv420p -b:v 2M -c:a aac -b:a 128k output.mp4"),
        CommandTemplate(stringResource(R.string.ffmpeg_video_trim), stringResource(R.string.ffmpeg_video_trim_desc), "-ss 00:00:30 -i input.mp4 -t 00:00:10 -c copy output.mp4"),
        CommandTemplate(stringResource(R.string.ffmpeg_extract_audio), stringResource(R.string.ffmpeg_extract_audio_desc), "-i input.mp4 -vn -c:a aac output.m4a"),
        CommandTemplate(stringResource(R.string.ffmpeg_create_gif), stringResource(R.string.ffmpeg_create_gif_desc), "-i input.mp4 -vf \"fps=10,scale=320:-1:flags=lanczos\" output.gif"),
    )
    Box(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = com.kiyori.design.theme.KiyoriLayoutTokens.formMaxWidth).fillMaxWidth()
            .verticalScroll(rememberScrollState()).padding(com.kiyori.design.theme.KiyoriLayoutTokens.pagePadding),
            verticalArrangement = Arrangement.spacedBy(com.kiyori.design.theme.KiyoriLayoutTokens.sectionGap)) {
            Text(stringResource(R.string.tool_ffmpeg_toolbox_desc), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ToolboxSection("常用任务", Icons.Outlined.VideoSettings) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MediaOperation.entries.forEach { item -> FilterChip(selected = operation == item, enabled = !state.busy,
                        onClick = { operation = item; builderError = null }, label = { Text(item.title) }) }
                }
                KiyoriCompactTextField(input, { input = it }, label = { Text("输入文件") }, singleLine = true, enabled = !state.busy,
                    placeholder = { Text("/storage/emulated/0/Download/input.mp4") })
                KiyoriCompactTextField(outputPath, { outputPath = it }, label = { Text("输出文件 · .${operation.extension}") }, singleLine = true, enabled = !state.busy)
                if (operation == MediaOperation.TRIM) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KiyoriCompactTextField(start, { start = it }, Modifier.weight(1f), label = { Text("起点 / 秒") }, singleLine = true, enabled = !state.busy)
                        KiyoriCompactTextField(duration, { duration = it }, Modifier.weight(1f), label = { Text("时长 / 秒") }, singleLine = true, enabled = !state.busy)
                    }
                }
                Text("先生成并检查命令，再执行。输入与输出应是当前工具有权限访问的文件；已有输出不会被覆盖。", style = MaterialTheme.typography.bodySmall)
                FilledTonalButton(onClick = {
                    try { state.command = buildMediaCommand(operation, input, outputPath, start, duration); builderError = null; advanced = true }
                    catch (error: IllegalArgumentException) { builderError = error.message }
                }, enabled = !state.busy && input.isNotBlank() && outputPath.isNotBlank()) { Text("生成处理命令") }
                builderError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "收起命令编辑" else "高级命令与模板") }
            }
            if (advanced) {
            ToolboxSection(stringResource(R.string.ffmpeg_command), Icons.Outlined.Terminal) {
                KiyoriCompactTextField(state.command, { state.command = it }, Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.ffmpeg_input_placeholder)) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    minLines = 3, maxLines = 6, enabled = !state.busy)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { focus.clearFocus(); state.runCommand() }, enabled = !state.busy && state.command.isNotBlank(), shape = KiyoriUiShapes.control) {
                        Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (state.busy) R.string.ffmpeg_processing else R.string.execute_command))
                    }
                    OutlinedButton(onClick = { templates = !templates }, enabled = !state.busy, shape = KiyoriUiShapes.control) {
                        Text(stringResource(R.string.common_command_templates))
                    }
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (templates) ToolboxSection(stringResource(R.string.common_command_templates), Icons.Outlined.Code) {
                commands.forEach { template -> TemplateItem(template, enabled = !state.busy) { state.command = template.command; templates = false } }
                Text(stringResource(R.string.ffmpeg_template_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            }
            state.result?.let { result ->
                ToolboxSection(stringResource(if (result.success) R.string.ffmpeg_command_success else R.string.ffmpeg_command_failed),
                    if (result.success) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline) {
                    val output = (result.result as? FFmpegResultData)?.let {
                        "${localizedResources.getString(R.string.ffmpeg_return_code, it.returnCode.toString())}\n" +
                            "${localizedResources.getString(R.string.ffmpeg_processing_time, it.duration.toString())}\n${it.output}"
                    } ?: result.result.toString()
                    if (!result.success) Text(result.error.orEmpty(), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall)
                    ToolboxTextOutput(output)
                    TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("FFmpeg", listOfNotNull(result.error, output).joinToString("\n")))) } }) {
                        Icon(Icons.Outlined.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(stringResource(R.string.copy))
                    }
                }
            }
            ToolboxSection {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { help = !help }) {
                        Text(stringResource(R.string.ffmpeg_help))
                        Icon(if (help) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
                    }
                    TextButton(onClick = state::inspectRuntime, enabled = !state.busy) { Text(stringResource(R.string.ffmpeg_view_more_info)) }
                }
                if (help) {
                    Text(stringResource(R.string.ffmpeg_description), style = MaterialTheme.typography.bodySmall)
                    listOf(R.string.ffmpeg_param_input, R.string.ffmpeg_param_video_codec, R.string.ffmpeg_param_audio_codec,
                        R.string.ffmpeg_param_video_bitrate, R.string.ffmpeg_param_audio_bitrate, R.string.ffmpeg_param_resolution,
                        R.string.ffmpeg_param_framerate).forEach { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

@Composable
internal fun TemplateItem(template: CommandTemplate, enabled: Boolean = true, onSelect: () -> Unit) {
    Surface(onClick = onSelect, enabled = enabled, shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(template.name, style = MaterialTheme.typography.titleSmall)
            Text(template.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(template.command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

internal data class CommandTemplate(val name: String, val description: String, val command: String)
