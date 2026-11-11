package io.legado.app.ui.config

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.legado.app.R
import io.legado.app.ui.theme.adaptiveContentPadding
import io.legado.app.ui.widget.components.AppScaffold
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.topbar.GlassMediumFlexibleTopAppBar
import io.legado.app.ui.widget.components.topbar.GlassTopAppBarDefaults
import io.legado.app.ui.widget.components.topbar.TopBarNavigationButton

@OptIn(ExperimentalMaterial3Api::class)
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
    io.legado.app.ui.widget.components.ReaderSettingsPage(title = "阅读设置", onBack = onBackClick) {
        SplicedColumnGroup(title = "阅读体验") {
            ClickableSettingItem(title = stringResource(R.string.read_config), onClick = onNavigateToRead)
            ClickableSettingItem(title = stringResource(R.string.manga_config), onClick = onNavigateToManga)
            ClickableSettingItem(title = stringResource(R.string.aloud_config),
                description = stringResource(R.string.multi_role_rule_summary), onClick = onNavigateToReadAloud)
            ClickableSettingItem(title = stringResource(R.string.cover_config), onClick = onNavigateToCover)
            ClickableSettingItem(title = stringResource(R.string.bubble_config),
                description = stringResource(R.string.bubble_config_entry_summary), onClick = onNavigateToBubble)
        }
        SplicedColumnGroup(title = "界面与隐私") {
            ClickableSettingItem(title = "界面与交互", description = "显示、字体、导航与窗口", onClick = onNavigateToTheme)
            ClickableSettingItem(title = stringResource(R.string.privacy), onClick = onNavigateToPrivate)
            ClickableSettingItem(title = stringResource(R.string.other_setting), onClick = onNavigateToOther)
        }
        SplicedColumnGroup(title = "助手与翻译") {
            ClickableSettingItem(title = stringResource(R.string.ai_config), onClick = onNavigateToAi)
            ClickableSettingItem(title = stringResource(R.string.translation_config), onClick = onNavigateToTranslation)
        }
        SplicedColumnGroup(title = "存储与维护") {
            ClickableSettingItem(title = stringResource(R.string.download_cache_config), onClick = onNavigateToDownloadCache)
            ClickableSettingItem(title = stringResource(R.string.backup_restore), onClick = onNavigateToBackup)
            ClickableSettingItem(title = stringResource(R.string.lab_setting), onClick = onNavigateToLab)
        }
    }
}
