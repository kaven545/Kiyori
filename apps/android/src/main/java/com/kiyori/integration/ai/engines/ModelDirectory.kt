package com.kiyori.integration.ai.engines

import com.kiyori.capability.accounts.AccountModelEntry
import com.kiyori.capability.accounts.ConnectionRegistrationSummary
import com.kiyori.capability.engines.ChoiceKey
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.FundingRef
import com.kiyori.capability.engines.InstanceKey
import com.kiyori.capability.engines.ModelDirectoryPage
import com.kiyori.capability.engines.ModelRow
import com.kiyori.capability.engines.ModelRowGroup
import com.kiyori.capability.engines.ModelRowIconKind
import com.kiyori.capability.engines.ModelRowStatus
import com.kiyori.capability.engines.NextAction
import com.kiyori.capability.engines.RuntimeId
import com.kiyori.capability.engines.RuntimeRegistration
import java.util.Locale

/**
 * Pure input model for building a Kiyori API / local model entry without triggering storage writes
 * (Chapter 03.2 / B02-01..B02-05).
 */
data class KiyoriConfigDirectoryItem(
    val configId: String,
    val configRevision: String,
    val configAlias: String,
    val providerTypeName: String,
    val isLocalModel: Boolean,
    val isCorrupted: Boolean = false,
    val isAvailable: Boolean = true,
    val unavailableReason: String? = null,
    val models: List<KiyoriConfigModelItem>,
)

data class KiyoriConfigModelItem(
    val requestModelId: String,
    val displayName: String,
    val modelIndex: Int,
    val immutablePresetId: String? = null,
    val isFavorite: Boolean = false,
    val lastUsedAtMillis: Long = 0L,
)

/**
 * Pure input model for a verified Codex Official Login model item.
 */
data class CodexManagedDirectoryItem(
    val partitionId: String,
    val grantEpoch: Long,
    val workspaceLabel: String,
    val modelId: String,
    val displayName: String,
    val supportedEfforts: List<String> = emptyList(),
    val supportsPriorityTier: Boolean = false,
    val isFavorite: Boolean = false,
    val lastUsedAtMillis: Long = 0L,
)

/**
 * Pure, deterministic directory builder assembling unified flat [ModelRow] lists per runtime tab
 * (Chapter 03.1 & 03.2):
 * - **Kiyori tab**: offers API / local configs. Only the selected legacy registration can show Plan models.
 * - **Codex tab**: shows Official Login (`codex_managed`) models by default for all new chats.
 *   Legacy `chatgpt_plan` Codex threads appear ONLY as a `LEGACY_COMPAT` row when the current chat
 *   is already bound to one (B03-04 / B03-05).
 * - **DSH tab**: surfaces models ONLY when `sessionProtocolSupported && sessionTransportVerified` (B10-02).
 * - **Antigravity tab**: preview-only, zero executable rows in production (B10-07).
 *
 * Grouping & dedup: CURRENT -> FAVORITES -> RECENT -> AVAILABLE (each ChoiceKey appears at most once).
 */
object ModelDirectoryBuilder {

