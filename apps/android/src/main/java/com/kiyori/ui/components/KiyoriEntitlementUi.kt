package com.kiyori.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.capability.entitlement.KiyoriActivationCodeFormatter
import com.kiyori.capability.entitlement.KiyoriEntitlementAccess
import com.kiyori.capability.entitlement.KiyoriEntitlementCatalog
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens

/**
 * 可复用的模块化授权状态胶囊。
 *
 * 任意业务页面均可消费 `KiyoriEntitlementAccess` 渲染一致的语义状态，无需重复定义配色或文案。
 */
@Composable
internal fun KiyoriEntitlementStatusPill(
    access: KiyoriEntitlementAccess,
    modifier: Modifier = Modifier,
) {
    val tokens = rememberKiyoriUiTokens()
    val reducedMotion = rememberKiyoriReducedMotion()
    val status =
        when (access) {
            is KiyoriEntitlementAccess.GrantedOnline ->
                EntitlementBadge("已授权", tokens.colors.successContainer, tokens.colors.success, Icons.Outlined.VerifiedUser)
            is KiyoriEntitlementAccess.GrantedOffline ->
                EntitlementBadge("离线有效", tokens.colors.successContainer, tokens.colors.success, Icons.Outlined.VerifiedUser)
            is KiyoriEntitlementAccess.TransferPending ->
                EntitlementBadge("换绑冷却中", tokens.colors.warningContainer, tokens.colors.warning, Icons.Outlined.Schedule)
            is KiyoriEntitlementAccess.Unconfigured ->
                EntitlementBadge("未配置服务", tokens.colors.subtleSurface, tokens.colors.secondaryText, Icons.Outlined.Lock)
            is KiyoriEntitlementAccess.Locked ->
                when (access.reason) {
                    "license_expired" ->
                        EntitlementBadge("授权已过期", tokens.colors.warningContainer, tokens.colors.warning, Icons.Outlined.Schedule)
                    "signed_out" ->
                        EntitlementBadge("未登录", tokens.colors.subtleSurface, tokens.colors.secondaryText, Icons.Outlined.Lock)
                    else ->
                        EntitlementBadge("需要激活", tokens.colors.accentContainer, MaterialTheme.colorScheme.onPrimaryContainer, Icons.Outlined.Lock)
                }
        }

    AnimatedContent(
        // 退场图标和文字必须沿用旧状态的前景色，不能和新状态交叉配对。
        targetState = status,
        transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
        label = "kiyoriEntitlementPill",
        modifier = modifier,
    ) { (text, bg, content, icon) ->
        Surface(color = bg, shape = KiyoriUiShapes.pill) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = content, modifier = Modifier.size(14.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = content,
                )
            }
        }
    }
}

private data class EntitlementBadge(
    val label: String,
    val container: Color,
    val content: Color,
    val icon: ImageVector,
)

/**
 * 面向所有未来授权模块的统一激活引导底部抽屉。
 *
 * 复用全应用唯一 `KiyoriModalBottomDrawer` 宿主，支持未登录引导、已登录直接兑换激活码、
 * 刷新本机授权票据与直达「设置 → 我的账号」。
 */
