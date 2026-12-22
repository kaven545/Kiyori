package com.kiyori.codexruntime

import android.content.Context
import java.io.File

internal object RuntimePolicy {
    const val EXECUTABLE_NAME = "libcodex_cli.so"
    const val FUNDING_CHATGPT_PLAN = "chatgpt_plan"
    const val FUNDING_OPENAI_API = "openai_api"
    const val SECURITY_L1 = "L1"
    const val SECURITY_L2 = "L2"

    private val allowedFundingModes = setOf(FUNDING_CHATGPT_PLAN, FUNDING_OPENAI_API)
    private val allowedSecurityLevels = setOf(SECURITY_L1, SECURITY_L2)
    private val safeIdRegex = Regex("^[A-Za-z0-9._-]{1,96}$")

    fun resolvePackagedExecutable(context: Context): File? {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir ?: return null
        val candidate = File(nativeLibDir, EXECUTABLE_NAME)
        return candidate.takeIf { it.isFile && it.canExecute() }
    }

    fun validateOpenRequest(
        sessionId: String,
        registrationPartitionId: String,
        fundingMode: String,
        securityLevel: String,
    ) {
        require(safeIdRegex.matches(sessionId)) { "INVALID_SESSION_ID" }
        require(safeIdRegex.matches(registrationPartitionId)) { "INVALID_PARTITION_ID" }
        require(fundingMode in allowedFundingModes) { "UNSUPPORTED_FUNDING_MODE" }
        require(securityLevel in allowedSecurityLevels) { "UNSUPPORTED_SECURITY_LEVEL" }
    }

    /**
     * Generates a read-only, isolated Codex configuration under the companion app's
     * no-backup private directory, partitioned by opaque registration ID.
     */
    fun prepareIsolatedHome(context: Context, registrationPartitionId: String): File {
        require(safeIdRegex.matches(registrationPartitionId)) { "INVALID_PARTITION_ID" }
        val root = File(context.noBackupFilesDir, "codex_partitions/$registrationPartitionId")
        val codexHome = File(root, "codex_home").apply { mkdirs() }
        File(root, "tmp").mkdirs()
        File(root, "work").mkdirs()

        val configToml = File(codexHome, "config.toml")
        val policyText = buildString {
            appendLine("""approval_policy = "on-request"""")
            appendLine("""sandbox_mode = "read-only"""")
            appendLine()
            appendLine("[features]")
            appendLine("shell_tool = false")
            appendLine("shell_snapshot = false")
            appendLine()
            appendLine("[shell_environment_policy]")
            appendLine("""inherit = "none"""")
            appendLine("ignore_default_excludes = false")
        }
        configToml.setWritable(true, true)
        configToml.writeText(policyText, Charsets.UTF_8)
        configToml.setWritable(false, false)
        return root
    }

    fun buildLaunchArguments(
        executablePath: String,
        fundingMode: String,
    ): List<String> {
        val args = mutableListOf(executablePath, "app-server", "--listen", "stdio://")
        if (fundingMode == FUNDING_CHATGPT_PLAN) {
            args.addAll(
                listOf(
                    "-c", """model_provider="openai_chatgpt_plan"""",
                    "-c", """model_providers.openai_chatgpt_plan.name="ChatGPT plan"""",
                    "-c", """model_providers.openai_chatgpt_plan.base_url="https://api.openai.com/v1"""",
                    "-c", """model_providers.openai_chatgpt_plan.env_key="ACCESS_TOKEN"""",
                    "-c", """model_providers.openai_chatgpt_plan.wire_api="responses"""",
                    "-c", "model_providers.openai_chatgpt_plan.requires_openai_auth=false",
                    "-c", "model_providers.openai_chatgpt_plan.supports_websockets=false",
                ),
            )
        }
        return args
    }

    fun buildIsolatedEnvironment(
        partitionRoot: File,
        fundingMode: String,
        accessToken: String,
    ): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        env["HOME"] = partitionRoot.absolutePath
        env["TMPDIR"] = File(partitionRoot, "tmp").absolutePath
        env["CODEX_HOME"] = File(partitionRoot, "codex_home").absolutePath
        env["LANG"] = "C.UTF-8"
        if (fundingMode == FUNDING_CHATGPT_PLAN) {
            env["ACCESS_TOKEN"] = accessToken
        } else {
            env["OPENAI_API_KEY"] = accessToken
        }
        return env
    }
}
