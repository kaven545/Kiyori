package io.legado.app.embedded

import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider

/** 只在用户使用原版分享或打开动作时授予单个 URI 的临时读权限。 */
class ReaderShareProvider : FileProvider() {
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (mode != "r") throw SecurityException("阅读分享只允许读取")
        return super.openFile(uri, mode)
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw SecurityException("阅读分享不允许删除")
}