    fun buildKiyoriDirectory(
        configs: List<KiyoriConfigDirectoryItem>,
        planRegistration: ConnectionRegistrationSummary?,
        planModels: List<AccountModelEntry>,
        planCatalogComplete: Boolean,
        selectedKey: ChoiceKey?,
        favoriteKeys: Set<String> = emptySet(),
        recentOrderByStableId: Map<String, Long> = emptyMap(),
        snapshotVersion: Long = 1L,
        installRev: Long = 1L,
    ): ModelDirectoryPage {
        val instance = RuntimeRegistration.BUILTIN_KIYORI.instanceKey(installRev)
        val rawRows = mutableListOf<Pair<ModelRow, Long>>()

        for (cfg in configs) {
            if (cfg.isCorrupted) {
                val corruptKey = ChoiceKey(
                    engine = EngineId.KIYORI,
                    instance = instance,
                    fundingKind = "existing_config",
                    ownerRef = cfg.configId,
                    providerRef = cfg.providerTypeName,
                    modelId = "__corrupted__",
                )
                rawRows += ModelRow(
                    rowKey = corruptKey,
                    group = ModelRowGroup.NEEDS_REPAIR,
                    title = cfg.configAlias.ifBlank { "损坏的配置" },
                    subtitle = "配置无法读取 · 原数据已保留",
                    iconKind = ModelRowIconKind.WARNING,
                    status = ModelRowStatus.CORRUPTED,
                    isSelected = selectedKey?.stableId == corruptKey.stableId,
                    unavailableReason = "这个模型配置无法读取，原数据仍保留。",
                    remediationAction = NextAction.REVIEW_SELECTION,
                    directoryRevision = snapshotVersion,
                    rawConfigId = cfg.configId,
                ) to 0L
                continue
            }

            for (m in cfg.models) {
                val key = ChoiceKey(
                    engine = EngineId.KIYORI,
                    instance = instance,
                    fundingKind = "existing_config",
                    ownerRef = cfg.configId,
                    providerRef = cfg.providerTypeName,
                    modelId = m.requestModelId,
                    immutablePresetId = m.immutablePresetId,
                )
                val isSelected = selectedKey?.stableId == key.stableId
                val isFav = m.isFavorite || key.stableId in favoriteKeys
                val recentTs = maxOf(m.lastUsedAtMillis, recentOrderByStableId[key.stableId] ?: 0L)
                val subtitle = if (cfg.isLocalModel) {
                    val stateLabel = if (cfg.isAvailable) "已就绪" else (cfg.unavailableReason ?: "未就绪")
                    "本地 · ${cfg.configAlias.ifBlank { stateLabel }}"
                } else {
                    cfg.configAlias.ifBlank { cfg.providerTypeName }
                }
                val row = ModelRow(
                    rowKey = key,
                    group = assignGroup(isSelected, isFav, recentTs > 0L),
                    title = m.displayName.ifBlank { m.requestModelId },
                    subtitle = subtitle,
                    iconKind = if (cfg.isLocalModel) ModelRowIconKind.DEVICE else ModelRowIconKind.CLOUD,
                    status = if (cfg.isAvailable) ModelRowStatus.READY else ModelRowStatus.UNAVAILABLE,
                    costNotice = if (cfg.isLocalModel) "本机推理 · 无接口费用" else "使用配置「${cfg.configAlias}」计费",
                    isSelected = isSelected,
                    isFavorite = isFav,
                    unavailableReason = if (cfg.isAvailable) null else (cfg.unavailableReason ?: "模型暂不可用"),
                    remediationAction = if (cfg.isAvailable) null else NextAction.REVIEW_SELECTION,
                    directoryRevision = snapshotVersion,
                    fundingRef = FundingRef.ExistingConfig(
                        configId = cfg.configId,
                        revision = cfg.configRevision,
                        displayAlias = cfg.configAlias.ifBlank { "Kiyori" },
                    ),
                    rawConfigId = cfg.configId,
                    rawModelIndex = m.modelIndex,
                    rawRequestModelId = m.requestModelId,
                )
                rawRows += row to recentTs
            }
        }

        // Existing subscription threads can inspect their own models. Authorizing an account
        // must never inject that billing route into an unrelated or empty Kiyori conversation.
        val legacy = selectedKey != null && selectedKey.engine == EngineId.KIYORI && selectedKey.fundingKind == "chatgpt_plan"
        if (legacy && planRegistration != null && planRegistration.hasInferenceGrant &&
            selectedKey.ownerRef == planRegistration.connectionId.value
        ) {
            val wsLabel = planRegistration.workspaceLabel?.takeIf { it.isNotBlank() } ?: "个人"
            for (pm in planModels) {
                val key = ChoiceKey(
                    engine = EngineId.KIYORI,
                    instance = instance,
                    fundingKind = "chatgpt_plan",
                    ownerRef = planRegistration.connectionId.value,
                    providerRef = "openai_chatgpt_plan",
                    modelId = pm.slug,
                )
                val isSelected = selectedKey.stableId == key.stableId
                val isFav = key.stableId in favoriteKeys
                val recentTs = recentOrderByStableId[key.stableId] ?: 0L
                val row = ModelRow(
                    rowKey = key,
                    group = assignGroup(isSelected, isFav, recentTs > 0L),
                    title = pm.displayName.ifBlank { pm.slug },
                    subtitle = "ChatGPT 套餐 · $wsLabel",
                    iconKind = ModelRowIconKind.SPARK,
                    status = ModelRowStatus.READY,
                    supportedEfforts = pm.supportedEfforts,
                    supportsPriorityTier = pm.supportsPriorityTier,
                    costNotice = "消耗 ChatGPT 套餐额度 · Kiyori 原生直连",
                    isSelected = isSelected,
                    isFavorite = isFav,
                    directoryRevision = snapshotVersion,
                    fundingRef = FundingRef.ChatGptPlan(
                        registration = planRegistration.connectionId,
                        grantEpoch = planRegistration.grantEpoch,
                        workspaceAlias = wsLabel,
                    ),
                    rawRequestModelId = pm.slug,
                )
                rawRows += row to recentTs
            }
        } else if (selectedKey != null && selectedKey.engine == EngineId.KIYORI && selectedKey.fundingKind == "chatgpt_plan") {
            rawRows += ModelRow(
                rowKey = selectedKey,
                group = ModelRowGroup.NEEDS_REPAIR,
                title = selectedKey.modelId,
                subtitle = "ChatGPT 套餐授权已失效",
                iconKind = ModelRowIconKind.WARNING,
                status = ModelRowStatus.NEEDS_REPAIR,
                isSelected = true,
                unavailableReason = "ChatGPT 套餐授权已失效，请重新授权或选择其他模型。",
                remediationAction = NextAction.REAUTHORIZE_PLAN,
                directoryRevision = snapshotVersion,
            ) to Long.MAX_VALUE
        }

        val sorted = deduplicateAndSort(rawRows)
        val warning = if (legacy && planRegistration?.hasInferenceGrant == true && !planCatalogComplete) {
            "套餐模型清单尚未加载完，可点击刷新重新获取。"
        } else null

        return ModelDirectoryPage(
            engineId = EngineId.KIYORI,
            snapshotVersion = snapshotVersion,
            catalogComplete = !legacy || planCatalogComplete,
            rows = sorted,
            contextSummary = "选择本轮使用的模型",
            warningBanner = warning,
        )
    }