@Composable
internal fun KiyoriEntitlementGateSheet(
    access: KiyoriEntitlementAccess,
    serverModuleNames: Map<String, String> = emptyMap(),
    signedIn: Boolean,
    busy: Boolean = false,
    errorMessage: String? = null,
    onRedeemCode: ((String) -> Unit)? = null,
    onRefreshEntitlement: (() -> Unit)? = null,
    onOpenAccountCenter: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val tokens = rememberKiyoriUiTokens()
    val reducedMotion = rememberKiyoriReducedMotion()
    // 草稿仅属于正在激活的模块，不写入可恢复状态，也不跨模块带入。
    var codeInput by remember(access.moduleKey) { mutableStateOf("") }
    var pasteHint by remember(access.moduleKey) { mutableStateOf<String?>(null) }

    val moduleName = KiyoriEntitlementCatalog.resolveDisplayName(access.moduleKey, serverModuleNames)
    val moduleSummary = KiyoriEntitlementCatalog.resolveSummary(access.moduleKey)

    KiyoriModalBottomDrawer(
        onDismissRequest = onDismissRequest,
        confirmDismiss = { !busy },
    ) { dismissDrawer ->
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // 长模块名与大字号下让徽标自然换行，避免先测量徽标后把标题压成一列单字。
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = moduleName,
                        modifier = Modifier.padding(end = 12.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.colors.primaryText,
                    )
                    KiyoriEntitlementStatusPill(access = access)
                }
                Text(
                    text = moduleSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.secondaryText,
                )
            }

            Surface(
                color = tokens.colors.subtleSurface,
                shape = KiyoriUiShapes.card,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = entitlementReasonTitle(access),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        color = tokens.colors.primaryText,
                    )
                    Text(
                        text = entitlementReasonDetail(access),
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.secondaryText,
                    )
                }
            }

            AnimatedVisibility(
                visible = !errorMessage.isNullOrBlank(),
                enter = KiyoriMotion.panelEnter(reducedMotion),
                exit = KiyoriMotion.panelExit(reducedMotion),
            ) {
                Surface(
                    color = tokens.colors.errorContainer,
                    shape = KiyoriUiShapes.control,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }

            if (signedIn && onRedeemCode != null && access !is KiyoriEntitlementAccess.Unconfigured) {
                val detected = stringResource(R.string.kiyori_account_redeem_paste_detected)
                val unrecognized = stringResource(R.string.kiyori_account_redeem_paste_unrecognized)
                KiyoriActivationCodeField(
                    value = codeInput,
                    onValueChange = {
                        codeInput = it
                        pasteHint = null
                    },
                    label = "输入激活码",
                    placeholder = "例如 KIYORI-XXXXX-XXXXX-XXXXX-XXXXX-XXXXXX",
                    pasteContentDescription = stringResource(R.string.kiyori_account_redeem_smart_paste),
                    enabled = !busy,
                    supportingText = pasteHint ?: stringResource(R.string.kiyori_account_redeem_paste_hint),
                    onDone = {
                        if (!busy && KiyoriActivationCodeFormatter.isValidFormat(codeInput)) {
                            onRedeemCode(codeInput)
                        }
                    },
                    onPasteResult = { found ->
                        pasteHint = if (found) detected else unrecognized
                    },
                )
                Button(
                    onClick = { onRedeemCode(codeInput) },
                    enabled = !busy && KiyoriActivationCodeFormatter.isValidFormat(codeInput),
                    modifier = Modifier.fillMaxWidth().heightIn(min = tokens.touchTarget),
                    shape = KiyoriUiShapes.control,
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("立即激活并解锁模块", textAlign = TextAlign.Center)
                }
            }

            val minActionWidth = with(LocalDensity.current) {
                MaterialTheme.typography.labelLarge.fontSize.toDp() * 6 + 48.dp
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (signedIn && onRefreshEntitlement != null) {
                    FilledTonalButton(
                        onClick = onRefreshEntitlement,
                        enabled = !busy,
                        modifier = Modifier.weight(1f).widthIn(min = minActionWidth).heightIn(min = tokens.touchTarget),
                        shape = KiyoriUiShapes.control,
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("刷新授权", textAlign = TextAlign.Center)
                    }
                }
                OutlinedButton(
                    onClick = {
                        dismissDrawer()
                        onOpenAccountCenter()
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f).widthIn(min = minActionWidth).heightIn(min = tokens.touchTarget),
                    shape = KiyoriUiShapes.control,
                ) {
                    Text(if (signedIn) "前往我的账号" else "登录 / 注册账号", textAlign = TextAlign.Center)
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

private fun entitlementReasonTitle(access: KiyoriEntitlementAccess): String =
    when (access) {
        is KiyoriEntitlementAccess.GrantedOnline,
        is KiyoriEntitlementAccess.GrantedOffline -> "当前设备已获得模块授权"
        is KiyoriEntitlementAccess.TransferPending -> "设备换绑冷却等待中"
        is KiyoriEntitlementAccess.Unconfigured -> "当前构建未启用在线账号服务"
        is KiyoriEntitlementAccess.Locked ->
            when (access.reason) {
                "signed_out" -> "请先登录 Kiyori 账号"
                "license_expired" -> "授权或离线票据已到期"
                "device_revoked", "device_key_missing" -> "本机硬件密钥凭证已失效"
                "account_blocked" -> "当前账号状态受限"
                else -> "当前账号尚未解锁该模块"
            }
    }

private fun entitlementReasonDetail(access: KiyoriEntitlementAccess): String =
    when (access) {
        is KiyoriEntitlementAccess.GrantedOnline -> "在线校验通过，可直接使用该模块全部能力。"
        is KiyoriEntitlementAccess.GrantedOffline -> "已通过本机硬件密钥与离线票据校验，可在有效期内离线使用。"
        is KiyoriEntitlementAccess.TransferPending ->
            if (!access.availableAtIso.isNullOrBlank()) {
                "旧设备离线票据将于 ${access.availableAtIso} 后失效，届时点击「刷新授权」即可在本机生效。"
            } else {
                "旧设备离线票据尚未到期，请稍后刷新授权以完成本机接管。"
            }
        is KiyoriEntitlementAccess.Unconfigured -> "此构建未配置账号服务地址与签名公钥，仍可浏览本机已有数据。"
        is KiyoriEntitlementAccess.Locked ->
            when (access.reason) {
                "signed_out" -> "登录 Kiyori 账号后即可同步已购买的套餐授权，或在此直接输入激活码解锁。"
                "license_expired" -> "请联网点击「刷新授权」续签本机票据，或兑换新的激活码延长授权。"
                "device_revoked", "device_key_missing" -> "请前往「设置 → 我的账号」重新登录以登记本机 P-256 硬件密钥，并换绑已有授权。"
                "account_blocked" -> "请联系服务管理员核查账号状态。"
                else -> "如你已获得激活码，可直接粘贴兑换；如已在其他设备激活，可前往「我的账号 → 授权详情」换绑到本机。"
            }
    }
