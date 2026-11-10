package com.kiyori.integration.reading

import android.content.Context
import android.net.Uri
import io.legado.app.embedded.DocumentReadActivity
import io.legado.app.ui.main.MainIntent

/** 只提供入口。书架、主题、正文和进度均由同一 MD3 运行时维护。 */
internal object ReaderLauncher {
    fun openShelf(context: Context) {
        context.startActivity(MainIntent.createHomeIntent(context))
    }

    fun openDocument(context: Context, uri: Uri, mime: String) {
        context.startActivity(DocumentReadActivity.createIntent(context, uri, mime))
    }
}
