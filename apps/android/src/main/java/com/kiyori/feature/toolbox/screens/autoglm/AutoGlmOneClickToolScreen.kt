package com.kiyori.feature.toolbox.screens.autoglm

import com.kiyori.ui.components.KiyoriCompactTextField

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.ApiProviderType
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.preferences.FunctionalConfigManager
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.platform.util.AppLogger
import com.kiyori.runtime.extensions.toolpkg.PackageManager
import com.kiyori.runtime.tools.AIToolHandler
import com.kiyori.ui.components.CustomScaffold
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalResources

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoGlmOneClickToolScreen(
    navController: NavController,
    onNavigateToModelConfig: () -> Unit,
    onBack: () -> Unit = { navController.popBackStack() },
) {
    AutoGlmWorkbench(onBack = onBack,
        onModelSettings = onNavigateToModelConfig, startWithConfiguration = true)
}

@Composable
internal fun AutoGlmConfiguration(
    onNavigateToModelConfig: () -> Unit,
    onBusyChange: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val scope = rememberCoroutineScope()

    val modelConfigManager = remember { ModelConfigManager(context) }
    val functionalConfigManager = remember { FunctionalConfigManager(context) }
    val packageManager = remember {
        PackageManager.getInstance(context, AIToolHandler.getInstance(context))
    }

    var apiKeyInput by remember { mutableStateOf("") }
    var isConfiguring by remember { mutableStateOf(false) }
    val busyCallback by rememberUpdatedState(onBusyChange)
    DisposableEffect(Unit) { onDispose { onBusyChange(false) } }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var isAdvancedExpanded by remember { mutableStateOf(false) }
    var advancedEndpoint by remember { mutableStateOf("") }
    var advancedModelName by remember { mutableStateOf("") }

    val scrollState = rememberScrollState()

    fun startConfigure() {
        if (isConfiguring) return
        val apiKey = apiKeyInput.trim()
        val useAdvanced = isAdvancedExpanded
        val endpointDraft = advancedEndpoint.trim()
        val modelDraft = advancedModelName.trim()
        if (apiKey.isEmpty()) { errorMessage = localizedResources.getString(R.string.autoglm_error_empty_api_key); return }
        if (useAdvanced && (endpointDraft.isBlank() || modelDraft.isBlank())) {
            errorMessage = "自定义端点和模型名称必须同时填写。"; return
        }
        if (useAdvanced) {
            val uri = runCatching { java.net.URI(endpointDraft) }.getOrNull()
            if (uri?.scheme !in setOf("https", "http") || uri?.host.isNullOrBlank()) {
                errorMessage = "请输入完整的 HTTP / HTTPS API 端点。"; return
            }
        }
        isConfiguring = true; busyCallback(true)
        scope.launch {
            statusMessage = null
            errorMessage = null

            try {
                modelConfigManager.initializeIfNeeded()
                functionalConfigManager.initializeIfNeeded()

                val configName = localizedResources.getString(R.string.autoglm_config_name)
                val summaries = modelConfigManager.getAllConfigSummaries()
                val existing = summaries.find { it.name == configName }

                val endpoint = if (useAdvanced) {
                    endpointDraft
                } else {
                    "https://open.bigmodel.cn/api/paas/v4/chat/completions"
                }

                val modelName = if (useAdvanced) {
                    modelDraft
                } else {
                    "autoglm-phone"
                }

                val providerType = if (useAdvanced) {
                    ApiProviderType.OPENAI_GENERIC
                } else {
                    ApiProviderType.ZHIPU
                }

                val configId = if (existing != null) {
                    modelConfigManager.updateModelConfig(
                        configId = existing.id,
                        apiKey = apiKey,
                        apiEndpoint = endpoint,
                        modelName = modelName,
                        apiProviderType = providerType
                    ).id
                } else {
                    val newId = modelConfigManager.createConfig(configName)
                    modelConfigManager.updateModelConfig(
                        configId = newId,
                        apiKey = apiKey,
                        apiEndpoint = endpoint,
                        modelName = modelName,
                        apiProviderType = providerType
                    ).id
                }

                modelConfigManager.updateDirectImageProcessing(configId, true)

                // 绑定到 UI_CONTROLLER 功能
                functionalConfigManager.setConfigForFunction(
                    FunctionType.UI_CONTROLLER,
                    configId,
                    0
                )
                EnhancedAIService.refreshServiceForFunction(
                    context,
                    FunctionType.UI_CONTROLLER
                )

                // 自动应用 AutoGLM 推荐参数
                try {
                    val parameters: List<ModelParameter<*>> =
                        modelConfigManager.getModelParametersForConfig(configId).map { param ->
                            when (param.id) {
                                "temperature" -> {
                                    @Suppress("UNCHECKED_CAST")
                                    (param as ModelParameter<Float>).copy(
                                        currentValue = 0.0f,
                                        isEnabled = true
                                    ) as ModelParameter<*>
                                }

                                "top_p" -> {
                                    @Suppress("UNCHECKED_CAST")
                                    (param as ModelParameter<Float>).copy(
                                        currentValue = 0.85f,
                                        isEnabled = true
                                    ) as ModelParameter<*>
                                }

                                "frequency_penalty" -> {
                                    @Suppress("UNCHECKED_CAST")
                                    (param as ModelParameter<Float>).copy(
                                        currentValue = 0.2f,
                                        isEnabled = true
                                    ) as ModelParameter<*>
                                }

                                else -> param
                            }
                        }

                    modelConfigManager.updateParameters(configId, parameters)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    AppLogger.e("AutoGlmOneClick", "Failed to apply AutoGLM parameters", e)
                    throw IllegalStateException("模型已保存，但推荐参数未能完整应用，请检查模型设置。", e)
                }

                // 切换 AutoGLM 工具包
                try {
                    val enabledPackageNames = packageManager.getEnabledPackageNames()
                    if (enabledPackageNames.contains("automatic_ui_base")) {
                        packageManager.disablePackage("automatic_ui_base")
                    }
                    if (!packageManager.isPackageEnabled("automatic_ui_subagent")) {
                        packageManager.enablePackage("automatic_ui_subagent")
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    AppLogger.e("AutoGlmOneClick", "Failed to update packages", e)
                    throw IllegalStateException("模型已保存，但自动化脚本切换未完成，请在扩展中检查启用状态。", e)
                }

                statusMessage = localizedResources.getString(R.string.autoglm_status_success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                errorMessage = localizedResources.getString(
                    R.string.autoglm_status_error,
                    e.message ?: "unknown"
                )
            } finally {
                isConfiguring = false; busyCallback(false)
            }
        }.invokeOnCompletion { isConfiguring = false; busyCallback(false) }
    }

    fun restoreOriginalAutomation() {
        if (isConfiguring) return
        isConfiguring = true; busyCallback(true)
        scope.launch {
            statusMessage = null
            errorMessage = null
            try {
                val enabledPackageNames = packageManager.getEnabledPackageNames()
                if (!enabledPackageNames.contains("automatic_ui_base")) {
                    packageManager.enablePackage("automatic_ui_base")
                }
                if (packageManager.isPackageEnabled("automatic_ui_subagent")) {
                    packageManager.disablePackage("automatic_ui_subagent")
                }

                statusMessage = localizedResources.getString(R.string.autoglm_restore_success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                AppLogger.e("AutoGlmOneClick", "Failed to restore base packages", e)
                errorMessage = localizedResources.getString(
                    R.string.autoglm_status_error,
                    e.message ?: "unknown"
                )
            } finally {
                isConfiguring = false; busyCallback(false)
            }
        }.invokeOnCompletion { isConfiguring = false; busyCallback(false) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(scrollState)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.AutoMode,
                contentDescription = null,
                tint = kiyoriIconColor(Icons.Default.AutoMode)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.autoglm_one_click_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = stringResource(R.string.autoglm_one_click_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Card {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = stringResource(R.string.autoglm_step1_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.autoglm_step1_warning),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.autoglm_step1_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = onNavigateToModelConfig) {
                    Text(stringResource(R.string.autoglm_go_to_model_config))
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = stringResource(R.string.autoglm_step2_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val apiKeyUrl = "https://open.bigmodel.cn/usercenter/apikeys"
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(apiKeyUrl))
                            try {
                                context.startActivity(intent)
                            } catch (failure: Exception) {
                                AppLogger.e("AutoGlmOneClick", "Unable to open API key center", failure)
                                errorMessage = "无法打开浏览器，请检查默认浏览器设置。"
                            }
                        }
                    ) {
                        Text(stringResource(R.string.autoglm_open_apikey_center))
                    }
                    Text(
                        text = stringResource(R.string.autoglm_open_apikey_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = stringResource(R.string.autoglm_step3_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                KiyoriCompactTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    enabled = !isConfiguring,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(stringResource(R.string.autoglm_api_key_placeholder))
                    },
                    singleLine = true
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = { isAdvancedExpanded = !isAdvancedExpanded },
                    enabled = !isConfiguring
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isAdvancedExpanded) {
                            stringResource(R.string.autoglm_hide_advanced)
                        } else {
                            stringResource(R.string.autoglm_show_advanced)
                        }
                    )
                }

                if (isAdvancedExpanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    KiyoriCompactTextField(
                        value = advancedEndpoint,
                        onValueChange = { advancedEndpoint = it },
                        enabled = !isConfiguring,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.autoglm_custom_endpoint)) },
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    KiyoriCompactTextField(
                        value = advancedModelName,
                        onValueChange = { advancedModelName = it },
                        enabled = !isConfiguring,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.autoglm_model_name)) },
                        singleLine = true
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { startConfigure() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isConfiguring
                ) {
                    if (isConfiguring) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.autoglm_status_running))
                    } else {
                        Text(stringResource(R.string.autoglm_one_click_button))
                    }
                }
            }
        }

        Card {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = stringResource(R.string.autoglm_step4_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.autoglm_step4_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { restoreOriginalAutomation() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isConfiguring
                ) {
                    Text(stringResource(R.string.autoglm_restore_original))
                }
            }
        }

        statusMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = kiyoriIconColor(Icons.Default.CheckCircle)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        errorMessage?.let { msg ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Error,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }
    }
}