    fun buildCodexDirectory(
        managedModels: List<CodexManagedDirectoryItem>,
        managedWorkspaceLabel: String?,
        catalogComplete: Boolean,
        selectedKey: ChoiceKey?,
        legacyBoundPlanRow: ModelRow? = null,
        favoriteKeys: Set<String> = emptySet(),
        recentOrderByStableId: Map<String, Long> = emptyMap(),
        snapshotVersion: Long = 1L,
        installRev: Long = 1L,
    ): ModelDirectoryPage {
        val instance = RuntimeRegistration.COMPANION_CODEX.instanceKey(installRev)
        val rawRows = mutableListOf<Pair<ModelRow, Long>>()

        // Legacy ChatGPT Plan Codex thread ONLY shown when this conversation is ALREADY bound to it (B03-04/05).
        if (legacyBoundPlanRow != null) {
            rawRows += legacyBoundPlanRow.copy(
                group = ModelRowGroup.LEGACY_COMPAT,
                isSelected = selectedKey?.stableId == legacyBoundPlanRow.rowKey.stableId,
            ) to Long.MAX_VALUE
        }

        for (m in managedModels) {
            val key = ChoiceKey(
                engine = EngineId.CODEX,
                instance = instance,
                fundingKind = "codex_managed",
                ownerRef = m.partitionId,
                providerRef = "openai",
                modelId = m.modelId,
            )
            val isSelected = selectedKey?.stableId == key.stableId
            val isFav = m.isFavorite || key.stableId in favoriteKeys
            val recentTs = maxOf(m.lastUsedAtMillis, recentOrderByStableId[key.stableId] ?: 0L)
            val ws = m.workspaceLabel.ifBlank { managedWorkspaceLabel.orEmpty().ifBlank { "个人" } }
            val status = if (legacyBoundPlanRow != null && !isSelected) {
                ModelRowStatus.BRANCH_REQUIRED
            } else {
                ModelRowStatus.READY
            }
            val row = ModelRow(
                rowKey = key,
                group = assignGroup(isSelected, isFav, recentTs > 0L),
                title = m.displayName.ifBlank { m.modelId },
                subtitle = "官方登录 · $ws",
                iconKind = ModelRowIconKind.CODE,
                status = status,
                supportedEfforts = m.supportedEfforts,
                supportsPriorityTier = m.supportsPriorityTier,
                costNotice = "消耗 Codex 官方登录账号额度",
                isSelected = isSelected,
                isFavorite = isFav,
                directoryRevision = snapshotVersion,
                fundingRef = FundingRef.CodexManaged(
                    partitionId = m.partitionId,
                    grantEpoch = m.grantEpoch,
                    workspaceAlias = ws,
                ),
                rawRequestModelId = m.modelId,
            )
            rawRows += row to recentTs
        }

        val sorted = deduplicateAndSort(rawRows)
        val contextSummary = when {
            legacyBoundPlanRow != null -> "当前会话 · 原套餐连接"
            !managedWorkspaceLabel.isNullOrBlank() -> "$managedWorkspaceLabel · 官方登录"
            managedModels.isNotEmpty() -> "官方登录 · Codex"
            else -> "此设备还没有可用的 Codex 登录"
        }
        val warning = when {
            legacyBoundPlanRow != null -> "此对话沿用原套餐连接。选择官方登录模型会新建分支，原对话保持不变。"
            managedModels.isNotEmpty() && !catalogComplete -> "模型清单尚未加载完，缺失项不代表已下线。"
            else -> null
        }

        return ModelDirectoryPage(
            engineId = EngineId.CODEX,
            snapshotVersion = snapshotVersion,
            catalogComplete = catalogComplete,
            rows = sorted,
            contextSummary = contextSummary,
            warningBanner = warning,
        )
    }

