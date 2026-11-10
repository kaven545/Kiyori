package io.legado.app.embedded

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfigStore
import java.util.Locale

/** 阅读的语言仅作用于 :reader 的 Context，不写系统的宿主包语言设置。 */
internal object ReaderLocale {
    private fun locales(): LocaleList = when (AppConfigStore.getString(PreferKey.language)) {
        "zh" -> LocaleList(Locale.SIMPLIFIED_CHINESE)
        "tw" -> LocaleList(Locale.TRADITIONAL_CHINESE)
        "en" -> LocaleList(Locale.ENGLISH)
        else -> Resources.getSystem().configuration.locales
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
