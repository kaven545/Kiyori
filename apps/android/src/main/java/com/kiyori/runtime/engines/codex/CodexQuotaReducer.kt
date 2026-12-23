package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.QuotaKey
import kotlinx.serialization.Serializable
import org.json.JSONObject

/**
 * Single rate-limit window with independent observation timestamps so sparse pushes never
 * artificially renew untouched windows (S13 / §3.4).
 */
@Serializable
data class CodexQuotaWindow(
    val usedPercent: Double?,
    val windowDurationMins: Long?,
    val resetsAtEpochSeconds: Long?,
    val observedAtWallMillis: Long = 0L,
    val observedAtMonoMillis: Long = 0L,
) {
    val isValidPercent: Boolean
        get() = usedPercent != null && usedPercent.isFinite() && usedPercent in 0.0..100.0

    val hasAbnormalPercent: Boolean
        get() = usedPercent != null && (!usedPercent.isFinite() || usedPercent < 0.0 || usedPercent > 100.0)
}

@Serializable
data class CodexQuotaBucket(
    val limitId: String,
    val primary: CodexQuotaWindow? = null,
    val secondary: CodexQuotaWindow? = null,
    val ordinaryUsageAllowed: Boolean? = null,
    val observedAtWallMillis: Long = 0L,
    val observedAtMonoMillis: Long = 0L,
)

/**
 * Authoritative per-source quota view owned exclusively by [com.kiyori.data.engines.CodexQuotaRepository].
 * Never reused across funding kinds, partitions, grantEpochs, or restoreGenerations.
 */
@Serializable
data class CodexQuotaView(
    val key: QuotaKey,
    val primaryLimitId: String? = null,
    val primary: CodexQuotaWindow? = null,
    val secondary: CodexQuotaWindow? = null,
    val ordinaryUsageAllowed: Boolean? = null,
    val planType: String? = null,
    val creditsBalance: String? = null,
    val creditsUnlimited: Boolean = false,
    val spendControlReached: Boolean? = null,
    val independentResetCount: Int? = null,
    val bucketsByLimitId: Map<String, CodexQuotaBucket> = emptyMap(),
    val version: Long = 1L,
    val observedAtWallMillis: Long = 0L,
    val observedAtMonoMillis: Long = 0L,
    val isFromDiskRestore: Boolean = false,
    val rootBucketConflictDetected: Boolean = false,
    val needsRefreshForUnattributedPush: Boolean = false,
) {
    /** Earliest positive resetsAt across all windows in this view (epoch seconds), if any. */
    fun earliestResetsAtEpochSeconds(): Long? {
        val candidates = mutableListOf<Long>()
        primary?.resetsAtEpochSeconds?.takeIf { it > 0L }?.let { candidates += it }
        secondary?.resetsAtEpochSeconds?.takeIf { it > 0L }?.let { candidates += it }
        bucketsByLimitId.values.forEach { b ->
            b.primary?.resetsAtEpochSeconds?.takeIf { it > 0L }?.let { candidates += it }
            b.secondary?.resetsAtEpochSeconds?.takeIf { it > 0L }?.let { candidates += it }
        }
        return candidates.minOrNull()
    }
}

/**
 * Parsed result of a full `account/rateLimits/read` payload before binding to a [QuotaKey].
 */
sealed interface FullQuotaParseResult {
    data class Success(
        val primaryLimitId: String?,
        val primary: CodexQuotaWindow?,
        val secondary: CodexQuotaWindow?,
        val ordinaryUsageAllowed: Boolean?,
        val planType: String?,
        val creditsBalance: String?,
        val creditsUnlimited: Boolean,
        val spendControlReached: Boolean?,
        val independentResetCount: Int?,
        val bucketsByLimitId: Map<String, CodexQuotaBucket>,
        val rootBucketConflictDetected: Boolean,
        val observedAtWallMillis: Long,
        val observedAtMonoMillis: Long,
    ) : FullQuotaParseResult

    data class ProtocolError(val code: String) : FullQuotaParseResult
}

/**
 * Parsed result of a sparse `account/rateLimits/updated` (or legacy token_count rateLimits) push.
 * Tracks presence explicitly so absent/null fields NEVER erase existing values or permissions (S13).
 */
