package com.kiyori.buildlogic

/** 设备授权只需公开 Client ID；可选网页授权的 ID 与 secret 必须来自同一来源。 */
class GitHubOAuthBuildConfiguration private constructor(
    val clientId: String,
    val clientSecret: String,
) {
    val isConfigured: Boolean get() = clientId.isNotEmpty()
    val isWebConfigured: Boolean get() = isConfigured && clientSecret.isNotEmpty()

    // 不允许凭据通过 Gradle 诊断或数据类的自动 toString 泄漏。
    override fun toString(): String = "GitHubOAuthBuildConfiguration(configured=$isConfigured)"

    companion object {
        const val CLIENT_ID = "GITHUB_CLIENT_ID"
        const val CLIENT_SECRET = "GITHUB_CLIENT_SECRET"
        // 应用公开标识，不是凭据。普通用户无需各自注册 OAuth App 或创建 PAT。
        const val DEFAULT_CLIENT_ID = "Ov23li1npuKAtymMmZoq"
        const val SETUP_MESSAGE =
            "GitHub device authorization needs GITHUB_CLIENT_ID and Enable Device Flow in the OAuth App. " +
                "Override the public app ID in the environment or ignored root local.properties. " +
                "GITHUB_CLIENT_SECRET is optional and only enables web callback authorization. " +
                "See local.properties.example and docs/doc-src/contracts/github_account.md."

        fun resolve(environment: Map<String, String>, local: Map<String, String>): GitHubOAuthBuildConfiguration {
            // 环境变量显式覆盖本机文件；即使覆盖值为空也不偷偷改用另一来源。
            val source = if (CLIENT_ID in environment || CLIENT_SECRET in environment) environment else local
            val id = validate(CLIENT_ID, source[CLIENT_ID] ?: if (CLIENT_SECRET in source) "" else DEFAULT_CLIENT_ID)
            val secret = validate(CLIENT_SECRET, source[CLIENT_SECRET])
            require(secret.isEmpty() || id.isNotEmpty()) { SETUP_MESSAGE }
            return GitHubOAuthBuildConfiguration(id, secret)
        }

        private fun validate(name: String, raw: String?): String {
            val value = raw?.trim().orEmpty()
            if (value.isEmpty()) return ""
            require(
                !value.equals("null", ignoreCase = true) &&
                    !value.startsWith("YOUR_", ignoreCase = true) &&
                    value.none { it.isWhitespace() || it.isISOControl() || it == '"' || it == '\'' || it == '\\' }
            ) { "$name must be an unquoted OAuth App value, not a placeholder. $SETUP_MESSAGE" }
            return value
        }
    }
}
