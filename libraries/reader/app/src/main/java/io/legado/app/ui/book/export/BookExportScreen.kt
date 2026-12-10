package io.legado.app.ui.book.export

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.constant.IntentAction
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookGroup
import io.legado.app.help.book.getExportFileName
import io.legado.app.help.book.tryParesExportFileName
import io.legado.app.service.ExportBookService
import io.legado.app.ui.theme.LegadoTheme
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.AppTextField
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.button.series.MediumTonalButton
import io.legado.app.ui.widget.components.button.series.SmallTonalButton
import io.legado.app.ui.widget.components.card.NormalCard
import io.legado.app.ui.widget.components.icon.AppIcons
import io.legado.app.ui.widget.components.image.cover.CoilBookCover
import io.legado.app.ui.widget.components.lazylist.FastScrollLazyColumn
import io.legado.app.ui.widget.components.list.ListUiState
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenu
import io.legado.app.ui.widget.components.menuItem.RoundDropdownMenuItem
import io.legado.app.ui.widget.components.modalBottomSheet.AppModalBottomSheet
import io.legado.app.ui.widget.components.progressIndicator.AppCircularProgressIndicator
import io.legado.app.ui.widget.components.progressIndicator.AppLinearProgressIndicator
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.text.AppText
import io.legado.app.ui.widget.components.topbar.DynamicTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarActionButton
import io.legado.app.utils.ACache
import io.legado.app.utils.FileDoc
import io.legado.app.utils.checkWrite
import io.legado.app.utils.isContentScheme
import io.legado.app.utils.startService
import io.legado.app.utils.toastOnUi
import io.legado.app.utils.verificationField
import org.koin.androidx.compose.koinViewModel
import java.nio.charset.Charset

private val COMMON_EXPORT_CHARSETS = listOf(
    "UTF-8",
    "GBK",
    "GB18030",
    "GB2312",
    "UTF-16LE",
    "UTF-16BE",
    "Big5",
)

private val FILENAME_PRESETS = listOf(
    "默认格式" to "",
    "仅书名" to "name",
    "书名 - 作者" to "name + ' - ' + author",
    "[作者] 书名" to "'[' + author + '] ' + name",
)

private data class BookExportListState(
    override val items: List<BookExportItem> = emptyList(),
    override val selectedIds: Set<Any> = emptySet(),
    override val searchKey: String = "",
    override val isSearch: Boolean = false,
    override val isLoading: Boolean = false,
) : ListUiState<BookExportItem>

