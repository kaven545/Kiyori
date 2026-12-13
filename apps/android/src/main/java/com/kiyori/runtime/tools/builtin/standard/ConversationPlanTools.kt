package com.kiyori.runtime.tools.builtin.standard

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.kiyori.data.agent.ChatTaskDraft
import com.kiyori.data.agent.ChatTaskStatus
import com.kiyori.data.agent.ConversationWorkspaceRepository
import com.kiyori.data.agent.GoalStatus
import com.kiyori.data.agent.PlanAuthor
import com.kiyori.runtime.tools.ArtifactStorageAccess
import org.json.JSONArray
import org.json.JSONObject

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
        val mode = tool.param("mode")?.lowercase()?.ifBlank { "replace" } ?: "replace"
        val goalTitle = tool.param("goal")
        val goalDetails = tool.param("goal_details")
        val goalStatusRaw = tool.param("goal_status")
        val clearGoal = tool.param("clear_goal")?.equals("true", ignoreCase = true) == true
        val tasksJson = tool.param("tasks")
        val clearTasks = tool.param("clear_tasks")?.equals("true", ignoreCase = true) == true

        return try {
            if (mode != "get") {
                // 1. 目标更新（每个对话至多 1 个 Goal）
                when {
                    clearGoal -> repo.clearGoal(chatId)
                    !goalTitle.isNullOrBlank() -> {
                        val existing = repo.getPlan(chatId).goal
                        val status = if (!goalStatusRaw.isNullOrBlank()) {
                            GoalStatus.parse(goalStatusRaw)
                        } else {
                            existing?.goalStatus ?: GoalStatus.ACTIVE
                        }
                        repo.setGoal(
                            chatId = chatId,
                            title = goalTitle,
                            details = goalDetails ?: existing?.details.orEmpty(),
                            status = status,
                            author = PlanAuthor.AI,
                        )
                    }
                    !goalStatusRaw.isNullOrBlank() -> {
                        repo.updateGoalStatus(
                            chatId = chatId,
                            status = GoalStatus.parse(goalStatusRaw),
                            author = PlanAuthor.AI,
                        )
                    }
                }

                // 2. 任务清单更新（绑定当前对话，由 AI 拆解与推进）
                when {
                    clearTasks -> repo.clearTasks(chatId)
                    mode == "update_status" -> {
                        val targetIndex = tool.param("index")?.toIntOrNull()
                        val targetTitle = tool.param("title")?.trim().orEmpty()
                        val targetStatus = ChatTaskStatus.parse(tool.param("status"))
                        val targetNote = tool.param("note")
                        val existing = repo.getPlan(chatId).tasks
                        val matched = when {
                            targetIndex != null && targetIndex in 1..existing.size -> existing[targetIndex - 1]
                            targetTitle.isNotEmpty() -> existing.firstOrNull { it.title.equals(targetTitle, ignoreCase = true) }
                                ?: existing.firstOrNull { it.title.contains(targetTitle, ignoreCase = true) }
                            else -> null
                        }
                        if (matched == null) {
                            return ToolResult(
                                toolName = tool.name,
                                success = false,
                                result = StringResultData(""),
                                error = "Task not found for update_status. Provide a valid 1-based index or matching title.",
                            )
                        }
                        repo.updateTask(
                            taskId = matched.taskId,
                            status = targetStatus,
                            note = targetNote,
                        )
                    }
                    !tasksJson.isNullOrBlank() -> {
                        val drafts = parseTaskDrafts(tasksJson)
                        if (mode == "append") {
                            repo.appendTasks(chatId, drafts, author = PlanAuthor.AI)
                        } else {
                            repo.replaceTasks(chatId, drafts, author = PlanAuthor.AI)
                        }
                    }
                }
            }

            val payload = buildSnapshotJson(repo, chatId)
            ToolResult(
                toolName = tool.name,
                success = true,
                result = StringResultData(payload.toString()),
            )
        } catch (error: IllegalArgumentException) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = error.message ?: "Invalid plan parameters",
            )
        } catch (error: Exception) {
            ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Failed to update conversation plan: ${error.message ?: error.javaClass.simpleName}",
            )
        }
    }

    private fun AITool.param(name: String): String? =
        parameters.firstOrNull { it.name == name }?.value?.trim()

    internal fun parseTaskDrafts(raw: String): List<ChatTaskDraft> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        if (trimmed.startsWith("[")) {
            val array = JSONArray(trimmed)
            val result = mutableListOf<ChatTaskDraft>()
            for (i in 0 until array.length()) {
                when (val item = array.get(i)) {
                    is String -> {
                        if (item.isNotBlank()) {
                            result += ChatTaskDraft(title = item.trim())
                        }
                    }
                    is JSONObject -> {
                        val title = item.optString("title").trim()
                        if (title.isNotEmpty()) {
                            result += ChatTaskDraft(
                                title = title,
                                status = ChatTaskStatus.parse(item.optString("status")),
                                note = item.optString("note").trim(),
                            )
                        }
                    }
                }
            }
            return result
        }
        // 容错：若模型传入多行纯文本列表，按行解析为待处理任务
        return trimmed.lineSequence()
            .map { line -> line.trim().removePrefix("-").removePrefix("*").trim() }
            .filter { it.isNotEmpty() }
            .map { ChatTaskDraft(title = it) }
            .toList()
    }

    private suspend fun buildSnapshotJson(
        repo: ConversationWorkspaceRepository,
        chatId: String,
    ): JSONObject {
        val plan = repo.getPlan(chatId)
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
        root.put("totalCount", plan.totalTasks)
        return root
    }
}
