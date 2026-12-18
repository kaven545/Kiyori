package com.kiyori.runtime.tools.agent

import android.content.Context
import com.kiyori.runtime.tools.agent.session.ReceiptStatus
import com.kiyori.runtime.tools.agent.session.SafeAutomationEvent
import com.kiyori.platform.logging.KiyoriLogger
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class PhoneAutomationTaskStatus(val wireValue: String, val label: String) {
    RUNNING("running", "执行中"),
    VERIFIED("verified", "已核验完成"),
    UNVERIFIED("unverified", "未确认完成"),
    CANCELLED("cancelled", "已取消"),
    FAILED("failed", "执行失败");

    companion object {
        fun fromWire(raw: String?): PhoneAutomationTaskStatus =
            entries.firstOrNull { it.wireValue == raw } ?: UNVERIFIED
    }
}

data class PhoneAutomationTaskStepRecord(
    val number: Int,
    val title: String,
    val action: String,
    val success: Boolean,
    val refreshRequired: Boolean,
    val message: String,
    val elapsedMs: Long,
    val timestampMs: Long,
    val receipt: ReceiptStatus? = null,
    val durationMs: Long? = null,
    val eventsSent: Int? = null,
)

data class PhoneAutomationTaskRecord(
    val id: String,
    val source: String,
    val intent: String,
    val targetApp: String?,
    val agentId: String,
    val maxSteps: Int,
    val executedSteps: Int,
    val startedAtMs: Long,
    val finishedAtMs: Long?,
    val durationMs: Long,
    val status: PhoneAutomationTaskStatus,
    val finalMessage: String,
    val steps: List<PhoneAutomationTaskStepRecord>,
    val displayKind: String = if (agentId == "default") "primary" else "hosted",
    val reasonCode: String? = null,
    val cleanupState: String? = null,
    val lastVerifiedFact: String? = null,
)

/**
 * 手机自动化任务的唯一任务日志所有者。
 * 统一记录聊天助手与工作流发起的自动化任务步骤、控制事件与最终核验结论（同时只读兼容历史 toolbox 记录），
 * 并通过 SafeAutomationEvent 白名单脱敏后写入 `KiyoriLogger("PhoneAutomation")` 供日志控制台检索。
 */