@Composable
fun BookExportRouteScreen(
    initialBookUrl: String? = null,
    onBackClick: () -> Unit,
    onNavigateToCacheManage: () -> Unit,
    viewModel: BookExportViewModel = koinViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is BookExportEffect.ShowMessage -> context.toastOnUi(effect.message)
            }
        }
    }

    BookExportScreen(
        state = state,
        initialBookUrl = initialBookUrl,
        onBackClick = onBackClick,
        onNavigateToCacheManage = onNavigateToCacheManage,
        viewModel = viewModel,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BookExportScreen(
    state: BookExportUiState,
    initialBookUrl: String?,
    onBackClick: () -> Unit,
    onNavigateToCacheManage: () -> Unit,
    viewModel: BookExportViewModel,
) {
    val context = LocalContext.current
    val scrollBehavior = GlassTopAppBarDefaults.defaultScrollBehavior()
    val listState = rememberLazyListState()

    var isSearchMode by rememberSaveable { mutableStateOf(false) }
    var searchKey by rememberSaveable { mutableStateOf("") }
    var selectedGroupId by rememberSaveable { mutableLongStateOf(BookGroup.IdAll) }
    var onlyCachedFilter by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var showGroupMenu by remember { mutableStateOf(false) }
    var showSettingsSheet by remember { mutableStateOf(false) }
    var showCharsetDialog by remember { mutableStateOf(false) }
    var showFileNameDialog by remember { mutableStateOf(false) }
    var showExportAllConfirm by remember { mutableStateOf(false) }
    var uncachedWarningBook by remember { mutableStateOf<BookExportItem?>(null) }

    // 选完目录后继续执行的待导出队列
    var pendingExportBooks by remember { mutableStateOf<List<Book>>(emptyList()) }

    // 自定义 EPUB 分卷导出弹窗状态
    var customEpubBook by remember { mutableStateOf<Book?>(null) }
    var customEpubPath by remember { mutableStateOf("") }

    val filteredItems = remember(
        state.items,
        searchKey,
        isSearchMode,
        selectedGroupId,
        onlyCachedFilter,
        initialBookUrl,
    ) {
        val base = state.items.filter { item ->
            val matchesGroup = when (selectedGroupId) {
                BookGroup.IdAll -> true
                BookGroup.IdNetNone -> item.book.group == 0L
                else -> (item.book.group and selectedGroupId) > 0L
            }
            val matchesCached = !onlyCachedFilter || item.hasExportableContent
            val matchesSearch = !isSearchMode || searchKey.isBlank() ||
                item.book.name.contains(searchKey.trim(), ignoreCase = true) ||
                item.book.getRealAuthor().contains(searchKey.trim(), ignoreCase = true) ||
                item.book.originName.contains(searchKey.trim(), ignoreCase = true)
            matchesGroup && matchesCached && matchesSearch
        }
        if (initialBookUrl.isNullOrBlank()) {
            base
        } else {
            val focused = base.firstOrNull { it.bookUrl == initialBookUrl }
            if (focused != null) listOf(focused) + base.filterNot { it.bookUrl == initialBookUrl } else base
        }
    }

    val groupOptions = remember(state.groups) {
        listOf(
            BookGroup.IdAll to "全部分组",
            BookGroup.IdNetNone to "未分组",
        ) + state.groups.map { it.groupId to it.groupName }
    }

    val listUiState = remember(filteredItems, state.selectedBookUrls, searchKey, isSearchMode, selectionMode) {
        BookExportListState(
            items = filteredItems,
            selectedIds = if (selectionMode) state.selectedBookUrls.mapTo(linkedSetOf()) { it as Any } else emptySet(),
            searchKey = searchKey,
            isSearch = isSearchMode,
            isLoading = state.isLoading,
        )
    }

    BackHandler(enabled = selectionMode) {
        selectionMode = false
        viewModel.clearSelection()
    }

    fun launchExportNow(books: List<Book>, dirPath: String) {
        if (books.isEmpty()) return
        if (books.size == 1 && state.isCustomEpubExport) {
            customEpubPath = dirPath
            customEpubBook = books.single()
            return
        }
        books.forEach { book ->
            startExportBookService(
                context = context,
                path = dirPath,
                book = book,
                exportTypeIndex = state.settings.exportType,
            )
        }
        val format = state.exportFormatLabel
        context.toastOnUi(
            if (books.size == 1) {
                "开始导出《${books.single().name}》（$format）"
            } else {
                "已将 ${books.size} 本书籍加入 $format 导出队列"
            }
        )
    }

    val pickExportDirLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) {
            pendingExportBooks = emptyList()
            return@rememberLauncherForActivityResult
        }
        val resolvedPath = if (uri.isContentScheme()) {
            val modeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, modeFlags) }
            uri.toString()
        } else {
            uri.path.orEmpty()
        }
        if (resolvedPath.isBlank()) {
            pendingExportBooks = emptyList()
            context.toastOnUi("未能识别所选目录路径")
            return@rememberLauncherForActivityResult
        }
        viewModel.saveExportDirectory(resolvedPath)
        val booksToRun = pendingExportBooks
        pendingExportBooks = emptyList()
        if (booksToRun.isNotEmpty()) {
            launchExportNow(booksToRun, resolvedPath)
        }
    }

    fun requestExportBooks(books: List<Book>) {
        if (books.isEmpty()) {
            context.toastOnUi("请先选择要导出的书籍")
            return
        }
        val currentPath = ACache.get().getAsString(EXPORT_BOOK_PATH_CACHE_KEY).orEmpty()
        val isWritable = currentPath.isNotBlank() && runCatching {
            FileDoc.fromDir(currentPath).checkWrite()
        }.getOrDefault(false)
        if (!isWritable) {
            pendingExportBooks = books
            context.toastOnUi("请先选择一个可写入的导出目录")
            pickExportDirLauncher.launch(null)
            return
        }
        launchExportNow(books, currentPath)
    }

    fun handleSingleBookExportClick(item: BookExportItem) {
        if (!item.hasExportableContent) {
            uncachedWarningBook = item
        } else {
            requestExportBooks(listOf(item.book))
        }
    }

    val topSubtitle = remember(state.activeExportCount, state.settings, state.exportableBookCount) {
        when {
            state.activeExportCount > 0 ->
                "正在导出 ${state.activeExportCount} 本 · ${state.exportFormatLabel}" +
                    if (!state.isEpubFormat) " (${state.settings.exportCharset})" else ""
            else ->
                "${state.exportFormatLabel}" +
                    (if (!state.isEpubFormat) " · ${state.settings.exportCharset}" else " · 电子书") +
                    " · 可导出 ${state.exportableBookCount} 本"
        }
    }

    AppScaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            DynamicTopAppBar(
                title = "导出书籍",
                subtitle = topSubtitle,
                state = listUiState,
                onBackClick = {
                    if (selectionMode) {
                        selectionMode = false
                        viewModel.clearSelection()
                    } else {
                        onBackClick()
                    }
                },
                onSearchToggle = { active ->
                    isSearchMode = active
                    if (!active) searchKey = ""
                },
                onSearchQueryChange = { searchKey = it },
                searchPlaceholder = "筛选书名 / 作者 / 书源",
                onClearSelection = {
                    selectionMode = false
                    viewModel.clearSelection()
                },
                topBarActions = {
                    if (state.activeExportCount > 0) {
                        TopBarActionButton(
                            onClick = { stopExportBookService(context) },
                            imageVector = Icons.Outlined.StopCircle,
                            contentDescription = "停止导出",
                        )
                    }
                    Box {
                        TopBarActionButton(
                            onClick = { showGroupMenu = true },
                            imageVector = AppIcons.Filter,
                            contentDescription = stringResource(R.string.a11y_group_filter),
                        )
                        RoundDropdownMenu(
                            expanded = showGroupMenu,
                            onDismissRequest = { showGroupMenu = false },
                        ) { dismiss ->
                            groupOptions.forEach { (groupId, groupName) ->
                                RoundDropdownMenuItem(
                                    text = groupName,
                                    isSelected = groupId == selectedGroupId,
                                    onClick = {
                                        selectedGroupId = groupId
                                        dismiss()
                                    },
                                )
                            }
                        }
                    }
                    TopBarActionButton(
                        onClick = { showSettingsSheet = true },
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "导出高级设置",
                    )
                    TopBarActionButton(
                        onClick = { viewModel.refreshAll() },
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.legado_md3_refresh),
                    )
                },
                scrollBehavior = scrollBehavior,
            )
        },
        bottomBar = {
            AnimatedVisibility(visible = selectionMode) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp,
                    color = LegadoTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            AppText(
                                text = "已选 ${state.selectedBookUrls.size} 本书籍",
                                style = LegadoTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            AppText(
                                text = "格式：${state.exportFormatLabel}" +
                                    if (!state.isEpubFormat) " · ${state.settings.exportCharset}" else "",
                                style = LegadoTheme.typography.labelSmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = {
                                val cachedUrls = filteredItems
                                    .filter { it.hasExportableContent }
                                    .map { it.bookUrl }
                                viewModel.selectBookUrls(cachedUrls)
                            }
                        ) {
                            AppText("选已缓存")
                        }
                        MediumTonalButton(
                            onClick = {
                                val selectedBooks = state.items
                                    .filter { it.bookUrl in state.selectedBookUrls }
                                    .map { it.book }
                                selectionMode = false
                                viewModel.clearSelection()
                                requestExportBooks(selectedBooks)
                            },
                            text = "开始导出",
                            enabled = state.selectedBookUrls.isNotEmpty(),
                        )
                    }
                }
            }
        },
    ) { contentPadding ->
        FastScrollLazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = adaptiveContentPadding(
                top = contentPadding.calculateTopPadding() + 8.dp,
                bottom = contentPadding.calculateBottomPadding() + 32.dp,
                horizontal = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "export_config_panel") {
                ExportConfigHeroCard(
                    state = state,
                    onSelectFormat = { viewModel.setExportType(it) },
                    onPickDirectory = {
                        pendingExportBooks = emptyList()
                        pickExportDirLauncher.launch(null)
                    },
                    onSelectCharset = { viewModel.setExportCharset(it) },
                    onOpenCustomCharset = { showCharsetDialog = true },
                    onToggleUseReplace = { viewModel.setUseReplace(it) },
                    onToggleNoChapterName = { viewModel.setNoChapterName(it) },
                    onToggleExportPictures = { viewModel.setExportPictureFile(it) },
                    onToggleCustomEpub = { viewModel.setEnableCustomExport(it) },
                    onOpenAdvancedSettings = { showSettingsSheet = true },
                )
            }

            item(key = "filter_and_batch_bar") {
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
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = !onlyCachedFilter,
                            onClick = { onlyCachedFilter = false },
                            label = { AppText("全部 (${state.items.size})") },
                        )
                        FilterChip(
                            selected = onlyCachedFilter,
                            onClick = { onlyCachedFilter = true },
                            label = { AppText("仅已缓存 (${state.exportableBookCount})") },
                        )
                        FilterChip(
                            selected = selectionMode,
                            onClick = {
                                selectionMode = !selectionMode
                                if (!selectionMode) viewModel.clearSelection()
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.SelectAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = { AppText(if (selectionMode) "退出多选" else "多选") },
                        )
                    }
                    SmallTonalButton(
                        onClick = { showExportAllConfirm = true },
                        text = "全部导出",
                        icon = Icons.Outlined.DoneAll,
                        enabled = filteredItems.any { it.hasExportableContent },
                    )
                }
            }

            if (state.isLoading) {
                item(key = "loading_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        AppCircularProgressIndicator()
                    }
                }
            } else if (filteredItems.isEmpty()) {
                item(key = "empty_state") {
                    NormalCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 16.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.UploadFile,
                                contentDescription = null,
                                tint = LegadoTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp),
                            )
                            AppText(
                                text = if (onlyCachedFilter) "当前筛选下暂无已缓存书籍" else "书架中暂无可导出书籍",
                                style = LegadoTheme.typography.titleSmall,
                                fontWeight = FontWeight.Medium,
                            )
                            AppText(
                                text = "网络书籍需先在缓存管理中下载章节，再导出为 TXT 或 EPUB 文件。",
                                style = LegadoTheme.typography.bodySmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                            )
                            SmallTonalButton(
                                onClick = onNavigateToCacheManage,
                                text = "前往缓存管理",
                                icon = Icons.Outlined.Download,
                            )
                        }
                    }
                }
            } else {
                items(
                    items = filteredItems,
                    key = { it.bookUrl },
                ) { item ->
                    val isFocused = !initialBookUrl.isNullOrBlank() && item.bookUrl == initialBookUrl
                    val isSelected = item.bookUrl in state.selectedBookUrls
                    BookExportCard(
                        item = item,
                        formatLabel = state.exportFormatLabel,
                        isCustomEpub = state.isCustomEpubExport,
                        isFocused = isFocused,
                        selectionMode = selectionMode,
                        isSelected = isSelected,
                        onToggleSelect = { viewModel.toggleBookSelection(item.bookUrl) },
                        onExportClick = { handleSingleBookExportClick(item) },
                    )
                }
            }
        }
    }

    // 导出高级设置底栏 Sheet
    AppModalBottomSheet(
        show = showSettingsSheet,
        onDismissRequest = { showSettingsSheet = false },
        title = "导出高级设置",
    ) {
        val sampleBook = remember(state.items) {
            state.items.firstOrNull()?.book ?: Book(name = "示例书名", author = "示例作者")
        }
        val previewFileName = remember(sampleBook, state.settings.bookExportFileName, state.settings.exportType) {
            val ext = if (state.isEpubFormat) "epub" else "txt"
            sampleBook.getExportFileName(ext, state.settings.bookExportFileName)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SplicedColumnGroup(title = "内容与编码") {
                ClickableSettingItem(
                    title = "文字编码（TXT）",
                    description = "当前：${state.settings.exportCharset}（导出 TXT 文件时生效）",
                    onClick = { showCharsetDialog = true },
                )
                SwitchSettingItem(
                    title = "启用替换净化规则",
                    description = "导出正文时应用书籍与全局替换规则，过滤广告与乱码",
                    checked = state.settings.exportUseReplace,
                    onCheckedChange = { viewModel.setUseReplace(it) },
                )
                SwitchSettingItem(
                    title = "不导出章节标题",
                    description = "仅导出章节正文内容，避免与正文首行标题重复",
                    checked = state.settings.exportNoChapterName,
                    onCheckedChange = { viewModel.setNoChapterName(it) },
                )
                SwitchSettingItem(
                    title = "TXT 同时导出插图文件",
                    description = "将已缓存的章节插图一并导出至同名图片子目录",
                    checked = state.settings.exportPictureFile,
                    onCheckedChange = { viewModel.setExportPictureFile(it) },
                )
            }
            SplicedColumnGroup(title = "命名、分卷与同步") {
                ClickableSettingItem(
                    title = "导出文件名规则",
                    description = "预览：$previewFileName",
                    onClick = { showFileNameDialog = true },
                )
                SwitchSettingItem(
                    title = "EPUB 自定义章节范围与分卷",
                    description = "单本导出 EPUB 时可指定章节范围与单文件最大章节数",
                    checked = state.settings.enableCustomExport,
                    onCheckedChange = { viewModel.setEnableCustomExport(it) },
                )
                SwitchSettingItem(
                    title = "并发加速导出",
                    description = "多线程并发处理章节内容，提升大部头导出速度",
                    checked = state.settings.parallelExportBook,
                    onCheckedChange = { viewModel.setParallelExport(it) },
                )
                SwitchSettingItem(
                    title = "导出后同步上传 WebDAV",
                    description = "完成本地导出后自动上传副本到已配置的 WebDAV 服务器",
                    checked = state.settings.exportToWebDav,
                    onCheckedChange = { viewModel.setExportToWebDav(it) },
                )
            }
        }
    }

    // 自定义文字编码对话框
    if (showCharsetDialog) {
        var charsetInput by remember(state.settings.exportCharset) {
            mutableStateOf(state.settings.exportCharset)
        }
        val isCharsetValid = remember(charsetInput) {
            charsetInput.trim().isNotEmpty() && runCatching {
                Charset.isSupported(charsetInput.trim())
            }.getOrDefault(false)
        }
        AppAlertDialog(
            show = true,
            onDismissRequest = { showCharsetDialog = false },
            title = "选择 TXT 文字编码",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppText(
                        text = "推荐 UTF-8（跨设备通用）；旧款电纸书或 Windows 记事本可选 GB18030 / GBK。",
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        COMMON_EXPORT_CHARSETS.forEach { preset ->
                            FilterChip(
                                selected = charsetInput.equals(preset, ignoreCase = true),
                                onClick = { charsetInput = preset },
                                label = { AppText(preset) },
                            )
                        }
                    }
                    AppTextField(
                        value = charsetInput,
                        onValueChange = { charsetInput = it },
                        label = "编码名称（支持自定义 Charset）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!isCharsetValid) {
                        AppText(
                            text = "当前设备不支持该编码名称，请检查拼写",
                            style = LegadoTheme.typography.labelSmall,
                            color = LegadoTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmText = stringResource(R.string.legado_md3_ok),
            onConfirm = {
                if (viewModel.setExportCharset(charsetInput)) {
                    showCharsetDialog = false
                }
            },
            dismissText = stringResource(R.string.legado_md3_cancel),
            onDismiss = { showCharsetDialog = false },
        )
    }

    // 自定义导出文件名 JS 规则对话框
    if (showFileNameDialog) {
        var ruleInput by remember(state.settings.bookExportFileName) {
            mutableStateOf(state.settings.bookExportFileName.orEmpty())
        }
        val sampleBook = remember(state.items) {
            state.items.firstOrNull()?.book ?: Book(name = "三体", author = "刘慈欣")
        }
        val isRuleValid = remember(ruleInput) {
            ruleInput.isBlank() || tryParesExportFileName(ruleInput)
        }
        val previewName = remember(ruleInput, sampleBook, state.isEpubFormat) {
            val ext = if (state.isEpubFormat) "epub" else "txt"
            if (!isRuleValid) "规则语法有误" else sampleBook.getExportFileName(ext, ruleInput.ifBlank { null })
        }
        AppAlertDialog(
            show = true,
            onDismissRequest = { showFileNameDialog = false },
            title = "导出文件名规则",
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AppText(
                        text = "可用 JS 变量：name（书名）、author（作者）。留空使用默认命名。",
                        style = LegadoTheme.typography.bodySmall,
                        color = LegadoTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FILENAME_PRESETS.forEach { (label, expr) ->
                            FilterChip(
                                selected = ruleInput.trim() == expr,
                                onClick = { ruleInput = expr },
                                label = { AppText(label) },
                            )
                        }
                    }
                    AppTextField(
                        value = ruleInput,
                        onValueChange = { ruleInput = it },
                        label = "JS 表达式（如 name + ' - ' + author）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Surface(
                        color = LegadoTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            AppText(
                                text = "实时预览",
                                style = LegadoTheme.typography.labelSmall,
                                color = LegadoTheme.colorScheme.onSurfaceVariant,
                            )
                            AppText(
                                text = previewName,
                                style = LegadoTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (isRuleValid) LegadoTheme.colorScheme.primary else LegadoTheme.colorScheme.error,
                            )
                        }
                    }
                }
            },
            confirmText = stringResource(R.string.legado_md3_ok),
            onConfirm = {
                if (isRuleValid) {
                    viewModel.setBookExportFileName(ruleInput)
                    showFileNameDialog = false
                } else {
                    context.toastOnUi("文件名规则语法不正确，请检查后再保存")
                }
            },
            dismissText = stringResource(R.string.legado_md3_cancel),
            onDismiss = { showFileNameDialog = false },
        )
    }

    // 自定义分卷 EPUB 导出对话框
    customEpubBook?.let { targetBook ->
        CustomEpubExportDialog(
            book = targetBook,
            initialEpisodeRule = state.settings.episodeExportFileName,
            onDismiss = { customEpubBook = null },
            onConfirm = { scope, size, episodeRule ->
                viewModel.setEpisodeExportFileName(episodeRule)
                context.startService<ExportBookService> {
                    action = IntentAction.start
                    putExtra("bookUrl", targetBook.bookUrl)
                    putExtra("exportType", "epub")
                    putExtra("exportPath", customEpubPath)
                    putExtra("epubScope", scope)
                    putExtra("epubSize", size)
                }
                context.toastOnUi("开始分卷导出《${targetBook.name}》（EPUB）")
                customEpubBook = null
            },
        )
    }

    // 导出全部已缓存确认对话框
    if (showExportAllConfirm) {
        val exportableTargets = filteredItems.filter { it.hasExportableContent }
        AppAlertDialog(
            show = true,
            onDismissRequest = { showExportAllConfirm = false },
            title = "批量导出全部已缓存书籍",
            text = buildString {
                append("将按当前设置导出 ${exportableTargets.size} 本书籍：\n")
                append("• 格式：${state.exportFormatLabel}")
                if (!state.isEpubFormat) append("（${state.settings.exportCharset}）")
                append("\n• 替换规则：${if (state.settings.exportUseReplace) "启用" else "不启用"}")
                append("\n• 导出目录：${state.exportDirDisplayName}")
            },
            confirmText = "开始导出",
            onConfirm = {
                showExportAllConfirm = false
                requestExportBooks(exportableTargets.map { it.book })
            },
            dismissText = stringResource(R.string.legado_md3_cancel),
            onDismiss = { showExportAllConfirm = false },
        )
    }

    // 0 缓存书籍友好提示对话框
    uncachedWarningBook?.let { item ->
        AppAlertDialog(
            show = true,
            onDismissRequest = { uncachedWarningBook = null },
            title = "该书暂无已缓存章节",
            text = "《${item.book.name}》当前已缓存 0 章。建议先前往「缓存管理」下载章节后再导出，否则导出文件中的未缓存章节内容会为空。",
            confirmText = "前往缓存管理",
            onConfirm = {
                uncachedWarningBook = null
                onNavigateToCacheManage()
            },
            dismissText = "仍要导出",
            onDismiss = {
                val target = item.book
                uncachedWarningBook = null
                requestExportBooks(listOf(target))
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExportConfigHeroCard(
    state: BookExportUiState,
    onSelectFormat: (Int) -> Unit,
    onPickDirectory: () -> Unit,
    onSelectCharset: (String) -> Unit,
    onOpenCustomCharset: () -> Unit,
    onToggleUseReplace: (Boolean) -> Unit,
    onToggleNoChapterName: (Boolean) -> Unit,
    onToggleExportPictures: (Boolean) -> Unit,
    onToggleCustomEpub: (Boolean) -> Unit,
    onOpenAdvancedSettings: () -> Unit,
) {
    NormalCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 1. 导出格式双卡切换
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FormatOptionCard(
                    modifier = Modifier.weight(1f),
                    title = "TXT 纯文本",
                    subtitle = "兼容全部阅读器，可选编码",
                    icon = Icons.Outlined.Description,
                    selected = !state.isEpubFormat,
                    onClick = { onSelectFormat(0) },
                )
                FormatOptionCard(
                    modifier = Modifier.weight(1f),
                    title = "EPUB 电子书",
                    subtitle = "含目录、封面、插图与分卷",
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    selected = state.isEpubFormat,
                    onClick = { onSelectFormat(1) },
                )
            }

            // 2. TXT 编码快速切换栏
            AnimatedVisibility(visible = !state.isEpubFormat) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        AppText(
                            text = "文字编码",
                            style = LegadoTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = LegadoTheme.colorScheme.onSurfaceVariant,
                        )
                        AppText(
                            text = "当前：${state.settings.exportCharset}",
                            style = LegadoTheme.typography.labelSmall,
                            color = LegadoTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val quickCharsets = remember { listOf("UTF-8", "GBK", "GB18030", "UTF-16LE", "Big5") }
                        val isCustom = quickCharsets.none { it.equals(state.settings.exportCharset, ignoreCase = true) }
                        quickCharsets.forEach { cs ->
                            val selected = state.settings.exportCharset.equals(cs, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectCharset(cs) },
                                label = { AppText(cs) },
                                leadingIcon = if (selected) {
                                    {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else null,
                            )
                        }
                        FilterChip(
                            selected = isCustom,
                            onClick = onOpenCustomCharset,
                            label = {
                                AppText(if (isCustom) "${state.settings.exportCharset} · 自定义" else "更多编码…")
                            },
                        )
                    }
                }
            }

            // 3. 常用开关标签组
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToggleOptionChip(
                    label = "启用替换规则",
                    checked = state.settings.exportUseReplace,
                    onToggle = onToggleUseReplace,
                )
                ToggleOptionChip(
                    label = "不导出章节名",
                    checked = state.settings.exportNoChapterName,
                    onToggle = onToggleNoChapterName,
                )
                if (!state.isEpubFormat) {
                    ToggleOptionChip(
                        label = "导出插图",
                        checked = state.settings.exportPictureFile,
                        onToggle = onToggleExportPictures,
                    )
                } else {
                    ToggleOptionChip(
                        label = "自定义分卷",
                        checked = state.settings.enableCustomExport,
                        onToggle = onToggleCustomEpub,
                    )
                }
                FilterChip(
                    selected = state.settings.exportToWebDav || state.settings.parallelExportBook ||
                        !state.settings.bookExportFileName.isNullOrBlank(),
                    onClick = onOpenAdvancedSettings,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { AppText("命名与高级") },
                )
            }

            HorizontalDivider(color = LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            // 4. 导出目录状态条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onPickDirectory)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (state.isExportDirWritable) {
                        LegadoTheme.colorScheme.primaryContainer
                    } else {
                        LegadoTheme.colorScheme.errorContainer
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isExportDirWritable) {
                                Icons.Outlined.FolderOpen
                            } else {
                                Icons.Outlined.WarningAmber
                            },
                            contentDescription = null,
                            tint = if (state.isExportDirWritable) {
                                LegadoTheme.colorScheme.onPrimaryContainer
                            } else {
                                LegadoTheme.colorScheme.onErrorContainer
                            },
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppText(
                            text = "导出目录",
                            style = LegadoTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        if (state.settings.exportToWebDav) {
                            Icon(
                                imageVector = Icons.Outlined.CloudUpload,
                                contentDescription = "同步 WebDAV",
                                tint = LegadoTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    AppText(
                        text = state.exportDirDisplayName,
                        style = LegadoTheme.typography.bodySmall,
                        color = if (state.isExportDirWritable) {
                            LegadoTheme.colorScheme.onSurfaceVariant
                        } else {
                            LegadoTheme.colorScheme.error
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SmallTonalButton(
                    onClick = onPickDirectory,
                    text = if (state.isExportDirWritable) "更改" else "选择目录",
                )
            }
        }
    }
}

@Composable
private fun FormatOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (selected) {
        LegadoTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
    } else {
        LegadoTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f)
    }
    val borderColor = if (selected) {
        LegadoTheme.colorScheme.primary
    } else {
        LegadoTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.25.dp else 0.75.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) LegadoTheme.colorScheme.primary else LegadoTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                AppText(
                    text = title,
                    style = LegadoTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) LegadoTheme.colorScheme.onPrimaryContainer else LegadoTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            }
            AppText(
                text = subtitle,
                style = LegadoTheme.typography.labelSmall,
                color = if (selected) {
                    LegadoTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                } else {
                    LegadoTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ToggleOptionChip(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    FilterChip(
        selected = checked,
        onClick = { onToggle(!checked) },
        leadingIcon = if (checked) {
            {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else null,
        label = { AppText(label) },
        colors = FilterChipDefaults.filterChipColors(),
    )
}

@Composable
private fun BookExportCard(
    item: BookExportItem,
    formatLabel: String,
    isCustomEpub: Boolean,
    isFocused: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    onExportClick: () -> Unit,
) {
    val border = when {
        isSelected -> BorderStroke(1.5.dp, LegadoTheme.colorScheme.primary)
        isFocused -> BorderStroke(1.25.dp, LegadoTheme.colorScheme.primary.copy(alpha = 0.7f))
        else -> null
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (selectionMode) onToggleSelect() else onExportClick()
            },
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) {
            LegadoTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            LegadoTheme.colorScheme.surfaceContainerLow
        },
        border = border,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                )
            }
            CoilBookCover(
                path = item.book.getDisplayCover(),
                name = item.book.name,
                author = item.book.getRealAuthor(),
                sourceOrigin = item.book.origin,
                modifier = Modifier
                    .width(46.dp)
                    .height(64.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AppText(
                        text = item.book.name,
                        style = LegadoTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isFocused) {
                        Surface(
                            color = LegadoTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            AppText(
                                text = "当前书籍",
                                style = LegadoTheme.typography.labelSmall,
                                color = LegadoTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                val authorSource = buildString {
                    val author = item.book.getRealAuthor().ifBlank { "未知作者" }
                    append(author)
                    append(" · ")
                    append(if (item.isLocalBook) "本地书籍" else item.book.originName.ifBlank { "网络书源" })
                }
                AppText(
                    text = authorSource,
                    style = LegadoTheme.typography.bodySmall,
                    color = LegadoTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                val cacheLabel = if (item.isLocalBook) {
                    "本地全文可导出 · 共 ${item.totalChapterCount} 章"
                } else {
                    "已缓存 ${item.cachedChapterCount} / ${item.totalChapterCount} 章"
                }
                AppText(
                    text = cacheLabel,
                    style = LegadoTheme.typography.labelSmall,
                    color = if (item.hasExportableContent) {
                        LegadoTheme.colorScheme.primary
                    } else {
                        LegadoTheme.colorScheme.onSurfaceVariant
                    },
                )

                if (item.isExporting) {
                    AppLinearProgressIndicator(
                        progress = item.exportFraction,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AppText(
                        text = "正在导出 ${item.exportProgress} / ${item.totalChapterCount} 章…",
                        style = LegadoTheme.typography.labelSmall,
                        color = LegadoTheme.colorScheme.primary,
                    )
                } else if (!item.exportMessage.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val isSuccess = item.exportMessage.contains("成功")
                        if (isSuccess) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = LegadoTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        AppText(
                            text = item.exportMessage,
                            style = LegadoTheme.typography.labelSmall,
                            color = if (isSuccess) {
                                LegadoTheme.colorScheme.primary
                            } else {
                                LegadoTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (!item.isLocalBook && item.totalChapterCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(LegadoTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(item.cacheFraction)
                                .height(3.dp)
                                .background(LegadoTheme.colorScheme.primary.copy(alpha = 0.7f)),
                        )
                    }
                }
            }

            if (!selectionMode) {
                if (item.isExporting) {
                    AppCircularProgressIndicator(modifier = Modifier.size(24.dp))
                } else {
                    SmallTonalButton(
                        onClick = onExportClick,
                        text = if (isCustomEpub) "分卷" else formatLabel,
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomEpubExportDialog(
    book: Book,
    initialEpisodeRule: String,
    onDismiss: () -> Unit,
    onConfirm: (scope: String, size: Int, episodeRule: String) -> Unit,
) {
    val context = LocalContext.current
    var exportAllChapters by remember(book.bookUrl) { mutableStateOf(true) }
    var scopeInput by remember(book.bookUrl) { mutableStateOf("1-${book.totalChapterNum.coerceAtLeast(1)}") }
    var sizeInput by remember(book.bookUrl) { mutableStateOf(book.totalChapterNum.coerceAtLeast(1).toString()) }
    var episodeRuleInput by remember(book.bookUrl, initialEpisodeRule) { mutableStateOf(initialEpisodeRule) }
    var scopeError by remember { mutableStateOf<String?>(null) }

    val previewName = remember(book, episodeRuleInput) {
        if (episodeRuleInput.isNotBlank() && !tryParesExportFileName(episodeRuleInput)) {
            "分卷命名规则语法有误"
        } else {
            book.getExportFileName("epub", 1, episodeRuleInput.ifBlank { null })
        }
    }

    AppAlertDialog(
        show = true,
        onDismissRequest = onDismiss,
        title = "EPUB 分卷导出 · 《${book.name}》",
        content = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { exportAllChapters = !exportAllChapters },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = exportAllChapters,
                        onCheckedChange = { exportAllChapters = it },
                    )
                    AppText(
                        text = "导出全部章节（共 ${book.totalChapterNum} 章）",
                        style = LegadoTheme.typography.bodyMedium,
                    )
                }
                if (!exportAllChapters) {
                    AppTextField(
                        value = scopeInput,
                        onValueChange = {
                            scopeInput = it
                            scopeError = null
                        },
                        label = "章节范围（如 1-50,55,60-120）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    scopeError?.let {
                        AppText(
                            text = it,
                            style = LegadoTheme.typography.labelSmall,
                            color = LegadoTheme.colorScheme.error,
                        )
                    }
                }
                AppTextField(
                    value = sizeInput,
                    onValueChange = { value ->
                        sizeInput = value.filter { it.isDigit() }
                    },
                    label = "单个 EPUB 文件包含章节数",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                AppTextField(
                    value = episodeRuleInput,
                    onValueChange = { episodeRuleInput = it },
                    label = "分卷文件名 JS 规则（变量：name, author, epubIndex）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Surface(
                    color = LegadoTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        AppText(
                            text = "第 1 卷文件名预览",
                            style = LegadoTheme.typography.labelSmall,
                            color = LegadoTheme.colorScheme.onSurfaceVariant,
                        )
                        AppText(
                            text = previewName,
                            style = LegadoTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = LegadoTheme.colorScheme.primary,
                        )
                    }
                }
            }
        },
        confirmText = "开始分卷导出",
        onConfirm = {
            val finalScope = if (exportAllChapters) {
                "1-${book.totalChapterNum.coerceAtLeast(1)}"
            } else {
                scopeInput.trim()
            }
            if (!verificationField(finalScope)) {
                scopeError = "章节范围格式不正确，例如：1-50,55,60-120"
                return@AppAlertDialog
            }
            if (episodeRuleInput.isNotBlank() && !tryParesExportFileName(episodeRuleInput)) {
                context.toastOnUi("分卷文件名规则语法不正确")
                return@AppAlertDialog
            }
            val finalSize = sizeInput.toIntOrNull()?.coerceAtLeast(1) ?: 1
            onConfirm(finalScope, finalSize, episodeRuleInput)
        },
        dismissText = stringResource(R.string.legado_md3_cancel),
        onDismiss = onDismiss,
    )
}

private fun startExportBookService(
    context: Context,
    path: String,
    book: Book,
    exportTypeIndex: Int,
) {
    val exportType = if (exportTypeIndex == 1) "epub" else "txt"
    context.startService<ExportBookService> {
        action = IntentAction.start
        putExtra("bookUrl", book.bookUrl)
        putExtra("exportType", exportType)
        putExtra("exportPath", path)
    }
}

private fun stopExportBookService(context: Context) {
    context.startService<ExportBookService> {
        action = IntentAction.stop
    }
    context.toastOnUi("已停止导出任务")
}
