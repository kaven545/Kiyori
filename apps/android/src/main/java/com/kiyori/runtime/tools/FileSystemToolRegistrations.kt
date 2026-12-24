package com.kiyori.runtime.tools

import com.ai.assistance.operit.R
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.ToolGetter
import com.kiyori.runtime.tools.builtin.standard.NetworkFileSystemTools
import com.kiyori.runtime.tools.builtin.standard.SandboxFileSystemTools
import com.kiyori.runtime.tools.builtin.standard.artifactDigest
import com.kiyori.runtime.tools.builtin.standard.requireDigestRequest
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.flow

private const val DIGEST_ARGUMENT_ERROR =
    "Supply only an absolute normalized path, environment=android and digest_only=sha256 or a 64-digit hexadecimal SHA-256 to verify."
private const val DIGEST_ENVIRONMENT_ERROR =
    "digest_only is only supported for Android (environment=android); remove digest_only or use an Android artifact path."

/** 显式选择了非 Android environment 时给出专用提示；缺少或其它非法参数仍走原通用校验文案。 */
internal fun digestEnvironmentError(tool: AITool): String? {
    if (tool.name != "read_file" || tool.parameters.none { it.name == "digest_only" }) return null
    val environment = tool.parameters.singleOrNull { it.name == "environment" }?.value ?: return null
    return if (environment == "android") null else DIGEST_ENVIRONMENT_ERROR
}

internal suspend fun readArtifactDigest(tool: AITool, root: () -> String): ToolResult =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        try {
            val request = try {
                requireDigestRequest(tool)
            } catch (_: IllegalArgumentException) {
                return@withContext ToolResult(tool.name, false, StringResultData(""),
                    digestEnvironmentError(tool) ?: DIGEST_ARGUMENT_ERROR)
            }
            val path = java.nio.file.Paths.get(request.path)
            val base = java.nio.file.Paths.get(root())
            val sha = artifactDigest(base, path) { ensureActive() }
            check(base == java.nio.file.Paths.get(root()))
            request.result(sha)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            ToolResult(tool.name, false, StringResultData(""),
                "SHA-256 unavailable (${error.javaClass.simpleName}). Check get_artifact_paths, access and file stability. Only regular files up to 64 MiB under the Android artifact root, without symlinks.")
        }
    }

