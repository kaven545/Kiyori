package com.abrah.nightmare.embedded

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.io.File

/** 只隔离命名及生命周期；同一 UID 不构成权限沙箱。原版 schema 与文件名保持原义。 */
class NightmareContext(base: Context) : ContextWrapper(base) {
    private var languageTags: String? = null
    private var sourceConfiguration: Configuration? = null
    private var languageResources: Resources? = null

    @Synchronized
    internal fun currentAppliedTags(): String = languageTags.orEmpty()
    companion object {
        /** Activity、Application 与 Provider 可能互相委托，必须只应用一次路径命名空间。 */
        fun wrap(context: Context): Context {
            var current = context
            while (current is ContextWrapper) {
                if (current is NightmareContext) return context
                val next = current.baseContext
                if (next === current) break
                current = next
            }
            return NightmareContext(context)
        }
    }
    private fun directory(parent: File, name: String = "nightmare") = File(parent, name).apply {
        // 多个首次访问者可能同时创建目录；mkdirs=false 后再检查，避免把已创建目录误报为失败。
        check(isDirectory || mkdirs() || isDirectory) { "Cannot create Nightmare directory: $absolutePath" }
    }
    override fun getFilesDir(): File = directory(baseContext.filesDir)
    override fun getCacheDir(): File = directory(baseContext.cacheDir)
    override fun getNoBackupFilesDir(): File = directory(baseContext.noBackupFilesDir)
    override fun getCodeCacheDir(): File = directory(baseContext.codeCacheDir)
    override fun getExternalFilesDir(type: String?): File? =
        baseContext.getExternalFilesDir(null)?.let { root ->
            val own = directory(root)
            if (type == null) own else directory(own, type)
        }
    override fun getExternalCacheDir(): File? = baseContext.externalCacheDir?.let { directory(it) }
    override fun getDir(name: String, mode: Int): File = baseContext.getDir("nightmare_$name", mode)
    override fun getSharedPreferences(name: String, mode: Int) =
        baseContext.getSharedPreferences("nightmare.$name", mode)

    @Synchronized
    override fun getResources(): Resources {
        val original = baseContext.resources
        // 共读进程内最后确认 tags，不取写锁等待 IO，避免失败 commit 改写 SP 内存后误用未确认语言。
        val tags = NightmareLocales.confirmedTags(this)
        if (tags.isEmpty()) return original
        // 同时跟随语言、方向、密度与字体缩放变化；不在每次 stringResource 时创建配置上下文。
        val cached = languageResources
        if (cached != null && languageTags == tags && sourceConfiguration == original.configuration) return cached
        val configuration = Configuration(original.configuration).apply { setLocales(LocaleList.forLanguageTags(tags)) }
        val localized = baseContext.createConfigurationContext(configuration).resources
        languageTags = tags
        sourceConfiguration = Configuration(original.configuration)
        languageResources = localized
        return localized
    }
}
