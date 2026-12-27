package com.webtoapp.embedded

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.webtoapp.R

internal data class BuildLeaveText(
    val title: String,
    val message: String,
    val cancelBuild: String?,
    val goBack: String,
)

internal fun workshopText(context: Context, hostTag: String?, cancelling: Boolean): BuildLeaveText {
    val local = StudioStartupLanguage.studioLocalizedContext(context, hostTag)
    return if (cancelling) {
        BuildLeaveText(
            title = local.getString(R.string.wta_studio_build_cancelling),
            message = local.getString(R.string.kiyori_workshop_leave_cancelling),
            cancelBuild = null,
            goBack = local.getString(R.string.kiyori_workshop_return_to_list),
        )
    } else {
        BuildLeaveText(
            title = local.getString(R.string.kiyori_workshop_build_in_progress),
            message = local.getString(R.string.kiyori_workshop_leave_build),
            cancelBuild = local.getString(R.string.wta_studio_build_cancel),
            goBack = local.getString(R.string.kiyori_workshop_continue_build),
        )
    }
}

@Composable
internal fun rememberBuildLeaveText(cancelling: Boolean): BuildLeaveText {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    // ms、id 在上游词典中都回退到英文，必须观察已准入的原始标签。
    val hostTag = WebToAppDesign.currentHostLanguageTag
    val ready by StudioStartupLanguage.ready.collectAsStateWithLifecycle()
    return remember(context, configuration, hostTag, ready, cancelling) {
        workshopText(context, hostTag, cancelling)
    }
}
