package com.kiyori.feature.settings.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.CustomEmoji
import com.kiyori.data.preferences.CustomEmojiPreferences
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.feature.settings.viewmodels.CustomEmojiViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import kotlinx.coroutines.launch

/**
 * 自定义表情管理页面
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomEmojiManagementScreen(
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val settingsColors = LocalKiyoriSettingsColors.current
    // ViewModel 必须进入当前导航条目的 ViewModelStore，否则 viewModelScope 永不取消。
    val viewModel: CustomEmojiViewModel =
        viewModel(factory = CustomEmojiViewModel.Factory(context.applicationContext))
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val categories by viewModel.categories.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val emojis by viewModel.emojisInCategory.collectAsState()
    val activeTargetName by viewModel.activeTargetName.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val successMessage by viewModel.successMessage.collectAsState()

    var showCreateCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteCategoryDialog by remember { mutableStateOf(false) }
    var showDeleteEmojiDialog by remember { mutableStateOf<CustomEmoji?>(null) }
    var showImagePreview by remember { mutableStateOf<Uri?>(null) }
    var showResetDialog by remember { mutableStateOf(false) }
    val canDeleteSelectedCategory = viewModel.isCustomCategory(selectedCategory)

    // 图片选择器
    val imagePickerLauncher = rememberLauncherForActivityResult(
        // 系统文档选择器可浏览 OEM 相册界面隐藏的目录；仍只读取用户选中的 URI。
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.addEmojis(selectedCategory, uris)
        }
    }

    LaunchedEffect(successMessage) {
        successMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearSuccessMessage()
        }
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearErrorMessage()
        }
    }

    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.manage_custom_emoji),
        onBack = onNavigateBack,
        snackbarHostState = snackbarHostState,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { imagePickerLauncher.launch(arrayOf("image/*")) }
            ) {
                Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.add_emoji))
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // 类别选择器
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = settingsColors.cardBackground
                ),
                border = BorderStroke(1.dp, settingsColors.divider),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Link,
                        contentDescription = null,
                        tint = kiyoriIconColor(Icons.Default.Link),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.custom_emoji_bound_to_target),
                            style = MaterialTheme.typography.labelMedium,
                            color = settingsColors.secondaryText
                        )
                        Text(
                            text = activeTargetName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = settingsColors.primaryText
                        )
                    }
                }
            }

            CategorySelector(
                categories = categories,
                selectedCategory = selectedCategory,
                onCategorySelected = { viewModel.selectCategory(it) },
                modifier = Modifier.padding(16.dp)
            )
            
            // 分组管理和重置按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 左侧：分组管理按钮
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // 创建分组按钮
                    OutlinedButton(
                        onClick = { showCreateCategoryDialog = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = stringResource(R.string.create_group),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.create_group), style = MaterialTheme.typography.bodySmall)
                    }

                    // 删除分组按钮
                    OutlinedButton(
                        onClick = { showDeleteCategoryDialog = true },
                        enabled = canDeleteSelectedCategory,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.delete_group),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.delete_group), style = MaterialTheme.typography.bodySmall)
                    }
                }

                // 右侧：重置按钮
                OutlinedButton(
                    onClick = { showResetDialog = true },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = stringResource(R.string.reset_to_default),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.reset_to_default), style = MaterialTheme.typography.bodySmall)
                }
            }

            // 提示信息
            if (emojis.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.tap_button_add_emoji),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                // 表情网格
                EmojiGrid(
                    emojis = emojis,
                    onEmojiClick = { emoji ->
                        showImagePreview = viewModel.getEmojiUri(emoji)
                    },
                    onEmojiLongClick = { emoji ->
                        showDeleteEmojiDialog = emoji
                    },
                    onEmojiDeleteClick = { emoji ->
                        showDeleteEmojiDialog = emoji
                    },
                    getEmojiUri = { viewModel.getEmojiUri(it) },
                    // 网格必须让出剩余高度，否则后续的加载指示器会被挤出 Column。
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }

            // 加载指示器
            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    // 新建类别对话框
    if (showCreateCategoryDialog) {
        CreateCategoryDialog(
            onDismiss = { showCreateCategoryDialog = false },
            onCreate = { categoryName ->
                scope.launch {
                    if (viewModel.createCategory(categoryName)) {
                        showCreateCategoryDialog = false
                    }
                }
            }
        )
    }

    // 删除类别确认对话框
    if (showDeleteCategoryDialog) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.delete_category),
            message = stringResource(R.string.confirm_delete_category, selectedCategory),
            confirmText = stringResource(R.string.delete),
            destructive = true,
            confirmEnabled = canDeleteSelectedCategory,
            onConfirm = {
                if (canDeleteSelectedCategory) {
                    viewModel.deleteCategory(selectedCategory)
                    showDeleteCategoryDialog = false
                }
            },
            onDismiss = { showDeleteCategoryDialog = false },
        )
    }

    // 删除表情确认对话框
    showDeleteEmojiDialog?.let { emoji ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.delete_emoji),
            message = stringResource(R.string.confirm_delete_emoji),
            confirmText = stringResource(R.string.delete),
            destructive = true,
            onConfirm = {
                viewModel.deleteEmoji(emoji.id)
                showDeleteEmojiDialog = null
            },
            onDismiss = { showDeleteEmojiDialog = null },
        )
    }

    // 重置确认对话框
    if (showResetDialog) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.reset_to_default_emoji),
            message = stringResource(R.string.reset_emoji_warning),
            confirmText = stringResource(R.string.confirm_reset_emoji),
            destructive = true,
            onConfirm = {
                viewModel.resetToDefault()
                showResetDialog = false
            },
            onDismiss = { showResetDialog = false },
        )
    }

    // 图片预览对话框
    showImagePreview?.let { uri ->
        Dialog(onDismissRequest = { showImagePreview = null }) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth(),
                shape = KiyoriUiShapes.dialog,
                color = kiyoriSurfaceColors().popup,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.emoji_preview),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        IconButton(
                            onClick = { showImagePreview = null },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stringResource(R.string.close),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(KiyoriUiShapes.card)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = uri,
                            contentDescription = stringResource(R.string.emoji_preview),
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }
                }
            }
        }
    }

}

/**
 * 类别选择器
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategorySelector(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        KiyoriOutlinedTextField(
            value = selectedCategory,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.select_category)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = kiyoriSettingsOutlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )

        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            categories.forEach { category ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(category)
                            if (category !in CustomEmojiPreferences.BUILTIN_EMOTIONS) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = stringResource(R.string.custom),
                                    modifier = Modifier.size(16.dp),
                                    tint = kiyoriIconColor(Icons.Default.Star)
                                )
                            }
                        }
                    },
                    onClick = {
                        onCategorySelected(category)
                        expanded = false
                    }
                )
            }
        }
    }
}

/**
 * 表情网格
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiGrid(
    emojis: List<CustomEmoji>,
    onEmojiClick: (CustomEmoji) -> Unit,
    onEmojiLongClick: (CustomEmoji) -> Unit,
    onEmojiDeleteClick: (CustomEmoji) -> Unit,
    getEmojiUri: (CustomEmoji) -> Uri,
    modifier: Modifier = Modifier
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
    ) {
        items(emojis, key = { it.id }) { emoji ->
            EmojiCard(
                emoji = emoji,
                onClick = { onEmojiClick(emoji) },
                onLongClick = { onEmojiLongClick(emoji) },
                onDeleteClick = { onEmojiDeleteClick(emoji) },
                uri = getEmojiUri(emoji),
                showDeleteIcon = true
            )
        }
    }
}

/**
 * 表情卡片
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiCard(
    emoji: CustomEmoji,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit,
    uri: Uri,
    showDeleteIcon: Boolean
) {
    Card(
        modifier = Modifier
            .aspectRatio(1f)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = uri,
                contentDescription = emoji.emotionCategory,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            if (showDeleteIcon) {
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(32.dp),
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.delete),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

/**
 * 新建类别对话框
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateCategoryDialog(
    onDismiss: () -> Unit,
    onCreate: (String) -> Unit
) {
    var categoryName by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.create_category)) },
        text = {
            Column {
                Text(stringResource(R.string.category_name_hint))
                Spacer(modifier = Modifier.height(8.dp))
                KiyoriOutlinedTextField(
                    value = categoryName,
                    onValueChange = {
                        // 目录标识固定为 ASCII；地区大小写和未归一化输入不能影响校验。
                        categoryName = it.lowercase(java.util.Locale.ROOT)
                        isError = !categoryName.matches(Regex("^[a-z0-9_]*$"))
                    },
                    label = { Text(stringResource(R.string.category_name)) },
                    isError = isError,
                    supportingText = {
                        if (isError) {
                            Text(stringResource(R.string.invalid_category_name))
                        }
                    },
                    singleLine = true,
                    colors = kiyoriSettingsOutlinedTextFieldColors(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(categoryName) },
                enabled = categoryName.isNotBlank() && !isError
            ) {
                Text(stringResource(R.string.create))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
