package com.kiyori.feature.settings.screens

import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.preferences.FileManagerPreferences
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.ui.components.settings.workspace.AssistantHeading
import com.kiyori.ui.components.settings.workspace.AssistantInlineBanner
import com.kiyori.ui.components.settings.workspace.AssistantSections
import com.kiyori.ui.components.settings.workspace.AssistantStatusPill
import com.kiyori.platform.storage.ArtifactPathRules
import com.kiyori.platform.storage.KiyoriArtifactStoragePolicy
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriFolderIcon
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.ui.components.settings.KiyoriSettingsSection
import com.kiyori.ui.components.settings.KiyoriSettingsWorkspacePage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("DEPRECATION")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtifactStorageSettingsScreen(onBackPressed: () -> Unit) {
    val context = LocalContext.current
    val observableResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val snackbar = remember { SnackbarHostState() }
    val isCurrentScreen = LocalIsCurrentScreen.current
    val defaults = remember { KiyoriArtifactStoragePolicy.normalizeRoots(null, null) }
    // 分别读取以保留可修复的非法旧值；不存在的键仍显示真正默认值。
    val initial = remember(context) {
        val raw = KiyoriArtifactStoragePolicy.savedInputs(context)
        KiyoriArtifactStoragePolicy.Roots(
            runCatching { KiyoriArtifactStoragePolicy.root(context, "android") }.getOrElse { raw.android },
            runCatching { KiyoriArtifactStoragePolicy.root(context, "linux") }.getOrElse { raw.linux },
        )
    }
    var savedAndroid by rememberSaveable { mutableStateOf(initial.android) }
    var savedLinux by rememberSaveable { mutableStateOf(initial.linux) }
    var androidRoot by rememberSaveable { mutableStateOf(initial.android) }
    var linuxRoot by rememberSaveable { mutableStateOf(initial.linux) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var showLeaveDialog by rememberSaveable { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val settingsColors = LocalKiyoriSettingsColors.current
    val externalRoot = remember { Environment.getExternalStorageDirectory().absolutePath }
    val androidValidation = remember(androidRoot) { runCatching { ArtifactPathRules.androidRoot(androidRoot, externalRoot) } }
    val linuxValidation = remember(linuxRoot) { runCatching { ArtifactPathRules.linuxRoot(linuxRoot) } }
    var platform by rememberSaveable { mutableIntStateOf(0) }
    val dirty = androidRoot != savedAndroid || linuxRoot != savedLinux
    val valid = androidValidation.isSuccess && linuxValidation.isSuccess

    fun back() {
        if (busy) return
        if (dirty) showLeaveDialog = true else onBackPressed()
    }
    BackHandler(enabled = isCurrentScreen, onBack = ::back)
    fun save(leave: Boolean = false) {
        if (busy || !valid) return
        focus.clearFocus()
        busy = true
        error = null
        scope.launch {
            try {
                val saved = KiyoriArtifactStoragePolicy.Roots(androidValidation.getOrThrow(), linuxValidation.getOrThrow())
                val previousRoots = runCatching { KiyoriArtifactStoragePolicy.roots(context) }.getOrNull()
                // commit 已开始后应完成持久化，不能因导航中途留下半次操作；同时与文件管理器默认工作目录双向同步，确保单一事实源。
                withContext(NonCancellable + Dispatchers.IO) {
                    KiyoriArtifactStoragePolicy.setRoots(context, saved.android, saved.linux)
                    try {
                        val fmAndroid = if (saved.android == defaults.android) "" else saved.android
                        FileManagerPreferences.getInstance(context).update { current ->
                            current.copy(
                                defaultWorkspacePath = fmAndroid,
                                linuxWorkspacePath = saved.linux,
                            )
                        }
                    } catch (failure: Exception) {
                        if (previousRoots != null) {
                            runCatching { KiyoriArtifactStoragePolicy.setRoots(context, previousRoots.android, previousRoots.linux) }
                                .onFailure(failure::addSuppressed)
                        }
                        throw failure
                    }
                }
                savedAndroid = saved.android
                savedLinux = saved.linux
                androidRoot = saved.android
                linuxRoot = saved.linux
                busy = false
                showLeaveDialog = false
                if (leave) onBackPressed() else scope.launch { snackbar.showSnackbar(observableResources.getString(R.string.artifact_storage_saved)) }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (failure: Exception) {
                AppLogger.e("ArtifactStorageSettings", "Unable to save artifact directories", failure)
                error = observableResources.getString(R.string.artifact_storage_invalid)
            } finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                androidRoot = ArtifactPathRules.primaryTreeRoot(uri.authority, DocumentsContract.getTreeDocumentId(uri), externalRoot)
                probeResult = null
                error = null
            } catch (failure: Exception) { error = observableResources.getString(R.string.artifact_storage_picker_error) }
        }
    }
    KiyoriSettingsWorkspacePage(
        title = stringResource(R.string.kiyori_ai_settings_artifact_storage), onBack = ::back, snackbarHostState = snackbar,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 840.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
                AssistantSections(
                    titles = listOf(
                        "Android" + if (androidRoot != savedAndroid) " •" else "",
                        "Ubuntu" + if (linuxRoot != savedLinux) " •" else "",
                    ),
                    selected = platform,
                    enabled = !busy,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) { platform = it }
                if (platform == 0) {
                    KiyoriSettingsSection(
                        title = stringResource(R.string.artifact_storage_android_label),
                        footer = stringResource(R.string.artifact_storage_android_help),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ArtifactPathField(androidRoot, { androidRoot = it; error = null; probeResult = null }, !busy, androidValidation.isFailure, R.string.artifact_storage_android_invalid)
                            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(enabled = !busy, onClick = {
                                    focus.clearFocus()
                                    try { picker.launch(null) } catch (failure: Exception) { error = observableResources.getString(R.string.artifact_storage_picker_error) }
                                }) {
                                    KiyoriFolderIcon(Icons.Outlined.FolderOpen, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.artifact_storage_choose))
                                }
                                TextButton(enabled = !busy && androidValidation.isSuccess, onClick = {
                                    busy = true
                                    error = null
                                    val path = androidValidation.getOrThrow()
                                    scope.launch {
                                        try {
                                            withContext(Dispatchers.IO) { KiyoriArtifactStoragePolicy.checkAndroidWrite(path) }
                                            probeResult = true to observableResources.getString(R.string.artifact_storage_writable)
                                        } catch (cancelled: CancellationException) { throw cancelled
                                        } catch (failure: Exception) {
                                            AppLogger.e("ArtifactStorageSettings", "Directory write check failed", failure)
                                            probeResult = false to observableResources.getString(R.string.artifact_storage_not_writable)
                                        } finally { busy = false }
                                    }
                                }) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.artifact_storage_check))
                                }
                            }
                            val currentProbe = probeResult
                            if (currentProbe != null) {
                                AssistantInlineBanner(
                                    message = currentProbe.second,
                                    isError = !currentProbe.first,
                                )
                            } else {
                                Text(
                                    stringResource(R.string.artifact_storage_check_help),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = settingsColors.secondaryText,
                                )
                            }
                            androidValidation.getOrNull()?.let { ArtifactPathPreview("$it/office/…/report.pdf\n$it/bilibili/…\n$it/browser/…") }
                            if (androidRoot != defaults.android) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        error = null
                                        androidRoot = defaults.android
                                        probeResult = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                ) {
                                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.assistant_ws_reset_path))
                                }
                            }
                        }
                    }
                } else {
                    KiyoriSettingsSection(
                        title = stringResource(R.string.artifact_storage_linux_label),
                        footer = stringResource(R.string.artifact_storage_linux_help),
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ArtifactPathField(linuxRoot, { linuxRoot = it; error = null }, !busy, linuxValidation.isFailure, R.string.artifact_storage_linux_invalid)
                            linuxValidation.getOrNull()?.let { ArtifactPathPreview("$it/code-runner/…\n$it/office/…/report.pdf") }
                            if (linuxRoot != defaults.linux) {
                                TextButton(
                                    enabled = !busy,
                                    onClick = {
                                        error = null
                                        linuxRoot = defaults.linux
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                                ) {
                                    Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.assistant_ws_reset_path))
                                }
                            }
                        }
                    }
                }
                AssistantInlineBanner(
                    message = stringResource(R.string.artifact_storage_boundary),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                error?.let {
                    AssistantInlineBanner(
                        message = it,
                        isError = true,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            Surface(color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = settingsColors.divider, thickness = 0.6.dp)
                    Column(
                        modifier = Modifier
                            .widthIn(max = 840.dp)
                            .align(Alignment.CenterHorizontally)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!valid) {
                            val invalid = if (androidValidation.isFailure) 0 else 1
                            AssistantInlineBanner(
                                message = stringResource(R.string.assistant_ws_invalid_folder, if (invalid == 0) "Android" else "Ubuntu"),
                                isError = true,
                                actionLabel = if (invalid == 0) "Android" else "Ubuntu",
                                onAction = { platform = invalid },
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                AssistantStatusPill(
                                    text = stringResource(if (dirty) R.string.artifact_storage_unsaved else R.string.artifact_storage_current),
                                    tone = if (dirty) KiyoriSemanticTone.ORANGE else KiyoriSemanticTone.GREEN,
                                    showDot = true,
                                )
                                if (dirty) {
                                    Text(
                                        text = stringResource(R.string.assistant_ws_paths),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = settingsColors.secondaryText,
                                    )
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(
                                enabled = !busy && (androidRoot != defaults.android || linuxRoot != defaults.linux),
                                shape = KiyoriUiShapes.control,
                                onClick = {
                                    androidRoot = defaults.android; linuxRoot = defaults.linux; error = null; probeResult = null
                                },
                            ) { Text(stringResource(R.string.artifact_storage_reset)) }
                            Button(
                                onClick = { save() },
                                enabled = !busy && dirty && valid,
                                shape = KiyoriUiShapes.control,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else Text(stringResource(R.string.artifact_storage_save))
                            }
                        }
                    }
                }
            }
        }
    }
    if (showLeaveDialog && isCurrentScreen) {
        KiyoriAlertDialog(
            onDismissRequest = { if (!busy) showLeaveDialog = false }, title = { Text(stringResource(R.string.save_changes_question)) },
            text = { Text(stringResource(R.string.artifact_storage_leave_help)) },
            confirmButton = { TextButton(enabled = !busy && valid, onClick = { save(leave = true) }) { Text(stringResource(R.string.artifact_storage_save)) } },
            dismissButton = {
                Row {
                    TextButton(enabled = !busy, onClick = { showLeaveDialog = false; onBackPressed() }) { Text(stringResource(R.string.artifact_storage_discard)) }
                    TextButton(enabled = !busy, onClick = { showLeaveDialog = false }) { Text(stringResource(R.string.cancel)) }
                }
            },
        )
    }
}

@Suppress("DEPRECATION")
@Composable
private fun ArtifactPathField(value: String, onChange: (String) -> Unit, enabled: Boolean, invalid: Boolean, errorRes: Int) {
    val clipboard = LocalClipboardManager.current
    KiyoriOutlinedTextField(
        value = value, onValueChange = onChange, modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, isError = invalid,
        label = { Text(stringResource(R.string.artifact_storage_path)) },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
        supportingText = if (invalid) ({ Text(stringResource(errorRes)) }) else null,
        trailingIcon = {
            IconButton(enabled = enabled && value.isNotBlank(), onClick = { clipboard.setText(AnnotatedString(value)) }) {
                Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_path))
            }
        },
    )
}

@Composable
private fun ArtifactPathPreview(paths: String) {
    val settingsColors = LocalKiyoriSettingsColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.artifact_storage_preview),
            style = MaterialTheme.typography.labelMedium,
            color = settingsColors.secondaryText,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = KiyoriUiShapes.control,
            color = kiyoriMistBackdropColors().sunkenFill,
            border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, kiyoriMistBackdropColors().cardHairline),
        ) {
            SelectionContainer {
                Text(
                    text = paths,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = settingsColors.secondaryText,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}