data class SparseQuotaUpdate(
    val limitId: String?,
    val primary: CodexQuotaWindow? = null,
    val secondary: CodexQuotaWindow? = null,
    val ordinaryUsageAllowed: Boolean? = null,
    val planType: String? = null,
    val creditsBalance: String? = null,
    val creditsUnlimited: Boolean? = null,
    val spendControlReached: Boolean? = null,
    val independentResetCount: Int? = null,
    val bucketsByLimitId: Map<String, CodexQuotaBucket> = emptyMap(),
    val observedAtWallMillis: Long,
    val observedAtMonoMillis: Long,
) {
    val hasAnyQuotaData: Boolean
        get() = primary != null ||
            secondary != null ||
            ordinaryUsageAllowed != null ||
            planType != null ||
            creditsBalance != null ||
            creditsUnlimited != null ||
            spendControlReached != null ||
            independentResetCount != null ||
            bucketsByLimitId.isNotEmpty()
}

/**
 * Pure protocol parser, sparse-push merger, in-flight version reconciler, and monotonic TTL clock
 * evaluator for Codex v2 rate limits (§3.4 / S13 / Q07 / Q10 / Q12).
 */
object CodexQuotaReducer {
    const val DEFAULT_FRESHNESS_TTL_MS: Long = 120_000L

    fun parseFullRead(
        response: JSONObject,
        nowWallMillis: Long,
        nowMonoMillis: Long,
    ): FullQuotaParseResult {
        val rootObj = response.optJSONObject("rateLimits")
            ?: response.optJSONObject("rate_limits")
        val mapObj = response.optJSONObject("rateLimitsByLimitId")
            ?: response.optJSONObject("rate_limits_by_limit_id")
            ?: rootObj?.optJSONObject("rateLimitsByLimitId")
            ?: rootObj?.optJSONObject("rate_limits_by_limit_id")

        val hasTopLevelFields = response.has("ordinaryUsageAllowed") ||
            response.has("ordinary_usage_allowed") ||
            response.has("credits") ||
            response.has("primary") ||
            response.has("secondary")
        if (rootObj == null && mapObj == null && !hasTopLevelFields) {
            return FullQuotaParseResult.ProtocolError("QUOTA_PROTOCOL_EMPTY_PAYLOAD")
        }

        val effectiveRoot = rootObj ?: response
        val rootLimitId = optNonBlankString(effectiveRoot, "limitId", "limit_id")
        val rootPrimary = parseWindow(effectiveRoot.optJSONObject("primary"), nowWallMillis, nowMonoMillis)
        val rootSecondary = parseWindow(effectiveRoot.optJSONObject("secondary"), nowWallMillis, nowMonoMillis)

        val buckets = LinkedHashMap<String, CodexQuotaBucket>()
        var rootBucketConflict = false

        if (mapObj != null) {
            val keys = mapObj.keys()
            while (keys.hasNext()) {
                val mapKey = keys.next()
                val bObj = mapObj.optJSONObject(mapKey) ?: continue
                val id = optNonBlankString(bObj, "limitId", "limit_id") ?: mapKey
                val bucket = CodexQuotaBucket(
                    limitId = id,
                    primary = parseWindow(bObj.optJSONObject("primary"), nowWallMillis, nowMonoMillis),
                    secondary = parseWindow(bObj.optJSONObject("secondary"), nowWallMillis, nowMonoMillis),
                    ordinaryUsageAllowed = parseTriStateBool(bObj, "ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed"),
                    observedAtWallMillis = nowWallMillis,
                    observedAtMonoMillis = nowMonoMillis,
                )
                if (rootLimitId != null && id == rootLimitId) {
                    // Deduplicate root view vs rateLimitsByLimitId; flag conflict if numeric values disagree.
                    if (windowsConflict(rootPrimary, bucket.primary) || windowsConflict(rootSecondary, bucket.secondary)) {
                        rootBucketConflict = true
                    }
                    // Keep root view separate from secondary specialty buckets when IDs match.
                    continue
                }
                buckets[id] = bucket
            }
        }

        val creditsObj = effectiveRoot.optJSONObject("credits") ?: response.optJSONObject("credits")
        val creditsUnlimited = creditsObj?.let { parseTriStateBool(it, "unlimited") } == true
        val creditsBalance = creditsObj?.let { optNonBlankString(it, "balance") }
            ?: if (creditsUnlimited) "unlimited" else null

        val ordinaryAllowed = parseTriStateBool(response, "ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed")
            ?: parseTriStateBool(effectiveRoot, "ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed")
        val spendControl = parseTriStateBool(response, "spendControlReached", "spend_control_reached")
            ?: parseTriStateBool(effectiveRoot, "spendControlReached", "spend_control_reached")
        val resetCount = optNonNegativeInt(response, "independentResetCount", "independent_reset_count", "resetsRemaining", "resets_remaining")
            ?: optNonNegativeInt(effectiveRoot, "independentResetCount", "independent_reset_count", "resetsRemaining", "resets_remaining")
        val planType = optNonBlankString(effectiveRoot, "planType", "plan_type")
            ?: optNonBlankString(response, "planType", "plan_type")

        val hasAnyMeaningful = rootPrimary != null ||
            rootSecondary != null ||
            buckets.isNotEmpty() ||
            ordinaryAllowed != null ||
            creditsBalance != null ||
            creditsUnlimited ||
            spendControl != null ||
            resetCount != null
        if (!hasAnyMeaningful) {
            return FullQuotaParseResult.ProtocolError("QUOTA_PROTOCOL_UNRECOGNIZED_SHAPE")
        }

        // Never promote the first specialty bucket into the main primary/secondary slots when root is absent.
        return FullQuotaParseResult.Success(
            primaryLimitId = rootLimitId,
            primary = rootPrimary,
            secondary = rootSecondary,
            ordinaryUsageAllowed = ordinaryAllowed,
            planType = planType,
            creditsBalance = creditsBalance,
            creditsUnlimited = creditsUnlimited,
            spendControlReached = spendControl,
            independentResetCount = resetCount,
            bucketsByLimitId = buckets,
            rootBucketConflictDetected = rootBucketConflict,
            observedAtWallMillis = nowWallMillis,
            observedAtMonoMillis = nowMonoMillis,
        )
    }

