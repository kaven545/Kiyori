package com.ai.assistance.operit.core.workspace

import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Stable .kiyori/config.json contract (with read-only fallback to legacy .operit/config.json). */
@Serializable
data class WorkspaceConfig(
    val projectType: String = "web",
    val title: String? = null,
    val description: String? = null,
    val server: ServerConfig = ServerConfig(),
    val preview: PreviewConfig = PreviewConfig(),
    val commands: List<CommandConfig> = emptyList(),
    val export: ExportConfig = ExportConfig(),
    val watch: WatchConfig = WatchConfig(),
)

@Serializable
data class ServerConfig(
    val enabled: Boolean = false,
    val port: Int = 18093,
    val autoStart: Boolean = false,
)

@Serializable
data class PreviewConfig(
    val type: String = "browser",
    val url: String = "",
    val showPreviewButton: Boolean = false,
    val previewButtonLabel: String = "",
)

@Serializable
data class CommandConfig(
    val id: String,
    val label: String,
    val command: String? = null,
    val tool: String? = null,
    val toolParameters: Map<String, String> = emptyMap(),
    val workingDir: String = ".",
    val shell: Boolean = true,
    val usesDedicatedSession: Boolean = false,
    val sessionTitle: String? = null,
)

@Serializable
data class ExportConfig(val enabled: Boolean = true)

@Serializable
data class WatchConfig(
    val enabled: Boolean = true,
    val maxDepth: Int = 3,
    val maxChangedFiles: Int = 80,
    val exclude: List<String> = listOf(".git", ".kiyori", ".operit", ".backup", "backup"),
)

object WorkspaceConfigReader {
    const val KIYORI_CONFIG_DIR = ".kiyori"
    const val LEGACY_CONFIG_DIR = ".operit"
    const val CONFIG_FILE_NAME = "config.json"

    data class ReadResult(
        val config: WorkspaceConfig,
        val hasExplicitConfig: Boolean,
        val configPath: String?,
        val usedLegacyOperitPath: Boolean = false,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun readConfig(workspacePath: String): WorkspaceConfig = readConfigDetailed(workspacePath).config

    /**
     * 优先读取 `.kiyori/config.json`，若不存在则只读兼容历史 `.operit/config.json`。
     * 保留符号链接与非目录父节点校验，防止损坏配置或悬空链接被静默视为缺省配置。
     */
    fun readConfigDetailed(workspacePath: String): ReadResult {
        val root = File(workspacePath)
        require(root.isDirectory) { "Workspace directory is unavailable" }
        val candidates = listOf(
            KIYORI_CONFIG_DIR to false,
            LEGACY_CONFIG_DIR to true,
        )
        for ((dirName, isLegacy) in candidates) {
            val configFile = File(root, "$dirName/$CONFIG_FILE_NAME")
            val content = try {
                java.nio.file.Files.newBufferedReader(configFile.toPath(), Charsets.UTF_8).use { it.readText() }
            } catch (missing: java.nio.file.NoSuchFileException) {
                val parent = requireNotNull(configFile.parentFile).toPath()
                if (
                    java.nio.file.Files.exists(configFile.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS) ||
                    (java.nio.file.Files.exists(parent, java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
                        !java.nio.file.Files.isDirectory(parent))
                ) {
                    throw missing
                }
                continue
            }
            return ReadResult(
                config = parseConfig(content),
                hasExplicitConfig = true,
                configPath = configFile.absolutePath,
                usedLegacyOperitPath = isLegacy,
            )
        }
        return ReadResult(
            config = defaultWebConfig(),
            hasExplicitConfig = false,
            configPath = null,
            usedLegacyOperitPath = false,
        )
    }

    fun parseConfig(content: String): WorkspaceConfig = try {
        json.decodeFromString<WorkspaceConfig>(content)
    } catch (error: kotlinx.serialization.SerializationException) {
        // JSON 解析异常可能夹带命令/环境变量正文；错误可见，但不能带入持久日志。
        throw java.io.IOException("Invalid workspace configuration (${error.javaClass.simpleName})")
    }

    fun hasConfig(workspacePath: String): Boolean =
        File(workspacePath, "$KIYORI_CONFIG_DIR/$CONFIG_FILE_NAME").exists() ||
            File(workspacePath, "$LEGACY_CONFIG_DIR/$CONFIG_FILE_NAME").exists()

    fun hasStaticWebEntry(workspacePath: String): Boolean {
        val root = File(workspacePath)
        if (!root.isDirectory) return false
        return File(root, "index.html").isFile || File(root, "index.htm").isFile
    }

    fun isWorkspaceConfigFile(workspacePath: String, filePath: String): Boolean {
        return filePath == File(workspacePath, "$KIYORI_CONFIG_DIR/$CONFIG_FILE_NAME").path ||
            filePath == File(workspacePath, "$LEGACY_CONFIG_DIR/$CONFIG_FILE_NAME").path
    }

    fun defaultWebConfig(): WorkspaceConfig =
        WorkspaceConfig(
            server = ServerConfig(enabled = true, port = 18093, autoStart = true),
            preview = PreviewConfig(type = "browser", url = "http://localhost:18093"),
        )
}
