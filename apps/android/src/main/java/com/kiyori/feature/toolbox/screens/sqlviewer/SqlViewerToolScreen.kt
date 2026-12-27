package com.kiyori.feature.toolbox.screens.sqlviewer

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.kiyori.feature.toolbox.screens.ToolboxToolBody

@Composable
fun SqlViewerToolScreen(navController: NavController) {
    ToolboxToolBody { SqlViewerScreen(navController = navController) }
}
