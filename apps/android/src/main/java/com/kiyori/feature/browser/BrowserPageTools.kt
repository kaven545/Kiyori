package com.kiyori.feature.browser

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon as AndroidIcon
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FindInPage
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.net.toUri
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriBrowserTheme
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTier
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriTextStyles
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.kiyoriPressScale
import com.kiyori.design.theme.resolveColors
import com.kiyori.runtime.browser.browser.BrowserConsoleEntry
import com.kiyori.runtime.browser.browser.WebSessionWebViewHost
import com.kiyori.ui.components.KiyoriGlassCard
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSheetIconButton
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

internal enum class BrowserPageTool { READER, SPEAK, FIND, SAVE_ARCHIVE, PDF, SHORTCUT, TRANSLATE, CONSOLE }

/** 工具只操作宿主已持有的活动 WebView；不建立第二个页面、会话或页面导航状态。 */
@Stable
internal class BrowserPageTools(val host: WebSessionWebViewHost) {
    var selected by mutableStateOf<BrowserPageTool?>(null)
    var documentKey by mutableStateOf("")
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    val hasPage: Boolean get() = host.currentWebView() != null
    fun open(tool: BrowserPageTool) { if (hasPage) selected = tool }
}

@Composable
internal fun rememberBrowserPageTools(host: WebSessionWebViewHost, sessionId: String?, token: String?, url: String, title: String): BrowserPageTools {
    val tools = remember(host) { BrowserPageTools(host) }
    // 地址/文档变化立即使已捕获操作过期；异步结果不得落到后来导航的新网页上。
    SideEffect {
        val key = "$sessionId\n$token\n$url"
        if (tools.documentKey != key) tools.selected = null
        tools.documentKey = key; tools.url = url; tools.title = title
    }
    return tools
}