    fun buildDshDirectory(
        hostPaired: Boolean,
        accountSignedIn: Boolean,
        sessionProtocolVerified: Boolean,
        registrationId: String?,
        grantEpoch: Long?,
        availableModels: List<String>,
        selectedKey: ChoiceKey?,
        snapshotVersion: Long = 1L,
        installRev: Long = 1L,
    ): ModelDirectoryPage {
        val instance = RuntimeRegistration.LOCAL_DSH.instanceKey(installRev)
        if (!hostPaired || !accountSignedIn || !sessionProtocolVerified || registrationId.isNullOrBlank() || (grantEpoch ?: 0L) <= 0L) {
            val summary = when {
                !hostPaired -> "尚未连接本机 DSH 服务"
                !accountSignedIn -> "已连接本机服务，DeepSeek 账号未登录"
                else -> "已连接本机服务，尚未验证会话协议"
            }
            return ModelDirectoryPage(
                engineId = EngineId.DEEPSEEK_HARNESS,
                snapshotVersion = snapshotVersion,
                catalogComplete = false,
                rows = emptyList(),
                contextSummary = summary,
                warningBanner = if (hostPaired && !sessionProtocolVerified) {
                    "完成连接后仍需验证选模、事件流和恢复协议，当前不可发送对话。"
                } else null,
            )
        }

        val rows = availableModels.distinct().map { modelId ->
            val key = ChoiceKey(
                engine = EngineId.DEEPSEEK_HARNESS,
                instance = instance,
                fundingKind = "host_account",
                ownerRef = registrationId,
                providerRef = "dsh_gateway",
                modelId = modelId,
            )
            val isSelected = selectedKey?.stableId == key.stableId
            ModelRow(
                rowKey = key,
                group = if (isSelected) ModelRowGroup.CURRENT else ModelRowGroup.AVAILABLE,
                title = modelId,
                subtitle = "本机 DSH · 实验连接",
                iconKind = ModelRowIconKind.HOST,
                status = ModelRowStatus.READY,
                costNotice = "由本机 DSH Host 账号承担调用",
                isSelected = isSelected,
                directoryRevision = snapshotVersion,
                fundingRef = FundingRef.HostAccount(
                    runtime = RuntimeId.LOCAL_DSH_HOST,
                    registration = com.kiyori.capability.accounts.ConnectionId(registrationId),
                    grantEpoch = grantEpoch!!,
                    displayAlias = "DeepSeek Harness",
                ),
                rawRequestModelId = modelId,
            )
        }

        return ModelDirectoryPage(
            engineId = EngineId.DEEPSEEK_HARNESS,
            snapshotVersion = snapshotVersion,
            catalogComplete = true,
            rows = rows.sortedBy { if (it.isSelected) 0 else 1 },
            contextSummary = "本机 DSH · 已验证会话协议",
        )
    }

