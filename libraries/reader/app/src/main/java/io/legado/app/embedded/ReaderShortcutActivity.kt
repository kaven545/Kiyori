package io.legado.app.embedded

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import io.legado.app.receiver.SharedReceiverActivity
import io.legado.app.ui.main.MainIntent

/** Launcher 只能调用三个固定动作，不开放原版 MainActivity 的任意内部路由。 */
class ReaderShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readerShortcutTarget(this, intent.action)?.let(::startActivity)
        finish()
    }

    companion object {
        const val SHELF = "com.kiyori.reader.shortcut.SHELF"
        const val LAST_READ = "com.kiyori.reader.shortcut.LAST_READ"
        const val READ_ALOUD = "com.kiyori.reader.shortcut.READ_ALOUD"

        fun createIntent(context: Context, action: String): Intent =
            Intent(context, ReaderShortcutActivity::class.java).setAction(action)
    }
}

internal fun readerShortcutTarget(context: Context, action: String?): Intent? = when (action) {
    ReaderShortcutActivity.SHELF -> MainIntent.createHomeIntent(context)
    ReaderShortcutActivity.LAST_READ -> MainIntent.createReadBookIntent(context)
    ReaderShortcutActivity.READ_ALOUD -> Intent(context, SharedReceiverActivity::class.java)
        .putExtra("action", "readAloud")
    else -> null
}
