package io.legado.app.utils

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.legado.app.R
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

// 与阅读模块的书源文本导入使用相同的单次字节上限。
private const val IMPORT_LIMIT_MIB = 24
private const val IMPORT_LIMIT = IMPORT_LIMIT_MIB * 1024 * 1024
internal class ImportTooLarge : IOException()
private class EmptyImport : IOException()

/** 页面上的多个选择器共用当前读取任务。切换导入方式或离开页面时撤销旧任务。 */
@Composable
internal fun rememberReaderImport(): ReaderImport {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val importer = remember(scope, context, lifecycle) {
        // 阅读分页在后台仍可能处于 STARTED，文件选择器返回时也可能尚未恢复前台。
        ReaderImport(scope, { publish -> lifecycle.withResumed { publish() } }) { error ->
            when (error) {
                is ImportTooLarge -> context.toastOnUi(
                    "${context.getString(R.string.error_read_file)} (> $IMPORT_LIMIT_MIB MiB)"
                )
                is EmptyImport -> context.toastOnUi(R.string.cannot_empty)
                is CharacterCodingException, is ZipException -> context.toastOnUi(R.string.invalid_format)
                else -> context.toastOnUi(R.string.error_read_file)
            }
        }
    }
    DisposableEffect(importer) {
        val observer = LifecycleEventObserver { _, event ->
            // 系统文件选择器本身会让宿主暂停。暂停只撤销旧读取，页面释放才丢弃待回传的选择。
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) importer.cancelReading()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            importer.cancel()
        }
    }
    return importer
}

internal class ReaderImport(
    private val scope: CoroutineScope,
    private val whenActive: suspend (() -> Unit) -> Unit,
    private val report: (Exception) -> Unit,
) {
    private var reading: Job? = null
    class Selection(val owner: Any, val types: Array<String>)
    private var pending by mutableStateOf<Selection?>(null)

    fun beginSelection(owner: Any, types: Array<String>): Selection {
        cancel()
        return Selection(owner, types.copyOf()).also { pending = it }
    }

    fun takeSelection(selection: Selection): Boolean {
        if (pending !== selection) return false
        pending = null
        return true
    }

    @Composable
    fun rememberPicker(multiTts: Boolean = false, onText: (String) -> Unit): (Array<String>) -> Unit {
        val context = LocalContext.current.applicationContext
        val deliver by rememberUpdatedState(onText)
        val owner = remember(this) { Any() }
        val selection = pending
        if (selection != null && selection.owner === owner) {
            // 同一页面的多个入口也共用当前选择。迟到的 URI 和取消回调均不能撤掉下一次读取。
            key(selection) {
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                    if (takeSelection(selection) && uri != null) {
                        read(multiTts, { context.contentResolver.openInputStream(uri) }) { deliver(it) }
                    }
                }
                LaunchedEffect(selection) {
                    whenActive launchPicker@{
                        if (pending !== selection) return@launchPicker
                        try {
                            picker.launch(selection.types)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: RuntimeException) {
                            if (takeSelection(selection)) report(failure)
                        }
                    }
                }
            }
        }
        return { types -> beginSelection(owner, types) }
    }

    fun cancel() {
        pending = null
        cancelReading()
    }

    fun cancelReading() {
        reading?.cancel()
        reading = null
    }

    fun read(multiTts: Boolean, open: () -> InputStream?, onText: (String) -> Unit) {
        cancel()
        reading = scope.launch {
            val text = try {
                readImportText(multiTts, open = open)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                whenActive {
                    ensureActive()
                    report(error)
                }
                return@launch
            }
            whenActive {
                ensureActive()
                onText(text)
            }
        }
    }
}

/** 打开、读取、解码和关闭都在 IO，未知长度同样按实际读取量判定，禁止截断导入。 */
internal suspend fun readImportText(
    multiTts: Boolean = false,
    maxBytes: Int = IMPORT_LIMIT,
    open: () -> InputStream?,
): String {
    require(maxBytes in 1..IMPORT_LIMIT)
    val task = currentCoroutineContext()
    return runInterruptible(Dispatchers.IO) {
        task.ensureActive()
        val stream = open() ?: throw IOException()
        stream.use {
            val raw = BufferedInputStream(ImportInput(stream, maxBytes, task))
            val text = if (multiTts && raw.hasZipPrefix()) {
                raw.readFirstYaml(maxBytes, task)
            } else {
                raw.decodeImport()
            }
            if (text.isBlank()) throw EmptyImport()
            text
        }
    }
}

private class ImportInput(
    private val source: InputStream,
    private var remaining: Int,
    private val task: CoroutineContext,
) : InputStream() {
    override fun read(): Int {
        task.ensureActive()
        val value = source.read()
        if (value >= 0 && --remaining < 0) throw ImportTooLarge()
        return value
    }

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        task.ensureActive()
        val size = source.read(bytes, offset, minOf(length, remaining + 1))
        if (size == 0) throw IOException()
        if (size > remaining) throw ImportTooLarge()
        if (size > 0) remaining -= size
        return size
    }
}

private fun BufferedInputStream.hasZipPrefix(): Boolean {
    mark(2)
    val zipped = read() == 'P'.code && read() == 'K'.code
    reset()
    return zipped
}

private fun InputStream.decodeImport(): String =
    InputStreamReader(this, Charsets.UTF_8.newDecoder()).readText()

private fun InputStream.drainImport() {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (read(buffer) >= 0) { /* 跳过的内容同样计入上限。 */ }
}

/** 保留 MultiTTS 的首个非目录 .yaml 规则。压缩输入与解压输出各自累计，跳过条目也不例外。 */
private fun BufferedInputStream.readFirstYaml(maxBytes: Int, task: CoroutineContext): String {
    ZipInputStream(this).use { zip ->
        val expanded = ImportInput(zip, maxBytes, task)
        while (true) {
            task.ensureActive()
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory && entry.name.endsWith(".yaml", ignoreCase = true)) {
                val yaml = expanded.decodeImport()
                // 首个 YAML 后仍可能有未读的原始字节，读到文件末尾才能确认输入未超限。
                drainImport()
                return yaml
            }
            expanded.drainImport()
        }
    }
    throw ZipException("Missing YAML")
}
