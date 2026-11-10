package io.legado.app.embedded

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** 阅读自己的存储位置。系统身份、组件和资源仍由同一个 APK 提供。 */
internal class ReaderContext(base: Context) : ContextWrapper(base) {
    override fun getApplicationContext(): Context = appCtx
    override fun createConfigurationContext(overrideConfiguration: Configuration): Context =
        ReaderContext(super.createConfigurationContext(overrideConfiguration))

    override fun getFilesDir(): File = directory(super.getFilesDir())
    override fun getCacheDir(): File = directory(super.getCacheDir())
    override fun getCodeCacheDir(): File = directory(super.getCodeCacheDir())
    override fun getNoBackupFilesDir(): File = directory(super.getNoBackupFilesDir())
    override fun getDataDir(): File = directory(super.getDataDir())
    override fun getExternalCacheDir(): File? = super.getExternalCacheDir()?.let(::directory)
    override fun getExternalCacheDirs(): Array<File?> = super.getExternalCacheDirs().map { it?.let(::directory) }.toTypedArray()
    override fun getExternalFilesDir(type: String?): File? = super.getExternalFilesDir(type)?.let(::directory)
    override fun getExternalFilesDirs(type: String?): Array<File?> =
        super.getExternalFilesDirs(type).map { it?.let(::directory) }.toTypedArray()

    override fun getDir(name: String, mode: Int): File = super.getDir(key(name), mode)
    override fun getFileStreamPath(name: String): File = File(filesDir, leaf(name))
    override fun openFileInput(name: String): FileInputStream = FileInputStream(getFileStreamPath(name))
    override fun openFileOutput(name: String, mode: Int): FileOutputStream {
        require(mode == MODE_PRIVATE || mode == MODE_APPEND)
        return FileOutputStream(getFileStreamPath(name), mode == MODE_APPEND)
    }
    override fun deleteFile(name: String): Boolean = getFileStreamPath(name).delete()
    override fun fileList(): Array<String> = filesDir.list() ?: emptyArray()

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        super.getSharedPreferences(key(name), mode)
    override fun deleteSharedPreferences(name: String): Boolean = super.deleteSharedPreferences(key(name))

    override fun getDatabasePath(name: String): File = super.getDatabasePath(key(name))
    override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
        super.openOrCreateDatabase(key(name), mode, factory)
    override fun openOrCreateDatabase(
        name: String,
        mode: Int,
        factory: SQLiteDatabase.CursorFactory?,
        errorHandler: DatabaseErrorHandler?,
    ): SQLiteDatabase = super.openOrCreateDatabase(key(name), mode, factory, errorHandler)
    override fun deleteDatabase(name: String): Boolean = super.deleteDatabase(key(name))
    override fun databaseList(): Array<String> =
        super.databaseList().filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }.toTypedArray()

    // 系统的迁移 API 只认识真实包路径。阅读导入走自身备份或 SAF，不能移动宿主的文件。
    override fun moveSharedPreferencesFrom(sourceContext: Context, name: String): Boolean =
        throw UnsupportedOperationException("阅读不直接迁移应用偏好")
    override fun moveDatabaseFrom(sourceContext: Context, name: String): Boolean =
        throw UnsupportedOperationException("阅读不直接迁移应用数据库")

    private fun directory(base: File): File = File(base, rootName).also { file ->
        check(file.isDirectory || file.mkdirs() || file.isDirectory) { "无法建立阅读目录：${file.name}" }
        check(file.canonicalFile.parentFile == base.canonicalFile && file.canonicalFile.name == rootName) {
            "阅读目录必须位于自身数据路径内"
        }
    }

    private fun key(name: String): String = prefix + leaf(name)

    private fun leaf(name: String): String {
        require(name.isNotEmpty() && name != "." && name != ".." &&
            name.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() })
        return name
    }

    private companion object {
        const val rootName = "legado-md3"
        const val prefix = "legado_md3_"
    }
}

internal val appCtx: Context
    get() = ReaderContextOwner.context

internal object ReaderContextOwner {
    private lateinit var installed: ReaderContext

    val context: Context get() = installed

    fun install(context: Context) {
        check(!::installed.isInitialized) { "阅读存储已初始化" }
        installed = ReaderContext(context)
    }
}
