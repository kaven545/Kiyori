package com.webtoapp.ui.screens

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.webtoapp.core.extension.ChromeExtensionParser
import com.webtoapp.core.extension.ExtensionFileManager
import com.webtoapp.core.i18n.Strings
import com.webtoapp.core.plugin.Plugin
import com.webtoapp.core.plugin.PluginEntryStyle
import com.webtoapp.core.plugin.PluginImporter
import com.webtoapp.core.plugin.PluginPanelStyle
import com.webtoapp.core.plugin.PluginStore
import com.webtoapp.core.plugin.localizedDescription
import com.webtoapp.core.plugin.localizedName
import com.webtoapp.core.plugin.releasePluginOrderHold
import com.webtoapp.core.plugin.syncPluginWorkingCopy
import com.webtoapp.embedded.WebToAppDesign
import com.webtoapp.ui.design.WtaAlertDialog
import com.webtoapp.ui.design.WtaButton
import com.webtoapp.ui.design.WtaButtonSize
import com.webtoapp.ui.design.WtaButtonVariant
import com.webtoapp.ui.design.WtaCard
import com.webtoapp.ui.design.WtaIconPlate
import com.webtoapp.ui.design.WtaLoadingIndicator
import com.webtoapp.ui.design.WtaRadius
import com.webtoapp.ui.design.WtaScreen
import com.webtoapp.ui.plugin.kindLabel
import com.webtoapp.ui.plugin.pluginIcon
import java.io.File
import kotlinx.coroutines.launch

