package com.kiyori.capability.accounts

@JvmInline
value class ConnectionId(val value: String) {
    init {
        require(value.isNotBlank()) { "ConnectionId must not be blank" }
    }
}

enum class ConnectionProvider(val stableId: String) {
    GOOGLE("google"),
    CHATGPT("chatgpt"),
    DEEPSEEK("deepseek"),
    ;

    companion object {
        fun fromStableId(id: String): ConnectionProvider? =
            entries.firstOrNull { it.stableId == id }
    }
}

enum class IdentityState {
    UNKNOWN,
    SIGNED_OUT,
    VERIFIED,
    REAUTH_REQUIRED,
}

enum class GrantState {
    NONE,
    IDENTITY_ONLY,
    GRANTED,
    REVOKED,
    RESTRICTED,
}

enum class AttemptState {
    IDLE,
    WAITING_BROWSER,
    EXCHANGING,
    VERIFYING,
    CANCELLED,
    ERROR,
}

enum class HealthState {
    UNKNOWN,
    READY,
    OFFLINE,
    LIMITED,
    HOST_MISSING,
    INVALIDATED,
}

enum class ChatGptEligibilityMode {
    DISABLED,
    LOCAL_PERSONAL_OR_OSS,
    APPROVED_PRIVATE_MOBILE,
    ;

    companion object {
        fun parse(raw: String?): ChatGptEligibilityMode =
            when (raw?.trim()?.uppercase()) {
                "LOCAL_PERSONAL_OR_OSS" -> LOCAL_PERSONAL_OR_OSS
                "APPROVED_PRIVATE_MOBILE" -> APPROVED_PRIVATE_MOBILE
                else -> DISABLED
            }
    }
}

data class AccountModelEntry(
    val slug: String,
    val displayName: String,
    val serverOrder: Int,
    val supportedEfforts: List<String> = emptyList(),
    val supportsTools: Boolean = false,
    val supportsVision: Boolean = false,
    val supportsWebSearch: Boolean = false,
    val visionDeclared: Boolean = false,
    val searchDeclared: Boolean = false,
    val serviceTiers: List<String> = emptyList(),
) {
    val supportsPriorityTier: Boolean
        get() = serviceTiers.any { it.equals("priority", ignoreCase = true) || it.equals("fast", ignoreCase = true) }
}

data class AccountModelCatalog(
    val connectionId: ConnectionId,
    val grantEpoch: Long,
    val catalogVersion: String,
    val fetchedAtMillis: Long,
    val models: List<AccountModelEntry>,
) {
    fun isExpired(nowMillis: Long, ttlMillis: Long = DEFAULT_TTL_MILLIS): Boolean =
        nowMillis - fetchedAtMillis > ttlMillis

    companion object {
        const val DEFAULT_TTL_MILLIS: Long = 10 * 60 * 1000L
    }
}

data class ConnectionRegistrationSummary(
    val connectionId: ConnectionId,
    val provider: ConnectionProvider,
    val displayLabel: String,
    val maskedIdentity: String?,
    val workspaceLabel: String?,
    val identity: IdentityState,
    val grant: GrantState,
    val grantedScopes: Set<String>,
    val health: HealthState,
    val grantEpoch: Long,
    val lastVerifiedAtMillis: Long?,
    val isActive: Boolean,
    val lastReportedUsageSummary: String? = null,
) {
    val hasInferenceGrant: Boolean
        get() = identity == IdentityState.VERIFIED && grant == GrantState.GRANTED
}

data class DeepSeekApiConfigSummary(
    val configId: String,
    val name: String,
    val endpoint: String,
    val modelNames: List<String>,
    val isOfficialEndpoint: Boolean,
    val hasMultipleKeys: Boolean,
    val enabledKeyLabels: List<Pair<String, String>>,
)

data class DeepSeekBalanceEntry(
    val currency: String,
    val totalBalance: String,
    val grantedBalance: String,
    val toppedUpBalance: String,
)

data class DeepSeekBalanceSnapshot(
    val sourceLabel: String,
    val available: Boolean,
    val entries: List<DeepSeekBalanceEntry>,
    val fetchedAtMillis: Long,
    val errorCode: String? = null,
)

data class ProviderConnectionOverview(
    val provider: ConnectionProvider,
    val registrations: List<ConnectionRegistrationSummary>,
    val activeConnectionId: ConnectionId?,
    val attempt: AttemptState,
    val attemptMessageCode: String? = null,
    val health: HealthState,
    val eligibilityMode: ChatGptEligibilityMode? = null,
    val driveGranted: Boolean = false,
    val apiConfigCount: Int = 0,
    val hostAvailable: Boolean = false,
) {
    val activeRegistration: ConnectionRegistrationSummary?
        get() = registrations.firstOrNull { it.connectionId == activeConnectionId }
            ?: registrations.firstOrNull { it.isActive }
}

/**
 * Redacts raw tokens, emails or secrets for safe diagnostic presentation.
 */
object IdentityRedactor {
    fun maskEmail(email: String?): String? {
        val trimmed = email?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val at = trimmed.indexOf('@')
        if (at <= 1) return "***"
        val local = trimmed.substring(0, at)
        val domain = trimmed.substring(at + 1)
        val visible = local.take(2)
        return "$visible***@$domain"
    }

    fun maskSubject(sub: String?): String {
        val trimmed = sub?.trim().orEmpty()
        if (trimmed.length <= 6) return "***"
        return "${trimmed.take(3)}***${trimmed.takeLast(3)}"
    }
}
