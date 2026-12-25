package io.legado.app.embedded

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfigStore
import java.util.Locale

/**
 * 阅读的语言仅作用于 :reader 的 Context，不反写宿主偏好。
 * 嵌入模式（[ReaderDesignOwner.design] 非空）统一消费宿主下发的全局语言，消除本地语言冲突。
 */
internal object ReaderLocale {
    internal fun resolveLocalesForTag(tag: String?): LocaleList {
        val normalized = tag?.trim()?.lowercase(Locale.ROOT)
        return when {
            normalized.isNullOrEmpty() || normalized == "auto" || normalized == "system" ->
                Resources.getSystem().configuration.locales
            normalized == "zh" || normalized == "zh-cn" || normalized == "zh-hans" ->
                LocaleList(Locale.SIMPLIFIED_CHINESE)
            normalized == "tw" || normalized == "zh-tw" || normalized == "zh-hant" || normalized == "zh-hk" ->
                LocaleList(Locale.TRADITIONAL_CHINESE)
            normalized == "en" || normalized.startsWith("en-") ->
                LocaleList(Locale.ENGLISH)
            else -> LocaleList(Locale.forLanguageTag(tag.trim()))
        }
    }

    private fun locales(): LocaleList {
        val hostLanguage = if (ReaderDesignOwner.design != null) {
            ReaderDesignOwner.appearance?.languageCode
        } else {
            null
        }
        return if (hostLanguage != null) {
            resolveLocalesForTag(hostLanguage)
        } else {
            resolveLocalesForTag(AppConfigStore.getString(PreferKey.language))
        }
    }

    fun context(base: Context): Context = base.createConfigurationContext(
        Configuration(base.resources.configuration).apply { setLocales(locales()) },
    )

    fun applyToProcessResources() {
        applyToResources(appCtx.resources)
    }

    fun applyToResources(resources: Resources) {
        val configuration = Configuration(resources.configuration).apply { setLocales(locales()) }
        @Suppress("DEPRECATION")
        resources.updateConfiguration(configuration, resources.displayMetrics)
    }

    fun apply(configuration: Configuration) { configuration.setLocales(locales()) }
}
