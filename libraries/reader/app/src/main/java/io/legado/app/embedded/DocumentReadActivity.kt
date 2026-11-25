package io.legado.app.embedded

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.legado.app.R
import io.legado.app.help.book.isNotShelf
import io.legado.app.model.localBook.LocalBook
import io.legado.app.ui.main.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 将文档的只读 URI 交给原版 MD3 阅读页，保留调用者所在任务栈。 */
class DocumentReadActivity : ComponentActivity() {
    companion object {
        private const val ACTION = "com.kiyori.reader.OPEN_DOCUMENT"
        private val types = setOf("text/plain", "application/epub+zip")

        fun createIntent(context: Context, uri: Uri, mime: String): Intent {
            require(uri.scheme == "content" && mime in types)
            return Intent(context, DocumentReadActivity::class.java).apply {
                action = ACTION
                setDataAndType(uri, mime)
                clipData = ClipData.newRawUri("Document", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data
        val mime = intent.type
        if (intent.action != ACTION || uri == null || uri.scheme != "content" || mime == null || mime !in types) {
            finish()
            return
        }
        lifecycleScope.launch {
            try {
                val book = withContext(Dispatchers.IO) { LocalBook.openDocumentForReading(uri) }
                // 不设置 NEW_TASK：离开阅读器时回到刚才的文档窗口。
                startActivity(MainActivity.createReadBookIntent(this@DocumentReadActivity,
                    bookUrl = book.bookUrl, inBookshelf = !book.isNotShelf).apply {
                    clipData = ClipData.newRawUri("Document", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                finish()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // 不把 URI 或原文写进日志；入口错误与正文查找失败必须能区分。
                Log.w("DocumentRead", "Document handoff failed: ${error.javaClass.simpleName}")
                Toast.makeText(this@DocumentReadActivity, "无法打开阅读文档，请检查文件内容及读取权限", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }
}