    /**
     * Parses a sparse `account/rateLimits/updated` notification (or legacy `token_count` carrying
     * an explicit `rateLimits` / `rate_limits` sub-object). Returns null when the payload carries
     * no quota fields (e.g. token_count containing only token statistics).
     */
    fun parseSparsePush(
        params: JSONObject,
        nowWallMillis: Long,
        nowMonoMillis: Long,
        isLegacyTokenCount: Boolean = false,
    ): SparseQuotaUpdate? {
        val payload = params.optJSONObject("msg") ?: params
        val hasExplicitRateLimits = payload.has("rateLimits") || payload.has("rate_limits") ||
            payload.has("rateLimitsByLimitId") || payload.has("rate_limits_by_limit_id")
        if (isLegacyTokenCount && !hasExplicitRateLimits) {
            // Token counts alone MUST NOT mutate quota state.
            return null
        }

        val root = payload.optJSONObject("rateLimits")
            ?: payload.optJSONObject("rate_limits")
            ?: payload

        val limitId = optNonBlankString(root, "limitId", "limit_id")
        val primary = parseWindow(root.optJSONObject("primary"), nowWallMillis, nowMonoMillis)
        val secondary = parseWindow(root.optJSONObject("secondary"), nowWallMillis, nowMonoMillis)
        val ordinaryAllowed = parseTriStateBool(payload, "ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed")
            ?: parseTriStateBool(root, "ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed")
        val planType = optNonBlankString(root, "planType", "plan_type")
            ?: optNonBlankString(payload, "planType", "plan_type")
        val creditsObj = root.optJSONObject("credits") ?: payload.optJSONObject("credits")
        val creditsUnlimited = creditsObj?.let { parseTriStateBool(it, "unlimited") }
        val creditsBalance = creditsObj?.let { optNonBlankString(it, "balance") }
        val spendControl = parseTriStateBool(payload, "spendControlReached", "spend_control_reached")
            ?: parseTriStateBool(root, "spendControlReached", "spend_control_reached")
        val resetCount = optNonNegativeInt(payload, "independentResetCount", "independent_reset_count", "resetsRemaining", "resets_remaining")
            ?: optNonNegativeInt(root, "independentResetCount", "independent_reset_count", "resetsRemaining", "resets_remaining")

        val buckets = LinkedHashMap<String, CodexQuotaBucket>()
        val mapObj = payload.optJSONObject("rateLimitsByLimitId")
            ?: payload.optJSONObject("rate_limits_by_limit_id")
            ?: root.optJSONObject("rateLimitsByLimitId")
            ?: root.optJSONObject("rate_limits_by_limit_id")
        if (mapObj != null) {
            val keys = mapObj.keys()
            while (keys.hasNext()) {
                val mapKey = keys.next()
                val bObj = mapObj.optJSONObject(mapKey) ?: continue
                val id = optNonBlankString(bObj, "limitId", "limit_id") ?: mapKey
                buckets[id] = CodexQuotaBucket(
                    limitId = id,
                    primary = parseWindow(bObj.optJSONObject("primary"), nowWallMillis, nowMonoMillis),
                    secondary = parseWindow(bObj.optJSONObject("secondary"), nowWallMillis, nowMonoMillis),
                    ordinaryUsageAllowed = parseTriStateBool(bObj, "ordinaryUsageAllowed", "ordinary_usage_allowed", "allowed"),
                    observedAtWallMillis = nowWallMillis,
                    observedAtMonoMillis = nowMonoMillis,
                )
            }
        }

        val update = SparseQuotaUpdate(
            limitId = limitId,
            primary = primary,
            secondary = secondary,
            ordinaryUsageAllowed = ordinaryAllowed,
            planType = planType,
            creditsBalance = creditsBalance,
            creditsUnlimited = creditsUnlimited,
            spendControlReached = spendControl,
            independentResetCount = resetCount,
            bucketsByLimitId = buckets,
            observedAtWallMillis = nowWallMillis,
            observedAtMonoMillis = nowMonoMillis,
        )
        return update.takeIf { it.hasAnyQuotaData }
    }

