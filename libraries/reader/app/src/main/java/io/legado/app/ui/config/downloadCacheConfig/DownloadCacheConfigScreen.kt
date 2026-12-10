package io.legado.app.ui.config.downloadCacheConfig

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.legado.app.R
import io.legado.app.embedded.ReaderProxyBridge
import io.legado.app.model.CacheBook
import io.legado.app.ui.widget.components.ReaderSettingsPage
import io.legado.app.ui.widget.components.SplicedColumnGroup
import io.legado.app.ui.widget.components.alert.AppAlertDialog
import io.legado.app.ui.widget.components.settingItem.ClickableSettingItem
import io.legado.app.ui.widget.components.settingItem.InputSettingItem
import io.legado.app.ui.widget.components.settingItem.SliderSettingItem
import io.legado.app.ui.widget.components.settingItem.SwitchSettingItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel

@Composable
fun DownloadCacheConfigRouteScreen(
    onBackClick: () -> Unit,
    onNavigateToMaintenance: () -> Unit,
    viewModel: DownloadCacheConfigViewModel = koinViewModel(),
) {
    DownloadCacheConfigScreen(
        state = viewModel.uiState.collectAsStateWithLifecycle().value,
        onIntent = viewModel::onIntent,
        onBackClick = onBackClick,
        onNavigateToMaintenance = onNavigateToMaintenance,
    )
}

