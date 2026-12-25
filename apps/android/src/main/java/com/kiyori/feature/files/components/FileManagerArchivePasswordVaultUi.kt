package com.kiyori.feature.files.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.kiyori.data.preferences.*
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriSurfaceColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class VaultFilter(val label: String) {
    ALL("全部"),
    PINNED("已置顶"),
    GLOBAL("全局通用"),
    SCOPED("指定文件"),
}

private enum class VaultSort(val label: String) {
    DEFAULT("默认优先"),
    LABEL("按名称"),
    RECENT("最近更新"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ArchivePasswordVaultDialog(
    onDismiss: () -> Unit,
    onUsePassword: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val vault = remember { ArchivePasswordVault(context) }
    val scope = rememberCoroutineScope()
    val feedback = rememberKiyoriSnackbarFeedback()

    var records by remember { mutableStateOf<List<ArchivePasswordRecord>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var editorError by remember { mutableStateOf<String?>(null) }

    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(VaultFilter.ALL) }
    var sort by remember { mutableStateOf(VaultSort.DEFAULT) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var revealedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var editing by remember { mutableStateOf<ArchivePasswordRecord?>(null) }
    var deleting by remember { mutableStateOf<ArchivePasswordRecord?>(null) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var showBatchImport by remember { mutableStateOf(false) }
    var showMatchTester by remember { mutableStateOf(false) }

    val selectionMode = selectedIds.isNotEmpty()
    val pinnedCount = remember(records) { records.count { it.pinned } }
    val globalCount = remember(records) { records.count { it.match.isBlank() } }
    val scopedCount = remember(records) { records.count { it.match.isNotBlank() } }

    val displayedRecords = remember(records, query, filter, sort) {
        val trimmed = query.trim()
        val filtered = records.filter { record ->
            val matchesFilter = when (filter) {
                VaultFilter.ALL -> true
                VaultFilter.PINNED -> record.pinned
                VaultFilter.GLOBAL -> record.match.isBlank()
                VaultFilter.SCOPED -> record.match.isNotBlank()
            }
            val matchesQuery = trimmed.isEmpty() ||
                record.label.contains(trimmed, ignoreCase = true) ||
                record.match.contains(trimmed, ignoreCase = true) ||
                record.note.contains(trimmed, ignoreCase = true)
            matchesFilter && matchesQuery
        }
        when (sort) {
            VaultSort.DEFAULT -> filtered.sortedWith(
                compareBy<ArchivePasswordRecord>({ !it.pinned }, { it.match.isBlank() }, { -it.updatedAt }, { it.label.lowercase() }),
            )
            VaultSort.LABEL -> filtered.sortedWith(
                compareBy<ArchivePasswordRecord>({ !it.pinned }, { it.label.lowercase() }),
            )
            VaultSort.RECENT -> filtered.sortedWith(
                compareByDescending<ArchivePasswordRecord> { maxOf(it.updatedAt, it.createdAt) }.thenBy { it.label.lowercase() },
            )
        }
    }

    fun refresh() {
        scope.launch {
            loading = true
            error = null
            try {
                records = withContext(Dispatchers.IO) { vault.read() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "密码箱无法解密或读取，原记录已保留。请检查设备密钥与存储。"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        KiyoriDialogOwnsScrim()
        val reducedMotion = rememberKiyoriReducedMotion()
        // 密码管理属于敏感界面，禁止系统截图和最近任务缩略图暴露内容。
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }

        BackHandler(enabled = selectionMode && !busy) {
            selectedIds = emptySet()
        }

        val mist = com.kiyori.design.theme.kiyoriMistBackdropColors()
        val securityColors = KiyoriSemanticTone.GREEN.resolveColors()
        val accentColors = KiyoriSemanticTone.ORANGE.resolveColors()
        val primaryColors = KiyoriSemanticTone.BLUE.resolveColors()

        Scaffold(
            modifier = Modifier.fillMaxSize().kiyoriMistBackdrop(mist),
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(feedback.hostState) },
            topBar = {
                Column {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            scrolledContainerColor = mist.chromeFill,
                        ),
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    if (selectionMode) {
                                        selectedIds = emptySet()
                                    } else if (!busy) {
                                        onDismiss()
                                    }
                                },
                            ) {
                                Icon(
                                    if (selectionMode) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = if (selectionMode) "退出多选" else "关闭密码管理箱",
                                )
                            }
                        },
                        title = {
                            if (selectionMode) {
                                Text(
                                    "已选 ${selectedIds.size} 项",
                                    modifier = Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            } else {
                                Column {
                                    Text(
                                        if (onUsePassword != null) "选择压缩包密码" else "密码管理箱",
                                        modifier = Modifier.semantics { heading() },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    if (!loading && error == null) {
                                        Text(
                                            "已保存 ${records.size} / ${ArchivePasswordVault.MAX_RECORDS} 项 · 本机加密",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            if (selectionMode) {
                                val allSelected = displayedRecords.isNotEmpty() && displayedRecords.all { it.id in selectedIds }
                                TextButton(
                                    onClick = {
                                        selectedIds = if (allSelected) emptySet() else displayedRecords.map { it.id }.toSet()
                                    },
                                    enabled = !busy,
                                    shape = KiyoriUiShapes.control,
                                ) {
                                    Text(if (allSelected) "全不选" else "全选")
                                }
                                IconButton(
                                    onClick = { confirmBatchDelete = true },
                                    enabled = !busy && selectedIds.isNotEmpty(),
                                ) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "删除所选密码",
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            } else {
                                IconButton(
                                    onClick = { showMatchTester = true },
                                    enabled = !loading && !busy && error == null && records.isNotEmpty(),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.FactCheck,
                                        contentDescription = "测试文件名匹配",
                                        tint = primaryColors.icon,
                                    )
                                }
                                IconButton(
                                    onClick = { showBatchImport = true },
                                    enabled = !loading && !busy && error == null && records.size < ArchivePasswordVault.MAX_RECORDS,
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = "批量导入密码",
                                        tint = accentColors.icon,
                                    )
                                }
                            }
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }
            },
            floatingActionButton = {
                if (!loading && error == null && !selectionMode && records.size < ArchivePasswordVault.MAX_RECORDS) {
                    ExtendedFloatingActionButton(
                        onClick = {
                            if (!busy) {
                                editorError = null
                                editing = ArchivePasswordRecord(label = "", password = "")
                            }
                        },
                        shape = KiyoriUiShapes.card,
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text("添加密码") },
                    )
                }
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                AnimatedVisibility(
                    visible = loading || busy,
                    enter = fadeIn(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                    exit = fadeOut(KiyoriMotion.fastEffectsSpec(reducedMotion)),
                ) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 96.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "overview") {
                        VaultSecurityOverviewCard(
                            totalCount = records.size,
                            pinnedCount = pinnedCount,
                            globalCount = globalCount,
                            scopedCount = scopedCount,
                            pickerMode = onUsePassword != null,
                            securityIconTint = securityColors.icon,
                            securityContainer = securityColors.container,
                        )
                    }

                    if (error != null) {
                        item(key = "error") {
                            VaultErrorCard(
                                message = error.orEmpty(),
                                onRetry = ::refresh,
                            )
                        }
                    } else if (!loading && records.isEmpty()) {
                        item(key = "empty") {
                            VaultEmptyStateCard(
                                onAdd = {
                                    editorError = null
                                    editing = ArchivePasswordRecord(label = "", password = "")
                                },
                                onBatchImport = { showBatchImport = true },
                            )
                        }
                    } else if (!loading) {
                        item(key = "controls") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                KiyoriSearchField(
                                    value = query,
                                    onValueChange = { query = it },
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = "搜索名称、匹配规则或备注",
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    },
                                    trailingIcon = if (query.isNotEmpty()) {
                                        {
                                            IconButton(onClick = { query = "" }) {
                                                Icon(Icons.Rounded.Clear, contentDescription = "清空搜索")
                                            }
                                        }
                                    } else {
                                        null
                                    },
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        VaultFilter.entries.forEach { tab ->
                                            val count = when (tab) {
                                                VaultFilter.ALL -> records.size
                                                VaultFilter.PINNED -> pinnedCount
                                                VaultFilter.GLOBAL -> globalCount
                                                VaultFilter.SCOPED -> scopedCount
                                            }
                                            com.kiyori.ui.components.KiyoriCapsuleChip(
                                                label = "${tab.label} $count",
                                                selected = filter == tab,
                                                onClick = { filter = tab },
                                            )
                                        }
                                    }

                                    Box {
                                        AssistChip(
                                            onClick = { sortMenuOpen = true },
                                            leadingIcon = {
                                                Icon(
                                                    Icons.Rounded.SwapVert,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            },
                                            label = { Text(sort.label, maxLines = 1) },
                                        )
                                        DropdownMenu(
                                            expanded = sortMenuOpen,
                                            onDismissRequest = { sortMenuOpen = false },
                                            shape = KiyoriUiShapes.card,
                                            containerColor = kiyoriSurfaceColors().popup,
                                        ) {
                                            VaultSort.entries.forEach { option ->
                                                DropdownMenuItem(
                                                    text = { Text(option.label) },
                                                    leadingIcon = {
                                                        if (sort == option) {
                                                            Icon(Icons.Rounded.Check, contentDescription = null)
                                                        }
                                                    },
                                                    onClick = {
                                                        sort = option
                                                        sortMenuOpen = false
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (displayedRecords.isEmpty()) {
                            item(key = "no-match") {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = KiyoriUiShapes.card,
                                    color = MaterialTheme.colorScheme.surface,
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(24.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.SearchOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(32.dp),
                                        )
                                        Text("未找到匹配的密码记录", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "尝试更换关键词或切换上方筛选分类。",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        TextButton(
                                            onClick = {
                                                query = ""
                                                filter = VaultFilter.ALL
                                            },
                                            shape = KiyoriUiShapes.control,
                                        ) {
                                            Text("重置筛选")
                                        }
                                    }
                                }
                            }
                        } else {
                            items(displayedRecords, key = { it.id }) { record ->
                                val isRevealed = record.id in revealedIds
                                val isSelected = record.id in selectedIds
                                ArchivePasswordRecordCard(
                                    record = record,
                                    revealed = isRevealed,
                                    selected = isSelected,
                                    selectionMode = selectionMode,
                                    enabled = !busy,
                                    onUsePassword = onUsePassword?.let { apply ->
                                        {
                                            apply(record.password)
                                            onDismiss()
                                        }
                                    },
                                    onClick = {
                                        if (selectionMode) {
                                            selectedIds = if (isSelected) selectedIds - record.id else selectedIds + record.id
                                        } else {
                                            editorError = null
                                            editing = record
                                        }
                                    },
                                    onLongClick = {
                                        selectedIds = if (isSelected) selectedIds - record.id else selectedIds + record.id
                                    },
                                    onToggleReveal = {
                                        revealedIds = if (isRevealed) revealedIds - record.id else revealedIds + record.id
                                    },
                                    onCopy = {
                                        context.copySensitiveArchivePassword(record.label, record.password)
                                        feedback.show("已复制“${record.label}”密码（系统已标记为敏感内容）")
                                    },
                                    onTogglePin = {
                                        if (busy) return@ArchivePasswordRecordCard
                                        busy = true
                                        scope.launch {
                                            try {
                                                records = withContext(Dispatchers.IO) { vault.togglePin(record.id) }
                                                feedback.show(if (!record.pinned) "已置顶，将优先参与自动匹配" else "已取消置顶")
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                feedback.show("更新置顶状态失败，请重试")
                                            } finally {
                                                busy = false
                                            }
                                        }
                                    },
                                    onEdit = {
                                        editorError = null
                                        editing = record
                                    },
                                    onDelete = { deleting = record },
                                )
                            }
                        }
                    }
                }
            }
        }

        editing?.let { record ->
            ArchivePasswordEditorDialog(
                record = record,
                isNew = records.none { it.id == record.id },
                submitted = busy,
                error = editorError,
                onDismiss = { if (!busy) editing = null },
                onSave = { updated ->
                    if (busy) return@ArchivePasswordEditorDialog
                    busy = true
                    editorError = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { vault.save(updated) }
                            records = withContext(Dispatchers.IO) { vault.read() }
                            editing = null
                            feedback.show("密码已加密保存")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            editorError = failure.message?.takeIf { it.isNotBlank() }
                                ?: "保存失败，原记录未覆盖；请检查密码箱与设备存储"
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }

        deleting?.let { record ->
            KiyoriConfirmDialog(
                title = "删除已保存密码？",
                message = "删除“${record.label}”后，该密码不再自动参与匹配，压缩包文件本身不会改变。",
                confirmText = "删除密码",
                destructive = true,
                busy = busy,
                onDismiss = { if (!busy) deleting = null },
                onConfirm = {
                    if (busy) return@KiyoriConfirmDialog
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { vault.delete(record.id) }
                            records = withContext(Dispatchers.IO) { vault.read() }
                            revealedIds = revealedIds - record.id
                            selectedIds = selectedIds - record.id
                            deleting = null
                            feedback.show("已删除“${record.label}”")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            deleting = null
                            feedback.show("删除密码失败，原记录已保留")
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }

        if (confirmBatchDelete) {
            KiyoriConfirmDialog(
                title = "批量删除 ${selectedIds.size} 项密码？",
                message = "删除后这些密码将不再自动参与压缩包匹配，且无法恢复。压缩包文件本身不受影响。",
                confirmText = "彻底删除",
                destructive = true,
                busy = busy,
                onDismiss = { if (!busy) confirmBatchDelete = false },
                onConfirm = {
                    if (busy) return@KiyoriConfirmDialog
                    val targets = selectedIds
                    busy = true
                    scope.launch {
                        try {
                            records = withContext(Dispatchers.IO) { vault.deleteMany(targets) }
                            revealedIds = revealedIds - targets
                            selectedIds = emptySet()
                            confirmBatchDelete = false
                            feedback.show("已删除 ${targets.size} 项密码")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            confirmBatchDelete = false
                            feedback.show("批量删除失败，原记录已保留")
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }

        if (showBatchImport) {
            ArchivePasswordBatchImportDialog(
                remainingSlots = (ArchivePasswordVault.MAX_RECORDS - records.size).coerceAtLeast(0),
                busy = busy,
                onDismiss = { if (!busy) showBatchImport = false },
                onImport = { parsed ->
                    if (busy) return@ArchivePasswordBatchImportDialog
                    busy = true
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { vault.saveBatch(parsed, skipDuplicates = true) }
                            records = result.records
                            showBatchImport = false
                            val summary = buildString {
                                append("已导入 ${result.addedCount} 项")
                                if (result.skippedDuplicateCount > 0) append("，跳过 ${result.skippedDuplicateCount} 项重复")
                            }
                            feedback.show(summary)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            feedback.show(failure.message ?: "批量导入失败，请检查条目数量与格式")
                        } finally {
                            busy = false
                        }
                    }
                },
            )
        }

        if (showMatchTester) {
            ArchivePasswordMatchTestDialog(
                records = records,
                onDismiss = { showMatchTester = false },
            )
        }
    }
}

@Composable
private fun VaultSecurityOverviewCard(
    totalCount: Int,
    pinnedCount: Int,
    globalCount: Int,
    scopedCount: Int,
    pickerMode: Boolean,
    securityIconTint: Color,
    securityContainer: Color,
) {
    val ratio = (totalCount.toFloat() / ArchivePasswordVault.MAX_RECORDS).coerceIn(0f, 1f)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(KiyoriUiShapes.control)
                        .background(securityContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = securityIconTint,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        if (pickerMode) "点击“填入使用”将密码直接填回压缩包" else "AES-256 本机硬件密钥加密",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "仅存本机受保护目录，不进入系统备份；长按卡片可批量管理。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (totalCount > 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(KiyoriUiShapes.extraSmall),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "置顶 $pinnedCount · 通用 $globalCount · 指定 $scopedCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "$totalCount / ${ArchivePasswordVault.MAX_RECORDS}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VaultErrorCard(message: String, onRetry: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    "密码箱读取失败",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onRetry, shape = KiyoriUiShapes.control) {
                Text("重新读取", color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

@Composable
private fun VaultEmptyStateCard(
    onAdd: () -> Unit,
    onBatchImport: () -> Unit,
) {
    val badgeColors = KiyoriSemanticTone.PURPLE.resolveColors()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = KiyoriUiShapes.card,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(KiyoriUiShapes.card)
                    .background(badgeColors.container),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.VpnKey,
                    contentDescription = null,
                    tint = badgeColors.icon,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                "尚未保存压缩包密码",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "添加常用解压密码后，浏览或解压加密压缩包时将自动按优先级尝试匹配，无需重复手输。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onAdd, shape = KiyoriUiShapes.control) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加密码")
                }
                OutlinedButton(onClick = onBatchImport, shape = KiyoriUiShapes.control) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("批量导入")
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ArchivePasswordRecordCard(
    record: ArchivePasswordRecord,
    revealed: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    enabled: Boolean,
    onUsePassword: (() -> Unit)?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleReveal: () -> Unit,
    onCopy: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember(record.id) { mutableStateOf(false) }
    val badgeTone = when {
        record.pinned -> KiyoriSemanticTone.ORANGE
        record.match.isBlank() -> KiyoriSemanticTone.PURPLE
        else -> KiyoriSemanticTone.BLUE
    }
    val badgeColors = badgeTone.resolveColors()
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(KiyoriUiShapes.card)
            .combinedClickable(
                enabled = enabled,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = KiyoriUiShapes.card,
        color = containerColor,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (selectionMode) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onClick() },
                        enabled = enabled,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(KiyoriUiShapes.control)
                            .background(badgeColors.container),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when {
                                record.pinned -> Icons.Rounded.PushPin
                                record.match.isBlank() -> Icons.Rounded.VpnKey
                                else -> Icons.Rounded.Key
                            },
                            contentDescription = null,
                            tint = badgeColors.icon,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            record.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (record.pinned) {
                            Surface(
                                shape = KiyoriUiShapes.extraSmall,
                                color = KiyoriSemanticTone.ORANGE.resolveColors().container,
                            ) {
                                Text(
                                    "置顶",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = KiyoriSemanticTone.ORANGE.resolveColors().content,
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = if (record.match.isBlank()) "全局自动匹配" else "匹配: ${record.match}",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (!selectionMode) {
                    IconButton(
                        onClick = onTogglePin,
                        enabled = enabled,
                    ) {
                        Icon(
                            if (record.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (record.pinned) "取消置顶" else "置顶优先",
                            tint = if (record.pinned) {
                                KiyoriSemanticTone.ORANGE.resolveColors().icon
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            enabled = enabled,
                        ) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "更多操作")
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                            shape = KiyoriUiShapes.card,
                            containerColor = kiyoriSurfaceColors().popup,
                        ) {
                            if (onUsePassword != null) {
                                DropdownMenuItem(
                                    text = { Text("填入使用") },
                                    leadingIcon = { Icon(Icons.Rounded.CheckCircleOutline, null) },
                                    onClick = { menuExpanded = false; onUsePassword() },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("复制密码") },
                                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                                onClick = { menuExpanded = false; onCopy() },
                            )
                            DropdownMenuItem(
                                text = { Text("编辑") },
                                leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                                onClick = { menuExpanded = false; onEdit() },
                            )
                            DropdownMenuItem(
                                text = { Text(if (record.pinned) "取消置顶" else "置顶优先") },
                                leadingIcon = {
                                    Icon(
                                        if (record.pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                        null,
                                    )
                                },
                                onClick = { menuExpanded = false; onTogglePin() },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                },
                                onClick = { menuExpanded = false; onDelete() },
                            )
                        }
                    }
                }
            }

            // 密码展示与快捷复制条
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = KiyoriUiShapes.control,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (revealed) record.password else "••••••••••••",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        maxLines = if (revealed) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = onToggleReveal, enabled = enabled) {
                        Icon(
                            if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (revealed) "隐藏密码" else "显示密码",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onCopy, enabled = enabled) {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            contentDescription = "复制密码",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (onUsePassword != null && !selectionMode) {
                        FilledTonalButton(
                            onClick = onUsePassword,
                            enabled = enabled,
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.padding(end = 4.dp),
                        ) {
                            Text("填入", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (record.note.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Notes,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        record.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ArchivePasswordEditorDialog(
    record: ArchivePasswordRecord,
    isNew: Boolean,
    submitted: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onSave: (ArchivePasswordRecord) -> Unit,
) {
    var label by remember(record.id) { mutableStateOf(record.label) }
    var password by remember(record.id) { mutableStateOf(record.password) }
    var scopedMode by remember(record.id) { mutableStateOf(record.match.isNotBlank()) }
    var match by remember(record.id) { mutableStateOf(record.match) }
    var note by remember(record.id) { mutableStateOf(record.note) }
    var pinned by remember(record.id) { mutableStateOf(record.pinned) }
    val strength = remember(password) {
        if (password.isEmpty()) null else evaluateArchivePasswordStrength(password)
    }

    KiyoriAlertDialog(
        onDismissRequest = { if (!submitted) onDismiss() },
        title = { Text(if (isNew) "添加压缩包密码" else "编辑密码") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                KiyoriOutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(ArchivePasswordVault.MAX_LABEL_LENGTH) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    placeholder = { Text("例如：工作备份 / 常用解压码") },
                    singleLine = true,
                    enabled = !submitted,
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ArchivePasswordField(
                        value = password,
                        onChange = { password = it },
                        enabled = !submitted,
                        label = "压缩包密码",
                    )
                    if (password.length > ArchivePasswordVault.MAX_PASSWORD_LENGTH) {
                        Text(
                            "密码长度不能超过 ${ArchivePasswordVault.MAX_PASSWORD_LENGTH} 个字符，请缩短后再保存",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        if (strength != null) {
                            val (strengthLabel, strengthTone, progress) = when (strength) {
                                ArchivePasswordStrength.WEAK -> Triple("弱", KiyoriSemanticTone.RED, 0.25f)
                                ArchivePasswordStrength.FAIR -> Triple("一般", KiyoriSemanticTone.ORANGE, 0.5f)
                                ArchivePasswordStrength.GOOD -> Triple("较强", KiyoriSemanticTone.BLUE, 0.78f)
                                ArchivePasswordStrength.STRONG -> Triple("极强", KiyoriSemanticTone.GREEN, 1f)
                            }
                            val toneColor = strengthTone.resolveColors().icon
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .width(72.dp)
                                        .height(4.dp)
                                        .clip(KiyoriUiShapes.extraSmall),
                                    color = toneColor,
                                )
                                Text(
                                    "强度：$strengthLabel（${password.length} 位）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = toneColor,
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }

                        TextButton(
                            onClick = { password = generateStrongArchivePassword(16, includeSymbols = true) },
                            enabled = !submitted,
                            shape = KiyoriUiShapes.control,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("随机生成", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "自动匹配范围",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = "所有压缩包",
                            selected = !scopedMode,
                            enabled = !submitted,
                            onClick = { scopedMode = false },
                        )
                        com.kiyori.ui.components.KiyoriCapsuleChip(
                            label = "指定文件名",
                            selected = scopedMode,
                            enabled = !submitted,
                            onClick = { scopedMode = true },
                        )
                    }
                    if (scopedMode) {
                        KiyoriOutlinedTextField(
                            value = match,
                            onValueChange = { match = it.take(ArchivePasswordVault.MAX_MATCH_LENGTH) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("文件名包含关键词") },
                            placeholder = { Text("多个关键词用逗号分隔，如：备份, 2026") },
                            enabled = !submitted,
                            supportingText = {
                                Text("文件名包含任意一个关键词即命中，忽略大小写。")
                            },
                        )
                    }
                }

                KiyoriOutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(ArchivePasswordVault.MAX_NOTE_LENGTH) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("备注（可选）") },
                    placeholder = { Text("记录来源或用途说明") },
                    enabled = !submitted,
                    maxLines = 3,
                )

                ArchiveCheck(
                    value = pinned,
                    label = "置顶此密码（自动匹配时优先尝试）",
                    enabled = !submitted,
                    onChange = { pinned = it },
                )

                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            val effectiveMatch = if (scopedMode) match.trim() else ""
            val canSave = !submitted &&
                label.isNotBlank() &&
                password.isNotEmpty() &&
                password.length <= ArchivePasswordVault.MAX_PASSWORD_LENGTH &&
                (!scopedMode || effectiveMatch.isNotBlank())
            Button(
                onClick = {
                    val now = System.currentTimeMillis()
                    onSave(
                        record.copy(
                            label = label.trim(),
                            password = password,
                            match = effectiveMatch,
                            note = note.trim(),
                            pinned = pinned,
                            createdAt = if (record.createdAt > 0L) record.createdAt else now,
                            updatedAt = now,
                        ),
                    )
                },
                enabled = canSave,
                shape = KiyoriUiShapes.control,
            ) {
                Text(if (submitted) "保存中…" else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !submitted, shape = KiyoriUiShapes.control) { Text("取消") }
        },
    )
}

@Composable
private fun ArchivePasswordBatchImportDialog(
    remainingSlots: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onImport: (List<ArchivePasswordRecord>) -> Unit,
) {
    var rawText by remember { mutableStateOf("") }
    val parsed = remember(rawText) { parseBatchArchivePasswordLines(rawText) }

    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("批量导入常用密码") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "每行一条，支持以下格式（自动跳过空行、# 注释与重复项）：\n• 直接写密码（设为全局通用）\n• 名称 | 密码\n• 名称 | 密码 | 匹配关键词 | 备注",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KiyoriOutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it.take(32_000) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 140.dp, max = 240.dp),
                    label = { Text("粘贴密码列表") },
                    placeholder = { Text("123456\n工作备份 | Pass#2026 | 备份, 归档") },
                    singleLine = false,
                    enabled = !busy,
                )
                val overLimit = parsed.size > remainingSlots
                Text(
                    text = when {
                        parsed.isEmpty() -> "当前剩余容量：$remainingSlots 项"
                        overLimit -> "已识别 ${parsed.size} 条，超过剩余容量（$remainingSlots 项），请精简后导入。"
                        else -> "已识别 ${parsed.size} 条有效密码（剩余容量 $remainingSlots 项）。"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (overLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onImport(parsed) },
                enabled = !busy && parsed.isNotEmpty() && parsed.size <= remainingSlots,
                shape = KiyoriUiShapes.control,
            ) {
                Text(if (busy) "导入中…" else "导入 (${parsed.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy, shape = KiyoriUiShapes.control) { Text("取消") }
        },
    )
}

@Composable
private fun ArchivePasswordMatchTestDialog(
    records: List<ArchivePasswordRecord>,
    onDismiss: () -> Unit,
) {
    var filename by remember { mutableStateOf("") }
    val matched = remember(records, filename) { matchArchivePasswordRecords(records, filename.trim()) }

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自动匹配顺序测试") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "输入压缩包文件名，预览打开或解压时实际尝试的密码优先级顺序。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KiyoriOutlinedTextField(
                    value = filename,
                    onValueChange = { filename = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("压缩包文件名") },
                    placeholder = { Text("例如：项目备份_2026.7z") },
                    singleLine = true,
                )
                if (filename.isNotBlank()) {
                    if (matched.isEmpty()) {
                        Text(
                            "没有匹配到此文件名的密码记录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            "将按以下顺序依次尝试 ${matched.size} 项：",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        matched.forEachIndexed { index, item ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = KiyoriUiShapes.control,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        "#${index + 1}",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            buildString {
                                                append(if (item.match.isBlank()) "全局通用" else "规则命中：${item.match}")
                                                if (item.pinned) append(" · 已置顶")
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, shape = KiyoriUiShapes.control) { Text("关闭") } },
    )
}

private fun Context.copySensitiveArchivePassword(label: String, password: String) {
    val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText("压缩包密码：$label", password).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    manager.setPrimaryClip(clip)
}
