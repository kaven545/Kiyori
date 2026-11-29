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
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
    onNavigateToLab: () -> Unit,
    onNavigateToPrivate: () -> Unit,
    onNavigateToBubble: () -> Unit
) {
    CompositionLocalProvider(LocalReaderSettingsIcons provides true) {
        ReaderSettingsPage(title = "阅读设置", onBack = onBackClick) {
            SplicedColumnGroup(title = "阅读与内容") {
                ClickableSettingItem(
                    title = "正文阅读",
                    description = "屏幕显示、正文排版、翻页按键与点击手势",
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    onClick = onNavigateToRead,
                )
                ClickableSettingItem(
                    title = "漫画阅读",
                    description = "翻页模式、图像增强、预加载与漫画翻译",
                    imageVector = Icons.Outlined.PhotoLibrary,
                    onClick = onNavigateToManga,
                )
                ClickableSettingItem(
                    title = "朗读与听书",
                    description = "Kiyori 统一语音、多角色配音、变声与背景音乐",
                    imageVector = Icons.Outlined.RecordVoiceOver,
                    onClick = onNavigateToReadAloud,
                )
                ClickableSettingItem(
                    title = "封面外观",
                    description = "封面加载规则、默认图集与文字显示",
                    imageVector = Icons.Outlined.Image,
                    onClick = onNavigateToCover,
                )
                ClickableSettingItem(
                    title = "段评气泡",
                    description = "管理气泡样式包与气泡渲染方式",
                    imageVector = Icons.Outlined.ChatBubbleOutline,
                    onClick = onNavigateToBubble,
                )
            }
            SplicedColumnGroup(title = "界面与隐私") {
                ClickableSettingItem(
                    title = "界面与交互",
                    description = "深浅模式、字体缩放、导航布局与护眼",
                    imageVector = Icons.Outlined.Palette,
                    onClick = onNavigateToTheme,
                )
                ClickableSettingItem(
                    title = "隐私与权限",
                    description = "私密锁、生物识别解锁与系统权限",
                    imageVector = Icons.Outlined.Lock,
                    onClick = onNavigateToPrivate,
                )
                ClickableSettingItem(
                    title = "常规与高级",
                    description = "语言、启动行为、Web 服务与诊断日志",
                    imageVector = Icons.Outlined.Tune,
                    onClick = onNavigateToOther,
                )
            }
            SplicedColumnGroup(title = "助手与翻译") {
                ClickableSettingItem(
                    title = "AI 助手",
                    description = "Kiyori 原生 AI 对话、章节摘要与阅读内联提示词",
                    imageVector = Icons.Outlined.AutoAwesome,
                    onClick = onNavigateToAi,
                )
                ClickableSettingItem(
                    title = "翻译设置",
                    description = "翻译服务商、目标语言与分段字数",
                    imageVector = Icons.Outlined.Translate,
                    onClick = onNavigateToTranslation,
                )
            }
            SplicedColumnGroup(title = "网络、存储与维护") {
                ClickableSettingItem(
                    title = "下载与缓存",
                    description = "网络代理状态、下载并发与缓存清理",
                    imageVector = Icons.Outlined.CloudDownload,
                    onClick = onNavigateToDownloadCache,
                )
                ClickableSettingItem(
                    title = "备份与恢复",
                    description = "WebDAV 云端同步与本地数据备份",
                    imageVector = Icons.Outlined.Backup,
                    onClick = onNavigateToBackup,
                )
                ClickableSettingItem(
                    title = "实验室",
                    description = "墨水屏显示模式与页数估算诊断",
                    imageVector = Icons.Outlined.Science,
                    onClick = onNavigateToLab,
                )
            }
        }
    }
}
