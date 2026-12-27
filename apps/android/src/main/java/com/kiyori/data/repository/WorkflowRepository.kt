package com.kiyori.data.repository

import android.content.Context
import android.content.Intent
import com.ai.assistance.operit.R
import com.ai.assistance.operit.data.model.ExecutionStatus
import com.ai.assistance.operit.data.model.TriggerNode
import com.ai.assistance.operit.data.model.Workflow
import com.ai.assistance.operit.data.model.WorkflowExecutionRecord
import com.kiyori.platform.util.AppLogger
import com.kiyori.platform.util.OperitPaths
import com.kiyori.runtime.workflows.NodeExecutionState
import com.kiyori.runtime.workflows.WorkflowExecutor
import com.kiyori.runtime.workflows.WorkflowSchedule
import com.kiyori.runtime.workflows.WorkflowScheduler
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal enum class ScheduleSubmission { DISABLED, INVALID, REJECTED, REQUESTED }

internal class SavedWorkflowScheduleRejected(val savedWorkflow: Workflow, message: String) :
    IllegalStateException(message)

// 写文件失败向上传递。只有已写入的停用或移除才撤旧，有效请求由唯一工作名直接替换。
internal fun saveAndSchedule(
    schedule: WorkflowSchedule,
    save: () -> Unit,
    cancel: () -> Unit,
    request: (WorkflowSchedule.Request) -> Boolean
): ScheduleSubmission {
    if (schedule == WorkflowSchedule.Invalid) return ScheduleSubmission.INVALID
    save()
    return try {
        if (schedule is WorkflowSchedule.Request) {
            if (request(schedule)) ScheduleSubmission.REQUESTED else ScheduleSubmission.REJECTED
        } else {
            cancel()
            ScheduleSubmission.DISABLED
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        ScheduleSubmission.REJECTED
    }
}

/**
 * 工作流仓库
 * 负责工作流的持久化存储和管理
 */
class WorkflowRepository(private val context: Context) {
    
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        classDiscriminator = "__type"
    }
    
    // Lazy initialization to avoid WorkManager initialization issues during app startup
    private val scheduler by lazy { WorkflowScheduler(context) }
    
    companion object {
        private const val TAG = "WorkflowRepository"
        private const val EXECUTION_LOG_SUB_DIR = "_execution_logs"
        private const val MAX_EXECUTION_LOG_FILES_PER_WORKFLOW = 30

        private const val SPEECH_TRIGGER_CACHE_TTL_MS = 2000L
        private val speechTriggerLastFireAtMs = ConcurrentHashMap<String, Long>()

        @Volatile
        private var speechTriggerCachedWorkflows: List<Workflow>? = null

        @Volatile
        private var speechTriggerCachedAtMs: Long = 0L

        val workflowUpdateEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        private val runningWorkflowLock = Any()
        private val runningWorkflowJobs = ConcurrentHashMap<String, MutableSet<Job>>()
        private val _runningWorkflowIds = MutableStateFlow<Set<String>>(emptySet())
        val runningWorkflowIds: StateFlow<Set<String>> = _runningWorkflowIds.asStateFlow()

        fun notifyWorkflowsChanged() {
            speechTriggerCachedWorkflows = null
            speechTriggerCachedAtMs = 0L
            workflowUpdateEvents.tryEmit(Unit)
        }

        private fun publishRunningWorkflowIdsLocked() {
            val emptyWorkflowIds = mutableListOf<String>()
            runningWorkflowJobs.forEach { (workflowId, jobs) ->
                jobs.removeAll { !it.isActive }
                if (jobs.isEmpty()) {
                    emptyWorkflowIds += workflowId
                }
            }
            emptyWorkflowIds.forEach(runningWorkflowJobs::remove)
            _runningWorkflowIds.value = runningWorkflowJobs.keys.toSet()
        }

        private fun registerRunningWorkflow(workflowId: String, job: Job) {
            synchronized(runningWorkflowLock) {
                runningWorkflowJobs.getOrPut(workflowId) { mutableSetOf() }.add(job)
                publishRunningWorkflowIdsLocked()
            }
        }

        private fun unregisterRunningWorkflow(workflowId: String, job: Job) {
            synchronized(runningWorkflowLock) {
                runningWorkflowJobs[workflowId]?.remove(job)
                publishRunningWorkflowIdsLocked()
            }
        }

        private fun getRunningWorkflowJobs(
            workflowId: String,
            targetJob: Job? = null
        ): List<Job> {
            synchronized(runningWorkflowLock) {
                publishRunningWorkflowIdsLocked()
                val jobs = runningWorkflowJobs[workflowId].orEmpty().filter { it.isActive }
                return if (targetJob == null) {
                    jobs
                } else {
                    jobs.filter { it === targetJob }
                }
            }
        }
    }
    
    /**
     * 获取工作流存储目录
     */
    private fun getWorkflowDirectory(): File {
        return OperitPaths.workflowDir()
    }
    
    /**
     * 获取工作流文件
     */
    private fun getWorkflowFile(workflowId: String): File {
        return File(getWorkflowDirectory(), "$workflowId.json")
    }

    private fun readWorkflowFile(file: File, workflowId: String = file.nameWithoutExtension): Workflow {
        val element = json.parseToJsonElement(file.readText())
        val workflowElement = JsonObject((element as JsonObject) + ("id" to JsonPrimitive(workflowId)))
        return json.decodeFromJsonElement(Workflow.serializer(), workflowElement)
    }

    private fun getExecutionLogDirectory(workflowId: String, createIfMissing: Boolean = true): File {
        val dir = File(getWorkflowDirectory(), "$EXECUTION_LOG_SUB_DIR/$workflowId")
        if (createIfMissing && !dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun saveExecutionRecord(record: WorkflowExecutionRecord) {
        try {
            val dir = getExecutionLogDirectory(record.workflowId)
            val safeRunId = record.runId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(dir, "${record.startedAt}_$safeRunId.json")
            file.writeText(json.encodeToString(record))

            val allFiles = dir.listFiles { f -> f.isFile && f.extension == "json" }?.toList().orEmpty()
            if (allFiles.size > MAX_EXECUTION_LOG_FILES_PER_WORKFLOW) {
                allFiles.sortedBy { it.lastModified() }
                    .take(allFiles.size - MAX_EXECUTION_LOG_FILES_PER_WORKFLOW)
                    .forEach { oldFile ->
                        runCatching { oldFile.delete() }
                    }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to save workflow execution record: ${record.workflowId}", e)
        }
    }

    private fun saveWorkflow(workflow: Workflow, creating: Boolean = false): Result<Workflow> {
        val submission = saveAndSchedule(
            schedule = WorkflowScheduler.prepareSchedule(workflow),
            save = { getWorkflowFile(workflow.id).writeText(json.encodeToString(workflow)) },
            cancel = { if (!creating) scheduler.cancelWorkflow(workflow.id) },
            request = { scheduler.requestSchedule(it) }
        )
        if (submission == ScheduleSubmission.INVALID) {
            return Result.failure(IllegalArgumentException(context.getString(R.string.workflow_error_cannot_schedule)))
        }
        notifyWorkflowsChanged()
        if (submission == ScheduleSubmission.REJECTED) {
            AppLogger.w(TAG, "Workflow saved, schedule change rejected")
            val message = context.getString(R.string.config_saved) + " · " +
                context.getString(R.string.workflow_error_schedule_failed)
            return Result.failure(SavedWorkflowScheduleRejected(workflow, message))
        }
        return Result.success(workflow)
    }
    
    /**
     * 获取所有工作流
     */
    suspend fun getAllWorkflows(): Result<List<Workflow>> = withContext(Dispatchers.IO) {
        try {
            val workflowDir = getWorkflowDirectory()
            val files = workflowDir.listFiles { file ->
                file.isFile && file.extension == "json"
            } ?: throw java.io.IOException(context.getString(R.string.workflow_load_failed))
            val workflows = files.mapNotNull { file ->
                try {
                    readWorkflowFile(file)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to parse workflow file: ${file.name}", e)
                    null
                }
            }.sortedByDescending { it.updatedAt }
            
            Result.success(workflows)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get all workflows", e)
            Result.failure(e)
        }
    }
    
    /**
     * 根据ID获取工作流
     */
    suspend fun getWorkflowById(id: String): Result<Workflow?> = withContext(Dispatchers.IO) {
        try {
            val file = getWorkflowFile(id)
            if (!file.exists()) {
                return@withContext Result.success(null)
            }
            
            val workflow = readWorkflowFile(file, id)
            Result.success(workflow)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get workflow by id: $id", e)
            Result.failure(e)
        }
    }

    suspend fun getLatestExecutionRecord(workflowId: String): Result<WorkflowExecutionRecord?> = withContext(Dispatchers.IO) {
        try {
            val dir = getExecutionLogDirectory(workflowId, createIfMissing = false)
            if (!dir.exists()) {
                return@withContext Result.success(null)
            }
            val latestFile =
                dir.listFiles { f -> f.isFile && f.extension == "json" }
                    ?.maxByOrNull { it.lastModified() }
                    ?: return@withContext Result.success(null)

            val content = latestFile.readText()
            val record = json.decodeFromString<WorkflowExecutionRecord>(content)
            Result.success(record)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get latest execution record for workflow: $workflowId", e)
            Result.failure(e)
        }
    }
    
    /**
     * 创建工作流
     */
    suspend fun createWorkflow(workflow: Workflow): Result<Workflow> = withContext(Dispatchers.IO) {
        try {
            require(workflow.id.isNotBlank()) { "Workflow id cannot be empty" }
            saveWorkflow(workflow, creating = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to create workflow", e)
            Result.failure(e)
        }
    }
    
    /**
     * 更新工作流
     */
    suspend fun updateWorkflow(workflow: Workflow): Result<Workflow> = withContext(Dispatchers.IO) {
        try {
            require(workflow.id.isNotBlank()) { "Workflow id cannot be empty" }
            saveWorkflow(workflow.copy(updatedAt = System.currentTimeMillis()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update workflow", e)
            Result.failure(e)
        }
    }

    suspend fun setWorkflowEnabled(id: String, enabled: Boolean): Result<Workflow> = withContext(Dispatchers.IO) {
        try {
            require(id.isNotBlank()) { "Workflow id cannot be empty" }
            val file = getWorkflowFile(id)
            if (!file.exists()) {
                return@withContext Result.failure(Exception(context.getString(R.string.workflow_not_found)))
            }

            val workflow = readWorkflowFile(file, id)
            saveWorkflow(workflow.copy(enabled = enabled))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update workflow enabled state", e)
            Result.failure(e)
        }
    }
    
    /**
     * 删除工作流
     */
    suspend fun deleteWorkflow(id: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            // Cancel schedule first
            unscheduleWorkflow(id)
            
            val file = getWorkflowFile(id)
            val deleted = if (file.exists()) {
                file.delete()
            } else {
                false
            }

            runCatching {
                val logDir = getExecutionLogDirectory(id, createIfMissing = false)
                if (logDir.exists()) {
                    logDir.deleteRecursively()
                }
            }
            
            AppLogger.d(TAG, "Workflow deleted: $id, success: $deleted")
            if (deleted) {
                notifyWorkflowsChanged()
            }
            Result.success(deleted)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to delete workflow", e)
            Result.failure(e)
        }
    }
    
    /**
     * 触发工作流执行
     * @param id 工作流ID
     * @param triggerNodeId 指定要触发的节点ID，如果为null则触发所有触发节点
     */
    suspend fun triggerWorkflow(
        id: String,
        triggerNodeId: String? = null,
        triggerExtras: Map<String, String> = emptyMap()
    ): Result<String> = triggerWorkflowInternal(
        id = id,
        triggerNodeId = triggerNodeId,
        triggerExtras = triggerExtras
    ) { nodeId, state ->
        AppLogger.d(TAG, "Node $nodeId state: $state")
    }
    
    /**
     * 触发工作流执行（带状态回调）
     * @param id 工作流ID
     * @param triggerNodeId 指定要触发的节点ID，如果为null则触发所有触发节点
     * @param onNodeStateChange 节点状态变化回调
     */
    suspend fun triggerWorkflowWithCallback(
        id: String,
        triggerNodeId: String? = null,
        triggerExtras: Map<String, String> = emptyMap(),
        onNodeStateChange: (nodeId: String, state: NodeExecutionState) -> Unit
    ): Result<String> = triggerWorkflowInternal(
        id = id,
        triggerNodeId = triggerNodeId,
        triggerExtras = triggerExtras,
        onNodeStateChange = onNodeStateChange
    )

    suspend fun cancelWorkflow(
        id: String,
        targetJob: Job? = null
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val jobs = getRunningWorkflowJobs(id, targetJob)
            if (jobs.isEmpty()) {
                return@withContext Result.success(false)
            }

            AppLogger.d(TAG, "Cancelling workflow execution: $id, jobs=${jobs.size}")
            jobs.forEach { job ->
                job.cancel(CancellationException(context.getString(R.string.workflow_execution_cancelled)))
            }
            Result.success(true)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to cancel workflow: $id", e)
            Result.failure(e)
        }
    }

    private suspend fun triggerWorkflowInternal(
        id: String,
        triggerNodeId: String? = null,
        triggerExtras: Map<String, String> = emptyMap(),
        onNodeStateChange: (nodeId: String, state: NodeExecutionState) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        val workflowResult = getWorkflowById(id)
        val workflow = workflowResult.getOrNull()

        if (workflow == null) {
            return@withContext Result.failure(Exception(context.getString(R.string.workflow_not_exist, id)))
        }

        if (!workflow.enabled) {
            return@withContext Result.failure(Exception(context.getString(R.string.workflow_disabled_message, workflow.name)))
        }

        if (getRunningWorkflowJobs(id).isNotEmpty()) {
            return@withContext Result.failure(Exception(context.getString(R.string.workflow_already_running, workflow.name)))
        }

        val workflowJob = currentCoroutineContext().job
        registerRunningWorkflow(id, workflowJob)

        try {
            AppLogger.d(TAG, "Triggering workflow: ${workflow.name} (${workflow.id})")
            if (triggerNodeId != null) {
                AppLogger.d(TAG, "With specific trigger node: $triggerNodeId")
            }

            updateExecutionStatus(id, ExecutionStatus.RUNNING, System.currentTimeMillis())

            val executor = WorkflowExecutor(context)
            val result = executor.executeWorkflow(workflow, triggerNodeId, triggerExtras, onNodeStateChange)
            result.executionRecord?.let { saveExecutionRecord(it) }

            val executionStatus = if (result.success) ExecutionStatus.SUCCESS else ExecutionStatus.FAILED
            updateExecutionStatistics(id, executionStatus, result.executionTime)

            if (result.success) {
                Result.success(context.getString(R.string.workflow_execute_success, workflow.name))
            } else {
                Result.failure(Exception(result.message))
            }
        } catch (e: CancellationException) {
            AppLogger.d(TAG, "Workflow execution cancelled: $id")
            withContext(NonCancellable) {
                updateExecutionStatus(id, ExecutionStatus.FAILED, System.currentTimeMillis())
            }
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to trigger workflow", e)
            updateExecutionStatus(id, ExecutionStatus.FAILED, System.currentTimeMillis())
            Result.failure(e)
        } finally {
            unregisterRunningWorkflow(id, workflowJob)
        }
    }
    
    /**
     * 更新工作流执行状态（仅状态和时间）
     */
    private suspend fun updateExecutionStatus(
        id: String,
        status: ExecutionStatus,
        executionTime: Long
    ) = withContext(Dispatchers.IO) {
        try {
            val workflowResult = getWorkflowById(id)
            val workflow = workflowResult.getOrNull() ?: return@withContext
            
            val updatedWorkflow = workflow.copy(
                lastExecutionStatus = status,
                lastExecutionTime = executionTime
            )
            
            val file = getWorkflowFile(id)
            val content = json.encodeToString(updatedWorkflow)
            file.writeText(content)
            
            AppLogger.d(TAG, "Workflow execution status updated: $id -> $status")
            notifyWorkflowsChanged()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update execution status", e)
        }
    }
    
    /**
     * 更新工作流执行统计信息
     */
    private suspend fun updateExecutionStatistics(
        id: String,
        status: ExecutionStatus,
        executionTime: Long
    ) = withContext(Dispatchers.IO) {
        try {
            val workflowResult = getWorkflowById(id)
            val workflow = workflowResult.getOrNull() ?: return@withContext
            
            val updatedWorkflow = workflow.copy(
                lastExecutionStatus = status,
                lastExecutionTime = executionTime,
                totalExecutions = workflow.totalExecutions + 1,
                successfulExecutions = if (status == ExecutionStatus.SUCCESS) {
                    workflow.successfulExecutions + 1
                } else {
                    workflow.successfulExecutions
                },
                failedExecutions = if (status == ExecutionStatus.FAILED) {
                    workflow.failedExecutions + 1
                } else {
                    workflow.failedExecutions
                }
            )
            
            val file = getWorkflowFile(id)
            val content = json.encodeToString(updatedWorkflow)
            file.writeText(content)
            
            AppLogger.d(TAG, "Workflow execution statistics updated: $id (total: ${updatedWorkflow.totalExecutions}, success: ${updatedWorkflow.successfulExecutions})")
            notifyWorkflowsChanged()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update execution statistics", e)
        }
    }
    
    /**
     * Schedule a workflow
     */
    fun scheduleWorkflow(id: String): Boolean {
        return try {
            val workflowResult = kotlinx.coroutines.runBlocking { getWorkflowById(id) }
            val workflow = workflowResult.getOrNull()
            
            if (workflow == null) {
                AppLogger.w(TAG, "Workflow not found for scheduling: $id")
                return false
            }
            
            scheduler.scheduleWorkflow(workflow)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to schedule workflow: $id", e)
            false
        }
    }
    
    /**
     * Unschedule a workflow
     */
    fun unscheduleWorkflow(id: String) {
        try {
            scheduler.cancelWorkflow(id)
            AppLogger.d(TAG, "Workflow unscheduled: $id")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to unschedule workflow: $id", e)
        }
    }
    
    /**
     * A valid request replaces its own unique work without cancelling first.
     */
    fun rescheduleWorkflow(id: String): Boolean {
        return scheduleWorkflow(id)
    }
    
    /**
     * Check if workflow is scheduled
     */
    suspend fun isWorkflowScheduled(id: String): Boolean {
        return try {
            scheduler.isWorkflowScheduled(id)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to check schedule status: $id", e)
            false
        }
    }
    
    /**
     * Get next execution time for a workflow
     */
    suspend fun getNextExecutionTime(id: String): Long? = withContext(Dispatchers.IO) {
        try {
            val workflowResult = getWorkflowById(id)
            val workflow = workflowResult.getOrNull() ?: return@withContext null
            scheduler.getNextExecutionTime(workflow)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get next execution time: $id", e)
            null
        }
    }


    /**
     * Finds and triggers workflows based on a Tasker event.
     * It checks all enabled workflows for a Tasker trigger node whose configuration matches the event data.
     *
     * @param params The list of parameters received from Tasker.
     */
    suspend fun triggerWorkflowsByTaskerEvent(params: List<String>?) = withContext(Dispatchers.IO) {
        if (params.isNullOrEmpty()) return@withContext

        AppLogger.d(TAG, "Checking for Tasker-triggered workflows with params: $params")
        val workflows = getAllWorkflows().getOrNull() ?: return@withContext

        coroutineScope {
            workflows.filter { it.enabled }.forEach { workflow ->
                workflow.nodes.forEach { node ->
                    if (node is TriggerNode && node.triggerType == "tasker") {
                        // Matching logic: The node's config expects a "command".
                        // It checks if any of the parameters from Tasker exactly matches this command.
                        // Example config: `{"command": "start_meeting"}`.
                        // This will match if any of the params from Tasker is "start_meeting" (case-insensitive).
                        val command = node.triggerConfig["command"]
                        if (command != null && params.any { it.equals(command, ignoreCase = true) }) {
                            AppLogger.d(TAG, "Tasker trigger matched for workflow '${workflow.name}' on node '${node.name}'. Triggering.")
                            launch {
                                triggerWorkflow(workflow.id, node.id)
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Finds and triggers workflows based on a received Intent.
     * It checks all enabled workflows for an Intent trigger node whose configuration matches the Intent's action.
     *
     * External broadcasts require Intent integration to be enabled and a valid auth_token (global or node-scoped),
     * enforce rate/dedup budgets, and strip secret credential extras before execution.
     *
     * @param intent The Intent received by the BroadcastReceiver.
     */
    suspend fun triggerWorkflowsByIntentEvent(intent: Intent) = withContext(Dispatchers.IO) {
        val action = intent.action?.trim().orEmpty()
        if (action.isEmpty()) return@withContext
        AppLogger.d(TAG, "Checking for Intent-triggered workflows for action: $action")

        val rawExtras: Map<String, String> = try {
            val bundle = intent.extras
            if (bundle == null) {
                emptyMap()
            } else {
                bundle.keySet().associateWith { key ->
                    readIntentExtraAsString(bundle, key)
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }

        val isInternal = com.kiyori.integration.http.ExternalIntegrationSecurity.isInternalProcessIntent(
            rawExtras[com.kiyori.integration.http.ExternalIntegrationSecurity.EXTRA_INTERNAL_NONCE]
        )
        val providedToken = rawExtras[com.kiyori.integration.http.ExternalIntegrationSecurity.EXTRA_AUTH_TOKEN]
            ?.takeIf { it.isNotBlank() }
            ?: rawExtras[com.kiyori.integration.http.ExternalIntegrationSecurity.EXTRA_BEARER_TOKEN]
                ?.takeIf { it.isNotBlank() }

        var globalExternalAuthorized = false
        if (!isInternal) {
            val externalConfig = com.kiyori.data.preferences.ExternalHttpApiPreferences
                .getInstance(context)
                .getConfig()
            if (!externalConfig.intentIntegrationEnabled) {
                AppLogger.w(TAG, "Rejected external workflow Intent broadcast: Intent integration is disabled (action=$action)")
                return@withContext
            }
            globalExternalAuthorized = externalConfig.bearerToken.isNotBlank() &&
                com.kiyori.integration.http.ExternalIntegrationSecurity.constantTimeEquals(
                    externalConfig.bearerToken,
                    providedToken
                )
        }

        val triggerId = rawExtras[com.kiyori.integration.http.ExternalIntegrationSecurity.EXTRA_TRIGGER_ID]
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val sanitizedExtras = com.kiyori.integration.http.ExternalIntegrationSecurity.sanitizeWorkflowExtras(rawExtras)
        val workflows = getAllWorkflows().getOrNull() ?: return@withContext

        // R2-19: 先以零副作用方式识别候选工作流节点并校验认证，只有已认证的候选匹配才消费
        // 业务限流与按主体/工作流隔离命名空间的去重表，彻底杜绝未授权请求抢占合法 trigger_id 或挤占额度。
        val authorizedMatches = mutableListOf<Triple<com.ai.assistance.operit.data.model.Workflow, TriggerNode, String>>()
        workflows.filter { it.enabled }.forEach { workflow ->
            val matchedNode = workflow.nodes.filterIsInstance<TriggerNode>().firstOrNull { node ->
                if (node.triggerType != "intent") return@firstOrNull false
                val expectedAction = node.triggerConfig["action"]
                if (expectedAction == null || !expectedAction.equals(action, ignoreCase = true)) {
                    return@firstOrNull false
                }
                if (isInternal) {
                    true
                } else {
                    val nodeToken = node.triggerConfig["auth_token"]?.takeIf { it.isNotBlank() }
                    val nodeAuthorized = nodeToken != null &&
                        com.kiyori.integration.http.ExternalIntegrationSecurity.constantTimeEquals(
                            nodeToken,
                            providedToken
                        )
                    globalExternalAuthorized || nodeAuthorized
                }
            }
            if (matchedNode != null) {
                val principalScope = when {
                    isInternal -> "internal"
                    globalExternalAuthorized -> "global"
                    else -> "node:${matchedNode.id}"
                }
                authorizedMatches.add(Triple(workflow, matchedNode, principalScope))
            } else if (!isInternal && workflow.nodes.any {
                    it is TriggerNode &&
                        it.triggerType == "intent" &&
                        it.triggerConfig["action"]?.equals(action, ignoreCase = true) == true
                }
            ) {
                AppLogger.w(TAG, "workflow trigger unauthorized")
            }
        }

        if (authorizedMatches.isEmpty()) {
            return@withContext
        }

        if (!isInternal && !com.kiyori.integration.http.ExternalIntegrationSecurity.externalWorkflowRateLimiter.tryAcquire()) {
            AppLogger.w(TAG, "workflow rate limited")
            return@withContext
        }

        coroutineScope {
            authorizedMatches.forEach { (workflow, matchedNode, principalScope) ->
                if (triggerId != null) {
                    val dedupKey = "$principalScope:${workflow.id}:${matchedNode.id}:$action:$triggerId"
                    if (!com.kiyori.integration.http.ExternalIntegrationSecurity.workflowTriggerDedup.tryRecord(dedupKey)) {
                        AppLogger.w(
                            TAG,
                            "Ignored duplicate workflow Intent trigger_id=$triggerId for workflow '${workflow.name}' (action=$action)"
                        )
                        return@forEach
                    }
                }
                AppLogger.d(
                    TAG,
                    "Intent trigger matched for workflow '${workflow.name}' on node '${matchedNode.name}' (internal=$isInternal). Triggering."
                )
                launch {
                    triggerWorkflow(workflow.id, matchedNode.id, sanitizedExtras)
                }
            }
        }
    }

    // Intent 触发器接受任意 Bundle 值，类型未知时平台没有带 Class 参数的等价读取 API。
    @Suppress("DEPRECATION")
    private fun readIntentExtraAsString(bundle: android.os.Bundle, key: String): String =
        bundle.get(key)?.toString().orEmpty()

    suspend fun triggerWorkflowsByColdStartAppOpen(
        extras: Map<String, String> = emptyMap()
    ) = withContext(Dispatchers.IO) {
        AppLogger.d(TAG, "Checking for cold-start app-open-triggered workflows")
        val workflows = getAllWorkflows().getOrNull() ?: return@withContext
        val triggerExtras =
            buildMap {
                put("trigger_source", "cold_start_app_open")
                putAll(extras)
            }

        coroutineScope {
            workflows.filter { it.enabled }.forEach { workflow ->
                workflow.nodes.forEach { node ->
                    if (node is TriggerNode && node.triggerType == "app_open") {
                        AppLogger.d(
                            TAG,
                            "Cold-start app-open trigger matched for workflow '${workflow.name}' on node '${node.name}'. Triggering."
                        )
                        launch {
                            triggerWorkflow(workflow.id, node.id, triggerExtras)
                        }
                    }
                }
            }
        }
    }

    suspend fun triggerWorkflowsBySpeechEvent(text: String, isFinal: Boolean) = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return@withContext

        val now = System.currentTimeMillis()
        val cached = speechTriggerCachedWorkflows
        val workflows = if (cached != null && now - speechTriggerCachedAtMs < SPEECH_TRIGGER_CACHE_TTL_MS) {
            cached
        } else {
            val loaded = getAllWorkflows().getOrNull() ?: emptyList()
            speechTriggerCachedWorkflows = loaded
            speechTriggerCachedAtMs = now
            loaded
        }

        fun parseBoolean(value: String?, defaultValue: Boolean): Boolean {
            val normalized = value?.trim()?.lowercase() ?: return defaultValue
            return when (normalized) {
                "true", "1", "yes", "y", "on" -> true
                "false", "0", "no", "n", "off" -> false
                else -> defaultValue
            }
        }

        coroutineScope {
            workflows.filter { it.enabled }.forEach { workflow ->
                workflow.nodes.forEach { node ->
                    if (node !is TriggerNode || node.triggerType != "speech") return@forEach

                    val pattern = node.triggerConfig["pattern"].orEmpty()
                    if (pattern.isBlank()) return@forEach

                    val requireFinal = parseBoolean(node.triggerConfig["require_final"], true)
                    if (requireFinal && !isFinal) return@forEach

                    val ignoreCase = parseBoolean(node.triggerConfig["ignore_case"], true)
                    val cooldownMs = node.triggerConfig["cooldown_ms"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 3000L
                    val cooldownKey = "${workflow.id}:${node.id}"

                    val lastFireAt = speechTriggerLastFireAtMs[cooldownKey] ?: 0L
                    if (cooldownMs > 0 && now - lastFireAt < cooldownMs) return@forEach

                    val matches = try {
                        val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
                        Regex(pattern, options).containsMatchIn(trimmed)
                    } catch (_: Exception) {
                        false
                    }

                    if (matches) {
                        speechTriggerLastFireAtMs[cooldownKey] = now
                        AppLogger.d(TAG, "Speech trigger matched for workflow '${workflow.name}' on node '${node.name}'. Triggering.")
                        launch {
                            triggerWorkflow(workflow.id, node.id)
                        }
                    }
                }
            }
        }
    }
}