    fun toView(
        key: QuotaKey,
        full: FullQuotaParseResult.Success,
        version: Long = 1L,
    ): CodexQuotaView = CodexQuotaView(
        key = key,
        primaryLimitId = full.primaryLimitId,
        primary = full.primary,
        secondary = full.secondary,
        ordinaryUsageAllowed = full.ordinaryUsageAllowed,
        planType = full.planType,
        creditsBalance = full.creditsBalance,
        creditsUnlimited = full.creditsUnlimited,
        spendControlReached = full.spendControlReached,
        independentResetCount = full.independentResetCount,
        bucketsByLimitId = full.bucketsByLimitId,
        version = version,
        observedAtWallMillis = full.observedAtWallMillis,
        observedAtMonoMillis = full.observedAtMonoMillis,
        isFromDiskRestore = false,
        rootBucketConflictDetected = full.rootBucketConflictDetected,
        needsRefreshForUnattributedPush = false,
    )

    /**
     * Merges a sparse push notification into an existing per-source view (or initializes one if none
     * existed yet).
     *
     * Rules (§3.4 #2 / Q07):
     * - If the push targets a specialty `limitId` that differs from `existing.primaryLimitId` (or is
     *   not the main bucket when `existing.primaryLimitId != null`), merge into `bucketsByLimitId[id]`
     *   and NEVER overwrite `existing.primary` or `existing.secondary`!
     * - Absent/null fields in `update` NEVER erase existing `ordinaryUsageAllowed`, `planType`,
     *   `creditsBalance`, or untouched window timestamps.
     * - If `update.limitId == null` and `existing` already has multiple buckets with ambiguous
     *   attribution, mark `needsRefreshForUnattributedPush = true` without corrupting main slots.
     */
    fun mergeSparsePush(
        key: QuotaKey,
        existing: CodexQuotaView?,
        update: SparseQuotaUpdate,
    ): CodexQuotaView {
        if (!update.hasAnyQuotaData) {
            return existing ?: CodexQuotaView(
                key = key,
                version = 1L,
                observedAtWallMillis = update.observedAtWallMillis,
                observedAtMonoMillis = update.observedAtMonoMillis,
            )
        }

        val nextVersion = (existing?.version ?: 0L) + 1L
        val mergedBuckets = LinkedHashMap<String, CodexQuotaBucket>(existing?.bucketsByLimitId.orEmpty())

        // Merge any explicit map buckets first.
        update.bucketsByLimitId.forEach { (id, incoming) ->
            mergedBuckets[id] = mergeBucket(mergedBuckets[id], incoming)
        }

        val incomingId = update.limitId
        var nextPrimaryLimitId = existing?.primaryLimitId
        var nextPrimary = existing?.primary
        var nextSecondary = existing?.secondary
        var unattributed = existing?.needsRefreshForUnattributedPush ?: false

        val hasWindowPayload = update.primary != null || update.secondary != null
        if (hasWindowPayload) {
            when {
                // Case 1: Explicit limitId matching existing primaryLimitId -> update main bucket windows.
                incomingId != null && existing?.primaryLimitId != null && incomingId == existing.primaryLimitId -> {
                    nextPrimary = mergeWindow(existing.primary, update.primary)
                    nextSecondary = mergeWindow(existing.secondary, update.secondary)
                }
                // Case 2: Explicit limitId matching an existing specialty bucket OR differing from primaryLimitId
                // OR primaryLimitId is absent and limitId is clearly a specialty bucket (not "codex"/"default").
                incomingId != null && (
                    (existing?.primaryLimitId != null && incomingId != existing.primaryLimitId) ||
                        incomingId in mergedBuckets ||
                        (existing?.primaryLimitId == null && incomingId != "codex" && incomingId != "default")
                    ) -> {
                    val prevBucket = mergedBuckets[incomingId]
                    val incomingBucket = CodexQuotaBucket(
                        limitId = incomingId,
                        primary = update.primary,
                        secondary = update.secondary,
                        ordinaryUsageAllowed = update.ordinaryUsageAllowed,
                        observedAtWallMillis = update.observedAtWallMillis,
                        observedAtMonoMillis = update.observedAtMonoMillis,
                    )
                    mergedBuckets[incomingId] = mergeBucket(prevBucket, incomingBucket)
                }
                // Case 3: Explicit main limitId ("codex"/"default") on empty/initial view -> populate main windows.
                incomingId != null -> {
                    nextPrimaryLimitId = incomingId
                    nextPrimary = mergeWindow(existing?.primary, update.primary)
                    nextSecondary = mergeWindow(existing?.secondary, update.secondary)
                }
                // Case 4: Missing limitId. Only safe if no ambiguity exists; otherwise mark refresh needed.
                existing == null || existing.bucketsByLimitId.isEmpty() -> {
                    nextPrimary = mergeWindow(existing?.primary, update.primary)
                    nextSecondary = mergeWindow(existing?.secondary, update.secondary)
                    unattributed = true
                }
                else -> {
                    unattributed = true
                }
            }
        }

        // Only update top-level ordinaryUsageAllowed if this push wasn't purely a specialty bucket without top-level change
        // OR if update.ordinaryUsageAllowed is explicitly non-null.
        val nextOrdinaryAllowed = update.ordinaryUsageAllowed ?: existing?.ordinaryUsageAllowed
        val nextPlanType = update.planType ?: existing?.planType
        val nextCreditsBalance = update.creditsBalance ?: existing?.creditsBalance
        val nextCreditsUnlimited = update.creditsUnlimited ?: (existing?.creditsUnlimited ?: false)
        val nextSpendControl = update.spendControlReached ?: existing?.spendControlReached
        val nextResetCount = update.independentResetCount ?: existing?.independentResetCount

        // Do NOT bump overall snapshot freshness timestamp if only a specialty bucket updated while main remained old:
        // preserve existing top-level observed time when main wasn't touched, or use max if main/top-level was touched.
        val mainOrGlobalTouched = (incomingId == null || incomingId == nextPrimaryLimitId) ||
            update.ordinaryUsageAllowed != null ||
            update.creditsBalance != null ||
            update.spendControlReached != null ||
            existing == null
        val wallTs = if (mainOrGlobalTouched) update.observedAtWallMillis else existing.observedAtWallMillis
        val monoTs = if (mainOrGlobalTouched) update.observedAtMonoMillis else existing.observedAtMonoMillis

        return CodexQuotaView(
            key = key,
            primaryLimitId = nextPrimaryLimitId,
            primary = nextPrimary,
            secondary = nextSecondary,
            ordinaryUsageAllowed = nextOrdinaryAllowed,
            planType = nextPlanType,
            creditsBalance = nextCreditsBalance,
            creditsUnlimited = nextCreditsUnlimited,
            spendControlReached = nextSpendControl,
            independentResetCount = nextResetCount,
            bucketsByLimitId = mergedBuckets,
            version = nextVersion,
            observedAtWallMillis = wallTs,
            observedAtMonoMillis = monoTs,
            isFromDiskRestore = false,
            rootBucketConflictDetected = existing?.rootBucketConflictDetected ?: false,
            needsRefreshForUnattributedPush = unattributed,
        )
    }

