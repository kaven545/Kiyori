package com.webtoapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.webtoapp.embedded.WebToAppDesign

/**
 * 嵌入版已移除上游独立“关于”宣传页；历史路由自动跳转至 Kiyori 统一开源协议页并返回原位置。
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        WebToAppDesign.openOpenSourceLicenses(context)
        onBack()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
}