class PhoneAutomationTaskLogStore internal constructor(
    private val storageFile: File,
    private val logSink: (String) -> Unit = { line -> KiyoriLogger.i("PhoneAutomation", line) },
) {
    companion object {
        private const val MAX_TASKS = 50
        private const val MAX_STEPS_PER_TASK = 60
        private const val MAX_TEXT_LENGTH = 800

        @Volatile
        private var instance: PhoneAutomationTaskLogStore? = null

        fun getInstance(context: Context): PhoneAutomationTaskLogStore {
            return instance ?: synchronized(this) {
                instance ?: PhoneAutomationTaskLogStore(
                    storageFile = File(context.applicationContext.filesDir, "phone_automation/task_logs.json"),
                ).also { store ->
                    instance = store
                    com.kiyori.runtime.tools.agent.session.PhoneAutomationCoordinator.safeEventSink = { event ->
                        store.emitSafeEvent(event)
                    }
                }
            }
        }
    }

    fun emitSafeEvent(event: com.kiyori.runtime.tools.agent.session.SafeAutomationEvent) {
        logSink(event.toLogLine())
    }

    fun findTask(taskId: String): PhoneAutomationTaskRecord? = _records.value.firstOrNull { it.id == taskId }

    private val lock = Any()
    private val _records = MutableStateFlow<List<PhoneAutomationTaskRecord>>(emptyList())
    val records: StateFlow<List<PhoneAutomationTaskRecord>> = _records.asStateFlow()

    init {
        loadFromDisk()
    }

    fun startTask(
        source: String,
        intent: String,
        targetApp: String?,
        agentId: String,
        maxSteps: Int,
        startedAtMs: Long = System.currentTimeMillis(),
        preferredTaskId: String? = null,
    ): String {
        val taskId = preferredTaskId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val safeIntent = com.kiyori.runtime.tools.agent.session.SafeAutomationEvent.redactSensitiveText(intent, MAX_TEXT_LENGTH)
        val normalizedAgentId = agentId.ifBlank { "default" }
        val displayKind = if (normalizedAgentId == "default") "primary" else "hosted"
        val record = PhoneAutomationTaskRecord(
            id = taskId,
            source = source.ifBlank { "unknown" },
            intent = safeIntent.ifEmpty { "手机操作任务" },
            targetApp = targetApp?.trim()?.takeIf { it.isNotEmpty() }?.take(160),
            agentId = normalizedAgentId,
            maxSteps = maxSteps,
            executedSteps = 0,
            startedAtMs = startedAtMs,
            finishedAtMs = null,
            durationMs = 0L,
            status = PhoneAutomationTaskStatus.RUNNING,
            finalMessage = "正在执行自动化任务…",
            steps = emptyList(),
            displayKind = displayKind,
        )
        synchronized(lock) {
            val updated = (listOf(record) + _records.value).take(MAX_TASKS)
            _records.value = updated
            persistLocked(updated)
        }
        emitSafeEvent(
            com.kiyori.runtime.tools.agent.session.SafeAutomationEvent(
                runId = taskId,
                stage = "TASK_START",
                screenKind = displayKind,
                backend = record.source,
            ),
        )
        return taskId
    }

    fun appendStep(
        taskId: String,
        stepNumber: Int,
        title: String,
        action: String,
        success: Boolean,
        refreshRequired: Boolean,
        message: String,
        elapsedMs: Long,
        timestampMs: Long = System.currentTimeMillis(),
        receipt: ReceiptStatus? = null,
        durationMs: Long? = null,
        eventsSent: Int? = null,
    ) {
        val stepRecord = PhoneAutomationTaskStepRecord(
            number = stepNumber,
            title = SafeAutomationEvent.redactSensitiveText(title.trim().ifEmpty { action }, 120),
            action = action.trim().ifEmpty { "Step" }.take(64),
            success = success,
            refreshRequired = refreshRequired,
            message = SafeAutomationEvent.redactSensitiveText(message.trim(), MAX_TEXT_LENGTH),
            elapsedMs = elapsedMs.coerceAtLeast(0L),
            timestampMs = timestampMs,
            receipt = receipt,
            durationMs = durationMs,
            eventsSent = eventsSent?.takeIf { it >= 0 },
        )
        synchronized(lock) {
            val current = _records.value
            val index = current.indexOfFirst { it.id == taskId }
            if (index < 0) return
            val target = current[index]
            val mergedSteps = (target.steps + stepRecord).takeLast(MAX_STEPS_PER_TASK)
            val updatedRecord = target.copy(
                executedSteps = maxOf(target.executedSteps, stepNumber),
                durationMs = (timestampMs - target.startedAtMs).coerceAtLeast(elapsedMs),
                steps = mergedSteps,
            )
            val updatedList = current.toMutableList().apply { set(index, updatedRecord) }
            _records.value = updatedList
            persistLocked(updatedList)
        }
        logSink(
            "TASK_STEP id=${taskId.take(8)} step=$stepNumber action=${stepRecord.action} " +
                "status=$receipt refresh=$refreshRequired elapsedMs=${stepRecord.elapsedMs} durationMs=$durationMs",
        )
    }

    internal fun settleStep(taskId: String, number: Int, status: ReceiptStatus) {
        synchronized(lock) {
            val records = _records.value.toMutableList()
            val index = records.indexOfFirst { it.id == taskId }
            if (index < 0) return
            val record = records[index]
            val steps = record.steps.toMutableList()
            val step = steps.indexOfLast { it.number == number && it.receipt == ReceiptStatus.ACCEPTED }
            if (step < 0 || status == ReceiptStatus.ACCEPTED) return
            steps[step] = steps[step].copy(receipt = status)
            records[index] = record.copy(steps = steps)
            _records.value = records
            persistLocked(records)
        }
    }

    fun appendControlEvent(
        taskId: String,
        action: String,
        title: String,
        message: String = "",
        timestampMs: Long = System.currentTimeMillis(),
    ) {
        synchronized(lock) {
            val current = _records.value
            val index = current.indexOfFirst { it.id == taskId }
            if (index < 0) return
            val target = current[index]
            val elapsed = (timestampMs - target.startedAtMs).coerceAtLeast(0L)
            val stepRecord = PhoneAutomationTaskStepRecord(
                number = target.steps.size + 1,
                title = title.trim().take(120),
                action = action.trim().take(64),
                success = true,
                refreshRequired = false,
                message = message.trim().take(MAX_TEXT_LENGTH),
                elapsedMs = elapsed,
                timestampMs = timestampMs,
            )
            val updatedRecord = target.copy(
                durationMs = elapsed,
                steps = (target.steps + stepRecord).takeLast(MAX_STEPS_PER_TASK),
            )
            val updatedList = current.toMutableList().apply { set(index, updatedRecord) }
            _records.value = updatedList
            persistLocked(updatedList)
        }
        logSink("TASK_CONTROL id=${taskId.take(8)} action=$action title=$title")
    }

    fun finishTask(
        taskId: String,
        status: PhoneAutomationTaskStatus,
        executedSteps: Int,
        finalMessage: String,
        finishedAtMs: Long = System.currentTimeMillis(),
        reasonCode: String? = null,
        cleanupState: String? = null,
        lastVerifiedFact: String? = null,
    ) {
        val safeFinal = com.kiyori.runtime.tools.agent.session.SafeAutomationEvent.redactSensitiveText(finalMessage, MAX_TEXT_LENGTH)
        val safeFact = lastVerifiedFact?.let {
            com.kiyori.runtime.tools.agent.session.SafeAutomationEvent.redactSensitiveText(it, 320)
        }?.takeIf { it.isNotBlank() }
        synchronized(lock) {
            val current = _records.value
            val index = current.indexOfFirst { it.id == taskId }
            if (index < 0) return
            val target = current[index]
            val duration = (finishedAtMs - target.startedAtMs).coerceAtLeast(0L)
            val updatedRecord = target.copy(
                executedSteps = maxOf(target.executedSteps, executedSteps),
                finishedAtMs = finishedAtMs,
                durationMs = duration,
                status = status,
                finalMessage = safeFinal,
                reasonCode = reasonCode ?: target.reasonCode,
                cleanupState = cleanupState ?: target.cleanupState,
                lastVerifiedFact = safeFact ?: target.lastVerifiedFact,
            )
            val updatedList = current.toMutableList().apply { set(index, updatedRecord) }
            _records.value = updatedList
            persistLocked(updatedList)
            emitSafeEvent(
                com.kiyori.runtime.tools.agent.session.SafeAutomationEvent(
                    runId = taskId,
                    stage = "TASK_FINISH",
                    screenKind = target.displayKind,
                    backend = target.source,
                    step = updatedRecord.executedSteps,
                    reasonCode = updatedRecord.reasonCode,
                    elapsedMs = duration,
                    outcome = status.wireValue,
                ),
            )
        }
    }

    fun deleteTask(taskId: String) {
        synchronized(lock) {
            val updated = _records.value.filterNot { it.id == taskId }
            if (updated.size == _records.value.size) return
            _records.value = updated
            persistLocked(updated)
        }
    }

    fun clearCompleted() {
        synchronized(lock) {
            val updated = _records.value.filter { it.status == PhoneAutomationTaskStatus.RUNNING }
            _records.value = updated
            persistLocked(updated)
        }
    }

    fun formatRecordForCopy(record: PhoneAutomationTaskRecord): String = buildString {
        appendLine("任务：${record.intent}")
        appendLine("状态：${record.status.label}（${record.executedSteps}/${record.maxSteps} 步 · ${record.durationMs / 1000.0} 秒）")
        appendLine("来源：${if (record.source == "toolbox") "工具箱" else "聊天助手"} · 屏幕：${if (record.agentId == "default") "主屏" else "虚拟屏(${record.agentId})"}")
        record.targetApp?.let { appendLine("目标应用：$it") }
        if (record.finalMessage.isNotBlank()) {
            appendLine("结论：${record.finalMessage}")
        }
        if (record.steps.isNotEmpty()) {
            appendLine()
            appendLine("执行步骤：")
            record.steps.forEach { step ->
                val stateLabel = when (step.receipt) {
                    ReceiptStatus.ACCEPTED -> "已受理"
                    ReceiptStatus.EFFECT_OBSERVED -> "已确认变化"
                    ReceiptStatus.REJECTED_BEFORE_SEND -> "未发送"
                    ReceiptStatus.NO_EFFECT -> "未见变化"
                    ReceiptStatus.REVOKED -> "已撤销"
                    ReceiptStatus.REJECTED_BY_SYSTEM -> "已拒绝"
                    ReceiptStatus.OUTCOME_UNKNOWN -> "结果待确认"
                    null -> if (step.refreshRequired) "重新观察" else "已记录"
                }
                val duration = step.durationMs?.let { " · 本步 ${it}ms" }.orEmpty()
                appendLine("${step.number}. [${step.action}] ${step.title}（$stateLabel$duration · 累计 ${step.elapsedMs}ms）")
                if (step.message.isNotBlank()) {
                    appendLine("   ${step.message}")
                }
            }
        }
    }.trim()

    private fun loadFromDisk() {
        synchronized(lock) {
            if (!storageFile.isFile) {
                _records.value = emptyList()
                return
            }
            try {
                val array = JSONArray(storageFile.readText(Charsets.UTF_8))
                val loaded = buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        parseRecord(obj)?.let { record ->
                            // 进程重启后遗留的 RUNNING 记录说明上次任务已异常中断，标记为已取消。
                            val normalized = if (record.status == PhoneAutomationTaskStatus.RUNNING) {
                                record.copy(
                                    status = PhoneAutomationTaskStatus.CANCELLED,
                                    finalMessage = "任务在应用关闭或重启时中断",
                                )
                            } else {
                                record
                            }
                            add(normalized)
                        }
                    }
                }.take(MAX_TASKS)
                _records.value = loaded
            } catch (e: Exception) {
                KiyoriLogger.w("PhoneAutomation", "Unable to load persisted task logs: ${e.message}")
                _records.value = emptyList()
            }
        }
    }

    private fun persistLocked(records: List<PhoneAutomationTaskRecord>) {
        try {
            val parent = storageFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val array = JSONArray()
            records.forEach { array.put(serializeRecord(it)) }
            val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tempFile.writeText(array.toString(), Charsets.UTF_8)
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(array.toString(), Charsets.UTF_8)
                tempFile.delete()
            }
        } catch (e: Exception) {
            KiyoriLogger.w("PhoneAutomation", "Unable to persist task logs: ${e.message}")
        }
    }

    private fun serializeRecord(record: PhoneAutomationTaskRecord): JSONObject = JSONObject().apply {
        put("id", record.id)
        put("source", record.source)
        put("intent", record.intent)
        if (record.targetApp != null) put("targetApp", record.targetApp)
        put("agentId", record.agentId)
        put("maxSteps", record.maxSteps)
        put("executedSteps", record.executedSteps)
        put("startedAtMs", record.startedAtMs)
        if (record.finishedAtMs != null) put("finishedAtMs", record.finishedAtMs)
        put("durationMs", record.durationMs)
        put("status", record.status.wireValue)
        put("finalMessage", record.finalMessage)
        put("displayKind", record.displayKind)
        if (!record.reasonCode.isNullOrBlank()) put("reasonCode", record.reasonCode)
        if (!record.cleanupState.isNullOrBlank()) put("cleanupState", record.cleanupState)
        if (!record.lastVerifiedFact.isNullOrBlank()) put("lastVerifiedFact", record.lastVerifiedFact)
        put("steps", JSONArray().apply {
            record.steps.forEach { step ->
                put(JSONObject().apply {
                    put("number", step.number)
                    put("title", step.title)
                    put("action", step.action)
                    put("success", step.success)
                    put("refreshRequired", step.refreshRequired)
                    put("message", step.message)
                    put("elapsedMs", step.elapsedMs)
                    put("timestampMs", step.timestampMs)
                    step.receipt?.let { put("receipt", it.name) }
                    step.durationMs?.let { put("durationMs", it) }
                    step.eventsSent?.let { put("eventsSent", it) }
                })
            }
        })
    }

    private fun parseRecord(obj: JSONObject): PhoneAutomationTaskRecord? {
        val id = obj.optString("id").trim()
        val intent = obj.optString("intent").trim()
        if (id.isEmpty() || intent.isEmpty()) return null
        val stepsArray = obj.optJSONArray("steps")
        val steps = buildList {
            if (stepsArray != null) {
                for (i in 0 until stepsArray.length()) {
                    val stepObj = stepsArray.optJSONObject(i) ?: continue
                    add(
                        PhoneAutomationTaskStepRecord(
                            number = stepObj.optInt("number", i + 1),
                            title = stepObj.optString("title").ifBlank { stepObj.optString("action", "步骤") },
                            action = stepObj.optString("action", "Step"),
                            success = stepObj.optBoolean("success", false),
                            refreshRequired = stepObj.optBoolean("refreshRequired", false),
                            message = stepObj.optString("message"),
                            elapsedMs = stepObj.optLong("elapsedMs", 0L),
                            timestampMs = stepObj.optLong("timestampMs", 0L),
                            receipt = ReceiptStatus.entries.firstOrNull { it.name == stepObj.optString("receipt") },
                            durationMs = stepObj.optLong("durationMs", -1L).takeIf { it >= 0 },
                            eventsSent = stepObj.optInt("eventsSent", -1).takeIf { it >= 0 },
                        ),
                    )
                }
            }
        }
        return PhoneAutomationTaskRecord(
            id = id,
            source = obj.optString("source", "chat"),
            intent = intent,
            targetApp = obj.optString("targetApp").takeIf { it.isNotBlank() },
            agentId = obj.optString("agentId", "default"),
            maxSteps = obj.optInt("maxSteps", 20),
            executedSteps = obj.optInt("executedSteps", steps.size),
            startedAtMs = obj.optLong("startedAtMs", 0L),
            finishedAtMs = if (obj.has("finishedAtMs") && !obj.isNull("finishedAtMs")) obj.optLong("finishedAtMs") else null,
            durationMs = obj.optLong("durationMs", 0L),
            status = PhoneAutomationTaskStatus.fromWire(obj.optString("status")),
            finalMessage = obj.optString("finalMessage"),
            steps = steps,
            displayKind = obj.optString("displayKind").takeIf { it.isNotBlank() }
                ?: if (obj.optString("agentId", "default") == "default") "primary" else "hosted",
            reasonCode = obj.optString("reasonCode").takeIf { it.isNotBlank() },
            cleanupState = obj.optString("cleanupState").takeIf { it.isNotBlank() },
            lastVerifiedFact = obj.optString("lastVerifiedFact").takeIf { it.isNotBlank() },
        )
    }
}
