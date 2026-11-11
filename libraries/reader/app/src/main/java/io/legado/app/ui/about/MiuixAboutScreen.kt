package io.legado.app.ui.about

import androidx.compose.runtime.Composable
import io.legado.app.BuildConfig

/** 保留原导入符号；所有阅读入口使用同一关于页面，避免旧产品链接从兼容入口重新出现。 */
@Composable
fun MiuixAboutScreen(
    state: AboutUiState,
    onIntent: (AboutIntent) -> Unit,
    onOpenLicenses: () -> Unit,
    onBack: () -> Unit = {},
    versionName: String = BuildConfig.MD3_ABOUT_VERSION,
) = AboutScreen(state, onIntent, onOpenLicenses, onBack, versionName)
