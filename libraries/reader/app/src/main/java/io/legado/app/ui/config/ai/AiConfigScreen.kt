package io.legado.app.ui.config.ai

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.card.TextCard
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel

@Composable
fun AiConfigRouteScreen(
    onBackClick: () -> Unit,
    onNavigateToProviderEdit: (providerId: String?) -> Unit,
    onNavigateToModelEdit: (providerId: String?, modelProfileId: String?) -> Unit,
    onNavigateToTranslation: () -> Unit,
    onNavigateToAiSummary: () -> Unit,
    onNavigateToAiPrompt: () -> Unit,
    viewModel: AiConfigViewModel = koinViewModel()
) {
    AiConfigScreen(
        state = viewModel.uiState.collectAsStateWithLifecycle().value,
        effects = viewModel.effects,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        onNavigateToProviderEdit = onNavigateToProviderEdit,
        onNavigateToModelEdit = onNavigateToModelEdit,
        onNavigateToTranslation = onNavigateToTranslation,
        onNavigateToAiSummary = onNavigateToAiSummary,
        onNavigateToAiPrompt = onNavigateToAiPrompt
    )
}

@Composable
fun AiConfigScreen(
    state: AiConfigUiState,
    effects: Flow<AiConfigEffect>,
    onIntent: (AiConfigIntent) -> Unit,
    onBackClick: () -> Unit,
    onNavigateToProviderEdit: (providerId: String?) -> Unit,
    onNavigateToModelEdit: (providerId: String?, modelProfileId: String?) -> Unit,
    onNavigateToTranslation: () -> Unit,
    onNavigateToAiSummary: () -> Unit,
    onNavigateToAiPrompt: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showModelSheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        effects.collectLatest { effect ->
            when (effect) {
                is AiConfigEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val embeddedKiyori = io.legado.app.embedded.LocalReaderDesign.current != null

    ReaderSettingsPage(
        title = "AI 助手",
        onBack = onBackClick,
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) {
        if (embeddedKiyori) {
            SplicedColumnGroup(title = "Kiyori 原生 AI 对话") {
                ClickableSettingItem(
                    title = "打开 Kiyori AI 对话",
                    description = "复用软件完整 AI 助手、对话历史、记忆与工具能力",
                    onClick = {
                        context.startActivity(io.legado.app.embedded.ReaderHost.aiChatIntent(context))
                    },
                )
                ClickableSettingItem(
                    title = "Kiyori 模型与服务商配置",
                    description = "统一管理主软件的 AI 模型、密钥与参数",
                    onClick = {
                        context.startActivity(
                            io.legado.app.embedded.ReaderHost.aiChatIntent(
                                context = context,
                                openModelConfig = true,
                            )
                        )
                    },
                )
            }
        }

        SplicedColumnGroup(title = if (embeddedKiyori) "阅读内联 AI 服务商（摘要 / 翻译 / 重写）" else stringResource(R.string.ai_provider_database)) {
            state.providers.forEach { provider ->
                ClickableSettingItem(
                    title = provider.providerName,
                    description = provider.baseUrl,
                    option = "${provider.protocol} / ${provider.modelCount}",
                    onClick = { onNavigateToProviderEdit(provider.providerId) }
                )
            }
            ClickableSettingItem(
                title = stringResource(R.string.ai_new_provider),
                description = "添加 OpenAI 兼容或自定义服务商接口",
                onClick = { onNavigateToProviderEdit(null) }
            )
        }

        SplicedColumnGroup(title = stringResource(R.string.ai_model_database)) {
            ClickableSettingItem(
                title = stringResource(R.string.ai_current_model),
                description = state.currentModelName.ifBlank { stringResource(R.string.ai_model_not_configured) },
                onClick = {
                    if (state.models.none { it.text && it.enabled }) {
                        onNavigateToProviderEdit(null)
                    } else {
                        showModelSheet = true
                    }
                }
            )
        }

        SplicedColumnGroup(title = stringResource(R.string.ai_tasks)) {
            ClickableSettingItem(
                title = stringResource(R.string.translation_config),
                description = "配置正文与漫画翻译服务商及目标语言",
                onClick = onNavigateToTranslation
            )
            ClickableSettingItem(
                title = stringResource(R.string.ai_chapter_summary),
                description = "设置章节摘要的生成方式与篇幅",
                onClick = onNavigateToAiSummary
            )
            ClickableSettingItem(
                title = stringResource(R.string.ai_prompt_config),
                description = stringResource(R.string.ai_prompt_config_desc),
                onClick = onNavigateToAiPrompt
            )
        }
    }

    AppModalBottomSheet(
        show = showModelSheet,
        onDismissRequest = { showModelSheet = false },
        title = stringResource(R.string.ai_select_model)
    ) {
        LazyColumn {
            state.providers.filter { it.models.any { model -> model.text && model.enabled } }.forEach { provider ->
                item {
                    SplicedColumnGroup(title = provider.providerName) {
                        if (provider.models.isEmpty()) {
                            ClickableSettingItem(
                                title = stringResource(R.string.ai_no_models_imported),
                                description = stringResource(R.string.ai_fetch_and_save_models),
                                onClick = {
                                    showModelSheet = false
                                    onNavigateToProviderEdit(provider.providerId)
                                }
                            )
                        } else {
                            provider.models.filter { it.text && it.enabled }.forEach { model ->
                                ClickableSettingItem(
                                    title = model.modelName,
                                    description = model.modelId,
                                    trailingContent = if (model.isCurrent) {
                                        { TextCard(text = stringResource(R.string.ai_current)) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onIntent(AiConfigIntent.SetDefaultModel(model.modelProfileId))
                                        showModelSheet = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