@Composable
internal fun BrowserPageToolsUi(tools: BrowserPageTools, consoleEntries: List<BrowserConsoleEntry> = emptyList()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarFeedback = rememberKiyoriSnackbarFeedback()
    var pendingArchive by remember { mutableStateOf<Pair<WebView, String>?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun notify(message: String) { snackbarFeedback.show(message) }
    val saveArchive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("multipart/related")) { target ->
        val pending = pendingArchive
        pendingArchive = null
        if (target != null && pending != null) {
            if (!tools.host.isAssignedTo(pending.first) || tools.documentKey != pending.second) {
                notify("网页已变化，请重新选择保存网页")
            } else {
                saving = true
                scope.launch {
                    var temporary: File? = null
                    try {
                        val archive = File.createTempFile("browser-archive-", ".mht", context.cacheDir)
                        temporary = archive
                        val saved = suspendCancellableCoroutine<String?> { continuation ->
                            pending.first.saveWebArchive(archive.absolutePath, false) { path ->
                                // 离页取消后 WebView 仍可能完成写入；晚到回调也负责清理，避免缓存残留。
                                if (continuation.isActive) continuation.resume(path) else archive.delete()
                            }
                        }
                        check(saved != null && tools.host.isAssignedTo(pending.first) && tools.documentKey == pending.second) { "网页已变化或保存失败" }
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(target, "wt")?.use { output -> archive.inputStream().use { it.copyTo(output) } }
                                ?: error("无法写入所选位置")
                        }
                        notify("网页已保存为 MHTML")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        com.kiyori.platform.util.AppLogger.w("BrowserPageTools", "Archive export failed", error)
                        notify("网页保存失败，请检查保存位置")
                    } finally {
                        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { temporary?.delete() }
                        saving = false
                    }
                }
            }
        }
    }
    val selected = tools.selected
    val documentKey = tools.documentKey
    val webView = tools.host.currentWebView()
    LaunchedEffect(selected, documentKey) {
        if (webView == null) return@LaunchedEffect
        try {
            when (selected) {
                BrowserPageTool.SAVE_ARCHIVE -> {
                    tools.selected = null
                    if (saving || pendingArchive != null) notify("已有网页保存任务")
                    else { pendingArchive = webView to documentKey; saveArchive.launch("网页-${System.currentTimeMillis()}.mht") }
                }
                BrowserPageTool.PDF -> {
                    tools.selected = null
                    val name = tools.title.ifBlank { "网页" }.take(100)
                    val printer = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                    printer.print(name, webView.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
                }
                BrowserPageTool.SHORTCUT -> {
                    tools.selected = null
                    val url = tools.url
                    val title = tools.title
                    val uri = url.toUri()
                    check(uri.scheme in listOf("http", "https")) { "当前页面不能添加桌面" }
                    // 冻结当前文档字段后执行系统 Binder 调用，避免阻塞 Compose 主线程。
                    val accepted = withContext(Dispatchers.IO) {
                        val manager = context.getSystemService(ShortcutManager::class.java)
                        check(manager.isRequestPinShortcutSupported) { "当前桌面不支持添加快捷方式" }
                        val intent = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
                            .setAction(Intent.ACTION_VIEW).setData(uri)
                        val id = MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }
                        val shortcut = ShortcutInfo.Builder(context, "web-$id").setShortLabel(title.ifBlank { uri.host ?: "网页" }.take(40))
                            .setIntent(intent).setIcon(AndroidIcon.createWithResource(context, R.drawable.ic_kiyori_browser_bottom_home)).build()
                        manager.requestPinShortcut(shortcut, null)
                    }
                    if (!accepted) notify("桌面未接受快捷方式请求")
                }
                else -> Unit
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            tools.selected = null
            com.kiyori.platform.util.AppLogger.w("BrowserPageTools", "Page action failed", error)
            notify(error.message ?: "当前网页操作无法完成")
        }
    }
    if (selected == BrowserPageTool.FIND && webView != null) BrowserFindDialog(webView, documentKey, onDismiss = { tools.selected = null })
    if (selected == BrowserPageTool.TRANSLATE && webView != null) BrowserTranslationUi(tools, webView, documentKey)
    if (selected == BrowserPageTool.CONSOLE && webView != null) {
        BrowserConsoleSheet(tools, webView, documentKey, consoleEntries, onDismiss = { tools.selected = null })
    }
    // 阅读与朗读共用同一份正文提取与同一个整页版式；朗读只是进入时直接开始播报。
    if ((selected == BrowserPageTool.READER || selected == BrowserPageTool.SPEAK) && webView != null) {
        BrowserReaderScreen(
            webView = webView,
            documentKey = documentKey,
            tools = tools,
            startSpeaking = selected == BrowserPageTool.SPEAK,
            onDismiss = { tools.selected = null },
        )
    }
    if (snackbarFeedback.hostState.currentSnackbarData != null) {
        Popup(alignment = Alignment.BottomCenter) {
            SnackbarHost(
                hostState = snackbarFeedback.hostState,
                modifier = Modifier.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun BrowserFindDialog(webView: WebView, documentKey: String, onDismiss: () -> Unit) {
    var query by remember(documentKey) { mutableStateOf("") }
    var matches by remember(documentKey) { mutableStateOf("输入要查找的文字") }
    var matchCount by remember(documentKey) { mutableIntStateOf(0) }
    var finding by remember(documentKey) { mutableStateOf(false) }
    val latestQuery by rememberUpdatedState(query)
    DisposableEffect(webView, documentKey) {
        webView.setFindListener { active, count, done ->
            if (done && latestQuery.isNotBlank()) {
                finding = false
                matchCount = count
                matches = if (count == 0) "没有匹配项" else "${active + 1} / $count"
            }
        }
        onDispose { webView.setFindListener(null); webView.clearMatches() }
    }
    LaunchedEffect(query) {
        matchCount = 0
        if (query.isBlank()) {
            finding = false
            webView.clearMatches()
            matches = "输入要查找的文字"
        } else {
            finding = true
            matches = "正在查找…"
            kotlinx.coroutines.delay(150)
            webView.findAllAsync(query)
        }
    }
    // 悬浮晨雾查找条停靠在底部输入法上方，不遮挡网页正文的高亮匹配结果。
    Popup(
        alignment = Alignment.BottomCenter,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
        ),
    ) {
        KiyoriBrowserTheme {
            val mist = kiyoriMistBackdropColors()
            val canStep = !finding && matchCount > 0 && query.isNotBlank()
            val noMatch = !finding && matchCount == 0 && query.isNotBlank()
            val matchBadgeColors = when {
                noMatch -> KiyoriSemanticTone.RED.resolveColors()
                matchCount > 0 -> KiyoriSemanticTone.BLUE.resolveColors()
                else -> null
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                KiyoriGlassCard(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 560.dp),
                    tier = KiyoriSurfaceTier.SHEET,
                    cornerRadius = 20.dp,
                    containerColor = mist.sheetFallbackFill,
                    borderColor = mist.sheetHairline,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            KiyoriSearchField(
                                value = query,
                                onValueChange = { query = it },
                                modifier = Modifier.weight(1f),
                                placeholder = "输入要查找的文字",
                                leadingIcon = { Icon(Icons.Outlined.Search, null, Modifier.size(18.dp)) },
                                trailingIcon = {
                                    if (query.isNotBlank()) {
                                        IconButton(
                                            onClick = { query = "" },
                                            modifier = Modifier.size(48.dp),
                                        ) {
                                            Icon(Icons.Outlined.Close, stringResource(R.string.clear), Modifier.size(18.dp))
                                        }
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { if (canStep) webView.findNext(true) },
                                ),
                            )
                            KiyoriSheetIconButton(
                                icon = Icons.Outlined.Close,
                                contentDescription = "关闭",
                                modifier = Modifier.size(48.dp),
                                onClick = onDismiss,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.FindInPage,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = matchBadgeColors?.icon ?: MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (matchBadgeColors != null) {
                                Text(
                                    text = matches,
                                    style = KiyoriTextStyles.tabular(MaterialTheme.typography.labelMedium),
                                    fontWeight = FontWeight.SemiBold,
                                    color = matchBadgeColors.content,
                                    modifier = Modifier
                                        .background(matchBadgeColors.container, KiyoriUiShapes.pill)
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            } else {
                                Text(
                                    text = matches,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            BrowserFindStepButton(
                                icon = Icons.Filled.KeyboardArrowUp,
                                label = "上一项",
                                enabled = canStep,
                                onClick = { webView.findNext(false) },
                            )
                            BrowserFindStepButton(
                                icon = Icons.Filled.KeyboardArrowDown,
                                label = "下一项",
                                enabled = canStep,
                                onClick = { webView.findNext(true) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserFindStepButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val mist = kiyoriMistBackdropColors()
    val interaction = remember { MutableInteractionSource() }
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .kiyoriPressScale(interaction, enabled = enabled)
            .clip(KiyoriUiShapes.control)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = KiyoriUiShapes.control,
        color = mist.pillFill,
        border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.pillHairline),
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
