package io.legado.app.ui.config

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.stringResource
import io.legado.app.R
import io.legado.app.embedded.LocalReaderSettingsIcons
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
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
    onNavigateToLab: () -> Unit = {},
    onNavigateToPrivate: () -> Unit,
    onNavigateToBubble: () -> Unit
) {
    CompositionLocalProvider(LocalReaderSettingsIcons provides true) {
        ReaderSettingsPage(title = "阅读设置", onBack = onBackClick) {
            SplicedColumnGroup(title = "阅读体验") {
                ClickableSettingItem(
                    title = stringResource(R.string.read_config),
                    description = "屏幕与护眼、排版对齐、翻页按键与点击手势",
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    onClick = onNavigateToRead,
                )
                ClickableSettingItem(
                    title = stringResource(R.string.manga_config),
                    description = "条漫/翻页模式、图像增强、预加载与漫画翻译",
                    imageVector = Icons.Outlined.PhotoLibrary,
                    onClick = onNavigateToManga,
                )
                ClickableSettingItem(
                    title = "朗读与听书",
                    description = "Kiyori 语音引擎、多角色配音、变声与背景音乐",
                    imageVector = Icons.Outlined.RecordVoiceOver,
                    onClick = onNavigateToReadAloud,
                )
                ClickableSettingItem(
                    title = "段评气泡",
                    description = "管理段评气泡样式包、配色与渲染模式",
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    onClick = onNavigateToBubble,
                )
            }
            SplicedColumnGroup(title = "外观与显示") {
                ClickableSettingItem(
                    title = "界面与交互",
                    description = "深浅模式、字体缩放、导航栏与详情页外观",
                    imageVector = Icons.Outlined.Palette,
                    onClick = onNavigateToTheme,
                )
                ClickableSettingItem(
                    title = "封面外观",
                    description = "封面加载规则、默认图集与书名作者文字样式",
                    imageVector = Icons.Outlined.Image,
                    onClick = onNavigateToCover,
                )
            }
            SplicedColumnGroup(title = "AI 助手与翻译") {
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
            SplicedColumnGroup(title = "数据、隐私与高级") {
                ClickableSettingItem(
                    title = "下载与缓存",
                    description = "Kiyori 代理路由、下载并发线程与存储空间清理",
                    imageVector = Icons.Outlined.CloudDownload,
                    onClick = onNavigateToDownloadCache,
                )
                ClickableSettingItem(
                    title = "备份与恢复",
                    description = "WebDAV 云端进度同步、本地备份与旧版数据导入",
                    imageVector = Icons.Outlined.Backup,
                    onClick = onNavigateToBackup,
                )
                ClickableSettingItem(
                    title = "隐私与锁屏",
                    description = "私密书架密码、生物识别解锁与验证时机",
                    imageVector = Icons.Outlined.Lock,
                    onClick = onNavigateToPrivate,
                )
                ClickableSettingItem(
                    title = "常规与高级",
                    description = "应用语言、启动行为、Web 服务、实验室与运行诊断",
                    imageVector = Icons.Outlined.Tune,
                    onClick = onNavigateToOther,
                )
            }
        }
    }
}