/**
 * 重构后的 Kiyori 风格「网页扩展与用户脚本」管理页：
 * - 彻底消除顶栏与搜索输入框之间的重复内边距空白；
 * - 复用 `KiyoriSearchField`、`KiyoriTopBarIconButton`、`KiyoriModalBottomDrawer` 与 `KiyoriAlertDialog`；
 * - 搜索激活时系统返回先清空搜索，再逐级返回上一页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginManagerScreen(
    onNavigateBack: () -> Unit,
    onNavigateToEditor: (String?) -> Unit,
    onNavigateToMarket: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PluginStore.getInstance(context) }
    val importer = remember { PluginImporter(context) }
    val extensionFileManager = remember { ExtensionFileManager(context) }

    val installed by store.plugins.collectAsStateWithLifecycle()
    val builtIns by store.builtInPlugins.collectAsStateWithLifecycle()
    val hiddenBuiltIns by store.hiddenBuiltIns.collectAsStateWithLifecycle()
    val isLoading by store.isLoading.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var actionTarget by remember { mutableStateOf<Plugin?>(null) }
    var styleTarget by remember { mutableStateOf<Plugin?>(null) }
    var pendingDelete by remember { mutableStateOf<Plugin?>(null) }
    var isImporting by remember { mutableStateOf(false) }
    var chromePreview by remember { mutableStateOf<ChromeExtensionParser.ParseResult?>(null) }

    BackHandler(enabled = searchQuery.isNotBlank()) {
        searchQuery = ""
    }

    fun matches(p: Plugin): Boolean {
        if (searchQuery.isBlank()) return true
        val q = searchQuery.trim()
        return p.name.contains(q, ignoreCase = true) ||
            p.description.contains(q, ignoreCase = true) ||
            p.localizedName().contains(q, ignoreCase = true) ||
            p.localizedDescription().contains(q, ignoreCase = true)
    }

    suspend fun importFrom(uri: Uri) {
        val name = importer.fileNameFor(uri)?.lowercase().orEmpty()
        when {
            name.endsWith(".user.js") || name.endsWith(".js") -> {
                when (val r = importer.importUserScript(uri)) {
                    is PluginImporter.ImportResult.Success ->
                        Toast.makeText(context, Strings.pluginImportSuccess(r.plugin.name), Toast.LENGTH_SHORT).show()
                    is PluginImporter.ImportResult.Error ->
                        Toast.makeText(context, Strings.moduleImportFailed(r.message), Toast.LENGTH_SHORT).show()
                }
            }
            name.endsWith(".crx") -> {
                when (val r = extensionFileManager.importChromeExtension(uri)) {
                    is ExtensionFileManager.ImportResult.ChromeExtension -> chromePreview = r.parseResult
                    is ExtensionFileManager.ImportResult.Error ->
                        Toast.makeText(context, Strings.moduleImportFailed(r.message), Toast.LENGTH_SHORT).show()
                    else -> Unit
                }
            }
            else -> {
                when (val r = importer.importHcj(uri)) {
                    is PluginImporter.ImportResult.Success ->
                        Toast.makeText(context, Strings.pluginImportSuccess(r.plugin.name), Toast.LENGTH_SHORT).show()
                    is PluginImporter.ImportResult.Error -> {
                        when (val cr = extensionFileManager.importChromeExtension(uri)) {
                            is ExtensionFileManager.ImportResult.ChromeExtension -> chromePreview = cr.parseResult
                            is ExtensionFileManager.ImportResult.Error ->
                                Toast.makeText(context, Strings.moduleImportFailed(r.message), Toast.LENGTH_SHORT).show()
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            isImporting = true
            try {
                importFrom(uri)
            } finally {
                isImporting = false
            }
        }
    }

    WtaScreen(
        title = "网页扩展与用户脚本",
        subtitle = if (installed.size + builtIns.size > 0) "${installed.size + builtIns.size} 个可用" else null,
        onBack = {
            if (searchQuery.isNotBlank()) searchQuery = "" else onNavigateBack()
        },
        actions = {
            WebToAppDesign.TopBarIconButton(onClick = { picker.launch("*/*") }) {
                Icon(Icons.Outlined.FileOpen, contentDescription = Strings.pluginImport)
            }
            WebToAppDesign.TopBarIconButton(onClick = { onNavigateToEditor(null) }) {
                Icon(Icons.Outlined.Add, contentDescription = Strings.pluginNew)
            }
            WebToAppDesign.TopBarIconButton(onClick = onNavigateToMarket) {
                Icon(Icons.Outlined.Storefront, contentDescription = Strings.communityExtStoreTitle)
            }
            if (hiddenBuiltIns.isNotEmpty()) {
                WebToAppDesign.TopBarIconButton(onClick = { scope.launch { store.restoreBuiltIns() } }) {
                    Icon(Icons.Outlined.Restore, contentDescription = Strings.pluginRestoreBuiltIns)
                }
            }
        },
    ) { _ ->
        Column(modifier = Modifier.fillMaxSize()) {
            // 紧贴顶栏下方，无多余空白间距。
            if (WebToAppDesign.isInstalled) {
                WebToAppDesign.SearchField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = Strings.searchPlugins,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(Strings.searchPlugins) },
                    singleLine = true,
                    shape = RoundedCornerShape(WtaRadius.Control),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            val shownInstalled = installed.filter(::matches)
            val shownBuiltIns = builtIns.filter(::matches)

            var installedWorking by remember { mutableStateOf(shownInstalled) }
            var builtinWorking by remember { mutableStateOf(shownBuiltIns) }
            var installedOrderHold by remember { mutableStateOf<List<String>?>(null) }
            var builtinOrderHold by remember { mutableStateOf<List<String>?>(null) }
            val dragState = remember { PluginDragState() }
            val installedDragging = dragState.itemKey?.startsWith("i:") == true
            val builtinDragging = dragState.itemKey?.startsWith("b:") == true
            installedOrderHold = releasePluginOrderHold(
                installedOrderHold,
                shownInstalled.map { it.id },
                installedDragging,
            )
            builtinOrderHold = releasePluginOrderHold(
                builtinOrderHold,
                shownBuiltIns.map { it.id },
                builtinDragging,
            )
            val syncedInstalled = syncPluginWorkingCopy(
                installedWorking,
                shownInstalled,
                holdWorkingOrder = installedDragging || installedOrderHold != null,
            )
            val syncedBuiltIns = syncPluginWorkingCopy(
                builtinWorking,
                shownBuiltIns,
                holdWorkingOrder = builtinDragging || builtinOrderHold != null,
            )
            if (installedWorking != syncedInstalled) installedWorking = syncedInstalled
            if (builtinWorking != syncedBuiltIns) builtinWorking = syncedBuiltIns
            val spacingPx = with(LocalDensity.current) { 10.dp.toPx() }
            val haptic = LocalHapticFeedback.current
            val latestInstalled = rememberUpdatedState(installedWorking)
            val latestBuiltIns = rememberUpdatedState(builtinWorking)

            fun persistOrder(builtIn: Boolean) {
                val ids = (if (builtIn) latestBuiltIns else latestInstalled).value.map { it.id }
                if (builtIn) builtinOrderHold = ids else installedOrderHold = ids
                scope.launch {
                    try {
                        store.reorder(ids, builtIn)
                    } catch (_: Exception) {
                        if (builtIn) builtinOrderHold = null else installedOrderHold = null
                    }
                }
            }

            if (!isLoading && shownInstalled.isEmpty() && shownBuiltIns.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Surface(
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(WtaRadius.Card),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Extension, contentDescription = null, modifier = Modifier.size(28.dp))
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (searchQuery.isNotBlank()) "未找到匹配的扩展或脚本" else Strings.pluginsEmpty,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (searchQuery.isNotBlank()) "试试更换关键词，或清空搜索查看全部。" else Strings.pluginsEmptyHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onNavigateToEditor(null) },
                            shape = RoundedCornerShape(WtaRadius.Control),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("新建脚本")
                        }
                        FilledTonalButton(
                            onClick = { picker.launch("*/*") },
                            shape = RoundedCornerShape(WtaRadius.Control),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Icon(Icons.Outlined.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("导入文件")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (installedWorking.isNotEmpty()) {
                        item(key = "hdr_installed") {
                            PluginSectionHeader("${Strings.pluginSectionInstalled} (${installedWorking.size})")
                        }
                        items(installedWorking, key = { "i:" + it.id }) { plugin ->
                            val itemKey = "i:" + plugin.id
                            PluginRow(
                                plugin = plugin,
                                modifier = Modifier
                                    .animateItem()
                                    .pluginReorderable(
                                        itemKey = itemKey,
                                        itemId = plugin.id,
                                        dragState = dragState,
                                        spacingPx = spacingPx,
                                        haptic = haptic,
                                        currentList = { latestInstalled.value },
                                        onReorder = { installedWorking = it },
                                        onPersist = { persistOrder(builtIn = false) },
                                        onCancel = { installedOrderHold = null },
                                    ),
                                onClick = {
                                    if (plugin.isScriptPlugin) onNavigateToEditor(plugin.id) else actionTarget = plugin
                                },
                                onMore = { actionTarget = plugin },
                            )
                        }
                    }
                    if (builtinWorking.isNotEmpty()) {
                        item(key = "hdr_builtin") {
                            PluginSectionHeader("${Strings.pluginSectionBuiltIn} (${builtinWorking.size})")
                        }
                        items(builtinWorking, key = { "b:" + it.id }) { plugin ->
                            val itemKey = "b:" + plugin.id
                            PluginRow(
                                plugin = plugin,
                                modifier = Modifier
                                    .animateItem()
                                    .pluginReorderable(
                                        itemKey = itemKey,
                                        itemId = plugin.id,
                                        dragState = dragState,
                                        spacingPx = spacingPx,
                                        haptic = haptic,
                                        currentList = { latestBuiltIns.value },
                                        onReorder = { builtinWorking = it },
                                        onPersist = { persistOrder(builtIn = true) },
                                        onCancel = { builtinOrderHold = null },
                                    ),
                                onClick = { onNavigateToEditor(plugin.id) },
                                onMore = { actionTarget = plugin },
                            )
                        }
                    }
                }
            }
        }
    }

    actionTarget?.let { target ->
        WebToAppDesign.ModalBottomDrawer(
            onDismissRequest = { actionTarget = null },
        ) { dismiss ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 4.dp),
                ) {
                    WtaIconPlate(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            pluginIcon(target.icon),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = target.localizedName(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = kindLabel(target.kind),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                if (target.builtIn || target.isScriptPlugin) {
                    PluginDrawerActionRow(
                        icon = Icons.Outlined.Edit,
                        title = Strings.edit,
                        onClick = {
                            dismiss()
                            onNavigateToEditor(target.id)
                        },
                    )
                }
                PluginDrawerActionRow(
                    icon = Icons.Outlined.Tune,
                    title = Strings.pluginHostStyle,
                    onClick = {
                        dismiss()
                        styleTarget = target
                    },
                )
                if (target.builtIn || target.isScriptPlugin) {
                    PluginDrawerActionRow(
                        icon = Icons.Outlined.Share,
                        title = Strings.pluginExportHcj,
                        onClick = {
                            dismiss()
                            scope.launch {
                                importer.exportHcj(target)?.let { shareHcj(context, it) }
                            }
                        },
                    )
                }
                PluginDrawerActionRow(
                    icon = if (target.builtIn) Icons.Outlined.VisibilityOff else Icons.Outlined.DeleteOutline,
                    title = if (target.builtIn) Strings.pluginHideBuiltIn else Strings.delete,
                    destructive = !target.builtIn,
                    onClick = {
                        dismiss()
                        pendingDelete = target
                    },
                )
            }
        }
    }

    if (isImporting) {
        WtaAlertDialog(
            onDismissRequest = {},
            title = Strings.loading,
            content = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WtaLoadingIndicator(size = 24.dp)
                    Text(Strings.importing)
                }
            },
            confirmButton = {},
        )
    }

    styleTarget?.let { target ->
        var entry by remember(target.id) { mutableStateOf(target.entryStyle) }
        var panel by remember(target.id) { mutableStateOf(target.panelStyle) }
        WtaAlertDialog(
            onDismissRequest = { styleTarget = null },
            title = Strings.pluginHostStyle,
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(Strings.pluginEntryStyle, style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PluginEntryStyle.TOOLBAR to Strings.entryStyleToolbar,
                            PluginEntryStyle.MENU to Strings.entryStyleMenu,
                            PluginEntryStyle.FLOATING_HANDLE to Strings.entryStyleFloating,
                        ).forEach { (style, label) ->
                            WtaButton(
                                onClick = {
                                    entry = style
                                    scope.launch { store.setPluginStyle(target.id, entry, panel) }
                                },
                                text = label,
                                variant = if (entry == style) WtaButtonVariant.Primary else WtaButtonVariant.Tonal,
                                size = WtaButtonSize.Small,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text(Strings.pluginPanelStyleLabel, style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            PluginPanelStyle.BOTTOM_SHEET to Strings.panelStyleSheet,
                            PluginPanelStyle.FLOATING_WINDOW to Strings.panelStyleWindow,
                            PluginPanelStyle.FULLSCREEN to Strings.panelStyleFullscreen,
                        ).forEach { (style, label) ->
                            WtaButton(
                                onClick = {
                                    panel = style
                                    scope.launch { store.setPluginStyle(target.id, entry, panel) }
                                },
                                text = label,
                                variant = if (panel == style) WtaButtonVariant.Primary else WtaButtonVariant.Tonal,
                                size = WtaButtonSize.Small,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { styleTarget = null }) { Text(Strings.confirm) }
            },
        )
    }

    pendingDelete?.let { plugin ->
        val hide = plugin.builtIn
        WtaAlertDialog(
            onDismissRequest = { pendingDelete = null },
            icon = if (hide) Icons.Outlined.VisibilityOff else Icons.Outlined.DeleteOutline,
            iconTint = if (hide) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
            title = if (hide) Strings.pluginHideBuiltInConfirmTitle else Strings.pluginDeleteConfirmTitle,
            text = plugin.localizedName(),
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            if (hide) store.hideBuiltIn(plugin.id) else store.removePlugin(plugin.id)
                        }
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = if (hide) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Text(if (hide) Strings.pluginHideBuiltIn else Strings.delete)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(Strings.btnCancel) }
            },
        )
    }

    chromePreview?.let { parseResult ->
        WtaAlertDialog(
            onDismissRequest = { chromePreview = null },
            title = Strings.installChromeExtension,
            content = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(parseResult.extensionName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("v${parseResult.extensionVersion}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (parseResult.extensionDescription.isNotBlank()) {
                        Text(parseResult.extensionDescription, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${Strings.contentScripts}: ${parseResult.modules.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    if (parseResult.unsupportedPermissions.isNotEmpty()) {
                        Text(
                            "${Strings.unsupportedApis}: ${parseResult.unsupportedPermissions.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            when (val r = importer.installChromeRecords(parseResult.modules)) {
                                is PluginImporter.ImportResult.Success ->
                                    Toast.makeText(context, Strings.pluginImportSuccess(parseResult.extensionName), Toast.LENGTH_SHORT).show()
                                is PluginImporter.ImportResult.Error ->
                                    Toast.makeText(context, Strings.moduleImportFailed(r.message), Toast.LENGTH_SHORT).show()
                            }
                            chromePreview = null
                        }
                    },
                    shape = RoundedCornerShape(WtaRadius.Control),
                ) { Text(Strings.install) }
            },
            dismissButton = {
                TextButton(onClick = { chromePreview = null }) { Text(Strings.btnCancel) }
            },
        )
    }
}

