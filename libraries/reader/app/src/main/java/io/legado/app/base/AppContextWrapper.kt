package io.legado.app.base

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import io.legado.app.domain.gateway.AppShellSettingsGateway
import io.legado.app.ui.theme.resolveAppFontScale
import io.legado.app.ui.theme.resolveReaderFontScale
import io.legado.app.embedded.ReaderDesignOwner
import org.koin.core.context.GlobalContext


@Suppress("unused")
object AppContextWrapper {

    private val shellGateway get() = GlobalContext.get().get<AppShellSettingsGateway>()

    fun applyFont(activity: Activity) {
        val config = activity.resources.configuration
        val fontScale = getFontScale(activity)

        val newConfig = Configuration(config)
        newConfig.fontScale = fontScale
        io.legado.app.embedded.ReaderLocale.apply(newConfig)

        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(newConfig, activity.resources.displayMetrics)
    }

    fun getFontScale(context: Context): Float =
        if (ReaderDesignOwner.design != null) resolveReaderFontScale(shellGateway.currentSettings.fontScale,
            android.content.res.Resources.getSystem().configuration.fontScale)
        else resolveAppFontScale(shellGateway.currentSettings.fontScale)

}
