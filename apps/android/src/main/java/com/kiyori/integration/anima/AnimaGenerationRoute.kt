package com.kiyori.integration.anima

import androidx.compose.runtime.Composable
import com.kiyori.feature.toolbox.screens.anima.AnimaLocalGenerationScreen

/** 应用壳只依赖 integration；模型和任务仍由领域 owner 持有。 */
@Composable
fun AnimaGenerationRoute() { AnimaLocalGenerationScreen() }

@Composable
fun AnimaModelSettingsRoute() { AnimaLocalGenerationScreen(initialSettings = true) }
