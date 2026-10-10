package com.kiyori.integration.ai.onboarding



internal enum class KiyoriOnboardingStep {
    WELCOME,
    BROWSER_AND_MEDIA,
    AI_ASSISTANT,
    FILES_AND_TOOLS,
    AGREEMENT,
    PERMISSIONS,
}

internal fun nextKiyoriOnboardingStep(
    step: KiyoriOnboardingStep,
): KiyoriOnboardingStep? =
    KiyoriOnboardingStep.entries.getOrNull(step.ordinal + 1)

internal fun previousKiyoriOnboardingStep(
    step: KiyoriOnboardingStep,
): KiyoriOnboardingStep? =
    KiyoriOnboardingStep.entries.getOrNull(step.ordinal - 1)

internal fun shouldEnableKiyoriOnboardingPagerInput(
    interactionLocked: Boolean,
): Boolean = !interactionLocked

// 未同意时协议就是 Pager 的最后一页。保留原生反向拖动，不在协议页切换手势所有者。
internal fun kiyoriOnboardingPageCount(agreementAccepted: Boolean): Int =
    if (agreementAccepted) KiyoriOnboardingStep.entries.size
    else KiyoriOnboardingStep.AGREEMENT.ordinal + 1

// 页码属于阅读会话，不是首启完成事实；重建会话时也不能从旧协议/权限页起步。
internal fun resolveInitialKiyoriOnboardingStep(): KiyoriOnboardingStep =
    KiyoriOnboardingStep.WELCOME

internal fun canNavigateKiyoriOnboarding(
    currentStep: KiyoriOnboardingStep,
    targetStep: KiyoriOnboardingStep,
    agreementAccepted: Boolean,
    interactionLocked: Boolean,
    sourceStep: KiyoriOnboardingStep = currentStep,
    skipIntroduction: Boolean = false,
): Boolean =
    !interactionLocked && sourceStep == currentStep && currentStep != targetStep &&
        targetStep.ordinal < kiyoriOnboardingPageCount(agreementAccepted) &&
        if (skipIntroduction) {
            currentStep.ordinal < KiyoriOnboardingStep.AGREEMENT.ordinal &&
                targetStep == KiyoriOnboardingStep.AGREEMENT
        } else {
            kotlin.math.abs(targetStep.ordinal - currentStep.ordinal) == 1
        }

// 手势资格只在一次按下到全部抬起期间有效；折返到起点不能恢复已取消的点击。
internal class KiyoriOnboardingTapGesture {
    private var tracking = false
    private var cancelled = false
    private var released = false

    val allowsClick: Boolean
        get() = !cancelled && (!tracking || released)

    fun begin(allowed: Boolean = true) {
        tracking = true
        cancelled = !allowed
        released = false
    }

    fun update(
        distance: Float,
        touchSlop: Float,
        singlePointer: Boolean,
        pressed: Boolean,
        inBounds: Boolean = true,
        consumed: Boolean = false,
        allowed: Boolean = true,
    ) {
        cancelled = cancelled || !singlePointer || distance > touchSlop ||
            !inBounds || consumed || !allowed
        released = !pressed
    }

    fun end() {
        // 协程取消/页面替换而没有完整抬起时，不能重新获得点击资格。
        cancelled = cancelled || (tracking && !released)
        tracking = false
    }
}

internal fun shouldAuthorizeKiyoriOnboardingSelection(selectedCount: Int): Boolean =
    selectedCount > 0

internal enum class KiyoriPermissionId {
    NOTIFICATIONS,
    MEDIA,
    CAMERA,
    MICROPHONE,
    LOCATION,
    BLUETOOTH,
    PHONE,
    SMS,
    LEGACY_STORAGE,
    READ_INSTALLED_APPS,
    REMOVE_RESTRICTED_SETTINGS,
    ALL_FILES,
    OVERLAY,
    WRITE_SETTINGS,
    USAGE_ACCESS,
    INSTALL_PACKAGES,
    BATTERY_OPTIMIZATION,
    NOTIFICATION_LISTENER,
    DEFAULT_ASSISTANT,
    ACCESSIBILITY,
    SHIZUKU,
    ROOT,
    SCREEN_CAPTURE,
}

