package com.kiyori.runtime.tools

import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.runtime.tools.builtin.ToolGetter
import kotlinx.coroutines.flow.flow

internal fun ToolRegistrationContext.registerSettingsAndAiTools() {
    handler.registerSuspendTool(
            name = com.kiyori.runtime.tools.builtin.standard.ConversationPlanTools.TOOL_NAME,
            descriptionGenerator = { tool ->
                val mode = tool.parameters.find { it.name == "mode" }?.value?.ifBlank { "replace" } ?: "replace"
                "Update current conversation goal and task plan ($mode)"
            },
            executor = { tool ->
                com.kiyori.runtime.tools.builtin.standard.ConversationPlanTools.execute(context, tool)
            }
    )

    handler.registerSuspendTool(
            name = com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.SPAWN,
            descriptionGenerator = { tool ->
                val task = tool.parameters.find { it.name == "task" }?.value?.trim().orEmpty()
                if (task.isNotEmpty()) "Spawn subagent: $task" else "Spawn subagent"
            },
            executor = { tool ->
                com.kiyori.runtime.extensions.plugins.subagent.SubagentTools.executeSpawn(
                    context,
                    tool,
                    com.kiyori.data.agent.SubagentSpawnType.FRESH,
                )
            }
    )

    handler.registerSuspendTool(
            name = com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.FORK,
            descriptionGenerator = { tool ->
                val task = tool.parameters.find { it.name == "task" }?.value?.trim().orEmpty()
                if (task.isNotEmpty()) "Fork subagent: $task" else "Fork subagent"
            },
            executor = { tool ->
                com.kiyori.runtime.extensions.plugins.subagent.SubagentTools.executeSpawn(
                    context,
                    tool,
                    com.kiyori.data.agent.SubagentSpawnType.FORK,
                )
            }
    )

    handler.registerSuspendTool(
            name = com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.MESSAGE,
            descriptionGenerator = { tool ->
                val target = tool.parameters.find { it.name == "subagent_id" }?.value?.trim().orEmpty()
                if (target.isNotEmpty()) "Message subagent $target" else "Message subagent"
            },
            executor = { tool ->
                com.kiyori.runtime.extensions.plugins.subagent.SubagentTools.executeMessage(context, tool)
            }
    )

    handler.registerSuspendTool(
            name = com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.CHECK,
            descriptionGenerator = { tool ->
                val target = tool.parameters.find { it.name == "subagent_id" }?.value?.trim().orEmpty()
                if (target.isNotEmpty()) "Check subagent $target" else "Check subagents"
            },
            executor = { tool ->
                com.kiyori.runtime.extensions.plugins.subagent.SubagentTools.executeCheck(context, tool)
            }
    )

    handler.registerSuspendTool(
            name = com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.INTERRUPT,
            descriptionGenerator = { tool ->
                val target = tool.parameters.find { it.name == "subagent_id" }?.value?.trim().orEmpty()
                if (target.isNotEmpty()) "Interrupt subagent $target" else "Interrupt subagent"
            },
            executor = { tool ->
                com.kiyori.runtime.extensions.plugins.subagent.SubagentTools.executeInterrupt(context, tool)
            }
    )

    handler.registerSuspendTool(
            name = com.kiyori.runtime.extensions.plugins.subagent.SubagentToolNames.LIST_MODELS,
            descriptionGenerator = { _ -> "List allowed subagent models" },
            executor = { tool ->
                com.kiyori.runtime.extensions.plugins.subagent.SubagentTools.executeListModels(context, tool)
            }
    )

    handler.registerTool(
            name = "read_environment_variable",
            descriptionGenerator = { tool ->
                val key = tool.parameters.find { it.name == "key" }?.value ?: ""
                "Read environment variable: $key"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.readEnvironmentVariable(tool)
            }
    )

    handler.registerTool(
            name = "write_environment_variable",
            descriptionGenerator = { tool ->
                val key = tool.parameters.find { it.name == "key" }?.value ?: ""
                val value = tool.parameters.find { it.name == "value" }?.value
                val mode = if (value.isNullOrBlank()) "clear" else "set"
                "Write environment variable: $key ($mode)"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.writeEnvironmentVariable(tool)
            }
    )

    handler.registerTool(
            name = "list_sandbox_packages",
            descriptionGenerator = { _ ->
                "List sandbox packages and their enabled states"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                val packageManager = handler.getOrCreatePackageManager()
                softwareSettingsTools.listSandboxPackages(tool, packageManager)
            }
    )

    handler.registerTool(
            name = "set_sandbox_package_enabled",
            descriptionGenerator = { tool ->
                val packageName = tool.parameters.find { it.name == "package_name" }?.value ?: ""
                val enabled = tool.parameters.find { it.name == "enabled" }?.value ?: ""
                "Set sandbox package enabled state: $packageName -> $enabled"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                val packageManager = handler.getOrCreatePackageManager()
                softwareSettingsTools.setSandboxPackageEnabled(tool, packageManager)
            }
    )

    handler.registerTool(
            name = "execute_sandbox_script_direct",
            descriptionGenerator = { tool ->
                val sourcePath = tool.parameters.find { it.name == "source_path" }?.value?.trim().orEmpty()
                val hasInlineCode =
                        tool.parameters.find { it.name == "source_code" }?.value?.isNotBlank() == true
                val label =
                        tool.parameters.find { it.name == "script_label" }?.value?.trim().orEmpty()
                val target =
                        when {
                            sourcePath.isNotBlank() -> sourcePath
                            label.isNotBlank() -> label
                            hasInlineCode -> "inline code"
                            else -> "sandbox script"
                        }
                "Execute sandbox script directly: $target"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.executeSandboxScriptDirect(tool)
            }
    )

    handler.registerSuspendTool(
            name = "restart_mcp_with_logs",
            descriptionGenerator = { tool ->
                val timeoutMs = tool.parameters.find { it.name == "timeout_ms" }?.value ?: "120000"
                "Restart MCP startup and return per-plugin logs (timeout=${timeoutMs}ms)"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.restartMcpWithLogs(tool)
            }
    )

    handler.registerSuspendTool(
            name = "get_speech_services_config",
            descriptionGenerator = { _ ->
                "Get current TTS/STT speech services configuration"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.getSpeechServicesConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "set_speech_services_config",
            descriptionGenerator = { _ ->
                "Update TTS/STT speech services configuration"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.setSpeechServicesConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "test_tts_playback",
            descriptionGenerator = { tool ->
                val text = tool.parameters.find { it.name == "text" }?.value.orEmpty()
                val preview = text.take(24).replace('\n', ' ')
                "Play one TTS test utterance using current speech settings: $preview"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.testTtsPlayback(tool)
            }
    )

    handler.registerSuspendTool(
            name = "list_model_configs",
            descriptionGenerator = { _ ->
                "List all model configs and current function-to-config mappings"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.listModelConfigs(tool)
            }
    )

    handler.registerSuspendTool(
            name = "create_model_config",
            descriptionGenerator = { tool ->
                val name = tool.parameters.find { it.name == "name" }?.value ?: "New Model Config"
                "Create model config: $name"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.createModelConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "update_model_config",
            descriptionGenerator = { tool ->
                val configId = tool.parameters.find { it.name == "config_id" }?.value ?: ""
                "Update model config: $configId"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.updateModelConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "delete_model_config",
            descriptionGenerator = { tool ->
                val configId = tool.parameters.find { it.name == "config_id" }?.value ?: ""
                "Delete model config: $configId"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.deleteModelConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "list_function_model_configs",
            descriptionGenerator = { _ ->
                "List function model bindings only (function -> config_id + model_index)"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.listFunctionModelConfigs(tool)
            }
    )

    handler.registerSuspendTool(
            name = "get_function_model_config",
            descriptionGenerator = { tool ->
                val functionType = tool.parameters.find { it.name == "function_type" }?.value ?: ""
                "Get function model config: $functionType"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.getFunctionModelConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "set_function_model_config",
            descriptionGenerator = { tool ->
                val functionType = tool.parameters.find { it.name == "function_type" }?.value ?: ""
                val configId = tool.parameters.find { it.name == "config_id" }?.value ?: ""
                val modelIndex = tool.parameters.find { it.name == "model_index" }?.value ?: "0"
                "Set function model config: $functionType -> $configId (model_index=$modelIndex)"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.setFunctionModelConfig(tool)
            }
    )

    handler.registerSuspendTool(
            name = "test_model_config_connection",
            descriptionGenerator = { tool ->
                val configId = tool.parameters.find { it.name == "config_id" }?.value ?: ""
                val modelIndex = tool.parameters.find { it.name == "model_index" }?.value ?: "0"
                "Test model config connection: $configId (model_index=$modelIndex)"
            },
            executor = { tool ->
                val softwareSettingsTools = ToolGetter.getSoftwareSettingsModifyTools(context)
                softwareSettingsTools.testModelConfigConnection(tool)
            }
    )

    handler.registerSuspendTool(
            name = "list_character_cards_settings",
            descriptionGenerator = { _ ->
                "List full character card settings and the active character card"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.listCharacterCards(tool)
            }
    )

    handler.registerSuspendTool(
            name = "get_character_card",
            descriptionGenerator = { tool ->
                val characterCardId =
                        tool.parameters.find { it.name == "character_card_id" }?.value ?: ""
                "Get character card settings: $characterCardId"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.getCharacterCard(tool)
            }
    )

    handler.registerSuspendTool(
            name = "create_character_card",
            descriptionGenerator = { tool ->
                val name = tool.parameters.find { it.name == "name" }?.value ?: ""
                "Create character card: $name"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.createCharacterCard(tool)
            }
    )

    handler.registerSuspendTool(
            name = "update_character_card",
            descriptionGenerator = { tool ->
                val characterCardId =
                        tool.parameters.find { it.name == "character_card_id" }?.value ?: ""
                "Update character card: $characterCardId"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.updateCharacterCard(tool)
            }
    )

    handler.registerSuspendTool(
            name = "delete_character_card",
            descriptionGenerator = { tool ->
                val characterCardId =
                        tool.parameters.find { it.name == "character_card_id" }?.value ?: ""
                "Delete character card: $characterCardId"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.deleteCharacterCard(tool)
            }
    )

    handler.registerSuspendTool(
            name = "set_active_character_card",
            descriptionGenerator = { tool ->
                val characterCardId =
                        tool.parameters.find { it.name == "character_card_id" }?.value ?: ""
                "Set active character card: $characterCardId"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.setActiveCharacterCard(tool)
            }
    )

    handler.registerSuspendTool(
            name = "clear_active_character_card",
            descriptionGenerator = { _ -> "Clear the active character card" },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.clearActiveCharacterCard(tool)
            }
    )

    handler.registerSuspendTool(
            name = "import_character_card_from_tavern_json",
            descriptionGenerator = { _ -> "Import one character card from Tavern JSON" },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.importCharacterCardFromTavernJson(tool)
            }
    )

    handler.registerSuspendTool(
            name = "export_character_card_to_tavern_json",
            descriptionGenerator = { tool ->
                val characterCardId =
                        tool.parameters.find { it.name == "character_card_id" }?.value ?: ""
                "Export character card to Tavern JSON: $characterCardId"
            },
            executor = { tool ->
                val characterCardTools = ToolGetter.getCharacterCardSettingsTools(context)
                characterCardTools.exportCharacterCardToTavernJson(tool)
            }
    )

    com.kiyori.runtime.extensions.plugins.PluginRegistry.registerNativeTools(handler, context)

    // Register the document-level profile update. The normal tool confirmation UI is the safety
    // boundary; unlike the released analyzer, no background process may rewrite user.md.
    handler.registerSuspendTool(
            name = "update_user_profile",
            descriptionGenerator = { tool ->
                s(
                        R.string.toolreg_update_user_profile_desc,
                        "user.md"
                )
            },
            executor = { tool ->
                val memoryTool = ToolGetter.getMemoryQueryToolExecutor(context)
                memoryTool.invokeSuspend(tool)
            }
    )

    // Compatibility for released packages and persisted calls. It is intentionally absent from
    // the current system-tool prompt, so new conversations use only update_user_profile.
    handler.registerSuspendTool(
            name = "update_user_preferences",
            descriptionGenerator = {
                s(R.string.toolreg_update_user_profile_desc, "user.md")
            },
            executor = { tool ->
                ToolGetter.getMemoryQueryToolExecutor(context).invokeSuspend(tool)
            }
    )

    // 工作流工具
    val workflowTools = ToolGetter.getWorkflowTools(context)

    // 获取所有工作流
    handler.registerSuspendTool(
            name = "get_all_workflows",
            descriptionGenerator = { _ -> s(R.string.toolreg_get_all_workflows_desc) },
            executor = { tool -> workflowTools.getAllWorkflows(tool) }
    )

    // 创建工作流
    handler.registerSuspendTool(
            name = "create_workflow",
            descriptionGenerator = { tool ->
                val name = tool.parameters.find { it.name == "name" }?.value ?: ""
                s(R.string.toolreg_create_workflow_desc, name)
            },
            executor = { tool -> workflowTools.createWorkflow(tool) }
    )

    // 获取工作流详情
    handler.registerSuspendTool(
            name = "get_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                s(R.string.toolreg_get_workflow_desc, id)
            },
            executor = { tool -> workflowTools.getWorkflow(tool) }
    )

    // 更新工作流
    handler.registerSuspendTool(
            name = "update_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                val name = tool.parameters.find { it.name == "name" }?.value
                if (name != null) {
                    s(R.string.toolreg_update_workflow_with_name_desc, id, name)
                } else {
                    s(R.string.toolreg_update_workflow_desc, id)
                }
            },
            executor = { tool -> workflowTools.updateWorkflow(tool) }
    )

    // 差异更新工作流
    handler.registerSuspendTool(
            name = "patch_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                s(R.string.toolreg_patch_workflow_desc, id)
            },
            executor = { tool -> workflowTools.patchWorkflow(tool) }
    )

    // 启用工作流
    handler.registerSuspendTool(
            name = "enable_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                s(R.string.toolreg_enable_workflow_desc, id)
            },
            executor = { tool -> workflowTools.enableWorkflow(tool) }
    )

    // 禁用工作流
    handler.registerSuspendTool(
            name = "disable_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                s(R.string.toolreg_disable_workflow_desc, id)
            },
            executor = { tool -> workflowTools.disableWorkflow(tool) }
    )

    // 删除工作流
    handler.registerSuspendTool(
            name = "delete_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                s(R.string.toolreg_delete_workflow_desc, id)
            },
            executor = { tool -> workflowTools.deleteWorkflow(tool) }
    )

    // 触发工作流执行
    handler.registerSuspendTool(
            name = "trigger_workflow",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "workflow_id" }?.value ?: ""
                s(R.string.toolreg_trigger_workflow_desc, id)
            },
            executor = { tool -> workflowTools.triggerWorkflow(tool) }
    )

    // 对话管理工具
    val chatManagerTool = ToolGetter.getChatManagerTool(context)

    // 启动聊天服务
    handler.registerSuspendTool(
            name = "start_chat_service",
            descriptionGenerator = { _ -> s(R.string.toolreg_start_chat_service_desc) },
            executor = { tool -> chatManagerTool.startChatService(tool) }
    )

    // 停止聊天服务
    handler.registerSuspendTool(
            name = "stop_chat_service",
            descriptionGenerator = { _ -> s(R.string.toolreg_stop_chat_service_desc) },
            executor = { tool -> chatManagerTool.stopChatService(tool) }
    )

    // 新建对话
    handler.registerSuspendTool(
            name = "create_new_chat",
            descriptionGenerator = { tool ->
                val group = tool.parameters.find { it.name == "group" }?.value
                if (group.isNullOrBlank()) {
                    s(R.string.toolreg_create_new_chat_desc)
                } else {
                    s(R.string.toolreg_create_new_chat_in_group_desc, group)
                }
            },
            executor = { tool -> chatManagerTool.createNewChat(tool) }
    )

    // 列出所有对话
    handler.registerSuspendTool(
            name = "list_chats",
            descriptionGenerator = { _ -> s(R.string.toolreg_list_chats_desc) },
            executor = { tool -> chatManagerTool.listChats(tool) }
    )

    // 查找对话
    handler.registerSuspendTool(
            name = "find_chat",
            descriptionGenerator = { tool ->
                val query = tool.parameters.find { it.name == "query" }?.value ?: ""
                s(R.string.toolreg_find_chat_desc, query)
            },
            executor = { tool -> chatManagerTool.findChat(tool) }
    )

    // 查询对话输入状态
    handler.registerSuspendTool(
            name = "agent_status",
            descriptionGenerator = { tool ->
                val chatId = tool.parameters.find { it.name == "chat_id" }?.value ?: ""
                s(R.string.toolreg_agent_status_desc, chatId)
            },
            executor = { tool -> chatManagerTool.agentStatus(tool) }
    )

    // 切换对话
    handler.registerSuspendTool(
            name = "switch_chat",
            descriptionGenerator = { tool ->
                val chatId = tool.parameters.find { it.name == "chat_id" }?.value ?: ""
                s(R.string.toolreg_switch_chat_desc, chatId)
            },
            executor = { tool -> chatManagerTool.switchChat(tool) }
    )

    // 更新对话标题
    handler.registerSuspendTool(
            name = "update_chat_title",
            descriptionGenerator = { tool ->
                val chatId = tool.parameters.find { it.name == "chat_id" }?.value ?: ""
                s(R.string.toolreg_update_chat_title_desc, chatId)
            },
            executor = { tool -> chatManagerTool.updateChatTitle(tool) }
    )

    // 删除对话
    handler.registerSuspendTool(
            name = "delete_chat",
            descriptionGenerator = { tool ->
                val chatId = tool.parameters.find { it.name == "chat_id" }?.value ?: ""
                s(R.string.toolreg_delete_chat_desc, chatId)
            },
            executor = { tool -> chatManagerTool.deleteChat(tool) }
    )

    // 发送消息给AI
    handler.registerSuspendTool(
            name = "send_message_to_ai",
            descriptionGenerator = { tool ->
                val message = tool.parameters.find { it.name == "message" }?.value ?: ""
                val preview = if (message.length > 30) "${message.take(30)}..." else message
                s(R.string.toolreg_send_message_to_ai_desc, preview)
            },
            executor = { tool -> chatManagerTool.sendMessageToAI(tool) }
    )

    handler.registerTool(
            name = "send_message_to_ai_streaming",
            descriptionGenerator = { tool ->
                val message = tool.parameters.find { it.name == "message" }?.value ?: ""
                val preview = if (message.length > 30) "${message.take(30)}..." else message
                s(R.string.toolreg_send_message_to_ai_desc, preview)
            },
            executor =
                    object : ToolExecutor by SuspendToolExecutor(action = { tool -> chatManagerTool.sendMessageToAI(tool) }) {

                        override fun invokeAndStream(
                                tool: AITool
                        ): kotlinx.coroutines.flow.Flow<ToolResult> {
                            return chatManagerTool.sendMessageToAIStream(tool)
                        }
                    }
    )

    // 列出所有角色卡
    handler.registerSuspendTool(
            name = "call_chat_model",
            descriptionGenerator = { tool ->
                s(R.string.toolreg_call_chat_model_desc, tool.parameters.find { it.name == "function_type" }?.value.orEmpty())
            },
            executor = { tool -> chatManagerTool.callChatModel(tool) }
    )

    handler.registerSuspendTool(
            name = "list_character_cards",
            descriptionGenerator = { _ -> s(R.string. toolreg_list_character_cards_desc) },
            executor = { tool -> chatManagerTool.listCharacterCards(tool) }
    )

    handler.registerSuspendTool(
            name = "get_chat_messages",
            descriptionGenerator = { tool ->
                val chatId = tool.parameters.find { it.name == "chat_id" }?.value ?: ""
                val order = tool.parameters.find { it.name == "order" }?.value
                val limit = tool.parameters.find { it.name == "limit" }?.value
                val orderInfo = if (!order.isNullOrBlank()) " ($order)" else ""
                val limitInfo = if (!limit.isNullOrBlank()) " ($limit)" else ""
                s(R.string.toolreg_get_chat_messages_desc, chatId, orderInfo, limitInfo)
            },
            executor = { tool -> chatManagerTool.getChatMessages(tool) }
    )

    handler.registerSuspendTool(
            name = "get_chat_messages_range",
            descriptionGenerator = { tool ->
                val chatId = tool.parameters.find { it.name == "chat_id" }?.value ?: ""
                val order = tool.parameters.find { it.name == "order" }?.value
                val start = tool.parameters.find { it.name == "start" }?.value
                val end = tool.parameters.find { it.name == "end" }?.value
                val orderInfo = if (!order.isNullOrBlank()) " ($order)" else ""
                val rangeInfo = if (!start.isNullOrBlank() && !end.isNullOrBlank()) " ($start-$end)" else ""
                s(R.string.toolreg_get_chat_messages_desc, chatId, orderInfo, rangeInfo)
            },
            executor = { tool -> chatManagerTool.getChatMessagesRange(tool) }
    )

    val apiV2DomainTools = com.kiyori.runtime.tools.builtin.ToolPkgApiV2DomainTools(context)

    handler.registerSuspendTool(
            name = "media_register_from_path",
            descriptionGenerator = { tool ->
                val path = tool.parameters.find { it.name == "path" }?.value ?: ""
                "Register media file from path: $path"
            },
            executor = { tool -> apiV2DomainTools.registerMediaFromPath(tool) }
    )

    handler.registerSuspendTool(
            name = "models_list_summaries",
            descriptionGenerator = { _ -> "List configured model summaries" },
            executor = { tool -> apiV2DomainTools.listModelSummaries(tool) }
    )

    handler.registerSuspendTool(
            name = "tts_list_configs",
            descriptionGenerator = { _ -> "List configured TTS profiles" },
            executor = { tool -> apiV2DomainTools.listTtsConfigs(tool) }
    )

    handler.registerSuspendTool(
            name = "tts_get_current_config_id",
            descriptionGenerator = { _ -> "Read active TTS configuration id" },
            executor = { tool -> apiV2DomainTools.getTtsCurrentConfigId(tool) }
    )

    handler.registerSuspendTool(
            name = "tts_set_current_config_id",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "config_id" || it.name == "id" }?.value ?: ""
                "Set active TTS configuration: $id"
            },
            executor = { tool -> apiV2DomainTools.setTtsCurrentConfigId(tool) }
    )

    handler.registerSuspendTool(
            name = "theme_list_configs",
            descriptionGenerator = { _ -> "List host theme configurations" },
            executor = { tool -> apiV2DomainTools.listThemeConfigs(tool) }
    )

    handler.registerSuspendTool(
            name = "theme_apply_config",
            descriptionGenerator = { tool ->
                val id = tool.parameters.find { it.name == "id" }?.value ?: ""
                "Apply host theme configuration: $id"
            },
            executor = { tool -> apiV2DomainTools.applyThemeConfig(tool) }
    )

    handler.registerSuspendTool(
            name = "catalog_read_tool_sources",
            descriptionGenerator = { _ -> "Read canonical builtin, package, skill, and MCP tool sources" },
            executor = { tool -> apiV2DomainTools.readCatalogToolSources(tool, handler) }
    )

    handler.registerSuspendTool(
            name = "software_settings_exec",
            descriptionGenerator = { tool ->
                val args = tool.parameters.find { it.name == "args" }?.value ?: ""
                "Execute software settings command: $args"
            },
            executor = { tool -> apiV2DomainTools.execSoftwareSettingsCommand(tool, handler) }
    )

    handler.registerSuspendTool(
            name = "tool_permissions_check",
            descriptionGenerator = { tool ->
                val name = tool.parameters.find { it.name == "tool_name" }?.value ?: ""
                "Check tool permission level: $name"
            },
            executor = { tool -> apiV2DomainTools.checkToolPermission(tool, handler) }
    )

    handler.registerSuspendTool(
            name = "tool_permissions_list",
            descriptionGenerator = { _ -> "List tool permission rules" },
            executor = { tool -> apiV2DomainTools.listToolPermissionRules(tool, handler) }
    )

}
