package com.kiyori.feature.settings.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.PromptTag
import com.ai.assistance.operit.data.model.TagType
import com.kiyori.app.ai.shell.KIYORI_SETTINGS_FIELD_CORNER_RADIUS_DP
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.app.ai.shell.kiyoriSettingsOutlinedTextFieldColors
import com.kiyori.data.preferences.PromptTagManager
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.kiyori.platform.util.AppLogger
import androidx.compose.ui.platform.LocalResources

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
            // 按分类分组显示标签 (Group tags by category)
            val groupedTags = bilingualPresetTags.groupBy { it.getLocalizedCategory(context) }
            groupedTags.forEach { (category, tags) ->
                item {
                    Text(
                        text = category,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                    )
                }

                items(tags) { preset ->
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
        AlertDialog(
            onDismissRequest = { if (!creatingTag) showCreateDialog = false },
            title = { Text(stringResource(R.string.add_tag)) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    if (createFailed) Text(stringResource(R.string.kiyori_settings_operation_failed), color = MaterialTheme.colorScheme.error)
                    Text(stringResource(R.string.add_to_tag_library, selectedPreset?.getLocalizedName(context) ?: ""))
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it; createFailed = false },
                        enabled = !creatingTag,
                        label = { Text(stringResource(R.string.tag_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(KIYORI_SETTINGS_FIELD_CORNER_RADIUS_DP.dp),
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
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = settingsColors.cardBackground),
        border = BorderStroke(1.dp, settingsColors.divider),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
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
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                // 标签类型徽章 (Tag type badge)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Text(
                        text = preset.tagType.name,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = preset.getLocalizedDescription(context),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                // 描述按真实文字高度排版，避免大字体被固定的两行高度裁切。
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(12.dp))
            Text(stringResource(R.string.tag_content), style = MaterialTheme.typography.labelMedium)
            Text(
                text = preset.getLocalizedPromptContent(context),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 6,
                modifier = Modifier.heightIn(max = 100.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = { onUseClick(preset) },
                modifier = Modifier.align(Alignment.End),
                shape = RoundedCornerShape(8.dp)
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(stringResource(R.string.tag_add))
            }
        }
    }
}
