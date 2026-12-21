package com.kiyori.feature.settings.screens

import com.ai.assistance.operit.data.model.ActivePrompt
import com.kiyori.feature.settings.components.AssistantSearch
import com.kiyori.feature.settings.components.AssistantHeading
import com.kiyori.feature.settings.components.AssistantNoMatches
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.grid.GridItemSpan
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
    // ViewModel 必须进入当前导航条目的 ViewModelStore，否则 viewModelScope 永不取消。
    val viewModel: CustomEmojiViewModel =
        viewModel(factory = CustomEmojiViewModel.Factory(context.applicationContext))
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val categories by viewModel.categories.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val emojis by viewModel.emojisInCategory.collectAsState()
    val prompt by viewModel.activePrompt.collectAsState()
    val activeKey = when (val current = prompt) {
        is ActivePrompt.CharacterCard -> "card:" + current.id
        is ActivePrompt.CharacterGroup -> "group:" + current.id
    }
    val activeTargetName by viewModel.activeTargetName.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val successMessage by viewModel.successMessage.collectAsState()

    var showCreateCategoryDialog by remember(activeKey) { mutableStateOf(false) }
    var deletingGroup by remember(activeKey) { mutableStateOf<String?>(null) }
    var menuOpen by remember(activeKey) { mutableStateOf(false) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var importGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var importTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var showDeleteEmojiDialog by remember(activeKey) { mutableStateOf<CustomEmoji?>(null) }
    var showImagePreview by remember(activeKey) { mutableStateOf<Uri?>(null) }
    var showResetDialog by remember(activeKey) { mutableStateOf(false) }
    val canDeleteSelectedCategory = viewModel.isCustomCategory(selectedCategory)

    // 图片选择器
    val imagePickerLauncher = rememberLauncherForActivityResult(
        // 系统文档选择器可浏览 OEM 相册界面隐藏的目录；仍只读取用户选中的 URI。
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        val group = importGroup
        val target = importTarget
        importGroup = null
        importTarget = null
        if (uris.isNotEmpty()) {
            if (group != null && group in categories && target == activeKey && group == selectedCategory) {
                viewModel.addEmojis(group, uris)
            } else {
                scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.assistant_ws_changed)) }
            }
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
        headerAction = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.create_group)) },
                        onClick = { menuOpen = false; showCreateCategoryDialog = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete_group)) },
                        enabled = canDeleteSelectedCategory && !isLoading,
                        onClick = { menuOpen = false; deletingGroup = selectedCategory },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.reset_to_default)) },
                        enabled = !isLoading,
                        onClick = { menuOpen = false; showResetDialog = true },
                    )
                }
            }
        },
    ) { paddingValues ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(96.dp),
            modifier = Modifier.fillMaxSize().padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AssistantHeading(stringResource(R.string.custom_emoji_bound_to_target), activeTargetName)
                    CategorySelector(
                        categories = categories,
                        selectedCategory = selectedCategory,
                        onCategorySelected = { managing = false; viewModel.selectCategory(it) },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = {
                                importGroup = selectedCategory
                                importTarget = activeKey
                                imagePickerLauncher.launch(arrayOf("image/*"))
                            },
                            enabled = !isLoading && selectedCategory in categories,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.Add, null)
                            Text(stringResource(R.string.add_emoji))
                        }
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            selected = managing,
                            onClick = { managing = !managing },
                            label = { Text(stringResource(R.string.assistant_ws_edit) + " · " + emojis.size) },
                        )
                    }
                    if (isLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else if (emojis.isEmpty()) {
                        Text(
                            stringResource(
                                if (selectedCategory in categories) R.string.tap_button_add_emoji
                                else R.string.assistant_ws_choose_group
                            ),
                        )
                    }
                }
            }
            items(emojis, key = { it.id }) { emoji ->
                EmojiCard(
                    emoji = emoji,
                    onClick = { showImagePreview = viewModel.getEmojiUri(emoji) },
                    onLongClick = { showDeleteEmojiDialog = emoji },
                    onDeleteClick = { showDeleteEmojiDialog = emoji },
                    uri = viewModel.getEmojiUri(emoji),
                    showDeleteIcon = managing,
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
    deletingGroup?.let { group ->
        KiyoriConfirmDialog(
            title = stringResource(R.string.delete_category),
            message = stringResource(R.string.confirm_delete_category, group),
            confirmText = stringResource(R.string.delete),
            destructive = true,
            confirmEnabled = canDeleteSelectedCategory && group == selectedCategory,
            onConfirm = {
                if (canDeleteSelectedCategory && group == selectedCategory) {
                    viewModel.deleteCategory(group)
                    deletingGroup = null
                }
            },
            onDismiss = { deletingGroup = null },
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
            var query by remember { mutableStateOf("") }
            if (categories.size > 6) {
                AssistantSearch(query, stringResource(R.string.assistant_ws_find_group), Modifier.padding(8.dp)) {
                    query = it
                }
            }
            val visible = categories.filter { it.contains(query.trim(), ignoreCase = true) }
            if (visible.isEmpty()) AssistantNoMatches { query = "" }
            visible.forEach { category ->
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
                contentScale = ContentScale.Fit
            )

            if (showDeleteIcon) {
                IconButton(
                    onClick = onDeleteClick,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .size(48.dp)
                        .background(MaterialTheme.colorScheme.surface, KiyoriUiShapes.pill),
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
