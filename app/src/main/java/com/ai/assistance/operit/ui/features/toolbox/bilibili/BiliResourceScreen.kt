package com.ai.assistance.operit.ui.features.toolbox.bilibili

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
import com.ai.assistance.operit.ui.components.kiyoriIconColor
import com.ai.assistance.operit.ui.main.components.LocalIsCurrentScreen
import com.ai.assistance.operit.ui.main.navigation.LocalOpenDownloadDrawer
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.bilibili.*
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
    var detail by remember { mutableStateOf<BiliDetail?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var comments by remember { mutableStateOf<BiliPart?>(null) }
    var currentTarget by rememberSaveable(target) { mutableStateOf(target) }
    val saved = rememberSaveableStateHolder()
    val stateKey = "$currentTarget:${account?.uid}:${account?.verifiedAt}"
    DisposableEffect(stateKey) { onDispose { saved.removeState(stateKey) } }
    LaunchedEffect(currentTarget, account, loaded, version, active) {
        comments = null
        if (!active) return@LaunchedEffect
        detail = null; error = null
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
    Scaffold(topBar = { BiliTopBar("详情", onBack) {
        IconButton(onClick = openDownloads) { Icon(Icons.Outlined.Download, "下载", tint = kiyoriIconColor(Icons.Outlined.Download)) }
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
