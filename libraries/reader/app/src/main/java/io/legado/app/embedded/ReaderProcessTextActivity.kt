package io.legado.app.embedded

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity

/** 单独注册，文本处理开关不能同时禁用文件关联和书源链接导入。 */
class ReaderProcessTextActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.action == Intent.ACTION_PROCESS_TEXT && intent.type == "text/plain" &&
            !intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT).isNullOrBlank()
        ) {
            startActivity(readerImportIntent(this, intent))
        }
        finish()
    }
}
