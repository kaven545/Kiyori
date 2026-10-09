package com.kiyori.feature.bilibili

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.app.ai.components.LocalIsCurrentScreen
import com.kiyori.app.ai.navigation.LocalOpenDownloadDrawer
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
import com.kiyori.platform.bilibili.BangumiApi
import com.kiyori.platform.bilibili.BiliDetail
import com.kiyori.platform.bilibili.BiliLibraryApi
import com.kiyori.platform.bilibili.BiliPart
import com.kiyori.platform.bilibili.bangumiError
import com.kiyori.ui.components.kiyoriIconColor
import kotlinx.coroutines.CancellationException

/** 新浏览栏复用原资源详情/评论/下载，不通过“我的”中转，因此返回仍属于原列表。 */
@Composable
internal fun BiliResourceScreen(target: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val active = LocalIsCurrentScreen.current
    val accounts = remember { BilibiliAccountRepository.getInstance(context) }
    val account by accounts.account.collectAsState()
    val api = remember { BiliLibraryApi(BangumiApi.getInstance(context)) }
    var loaded by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var currentTarget by rememberSaveable(target) { mutableStateOf(target) }
    var detail by remember(currentTarget, account, version) { mutableStateOf<BiliDetail?>(null) }
    var error by remember(currentTarget, account, version) { mutableStateOf<String?>(null) }
    var comments by remember(currentTarget, account, version) { mutableStateOf<BiliPart?>(null) }
    val saved = rememberSaveableStateHolder()
    val stateKey = "$currentTarget:${account?.uid}:${account?.verifiedAt}"
    DisposableEffect(stateKey) { onDispose { saved.removeState(stateKey) } }
    LaunchedEffect(currentTarget, account, loaded, version, active) {
        if (!active) return@LaunchedEffect
        // 覆盖层/播放器返回只恢复未完成加载，不清掉正在阅读的评论和详情位置。
        if (detail != null) return@LaunchedEffect
        error = null
        try {
            if (!loaded) { accounts.load(); loaded = true; return@LaunchedEffect }
            detail = api.detail(currentTarget)
        } catch (c: CancellationException) { throw c }
        catch (e: Exception) { error = bangumiError(e) }
    }
    BackHandler(active && comments == null) { onBack() }
    val openDownloads = LocalOpenDownloadDrawer.current
    comments?.let { part ->
        BiliCommentsScreen(part, detail?.title.orEmpty(), api, active) { comments = null }
        return
    }
    Scaffold(topBar = { BiliTopBar("视频详情", onBack) {
        KiyoriTopBarIconButton(onClick = openDownloads) { Icon(Icons.Outlined.Download, "下载", tint = kiyoriIconColor(Icons.Outlined.Download)) }
    } }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            val content = detail
            when {
                content != null -> key(stateKey) { saved.SaveableStateProvider(stateKey) {
                    BiliDetailContent(content, api, active, openDownloads, { comments = it }, { currentTarget = "ss$it" })
                } }
                error != null -> BiliError(error!!) { version++ }
                else -> CircularProgressIndicator()
            }
        }
    }
}