    /**
     * Reconciles a full read response that completed AFTER one or more sparse pushes arrived while
     * the read was in flight (`current.version > baseVersionAtReadStart`, §3.4 #3 / Q07).
     *
     * Preserves every window/bucket touched by a newer push (higher `observedAtMonoMillis`), while
     * filling untouched fields from the full read response.
     */
    fun reconcileFullReadWithNewerPush(
        key: QuotaKey,
        baseVersionAtReadStart: Long,
        current: CodexQuotaView?,
        incomingFull: FullQuotaParseResult.Success,
    ): CodexQuotaView {
        if (current == null || current.version <= baseVersionAtReadStart) {
            return toView(key, incomingFull, version = (current?.version ?: 0L) + 1L)
        }
        // A newer sparse push arrived while full read was in flight: keep newer per-window/per-bucket data.
        val nextVersion = current.version + 1L
        val mergedPrimary = pickNewerWindow(current.primary, incomingFull.primary)
        val mergedSecondary = pickNewerWindow(current.secondary, incomingFull.secondary)
        val mergedBuckets = LinkedHashMap<String, CodexQuotaBucket>()
        // Start with incoming full buckets, then overlay any current bucket that was observed later.
        incomingFull.bucketsByLimitId.forEach { (id, fullBucket) ->
            val curBucket = current.bucketsByLimitId[id]
            mergedBuckets[id] = if (curBucket != null && curBucket.observedAtMonoMillis > fullBucket.observedAtMonoMillis) {
                CodexQuotaBucket(
                    limitId = id,
                    primary = pickNewerWindow(curBucket.primary, fullBucket.primary),
                    secondary = pickNewerWindow(curBucket.secondary, fullBucket.secondary),
                    ordinaryUsageAllowed = curBucket.ordinaryUsageAllowed ?: fullBucket.ordinaryUsageAllowed,
                    observedAtWallMillis = maxOf(curBucket.observedAtWallMillis, fullBucket.observedAtWallMillis),
                    observedAtMonoMillis = maxOf(curBucket.observedAtMonoMillis, fullBucket.observedAtMonoMillis),
                )
            } else {
                fullBucket
            }
        }
        // Preserve any specialty buckets pushed in flight that weren't in the older full snapshot.
        current.bucketsByLimitId.forEach { (id, curBucket) ->
            if (id !in mergedBuckets && curBucket.observedAtMonoMillis >= incomingFull.observedAtMonoMillis) {
                mergedBuckets[id] = curBucket
            }
        }
        return CodexQuotaView(
            key = key,
            primaryLimitId = incomingFull.primaryLimitId ?: current.primaryLimitId,
            primary = mergedPrimary,
            secondary = mergedSecondary,
            ordinaryUsageAllowed = if (current.observedAtMonoMillis > incomingFull.observedAtMonoMillis && current.ordinaryUsageAllowed != null) {
                current.ordinaryUsageAllowed
            } else {
                incomingFull.ordinaryUsageAllowed ?: current.ordinaryUsageAllowed
            },
            planType = incomingFull.planType ?: current.planType,
            creditsBalance = incomingFull.creditsBalance ?: current.creditsBalance,
            creditsUnlimited = incomingFull.creditsUnlimited || current.creditsUnlimited,
            spendControlReached = incomingFull.spendControlReached ?: current.spendControlReached,
            independentResetCount = incomingFull.independentResetCount ?: current.independentResetCount,
            bucketsByLimitId = mergedBuckets,
            version = nextVersion,
            observedAtWallMillis = maxOf(current.observedAtWallMillis, incomingFull.observedAtWallMillis),
            observedAtMonoMillis = maxOf(current.observedAtMonoMillis, incomingFull.observedAtMonoMillis),
            isFromDiskRestore = false,
            rootBucketConflictDetected = incomingFull.rootBucketConflictDetected,
            needsRefreshForUnattributedPush = false,
        )
    }

