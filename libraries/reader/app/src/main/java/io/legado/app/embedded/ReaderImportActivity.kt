package io.legado.app.embedded

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.activity.ComponentActivity
import io.legado.app.R
import io.legado.app.receiver.SharedReceiverActivity
import io.legado.app.ui.association.FileAssociationActivity
import io.legado.app.ui.association.OnLineImportActivity
import java.io.File

/** 外部输入只经过这个窄入口。原版导入、搜索及确认页面仍在私有阅读组件中执行。 */
class ReaderImportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            startActivity(readerImportIntent(this, intent))
        } catch (failure: IllegalArgumentException) {
            Toast.makeText(this, R.string.legado_md3_invalid_import, Toast.LENGTH_LONG).show()
        } catch (failure: SecurityException) {
            Toast.makeText(this, R.string.legado_md3_invalid_import, Toast.LENGTH_LONG).show()
        }
        finish()
    }
}

internal fun readerImportIntent(context: Context, input: Intent): Intent {
    if (input.action == Intent.ACTION_SEND || input.action == Intent.ACTION_PROCESS_TEXT) {
        require(input.type == "text/plain")
        val key = if (input.action == Intent.ACTION_SEND) Intent.EXTRA_TEXT else Intent.EXTRA_PROCESS_TEXT
        val text = requireNotNull(input.getCharSequenceExtra(key)?.toString()).takeIf { it.isNotBlank() }
        require(text != null)
        // 只转发文本，不让调用方夹带组件、书籍主键或控制后台服务的 action extra。
        return Intent(context, SharedReceiverActivity::class.java).apply {
            action = input.action
            type = "text/plain"
            putExtra(key, text)
        }
    }
    require(input.action == Intent.ACTION_VIEW)
    val uri = requireNotNull(input.data)
    return when (uri.scheme) {
        "legado", "yuedu" -> {
            val source = requireNotNull(uri.getQueryParameter("src"))
            val sourceUri = Uri.parse(source)
            require(sourceUri.scheme in setOf("https", "http") ||
                source.trimStart().let { it.startsWith('[') || it.startsWith('{') })
            Intent(context, OnLineImportActivity::class.java).setData(uri)
        }
        "content", "file" -> {
            requireReaderImportUri(context, uri, input.flags)
            Intent(context, FileAssociationActivity::class.java).apply {
                setDataAndType(uri, input.type)
                clipData = android.content.ClipData.newRawUri("Reader import", uri)
                addFlags(input.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
            }
        }
        else -> throw IllegalArgumentException("不支持的阅读导入 URI")
    }
}

internal fun requireReaderImportUri(context: Context, uri: Uri, flags: Int) {
    if (uri.scheme == "content") {
        require(flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) { "缺少文件只读授权" }
        val authority = requireNotNull(uri.authority)
        require(authority != context.packageName && !authority.startsWith(context.packageName + "."))
        val provider = context.packageManager.resolveContentProvider(authority, 0)
        // 即使调用者猜中宿主私有 Provider 的 URI，也不能借同 UID 的阅读入口读取它。
        require(provider?.applicationInfo?.uid != Process.myUid()) { "不能从外部导入宿主私有内容" }
        return
    }
    require(uri.scheme == "file")
    val file = File(requireNotNull(uri.path)).canonicalFile.toPath()
    val shared = android.os.Environment.getExternalStorageDirectory().canonicalFile.toPath()
    require(file.startsWith(shared) && file != shared) { "只能导入共享存储中的文件" }
    context.getExternalFilesDirs(null).filterNotNull().forEach { directory ->
        val privateRoot = requireNotNull(directory.parentFile).canonicalFile.toPath()
        require(!file.startsWith(privateRoot)) { "不能从外部导入宿主私有文件" }
    }
}
