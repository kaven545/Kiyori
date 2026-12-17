@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.kiyori.feature.settings.sections

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.data.model.ModelConfigData
import com.ai.assistance.operit.data.model.ModelParameter
import com.ai.assistance.operit.data.model.ParameterCategory
import com.ai.assistance.operit.data.model.ParameterValueType
import com.ai.assistance.operit.data.model.StandardModelParameters
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.kiyori.data.preferences.ModelConfigManager
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.settings.ModelConfigSaveCoordinator
import com.kiyori.feature.settings.RegisterModelConfigSaveAction
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.chat.resolveUiModelCapabilityProfile
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.kiyoriIconColor
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Composable
fun ModelParametersSection(
        config: ModelConfigData,
        configManager: ModelConfigManager,
        saveCoordinator: ModelConfigSaveCoordinator,
        showNotification: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var showAddParameterDialog by remember { mutableStateOf(false) }
    val latestConfig by rememberUpdatedState(config)
    val currentShowNotification by rememberUpdatedState(showNotification)

    // 参数状态
    var parameters by remember(config.id) { mutableStateOf<List<ModelParameter<*>>>(emptyList()) }
    var parametersLoaded by remember(config.id) { mutableStateOf(false) }
    var lastSavedSignature by remember(config.id) { mutableStateOf<String?>(null) }

    // 参数错误状态
    val parameterErrors = remember(config.id) { mutableStateMapOf<String, String>() }
    val parameterSaveMutex = remember(config.id) { Mutex() }
    val parameterAutoSaveRequests =
        remember(config.id) { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }

    // 获取字符串资源
    val maxTokensName = stringResource(R.string.max_tokens_name)
    val maxTokensDescription = stringResource(R.string.max_tokens_description)
    val temperatureName = stringResource(R.string.temperature_name)
    val temperatureDescription = stringResource(R.string.temperature_description)
    val topPName = stringResource(R.string.top_p_name)
    val topPDescription = stringResource(R.string.top_p_description)
    val topKName = stringResource(R.string.top_k_name)
    val topKDescription = stringResource(R.string.top_k_description)
    val presencePenaltyName = stringResource(R.string.presence_penalty_name)
    val presencePenaltyDescription = stringResource(R.string.presence_penalty_description)
    val frequencyPenaltyName = stringResource(R.string.frequency_penalty_name)
    val frequencyPenaltyDescription = stringResource(R.string.frequency_penalty_description)
    val repetitionPenaltyName = stringResource(R.string.repetition_penalty_name)
    val repetitionPenaltyDescription = stringResource(R.string.repetition_penalty_description)
    val parametersSavedText = stringResource(R.string.parameters_saved)
    val parametersResetText = stringResource(R.string.parameters_reset)
    val resetParametersText = stringResource(R.string.reset_parameters)
    val saveParametersText = stringResource(R.string.save_parameters)
    val valueText = stringResource(R.string.value)
    val rangeFormatText = stringResource(R.string.range_format)

    // 自定义参数相关字符串资源
    val customParameterAddedText = stringResource(R.string.custom_parameter_added)
    val addCustomParameterFailedText = stringResource(R.string.add_custom_parameter_failed)
    val addCustomParameterText = stringResource(R.string.add_custom_parameter)
    val customParametersSectionText = stringResource(R.string.custom_parameters_section)
    val customParameterUpdatedText = stringResource(R.string.custom_parameter_updated)
    val saveFailedText = stringResource(R.string.save_failed)

    fun markParametersChanged() {
        if (parametersLoaded) {
            parameterAutoSaveRequests.tryEmit(Unit)
        }
    }

    suspend fun persistCurrentParameters() {
        if (!parametersLoaded) return
        parameterSaveMutex.withLock {
            val snapshot = parameters
            val signature = snapshot.toString()
            if (signature == lastSavedSignature) return@withLock
            try {
                val current = latestConfig
                withContext(Dispatchers.IO) {
                    configManager.updateParameters(current.id, snapshot)
                }
                EnhancedAIService.refreshAllServices(configManager.appContext)
                lastSavedSignature = signature
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("ModelParametersSection", "Failed to save model parameters", e)
                currentShowNotification(
                    saveFailedText + (e.message?.let { ": $it" } ?: "")
                )
            }
        }
    }

    RegisterModelConfigSaveAction(
        coordinator = saveCoordinator,
        key = "parameters:${config.id}"
    ) { persistCurrentParameters() }

    LaunchedEffect(config.id) {
        parameterAutoSaveRequests
            .debounce(600)
            .collect { persistCurrentParameters() }
    }

    // 初始化参数
    LaunchedEffect(config) {
        val context = configManager.appContext

        val standardParams: List<ModelParameter<*>> =
            StandardModelParameters.DEFINITIONS.map { definition ->
                val name =
                    if (definition.nameResId != 0) context.getString(definition.nameResId)
                    else definition.name
                val description =
                    if (definition.descriptionResId != 0) context.getString(definition.descriptionResId)
                    else definition.description

                val (currentValue, isEnabled) =
                    when (definition.id) {
                        "max_tokens" -> config.maxTokens to config.maxTokensEnabled
                        "temperature" -> config.temperature to config.temperatureEnabled
                        "top_p" -> config.topP to config.topPEnabled
                        "top_k" -> config.topK to config.topKEnabled
                        "presence_penalty" -> config.presencePenalty to config.presencePenaltyEnabled
                        "frequency_penalty" ->
                            config.frequencyPenalty to config.frequencyPenaltyEnabled
                        "repetition_penalty" ->
                            config.repetitionPenalty to config.repetitionPenaltyEnabled
                        else -> definition.defaultValue to false
                    }

                ModelParameter(
                    id = definition.id,
                    name = name,
                    apiName = definition.apiName,
                    description = description,
                    defaultValue = definition.defaultValue,
                    currentValue = currentValue,
                    isEnabled = isEnabled,
                    valueType = definition.valueType,
                    minValue = definition.minValue,
                    maxValue = definition.maxValue,
                    category = definition.category
                )
            }

        val paramList = standardParams.toMutableList()

        // 添加自定义参数
        if (config.hasCustomParameters &&
            config.customParameters.isNotBlank() &&
            config.customParameters != "[]"
        ) {
            try {
                val json = Json {
                    ignoreUnknownKeys = true
                    isLenient = true
                }
                val customParamsList =
                    json.decodeFromString<List<com.ai.assistance.operit.data.model.CustomParameterData>>(
                        config.customParameters
                    )
                for (customParam in customParamsList) {
                    try {
                        paramList.add(convertCustomParameterDataToModelParameter(customParam))
                    } catch (e: Exception) {
                        AppLogger.e(
                            "ModelParametersSection",
                            "Skipping invalid persisted custom parameter '${customParam.id}'",
                            e,
                        )
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(
                    "ModelParametersSection",
                    "Failed to decode persisted custom parameters",
                    e,
                )
            }
        }

        val persistedSignature = paramList.toString()
        val localSignature = parameters.toString()
        when {
            !parametersLoaded -> {
                parameters = paramList
                parametersLoaded = true
                lastSavedSignature = persistedSignature
                parameterErrors.clear()
            }
            persistedSignature == localSignature -> {
                // Own save echo: keep the local draft and remember the persisted signature.
                lastSavedSignature = persistedSignature
            }
            persistedSignature != lastSavedSignature -> {
                // External reset/import replaced this config: refresh the editor state.
                parameters = paramList
                lastSavedSignature = persistedSignature
                parameterErrors.clear()
            }
            // Otherwise a local edit is still pending the debounce; keep it.
        }
    }

    // 更新参数值
    val updateParameterValue = { parameterId: String, newValue: Any ->
        val newParameters =
                parameters.map { p ->
                    if (p.id == parameterId) {
                        p.withCurrentValue(newValue)
                    } else {
                        p
                    }
                }
        parameters = newParameters
        markParametersChanged()
    }

    // 切换参数启用状态
    val toggleParameter = { parameterId: String, isEnabled: Boolean ->
        val newParameters =
                parameters.map { p ->
                    if (p.id == parameterId) {
                        p.copyErased(isEnabled = isEnabled)
                    } else {
                        p
                    }
                }
        parameters = newParameters
        markParametersChanged()
    }

    // 重置所有参数
    val resetParameters = {
        scope.launch {
            // 重置所有参数为默认值
            val resetParams =
                    parameters.map { param ->
                        param.copyErased(
                            currentValue = param.defaultValue,
                            isEnabled = false
                        )
                    }
            parameters = resetParams
            parameterErrors.clear()
            persistCurrentParameters()
            if (lastSavedSignature == resetParams.toString()) {
                showNotification(parametersResetText)
            }
        }
    }

    // 分类参数
    val generationParams = parameters.filter { it.category == ParameterCategory.GENERATION && !it.isCustom }
    val creativityParams = parameters.filter { it.category == ParameterCategory.CREATIVITY && !it.isCustom }
    val repetitionParams = parameters.filter { it.category == ParameterCategory.REPETITION && !it.isCustom }
    val customParams = parameters.filter { it.isCustom }

    // 状态
    var parameterToEdit by remember { mutableStateOf<com.ai.assistance.operit.data.model.CustomParameterData?>(null) }

    if (showAddParameterDialog || parameterToEdit != null) {
        AddCustomParameterDialog(
            existingParam = parameterToEdit,
            onDismiss = {
                showAddParameterDialog = false
                parameterToEdit = null
            },
            onSave = { newParamData ->
                val editingExisting = parameterToEdit != null
                scope.launch {
                    try {
                        val updatedParameters = if (editingExisting) {
                            // 更新现有参数
                            parameters.map {
                                if (it.id == newParamData.id) {
                                    convertCustomParameterDataToModelParameter(newParamData)
                                } else {
                                    it
                                }
                            }
                        } else {
                            // 添加新参数
                            val newModelParam = convertCustomParameterDataToModelParameter(newParamData)
                            parameters + newModelParam
                        }
                        parameters = updatedParameters
                        parameterErrors.remove(newParamData.id)

                        // 保存到存储
                        persistCurrentParameters()

                        if (lastSavedSignature == updatedParameters.toString()) {
                            showNotification(
                                if (editingExisting) customParameterUpdatedText else customParameterAddedText
                            )
                        }
                    } catch (e: Exception) {
                        AppLogger.e(
                            "ModelParametersSection",
                            "Failed to convert custom parameter before saving",
                            e,
                        )
                        showNotification(
                            addCustomParameterFailedText.format(
                                e.message ?: "Unknown error"
                            )
                        )
                    } finally {
                        showAddParameterDialog = false
                        parameterToEdit = null
                    }
                }
            }
        )
    }

    // UI部分
    var parametersExpanded by rememberSaveable { mutableStateOf(false) }
    
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
            shape = KiyoriUiShapes.control,
            colors = CardDefaults.cardColors(containerColor = kiyoriSurfaceColors().card),
            elevation = CardDefaults.cardElevation(defaultElevation = KiyoriSurfaceTokens.flatElevation)
    ) {
        Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 标题
            Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                            .fillMaxWidth()
                            .clickable { parametersExpanded = !parametersExpanded }
            ) {
                Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = null,
                        tint = kiyoriIconColor(Icons.Outlined.Tune)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.model_parameters_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                        imageVector = if (parametersExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (parametersExpanded) stringResource(id = R.string.model_config_collapse) else stringResource(id = R.string.model_config_expand),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                    visible = parametersExpanded,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val hasRequiredReasoningModel = remember(
                        config.modelName,
                        config.apiProviderType,
                        config.apiProtocol,
                        config.apiEndpoint,
                    ) {
                        com.ai.assistance.operit.data.model.getModelList(config.modelName).any { model ->
                            val profile = resolveUiModelCapabilityProfile(
                                providerType = config.apiProviderType,
                                apiProtocol = config.apiProtocol,
                                modelName = model,
                                apiEndpoint = config.apiEndpoint,
                            )
                            profile != null && profile.supportsReasoning && !profile.supportsDisabledThinking
                        }
                    }
                    if (hasRequiredReasoningModel) {
                        Text(
                            text = stringResource(R.string.settings_gpt_required_reasoning),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    // 参数描述
                    Text(
                        text = stringResource(R.string.parameters_description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val parameterTabs = listOf(
                            ParameterTab(
                                    id = "generation",
                                    title = stringResource(R.string.generation_parameters),
                                    icon = Icons.Default.AutoFixHigh,
                                    category = ParameterCategory.GENERATION
                            ),
                            ParameterTab(
                                    id = "creativity",
                                    title = stringResource(R.string.creativity_parameters),
                                    icon = Icons.Default.Lightbulb,
                                    category = ParameterCategory.CREATIVITY
                            ),
                            ParameterTab(
                                    id = "repetition",
                                    title = stringResource(R.string.repetition_parameters),
                                    icon = Icons.Default.Repeat,
                                    category = ParameterCategory.REPETITION
                            ),
                            ParameterTab(
                                    id = "custom",
                                    title = customParametersSectionText,
                                    icon = Icons.Outlined.Settings,
                                    category = ParameterCategory.OTHER,
                                    isCustom = true
                            )
                    )

                    var selectedTabIndex by remember(config.id) { mutableIntStateOf(0) }

                    SecondaryScrollableTabRow(
                            selectedTabIndex = selectedTabIndex,
                            edgePadding = 0.dp,
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 40.dp)
                                    .padding(vertical = 2.dp),
                            indicator = {
                                TabRowDefaults.SecondaryIndicator(
                                        Modifier.tabIndicatorOffset(selectedTabIndex),
                                        color = MaterialTheme.colorScheme.primary
                                )
                            }
                    ) {
                        parameterTabs.forEachIndexed { index, tab ->
                            Tab(
                                    selected = selectedTabIndex == index,
                                    onClick = { selectedTabIndex = index },
                                    modifier = Modifier.heightIn(min = 40.dp),
                                    text = {
                                        Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                    imageVector = tab.icon,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                    text = tab.title,
                                                    style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }
                            )
                        }
                    }

                    Crossfade(targetState = parameterTabs[selectedTabIndex].id, modifier = Modifier.fillMaxWidth()) { tabId ->
                        val currentTab = parameterTabs.first { it.id == tabId }
                        val displayedParams =
                                when {
                                    currentTab.isCustom -> customParams
                                    currentTab.category == ParameterCategory.GENERATION -> generationParams
                                    currentTab.category == ParameterCategory.CREATIVITY -> creativityParams
                                    currentTab.category == ParameterCategory.REPETITION -> repetitionParams
                                    else -> emptyList()
                                }

                        if (displayedParams.isEmpty()) {
                            ParametersEmptyState(
                                    message =
                                            if (currentTab.isCustom)
                                                stringResource(R.string.parameters_empty_custom)
                                            else
                                                stringResource(R.string.parameters_empty_category)
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                displayedParams.forEach { parameter ->
                                    key(parameter.id, parameter.valueType) {
                                        ParameterItem(
                                            parameter = parameter,
                                            onValueChange = { newValue ->
                                                updateParameterValue(parameter.id, newValue)
                                            },
                                            onToggle = { isEnabled ->
                                                toggleParameter(parameter.id, isEnabled)
                                            },
                                            onEditClick = {
                                                if (parameter.isCustom) {
                                                    parameterToEdit =
                                                            modelParameterToCustomParameterData(parameter)
                                                }
                                            },
                                            onDeleteClick = {
                                                if (parameter.isCustom) {
                                                    scope.launch {
                                                        val updatedParameters =
                                                                parameters.filterNot { it.id == parameter.id }
                                                        parameters = updatedParameters
                                                        parameterErrors.remove(parameter.id)
                                                        persistCurrentParameters()
                                                    }
                                                }
                                            },
                                            error = parameterErrors[parameter.id],
                                            onErrorChange = { error ->
                                                if (error != null) {
                                                    parameterErrors[parameter.id] = error
                                                } else {
                                                    parameterErrors.remove(parameter.id)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 操作按钮
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { resetParameters() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(resetParametersText)
                        }
                        
                        Button(
                            onClick = { showAddParameterDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(addCustomParameterText)
                        }
                    }
                }
            }
        }
    }
}

private fun ModelParameter<*>.withCurrentValue(newValue: Any): ModelParameter<*> {
    val valueMatchesType =
        when (valueType) {
            ParameterValueType.INT -> newValue is Int
            ParameterValueType.FLOAT -> newValue is Float
            ParameterValueType.STRING,
            ParameterValueType.OBJECT -> newValue is String
            ParameterValueType.BOOLEAN -> newValue is Boolean
        }
    require(valueMatchesType) {
        "Parameter '$id' received ${newValue::class.java.name} for $valueType"
    }
    return copyErased(currentValue = newValue)
}

@Suppress("UNCHECKED_CAST")
private fun ModelParameter<*>.copyErased(
    currentValue: Any? = this.currentValue,
    isEnabled: Boolean = this.isEnabled
): ModelParameter<*> {
    // The list is intentionally heterogeneous; valueType validates writes before this erased copy.
    return (this as ModelParameter<Any?>).copy(
        currentValue = currentValue,
        isEnabled = isEnabled
    )
}

private inline fun <reified T : Any> ModelParameter<*>.requireCurrentValue(): T {
    return currentValue as? T
        ?: error("Parameter '$id' has ${currentValue?.javaClass?.name} for $valueType")
}

// Helper function to convert CustomParameterData to ModelParameter<*>
private fun convertCustomParameterDataToModelParameter(
    customParam: com.ai.assistance.operit.data.model.CustomParameterData
): ModelParameter<*> {
    return when (ParameterValueType.valueOf(customParam.valueType)) {
        ParameterValueType.INT -> {
            val defaultInt = customParam.defaultValue.trim().toIntOrNull() ?: 0
            ModelParameter(
                id = customParam.id,
                name = customParam.name,
                apiName = customParam.apiName,
                description = customParam.description,
                defaultValue = defaultInt,
                currentValue = customParam.currentValue.trim().toIntOrNull() ?: defaultInt,
                isEnabled = customParam.isEnabled,
                valueType = ParameterValueType.INT,
                minValue = customParam.minValue?.trim()?.toIntOrNull(),
                maxValue = customParam.maxValue?.trim()?.toIntOrNull(),
                category = ParameterCategory.valueOf(customParam.category),
                isCustom = true
            )
        }

        ParameterValueType.FLOAT -> {
            val defaultFloat = ModelConfigInputPolicy.parseDecimal(customParam.defaultValue) ?: 0f
            ModelParameter(
                id = customParam.id,
                name = customParam.name,
                apiName = customParam.apiName,
                description = customParam.description,
                defaultValue = defaultFloat,
                currentValue = ModelConfigInputPolicy.parseDecimal(customParam.currentValue) ?: defaultFloat,
                isEnabled = customParam.isEnabled,
                valueType = ParameterValueType.FLOAT,
                minValue = customParam.minValue?.let(ModelConfigInputPolicy::parseDecimal),
                maxValue = customParam.maxValue?.let(ModelConfigInputPolicy::parseDecimal),
                category = ParameterCategory.valueOf(customParam.category),
                isCustom = true
            )
        }

        ParameterValueType.STRING -> {
            ModelParameter(
                id = customParam.id,
                name = customParam.name,
                apiName = customParam.apiName,
                description = customParam.description,
                defaultValue = customParam.defaultValue,
                currentValue = customParam.currentValue,
                isEnabled = customParam.isEnabled,
                valueType = ParameterValueType.STRING,
                category = ParameterCategory.valueOf(customParam.category),
                isCustom = true
            )
        }

        ParameterValueType.BOOLEAN -> {
            ModelParameter(
                id = customParam.id,
                name = customParam.name,
                apiName = customParam.apiName,
                description = customParam.description,
                defaultValue = customParam.defaultValue.trim().toBoolean(),
                currentValue = customParam.currentValue.trim().toBoolean(),
                isEnabled = customParam.isEnabled,
                valueType = ParameterValueType.BOOLEAN,
                category = ParameterCategory.valueOf(customParam.category),
                isCustom = true
            )
        }

        ParameterValueType.OBJECT -> {
            ModelParameter(
                id = customParam.id,
                name = customParam.name,
                apiName = customParam.apiName,
                description = customParam.description,
                defaultValue = customParam.defaultValue,
                currentValue = customParam.currentValue,
                isEnabled = customParam.isEnabled,
                valueType = ParameterValueType.OBJECT,
                category = ParameterCategory.valueOf(customParam.category),
                isCustom = true
            )
        }
    }
}

// Helper function to convert ModelParameter<*> to CustomParameterData
private fun modelParameterToCustomParameterData(
    param: ModelParameter<*>
): com.ai.assistance.operit.data.model.CustomParameterData {
    return com.ai.assistance.operit.data.model.CustomParameterData(
        id = param.id,
        name = param.name,
        apiName = param.apiName,
        description = param.description,
        defaultValue = param.defaultValue.toString(),
        currentValue = param.currentValue.toString(),
        isEnabled = param.isEnabled,
        valueType = param.valueType.name,
        minValue = param.minValue?.toString(),
        maxValue = param.maxValue?.toString(),
        category = param.category.name
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddCustomParameterDialog(
    onDismiss: () -> Unit,
    onSave: (com.ai.assistance.operit.data.model.CustomParameterData) -> Unit,
    existingParam: com.ai.assistance.operit.data.model.CustomParameterData? = null
) {
    val isEditing = existingParam != null

    var name by remember { mutableStateOf(existingParam?.name ?: "") }
    var apiName by remember { mutableStateOf(existingParam?.apiName ?: "") }
    var description by remember { mutableStateOf(existingParam?.description ?: "") }
    var valueType by remember {
        mutableStateOf(
            existingParam?.valueType?.let { ParameterValueType.valueOf(it) }
                ?: ParameterValueType.STRING
        )
    }
    var defaultValue by remember { mutableStateOf(existingParam?.defaultValue ?: "") }
    var minValue by remember { mutableStateOf(existingParam?.minValue ?: "") }
    var maxValue by remember { mutableStateOf(existingParam?.maxValue ?: "") }
    var category by remember {
        mutableStateOf(
            existingParam?.category?.let { ParameterCategory.valueOf(it) }
                ?: ParameterCategory.GENERATION
        )
    }

    var nameError by remember { mutableStateOf<String?>(null) }
    var defaultValueError by remember { mutableStateOf<String?>(null) }
    var minValueError by remember { mutableStateOf<String?>(null) }
    var maxValueError by remember { mutableStateOf<String?>(null) }

    // Dropdown states
    var valueTypeExpanded by remember { mutableStateOf(false) }
    var categoryExpanded by remember { mutableStateOf(false) }

    // String resources
    val dialogTitle = if (isEditing) {
        stringResource(R.string.edit_custom_parameter)
    } else {
        stringResource(R.string.add_custom_parameter)
    }
    val parameterNameText = stringResource(R.string.parameter_name)
    val parameterApiNameText = stringResource(R.string.parameter_api_name)
    val parameterDescriptionText = stringResource(R.string.parameter_description)
    val parameterTypeText = stringResource(R.string.parameter_type)
    val parameterDefaultValueText = stringResource(R.string.parameter_default_value)
    val parameterMinValueText = stringResource(R.string.parameter_min_value)
    val parameterMaxValueText = stringResource(R.string.parameter_max_value)
    val parameterCategoryText = stringResource(R.string.parameter_category)

    val parameterNameRequiredText = stringResource(R.string.parameter_name_required)
    val saveText = stringResource(R.string.save)
    val cancelText = stringResource(R.string.cancel)
    val mustBeIntegerText = stringResource(R.string.must_be_integer)
    val mustBeFloatText = stringResource(R.string.must_be_float)
    val mustBeBooleanText = stringResource(R.string.must_be_boolean)
    val mustBeJsonText = stringResource(R.string.must_be_valid_json)
    val rangeFormatText = stringResource(R.string.parameter_range_format)

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // 参数名称 - 总是显示
                KiyoriOutlinedTextField(
                    value = name,
                    onValueChange = { 
                        name = it
                        // 如果是创建模式，自动设置 apiName
                        if (!isEditing) {
                            apiName = it.replace(" ", "_").lowercase(java.util.Locale.ROOT)
                        }
                    },
                    label = { Text(parameterNameText) },
                    isError = nameError != null,
                    modifier = Modifier.fillMaxWidth()
                )
                nameError?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                // Value Type Dropdown - 总是显示
                ExposedDropdownMenuBox(
                    expanded = valueTypeExpanded,
                    onExpandedChange = { valueTypeExpanded = !valueTypeExpanded }
                ) {
                    KiyoriOutlinedTextField(
                        value = valueType.toDisplayString(),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(parameterTypeText) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = valueTypeExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = valueTypeExpanded,
                        onDismissRequest = { valueTypeExpanded = false }
                    ) {
                        ParameterValueType.values().forEach { type ->
                            DropdownMenuItem(
                                text = { Text(type.toDisplayString()) },
                                onClick = {
                                    valueType = type
                                    valueTypeExpanded = false
                                    // Reset default value
                                    defaultValue = when (type) {
                                        ParameterValueType.INT -> "0"
                                        ParameterValueType.FLOAT -> "0.0"
                                        ParameterValueType.STRING -> ""
                                        ParameterValueType.BOOLEAN -> "true"
                                        ParameterValueType.OBJECT -> "{}"
                                    }
                                    minValue = ""
                                    maxValue = ""
                                    defaultValueError = null
                                    minValueError = null
                                    maxValueError = null
                                }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                // Default Value - 总是显示
                KiyoriOutlinedTextField(
                    value = defaultValue,
                    onValueChange = {
                        defaultValue = it
                        // 实时校验 JSON 格式（仅在对象类型时）
                        if (valueType == ParameterValueType.OBJECT) {
                            val isValid = ModelConfigInputPolicy.isValidObjectParameterJson(it)
                            defaultValueError = if (isValid) null else mustBeJsonText
                        } else {
                            defaultValueError = null
                        }
                    },
                    label = { Text(parameterDefaultValueText) },
                    isError = defaultValueError != null,
                    modifier = Modifier.fillMaxWidth()
                )
                defaultValueError?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                // 以下字段只在编辑模式下显示
                if (isEditing) {
                    KiyoriOutlinedTextField(
                        value = apiName,
                        onValueChange = { apiName = it },
                        label = { Text(parameterApiNameText) },
                        placeholder = { Text(stringResource(R.string.api_name_placeholder)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    KiyoriOutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text(parameterDescriptionText) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    // Min/Max Value
                    Row(Modifier.fillMaxWidth()) {
                        KiyoriOutlinedTextField(
                            value = minValue,
                            onValueChange = {
                                minValue = it
                                minValueError = null
                            },
                            label = { Text(parameterMinValueText) },
                            isError = minValueError != null,
                            modifier = Modifier.weight(1f),
                            enabled = valueType == ParameterValueType.INT || valueType == ParameterValueType.FLOAT
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                        KiyoriOutlinedTextField(
                            value = maxValue,
                            onValueChange = {
                                maxValue = it
                                maxValueError = null
                            },
                            label = { Text(parameterMaxValueText) },
                            isError = maxValueError != null,
                            modifier = Modifier.weight(1f),
                            enabled = valueType == ParameterValueType.INT || valueType == ParameterValueType.FLOAT
                        )
                    }
                    if (minValueError != null || maxValueError != null) {
                        Row(Modifier.fillMaxWidth()) {
                           Text(
                               text = minValueError ?: "",
                               color = MaterialTheme.colorScheme.error,
                               style = MaterialTheme.typography.bodySmall,
                               modifier = Modifier.weight(1f)
                           )
                           Spacer(modifier = Modifier.width(8.dp))
                           Text(
                               text = maxValueError ?: "",
                               color = MaterialTheme.colorScheme.error,
                               style = MaterialTheme.typography.bodySmall,
                               modifier = Modifier.weight(1f)
                           )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                }

                // Category Dropdown - 创建/编辑均显示
                Spacer(modifier = Modifier.height(8.dp))
                ExposedDropdownMenuBox(
                    expanded = categoryExpanded,
                    onExpandedChange = { categoryExpanded = !categoryExpanded }
                ) {
                    KiyoriOutlinedTextField(
                        value = category.toDisplayString(),
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(parameterCategoryText) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                        modifier = Modifier
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = categoryExpanded,
                        onDismissRequest = { categoryExpanded = false }
                    ) {
                        ParameterCategory.values().forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.toDisplayString()) },
                                onClick = {
                                    category = cat
                                    categoryExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    var hasError = false
                    // Reset errors
                    nameError = null
                    defaultValueError = null
                    minValueError = null
                    maxValueError = null

                    if (name.isBlank()) {
                        nameError = parameterNameRequiredText
                        hasError = true
                    }

                    // Value validation
                    val numericType =
                        valueType == ParameterValueType.INT || valueType == ParameterValueType.FLOAT
                    when (valueType) {
                        ParameterValueType.INT -> {
                            val parsedDefault = defaultValue.trim().toIntOrNull()
                            val parsedMin = if (minValue.isNotBlank()) minValue.trim().toIntOrNull() else null
                            val parsedMax = if (maxValue.isNotBlank()) maxValue.trim().toIntOrNull() else null
                            if (parsedDefault == null) {
                                defaultValueError = mustBeIntegerText
                                hasError = true
                            }
                            if (minValue.isNotBlank() && minValue.toIntOrNull() == null) {
                                minValueError = mustBeIntegerText
                                hasError = true
                            }
                            if (maxValue.isNotBlank() && maxValue.toIntOrNull() == null) {
                                maxValueError = mustBeIntegerText
                                hasError = true
                            }
                            if (parsedMin != null && parsedMax != null && parsedMin > parsedMax) {
                                maxValueError = rangeFormatText.format(parsedMin, parsedMax)
                                hasError = true
                            } else if (
                                parsedDefault != null &&
                                    ((parsedMin != null && parsedDefault < parsedMin) ||
                                        (parsedMax != null && parsedDefault > parsedMax))
                            ) {
                                defaultValueError =
                                    rangeFormatText.format(
                                        parsedMin ?: minValue.trim().ifBlank { "…" },
                                        parsedMax ?: maxValue.trim().ifBlank { "…" }
                                    )
                                hasError = true
                            }
                        }
                        ParameterValueType.FLOAT -> {
                            val parsedDefault = ModelConfigInputPolicy.parseDecimal(defaultValue)
                            val parsedMin = ModelConfigInputPolicy.parseDecimal(minValue)
                            val parsedMax = ModelConfigInputPolicy.parseDecimal(maxValue)
                            if (parsedDefault == null) {
                                defaultValueError = mustBeFloatText
                                hasError = true
                            }
                            if (minValue.isNotBlank() && parsedMin == null) {
                                minValueError = mustBeFloatText
                                hasError = true
                            }
                            if (maxValue.isNotBlank() && parsedMax == null) {
                                maxValueError = mustBeFloatText
                                hasError = true
                            }
                            if (parsedMin != null && parsedMax != null && parsedMin > parsedMax) {
                                maxValueError = rangeFormatText.format(parsedMin, parsedMax)
                                hasError = true
                            } else if (
                                parsedDefault != null &&
                                    ((parsedMin != null && parsedDefault < parsedMin) ||
                                        (parsedMax != null && parsedDefault > parsedMax))
                            ) {
                                defaultValueError =
                                    rangeFormatText.format(
                                        parsedMin ?: minValue.trim().ifBlank { "…" },
                                        parsedMax ?: maxValue.trim().ifBlank { "…" }
                                    )
                                hasError = true
                            }
                        }
                        ParameterValueType.BOOLEAN -> {
                            if (
                                defaultValue.trim().lowercase() != "true" &&
                                defaultValue.trim().lowercase() != "false"
                            ) {
                                defaultValueError = mustBeBooleanText
                                hasError = true
                            }
                        }
                        ParameterValueType.STRING -> {
                            // No validation needed for string
                        }
                        ParameterValueType.OBJECT -> {
                            if (!ModelConfigInputPolicy.isValidObjectParameterJson(defaultValue)) {
                                defaultValueError = mustBeJsonText
                                hasError = true
                            }
                        }
                    }

                    if (hasError) return@Button

                    val newParam =
                        com.ai.assistance.operit.data.model.CustomParameterData(
                            id = existingParam?.id ?: UUID.randomUUID().toString(),
                            name = name,
                            apiName = if (apiName.isBlank()) name.replace(" ", "_").lowercase() else apiName,
                            description = description,
                            defaultValue = defaultValue,
                            currentValue =
                                ModelConfigInputPolicy.currentValueForTypeSwitch(
                                    originalTypeName = existingParam?.valueType,
                                    originalValue = existingParam?.currentValue,
                                    newType = valueType,
                                    newDefaultValue = defaultValue,
                                    newMinValue = if (numericType) minValue.ifBlank { null } else null,
                                    newMaxValue = if (numericType) maxValue.ifBlank { null } else null,
                                ),
                            isEnabled = existingParam?.isEnabled ?: true,
                            valueType = valueType.name,
                            minValue = if (numericType) minValue.ifBlank { null } else null,
                            maxValue = if (numericType) maxValue.ifBlank { null } else null,
                            category = category.name
                        )
                    onSave(newParam)
                }
            ) {
                Text(saveText)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(cancelText) } }
    )
}

@Composable
private fun ParameterValueType.toDisplayString(): String {
    return when (this) {
        ParameterValueType.INT -> stringResource(R.string.value_type_int)
        ParameterValueType.FLOAT -> stringResource(R.string.value_type_float)
        ParameterValueType.STRING -> stringResource(R.string.value_type_string)
        ParameterValueType.BOOLEAN -> stringResource(R.string.value_type_boolean)
        ParameterValueType.OBJECT -> stringResource(R.string.value_type_object)
    }
}

@Composable
private fun ParameterCategory.toDisplayString(): String {
    return when (this) {
        ParameterCategory.GENERATION -> stringResource(R.string.generation_parameters)
        ParameterCategory.CREATIVITY -> stringResource(R.string.creativity_parameters)
        ParameterCategory.REPETITION -> stringResource(R.string.repetition_parameters)
        ParameterCategory.OTHER -> stringResource(R.string.other_parameters)
    }
}

private data class ParameterTab(
        val id: String,
        val title: String,
        val icon: ImageVector,
        val category: ParameterCategory?,
        val isCustom: Boolean = false
)

@Composable
private fun ParametersEmptyState(message: String) {
    Surface(
            modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
            shape = KiyoriUiShapes.control,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
    ) {
        Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
        ) {
            Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ParameterItem(
        parameter: ModelParameter<*>,
        onValueChange: (Any) -> Unit,
        onToggle: (Boolean) -> Unit,
        onEditClick: () -> Unit,
        onDeleteClick: () -> Unit,
        error: String? = null,
        onErrorChange: (String?) -> Unit
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    
    val valueText = stringResource(R.string.parameter_value)
    val rangeFormatText = stringResource(R.string.parameter_range_format)
    val mustBeIntegerText = stringResource(R.string.must_be_integer)
    val mustBeFloatText = stringResource(R.string.must_be_float)
    val mustBeJsonText = stringResource(R.string.must_be_valid_json)

    Surface(
            modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
            shape = KiyoriUiShapes.control,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                            text = parameter.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                    )

                    if (parameter.description.isNotEmpty()) {
                        Text(
                                text = parameter.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (parameter.isCustom) {
                        Text(
                                text = stringResource(R.string.model_custom_params),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                        )
                    } else {
                        Text(
                                text = stringResource(R.string.api_name_label, parameter.apiName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                            checked = parameter.isEnabled,
                            onCheckedChange = { onToggle(it) },
                            colors =
                                    SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.primary,
                                            checkedTrackColor =
                                                    MaterialTheme.colorScheme.primaryContainer
                                    )
                    )

                    if (parameter.isCustom) {
                        IconButton(onClick = onEditClick, modifier = Modifier.size(48.dp)) {
                            Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = stringResource(R.string.edit_custom_parameter),
                                    modifier = Modifier.size(20.dp),
                                    tint = kiyoriIconColor(Icons.Outlined.Edit)
                            )
                        }
                        IconButton(
                                onClick = { showDeleteConfirm = true },
                                modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.delete_action),
                                    modifier = Modifier.size(20.dp),
                                    tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            if (expanded) {
                                onErrorChange(null)
                            }
                            expanded = !expanded
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                                imageVector =
                                        if (expanded) Icons.Default.ExpandLess
                                        else Icons.Default.ExpandMore,
                                contentDescription =
                                        if (expanded) stringResource(R.string.collapse)
                                        else stringResource(R.string.expand),
                                modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

        if (showDeleteConfirm) {
            KiyoriAlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text(stringResource(R.string.confirm_delete)) },
                text = { Text(parameter.name) },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirm = false
                        onDeleteClick()
                    }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = androidx.compose.material3.MaterialTheme.colorScheme.error)) {
                        Text(stringResource(R.string.delete_action))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }

        // 参数值设置（仅在展开时显示）
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 8.dp)) {
                when (parameter.valueType) {
                    ParameterValueType.INT -> {
                        val currentValue = parameter.requireCurrentValue<Int>()
                        val minValue = parameter.minValue as? Int
                        val maxValue = parameter.maxValue as? Int
                        var textValue by remember(parameter.id, parameter.valueType) {
                            mutableStateOf(currentValue.toString())
                        }
                        LaunchedEffect(parameter.id, parameter.valueType, currentValue) {
                            if (textValue.trim().toIntOrNull() != currentValue) {
                                textValue = currentValue.toString()
                            }
                        }
                        val rangeErrorText = rangeFormatText.format(minValue ?: "…", maxValue ?: "…")

                        KiyoriOutlinedTextField(
                                value = textValue,
                                onValueChange = { newText ->
                                    textValue = newText
                                    when (
                                        val result =
                                            ModelConfigInputPolicy.validateInt(
                                                newText,
                                                minValue,
                                                maxValue
                                            )
                                    ) {
                                        is ModelConfigInputPolicy.NumericInputResult.Valid -> {
                                            onErrorChange(null)
                                            onValueChange(result.value)
                                        }
                                        ModelConfigInputPolicy.NumericInputResult.InvalidFormat ->
                                            onErrorChange(mustBeIntegerText)
                                        ModelConfigInputPolicy.NumericInputResult.OutOfRange ->
                                            onErrorChange(rangeErrorText)
                                    }
                                },
                                label = { Text(valueText) },
                                isError = error != null,
                                supportingText = {
                                    if (error != null) {
                                        Text(error)
                                    } else if (minValue != null &&
                                                    maxValue != null
                                    ) {
                                    Text(
                                        rangeFormatText.format(
                                            minValue,
                                            maxValue
                                        )
                                    )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ParameterValueType.FLOAT -> {
                        val currentValue = parameter.requireCurrentValue<Float>()
                        val minValue = parameter.minValue as? Float
                        val maxValue = parameter.maxValue as? Float
                        var textValue by remember(parameter.id, parameter.valueType) {
                            mutableStateOf(ModelConfigInputPolicy.formatDecimal(currentValue))
                        }
                        LaunchedEffect(parameter.id, parameter.valueType, currentValue) {
                            if (ModelConfigInputPolicy.parseDecimal(textValue) != currentValue) {
                                textValue = ModelConfigInputPolicy.formatDecimal(currentValue)
                            }
                        }
                        val rangeErrorText = rangeFormatText.format(minValue ?: "…", maxValue ?: "…")

                        KiyoriOutlinedTextField(
                                value = textValue,
                                onValueChange = { newText ->
                                    textValue = newText
                                    when (
                                        val result =
                                            ModelConfigInputPolicy.validateFloat(
                                                newText,
                                                minValue,
                                                maxValue
                                            )
                                    ) {
                                        is ModelConfigInputPolicy.NumericInputResult.Valid -> {
                                            onErrorChange(null)
                                            onValueChange(result.value)
                                        }
                                        ModelConfigInputPolicy.NumericInputResult.InvalidFormat ->
                                            onErrorChange(mustBeFloatText)
                                        ModelConfigInputPolicy.NumericInputResult.OutOfRange ->
                                            onErrorChange(rangeErrorText)
                                    }
                                },
                                label = { Text(valueText) },
                                isError = error != null,
                                supportingText = {
                                    if (error != null) {
                                        Text(error)
                                    } else if (minValue != null &&
                                                    maxValue != null
                                    ) {
                                    Text(
                                        rangeFormatText.format(
                                            minValue,
                                            maxValue
                                        )
                                    )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ParameterValueType.STRING -> {
                        val currentValue = parameter.requireCurrentValue<String>()
                        var textValue by remember(parameter.id, parameter.valueType) {
                            mutableStateOf(currentValue)
                        }
                        LaunchedEffect(parameter.id, parameter.valueType, currentValue) {
                            if (textValue != currentValue) {
                                textValue = currentValue
                            }
                        }

                        KiyoriOutlinedTextField(
                                value = textValue,
                                onValueChange = {
                                    textValue = it
                                    onValueChange(it)
                                },
                                label = { Text(valueText) },
                                modifier = Modifier.fillMaxWidth()
                        )
                    }

                    ParameterValueType.BOOLEAN -> {
                        val currentValue = parameter.requireCurrentValue<Boolean>()

                        Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                    text = "$valueText:",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(end = 16.dp)
                            )
                            Switch(
                                    checked = currentValue,
                                    onCheckedChange = { onValueChange(it) }
                            )
                        }
                    }
                    ParameterValueType.OBJECT -> {
                        val currentValue = parameter.requireCurrentValue<String>()
                        var textValue by remember(parameter.id, parameter.valueType) {
                            mutableStateOf(currentValue)
                        }
                        LaunchedEffect(parameter.id, parameter.valueType, currentValue) {
                            if (textValue != currentValue) {
                                textValue = currentValue
                            }
                        }
                        KiyoriOutlinedTextField(
                                value = textValue,
                                onValueChange = {
                                    textValue = it
                                    // 实时校验 JSON
                                    val isValid =
                                        ModelConfigInputPolicy.isValidObjectParameterJson(it)
                                    onErrorChange(if (isValid) null else mustBeJsonText)
                                    if (isValid) {
                                        onValueChange(it)
                                    }
                                },
                                isError = error != null,
                                supportingText = { if (error != null) Text(error) },
                                label = { Text(valueText) },
                                modifier = Modifier
                                        .fillMaxWidth()
                                        .height(120.dp),
                                singleLine = false,
                                maxLines = 6
                        )
                    }
                }

                // 显示默认值
                Text(
                    text = stringResource(
                        R.string.default_value_format,
                        parameter.defaultValue.toString()
                    ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(top = 8.dp)
                )
            }
        }

        }
    }
}