    /**
     * Evaluates whether a cached snapshot is still fresh using monotonic TTL, reset-boundary
     * checks, and wall-clock rollback detection (§3.4 #6 / Q10).
     *
     * Rules:
     * - Disk-restored snapshots after process restart are NEVER fresh (`isFromDiskRestore == true`).
     * - Wall-clock rollback (`nowWallMillis < observedAtWallMillis`) invalidates freshness immediately.
     * - Crossing ANY window's `resetsAtEpochSeconds` invalidates freshness immediately.
     * - Strictly `< ttlMillis` on monotonic elapsed time (`119_999ms` fresh, `120_000ms` stale).
     */
    fun isFresh(
        view: CodexQuotaView,
        nowMonoMillis: Long,
        nowWallMillis: Long,
        ttlMillis: Long = DEFAULT_FRESHNESS_TTL_MS,
    ): Boolean {
        if (view.isFromDiskRestore) return false
        if (view.needsRefreshForUnattributedPush || view.rootBucketConflictDetected) return false
        if (view.observedAtWallMillis <= 0L || view.observedAtMonoMillis <= 0L) return false
        if (nowWallMillis < view.observedAtWallMillis) return false // Wall-clock rollback
        val elapsed = nowMonoMillis - view.observedAtMonoMillis
        if (elapsed < 0L || elapsed >= ttlMillis) return false
        val earliestResetSec = view.earliestResetsAtEpochSeconds()
        if (earliestResetSec != null && nowWallMillis >= earliestResetSec * 1000L) {
            return false
        }
        return true
    }

