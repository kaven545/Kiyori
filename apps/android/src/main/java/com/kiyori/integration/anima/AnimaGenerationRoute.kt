package com.kiyori.integration.anima

import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.app.ai.shell.KiyoriAccountSection
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.app.ai.shell.KiyoriSettingsRow
import com.kiyori.app.ai.shell.KiyoriSettingsRowKind
import com.kiyori.capability.entitlement.KiyoriEntitlementCatalog
import com.kiyori.integration.imagegeneration.NightmareLauncher
import com.kiyori.platform.accounts.kiyori.KiyoriAccountRepository
import com.kiyori.platform.accounts.kiyori.MODEL_TOOL_ENTITLEMENT
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage

/** 保留旧路由身份，实际工作台完整交由同 APK 的原版 Activity。 */
@Composable
fun AnimaGenerationRoute(onBack: () -> Unit) {
    if (!KiyoriEntitlementCatalog.isEnforcedLocally(MODEL_TOOL_ENTITLEMENT)) {
        NightmareRoute(false, onBack)
        return
    }
    val context = LocalContext.current
    val owner = remember(context) { KiyoriAccountRepository.getInstance(context) }
    val view by owner.view.collectAsStateWithLifecycle()
    var opening by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(owner, view.offlineUntil) {
        if (!opening && owner.requireEntitlement(MODEL_TOOL_ENTITLEMENT)) opening = true
    }
    if (opening) {
        NightmareRoute(false, onBack)
    } else {
        KiyoriCollapsingSettingsPage(title = stringResource(R.string.anima_title), onBack = onBack) {
            item("kiyori_account") { KiyoriAccountSection() }
            item("existing_content") {
                KiyoriSettingsGroupSection(title = "", description = "") {
                    KiyoriSettingsRow(
                        title = stringResource(R.string.kiyori_account_read_only),
                        description = "",
                        kind = KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { opening = true },
                    )
                }
            }
        }
    }
}

@Composable
fun AnimaModelSettingsRoute(onBack: () -> Unit) { NightmareRoute(true, onBack) }

@Composable
private fun NightmareRoute(settings: Boolean, onBack: () -> Unit) {
    val context = LocalContext.current
    var launched by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onBack() }
    LaunchedEffect(Unit) {
        // 配置重建不重开 Activity；结果由 ActivityResultRegistry 交回原来源。
        if (!launched) {
            launched = true
            if (NightmareLauncher.supported(context)) launcher.launch(NightmareLauncher.intent(context, initialView = if (settings) "models" else null))
            else onBack()
        }
    }
}