    fun buildAntigravityDirectory(
        sessionServiceSupported: Boolean,
        signedIn: Boolean,
        catalog: com.kiyori.engine.ipc.antigravity.AntigravityCatalogSnapshot?,
        selectedKey: ChoiceKey?,
        snapshotVersion: Long = 1L,
        installRev: Long = 1L,
    ): ModelDirectoryPage {
        val instance = RuntimeRegistration.COMPANION_ANTIGRAVITY.instanceKey(installRev)
        if (!signedIn || !sessionServiceSupported || catalog == null || catalog.models.isEmpty()) {
            val summary = when {
                !signedIn -> "Google 账号未登录"
                !sessionServiceSupported -> "配套组件仅支持账号检查"
                catalog == null -> "尚未读取可用模型"
                else -> "当前登录未返回可用模型"
            }
            return ModelDirectoryPage(
                engineId = EngineId.ANTIGRAVITY,
                snapshotVersion = snapshotVersion,
                catalogComplete = false,
                rows = emptyList(),
                contextSummary = summary,
                warningBanner = if (signedIn && !sessionServiceSupported) {
                    "此配套组件仅支持账号检查，更新组件后可使用对话功能。"
                } else null,
            )
        }
        val rows = catalog.models.map { m ->
            val effortValues = catalog.levelsFor(m.value).map { it.value }
            val key = ChoiceKey(
                engine = EngineId.ANTIGRAVITY,
                instance = instance,
                fundingKind = "host_account",
                ownerRef = catalog.registrationId,
                providerRef = "antigravity_acp",
                modelId = m.value,
            )
            val isSelected = selectedKey?.stableId == key.stableId
            val subtitle = buildString {
                append("支持文字对话")
                if (effortValues.isNotEmpty()) append(" · 可选思考强度")
                if (!m.groupName.isNullOrBlank()) append(" · ").append(m.groupName)
            }
            ModelRow(
                rowKey = key,
                group = if (isSelected) ModelRowGroup.CURRENT else ModelRowGroup.AVAILABLE,
                title = m.displayName.ifBlank { m.value },
                subtitle = subtitle,
                iconKind = ModelRowIconKind.SPARK,
                status = ModelRowStatus.READY,
                supportedEfforts = effortValues,
                costNotice = "发送时使用当前 Google 账号额度",
                isSelected = isSelected,
                directoryRevision = snapshotVersion,
                fundingRef = FundingRef.HostAccount(
                    runtime = RuntimeId.ACP_ANTIGRAVITY,
                    registration = com.kiyori.capability.accounts.ConnectionId(catalog.registrationId),
                    grantEpoch = catalog.grantEpoch,
                    displayAlias = "Antigravity",
                ),
                rawRequestModelId = m.value,
            )
        }
        return ModelDirectoryPage(
            engineId = EngineId.ANTIGRAVITY,
            snapshotVersion = snapshotVersion,
            catalogComplete = true,
            rows = rows.sortedWith(compareBy<ModelRow> { if (it.isSelected) 0 else 1 }),
            contextSummary = "Google 账号 · 已登录",
        )
    }

