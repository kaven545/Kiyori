package com.kiyori.feature.documents

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import com.kiyori.app.ai.navigation.LocalAppNavigationModel
import com.kiyori.app.ai.navigation.NavigationEntrySpec
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.LocalKiyoriResolvedAppearance
import com.kiyori.design.theme.kiyoriMistBackdrop
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.feature.files.viewmodel.FileManagerViewModel
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriDialogOwnsScrim
import kotlinx.coroutines.delay

/** Shell 只挂载一个窗口；页面/面板是呈现状态，正文与事务仍由 Workspace 独占。 */
@Composable
internal fun DocumentWorkbenchHost(onOpenOffice: (NavigationEntrySpec) -> Unit, onFilesChanged: () -> Unit,
    onOpenWebLink: (String) -> Unit, fileManager: FileManagerViewModel?,
    onFileLocation: (String, String?) -> Unit, onOpenAiDialogue: () -> Unit, onOpenBrowser: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember { DocumentWorkspace.getInstance(context) }
    val latestFilesChanged by rememberUpdatedState(onFilesChanged)
    LaunchedEffect(workspace.writeGeneration) { if (workspace.writeGeneration > 0) latestFilesChanged() }
    val navigation = LocalAppNavigationModel.current
    // 办公操作归文档入口；隐藏的插件路由仍使用同一 Shell 导航与来源返回。
    val officeEntry = navigation?.pluginActionEntry("office_console",
        setOf("office_suite", "com.kiyori.office_suite"), "document.office_actions",
        "文档操作", Icons.Outlined.Description)
    val openOffice: (() -> Unit)? = officeEntry?.let { entry ->
        {
            val current = workspace.document
            if (current == null) {
                workspace.hide()
                onOpenOffice(entry)
            } else {
                workspace.prepareOfficeHandoff { handoff ->
                    if (handoff != null) {
                        workspace.hide()
                        onOpenOffice(entry.copy(routeArgs = entry.routeArgs + handoff.routeArgs()))
                    }
                }
            }
        }
    }
    // 语音设置与办公控制台一样是「离开工作台去某个已注册入口」，共用同一条导航回调与返回记录；
    // 入口未注册时保持 null，由查看页说明原因，不静默吞掉朗读的配置请求。
    val voiceEntry = navigation?.navigationEntries?.firstOrNull { it.entryId == "toolbox.text_to_speech" }
    val openVoiceSettings: (() -> Unit)? = voiceEntry?.let { entry -> { workspace.hide(); onOpenOffice(entry) } }
    if (!workspace.visible) return
    DocumentOfficePreviewEffect(workspace)
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false,
        dismissOnBackPress = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        KiyoriDialogOwnsScrim()
        KiyoriSettingsTheme {
            val window = (LocalView.current.parent as? DialogWindowProvider)?.window
            val appearance = remember(window) { DocumentWindowAppearance(window) }
            CompositionLocalProvider(LocalDocumentWindowAppearance provides appearance) {
            DocumentWindowStyle(appearance.paper.value)
            // 外层负责系统栏安全区的底色，必须与工作台内容的 surface 一致。
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                DocumentWorkbench(workspace, openOffice, openVoiceSettings, onOpenWebLink, fileManager, onFileLocation, onOpenAiDialogue, onOpenBrowser)
            }
            }
        }
    }
}

/** 真实布局就绪后才采集，初次 refresh 因原生失效返回 null 时等待同一引擎发布有效视图。 */
@Composable
private fun DocumentOfficePreviewEffect(workspace: DocumentWorkspace) {
    val engine = workspace.officeEngine ?: return
    val state by engine.state.collectAsState()
    val current = workspace.document
    LaunchedEffect(engine, current?.id, state.view?.generation, state.view?.renderRevision, state.view?.geometry?.currentPart) {
        if (current != null && current.kind.office && state.source?.identity == current.id &&
            state.status == DocumentOfficeEngineStatus.READY && state.contentRevision == 0L && state.view != null) {
            workspace.previews.captureOffice(current, engine)
        }
    }
}

