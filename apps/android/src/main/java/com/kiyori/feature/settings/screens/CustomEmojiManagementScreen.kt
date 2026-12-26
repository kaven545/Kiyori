package com.kiyori.feature.settings.screens

import com.kiyori.ui.components.KiyoriModalDialog
import com.kiyori.ui.components.kiyoriModalDialogSurface
import com.kiyori.ui.components.KiyoriMenuItem
import com.kiyori.ui.components.KiyoriPopupMenu
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ActivePrompt
import com.ai.assistance.operit.data.model.CustomEmoji
import com.kiyori.data.preferences.CustomEmojiPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.ui.components.settings.workspace.AssistantHeading
import com.kiyori.ui.components.settings.workspace.AssistantNoMatches
import com.kiyori.ui.components.settings.workspace.AssistantSearch
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.feature.settings.viewmodels.CustomEmojiViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriModalBottomDrawer
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard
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
                KiyoriTopBarIconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.more))
                }
                KiyoriPopupMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    KiyoriMenuItem(
                        text = { Text(stringResource(R.string.create_group)) },
                        onClick = { menuOpen = false; showCreateCategoryDialog = true },
                    )
                    KiyoriMenuItem(
                        text = { Text(stringResource(R.string.delete_group)) },
                        enabled = canDeleteSelectedCategory && !isLoading,
                        onClick = { menuOpen = false; deletingGroup = selectedCategory },
                    )
                    KiyoriMenuItem(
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
                val settingsColors = LocalKiyoriSettingsColors.current
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    KiyoriSettingsGroupCard(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                KiyoriSemanticIconBadge(
                                    imageVector = Icons.Outlined.EmojiEmotions,
                                    tone = KiyoriSemanticTone.PINK,
                                    contentDescription = null,
                                    containerSize = 36.dp,
                                    iconSize = 19.dp,
                                    toneIsAuthoritative = true,
                                )
                                AssistantHeading(
                                    title = stringResource(R.string.custom_emoji_bound_to_target),
                                    detail = activeTargetName,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            CategorySelector(
                                categories = categories,
                                selectedCategory = selectedCategory,
                                onCategorySelected = { managing = false; viewModel.selectCategory(it) },
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        importGroup = selectedCategory
                                        importTarget = activeKey
                                        imagePickerLauncher.launch(arrayOf("image/*"))
                                    },
                                    enabled = !isLoading && selectedCategory in categories,
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.add_emoji))
                                }
                                com.kiyori.ui.components.KiyoriCapsuleChip(
                                    label = "${stringResource(R.string.assistant_ws_edit)} · ${emojis.size}",
                                    selected = managing,
                                    onClick = { managing = !managing },
                                )
                            }
                        }
                    }
                    if (isLoading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else if (emojis.isEmpty()) {
                        KiyoriSettingsGroupCard(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            KiyoriStateMessage(
                                title = stringResource(
                                    if (selectedCategory in categories) R.string.tap_button_add_emoji
                                    else R.string.assistant_ws_choose_group
                                ),
                                icon = Icons.Outlined.EmojiEmotions,
                                iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                                iconContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                        }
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
        KiyoriModalDialog(onDismissRequest = { showImagePreview = null }) {
            Box(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .kiyoriModalDialogSurface(shape = KiyoriUiShapes.dialog),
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
 * 类别选择器（使用共享底部抽屉避免 DropdownMenu 内嵌输入框引发焦点冲突）
 */
@Composable
private fun CategorySelector(
    categories: List<String>,
    selectedCategory: String,
    onCategorySelected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val settingsColors = LocalKiyoriSettingsColors.current
    val mistColors = com.kiyori.design.theme.kiyoriMistBackdropColors()
    var pickerOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.control)
            .clickable { pickerOpen = true },
        shape = KiyoriUiShapes.control,
        color = mistColors.sunkenFill,
        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mistColors.cardHairline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.select_category),
                    style = MaterialTheme.typography.labelSmall,
                    color = settingsColors.secondaryText,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = selectedCategory.ifBlank { stringResource(R.string.assistant_ws_choose_group) },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = settingsColors.primaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selectedCategory.isNotBlank() && selectedCategory !in CustomEmojiPreferences.BUILTIN_EMOTIONS) {
                        AssistantStatusPill(
                            text = stringResource(R.string.custom),
                            tone = KiyoriSemanticTone.ORANGE,
                        )
                    }
                }
            }
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = stringResource(R.string.select_category),
                tint = settingsColors.secondaryText,
            )
        }
    }

    if (pickerOpen) {
        var query by remember { mutableStateOf("") }
        val visible = remember(categories, query) {
            categories.filter { it.contains(query.trim(), ignoreCase = true) }
        }
        KiyoriModalBottomDrawer(onDismissRequest = { pickerOpen = false }) { dismiss ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistantHeading(
                        title = stringResource(R.string.select_category),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { dismiss() }) {
                        Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.close))
                    }
                }
                if (categories.size > 6) {
                    AssistantSearch(query, stringResource(R.string.assistant_ws_find_group)) { query = it }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    if (visible.isEmpty()) {
                        item { AssistantNoMatches(onReset = { query = "" }) }
                    }
                    items(visible, key = { it }) { category ->
                        val isSelected = category == selectedCategory
                        val isCustom = category !in CustomEmojiPreferences.BUILTIN_EMOTIONS
                        Surface(
                            shape = KiyoriUiShapes.control,
                            color = if (isSelected) settingsColors.accent.copy(alpha = 0.10f) else settingsColors.cardBackground,
                            border = BorderStroke(
                                width = if (isSelected) 1.2.dp else 0.6.dp,
                                color = if (isSelected) settingsColors.accent.copy(alpha = 0.55f) else settingsColors.divider,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = isSelected, role = Role.RadioButton) {
                                    onCategorySelected(category)
                                    pickerOpen = false
                                },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = category,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (isSelected) settingsColors.accent else settingsColors.primaryText,
                                    modifier = Modifier.weight(1f),
                                )
                                if (isCustom) {
                                    Icon(
                                        Icons.Default.Star,
                                        contentDescription = stringResource(R.string.custom),
                                        modifier = Modifier.size(16.dp),
                                        tint = kiyoriIconColor(Icons.Default.Star),
                                    )
                                }
                                RadioButton(selected = isSelected, onClick = null)
                            }
                        }
                    }
                }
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
    val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
    Surface(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(KiyoriUiShapes.card)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = KiyoriUiShapes.card,
        color = mist.cardFill,
        border = BorderStroke(com.kiyori.design.theme.KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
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