internal enum class KiyoriPermissionStatus {
    GRANTED,
    PARTIAL,
    NOT_GRANTED,
    REQUIRES_SETUP,
    NOT_APPLICABLE,
    ON_DEMAND,
}

internal data class KiyoriPermissionSnapshot(
    val statuses: Map<KiyoriPermissionId, KiyoriPermissionStatus>,
) {
    init {
        require(statuses.keys == KiyoriPermissionId.entries.toSet()) {
            "Every Kiyori permission item must have one status"
        }
    }

    fun status(permissionId: KiyoriPermissionId): KiyoriPermissionStatus =
        checkNotNull(statuses[permissionId]) {
            "Missing Kiyori permission status: $permissionId"
        }

    val actionableIncomplete: List<KiyoriPermissionId>
        get() =
            KiyoriPermissionId.entries.filter { permissionId ->
                when (status(permissionId)) {
                    KiyoriPermissionStatus.PARTIAL,
                    KiyoriPermissionStatus.NOT_GRANTED,
                    KiyoriPermissionStatus.REQUIRES_SETUP,
                    -> true

                    KiyoriPermissionStatus.GRANTED,
                    KiyoriPermissionStatus.NOT_APPLICABLE,
                    KiyoriPermissionStatus.ON_DEMAND,
                    -> false
                }
            }

    val selectable: List<KiyoriPermissionId>
        get() =
            KiyoriPermissionId.entries.filter { permissionId ->
                when (status(permissionId)) {
                    KiyoriPermissionStatus.PARTIAL,
                    KiyoriPermissionStatus.NOT_GRANTED,
                    KiyoriPermissionStatus.REQUIRES_SETUP,
                    -> true

                    KiyoriPermissionStatus.GRANTED,
                    KiyoriPermissionStatus.NOT_APPLICABLE,
                    KiyoriPermissionStatus.ON_DEMAND,
                    -> false
                }
            }

    fun canSelect(permissionId: KiyoriPermissionId): Boolean =
        permissionId in selectable

    val completedCount: Int
        get() =
            statuses.values.count { status ->
                status == KiyoriPermissionStatus.GRANTED ||
                    status == KiyoriPermissionStatus.NOT_APPLICABLE ||
                    status == KiyoriPermissionStatus.ON_DEMAND
            }

    val totalCount: Int
        get() = KiyoriPermissionId.entries.size

    val isComplete: Boolean
        get() = actionableIncomplete.isEmpty()
}

internal fun sanitizeKiyoriPermissionSelection(
    snapshot: KiyoriPermissionSnapshot,
    selectedPermissionIds: Set<KiyoriPermissionId>,
): Set<KiyoriPermissionId> =
    KiyoriPermissionId.entries.filterTo(linkedSetOf()) { permissionId ->
        permissionId in selectedPermissionIds && snapshot.canSelect(permissionId)
    }

internal fun orderKiyoriPermissionIdsForAuthorization(
    permissionIds: List<KiyoriPermissionId>,
): List<KiyoriPermissionId> =
    permissionIds.sortedWith(
        compareBy { permissionId ->
            if (permissionId == KiyoriPermissionId.REMOVE_RESTRICTED_SETTINGS) 0 else 1
        },
    )

// 首次默认选择兼容旧系统：Android 12 及以下的影音读取由 legacy storage 条目投影。
internal fun kiyoriNotificationAndMediaSelection(
    snapshot: KiyoriPermissionSnapshot,
    currentSelection: Set<KiyoriPermissionId> = emptySet(),
): Set<KiyoriPermissionId> = sanitizeKiyoriPermissionSelection(
    snapshot,
    currentSelection + setOf(
        KiyoriPermissionId.NOTIFICATIONS,
        if (snapshot.status(KiyoriPermissionId.MEDIA) == KiyoriPermissionStatus.NOT_APPLICABLE)
            KiyoriPermissionId.LEGACY_STORAGE else KiyoriPermissionId.MEDIA,
    ),
)
