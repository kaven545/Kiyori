package com.kiyori.feature.toolbox.screens.anima

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kiyori.data.anima.AnimaDiagnostics
import com.kiyori.data.anima.AnimaOutputCopies
import com.kiyori.data.anima.AnimaOutputSettingsStore
import com.kiyori.runtime.browser.browser.BrowserDownloadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AnimaOutputSettingsPanel(busy: Boolean) {
    val context = LocalContext.current
    val store = remember(context) { AnimaOutputSettingsStore.get(context) }
    val settings by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var directoryAvailable by remember { mutableStateOf<Boolean?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(settings.directoryUri, saving, refresh) {
        directoryAvailable = null
        val address = settings.directoryUri
        if (address != null && !saving) directoryAvailable = withContext(Dispatchers.IO) {
            try { AnimaOutputCopies.directory(context, address); true }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { false }
        }
    }
    val currentlyBusy by rememberUpdatedState(busy)
    suspend fun releaseUnused(address: String?) {
        try { BrowserDownloadManager.getInstance(context).releasePersistedDirectoryPermissionIfUnused(address) }
        catch (failure: Exception) { AnimaDiagnostics.recordFailure("设置保存位置", "ANIMA_OUTPUT_PERMISSION_RELEASE_FAILED", failure) }
    }
    val picker = rememberLauncherForActivityResult(remember {
        object : ActivityResultContracts.OpenDocumentTree() {
            override fun createIntent(context: Context, input: Uri?): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }) { uri ->
        if (uri != null) scope.launch {
            saving = true
            val previous = settings.directoryUri
            try {
                require(!currentlyBusy) { "ANIMA_OUTPUT_BUSY" }
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { store.selectDirectory(uri) }
                message = "已设置：新生成的原图将自动保存到此文件夹。"; failed = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                AnimaDiagnostics.recordFailure("设置保存位置", AnimaOutputCopies.failureCode(failure), failure)
                message = if (currentlyBusy) "请等待当前任务结束后再设置。" else "无法使用该目录，请重新授权一个可写入的本地文件夹。原设置保留。"
                failed = true
            } finally {
                // 复用共享判断：下载、音乐、播放器或当前Anima设置仍在使用时，不释放授权。
                withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    releaseUnused(previous)
                    releaseUnused(uri.toString())
                }
                saving = false
            }
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("默认保存位置", style = MaterialTheme.typography.titleMedium)
            Text(if (settings.directoryUri == null) "应用作品库" else settings.directoryName, style = MaterialTheme.typography.bodyLarge)
            Text(if (settings.directoryUri == null) "原图与参数保存在作品库。选择文件夹后，生成完成还会自动保存一份原图。"
                else "自动保存原始 PNG 副本；作品库仍保留原图与参数。更改仅用于新任务，不移动已有作品。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (settings.directoryUri != null) Text(when (directoryAvailable) {
                true -> "目录授权可用 · 自动保存原图副本"
                false -> "目录或授权已不可用，请重新选择。作品库仍可保留原图。"
                null -> "正在检查目录授权…"
            }, style = MaterialTheme.typography.bodySmall,
                color = if (directoryAvailable == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy && !saving, onClick = {
                    try { picker.launch(settings.directoryUri?.let(Uri::parse)) }
                    catch (failure: Exception) {
                        AnimaDiagnostics.recordFailure("设置保存位置", "ANIMA_OUTPUT_PICKER_FAILED", failure)
                        message = "无法打开系统文件夹选择器。"; failed = true
                    }
                }) { Text(if (saving) "正在保存…" else if (settings.directoryUri == null) "选择保存文件夹" else "更换 / 重新授权") }
                if (settings.directoryUri != null) TextButton(enabled = !busy && !saving, onClick = { scope.launch {
                    saving = true
                    val previous = settings.directoryUri
                    try {
                        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                            store.useLibraryOnly()
                            releaseUnused(previous)
                        }
                        message = "已停用自动副本，原图继续保存在作品库。已有副本保留。"; failed = false
                    } catch (failure: Exception) {
                        AnimaDiagnostics.recordFailure("设置保存位置", "ANIMA_OUTPUT_SETTINGS_FAILED", failure)
                        message = "设置未保存，请重试。"; failed = true
                    } finally { saving = false }
                } }) { Text("仅保存到作品库") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        }
    }
}
