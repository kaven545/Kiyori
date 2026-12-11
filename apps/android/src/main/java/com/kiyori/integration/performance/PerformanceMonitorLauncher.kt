package com.kiyori.integration.performance

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import com.kiyori.feature.toolbox.screens.performance.PerformanceMonitorActivity

/** 壳和 AI 只交接 Intent，不依赖监控业务或复制会话。 */
internal object PerformanceMonitorLauncher {
    fun open(context: Context) = PerformanceMonitorActivity.open(context)
}

@Composable
internal fun PerformanceMonitorRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val latestBack by rememberUpdatedState(onBack)
    var launched by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { latestBack() }
    LaunchedEffect(Unit) { if (!launched) { launched = true; launcher.launch(PerformanceMonitorActivity.intent(context)) } }
}
