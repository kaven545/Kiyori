package com.kiyori.app.ai.shell

import com.kiyori.app.ai.navigation.LocalAccountWeb
import com.kiyori.app.ai.navigation.AccountSite

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.ai.assistance.operit.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriSettingsTheme
import com.kiyori.design.theme.KiyoriSurfaceTokens
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.kiyoriMistBackdropColors
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.ui.components.KiyoriSegmentedOption
import com.kiyori.ui.components.KiyoriSegmentedPill
import com.kiyori.platform.accounts.bilibili.*
import com.kiyori.platform.accounts.bilibili.BilibiliAccountRepository
import com.kiyori.platform.accounts.bilibili.BilibiliCookiePolicy
import com.kiyori.platform.accounts.bilibili.BilibiliLoginController
import com.kiyori.platform.accounts.bilibili.BilibiliLoginMethod
import com.kiyori.platform.accounts.bilibili.accountErrorMessage
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import com.kiyori.ui.components.settings.kiyoriSettingsOutlinedTextFieldColors
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun KiyoriBilibiliAccountRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { BilibiliAccountRepository.getInstance(context.applicationContext) }
    val account by repository.account.collectAsState()
    val accounts by repository.accounts.collectAsState()
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        try {
            repository.load()
            loadFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }
    val current = account
    val count = accounts.count { it.signedIn && it.account.valid }
    val (statusText, statusStyle) = when {
        loading -> stringResource(R.string.kiyori_account_connection_status_loading) to AccountBadgeStyle.NEUTRAL
        loadFailed && current == null ->
            stringResource(R.string.kiyori_account_connection_status_failed) to AccountBadgeStyle.ERROR
        count > 0 -> stringResource(R.string.kiyori_account_status_count, count) to AccountBadgeStyle.SUCCESS
        current?.valid == true ->
            stringResource(R.string.kiyori_account_connection_status_connected) to AccountBadgeStyle.SUCCESS
        current != null ->
            stringResource(R.string.kiyori_account_connection_status_reauth) to AccountBadgeStyle.WARNING
        else -> stringResource(R.string.kiyori_account_connection_status_disconnected) to AccountBadgeStyle.NEUTRAL
    }
    KiyoriAccountDirectoryRow(
        title = stringResource(R.string.kiyori_account_service_bilibili),
        subtitle = stringResource(R.string.kiyori_account_service_bilibili_desc),
        statusText = statusText,
        statusStyle = statusStyle,
        icon = Icons.Outlined.LiveTv,
        iconTone = KiyoriSemanticTone.PINK,
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriBilibiliAccountSummaryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val repository = remember(context) { BilibiliAccountRepository.getInstance(context.applicationContext) }
    val account by repository.account.collectAsState()
    val accounts by repository.accounts.collectAsState()
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(repository) {
        try {
            repository.load()
            loadFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }
    val current = account
    val count = accounts.count { it.signedIn && it.account.valid }
    val status = when {
        loading -> R.string.kiyori_account_connection_status_loading to AccountBadgeStyle.NEUTRAL
        loadFailed && current == null -> R.string.kiyori_account_connection_status_failed to AccountBadgeStyle.ERROR
        current?.valid == true -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        current != null -> R.string.kiyori_account_connection_status_reauth to AccountBadgeStyle.WARNING
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    KiyoriConnectedAccountSummaryCard(
        title = stringResource(R.string.kiyori_account_service_bilibili),
        subtitle = stringResource(R.string.kiyori_account_service_bilibili_desc),
        statusText = if (count > 0) stringResource(R.string.kiyori_account_status_count, count) else stringResource(status.first),
        statusStyle = status.second,
        icon = Icons.Outlined.LiveTv,
        iconTone = KiyoriSemanticTone.PINK,
        onClick = onClick,
        modifier = modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KiyoriBilibiliAccountSection() {
    val context = LocalContext.current
    val repository = remember(context) { BilibiliAccountRepository.getInstance(context) }
    val account by repository.account.collectAsState()
    val accounts by repository.accounts.collectAsState()
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showLogin by remember { mutableStateOf(false) }
    var showRemove by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Pair<Long, Boolean>?>(null) }
    var editId by remember { mutableStateOf<Long?>(null) }
    fun perform(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { action() } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error = accountErrorMessage(failure) }
            finally { busy = false }
        }
    }
    LaunchedEffect(repository) {
        try { repository.load() } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { error = accountErrorMessage(failure) }
        finally { loading = false }
    }
    val current = account
    val colors = LocalKiyoriSettingsColors.current
    val status = when {
        loading -> R.string.kiyori_account_connection_status_loading to AccountBadgeStyle.NEUTRAL
        error != null && current == null -> R.string.kiyori_account_connection_status_failed to AccountBadgeStyle.ERROR
        current?.valid == true -> R.string.kiyori_account_connection_status_connected to AccountBadgeStyle.SUCCESS
        current != null -> R.string.kiyori_account_connection_status_reauth to AccountBadgeStyle.WARNING
        else -> R.string.kiyori_account_connection_status_disconnected to AccountBadgeStyle.NEUTRAL
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ConnectedAccountDetailHero(
            icon = Icons.Outlined.LiveTv,
            iconTone = KiyoriSemanticTone.PINK,
            title = current?.name ?: stringResource(R.string.kiyori_account_provider_bilibili),
            subtitle = when {
                current != null -> "UID ${current.uid} · Lv.${current.level}" + if (current.vip) " · 大会员" else ""
                else -> stringResource(R.string.kiyori_account_provider_bilibili_desc)
            },
            statusText = stringResource(status.first),
            statusStyle = status.second,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            current?.let { account ->
                Text(
                    "上次验证：${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(account.verifiedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
            error?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        KiyoriSettingsGroupSection(
            title = stringResource(R.string.kiyori_account_detail_actions_title),
            description = "",
        ) {
            if (current == null) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { error = null; showLogin = true },
                        enabled = !loading && !busy,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.kiyori_account_provider_bilibili_sign_in))
                    }
                }
            } else {
                KiyoriSettingsActionRow(
                    title = "添加账号",
                    description = "扫码登录或导入，同一 UID 会更新原有凭据",
                    icon = Icons.Outlined.ManageAccounts,
                    iconTone = KiyoriSemanticTone.PINK,
                    enabled = !busy,
                    onClick = { error = null; showLogin = true },
                )
                KiyoriSettingsDivider()
                KiyoriSettingsActionRow(
                    title = if (busy) "正在验证…" else "重新验证登录状态",
                    description = "校验当前哔哩哔哩会话是否有效并刷新资料",
                    icon = Icons.Outlined.Refresh,
                    iconTone = KiyoriSemanticTone.BLUE,
                    loading = busy,
                    enabled = !busy && !showLogin,
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try { repository.refresh() } catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { error = accountErrorMessage(failure) }
                            finally { busy = false }
                        }
                    },
                )
            }
        }

        if (accounts.isNotEmpty()) {
            KiyoriSettingsGroupSection("本机账号", "切换后，视频、番剧与使用设置账号的工具将使用所选身份。") {
                accounts.forEachIndexed { index, entry ->
                    val uid = entry.account.uid
                    val selected = uid == current?.uid
                    val valid = entry.signedIn && entry.account.valid
                    val name = entry.note.ifBlank { entry.account.name }
                    if (index > 0) KiyoriSettingsDivider()
                    KiyoriSettingsActionRow(
                        title = name,
                        description = "UID $uid · " + when {
                            !entry.signedIn -> "已退出"
                            !valid -> "登录失效"
                            selected -> "当前账号"
                            else -> "已连接"
                        },
                        trailingText = if (!valid) "重新登录" else if (!selected) "切换" else null,
                        enabled = !busy && !showLogin,
                        onClick = {
                            when {
                                !valid -> showLogin = true
                                !selected -> perform { repository.switchTo(uid) }
                                else -> editId = uid
                            }
                        },
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(enabled = !busy, onClick = { editId = uid }) { Text("备注") }
                        if (entry.signedIn) TextButton(enabled = !busy, onClick = { target = uid to false }) { Text("退出登录") }
                        TextButton(enabled = !busy, onClick = { target = uid to true }) { Text("移除账号", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        } else if (error != null && !loading) {
            KiyoriSettingsGroupSection("", "") {
                KiyoriSettingsActionRow("清除无法读取的本地账号", destructive = true, enabled = !busy) { showRemove = true }
            }
        }

        KiyoriSettingsGroupSection(
            title = stringResource(R.string.kiyori_account_detail_about_title),
            description = "",
        ) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.kiyori_account_provider_bilibili_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
                Text(
                    stringResource(R.string.kiyori_account_detail_local_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                )
            }
        }
    }
    if (showLogin) BilibiliLoginDialog(repository) { showLogin = false; error = null }
    accounts.firstOrNull { it.account.uid == editId }?.let { selected ->
        AccountLabelDialog(selected.note, "编辑备注", true, { editId = null }) { note ->
            editId = null
            perform { repository.rename(selected.account.uid, note) }
        }
    }
    target?.let { (uid, remove) ->
        AccountRemovalDialog(remove, "UID $uid", "仅清除此账号的本机凭据，不影响网页和官方客户端。", { target = null }) {
            target = null
            perform { repository.disconnect(uid, remove) }
        }
    }
    if (showRemove) {
        KiyoriConfirmDialog(
            title = "清除全部无法读取的哔哩哔哩账号",
            message = "将删除 Kiyori 保存的哔哩哔哩账号与凭据。浏览器及哔哩哔哩客户端的登录状态不受影响。",
            confirmText = "移除",
            dismissText = "取消",
            destructive = true,
            onConfirm = {
                showRemove = false
                busy = true
                scope.launch {
                    try { repository.clearUnreadable(); error = null } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { error = accountErrorMessage(failure) }
                    finally { busy = false }
                }
            },
            onDismiss = { showRemove = false },
        )
    }
}

@Composable
internal fun BilibiliLoginDialog(repository: BilibiliAccountRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val controller = remember(repository, scope) { BilibiliLoginController(repository, scope) }
    val state by controller.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val account by repository.account.collectAsState()
    // Cookie 不使用 rememberSaveable，避免明文进入 SavedState/进程恢复 Bundle。
    var cookie by remember { mutableStateOf("") }
    var actionError by remember { mutableStateOf<String?>(null) }
    DisposableEffect(controller, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> controller.pause()
                Lifecycle.Event.ON_START -> controller.resume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer); controller.stop() }
    }
    LaunchedEffect(state.complete) { if (state.complete) { cookie = ""; onDismiss() } }
    val accountWeb = LocalAccountWeb.current
    val dismiss = { controller.stop(); cookie = ""; onDismiss() }
    val reducedMotion = rememberKiyoriReducedMotion()
    Dialog(
        onDismissRequest = { if (!state.busy) dismiss() },
        properties = DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn,
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !state.busy,
            dismissOnClickOutside = !state.busy,
        ),
    ) {
        KiyoriSettingsTheme {
            val colors = LocalKiyoriSettingsColors.current
            val mist = kiyoriMistBackdropColors()
            Surface(
                shape = KiyoriUiShapes.dialog,
                color = mist.sheetFallbackFill,
                border = BorderStroke(KiyoriSurfaceTokens.outlineWidth, mist.cardHairline),
                tonalElevation = 0.dp,
                modifier = Modifier.padding(20.dp).widthIn(max = 520.dp).fillMaxWidth().imePadding(),
            ) {
                Column(
                    Modifier.heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("登录哔哩哔哩", style = MaterialTheme.typography.titleLarge, color = colors.primaryText)
                    Text(account?.let { "当前账号：${it.name}。验证成功后切换；失败时保留原账号。" }
                        ?: "登录一次，即可在番剧、资源和默认配置的 AI 工具包中使用。",
                        style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    KiyoriSegmentedPill(
                        options = BilibiliLoginMethod.entries.map { method ->
                            KiyoriSegmentedOption(
                                value = method,
                                label = if (method == BilibiliLoginMethod.QR) "扫码登录" else "Cookie 登录",
                            )
                        },
                        selectedValue = state.method,
                        enabled = !state.busy,
                        onSelect = { method ->
                            cookie = ""
                            actionError = null
                            controller.select(method)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AnimatedContent(
                        targetState = state.method,
                        transitionSpec = {
                            KiyoriMotion.sharedHorizontalTransition(
                                forward = targetState == BilibiliLoginMethod.COOKIE,
                                reducedMotion = reducedMotion,
                            )
                        },
                        label = "bilibiliLoginMethod",
                    ) { method ->
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            if (method == BilibiliLoginMethod.QR) {
                                BilibiliQrImage(state.qrUrl, loading = state.busy && state.qrUrl == null)
                                Text("使用哔哩哔哩官方客户端扫码并确认；同一手机可点击下方按钮打开确认页。国际版客户端可能不支持。",
                                    style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                                Button(
                                    onClick = { actionError = null; controller.generateQr() },
                                    enabled = !state.busy || state.qrUrl != null,
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(if (state.qrUrl == null) "获取二维码" else "刷新二维码")
                                }
                                OutlinedButton(
                                    enabled = state.qrUrl != null,
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        val url = state.qrUrl ?: return@OutlinedButton
                                        try {
                                            val uri = Uri.Builder().scheme("bilibili").authority("browser").appendQueryParameter("url", url).build()
                                            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("tv.danmaku.bili"))
                                            actionError = null
                                        } catch (_: ActivityNotFoundException) { actionError = "未找到哔哩哔哩官方客户端，请使用另一台设备扫码或 Cookie 登录" }
                                        catch (_: SecurityException) { actionError = "系统不允许打开哔哩哔哩，请使用扫码或 Cookie 登录" }
                                    },
                                ) { Text("打开哔哩哔哩确认") }
                            } else {
                                OutlinedButton(
                                    enabled = !state.busy,
                                    onClick = { cookie = ""; controller.importBrowser() },
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("从 Kiyori 浏览器获取并登录", textAlign = TextAlign.Center)
                                }
                                Text("读取 Kiyori 普通浏览模式下的哔哩哔哩登录信息。无痕模式、其他浏览器与其他应用的 Cookie 不会被读取。",
                                    style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                                TextButton(enabled = !state.busy, onClick = {
                                    try {
                                        requireNotNull(accountWeb).open(AccountSite.BILIBILI)
                                    } catch (_: Exception) { actionError = "无法打开 Kiyori 浏览器，请从浏览器首页访问哔哩哔哩" }
                                }) { Text("打开 Kiyori 浏览器登录") }
                                Text("在普通标签登录，点左上角返回后再导入。网页切换账号后需重新导入。",
                                    style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                                HorizontalDivider()
                                KiyoriOutlinedTextField(value = cookie, onValueChange = { if (it.length <= BilibiliCookiePolicy.MAX_LENGTH) cookie = it },
                                    enabled = !state.busy, modifier = Modifier.fillMaxWidth(), label = { Text("粘贴 Cookie") },
                                    supportingText = { Text("粘贴完整的 Cookie 请求头，需包含 SESSDATA") },
                                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                                    colors = kiyoriSettingsOutlinedTextFieldColors())
                                Button(
                                    enabled = cookie.isNotBlank() && !state.busy,
                                    onClick = { controller.loginCookie(cookie) },
                                    shape = KiyoriUiShapes.control,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("验证并登录")
                                }
                            }
                        }
                    }
                    if (state.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(actionError ?: state.message,
                        color = if (actionError != null || state.error) MaterialTheme.colorScheme.error else colors.secondaryText,
                        style = MaterialTheme.typography.bodyMedium)
                    Text("凭据仅发送给哔哩哔哩完成验证，不写入日志或备份。", style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                    TextButton(enabled = !state.busy, onClick = dismiss, modifier = Modifier.align(Alignment.End)) { Text("关闭") }
                }
            }
        }
    }
}

@Composable
private fun BilibiliQrImage(url: String?, loading: Boolean = false) {
    val bitmap by produceState<Bitmap?>(null, url) {
        value = null
        if (url != null) value = withContext(Dispatchers.Default) {
            val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 640, 640, mapOf(EncodeHintType.MARGIN to 4))
            val pixels = IntArray(640 * 640) { index -> if (matrix[index % 640, index / 640]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
            Bitmap.createBitmap(pixels, 640, 640, Bitmap.Config.ARGB_8888)
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(220.dp)
                .background(Color.White, KiyoriUiShapes.card)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                bitmap != null -> Image(bitmap!!.asImageBitmap(), "哔哩哔哩登录二维码", modifier = Modifier.fillMaxSize())
                loading || url != null -> CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                else -> Text("登录二维码", color = Color.DarkGray)
            }
        }
    }
}
