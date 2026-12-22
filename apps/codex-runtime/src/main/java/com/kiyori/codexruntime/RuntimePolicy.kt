package com.kiyori.codexruntime

import android.content.Context
import java.io.File

internal data class SessionPolicyOverride(
    val approvalPolicy: String = "on-request",
    val sandboxMode: String = "read-only",
    val webSearch: String = "disabled",
    val codeMode: Boolean = true,
    val nativeImages: Boolean = false,
)

internal data class ManagedPluginPolicyEntry(
    val pluginId: String,
    val enabled: Boolean,
)

internal object RuntimePolicy {
    const val EXECUTABLE_NAME = "libcodex_cli.so"
    const val FUNDING_CHATGPT_PLAN = "chatgpt_plan"
    const val MANAGED = "codex_managed"
    const val SECURITY_L1 = "L1"

    private val allowedFundingModes = setOf(FUNDING_CHATGPT_PLAN, MANAGED)
    private val allowedSecurityLevels = setOf(SECURITY_L1)
    private val allowedApprovalPolicies = setOf("on-request", "untrusted", "never")
    private val allowedSandboxModes = setOf("read-only", "workspace-write", "danger-full-access")
    private val allowedWebSearchModes = setOf("disabled", "cached", "live")
    private val safeIdRegex = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,95}$")

    fun packagedExecutable(context: Context): File? {
        val nativeLibDir = context.applicationInfo.nativeLibraryDir ?: return null
        return File(nativeLibDir, EXECUTABLE_NAME)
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

    fun sanitizePolicy(override: SessionPolicyOverride?): SessionPolicyOverride {
        if (override == null) return SessionPolicyOverride()
        return SessionPolicyOverride(
            approvalPolicy = override.approvalPolicy.takeIf { it in allowedApprovalPolicies } ?: "on-request",
            sandboxMode = override.sandboxMode.takeIf { it in allowedSandboxModes } ?: "read-only",
            webSearch = override.webSearch.takeIf { it in allowedWebSearchModes } ?: "disabled",
            codeMode = override.codeMode,
            nativeImages = override.nativeImages,
        )
    }

    fun renderConfigToml(
        policy: SessionPolicyOverride,
        managedPlugins: List<ManagedPluginPolicyEntry> = emptyList(),
    ): String {
        val safe = sanitizePolicy(policy)
        val validPlugins = managedPlugins
            .filter { safeIdRegex.matches(it.pluginId) }
            .distinctBy { it.pluginId }
            .sortedBy { it.pluginId }
        return buildString {
            appendLine("""approval_policy = "${safe.approvalPolicy}"""")
            appendLine("""sandbox_mode = "${safe.sandboxMode}"""")
            appendLine("""web_search = "${safe.webSearch}"""")
            appendLine()
            // Typed allowlist merge for partition-scoped plugin enablement; security features below always win.
            for (plugin in validPlugins) {
                appendLine("""[plugins."${plugin.pluginId}"]""")
                appendLine("enabled = ${plugin.enabled}")
                appendLine()
            }
            appendLine("[features]")
            appendLine("shell_tool = false")
            appendLine("shell_snapshot = false")
            appendLine("view_image = true")
            appendLine("image_generation = ${safe.nativeImages}")
            appendLine("apps = false")
            appendLine("standalone_web_search = false")
            appendLine("multi_agent = false")
            appendLine("multi_agent_v2 = false")
            appendLine("goals = false")
            if (safe.codeMode) {
                appendLine("code_mode = true")
            }
            appendLine()
            appendLine("[shell_environment_policy]")
            appendLine("""inherit = "none"""")
            appendLine("ignore_default_excludes = false")
        }
    }

    fun loadManagedPlugins(partitionRoot: File): List<ManagedPluginPolicyEntry> {
        val primary = File(partitionRoot, "managed_plugins.conf")
        val backup = File(partitionRoot, "managed_plugins.conf.bak")
        parseManagedPluginsFile(primary)?.let { return it }
        parseManagedPluginsFile(backup)?.let { return it }
        return emptyList()
    }

    private fun parseManagedPluginsFile(file: File): List<ManagedPluginPolicyEntry>? {
        if (!file.isFile) return null
        return runCatching {
            val entries = mutableListOf<ManagedPluginPolicyEntry>()
            for (line in file.readLines(Charsets.UTF_8)) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
                val eq = trimmed.indexOf('=')
                if (eq <= 0) return null
                val id = trimmed.substring(0, eq).trim()
                val rawVal = trimmed.substring(eq + 1).trim()
                if (!safeIdRegex.matches(id)) return null
                val enabled = when (rawVal) {
                    "true" -> true
                    "false" -> false
                    else -> return null
                }
                entries += ManagedPluginPolicyEntry(id, enabled)
            }
            entries.distinctBy { it.pluginId }
        }.getOrNull()
    }

    fun saveManagedPlugins(partitionRoot: File, entries: List<ManagedPluginPolicyEntry>): Boolean {
        partitionRoot.mkdirs()
        val encoded = entries
            .filter { safeIdRegex.matches(it.pluginId) }
            .distinctBy { it.pluginId }
            .sortedBy { it.pluginId }
            .joinToString("\n") { "${it.pluginId}=${it.enabled}" }
        val payload = (if (encoded.isEmpty()) "" else "$encoded\n").toByteArray(Charsets.UTF_8)
        val target = File(partitionRoot, "managed_plugins.conf")
        val backup = File(partitionRoot, "managed_plugins.conf.bak")
        val tmp = File(partitionRoot, "managed_plugins.conf.tmp")
        return try {
            java.io.FileOutputStream(tmp).use { out ->
                out.write(payload)
                out.fd.sync()
            }
            if (target.isFile) {
                runCatching {
                    java.nio.file.Files.copy(
                        target.toPath(),
                        backup.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    )
                }
            }
            try {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
            // Read back to confirm persisted allowlist integrity.
            parseManagedPluginsFile(target) != null
        } catch (_: Exception) {
            runCatching { tmp.delete() }
            false
        }
    }

    /**
     * Generates an isolated Codex configuration under the companion app's
     * no-backup private directory, partitioned by opaque registration ID.
     */
    fun prepareIsolatedHome(
        context: Context,
        registrationPartitionId: String,
        policyOverride: SessionPolicyOverride? = null,
        managed: Boolean = false,
    ): File {
        require(safeIdRegex.matches(registrationPartitionId)) { "INVALID_PARTITION_ID" }
        val group = if (managed) "codex_managed" else "codex_partitions"
        val root = File(context.noBackupFilesDir, "$group/$registrationPartitionId")
        val codexHome = File(root, "codex_home").apply { mkdirs() }
        File(root, "tmp").mkdirs()
        File(root, "work").mkdirs()

        val configToml = File(codexHome, "config.toml")
        val managedPlugins = loadManagedPlugins(root)
        val policyText = if (policyOverride != null) {
            renderConfigToml(policyOverride, managedPlugins)
        } else if (managedPlugins.isNotEmpty()) {
            renderConfigToml(SessionPolicyOverride(), managedPlugins)
        } else {
            context.assets.open("codex/policy.toml").bufferedReader().use { it.readText() }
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
                    "-c", "model_providers.openai_chatgpt_plan.request_max_retries=0",
                    "-c", "model_providers.openai_chatgpt_plan.stream_max_retries=0",
                ),
            )
        }
        return args
    }

    fun localEnvironment(partitionRoot: File) = mapOf(
        "HOME" to partitionRoot.absolutePath,
        "TMPDIR" to File(partitionRoot, "tmp").absolutePath,
        "CODEX_HOME" to File(partitionRoot, "codex_home").absolutePath,
        "LANG" to "C.UTF-8",
    )

    fun buildIsolatedEnvironment(
        partitionRoot: File,
        fundingMode: String,
        accessToken: String,
    ): Map<String, String> {
        if (fundingMode == MANAGED) {
            // Only app-server owns this login. Never expose a SIWC token to the managed provider.
            require(accessToken.isEmpty())
            return localEnvironment(partitionRoot)
        }
        require(fundingMode == FUNDING_CHATGPT_PLAN && accessToken.isNotBlank())
        return localEnvironment(partitionRoot) + ("ACCESS_TOKEN" to accessToken)
    }
}