@Composable
private fun PluginSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp, start = 4.dp),
    )
}

@Composable
private fun PluginDrawerActionRow(
    icon: ImageVector,
    title: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(WtaRadius.Control),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = contentColor,
            )
        }
    }
}

private class PluginDragState {
    var itemKey by mutableStateOf<String?>(null)
    var offsetPx by mutableFloatStateOf(0f)
    var rowHeightPx by mutableIntStateOf(0)
}

private fun Modifier.pluginReorderable(
    itemKey: String,
    itemId: String,
    dragState: PluginDragState,
    spacingPx: Float,
    haptic: HapticFeedback,
    currentList: () -> List<Plugin>,
    onReorder: (List<Plugin>) -> Unit,
    onPersist: () -> Unit,
    onCancel: () -> Unit,
): Modifier = this
    .zIndex(if (dragState.itemKey == itemKey) 1f else 0f)
    .graphicsLayer {
        val dragging = dragState.itemKey == itemKey
        translationY = if (dragging) dragState.offsetPx else 0f
        shadowElevation = if (dragging) 8.dp.toPx() else 0f
    }
    .onSizeChanged { dragState.rowHeightPx = it.height }
    .pointerInput(itemKey) {
        detectDragGesturesAfterLongPress(
            onDragStart = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                dragState.itemKey = itemKey
                dragState.offsetPx = 0f
            },
            onDragEnd = {
                onPersist()
                dragState.itemKey = null
                dragState.offsetPx = 0f
            },
            onDragCancel = {
                onCancel()
                dragState.itemKey = null
                dragState.offsetPx = 0f
            },
        ) { change, amount ->
            change.consume()
            val rowH = dragState.rowHeightPx
            if (rowH <= 0) return@detectDragGesturesAfterLongPress
            val rowAndGap = rowH + spacingPx
            dragState.offsetPx += amount.y
            val moved = (dragState.offsetPx / rowAndGap).toInt()
            if (moved != 0) {
                val list = currentList()
                val cur = list.indexOfFirst { it.id == itemId }
                val target = (cur + moved).coerceIn(0, list.lastIndex)
                if (cur >= 0 && target != cur) {
                    val m = list.toMutableList()
                    m.add(target, m.removeAt(cur))
                    onReorder(m)
                    dragState.offsetPx -= moved * rowAndGap
                }
            }
            val idx = currentList().indexOfFirst { it.id == itemId }
            val clamp = rowAndGap * 0.5f
            if (idx == 0 && dragState.offsetPx < -clamp) dragState.offsetPx = -clamp
            if (idx == currentList().lastIndex && dragState.offsetPx > clamp) dragState.offsetPx = clamp
        }
    }

@Composable
private fun PluginRow(
    plugin: Plugin,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    WtaCard(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WtaIconPlate(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                modifier = Modifier.size(42.dp),
            ) {
                Icon(
                    pluginIcon(plugin.icon),
                    contentDescription = null,
                    modifier = Modifier.size(21.dp),
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = plugin.localizedName(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = RoundedCornerShape(WtaRadius.Badge),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    ) {
                        Text(
                            text = kindLabel(plugin.kind),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                if (plugin.localizedDescription().isNotBlank()) {
                    Text(
                        text = plugin.localizedDescription(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onMore,
                modifier = Modifier.size(44.dp),
            ) {
                Icon(
                    Icons.Outlined.MoreVert,
                    contentDescription = Strings.more,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun shareHcj(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.webtoapp.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, file.name).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    } catch (e: Exception) {
        Toast.makeText(context, e.message ?: "share failed", Toast.LENGTH_SHORT).show()
    }
}