    /** Coalesces two pending sparse updates for the same key without losing fields from either. */
    fun coalesceSparseUpdates(older: SparseQuotaUpdate, newer: SparseQuotaUpdate): SparseQuotaUpdate {
        val mergedBuckets = LinkedHashMap<String, CodexQuotaBucket>(older.bucketsByLimitId)
        newer.bucketsByLimitId.forEach { (id, b) ->
            mergedBuckets[id] = mergeBucket(mergedBuckets[id], b)
        }
        // If older targeted a distinct limitId from newer, preserve older as a bucket entry.
        val sameTarget = older.limitId == newer.limitId
        if (!sameTarget && older.limitId != null && (older.primary != null || older.secondary != null)) {
            mergedBuckets[older.limitId] = mergeBucket(
                mergedBuckets[older.limitId],
                CodexQuotaBucket(
                    limitId = older.limitId,
                    primary = older.primary,
                    secondary = older.secondary,
                    ordinaryUsageAllowed = older.ordinaryUsageAllowed,
                    observedAtWallMillis = older.observedAtWallMillis,
                    observedAtMonoMillis = older.observedAtMonoMillis,
                ),
            )
        }
        return SparseQuotaUpdate(
            limitId = newer.limitId ?: older.limitId,
            primary = if (sameTarget) mergeWindow(older.primary, newer.primary) else (newer.primary ?: older.primary),
            secondary = if (sameTarget) mergeWindow(older.secondary, newer.secondary) else (newer.secondary ?: older.secondary),
            ordinaryUsageAllowed = newer.ordinaryUsageAllowed ?: older.ordinaryUsageAllowed,
            planType = newer.planType ?: older.planType,
            creditsBalance = newer.creditsBalance ?: older.creditsBalance,
            creditsUnlimited = newer.creditsUnlimited ?: older.creditsUnlimited,
            spendControlReached = newer.spendControlReached ?: older.spendControlReached,
            independentResetCount = newer.independentResetCount ?: older.independentResetCount,
            bucketsByLimitId = mergedBuckets,
            observedAtWallMillis = maxOf(older.observedAtWallMillis, newer.observedAtWallMillis),
            observedAtMonoMillis = maxOf(older.observedAtMonoMillis, newer.observedAtMonoMillis),
        )
    }

    private fun mergeWindow(prev: CodexQuotaWindow?, incoming: CodexQuotaWindow?): CodexQuotaWindow? {
        if (incoming == null) return prev
        if (prev == null) return incoming
        return CodexQuotaWindow(
            usedPercent = incoming.usedPercent ?: prev.usedPercent,
            windowDurationMins = incoming.windowDurationMins ?: prev.windowDurationMins,
            resetsAtEpochSeconds = incoming.resetsAtEpochSeconds ?: prev.resetsAtEpochSeconds,
            observedAtWallMillis = maxOf(prev.observedAtWallMillis, incoming.observedAtWallMillis),
            observedAtMonoMillis = maxOf(prev.observedAtMonoMillis, incoming.observedAtMonoMillis),
        )
    }

