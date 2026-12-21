package com.kiyori.feature.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kiyori.runtime.browser.browser.*
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriAlertDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun BrowserSelectedTextTranslationDialog(text: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { BrowserTranslationConfigStore(context) }
    val client = remember { BrowserTranslationClient() }
    val scope = rememberCoroutineScope()
    var config by remember { mutableStateOf<BrowserTranslationConfig?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var translated by remember { mutableStateOf<String?>(null) }
    val cache = remember(config) { BrowserTranslationTextCache() }
    LaunchedEffect(store) {
        try { config = store.loadSaved() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "翻译配置无法解密，请在设置中清除后重新配置" }
        finally { loaded = true }
    }
    if (settings) {
        BrowserTranslationSettingsSheet(config, error, running,
            onSave = { candidate ->
                try { validateTranslationConfig(candidate); store.save(candidate); config = candidate; translated = null; error = null; true }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { error = "配置保存失败，请检查接口和必填项"; false }
            },
            onClear = {
                try { store.clear(); config = null; translated = null; error = null; true }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { error = "配置清除失败"; false }
            }, onDismiss = { settings = false })
        return
    }
    var copiedTranslation by remember(translated) { mutableStateOf(false) }
    val loadingColor = com.kiyori.design.theme.KiyoriSemanticTone.BLUE.resolveColors().icon
    KiyoriAlertDialog(onDismissRequest = onDismiss,
        title = { Text("翻译选中文本", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(config?.let { "${browserTranslationLanguages.getValue(it.source)} → ${browserTranslationLanguages.getValue(it.target)} · ${it.provider.label}" }
                    ?: "请先配置翻译服务", style = MaterialTheme.typography.labelMedium)
                Text("仅发送本次选文，可能按字符或 Token 收费。点击翻译后发起请求；关闭取消，不自动重试。", style = MaterialTheme.typography.bodySmall)
                SelectionContainer { Text(text.take(12000), style = MaterialTheme.typography.bodyMedium) }
                if (text.length > 12000) Text("选文共 ${text.length} 字符，仅预览前 12000 字符；请缩小选区后翻译。", color = MaterialTheme.colorScheme.error)
                if (running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = loadingColor)
                translated?.let { value -> HorizontalDivider(); SelectionContainer { Text(value) } }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = { settings = true }, enabled = !running && loaded) { Text("翻译设置") }
                translated?.let { value ->
                    TextButton(onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("translation", value))
                        copiedTranslation = true
                    }) { Text(if (copiedTranslation) "已复制译文" else "复制译文") }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = loaded && !running && config != null && translated == null && text.length <= 12000,
                onClick = {
                    val frozen = config ?: return@TextButton
                    running = true; error = null
                    scope.launch {
                        try {
                            validateTranslationConfig(frozen)
                            runBrowserTranslationBatches(listOf("selection" to text),
                                translate = { pieces -> client.translate(frozen, pieces) },
                                apply = { values -> translated = values.single().second }, progress = { _, _ -> },
                                betweenBatches = { if (frozen.provider == BrowserTranslationProvider.BAIDU) kotlinx.coroutines.delay(1100) }, cache = cache)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) {
                            error = if (failure is BrowserTranslationException || failure is IllegalArgumentException)
                                failure.message else "选文翻译失败，请检查网络和配置"
                        } finally { running = false }
                    }
                }) { Text(if (running) "翻译中" else if (error != null) "重试翻译" else "翻译") }
        }, dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } })
}
