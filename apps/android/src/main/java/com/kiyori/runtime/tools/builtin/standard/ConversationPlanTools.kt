package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.agent.ChatPlanSnapshot
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.GoalStatus
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.data.agent.PlanTaskMutation
import com.kiyori.runtime.tools.ArtifactStorageAccess
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 供 AI 在当前对话内自主维护 Goal（目标）与 Tasks（任务拆解清单）的内置工具。
 * 严格绑定当前回合的 callerChatId，只操作本对话元数据，不触碰文件系统或外部权限。
 */
internal object ConversationPlanTools {
    const val TOOL_NAME = "manage_conversation_plan"

    suspend fun execute(context: Context, tool: AITool): ToolResult {
        val chatId = ArtifactStorageAccess.currentChatId()?.takeIf { it.isNotBlank() }
            ?: return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "No active conversation context for manage_conversation_plan.",
            )

        val repo = ConversationWorkspaceRepository(AppDatabase.getDatabase(context))
        return executeForChat(repo = repo, chatId = chatId, tool = tool)
    }

    internal suspend fun executeForChat(
        repo: ConversationWorkspaceRepository,
        chatId: String,
        tool: AITool,
    ): ToolResult {
        val mode = tool.param("mode")?.lowercase()?.ifBlank { "replace" } ?: "replace"
        return try {
            val snapshot = if (mode == "get") {
                repo.getPlan(chatId)
            } else {
                require(mode == "replace" || mode == "append" || mode == "update_status") {
                    "Invalid mode. Use replace, append, update_status or get."
                }
                val explicitGoalStatus = tool.param("goal_status")?.takeIf { it.isNotBlank() }?.let {
                    requireNotNull(GoalStatus.parseOrNull(it)) { "Invalid goal_status." }
                }
                val tasksJson = tool.param("tasks")
                val taskMutation = when {
                    tool.flag("clear_tasks") -> PlanTaskMutation.Clear
                    mode == "update_status" -> PlanTaskMutation.UpdateStatus(
                        index = tool.param("index")?.takeIf { it.isNotBlank() }?.let {
                            requireNotNull(it.toIntOrNull()) { "Invalid task index." }
                        },
                        title = tool.param("title").orEmpty(),
                        status = parseStatus(tool.param("status")),
                        note = tool.param("note"),
                    )
                    !tasksJson.isNullOrBlank() -> {
                        val drafts = parseTaskDrafts(tasksJson)
                        if (mode == "append") PlanTaskMutation.Append(drafts)
                        else PlanTaskMutation.Replace(drafts)
                    }
                    else -> PlanTaskMutation.None
                }
                repo.applyPlanUpdate(
                    chatId = chatId,
                    clearGoal = tool.flag("clear_goal"),
                    goalTitle = tool.param("goal"),
                    goalDetails = tool.param("goal_details"),
                    explicitGoalStatus = explicitGoalStatus,
                    taskMutation = taskMutation,
                    author = PlanAuthor.AI,
                )
            }

            val payload = buildSnapshotJson(repo, chatId, snapshot)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(payload.toString()),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: IllegalArgumentException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = error.message ?: "Invalid plan parameters",
            )
        } catch (_: JSONException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Invalid JSON task list.",
            )
        } catch (error: Exception) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update conversation plan: ${error.javaClass.simpleName}",
            )
        }
    }

    private fun AITool.param(name: String): String? =
        parameters.firstOrNull { it.name == name }?.value?.trim()

    private fun AITool.flag(name: String): Boolean = when (param(name)?.lowercase()) {
        "true" -> true
        null, "", "false" -> false
        else -> throw IllegalArgumentException("Invalid $name. Use true or false.")
    }

    private fun parseStatus(raw: String?): ChatTaskStatus? =
        raw?.takeIf { it.isNotBlank() }?.let {
            requireNotNull(ChatTaskStatus.parseOrNull(it)) { "Invalid task status." }
        }

    internal fun parseTaskDrafts(raw: String): List<ChatTaskDraft> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[")) {
            val reader = JSONTokener(trimmed)
            val array = reader.nextValue() as? JSONArray
            require(array != null && reader.nextClean() == '\u0000') { "Provide a single JSON task array." }
            // 不可把非法列表过滤成空列表，否则默认 replace 会清空原有计划。
            return List(array.length()) { i ->
                val item = array.get(i)
                val title = when (item) {
                    is String -> item
                    is JSONObject -> item.opt("title") as? String
                    else -> null
                }
                require(!title.isNullOrBlank()) { "Task ${i + 1} requires a non-empty title." }
                val fields = item as? JSONObject
                ChatTaskDraft(
                    title = title.trim(),
                    status = parseStatus(fields?.optString("status")) ?: ChatTaskStatus.PENDING,
                    note = fields?.optString("note")?.trim().orEmpty(),
                )
            }
        }
        require(!trimmed.startsWith("{")) { "Provide a JSON array of tasks." }
        // 保留多行纯文本列表的既有输入形式。
        return trimmed.lineSequence()
            .map { line -> line.trim().removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotEmpty() }
            .map { ChatTaskDraft(title = it) }
            .toList()
            .also { require(it.isNotEmpty()) { "Provide a non-empty task list or use clear_tasks." } }
    }

    private suspend fun buildSnapshotJson(
        repo: ConversationWorkspaceRepository,
        chatId: String,
        plan: ChatPlanSnapshot,
    ): JSONObject {
        val projectWithFolders = repo.projects.getProjectForChatWithFolders(chatId)
        val root = JSONObject()
        root.put("chatId", chatId)
        if (projectWithFolders != null) {
            val projectJson = JSONObject()
            projectJson.put("projectId", projectWithFolders.project.projectId)
            projectJson.put("title", projectWithFolders.project.title)
            if (projectWithFolders.project.description.isNotBlank()) {
                projectJson.put("description", projectWithFolders.project.description)
            }
            val foldersArray = JSONArray()
            projectWithFolders.folders.forEach { foldersArray.put(it.path) }
            projectJson.put("folders", foldersArray)
            root.put("project", projectJson)
        }
        if (plan.goal != null) {
            val goalJson = JSONObject()
            goalJson.put("title", plan.goal.title)
            goalJson.put("status", plan.goal.status.lowercase())
            if (plan.goal.details.isNotBlank()) {
                goalJson.put("details", plan.goal.details)
            }
            root.put("goal", goalJson)
        }
        val tasksArray = JSONArray()
        plan.tasks.forEachIndexed { index, task ->
            val obj = JSONObject()
            obj.put("index", index + 1)
            obj.put("title", task.title)
            obj.put("status", task.status.lowercase())
            if (task.note.isNotBlank()) {
                obj.put("note", task.note)
            }
            tasksArray.put(obj)
        }
        root.put("tasks", tasksArray)
        root.put("resolvedCount", plan.resolvedTasks)
        root.put("blockedCount", plan.blockedCount)
        root.put("totalCount", plan.totalTasks)
        return root
    }
}