    private fun mergeBucket(prev: CodexQuotaBucket?, incoming: CodexQuotaBucket): CodexQuotaBucket {
        if (prev == null) return incoming
        return CodexQuotaBucket(
            limitId = incoming.limitId,
            primary = mergeWindow(prev.primary, incoming.primary),
            secondary = mergeWindow(prev.secondary, incoming.secondary),
            ordinaryUsageAllowed = incoming.ordinaryUsageAllowed ?: prev.ordinaryUsageAllowed,
            observedAtWallMillis = maxOf(prev.observedAtWallMillis, incoming.observedAtWallMillis),
            observedAtMonoMillis = maxOf(prev.observedAtMonoMillis, incoming.observedAtMonoMillis),
        )
    }

    private fun pickNewerWindow(current: CodexQuotaWindow?, full: CodexQuotaWindow?): CodexQuotaWindow? {
        if (current == null) return full
        if (full == null) return current
        return if (current.observedAtMonoMillis > full.observedAtMonoMillis) {
            CodexQuotaWindow(
                usedPercent = current.usedPercent ?: full.usedPercent,
                windowDurationMins = current.windowDurationMins ?: full.windowDurationMins,
                resetsAtEpochSeconds = current.resetsAtEpochSeconds ?: full.resetsAtEpochSeconds,
                observedAtWallMillis = current.observedAtWallMillis,
                observedAtMonoMillis = current.observedAtMonoMillis,
            )
        } else {
            full
        }
    }

    private fun windowsConflict(a: CodexQuotaWindow?, b: CodexQuotaWindow?): Boolean {
        if (a == null || b == null) return false
        val pctDiff = a.usedPercent != null && b.usedPercent != null &&
            kotlin.math.abs(a.usedPercent - b.usedPercent) > 0.5
        val durDiff = a.windowDurationMins != null && b.windowDurationMins != null &&
            a.windowDurationMins != b.windowDurationMins
        return pctDiff || durDiff
    }

    private fun parseWindow(
        obj: JSONObject?,
        nowWallMillis: Long,
        nowMonoMillis: Long,
    ): CodexQuotaWindow? {
        if (obj == null) return null
        val used = optDouble(obj, "usedPercent", "used_percent")
        val mins = optPositiveLong(obj, "windowDurationMins", "window_duration_mins", "windowMinutes", "window_minutes")
        val resets = optPositiveLong(obj, "resetsAt", "resets_at")
        if (used == null && mins == null && resets == null) return null
        return CodexQuotaWindow(
            usedPercent = used,
            windowDurationMins = mins,
            resetsAtEpochSeconds = resets,
            observedAtWallMillis = nowWallMillis,
            observedAtMonoMillis = nowMonoMillis,
        )
    }

    private fun optDouble(obj: JSONObject, vararg keys: String): Double? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val raw = obj.opt(k)
                val v = when (raw) {
                    is Number -> raw.toDouble()
                    is String -> raw.trim().toDoubleOrNull()
                    else -> null
                }
                if (v != null && !v.isNaN()) return v
            }
        }
        return null
    }

    private fun optPositiveLong(obj: JSONObject, vararg keys: String): Long? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val raw = obj.opt(k)
                val v = when (raw) {
                    is Number -> raw.toLong()
                    is String -> raw.trim().toLongOrNull()
                    else -> null
                }
                if (v != null && v > 0L) return v
            }
        }
        return null
    }

    private fun optNonNegativeInt(obj: JSONObject, vararg keys: String): Int? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val raw = obj.opt(k)
                val v = when (raw) {
                    is Number -> raw.toInt()
                    is String -> raw.trim().toIntOrNull()
                    else -> null
                }
                if (v != null && v >= 0) return v
            }
        }
        return null
    }

    private fun optNonBlankString(obj: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val s = obj.optString(k).trim()
                if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
            }
        }
        return null
    }

    private fun parseTriStateBool(obj: JSONObject, vararg keys: String): Boolean? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val raw = obj.opt(k)
                when (raw) {
                    is Boolean -> return raw
                    is String -> {
                        if (raw.equals("true", ignoreCase = true)) return true
                        if (raw.equals("false", ignoreCase = true)) return false
                    }
                }
            }
        }
        return null
    }
}