@Composable
fun DownloadCacheConfigScreen(
    state: DownloadCacheConfigUiState,
    onIntent: (DownloadCacheConfigIntent) -> Unit,
    onBackClick: () -> Unit,
    onNavigateToMaintenance: () -> Unit,
) {
    val settings = state.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var proxyStatus by remember { mutableStateOf("正在读取 Kiyori 网络路由…") }
    LaunchedEffect(context) {
        proxyStatus = withContext(Dispatchers.IO) { ReaderProxyBridge.statusSummary(context) }
    }

    ReaderSettingsPage(
        title = "下载与缓存",
        onBack = onBackClick,
    ) {
        SplicedColumnGroup(title = "网络与代理") {
            ClickableSettingItem(
                title = "Kiyori 内置代理链路",
                description = proxyStatus,
                onClick = {
                    scope.launch {
                        proxyStatus = withContext(Dispatchers.IO) {
                            ReaderProxyBridge.statusSummary(context)
                        }
                    }
                },
            )
            InputSettingItem(
                title = stringResource(R.string.user_agent),
                value = settings.userAgent,
                onConfirm = { onIntent(DownloadCacheConfigIntent.SetUserAgent(it)) }
            )
            SwitchSettingItem(
                title = "Cronet 网络引擎",
                description = "${stringResource(R.string.pref_cronet_summary)}（启用 Kiyori 内置代理时自动交由 OkHttp 走代理）",
                checked = settings.cronetEnabled,
                onCheckedChange = {
                    onIntent(DownloadCacheConfigIntent.SetCronetEnabled(it))
                }
            )
        }

        SplicedColumnGroup(title = "下载与预加载") {
            SliderSettingItem(
                title = stringResource(R.string.threads_num_title),
                description = stringResource(R.string.threads_num_summary),
                value = settings.threadCount.toFloat(),
                defaultValue = 8f,
                valueRange = 1f..256f,
                valueLabel = { "${it.toInt()} 线程" },
                onValueChange = { onIntent(DownloadCacheConfigIntent.SetThreadCount(it.toInt())) }
            )
            SliderSettingItem(
                title = stringResource(R.string.cache_book_threads_num_title),
                description = stringResource(R.string.cache_book_threads_num_summary),
                value = settings.cacheBookThreadCount.coerceIn(1, CacheBook.maxDownloadConcurrency).toFloat(),
                defaultValue = CacheBook.maxDownloadConcurrency.toFloat(),
                valueRange = 1f..CacheBook.maxDownloadConcurrency.toFloat(),
                valueLabel = { "${it.toInt()} 线程" },
                onValueChange = { onIntent(DownloadCacheConfigIntent.SetCacheBookThreadCount(it.toInt())) }
            )
            SliderSettingItem(
                title = stringResource(R.string.pre_download),
                description = stringResource(R.string.pre_download_s, settings.preDownloadNum),
                value = settings.preDownloadNum.toFloat(),
                defaultValue = 10f,
                valueRange = 0f..100f,
                valueLabel = { "${it.toInt()} 章" },
                onValueChange = { onIntent(DownloadCacheConfigIntent.SetPreDownloadNum(it.toInt())) }
            )
            SliderSettingItem(
                title = stringResource(R.string.pre_download_prev),
                description = stringResource(R.string.pre_download_prev_s, settings.preDownloadNumPrev),
                value = settings.preDownloadNumPrev.toFloat(),
                defaultValue = 0f,
                valueRange = 0f..100f,
                valueLabel = { "${it.toInt()} 章" },
                onValueChange = { onIntent(DownloadCacheConfigIntent.SetPreDownloadNumPrev(it.toInt())) }
            )
        }

        SplicedColumnGroup(title = "图片与内存缓存") {
            ClickableSettingItem(
                title = stringResource(R.string.cover_cache),
                description = stringResource(R.string.cache_size_mb, state.coverCacheSizeMb),
                onClick = { onIntent(DownloadCacheConfigIntent.ShowDialog(DownloadCacheConfigDialog.ClearCoverCache)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.manga_cache),
                description = stringResource(R.string.cache_size_mb, state.mangaCacheSizeMb),
                onClick = { onIntent(DownloadCacheConfigIntent.ShowDialog(DownloadCacheConfigDialog.ClearMangaCache)) }
            )
            SliderSettingItem(
                title = stringResource(R.string.bitmap_cache_size),
                description = stringResource(R.string.bitmap_cache_size_summary, settings.bitmapCacheSize),
                value = settings.bitmapCacheSize.toFloat(),
                defaultValue = 32f,
                valueRange = 1f..2047f,
                valueLabel = { "${it.toInt()} MB" },
                onValueChange = { onIntent(DownloadCacheConfigIntent.SetBitmapCacheSize(it.toInt())) }
            )
            SliderSettingItem(
                title = stringResource(R.string.image_retain_number),
                description = stringResource(R.string.image_retain_number_summary, settings.imageRetainNum),
                value = settings.imageRetainNum.toFloat(),
                defaultValue = 10f,
                valueRange = 0f..100f,
                valueLabel = { "${it.toInt()} 张" },
                onValueChange = { onIntent(DownloadCacheConfigIntent.SetImageRetainNum(it.toInt())) }
            )
        }

        SplicedColumnGroup(title = "空间维护") {
            ClickableSettingItem(
                title = stringResource(R.string.clear_cache),
                description = stringResource(R.string.clear_cache_summary),
                onClick = { onIntent(DownloadCacheConfigIntent.ShowDialog(DownloadCacheConfigDialog.ClearBookCache)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.shrink_database),
                description = stringResource(R.string.shrink_database_summary),
                onClick = { onIntent(DownloadCacheConfigIntent.ShowDialog(DownloadCacheConfigDialog.ShrinkDatabase)) }
            )
            ClickableSettingItem(
                title = stringResource(R.string.cache_maintenance_title),
                description = stringResource(R.string.cache_maintenance_summary),
                onClick = onNavigateToMaintenance,
            )
        }
    }

    AppAlertDialog(
        show = state.dialog == DownloadCacheConfigDialog.ClearBookCache,
        onDismissRequest = { onIntent(DownloadCacheConfigIntent.DismissDialog) },
        title = stringResource(R.string.clear_cache),
        text = stringResource(R.string.sure_del),
        onConfirm = { onIntent(DownloadCacheConfigIntent.ConfirmDialog) },
        onDismiss = { onIntent(DownloadCacheConfigIntent.DismissDialog) }
    )
    AppAlertDialog(
        show = state.dialog == DownloadCacheConfigDialog.ClearCoverCache,
        onDismissRequest = { onIntent(DownloadCacheConfigIntent.DismissDialog) },
        title = stringResource(R.string.cover_cache),
        text = stringResource(R.string.sure_del),
        onConfirm = { onIntent(DownloadCacheConfigIntent.ConfirmDialog) },
        onDismiss = { onIntent(DownloadCacheConfigIntent.DismissDialog) }
    )
    AppAlertDialog(
        show = state.dialog == DownloadCacheConfigDialog.ClearMangaCache,
        onDismissRequest = { onIntent(DownloadCacheConfigIntent.DismissDialog) },
        title = stringResource(R.string.manga_cache),
        text = stringResource(R.string.sure_del),
        onConfirm = { onIntent(DownloadCacheConfigIntent.ConfirmDialog) },
        onDismiss = { onIntent(DownloadCacheConfigIntent.DismissDialog) }
    )
    AppAlertDialog(
        show = state.dialog == DownloadCacheConfigDialog.ShrinkDatabase,
        onDismissRequest = { onIntent(DownloadCacheConfigIntent.DismissDialog) },
        title = stringResource(R.string.shrink_database),
        text = stringResource(R.string.sure),
        onConfirm = { onIntent(DownloadCacheConfigIntent.ConfirmDialog) },
        onDismiss = { onIntent(DownloadCacheConfigIntent.DismissDialog) }
    )
}