@Composable
private fun DocumentWindowStyle(paper: DocumentPaperColors?) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val surface = paper?.let { androidx.compose.ui.graphics.Color(it.background) } ?: MaterialTheme.colorScheme.surface
    val light = paper?.darkStatusIcons ?: (surface.luminance() > .5f)
    val background = surface.toArgb()
    SideEffect {
        window?.let {
            it.setDimAmount(0f)
            // SurfaceView 会在宿主窗口中打透明区域；模态窗口若沿用透明背景，
            // 编辑器换尺寸/销毁时会短暂露出下层工具箱。窗口自身也必须是不透明底色。
            it.setBackgroundDrawable(background.toDrawable())
            @Suppress("DEPRECATION")
            it.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            it.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(it, it.decorView).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                it.isStatusBarContrastEnforced = false
                it.isNavigationBarContrastEnforced = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DocumentWorkbench(workspace: DocumentWorkspace, onOpenOffice: (() -> Unit)?,
    onOpenVoiceSettings: (() -> Unit)?, onOpenWebLink: (String) -> Unit,
    fileManager: FileManagerViewModel?, onFileLocation: (String, String?) -> Unit,
    onOpenAiDialogue: () -> Unit, onOpenBrowser: () -> Unit) {
    val context = LocalContext.current
    val pageState = rememberSaveableStateHolder()
    var home by rememberSaveable { mutableStateOf(workspace.presentationRequest <= 0 || workspace.document == null) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf(false) }
    var windows by rememberSaveable { mutableStateOf(false) }
    var create by rememberSaveable { mutableStateOf(false) }
    var close by remember { mutableStateOf(false) }
    var closeDocument by remember { mutableStateOf(false) }
    var save by remember { mutableStateOf(false) }
    var exportIdentity by rememberSaveable { mutableStateOf<String?>(null) }
    var exportRevision by rememberSaveable { mutableLongStateOf(0) }
    var officeExportToken by rememberSaveable { mutableStateOf<String?>(null) }
    val current = workspace.document
    val officeProtection = officeProtectionState(workspace)
    val needsRecovery = current?.needsRecovery == true || officeProtection.requiresConfirmation
    val operating = workspace.operationInProgress
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* 临时授权仍有效；最近记录失效会在打开时明确反馈。 */ }
            workspace.open(uri.toString())
            if (workspace.document?.source == uri.toString() && workspace.document?.environment == null) home = false
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val identity = exportIdentity
        exportIdentity = null
        if (uri != null && identity != null) workspace.exportCopy(uri, DocumentExportTicket(identity, exportRevision))
    }
    val officeExport = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val token = officeExportToken
        officeExportToken = null
        if (token != null) {
            val uri = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && uri != null) workspace.exportOfficeCopy(uri, token)
            else workspace.cancelOfficeExport(token)
        }
    }
    val saveCurrent: () -> Unit = {
        if (current?.kind?.office == true) workspace.prepareOfficeExport { ticket ->
            officeExportToken = ticket.token
            try {
                officeExport.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(ticket.mimeType).putExtra(Intent.EXTRA_TITLE, ticket.suggestedName))
            } catch (failure: Exception) {
                officeExportToken = null
                workspace.cancelOfficeExport(ticket.token, launchFailed = true)
            }
        } else save = true
    }
    val back: () -> Unit = {
        when {
            workspace.canCancelRead -> workspace.cancelLoading()
            operating -> Unit
            settings -> settings = false
            search -> search = false
            windows -> windows = false
            // 返回开始页只切换呈现，文档仍归 Workspace 持有；不能等同于丢弃并关闭。
            !home && current != null -> home = true
            needsRecovery -> close = true
            else -> workspace.hide()
        }
    }
    BackHandler(onBack = back)
    LaunchedEffect(workspace.presentationRequest) {
        home = workspace.presentationRequest <= 0 || workspace.document == null
        search = false; windows = false
    }
    LaunchedEffect(workspace.settingsReady, workspace.recent) {
        if (workspace.settingsReady && workspace.officeEngine == null &&
            workspace.recent.any { DocumentKind.detect(it.name)?.office == true }) {
            workspace.prewarmOfficeRuntime()
        }
    }
    LaunchedEffect(workspace.message) { if (workspace.message != null) { delay(5000); workspace.dismissMessage() } }
    if (settings) {
        // 设置页面拥有自己的状态栏和背景；放入已消费安全区的列会重复计算顶部留白。
        DocumentSettingsScreen(workspace, onBack = { settings = false })
    } else {
        val mist = kiyoriMistBackdropColors()
        val resolvedAppearance = LocalKiyoriResolvedAppearance.current
        // 晨雾主题背景必须铺满整个窗口（含系统状态栏与导航栏背后），避免顶部露白；
        // 各子页面顶栏与底栏单次消费对应方向安全区。
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .kiyoriMistBackdrop(mist, appearance = resolvedAppearance)
                .imePadding(),
        ) {
            val continueDocument: () -> Unit = { home = false; search = false; windows = false }
            if (search) {
                pageState.SaveableStateProvider("document_search") {
                DocumentSearchScreen(workspace, fileManager, onBack = { if (workspace.canCancelRead) workspace.cancelLoading() else search = false }, onContinue = continueDocument,
                    onWindows = { search = false; windows = true }, onSettings = { settings = true },
                    onFileLocation = onFileLocation, onOpenWebLink = onOpenWebLink,
                    onOpenAiDialogue = onOpenAiDialogue, onOpenBrowser = onOpenBrowser, modifier = Modifier.weight(1f))
                }
            } else if (windows) {
                DocumentWindowsScreen(workspace, onBack = { if (workspace.canCancelRead) workspace.cancelLoading() else windows = false }, onContinue = continueDocument,
                    onCreate = { create = true }, modifier = Modifier.weight(1f))
            } else if (home || current == null) {
                pageState.SaveableStateProvider("document_home") {
                    DocumentHomeScreen(workspace, onOpen = { if (needsRecovery || workspace.recoveryAvailable && current == null) windows = true else picker.launch(arrayOf("*/*")) },
                        onCreate = { if (needsRecovery || workspace.recoveryAvailable && current == null) windows = true else create = true },
                        onContinue = continueDocument, onBack = back,
                        onSearch = { pageState.removeState("document_search"); search = true }, onWindows = { windows = true },
                        onFileLocation = onFileLocation, manager = fileManager, onSettings = { settings = true },
                        onOpenWebLink = onOpenWebLink, onOpenAiDialogue = onOpenAiDialogue,
                        onOpenBrowser = onOpenBrowser, modifier = Modifier.weight(1f))
                }
            } else {
                DocumentViewerScreen(workspace, onHome = { home = true }, onSave = saveCurrent,
                    onSettings = { settings = true }, onClose = { if (needsRecovery) closeDocument = true else workspace.clearDocument(false) },
                    onWindows = { windows = true }, onOpenOffice = onOpenOffice,
                    onOpenVoiceSettings = onOpenVoiceSettings, onOpenWebLink = onOpenWebLink,
                    fileManager = fileManager, onFileLocation = onFileLocation, modifier = Modifier.weight(1f))
            }
            if (workspace.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (workspace.canCancelRead) TextButton(onClick = workspace::cancelLoading, modifier = Modifier.fillMaxWidth()) { Text("取消读取") }
            }
        }
    }
    if (create) DocumentCreateDialog(onDismiss = { create = false }, onCreate = { name, text ->
        workspace.newDocument(name, text); create = false
    })
    if (save && current != null) DocumentSaveDialog(current, workspace.busy,
        onDismiss = { save = false }, onSave = { workspace.saveCopy(it); save = false }, onExport = {
            if (exportIdentity == null) {
                exportIdentity = current.id
                exportRevision = current.revision
                try {
                    export.launch(it)
                    save = false
                } catch (failure: Exception) {
                    exportIdentity = null
                    workspace.textExportUnavailable()
                }
            }
        })
    if (close || closeDocument) KiyoriAlertDialog(onDismissRequest = { close = false; closeDocument = false },
        icon = { Icon(Icons.Outlined.EditNote, null) }, title = { Text(if (closeDocument) "关闭当前文档？" else "保留修改后返回？") },
        text = { Text(if (current?.kind?.office == true) {
            "${officeProtection.label}。请先导出当前修订；私有副本不等于已保存到所选位置。操作结果待确认时请先检查目标文件。明确关闭会放弃当前会话，已保留的私有输出不会被删除。"
        } else if (closeDocument) "关闭会丢弃当前未保存的修改。你可以继续编辑并另存副本。" else "保留后可以从工作台继续编辑。原文件不受影响。") },
        confirmButton = { TextButton(onClick = {
            if (current?.kind?.office == true) { close = false; closeDocument = false; saveCurrent(); return@TextButton }
            if (closeDocument) { workspace.clearDocument(true); home = true } else workspace.hide()
            close = false; closeDocument = false
        }, enabled = !operating && !officeProtection.uncertain) { Text(if (current?.kind?.office == true) "导出副本" else if (closeDocument) "丢弃修改" else "保留并返回") } },
        dismissButton = { Row {
            if (close || current?.kind?.office == true) TextButton(onClick = {
                workspace.clearDocument(true, hideAfter = close); close = false; closeDocument = false
            }, enabled = !operating) { Text("放弃会话") }
            TextButton(onClick = { close = false; closeDocument = false }) { Text("取消") }
        } })
}
