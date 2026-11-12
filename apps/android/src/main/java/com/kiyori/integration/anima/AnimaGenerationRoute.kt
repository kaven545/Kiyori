package com.kiyori.integration.anima

import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.kiyori.integration.imagegeneration.NightmareLauncher

/** 保留旧路由身份，实际工作台完整交由同 APK 的原版 Activity。 */
@Composable
fun AnimaGenerationRoute(onBack: () -> Unit) { NightmareRoute(false, onBack) }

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
            if (NightmareLauncher.supported(context)) launcher.launch(NightmareLauncher.intent(context, settings))
            else onBack()
        }
    }
}
