package com.kiyori.integration.webtoapp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext

/** 旧导航路由只交接到唯一工作台；Activity 返回后恢复原来源。 */
@Composable
internal fun WebToAppRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val latestBack by rememberUpdatedState(onBack)
    var launched by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { latestBack() }
    LaunchedEffect(Unit) { if (!launched) { launched = true; launcher.launch(WebToAppLauncher.intent(context)) } }
}