internal fun ToolRegistrationContext.registerFileSystemTools() {
    handler.registerTool(
        name = "get_artifact_paths",
        descriptionGenerator = { "Read AI artifact storage directories" },
        executor = { tool ->
            try {
                val environment = tool.parameters.find { it.name == "environment" }?.value?.trim()?.takeIf { it.isNotEmpty() }
                val data = ArtifactStorageAccess.discovery(context)
                if (environment != null) {
                    data.put(environment, ArtifactStorageAccess.root(context, environment))
                } else {
                    val paths = ArtifactStorageAccess.paths(context)
                    data.put("android", paths.android).put("linux", paths.linux)
                }
                ToolResult(toolName = tool.name, success = true,
                    result = StringResultData(data.toString()))
            } catch (error: IllegalArgumentException) {
                ToolResult(toolName = tool.name, success = false, result = StringResultData(""),
                    error = "Cannot resolve artifact destination: ${error.message}. Check the environment, workspace or AI storage settings.")
            }
        }
    )
    // 文件系统工具
    // 每次执行重新解析权限，避免首次注册时的普通身份在 Shizuku 授权后继续驻留。
    fun fileSystemTools() = ToolGetter.getFileSystemTools(context)

    // 列出目录内容
    handler.registerSuspendTool(
            name = "list_files",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_list_files_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().listFiles(tool)
            }
    )

    // 读取文件内容
    handler.registerSuspendTool(
            name = "read_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_read_file_desc, path, envInfo) +
                    if (tool.parameters.any { it.name == "digest_only" }) " · SHA-256" else ""
            },
            executor = { tool ->
                // 摘要仍需 read_file 的原授权。显式请求失败时绝不能退回正文、媒体识别或网络读取。
                if (tool.parameters.any { it.name == "digest_only" }) {
                    val chat = ArtifactStorageAccess.currentChatId()
                    readArtifactDigest(tool) { ArtifactStorageAccess.root(context, "android", chat) }
                } else NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().readFile(tool)
            }
    )

    // 按行号范围读取文件内容
    handler.registerSuspendTool(
            name = "read_file_part",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val startLine = tool.parameters.find { it.name == "start_line" }?.value ?: "1"
                val endLine = tool.parameters.find { it.name == "end_line" }?.value
                val envInfo = formatEnvInfo(environment)
                val rangeInfo =
                        if (endLine != null) {
                            s(R.string.toolreg_read_file_part_range_lines, startLine, endLine)
                        } else {
                            s(R.string.toolreg_read_file_part_range_from, startLine)
                        }
                s(R.string.toolreg_read_file_part_desc, rangeInfo, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().readFilePart(tool)
            }
    )

    // 读取完整文件内容
    handler.registerSuspendTool(
            name = "read_file_full",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_read_file_full_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().readFileFull(tool)
            }
    )

    // 读取二进制文件内容（Base64编码）
    handler.registerSuspendTool(
            name = "read_file_binary",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_read_file_binary_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().readFileBinary(tool)
            }
    )

    // 写入文件
    handler.registerSuspendTool(
            name = "write_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val append = tool.parameters.find { it.name == "append" }?.value == "true"
                val envInfo = formatEnvInfo(environment)
                val operation =
                        if (append) {
                            s(R.string.toolreg_write_file_append_operation)
                        } else {
                            s(R.string.toolreg_write_file_overwrite_operation)
                        }
                s(R.string.toolreg_write_file_desc, operation, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().writeFile(tool)
            }
    )

    // 写入二进制文件
    handler.registerSuspendTool(
        name = "write_file_binary",
        descriptionGenerator = { tool ->
            val path = tool.parameters.find { it.name == "path" }?.value ?: ""
            val environment = tool.parameters.find { it.name == "environment" }?.value
            val envInfo = formatEnvInfo(environment)
            s(R.string.toolreg_write_file_binary_desc, path, envInfo)
        },
        executor = { tool ->
            NetworkFileSystemTools.executeIfNetwork(context, tool)
                ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                ?: fileSystemTools().writeFileBinary(tool)
        }
    )

    // 删除文件/目录
    handler.registerSuspendTool(
            name = "delete_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val recursive = tool.parameters.find { it.name == "recursive" }?.value == "true"
                val envInfo = formatEnvInfo(environment)
                val operation =
                        if (recursive) {
                            s(R.string.toolreg_delete_file_recursive_operation)
                        } else {
                            s(R.string.toolreg_delete_file_operation)
                        }
                s(R.string.toolreg_delete_file_desc, operation, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().deleteFile(tool)
            }
    )

    // 检查文件是否存在
    handler.registerSuspendTool(
            name = "file_exists",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_file_exists_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().fileExists(tool)
            }
    )

    // 移动/重命名文件或目录
    handler.registerSuspendTool(
            name = "move_file",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value ?: ""
                val destination = tool.parameters.find { it.name == "destination" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_move_file_desc, source, destination, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().moveFile(tool)
            }
    )

    // 复制文件或目录
    handler.registerSuspendTool(
            name = "copy_file",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value ?: ""
                val destination = tool.parameters.find { it.name == "destination" }?.value ?: ""
                val sourceEnv = tool.parameters.find { it.name == "source_environment" }?.value
                val destEnv = tool.parameters.find { it.name == "dest_environment" }?.value
                val environment = tool.parameters.find { it.name == "environment" }?.value

                // 确定源和目标环境
                val srcEnv = sourceEnv ?: environment ?: "android"
                val dstEnv = destEnv ?: environment ?: "android"

                val envInfo = formatEnvArrowInfo(srcEnv, dstEnv)
                s(R.string.toolreg_copy_file_desc, source, destination, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().copyFile(tool)
            }
    )

    // 创建目录
    handler.registerSuspendTool(
            name = "make_directory",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_make_directory_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().makeDirectory(tool)
            }
    )

    // 搜索文件
    handler.registerSuspendTool(
            name = "find_files",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val pattern = tool.parameters.find { it.name == "pattern" }?.value ?: "*"
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_find_files_desc, path, pattern, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().findFiles(tool)
            }
    )

    // 获取文件信息
    handler.registerSuspendTool(
            name = "file_info",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_file_info_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().fileInfo(tool)
            }
    )

    // 智能应用文件绑定
    handler.registerTool(
            name = "apply_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_apply_file_desc, path, envInfo)
            },
            executor =
                    object : ToolExecutor by SuspendToolExecutor(action = { tool ->
                        NetworkFileSystemTools.executeIfNetwork(context, tool)
                            ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                            ?: fileSystemTools().applyFile(tool).last()
                    }) {

                        override fun invokeAndStream(
                                tool: AITool
                        ): kotlinx.coroutines.flow.Flow<ToolResult> {
                            return kotlinx.coroutines.flow.flow {
                                val routed = NetworkFileSystemTools.executeIfNetwork(context, tool)
                                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                                if (routed != null) emit(routed) else fileSystemTools().applyFile(tool).collect { emit(it) }
                            }
                        }
                    }
    )

    handler.registerSuspendTool(
            name = "create_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                "Create file $path$envInfo"
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().createFile(tool)
            }
    )

    handler.registerSuspendTool(
            name = "edit_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                "Edit file $path$envInfo"
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().editFile(tool)
            }
    )

    // 压缩文件/目录
    handler.registerSuspendTool(
            name = "zip_files",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value ?: ""
                val destination = tool.parameters.find { it.name == "destination" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_zip_files_desc, source, destination, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().zipFiles(tool)
            }
    )

    // 解压缩文件
    handler.registerSuspendTool(
            name = "unzip_files",
            descriptionGenerator = { tool ->
                val source = tool.parameters.find { it.name == "source" }?.value ?: ""
                val destination = tool.parameters.find { it.name == "destination" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_unzip_files_desc, source, destination, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().unzipFiles(tool)
            }
    )

    // 打开文件
    handler.registerSuspendTool(
            name = "open_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_open_file_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().openFile(tool)
            }
    )

    // 分享文件
    handler.registerSuspendTool(
            name = "share_file",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_share_file_desc, path, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool)
                    ?: SandboxFileSystemTools.executeIfSandbox(context, tool)
                    ?: fileSystemTools().shareFile(tool)
            }
    )

    // Grep代码搜索
    handler.registerSuspendTool(
            name = "grep_code",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val pattern = tool.parameters.find { it.name == "pattern" }?.value ?: ""
                val filePattern = tool.parameters.find { it.name == "file_pattern" }?.value
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                if (filePattern != null && filePattern != "*") {
                    s(R.string.toolreg_grep_code_with_file_pattern_desc, path, pattern, envInfo, filePattern)
                } else {
                    s(R.string.toolreg_grep_code_desc, path, pattern, envInfo)
                }
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool) ?: fileSystemTools().grepCode(tool)
            }
    )

    // Grep上下文搜索
    handler.registerSuspendTool(
            name = "grep_context",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                val intent = tool.parameters.find { it.name == "intent" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                val preview = if (intent.length > 40) "${intent.take(40)}..." else intent
                s(R.string.toolreg_grep_context_desc, path, preview, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool) ?: fileSystemTools().grepContext(tool)
            }
    )

    // 下载文件
    handler.registerSuspendTool(
            name = "download_file",
            descriptionGenerator = { tool ->
                val url = tool.parameters.find { it.name == "url" }?.value ?: ""
                val destination = tool.parameters.find { it.name == "destination" }?.value ?: ""
                val environment = tool.parameters.find { it.name == "environment" }?.value
                val envInfo = formatEnvInfo(environment)
                s(R.string.toolreg_download_file_desc, url, destination, envInfo)
            },
            executor = { tool ->
                NetworkFileSystemTools.executeIfNetwork(context, tool) ?: fileSystemTools().downloadFile(tool)
            }
    )
}
