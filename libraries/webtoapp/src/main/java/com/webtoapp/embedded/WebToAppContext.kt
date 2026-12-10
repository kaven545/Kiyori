package com.webtoapp.embedded

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** 同 UID 的命名空间隔离；不声称是安全沙箱。 */
class WebToAppContext(base: Context) : ContextWrapper(base) {
    companion object {
        fun wrap(context: Context): Context {
            var current = context
            while (current is ContextWrapper) {
                if (current is WebToAppContext) return context
                val next = current.baseContext
                if (next === current) break
                current = next
            }
            return WebToAppContext(context)
        }
    }
    private fun own(root: File) = File(root, "webtoapp").apply {
        check(isDirectory || mkdirs() || isDirectory) { "Cannot create WebToApp storage: $absolutePath" }
    }
    override fun getFilesDir() = own(baseContext.filesDir)
    override fun getCacheDir() = own(baseContext.cacheDir)
    override fun getNoBackupFilesDir() = own(baseContext.noBackupFilesDir)
    override fun getCodeCacheDir() = own(baseContext.codeCacheDir)
    override fun getExternalFilesDir(type: String?): File? = baseContext.getExternalFilesDir(null)?.let {
        if (type == null) own(it) else File(own(it), type).apply { mkdirs() }
    }
    override fun getExternalCacheDir(): File? = baseContext.externalCacheDir?.let(::own)
    override fun getDir(name: String, mode: Int): File = baseContext.getDir("webtoapp_$name", mode)
    override fun getSharedPreferences(name: String, mode: Int) = baseContext.getSharedPreferences("webtoapp.$name", mode)
    override fun getDatabasePath(name: String) = baseContext.getDatabasePath("webtoapp.$name")
    override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?) =
        baseContext.openOrCreateDatabase("webtoapp.$name", mode, factory)
    override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, handler: DatabaseErrorHandler?) =
        baseContext.openOrCreateDatabase("webtoapp.$name", mode, factory, handler)
    override fun deleteDatabase(name: String) = baseContext.deleteDatabase("webtoapp.$name")
}
