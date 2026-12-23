package com.kiyori.app.ai.shell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.capability.accounts.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.integration.ai.accounts.DefaultConnectionDirectory
import com.kiyori.integration.ai.engines.EngineAssembly
import com.kiyori.platform.accounts.web.BrowserProfileManager
import com.kiyori.ui.components.KiyoriConfirmDialog
import kotlinx.coroutines.CancellationException

@Composable
internal fun AccountHeading(label: String) {
    Text(label, Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = LocalKiyoriSettingsColors.current.accent)
}

@Composable
internal fun AccountHint(message: String, error: Boolean = false) {
    Text(message, Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = if (error) MaterialTheme.colorScheme.error else LocalKiyoriSettingsColors.current.secondaryText)
}

@Composable
internal fun AccountPlatforms(onAction: (KiyoriAccountCenterAction) -> Unit, onOpenWeb: (String) -> Unit) {
    val context = LocalContext.current
    val directory = remember(context) { DefaultConnectionDirectory.getInstance(context) }
    val google by directory.google.collectAsStateWithLifecycle()
    val dsh by directory.deepSeek.collectAsStateWithLifecycle()
    val legacy by directory.chatGpt.collectAsStateWithLifecycle()
    val owner = remember(context) { EngineAssembly.getInstance(context).managedCodexOwner }
    val codex by owner.overview.collectAsStateWithLifecycle()
    val profiles = remember(context) { BrowserProfileManager.get(context) }
    val web by profiles.directory.collectAsStateWithLifecycle()
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(profiles) {
        try { profiles.load() } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed = true }
    }
    AccountHeading("平台账号")
    for ((platform, products) in ProductRegistry.groups) {
        PlatformCard(platform, products, status = { product ->
            when (product) {
                AccountProduct.ANTIGRAVITY -> "暂未接入"
                AccountProduct.HARNESS -> when {
                    !dsh.hostAvailable -> "未配对"
                    dsh.activeRegistration?.hasInferenceGrant == true -> "已授权"
                    else -> "待登录"
                }
                AccountProduct.CODEX -> {
                    val count = codex.directory.records.count { it.authorized }
                    when {
                        codex.storageFailed -> "读取失败"
                        count > 0 -> "$count 个账号"
                        codex.directory.records.any { it.logoutPendingRemoteConfirm } -> "退出待确认"
                        else -> "未连接"
                    }
                }
                else -> {
                    val count = web?.slots?.count { it.product == product.name && it.profile != null }
                    when {
                        failed -> "读取失败"
                        count == null -> "读取中"
                        count == 0 -> "未添加"
                        else -> "$count 个空间"
                    }
                }
            }
        }) { product ->
            when (product) {
                AccountProduct.CODEX -> onAction(KiyoriAccountCenterAction.OPEN_CODEX)
                AccountProduct.HARNESS -> onAction(KiyoriAccountCenterAction.OPEN_DEEPSEEK)
                AccountProduct.ANTIGRAVITY -> Unit
                else -> onOpenWeb(product.name)
            }
        }
    }
    KiyoriSettingsGroupSection("", "") {
        KiyoriSettingsActionRow("Google 身份", "仅用于本机身份识别",
            trailingText = if (google.activeRegistration?.identity == IdentityState.VERIFIED) "已验证" else "未连接",
        ) { onAction(KiyoriAccountCenterAction.OPEN_GOOGLE) }
        if (legacy.registrations.isNotEmpty()) {
            KiyoriSettingsDivider()
            KiyoriSettingsActionRow("ChatGPT 历史授权", "管理原有对话使用的套餐与工作区") {
                onAction(KiyoriAccountCenterAction.OPEN_CHATGPT)
            }
        }
        KiyoriSettingsDivider()
        KiyoriSettingsActionRow("对话引擎", "检查运行环境、模型与工具权限") {
            onAction(KiyoriAccountCenterAction.OPEN_ENGINES)
        }
    }
}

@Composable
internal fun PlatformCard(
    platform: AccountPlatform,
    products: List<AccountProduct>,
    status: (AccountProduct) -> String,
    onOpen: (AccountProduct) -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    var explanation by remember { mutableStateOf(false) }
    val logo = when (platform) {
        AccountPlatform.GOOGLE -> R.drawable.ic_kiyori_search_engine_google
        AccountPlatform.OPENAI -> R.drawable.ic_account_openai
        AccountPlatform.DEEPSEEK -> R.drawable.ic_account_deepseek
    }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp),
        shape = KiyoriUiShapes.card, color = colors.cardBackground) {
        Column {
            Row(Modifier.padding(start = 16.dp, top = 15.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(painterResource(logo), null, Modifier.size(26.dp),
                    tint = if (platform == AccountPlatform.OPENAI) colors.primaryText else Color.Unspecified)
                Text(platform.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, color = colors.primaryText)
            }
            products.forEachIndexed { index, product ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 52.dp), color = colors.secondaryText.copy(alpha = .12f))
                val open = {
                    if (product == AccountProduct.ANTIGRAVITY) explanation = true else onOpen(product)
                }
                BoxWithConstraints(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = open)
                    .heightIn(min = 64.dp).padding(start = 52.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)) {
                    val compact = maxWidth < 244.dp || LocalDensity.current.fontScale > 1.15f
                    val state = status(product)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(product.title, style = MaterialTheme.typography.bodyLarge, color = colors.primaryText)
                            Text(if (compact) "${product.purpose} · $state" else product.purpose,
                                style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                        }
                        if (!compact) Text(state, style = MaterialTheme.typography.labelMedium, color = colors.secondaryText)
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.mutedIcon)
                    }
                }
            }
        }
    }
    if (explanation) AlertDialog(
        onDismissRequest = { explanation = false },
        title = { Text("Antigravity") },
        text = { Text("当前版本尚未接入客户端授权。Google 身份和 Gemini 网页会话不能启动此引擎。") },
        confirmButton = { TextButton(onClick = { explanation = false }) { Text("知道了") } },
    )
}

/** A separate action target keeps quick switching independent of opening the detail. */
@Composable
internal fun ProductAccountRow(
    title: String, subtitle: String, action: String?, onAction: () -> Unit, onDetail: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = KiyoriUiShapes.card, color = colors.cardBackground) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onDetail)
                .heightIn(min = 68.dp).padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(Modifier.size(38.dp), shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(title.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = colors.primaryText)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.secondaryText)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(20.dp), tint = colors.mutedIcon)
            }
            if (action != null) TextButton(onClick = onAction, modifier = Modifier.align(Alignment.End).padding(end = 8.dp)) {
                Text(action)
            }
        }
    }
}

@Composable
internal fun AccountLabelDialog(initial: String, title: String, allowEmpty: Boolean = false,
    onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var label by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(label, { label = it.take(40) }, singleLine = true, label = { Text("本机备注") },
                supportingText = { Text("仅在本机显示，请勿填写密码或密钥") })
        },
        confirmButton = {
            TextButton(onClick = { onSave(label.trim()) }, enabled = allowEmpty || label.isNotBlank()) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
internal fun AccountRemovalDialog(remove: Boolean, title: String, effect: String,
    onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val action = if (remove) "移除账号" else "退出登录"
    KiyoriConfirmDialog(
        title = "$action · $title",
        message = effect + if (remove) "同时删除本机账号记录和备注。" else "账号记录和备注会保留。",
        confirmText = action, dismissText = "取消", destructive = true, onConfirm = onConfirm, onDismiss = onDismiss,
    )
}
