package io.legado.app.support

import android.os.ParcelFileDescriptor
import java.io.RandomAccessFile
import me.ag2s.base.PfdHelper
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowParcelFileDescriptor
import org.robolectric.util.ReflectionHelpers

/**
 * Windows Robolectric 没有 Android 的 Os.lseek/read 文件描述符实现。
 * 只为 EPUB URI 夹具提供同一 PFD 真实文件的底层随机 IO；ZIP/EPUB 解析器、
 * Room 和文档交接仍执行生产代码，不能通过返回预制目录/正文绕过解析。
 */
@Implements(value = PfdHelper::class, isInAndroidSdk = false)
class ShadowReaderPfdHelper {
    companion object {
        private fun file(pfd: ParcelFileDescriptor): RandomAccessFile =
            ReflectionHelpers.getField(Shadow.extract<ShadowParcelFileDescriptor>(pfd), "file")

        @Implementation @JvmStatic fun seek(pfd: ParcelFileDescriptor, position: Long) = file(pfd).seek(position)
        @Implementation @JvmStatic fun getFilePointer(pfd: ParcelFileDescriptor): Long = file(pfd).filePointer
        @Implementation @JvmStatic fun length(pfd: ParcelFileDescriptor): Long = file(pfd).length()
        @Implementation @JvmStatic fun readBytes(pfd: ParcelFileDescriptor, bytes: ByteArray, offset: Int, length: Int): Int =
            file(pfd).read(bytes, offset, length)
    }
}
