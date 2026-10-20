package com.kiyori.buildlogic

/** OAuth App 配置必须来自同一来源，避免混用两个 App 的 ID 与 secret。 */
class GitHubOAuthBuildConfiguration private constructor(
    val clientId: String,
    val clientSecret: String,
) {
    val isConfigured: Boolean get() = clientId.isNotEmpty() && clientSecret.isNotEmpty()

    // 不允许凭据通过 Gradle 诊断或数据类的自动 toString 泄漏。
    override fun toString(): String = "GitHubOAuthBuildConfiguration(configured=$isConfigured)"

    companion object {
        const val CLIENT_ID = "GITHUB_CLIENT_ID"
        const val CLIENT_SECRET = "GITHUB_CLIENT_SECRET"
        const val SETUP_MESSAGE =
            "GitHub OAuth is not configured. Set GITHUB_CLIENT_ID and GITHUB_CLIENT_SECRET " +
                "together in the environment or the ignored root local.properties. " +
                "Register kiyori://github-oauth-callback in your own OAuth App. " +
                "See local.properties.example and docs/doc-src/contracts/github_account.md."

        fun resolve(environment: Map<String, String>, local: Map<String, String>): GitHubOAuthBuildConfiguration {
            // 环境变量显式覆盖本机文件；即使覆盖值为空也不偷偷改用另一来源。
            val source = if (CLIENT_ID in environment || CLIENT_SECRET in environment) environment else local
            val id = validate(CLIENT_ID, source[CLIENT_ID])
            val secret = validate(CLIENT_SECRET, source[CLIENT_SECRET])
            require(id.isEmpty() == secret.isEmpty()) { SETUP_MESSAGE }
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