    /**
     * Local search inside the active tab: trims leading/trailing whitespace, matches title,
     * request ID, subtitle, and provider using locale-independent lowercasing, while preserving
     * original request model IDs (Chapter 03.2 #6).
     */
    fun filterRows(rows: List<ModelRow>, rawQuery: String): List<ModelRow> {
        val needle = rawQuery.trim().lowercase(Locale.ROOT)
        if (needle.isEmpty()) return rows
        return rows.filter { row ->
            row.title.lowercase(Locale.ROOT).contains(needle) ||
                row.rawRequestModelId.lowercase(Locale.ROOT).contains(needle) ||
                row.subtitle.lowercase(Locale.ROOT).contains(needle) ||
                row.rowKey.providerRef.lowercase(Locale.ROOT).contains(needle)
        }
    }

    /**
     * Snapshot-versioned pagination: if [expectedSnapshotVersion] differs from [page.snapshotVersion],
     * resets cursor to page 0 so stale pages never select the wrong model row (B02-11).
     */
    fun paginate(
        page: ModelDirectoryPage,
        cursor: String?,
        expectedSnapshotVersion: Long?,
        pageSize: Int = 50,
    ): ModelDirectoryPage {
        val safeLimit = pageSize.coerceIn(1, 200)
        val snapshotStale = expectedSnapshotVersion != null && expectedSnapshotVersion != page.snapshotVersion
        val offset = if (snapshotStale || cursor.isNullOrBlank()) {
            0
        } else {
            cursor.removePrefix("v${page.snapshotVersion}:").toIntOrNull()?.coerceAtLeast(0) ?: 0
        }
        val slice = page.rows.drop(offset).take(safeLimit)
        val nextOffset = offset + slice.size
        val hasMore = nextOffset < page.rows.size
        return page.copy(
            rows = slice,
            nextCursor = if (hasMore) "v${page.snapshotVersion}:$nextOffset" else null,
            hasMore = hasMore,
        )
    }

    private fun assignGroup(isSelected: Boolean, isFavorite: Boolean, isRecent: Boolean): ModelRowGroup = when {
        isSelected -> ModelRowGroup.CURRENT
        isFavorite -> ModelRowGroup.FAVORITES
        isRecent -> ModelRowGroup.RECENT
        else -> ModelRowGroup.AVAILABLE
    }

    private fun groupRank(group: ModelRowGroup): Int = when (group) {
        ModelRowGroup.CURRENT -> 0
        ModelRowGroup.NEEDS_REPAIR -> 1
        ModelRowGroup.LEGACY_COMPAT -> 2
        ModelRowGroup.FAVORITES -> 3
        ModelRowGroup.RECENT -> 4
        ModelRowGroup.AVAILABLE -> 5
    }

    private fun deduplicateAndSort(raw: List<Pair<ModelRow, Long>>): List<ModelRow> {
        val seen = LinkedHashMap<String, Pair<ModelRow, Long>>()
        for (pair in raw) {
            val id = pair.first.rowKey.stableId
            val existing = seen[id]
            if (existing == null || groupRank(pair.first.group) < groupRank(existing.first.group)) {
                seen[id] = pair
            }
        }
        return seen.values
            .sortedWith(
                compareBy<Pair<ModelRow, Long>>(
                    { groupRank(it.first.group) },
                    { if (it.first.group == ModelRowGroup.RECENT) -it.second else 0L },
                ),
            )
            .map { it.first }
    }
}
