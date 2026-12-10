package io.legado.app.ui.main.my

import android.Manifest
import android.annotation.SuppressLint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.theme.LocalBottomOverlayPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.button.series.SmallPlainButton
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import kotlinx.coroutines.flow.collectLatest
import org.koin.androidx.compose.koinViewModel


@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@SuppressLint("InlinedApi") // 仅 API 37+ 缺少权限时才发出该 effect，权限名常量会被内联
@Composable
fun MyRouteScreen(
    viewModel: MyViewModel = koinViewModel(),
    onOpenSettings: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigate: (PrefClickEvent) -> Unit
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.onIntent(MyIntent.StartWebService)
        } else {
            Toast.makeText(
                context,
                R.string.web_service_local_network_permission_denied,
                Toast.LENGTH_LONG
            ).show()
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collectLatest { effect ->
            when (effect) {
                MyEffect.RequestLocalNetworkPermission -> localNetworkPermissionLauncher.launch(
                    Manifest.permission.ACCESS_LOCAL_NETWORK
                )
            }
        }
    }
    MyScreen(
        state = uiState,
        onIntent = viewModel::onIntent,
        onOpenSettings = onOpenSettings,
        onNavigateToChat = onNavigateToChat,
        onNavigate = onNavigate,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MyScreen(
    state: MyUiState,
    onIntent: (MyIntent) -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateToChat: () -> Unit,
    onNavigate: (PrefClickEvent) -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        io.legado.app.embedded.LocalReaderSettingsIcons provides true,
    ) {
        io.legado.app.ui.widget.components.ReaderSettingsPage(
            title = stringResource(R.string.my),
            bottomPadding = LocalBottomOverlayPadding.current,
        ) {
            val myContext = LocalContext.current
            SplicedColumnGroup(title = "阅读资料与文件") {
                ClickableSettingItem(
                    title = stringResource(R.string.bookmark),
                    description = "查看与管理全书书签、划线与笔记",
                    imageVector = Icons.Outlined.Bookmarks,
                    onClick = { onNavigate(PrefClickEvent.OpenAllBookmark) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.read_record),
                    description = "阅读时长统计、趋势与历史足迹",
                    imageVector = Icons.Outlined.History,
                    onClick = { onNavigate(PrefClickEvent.OpenReadRecord) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.cache_management),
                    description = "查看章节离线下载进度与缓存空间",
                    imageVector = Icons.Outlined.DownloadForOffline,
                    onClick = { onNavigate(PrefClickEvent.OpenBookCacheManage) },
                )
                ClickableSettingItem(
                    title = "导出书籍",
                    description = "将已缓存章节导出为 TXT / EPUB，支持编码与替换规则",
                    imageVector = Icons.Outlined.UploadFile,
                    onClick = { onNavigate(PrefClickEvent.OpenBookExport) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.file_manage),
                    description = "通过 Kiyori 文件管理器浏览本地阅读目录",
                    imageVector = Icons.Outlined.FolderOpen,
                    onClick = { onNavigate(PrefClickEvent.OpenFileManager) },
                )
            }
            SplicedColumnGroup(title = "规则与内容源") {
                ClickableSettingItem(
                    title = stringResource(R.string.book_source_manage),
                    description = stringResource(R.string.book_source_manage_desc),
                    imageVector = Icons.Outlined.Source,
                    onClick = { onNavigate(PrefClickEvent.OpenBookSourceManage) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.replace_purify),
                    description = "正文广告净化、错字修正与自定义替换规则",
                    imageVector = Icons.Outlined.FindReplace,
                    onClick = { onNavigate(PrefClickEvent.OpenReplaceRules) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.txt_toc_rule),
                    description = "本地 TXT 电子书分章匹配正则规则",
                    imageVector = Icons.AutoMirrored.Outlined.Rule,
                    onClick = { onNavigate(PrefClickEvent.OpenTxtTocRule) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.dict_rule),
                    description = "划词查词、百科检索与在线词典规则",
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    onClick = { onNavigate(PrefClickEvent.OpenDictRule) },
                )
                ClickableSettingItem(
                    title = stringResource(R.string.highlight_tag_config),
                    description = "自定义正文高亮书摘与分类标签配色",
                    imageVector = Icons.Outlined.Sell,
                    onClick = { onNavigate(PrefClickEvent.OpenHighlightTagRule) },
                )
            }
            SplicedColumnGroup(title = "AI 与阅读设置") {
                ClickableSettingItem(
                    title = stringResource(R.string.setting),
                    description = "正文排版、漫画、朗读、外观、隐私与备份",
                    imageVector = Icons.Outlined.Settings,
                    onClick = onOpenSettings,
                )
                ClickableSettingItem(
                    title = stringResource(R.string.ai_chat),
                    description = "使用 Kiyori 原生 AI 助手进行伴读与问答",
                    imageVector = Icons.Outlined.AutoAwesome,
                    onClick = onNavigateToChat,
                )
                ClickableSettingItem(
                    title = "语音引擎与 TTS 中转",
                    description = "统一管理 Kiyori 朗读音色、系统引擎与 HTTP 中转",
                    imageVector = Icons.Outlined.RecordVoiceOver,
                    onClick = {
                        myContext.startActivity(
                            io.legado.app.embedded.ReaderHost.ttsSettingsIntent(
                                myContext,
                                openRelayWorkbench = true,
                            ),
                        )
                    },
                )
            }
            SplicedColumnGroup(title = "服务与返回") {
                WebServiceSettingBlock(
                    uiState = state,
                    onToggleWebService = { onIntent(MyIntent.ToggleWebService) },
                    onNavigate = onNavigate,
                )
                ClickableSettingItem(
                    title = "返回 Kiyori",
                    description = "关闭阅读工具并回到 Kiyori 主界面",
                    imageVector = Icons.AutoMirrored.Outlined.ExitToApp,
                    onClick = { onNavigate(PrefClickEvent.ExitApp) },
                )
            }
        }
    }
}

@Composable
fun WebServiceSettingBlock(
    uiState: MyUiState,
    onToggleWebService: () -> Unit,
    onNavigate: (PrefClickEvent) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SwitchSettingItem(
            title = stringResource(R.string.web_service),
            description = if (uiState.isWebServiceRun) {
                uiState.webServiceAddress
            } else {
                stringResource(R.string.web_service_desc)
            },
            imageVector = Icons.Outlined.Language,
            checked = uiState.isWebServiceRun,
            onCheckedChange = { onToggleWebService() }
        )

        AnimatedVisibility(
            visible = uiState.isWebServiceRun,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            androidx.compose.foundation.layout.FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SmallPlainButton(
                    onClick = {
                        onNavigate(PrefClickEvent.CopyUrl(uiState.webServiceAddress))
                    },
                    icon = Icons.Outlined.ContentCopy,
                    text = stringResource(R.string.copy_url)
                )

                SmallPlainButton(
                    onClick = {
                        onNavigate(PrefClickEvent.OpenUrl(uiState.webServiceAddress))
                    },
                    icon = Icons.Outlined.OpenInBrowser,
                    text = stringResource(R.string.open_in_browser)
                )
            }
        }
    }
}
