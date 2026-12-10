package com.kiyori.feature.toolbox.screens.autoglm

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.RegisterRouteBackGuard

/** 任务、任务日志与配置共享同一执行 owner；执行和取消期间锁住配置，避免更换正在使用的模型或脚本。 */
@Composable
fun AutoGlmWorkbench(onBack: () -> Unit, onModelSettings: () -> Unit, startWithConfiguration: Boolean = false) {
    var tab by rememberSaveable { mutableIntStateOf(if (startWithConfiguration) 2 else 0) }
    val model: AutoGlmViewModel = viewModel(factory = AutoGlmViewModelFactory(LocalContext.current))
    val state by model.uiState.collectAsState()
    val active = LocalIsCurrentScreen.current
    val reducedMotion = rememberKiyoriReducedMotion()
    var configuring by remember { mutableStateOf(false) }
    // 执行页注册自己的离开确认；配置页才注册保存保护，避免同一路由相互覆盖。
    if (tab == 2) RegisterRouteBackGuard { !configuring }
    BackHandler(active && configuring) { /* 保存是有阶段副作用的操作，等待当前阶段明确结束。 */ }
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(
                selected = tab == 0,
                onClick = { if (!configuring) tab = 0 },
                enabled = !configuring,
                text = { Text("任务") },
            )
            Tab(
                selected = tab == 1,
                onClick = { if (!configuring) tab = 1 },
                enabled = !configuring,
                text = { Text("任务日志") },
            )
            Tab(
                selected = tab == 2,
                onClick = { if (!model.uiState.value.isLoading) tab = 2 },
                enabled = !state.isLoading,
                text = { Text("配置") },
            )
        }
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                KiyoriMotion.sharedHorizontalTransition(
                    forward = targetState > initialState,
                    reducedMotion = reducedMotion,
                )
            },
            label = "autoGlmTab",
        ) { activeTab ->
            when (activeTab) {
                0 -> AutoGlmTaskPage(onBack = onBack, viewModel = model)
                1 -> AutoGlmTaskLogPage()
                else -> AutoGlmConfiguration(onNavigateToModelConfig = onModelSettings, onBusyChange = { configuring = it })
            }
        }
    }
}
