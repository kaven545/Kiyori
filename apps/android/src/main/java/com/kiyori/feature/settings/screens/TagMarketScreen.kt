package com.kiyori.feature.settings.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.TagType
import com.kiyori.data.preferences.PromptTagManager
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.feature.settings.components.AssistantHeading
import com.kiyori.feature.settings.components.AssistantNoMatches
import com.kiyori.feature.settings.components.AssistantSearch
import com.kiyori.feature.settings.components.AssistantSections
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Import bilingual preset tags
// Note: presetTags list has been moved to TagMarketBilingualData.kt for better bilingual support
// Use bilingualPresetTags from TagMarketBilingualData.kt instead

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagMarketScreen(onBackPressed: () -> Unit) {
    val context = LocalContext.current
    val localizedResources = LocalResources.current
    val settingsColors = LocalKiyoriSettingsColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val promptTagManager = remember { PromptTagManager.getInstance(context) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var selectedPreset by remember { mutableStateOf<PresetTagBilingual?>(null) }
    var newTagName by remember { mutableStateOf("") }
    var creatingTag by remember { mutableStateOf(false) }
    var createFailed by remember { mutableStateOf(false) }

    var query by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val locale = localizedResources.configuration.locales[0]
    val catalog = remember(locale, context) {
        bilingualPresetTags.withIndex().groupBy { it.value.getLocalizedCategory(context) }
    }
    val categories = catalog.keys.toList()
    val activeCategory = categoryName?.takeIf { it in catalog }
    val visible = remember(catalog, query, activeCategory) {
        val term = query.trim()
        catalog.filterKeys { activeCategory == null || it == activeCategory }
            .mapValues { (category, presets) ->
                presets.filter { (_, preset) ->
                    category.contains(term, ignoreCase = true) ||
                        preset.getLocalizedName(context).contains(term, ignoreCase = true) ||
                        preset.getLocalizedDescription(context).contains(term, ignoreCase = true) ||
                        preset.getLocalizedPromptContent(context).contains(term, ignoreCase = true)
                }
            }.filterValues { it.isNotEmpty() }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.screen_title_tag_market),
        onBack = onBackPressed,
        snackbarHostState = snackbarHostState,
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistantSearch(query, stringResource(R.string.assistant_ws_presets)) { query = it }
                    AssistantSections(
                        titles = listOf(stringResource(R.string.assistant_ws_all)) + categories,
                        selected = categories.indexOfFirst { it == activeCategory } + 1,
                    ) { categoryName = categories.getOrNull(it - 1) }
                }
            }
            if (visible.isEmpty()) {
                item {
                    AssistantNoMatches {
                        query = ""
                        categoryName = null
                    }
                }
            }
            visible.forEach { (category, tags) ->
                item(key = "category:$category") {
                    AssistantHeading("$category · ${tags.size}", emphasized = true)
                }
                items(tags, key = { it.index }) { (_, preset) ->
                    PresetTagCard(
                        preset = preset,
                        context = context,
                        onUseClick = {
                            selectedPreset = it
                            createFailed = false
                            newTagName = it.getLocalizedName(context) // 默认使用预设名称 (Use preset name by default)
                            showCreateDialog = true
                        }
                    )
                }
            }
        }
    }

    if (showCreateDialog && selectedPreset != null) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!creatingTag) showCreateDialog = false },
            title = { Text(stringResource(R.string.add_tag)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (createFailed) Text(stringResource(R.string.kiyori_settings_operation_failed), color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.add_to_tag_library, selectedPreset?.getLocalizedName(context) ?: ""))
                    Spacer(modifier = Modifier.height(16.dp))
                    KiyoriOutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it; createFailed = false },
                        enabled = !creatingTag,
                        label = { Text(stringResource(R.string.tag_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = kiyoriSettingsOutlinedTextFieldColors(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !creatingTag && newTagName.isNotBlank(),
                    onClick = {
                        if (!creatingTag && newTagName.isNotBlank()) {
                            val preset = requireNotNull(selectedPreset)
                            creatingTag = true
                            createFailed = false
                            scope.launch {
                                try {
                                    promptTagManager.createPromptTag(
                                        name = newTagName.trim(),
                                        description = preset.getLocalizedDescription(context),
                                        promptContent = preset.getLocalizedPromptContent(context),
                                        tagType = preset.tagType
                                    )
                                    showCreateDialog = false
                                    snackbarHostState.showSnackbar(
                                        localizedResources.getString(R.string.save_successful)
                                    )
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (error: Exception) {
                                    AppLogger.e("TagMarket", "Preset tag creation failed", error)
                                    createFailed = true
                                } finally {
                                    creatingTag = false
                                }
                            }
                        }
                    }
                ) { Text(stringResource(R.string.add)) }
            },
            dismissButton = {
                TextButton(enabled = !creatingTag, onClick = { showCreateDialog = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

}

@Composable
private fun PresetTagCard(preset: PresetTagBilingual, context: android.content.Context, onUseClick: (PresetTagBilingual) -> Unit) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        colors = CardDefaults.cardColors(containerColor = settingsColors.cardBackground),
        border = BorderStroke(0.6.dp, settingsColors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = preset.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = kiyoriIconColor(preset.icon)
                )
                Text(
                    text = preset.getLocalizedName(context),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = settingsColors.primaryText,
                )
                // 标签类型徽章 (Tag type badge)
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = localizedTagTypeLabel(
                            preset.tagType,
                            context.resources.configuration.locales[0].language,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Text(
                text = preset.getLocalizedDescription(context),
                style = MaterialTheme.typography.bodyMedium,
                color = settingsColors.secondaryText,
                // 描述按真实文字高度排版，避免大字体被固定的两行高度裁切。
                modifier = Modifier.fillMaxWidth()
            )
            var expanded by rememberSaveable { mutableStateOf(false) }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Surface(
                    shape = KiyoriUiShapes.control,
                    color = settingsColors.pageBackground,
                    border = BorderStroke(0.6.dp, settingsColors.divider),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = preset.getLocalizedPromptContent(context),
                            style = MaterialTheme.typography.bodySmall,
                            color = settingsColors.primaryText,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(
                    onClick = { expanded = !expanded },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(if (expanded) R.string.collapse else R.string.assistant_ws_full))
                }
                FilledTonalButton(
                    onClick = { onUseClick(preset) },
                    shape = KiyoriUiShapes.control,
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.tag_add))
                }
            }
        }
    }
}

/** 标签类型展示给用户的本地化名称，不暴露持久化枚举名。 */
internal fun localizedTagTypeLabel(tagType: TagType, languageCode: String): String {
    val chinese = languageCode.startsWith("zh", ignoreCase = true) ||
        languageCode.equals("zho", ignoreCase = true)
    return when (tagType) {
        TagType.TONE -> if (chinese) "语气风格" else "Tone Style"
        TagType.CHARACTER -> if (chinese) "角色设定" else "Character Setting"
        TagType.FUNCTION -> if (chinese) "特殊功能" else "Special Function"
        TagType.CUSTOM -> if (chinese) "自定义" else "Custom"
    }
}
