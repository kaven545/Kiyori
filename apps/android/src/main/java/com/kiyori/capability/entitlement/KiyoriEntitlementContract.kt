package com.kiyori.capability.entitlement

import java.util.Locale

/**
 * 跨领域模块化权益与激活码能力契约。
 *
 * 业务模块只依赖这里的稳定模块标识、目录元数据、准入决策模型与卡密格式化契约，
 * 不直接触碰底层账号凭据、Keystore 私钥或服务端 HTTP 细节。
 */
object KiyoriModuleId {
    /** 图片生成与本地模型工具工作台（对应 Nightmare Mobile 进程）；当前开发阶段不强制激活码限制。 */
    const val TOOLBOX_MODEL = "toolbox.model"

    /** 与 Kiyori-Server `modules.key` 约束保持一致的模块标识正则。 */
    val KEY_PATTERN: Regex = Regex("^[a-z][a-z0-9_.]{1,63}$")

    fun isValidKey(raw: String?): Boolean = !raw.isNullOrBlank() && KEY_PATTERN.matches(raw.trim())
}

enum class KiyoriEntitlementCategory {
    MODEL_TOOLS,
    MEDIA_CREATION,
    KNOWLEDGE_STUDY,
    AI_ADVANCED,
    EXTENSION,
}

data class KiyoriModuleDescriptor(
    val key: String,
    val defaultDisplayName: String,
    val defaultSummary: String,
    val category: KiyoriEntitlementCategory,
    val enforcedLocally: Boolean = false,
)

/**
 * 权威模块目录投影。
 *
 * 内置已知模块的中文展示与说明；当服务端通过 `/api/v1/catalog/modules` 下发新增或更新后的
 * 模块名称时，优先展示服务端最新名称，使未来扩展激活码模块无需重新发包即可友好展示。
 */
object KiyoriEntitlementCatalog {
    private val builtinDescriptors: Map<String, KiyoriModuleDescriptor> =
        listOf(
            KiyoriModuleDescriptor(
                key = KiyoriModuleId.TOOLBOX_MODEL,
                defaultDisplayName = "图片生成与模型工具",
                defaultSummary = "本地图片与视频创作工作台、工作流节点推理与模型工具权限",
                category = KiyoriEntitlementCategory.MODEL_TOOLS,
                // 当前不对未绑定激活码的账户限制任何模块与功能，保留契约供后续版本启用。
                enforcedLocally = false,
            ),
        ).associateBy(KiyoriModuleDescriptor::key)

    fun allBuiltin(): List<KiyoriModuleDescriptor> = builtinDescriptors.values.toList()

    fun descriptorOf(moduleKey: String): KiyoriModuleDescriptor? = builtinDescriptors[moduleKey.trim()]

    fun isEnforcedLocally(moduleKey: String): Boolean = descriptorOf(moduleKey)?.enforcedLocally == true

    fun resolveDisplayName(
        moduleKey: String,
        serverNames: Map<String, String> = emptyMap(),
    ): String {
        val normalized = moduleKey.trim()
        serverNames[normalized]?.trim()?.takeIf(String::isNotBlank)?.let { return it }
        builtinDescriptors[normalized]?.defaultDisplayName?.let { return it }
        return normalized
    }

    fun resolveSummary(moduleKey: String): String =
        descriptorOf(moduleKey)?.defaultSummary ?: "由 Kiyori 账号与激活码套餐统一管理的扩展模块权限"
}

/** 面向任意业务模块的只读准入状态投影。 */
sealed interface KiyoriEntitlementAccess {
    val moduleKey: String
    val isAllowed: Boolean

    data class GrantedOnline(
        override val moduleKey: String,
        val plan: String?,
        val offlineUntilEpochSeconds: Long?,
    ) : KiyoriEntitlementAccess {
        override val isAllowed: Boolean = true
    }

    data class GrantedOffline(
        override val moduleKey: String,
        val plan: String?,
        val offlineUntilEpochSeconds: Long?,
    ) : KiyoriEntitlementAccess {
        override val isAllowed: Boolean = true
    }

    data class TransferPending(
        override val moduleKey: String,
        val availableAtIso: String?,
    ) : KiyoriEntitlementAccess {
        override val isAllowed: Boolean = false
    }

    data class Locked(
        override val moduleKey: String,
        val reason: String,
    ) : KiyoriEntitlementAccess {
        override val isAllowed: Boolean = false
    }

    data class Unconfigured(
        override val moduleKey: String,
    ) : KiyoriEntitlementAccess {
        override val isAllowed: Boolean = false
    }
}

/**
 * 激活码规范化、智能剪贴板识别与脱敏展示。
 *
 * 兼容服务端签发的 `<PREFIX>-<5>-<5>-<5>-<5>-<6>` 标准卡密格式，
 * 并在不改变校验严格度的前提下容忍全角连字符、首尾空白与聊天消息包裹文本。
 */
object KiyoriActivationCodeFormatter {
    private val canonicalRegex = Regex("^[A-Z][A-Z0-9]{1,11}(-[A-Z2-7]{5}){4}-[A-Z2-7]{6}$")
    private val embeddedRegex = Regex("(?<![A-Z0-9])[A-Z][A-Z0-9]{1,11}(?:-[A-Z2-7]{5}){4}-[A-Z2-7]{6}(?![A-Z0-9])")
    private val dashVariants = Regex("[\\u2010\\u2011\\u2012\\u2013\\u2014\\u2212\\uFF0D_]")
    private val invisibleChars = Regex("[\\u200B\\u200C\\u200D\\uFEFF]")

    fun normalize(raw: String): String {
        val cleaned =
            raw
                .replace(invisibleChars, "")
                .replace(dashVariants, "-")
                .trim()
                .uppercase(Locale.ROOT)
        // 清理分隔符两侧或内部的意外空白，但保留用户输入过程以便继续编辑。
        return cleaned.replace(Regex("\\s*-\\s*"), "-").replace(Regex("\\s+"), "")
    }

    fun isValidFormat(raw: String): Boolean = canonicalRegex.matches(normalize(raw))

    /** 从任意剪贴板文本（如聊天消息、邮件正文）中提取首个合法激活码。 */
    fun extractFromClipboard(clipboardText: String?): String? {
        if (clipboardText.isNullOrBlank()) return null
        val prepared =
            clipboardText
                .replace(invisibleChars, "")
                .replace(dashVariants, "-")
                .uppercase(Locale.ROOT)
        embeddedRegex.find(prepared)?.value?.let { return it }
        val normalized = normalize(clipboardText)
        return normalized.takeIf(canonicalRegex::matches)
    }

    /** 仅保留前缀与尾段用于诊断/界面脱敏，不暴露完整激活码明文。 */
    fun maskForDisplay(raw: String): String {
        val normalized = normalize(raw)
        val parts = normalized.split("-")
        if (parts.size < 3) return "****"
        return "${parts.first()}-****-****-${parts.last().takeLast(4)}"
    }
}
