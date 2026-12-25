package io.legado.app.ui.config

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Source
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.embedded.LocalReaderDesign
import io.legado.app.embedded.LocalReaderSettingsIcons
import io.legado.app.embedded.ReaderHost
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.log.AppLogSheet
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem

@Composable
fun ConfigNavScreen(
    onBackClick: () -> Unit,
    onNavigateToOther: () -> Unit,
    onNavigateToRead: () -> Unit,
    onNavigateToManga: () -> Unit,
    onNavigateToReadAloud: () -> Unit,
    onNavigateToCover: () -> Unit,
    onNavigateToTheme: () -> Unit,
    onNavigateToBackup: () -> Unit,
    onNavigateToAi: () -> Unit,
    onNavigateToDownloadCache: () -> Unit,
    onNavigateToTranslation: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onNavigateToLab: () -> Unit = {},
    onNavigateToPrivate: () -> Unit,
    onNavigateToBubble: () -> Unit,
    onNavigateToBookSourceManage: (() -> Unit)? = null,
    onNavigateToReplaceRules: (() -> Unit)? = null,
    onNavigateToTxtTocRule: (() -> Unit)? = null,
    onNavigateToDictRule: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val embeddedKiyori = LocalReaderDesign.current != null
    var showLocalLogSheet by remember { mutableStateOf(false) }

    CompositionLocalProvider(LocalReaderSettingsIcons provides true) {
        ReaderSettingsPage(
            title = if (embeddedKiyori) "阅读" else "阅读设置",
            onBack = onBackClick,
        ) {
            SplicedColumnGroup(title = "书架与内容") {
                ClickableSettingItem(
                    title = "界面与交互",
                    description = "导航栏、分栏布局与详情页外观",
                    imageVector = Icons.Outlined.Palette,
                    onClick = onNavigateToTheme,
                )
                ClickableSettingItem(
                    title = "封面外观",
                    description = "封面加载规则、默认图集与书名作者文字样式",
                    imageVector = Icons.Outlined.Image,
                    onClick = onNavigateToCover,
                )
                onNavigateToBookSourceManage?.let { openSources ->
                    ClickableSettingItem(
                        title = stringResource(R.string.book_source_manage),
                        description = stringResource(R.string.book_source_manage_desc),
                        imageVector = Icons.Outlined.Source,
                        onClick = openSources,
                    )
                }
                onNavigateToReplaceRules?.let { openReplace ->
                    ClickableSettingItem(
                        title = stringResource(R.string.replace_purify),
                        description = "正文广告净化、错字修正与自定义替换规则",
                        imageVector = Icons.Outlined.FindReplace,
                        onClick = openReplace,
                    )
                }
                onNavigateToTxtTocRule?.let { openTxtToc ->
                    ClickableSettingItem(
                        title = stringResource(R.string.txt_toc_rule),
                        description = "本地 TXT 电子书分章匹配正则规则",
                        imageVector = Icons.AutoMirrored.Outlined.Rule,
                        onClick = openTxtToc,
                    )
                }
                onNavigateToDictRule?.let { openDict ->
                    ClickableSettingItem(
                        title = stringResource(R.string.dict_rule),
                        description = "划词查词、百科检索与在线词典规则",
                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                        onClick = openDict,
                    )
                }
                ClickableSettingItem(
                    title = "下载与缓存",
                    description = "Kiyori 代理路由、下载并发线程与存储空间清理",
                    imageVector = Icons.Outlined.CloudDownload,
                    onClick = onNavigateToDownloadCache,
                )
            }

            SplicedColumnGroup(title = "阅读体验") {
                ClickableSettingItem(
                    title = if (embeddedKiyori) "正文排版" else stringResource(R.string.read_config),
                    description = "屏幕与护眼、排版对齐、翻页按键与点击手势",
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    onClick = onNavigateToRead,
                )
                ClickableSettingItem(
                    title = "段评气泡",
                    description = "管理段评气泡样式包、配色与渲染模式",
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    onClick = onNavigateToBubble,
                )
                ClickableSettingItem(
                    title = stringResource(R.string.manga_config),
                    description = "条漫/翻页模式、图像增强、预加载与漫画翻译",
                    imageVector = Icons.Outlined.PhotoLibrary,
                    onClick = onNavigateToManga,
                )
                ClickableSettingItem(
                    title = "朗读与听书",
                    description = "音色池、多角色与背景音乐",
                    imageVector = Icons.Outlined.RecordVoiceOver,
                    onClick = onNavigateToReadAloud,
                )
                ClickableSettingItem(
                    title = "AI 助手",
                    description = "Kiyori 原生 AI 对话、模型配置、章节摘要与提示词",
                    imageVector = Icons.Outlined.AutoAwesome,
                    onClick = onNavigateToAi,
                )
                ClickableSettingItem(
                    title = "正文翻译",
                    description = "翻译引擎、目标语言与分段字数设置",
                    imageVector = Icons.Outlined.Translate,
                    onClick = onNavigateToTranslation,
                )
            }

            SplicedColumnGroup(title = "数据与诊断") {
                ClickableSettingItem(
                    title = if (embeddedKiyori) "隐私与安全" else "隐私与锁屏",
                    description = "私密书架密码、生物识别解锁与验证时机",
                    imageVector = Icons.Outlined.Lock,
                    onClick = onNavigateToPrivate,
                )
                ClickableSettingItem(
                    title = "备份与恢复",
                    description = "WebDAV 云端进度同步、本地备份与旧版数据导入",
                    imageVector = Icons.Outlined.Backup,
                    onClick = onNavigateToBackup,
                )
                ClickableSettingItem(
                    title = "阅读日志",
                    description = if (embeddedKiyori) {
                        "查看阅读运行日志；也可在 Kiyori「设置 › 日志」按来源统一排查"
                    } else {
                        "查看、搜索、复制与清空书源与阅读运行日志"
                    },
                    imageVector = Icons.Outlined.BugReport,
                    onClick = {
                        val hostIntent = if (embeddedKiyori) {
                            ReaderHost.resolveLogCenterIntent(context, ReaderHost.LOG_SOURCE_READER)
                        } else {
                            null
                        }
                        if (hostIntent != null) {
                            context.startActivity(hostIntent)
                        } else {
                            showLocalLogSheet = true
                        }
                    },
                )
                ClickableSettingItem(
                    title = "常规与高级",
                    description = if (embeddedKiyori) {
                        "启动行为、书源默认处理、Web 服务、实验室与崩溃诊断"
                    } else {
                        "应用语言、启动行为、Web 服务、实验室与运行诊断"
                    },
                    imageVector = Icons.Outlined.Tune,
                    onClick = onNavigateToOther,
                )
            }
        }
    }

    AppLogSheet(
        show = showLocalLogSheet,
        onDismissRequest = { showLocalLogSheet = false },
    )
}
