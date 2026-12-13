package com.kiyori.data.agent

import androidx.room.withTransaction
import com.ai.assistance.operit.data.db.AppDatabase
import com.ai.assistance.operit.data.model.ChatEntity
import com.ai.assistance.operit.data.model.ChatMessage
import com.kiyori.runtime.chat.AgentTaskRun
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal class TaskConflict : IllegalStateException()
internal class ArtifactUnavailable : IllegalStateException()

// 对话标题可以单独修改。已经保存的计划只认创建时的项目版本、工作区和角色。
// 界面据此说明不可执行的原因，写入前仍须在事务内核对最新记录。
internal fun AgentTask.matchesBinding(source: TaskDestination): Boolean =
    chatId == source.id && projectId == source.projectId && plan.projectRevision == source.projectRevision &&
        plan.workspace == source.workspace && plan.environment == source.workspaceEnv && plan.role == source.characterCardName

private fun ChatEntity.destination(project: AgentProject?) = TaskDestination(
    id, title, project?.projectId, project?.title, project?.revision, workspace, workspaceEnv, characterCardName,
)

internal class AgentTaskRepository(private val database: AppDatabase) {
    private val dao get() = database.agentTaskDao()
    val projects = AgentProjectRepository(database)

    fun recent(projectId: String) = database.agentProjectDao().recent(projectId).map { rows ->
        rows.map { it.decode() }
    }.flowOn(Dispatchers.IO)

    private fun AgentTaskRow.decode() = AgentTask(
        taskId, chatId, revision, TaskPhase.valueOf(phase), Json.decodeFromString<TaskCheckpoint>(checkpoint), updatedAt, projectId,
    )

    private fun AgentTask.encode() = AgentTaskRow(
        id, chatId, revision, phase.name, Json.encodeToString(plan), updatedAt, projectId, plan.goal,
    )

    fun conversation(chatId: String) = dao.conversation(chatId)

    fun observe(chatId: String, activeOnly: Boolean = false) = dao.observe(chatId, activeOnly)
        .map { rows -> rows.map { it.decode() } }.flowOn(Dispatchers.IO)

    fun destinations(query: String, projectId: String?, page: Int) =
        dao.destinations(query.trim(), projectId, CENTER_PAGE_SIZE + 1, pageOffset(page))

    fun page(filter: TaskFilter, page: Int, query: String = "", projectId: String? = null) =
        taskPage(filter, page, query, projectId, CENTER_PAGE_SIZE + 1)

    // 概览和任务列表共享优先级，概览不必解码整页的历史检查点。
    fun projectPriority(projectId: String) = taskPage(TaskFilter.ALL, 0, "", projectId, 1)

    private fun taskPage(filter: TaskFilter, page: Int, query: String, projectId: String?, limit: Int) =
        dao.page(filter.phases.map { it.name }, limit, pageOffset(page), query.trim(), projectId)
            .map { rows -> rows.map { TaskItem(it.row.decode(), it.linkedId, it.projectTitle, it.chatTitle) } }.flowOn(Dispatchers.IO)

    fun detail(id: String, chatId: String, projectId: String?) =
        dao.detail(id, chatId, projectId).map { it?.decode() }.flowOn(Dispatchers.IO)

    // MAIN 初始化屏障内只处理遗留的在途行，绝不依据墙钟、UI 订阅或普通聊天历史重发。
    suspend fun reconcileOrphans() {
        for (id in dao.runningIds()) database.withTransaction {
            val task = dao.get(id)?.decode()?.takeIf { it.running } ?: return@withTransaction
            val attempt = task.plan.attempts.last()
            finish(id, attempt.id, AgentTaskRun.Progress(calls = attempt.calls), null, "INTERRUPTED")
        }
    }

    private suspend fun requireCurrent(task: AgentTask) {
        if (dao.get(task.id)?.decode() != task) throw TaskConflict()
    }

    private suspend fun requireBinding(task: AgentTask): AgentProject? {
        val chat = database.chatDao().getChatById(task.chatId) ?: throw TaskConflict()
        val plan = task.plan
        val project = database.agentProjectDao().forChat(task.chatId)
        if (project?.archived == true || chat.characterGroupId != null ||
            !task.matchesBinding(chat.destination(project))
        ) throw TaskConflict()
        plan.comparison?.let {
            if (project == null) throw TaskConflict()
            comparisonLinks(project, it)
        }
        return project
    }

    private suspend fun comparisonLinks(project: AgentProject, comparison: ComparisonPlan) = comparison.sources.map {
        val row = database.agentProjectDao().material(it.chatId, it.relativePath) ?: throw TaskConflict()
        if (row.observedAt != it.linkedAt || row.projectId != project.projectId || !isAndroid(row.environment)) {
            throw TaskConflict()
        }
        requireMaterial(row)
        row
    }

    suspend fun createComparison(
        target: TaskDestination, draft: TaskDraft, comparison: ComparisonPlan, previews: List<SourcePreview>,
    ) = withContext(Dispatchers.IO) {
        require(comparison.edits == null && comparison.deliveries.isEmpty() && previews.size == 2 && draft.lines.size == 3 &&
            draft.policy == null && draft.artifact.isEmpty())
        previews.forEach { it.recheck() }
        database.withTransaction {
            val project = database.agentProjectDao().get(checkNotNull(target.projectId)) ?: throw TaskConflict()
            val materials = comparisonLinks(project, comparison)
            val count = comparison.sources.mapIndexed { i, ref ->
                sourceCheck(previews[i].version(materials[i], ref.first, ref.last) == ref)
                previews[i].excerpt(ref.first, ref.last)
            }.sumOf { it.codePointCount(0, it.length) }
            sourceCheck(count <= EXCERPT_LIMIT, SourceIssue.RANGE)
            val initial = create(target.id, draft, target)
            initial.save(TaskPhase.READY, initial.plan.copy(
                toolLimit = 0, comparison = comparison,
                steps = initial.plan.steps.mapIndexed { i, step -> step.copy(stage = EvidenceStage.entries[i]) },
            ))
        }
    }

    suspend fun revisionTarget(task: AgentTask) = database.withTransaction {
        requireCurrent(task)
        val plan = task.plan
        val comparison = plan.comparison ?: throw TaskConflict()
        if (task.running || task.terminal || plan.exhausted) throw TaskConflict()
        val project = requireBinding(task) ?: throw TaskConflict()
        val chat = database.chatDao().getChatById(task.chatId) ?: throw TaskConflict()
        Triple(project, comparisonLinks(project, comparison), chat.destination(project))
    }

    suspend fun reviseComparison(
        task: AgentTask, target: TaskDestination, draft: TaskDraft, comparison: ComparisonPlan, pages: List<SourcePreview>,
    ) = withContext(Dispatchers.IO) {
        val plan = task.plan
        val old = checkNotNull(plan.comparison)
        require(pages.size == 2 && comparison.edits == null && comparison.deliveries.isEmpty() && draft.valid && draft.goal.isNotBlank())
        val goal = draft.goal.trim()
        sourceCheck(com.kiyori.data.audit.ConversationAuditRedactor.redactText(goal).replacementCount == 0, SourceIssue.SENSITIVE)
        pages.forEach { it.recheck() }
        val (_, materials, destination) = revisionTarget(task)
        if (target != destination) throw TaskConflict()
        val count = comparison.sources.mapIndexed { i, ref ->
            sourceCheck(pages[i].version(materials[i], ref.first, ref.last) == ref)
            pages[i].excerpt(ref.first, ref.last)
        }.sumOf { it.codePointCount(0, it.length) }
        sourceCheck(count <= EXCERPT_LIMIT, SourceIssue.RANGE)
        val reset = goal != plan.goal || old.modelStamp != comparison.modelStamp
        val steps = plan.steps.mapIndexed { i, step ->
            // 两次定位彼此独立。保留未变一侧的回执，报告始终依赖两侧，不能沿用。
            if (reset || i == 2 || old.sources[i].copy(observedAt = comparison.sources[i].observedAt) != comparison.sources[i])
                step.copy(acceptedRun = null) else step
        }
        pages.forEach { it.validate() }
        database.withTransaction {
            if (revisionTarget(task).third != target) throw TaskConflict()
            val revised = task.save(TaskPhase.READY, plan.copy(steps = steps, goal = goal,
                comparison = comparison, planVersion = plan.planVersion + 1))
            requireAcceptedEvidence(revised)
            revised
        }
    }

    suspend fun comparisonWindow(task: AgentTask, approve: FileApproval): ComparisonWindow =
        checkedWindow(task) { project, links -> readPair(project, links, approve) }

    // 同一会话只可复核最初确认的两个文件，不再询问或扩展范围。
    suspend fun continueWindow(task: AgentTask, approved: ComparisonWindow, sessionId: String): ComparisonWindow {
        if (task.id != approved.task.id || task.plan.comparison != approved.task.plan.comparison ||
            task.plan.planVersion != approved.task.plan.planVersion || task.plan.goal != approved.task.plan.goal ||
            task.plan.attempts.lastOrNull()?.sessionId != sessionId) throw TaskConflict()
        return checkedWindow(task) { _, _ ->
            approved.recheck()
            approved.originals
        }
    }

    private suspend fun checkedWindow(task: AgentTask,
        load: suspend (AgentProject, List<ProjectMaterial>) -> List<SourcePreview>,
    ): ComparisonWindow = withContext(Dispatchers.IO) {
        val plan = task.plan
        val comparison = checkNotNull(plan.comparison)
        val (project, links) = database.withTransaction {
            requireCurrent(task)
            val project = requireBinding(task) ?: throw TaskConflict()
            project to comparisonLinks(project, comparison)
        }
        val originals = load(project, links)
        val pages = comparison.sources.mapIndexed { i, ref ->
            sourceCheck(originals[i].version(links[i], ref.first, ref.last).copy(observedAt = ref.observedAt) == ref)
            VerifiedPage(ref, originals[i].excerpt(ref.first, ref.last))
        }
        val replies = database.withTransaction {
            requireCurrent(task)
            requireBinding(task)
            plan.steps.map { step ->
                val run = if (step.acceptedRun != null) plan.attempts.single { it.id == step.acceptedRun }
                    else if (step == plan.next && task.phase == TaskPhase.REVIEW) plan.attempts.last() else null
                run?.let {
                    if (it.stepId != step.id || !it.exactReceipt()) throw TaskConflict()
                    requireEvidence(task.chatId, it).content
                }
            }
        }
        val quotes = (0..1).flatMap { i ->
            replies[i]?.let { EvidenceProtocol.reviewLocation("AB"[i].toString(), pages[i], it) }.orEmpty()
        }
        val findings = replies[2]?.let {
            val raw = EvidenceProtocol.report(quotes, it)
            comparison.edits?.let { edits -> EvidenceProtocol.validate(quotes, edits) } ?: raw
        }.orEmpty()
        val request = if (task.phase == TaskPhase.REVIEW || task.terminal) null else
            EvidenceProtocol.request(checkNotNull(plan.next?.stage), plan.goal, pages, quotes)
        originals.forEach { it.validate() }
        ComparisonWindow(task, originals, pages, quotes, findings, request)
    }

    private fun TaskAttempt.exactReceipt() =
        !submissionId.isNullOrBlank() && turnId != null && sessionId != null && directLimit == 0 && calls == 0 &&
            evidence?.operations?.isEmpty() == true && evidence.executions.singleOrNull()?.isNotBlank() == true &&
            evidence.wireSha?.length == 64

    suspend fun beforeComparisonPost(taskId: String, runId: String, sessionId: String) = database.withTransaction {
        val active = running(taskId, runId)
        if (active.phase != TaskPhase.RUNNING || active.plan.comparison == null ||
            active.plan.attempts.last().let { it.timestamp == null || it.sessionId != sessionId }) throw TaskConflict()
        requireBinding(active)
        requireAcceptedEvidence(active)
    }

    suspend fun projectSection(task: AgentTask) = database.withTransaction {
        requireCurrent(task)
        requireBinding(task)?.requestSection().orEmpty()
    }

    private suspend fun AgentTask.save(phase: TaskPhase, plan: TaskCheckpoint = this.plan): AgentTask {
        val next = copy(phase = phase, plan = plan, revision = revision + 1, updatedAt = System.currentTimeMillis())
        check(dao.update(next.encode()) == 1)
        return next
    }

    suspend fun create(chatId: String, draft: TaskDraft, expected: TaskDestination? = null) = database.withTransaction {
        val chat = database.chatDao().getChatById(chatId) ?: throw TaskConflict()
        if (chat.characterGroupId != null || dao.active(chatId) != null) throw TaskConflict()
        val project = database.agentProjectDao().forChat(chatId)
        if (project?.archived == true) throw TaskConflict()
        if (expected != null && expected != chat.destination(project)) throw TaskConflict()
        val task = AgentTask(
            UUID.randomUUID().toString(), chatId, 1, TaskPhase.READY,
            draft.toPlan(chat, null).copy(projectRevision = project?.revision), System.currentTimeMillis(), project?.projectId,
        )
        dao.insert(task.encode())
        task
    }

    private fun TaskDraft.toPlan(chat: ChatEntity, old: TaskCheckpoint?): TaskCheckpoint {
        require(valid)
        require(listOf(goal, criteria, pending, artifact).all {
            com.kiyori.data.audit.ConversationAuditRedactor.redactText(it).replacementCount == 0
        })
        val path = artifact.trim().ifEmpty { null }
        require(path == null || (isAndroid(chat.workspaceEnv) && chat.workspace?.let { File(it).isAbsolute } == true))
        val accepted = old?.steps.orEmpty().filter { it.acceptedRun != null }
        // 用户可以收回自主权，不能通过改名、重做或切换模式刷新同一任务的累计额度。
        require(old?.policy == null || policy == old.policy || policy == old.policy.copy(autonomous = false))
        val steps = accepted + lines.map { text ->
            val step = old?.steps?.firstOrNull { it.acceptedRun == null && it.text == text }
                ?: TaskStep(UUID.randomUUID().toString(), text)
            step.copy(calculation = if (policy?.autonomous == true) CalculationCheck.parse(text) else null)
        }
        require(steps.size <= 12 && steps.distinctBy { it.text }.size == steps.size)
        if (accepted.isNotEmpty()) {
            require(old != null && goal.trim() == old.goal && criteria.trim() == old.criteria && path == old.artifact)
        }
        return TaskCheckpoint(
            goal.trim(), criteria.trim(), chat.workspace, chat.workspaceEnv, chat.characterCardName,
            path, toolLimit, steps, (old?.planVersion ?: 0) + 1, old?.attempts.orEmpty(),
            projectRevision = old?.projectRevision,
            policy = policy,
        )
    }

    suspend fun revise(task: AgentTask, draft: TaskDraft) = database.withTransaction {
        requireCurrent(task)
        requireBinding(task)
        check(!task.running && !task.terminal && task.plan.comparison == null)
        val chat = checkNotNull(database.chatDao().getChatById(task.chatId))
        task.save(TaskPhase.READY, draft.toPlan(chat, task.plan))
    }

    suspend fun claim(task: AgentTask, runId: String, sessionId: String? = null, window: ComparisonWindow? = null,
        current: (() -> Boolean)? = null,
    ) = database.withTransaction {
        requireCurrent(task)
        requireBinding(task)
        check(!task.running && !task.terminal && task.phase != TaskPhase.REVIEW)
        requireAcceptedEvidence(task)
        val plan = task.plan
        check(!plan.exhausted && plan.policy?.valid != false && plan.attempts.size < 64 && plan.attempts.none { it.id == runId })
        check((plan.autonomous || plan.comparison != null) == (sessionId != null))
        if (plan.comparison != null) check(window?.task == task && window.request != null)
        val step = checkNotNull(plan.next)
        // 领取时先占住本步上限，正常收尾按真实调用结算。失主后不能用不完整的内存进度归还额度。
        val attempt = TaskAttempt(
            runId, step.id, plan.planVersion, System.currentTimeMillis(),
            sessionId = sessionId, reservedCalls = if (plan.policy == null) 0 else plan.runLimit,
            directLimit = plan.runLimit,
        )
        if (current?.invoke() == false) throw TaskConflict()
        val updated = task.save(TaskPhase.RUNNING, plan.copy(attempts = plan.attempts + attempt))
        if (current?.invoke() == false) throw TaskConflict()
        updated
    }

    private suspend fun running(taskId: String, runId: String): AgentTask {
        val actual = dao.get(taskId)?.decode() ?: throw TaskConflict()
        if (!actual.running || actual.plan.attempts.last().id != runId) throw TaskConflict()
        return actual
    }

    private fun TaskCheckpoint.record(last: TaskAttempt) = copy(attempts = attempts.dropLast(1) + last)

    suspend fun bind(taskId: String, runId: String, submissionId: String, timestamp: Long, turnId: Long? = null) = database.withTransaction {
        val task = running(taskId, runId)
        requireBinding(task)
        requireAcceptedEvidence(task)
        val last = task.plan.attempts.last()
        check(task.phase == TaskPhase.RUNNING && last.timestamp == null && timestamp > 0 && submissionId.isNotBlank())
        check(task.plan.attempts.none { it.submissionId == submissionId || it.timestamp == timestamp })
        task.save(task.phase, task.plan.record(last.copy(submissionId = submissionId, timestamp = timestamp, turnId = turnId)))
    }

    suspend fun stop(task: AgentTask, cancel: Boolean) = database.withTransaction {
        // 发出停止请求后回执仍归该运行持有，直到实际清理完毕才能继续。
        if (task.running) {
            val active = running(task.id, task.plan.attempts.last().id)
            active.save(TaskPhase.STOPPING, active.plan.copy(cancelRequested = active.plan.cancelRequested || cancel))
        } else {
            requireCurrent(task)
            check(!task.terminal && cancel)
            val last = task.plan.attempts.lastOrNull()
            val advice = last?.advice
            val plan = if (advice != null && advice.endedAt == null) {
                task.plan.record(last.copy(advice = advice.copy(endedAt = System.currentTimeMillis(), reason = "CANCELLED")))
            } else task.plan
            task.save(TaskPhase.CANCELLED, plan)
        }
    }

    suspend fun finish(
        taskId: String,
        runId: String,
        progress: AgentTaskRun.Progress,
        message: ChatMessage?,
        outcome: String,
        ledger: Pair<List<String>, List<String>> = emptyList<String>() to emptyList(),
        wireSha: String? = null,
    ) = database.withTransaction {
        val task = running(taskId, runId)
        val plan = task.plan
        val attempt = plan.attempts.last()
        val evidence = if (outcome == "COMPLETED" && progress.stop == null && task.phase == TaskPhase.RUNNING &&
            message != null && message.sender == "ai" && message.timestamp == attempt.timestamp &&
            message.content.isNotBlank() && message.completedAt > 0 && message.selectedVariantIndex == 0 &&
            attempt.submissionId != null
        ) {
            val saved = database.chatContentDao().getMessageByTimestamp(task.chatId, message.timestamp)
            if (saved?.sender == "ai" && saved.selectedVariantIndex == 0 && saved.content == message.content &&
                saved.completedAt == message.completedAt
            ) TaskEvidence(saved.messageId, saved.completedAt, ledger.first, ledger.second, wireSha = wireSha)
                .takeIf { matchesLedger(task.chatId, message.timestamp, it) &&
                    (plan.comparison == null || attempt.copy(calls = progress.calls, evidence = it).exactReceipt()) }
            else null
        } else null
        val phase = when {
            plan.cancelRequested -> TaskPhase.CANCELLED
            outcome == "INTERRUPTED" && (attempt.timestamp != null || progress.stop == null) -> TaskPhase.UNKNOWN
            task.phase == TaskPhase.STOPPING || progress.stop == AgentTaskRun.Stop.USER -> TaskPhase.PAUSED
            progress.stop != null -> TaskPhase.BLOCKED
            evidence != null -> TaskPhase.REVIEW
            outcome == "CANCELLED" -> TaskPhase.CANCELLED
            attempt.timestamp != null -> TaskPhase.UNKNOWN
            else -> TaskPhase.BLOCKED
        }
        val usage = message?.takeIf { evidence != null && it.providerRequestCount > 0 &&
            it.providerUsageRequestCount == it.providerRequestCount }
        val last = attempt.copy(
            reservedCalls = if (outcome == "INTERRUPTED") attempt.reservedCalls else 0,
            reportedInput = usage?.providerTotalInputTokens,
            reportedOutput = usage?.providerOutputTokens,
            calls = progress.calls,
            endedAt = System.currentTimeMillis(),
            outcome = progress.stop?.name ?: if (outcome == "COMPLETED" && evidence == null) "UNVERIFIED" else outcome,
            evidence = evidence,
            messageDigest = if (phase == TaskPhase.REVIEW) digest(checkNotNull(message).content) else null,
        )
        val verification = if (phase == TaskPhase.REVIEW && plan.autonomous) {
            verifyCheck(plan, checkNotNull(plan.next), last, checkNotNull(message).content)
        } else null
        task.save(phase, plan.record(last.copy(verification = verification)))
    }

    private suspend fun matchesLedger(chatId: String, timestamp: Long, evidence: TaskEvidence?): Boolean {
        if (dao.messageCount(chatId, timestamp) != 1 || dao.hasUnsettledEvidence(chatId, timestamp)) return false
        // 旧检查点没有逐次登记信息，只保留原人工合同。新回合必须逐一找回原始执行与工具身份。
        if (evidence == null) return true
        if (evidence.version != 1) return false
        val executions = database.providerExecutionDao().getExecutionsForMessage(chatId, timestamp, 0).asReversed()
        if (evidence.wireSha != null) {
            val row = executions.singleOrNull() ?: return false
            if (row.hopOrdinal != 0 || row.requestFingerprint != evidence.wireSha || row.completedAt == null ||
                row.status != "COMPLETED" || row.terminalEventType != "response.completed" ||
                row.lastErrorCode != null || row.remoteResponseId.isNullOrBlank() ||
                database.toolInvocationLedgerDao().getInvocationsForExecution(row.localExecutionId).isNotEmpty()
            ) return false
        }
        return executions.map { it.localExecutionId } == evidence.executions &&
            executions.all { it.transportKind == "RESPONSES" && !it.remoteResponseId.isNullOrBlank() } &&
            evidence.operations.none { it.isBlank() } &&
            dao.completedOperations(chatId, timestamp) == evidence.operations
    }

    private suspend fun requireEvidence(chatId: String, attempt: TaskAttempt): com.ai.assistance.operit.data.model.MessageEntity {
        val timestamp = attempt.timestamp ?: throw TaskConflict()
        val saved = database.chatContentDao().getMessageByTimestamp(chatId, timestamp) ?: throw TaskConflict()
        if (saved.sender != "ai" || saved.selectedVariantIndex != 0 ||
            digest(saved.content) != attempt.messageDigest ||
            attempt.evidence?.let { it.messageId != saved.messageId || it.completedAt != saved.completedAt } == true ||
            !matchesLedger(chatId, timestamp, attempt.evidence)
        ) throw TaskConflict()
        return saved
    }

    suspend fun review(task: AgentTask) = database.withTransaction {
        requireCurrent(task)
        requireBinding(task)
        check(task.phase == TaskPhase.REVIEW)
        val saved = requireEvidence(task.chatId, task.plan.attempts.last())
        TaskReview.from(saved, task.plan).copy(
            reply = saved.content,
            reviewInput = TaskReview.reviewInput(task.plan, saved.content),
            verification = verifyCheck(task.plan, checkNotNull(task.plan.next), task.plan.attempts.last(), saved.content),
        )
    }

    suspend fun acceptedReply(task: AgentTask, stepId: String) = database.withTransaction {
        requireCurrent(task)
        val step = task.plan.steps.singleOrNull { it.id == stepId } ?: throw TaskConflict()
        val run = task.plan.attempts.singleOrNull { it.id == step.acceptedRun && it.stepId == step.id }
            ?: throw TaskConflict()
        requireEvidence(task.chatId, run).content
    }

    // 人工决定可以先于只读审查结果，也可能发生在进程恢复后。收回结果写入权，
    // 不声称外部请求已取消；子任务仍由原 owner 按修订变化停止，迟到的回执不能覆盖决定。
    private fun TaskCheckpoint.closeReview(): TaskCheckpoint {
        val last = attempts.lastOrNull() ?: return this
        val advice = last.advice?.takeIf { it.endedAt == null } ?: return this
        return record(last.copy(advice = advice.copy(endedAt = System.currentTimeMillis(), reason = "INTERRUPTED")))
    }

    // 拒绝只撤下本次待验收状态。保留原回执、用量和重启前的核对要求，不在此处领取。
    suspend fun reject(task: AgentTask) = database.withTransaction {
        requireCurrent(task)
        if (task.phase != TaskPhase.REVIEW) throw TaskConflict()
        // 确认框关闭和 Room 通知之间仍有竞态，旧角色或工作区不能退回这次验收。
        requireBinding(task)
        task.save(TaskPhase.PAUSED, task.plan.closeReview())
    }

    suspend fun beginAdvice(task: AgentTask, preview: String) = database.withTransaction {
        if (task.plan.comparison != null || review(task).reviewInput != preview) throw TaskConflict()
        requireAcceptedEvidence(task)
        val attempt = task.plan.attempts.last().copy(advice = TaskAdvice(System.currentTimeMillis()))
        task.save(TaskPhase.REVIEW, task.plan.record(attempt))
    }

    suspend fun checkAdvice(task: AgentTask) = database.withTransaction {
        requireCurrent(task)
        requireBinding(task)
        requireAcceptedEvidence(task)
        val attempt = task.plan.attempts.last()
        requireEvidence(task.chatId, attempt)
        if (task.phase != TaskPhase.REVIEW || attempt.advice?.version != 1 ||
            attempt.advice.endedAt != null) throw TaskConflict()
    }

    suspend fun endAdvice(task: AgentTask, reason: String, text: String?, scopeId: String?) = database.withTransaction {
        requireCurrent(task)
        val last = task.plan.attempts.last()
        val advice = last.advice ?: throw TaskConflict()
        if (task.phase != TaskPhase.REVIEW || advice.endedAt != null) throw TaskConflict()
        if (reason == "MODEL_FINISHED") checkAdvice(task)
        val result = advice.copy(endedAt = System.currentTimeMillis(), reason = reason, text = text, scopeId = scopeId)
        task.save(TaskPhase.REVIEW, task.plan.record(last.copy(advice = result)))
    }

    private suspend fun verifyCheck(
        plan: TaskCheckpoint, step: TaskStep, attempt: TaskAttempt, content: String,
    ): TaskVerification {
        val check = step.calculation ?: return TaskVerification.MANUAL
        if (check != CalculationCheck.parse(step.text)) return TaskVerification.INSUFFICIENT
        if ("```kiyori-plan" in content || (plan.artifact != null && step == plan.steps.last())) {
            return TaskVerification.MANUAL
        }
        val refs = attempt.evidence ?: return TaskVerification.INSUFFICIENT
        if (attempt.turnId == null || attempt.sessionId == null || attempt.calls != 1 || refs.operations.size != 1 ||
            refs.executions.isEmpty() || refs.executions.size > 2
        ) return TaskVerification.INSUFFICIENT
        val rows = database.toolInvocationLedgerDao().getInvocationsForExecution(refs.executions.first())
        val row = rows.singleOrNull() ?: return TaskVerification.INSUFFICIENT
        if (row.operationId != refs.operations.single()) return TaskVerification.INSUFFICIENT
        return check.verify(row)
    }

    private suspend fun requireAcceptedEvidence(task: AgentTask) {
        // 每份计划最多 12 步。按时间戳逐项复核，不读取整个会话或把摘要当作原始凭证。
        for (step in task.plan.steps) {
            val id = step.acceptedRun ?: continue
            val run = task.plan.attempts.singleOrNull { it.id == id && it.stepId == step.id } ?: throw TaskConflict()
            val saved = requireEvidence(task.chatId, run)
            if (task.plan.comparison != null && !run.exactReceipt()) throw TaskConflict()
            if (run.acceptance == TaskAcceptance.HOST_V1 &&
                verifyCheck(task.plan, step, run, saved.content) != TaskVerification.VERIFIED
            ) throw TaskConflict()
        }
    }

    suspend fun reopen(task: AgentTask, stepId: String) = database.withTransaction {
        requireCurrent(task)
        requireBinding(task)
        check(!task.running && !task.terminal)
        val plan = task.plan
        val index = plan.steps.indexOfFirst { it.id == stepId && it.acceptedRun != null }
        require(index >= 0)
        // 普通计划串行依赖，资料定位只影响本侧及报告。历史回执和已耗额度不回退。
        val steps = plan.steps.mapIndexed { i, step ->
            if (i < index || (plan.comparison != null && i != index && i < 2)) step else step.copy(acceptedRun = null)
        }
        task.save(TaskPhase.READY, plan.closeReview().copy(steps = steps, planVersion = plan.planVersion + 1))
    }

    /** 验收时重读确切变体。历史编辑、重放、删除和未决工具都不能由模型自述替代。 */
    suspend fun accept(task: AgentTask, suggestion: PlanSuggestion? = null) =
        commitAcceptance(task, suggestion, null)

    suspend fun acceptVerified(task: AgentTask, stillAuthorized: () -> Boolean) =
        commitAcceptance(task, null, stillAuthorized)

    suspend fun acceptComparison(window: ComparisonWindow, edits: List<Finding>?, confirmMissing: Boolean = false): AgentTask {
        if (window.missingCurrent && !confirmMissing || window.bothMissing) throw TaskConflict()
        return commitAcceptance(window.task, null, null, window, edits)
    }

    suspend fun acceptLocated(window: ComparisonWindow, sessionId: String, authorized: () -> Boolean) =
        commitAcceptance(window.task, null, null, window, locationSession = sessionId, locationAuthorized = authorized)

    private suspend fun commitAcceptance(
        task: AgentTask, suggestion: PlanSuggestion?, stillAuthorized: (() -> Boolean)?,
        window: ComparisonWindow? = null, edits: List<Finding>? = null,
        locationSession: String? = null, locationAuthorized: (() -> Boolean)? = null,
    ) = withContext(Dispatchers.IO) {
        if (task.phase != TaskPhase.REVIEW) throw TaskConflict()
        val plan = task.plan
        val attempt = plan.attempts.last()
        val next = checkNotNull(plan.next)
        check(next.id == attempt.stepId && plan.planVersion == attempt.planVersion)
        val steps = plan.steps.map { if (it.id == next.id) it.copy(acceptedRun = attempt.id) else it }
        val done = steps.all { it.acceptedRun != null }
        if (locationSession != null && (window == null || window.missingCurrent || done ||
                next.stage !in listOf(EvidenceStage.LOCATE_A, EvidenceStage.LOCATE_B) ||
                attempt.sessionId != locationSession || locationAuthorized?.invoke() != true)) throw TaskConflict()
        if (stillAuthorized != null && (!plan.autonomous || attempt.verification != TaskVerification.VERIFIED ||
                !stillAuthorized())) throw TaskConflict()
        if (plan.comparison != null) {
            if (window == null || window.task != task || !attempt.exactReceipt() ||
                stillAuthorized != null || suggestion != null) throw TaskConflict()
            if (edits != null) {
                require(done && edits.map { it.a to it.b } == window.findings.map { it.a to it.b })
                EvidenceProtocol.validate(window.quotes, edits)
                require(edits.all { com.kiyori.data.audit.ConversationAuditRedactor.redactText(it.conclusion).replacementCount == 0 })
            }
            window.recheck()
        }
        val artifact = if (done && plan.artifact != null) verifyArtifact(plan) else null
        database.withTransaction {
            requireCurrent(task)
            requireBinding(task)
            requireAcceptedEvidence(task)
            val saved = requireEvidence(task.chatId, attempt)
            if (locationSession != null) {
                val side = if (next.stage == EvidenceStage.LOCATE_A) 0 else 1
                val letter = "AB"[side].toString()
                val approved = checkNotNull(window)
                val located = EvidenceProtocol.locate(letter, approved.pages[side], saved.content)
                if (located != approved.quotes.filter { it.id.startsWith(letter) } ||
                    locationAuthorized?.invoke() != true) throw TaskConflict()
            }
            if (stillAuthorized != null && (verifyCheck(plan, next, attempt, saved.content) != TaskVerification.VERIFIED ||
                    !stillAuthorized())) throw TaskConflict()
            val acceptedRun = plan.closeReview().attempts.last().copy(
                acceptedAt = System.currentTimeMillis(),
                acceptance = when {
                    locationSession != null -> TaskAcceptance.LOCATION_V1
                    stillAuthorized != null -> TaskAcceptance.HOST_V1
                    else -> TaskAcceptance.USER
                },
            )
            var accepted = plan.record(acceptedRun).copy(steps = steps, artifactDigest = artifact,
                comparison = plan.comparison?.copy(edits = edits))
            if (suggestion != null) {
                // 必须是同一条已持久化回复的原提案，禁止旧预览覆盖用户手动调整。
                if (done || PlanSuggestion.parse(saved.content, plan) != suggestion) throw TaskConflict()
                val chat = database.chatDao().getChatById(task.chatId) ?: throw TaskConflict()
                accepted = TaskDraft(
                    plan.goal, plan.criteria, suggestion.pending.joinToString("\n"),
                    plan.artifact.orEmpty(), plan.toolLimit, plan.policy?.copy(autonomous = false),
                ).toPlan(chat, accepted.record(acceptedRun.copy(acceptedChangeReason = suggestion.reason)))
            }
            val updated = task.save(
                if (done) TaskPhase.COMPLETED else TaskPhase.READY,
                accepted,
            )
            if (locationSession != null && locationAuthorized?.invoke() != true) throw TaskConflict()
            updated
        }
    }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private suspend fun requireReport(task: AgentTask): ComparisonPlan {
        requireCurrent(task)
        requireBinding(task)
        val plan = task.plan
        val comparison = plan.comparison ?: throw TaskConflict()
        if (task.phase != TaskPhase.COMPLETED || plan.next != null ||
            plan.attempts.last().acceptance != TaskAcceptance.USER ||
            plan.steps.last().acceptedRun != plan.attempts.last().id) throw TaskConflict()
        requireAcceptedEvidence(task)
        return comparison
    }

    // 先登记待核对的目标和预期摘要，再独占创建。跨文件系统与数据库不存在共同提交点。
    // 只在用户明确重核后收尾，不因同名、取消或断电而重新写入或删除目标。
    suspend fun saveReport(preview: ReportPreview, approve: FileApproval) = withContext(Dispatchers.IO) {
        val task = preview.window.task
        val comparison = database.withTransaction { requireReport(task) }
        val target = ReportTarget(checkNotNull(task.plan.workspace), preview.name)
        if (comparison.deliveries.size >= MAX_REPORTS) throw TaskConflict()
        if (comparison.deliveries.any { it.name == preview.name } ||
            comparison.sources.any { it.relativePath == preview.name }) throw java.nio.file.FileAlreadyExistsException(preview.name)
        val write = approve("write_file_binary", target.path.toString())
        val read = approve("read_file_binary", target.path.toString())
        val root = target.identity()
        preview.window.recheck()
        sourceCheck(write() && read(), SourceIssue.ACCESS)
        sourceCheck(target.identity() == root)
        target.requireNew()
        val bytes = preview.markdown.toByteArray()
        val pending = ReportDelivery(preview.name, task.plan.attempts.last().id, task.plan.planVersion,
            root, sha256Of(bytes), System.currentTimeMillis())
        val reserved = database.withTransaction {
            requireReport(task)
            task.save(TaskPhase.COMPLETED, task.plan.copy(comparison =
                comparison.copy(deliveries = comparison.deliveries + pending)))
        }
        preview.window.recheck()
        database.withTransaction { requireReport(reserved) }
        val fileId = target.write(bytes, root) { write() && read() }
        sourceCheck(target.matches(pending.copy(fileId = fileId), read))
        preview.window.recheck()
        sourceCheck(write() && read(), SourceIssue.ACCESS)
        verifyDelivery(reserved, pending, fileId)
    }

    suspend fun recheckReport(task: AgentTask, record: ReportDelivery, approve: FileApproval) = withContext(Dispatchers.IO) {
        val comparison = database.withTransaction { requireReport(task) }
        if (record !in comparison.deliveries || task.plan.planVersion != record.planVersion ||
            task.plan.attempts.last().id != record.reportRun) throw TaskConflict()
        val target = ReportTarget(checkNotNull(task.plan.workspace), record.name)
        val read = approve("read_file_binary", target.path.toString())
        sourceCheck(target.matches(record, read))
        verifyDelivery(task, record)
    }

    private suspend fun verifyDelivery(task: AgentTask, record: ReportDelivery, fileId: String? = record.fileId) = database.withTransaction {
        val comparison = requireReport(task)
        if (record !in comparison.deliveries) throw TaskConflict()
        val records = comparison.deliveries.map {
            if (it == record) it.copy(verifiedAt = System.currentTimeMillis(), fileId = fileId) else it
        }
        task.save(TaskPhase.COMPLETED, task.plan.copy(comparison = comparison.copy(deliveries = records)))
    }

    private fun isAndroid(env: String?) = env.isNullOrBlank() || env.equals("android", ignoreCase = true)

    /** 文件观察与数据库写入不共享锁。只保存观察时的元数据指纹，事务内再核对归属。 */
    suspend fun attachMaterial(project: AgentProject, source: ProjectChatSummary, path: String) = withContext(Dispatchers.IO) {
        require(path.length in 1..240 && path == path.trim() &&
            com.kiyori.data.audit.ConversationAuditRedactor.redactText(path).replacementCount == 0)
        val root = database.withTransaction { projects.requireSource(project, source) }
        val signature = inspectArtifact(root, source.workspaceEnv, path)
        val material = ProjectMaterial(source.id, path, project.projectId, root, source.workspaceEnv,
            signature, System.currentTimeMillis())
        database.withTransaction {
            projects.requireSource(project, source)
            val links = database.agentProjectDao()
            if (links.material(source.id, path) != null || links.materialCount(project.projectId) >= 40) throw TaskConflict()
            links.addMaterial(material)
        }
        material
    }

    private suspend fun requireMaterial(material: ProjectMaterial) = database.withTransaction {
        val links = database.agentProjectDao()
        val chat = database.chatDao().getChatById(material.chatId) ?: throw TaskConflict()
        if (chat.workspace != material.workspace || chat.workspaceEnv != material.environment ||
            links.forChat(material.chatId)?.projectId != material.projectId ||
            links.material(material.chatId, material.relativePath) != material
        ) throw TaskConflict()
    }

    internal suspend fun readPair(project: AgentProject, pair: List<ProjectMaterial>, approve: FileApproval) =
        withContext(Dispatchers.IO) {
            require(pair.size == 2 && pair.distinct().size == 2 && !project.archived)
            suspend fun validate() = database.withTransaction {
                if (database.agentProjectDao().get(project.projectId) != project) throw TaskConflict()
                pair.forEach {
                    require(it.projectId == project.projectId && isAndroid(it.environment))
                    requireMaterial(it)
                }
            }
            validate()
            val previews = pair.map {
                val preview = readSource(it.workspace, it.relativePath, approve)
                sourceCheck(com.kiyori.data.audit.ConversationAuditRedactor
                    .redactText(preview.lines.joinToString("\n")).replacementCount == 0, SourceIssue.SENSITIVE)
                preview
            }
            sourceCheck(previews.first().identity != previews.last().identity && !previews.first().sameFile(previews.last()))
            previews.forEach { it.validate() }
            validate()
            previews
        }

    suspend fun materialMatches(material: ProjectMaterial): Boolean = withContext(Dispatchers.IO) {
        requireMaterial(material)
        val actual = inspectArtifact(material.workspace, material.environment, material.relativePath)
        requireMaterial(material)
        actual == material.digest
    }

    suspend fun materialDirectory(material: ProjectMaterial): String = withContext(Dispatchers.IO) {
        materialMatches(material)
        checkNotNull(File(material.workspace, material.relativePath).parent)
    }

    suspend fun deliveryMatches(task: AgentTask): Boolean = withContext(Dispatchers.IO) {
        val plan = task.plan
        if (task.phase != TaskPhase.COMPLETED || plan.artifactDigest == null || task.projectId == null) throw TaskConflict()
        suspend fun checkSource() = database.withTransaction {
            requireCurrent(task)
            val source = database.chatDao().getChatById(task.chatId) ?: throw TaskConflict()
            if (database.agentProjectDao().forChat(task.chatId)?.projectId != task.projectId ||
                source.workspace != plan.workspace || source.workspaceEnv != plan.environment
            ) throw TaskConflict()
        }
        checkSource()
        val actual = verifyArtifact(plan)
        checkSource()
        actual == plan.artifactDigest
    }

    suspend fun deliveryDirectory(task: AgentTask): String {
        deliveryMatches(task)
        return checkNotNull(File(checkNotNull(task.plan.workspace), checkNotNull(task.plan.artifact)).parent)
    }

    internal fun verifyArtifact(plan: TaskCheckpoint): String =
        inspectArtifact(plan.workspace, plan.environment, checkNotNull(plan.artifact))

    /** 只查看用户填写的本地相对路径的元数据，不经模型回复发现文件，不读取正文。 */
    private fun inspectArtifact(workspace: String?, environment: String?, relative: String): String {
        if (!isAndroid(environment) || workspace == null) throw ArtifactUnavailable()
        try {
            val root = File(workspace)
            if (!root.isAbsolute || root.parentFile == null || root.toPath().toRealPath() != root.toPath() ||
                relative.split('/').any { it.isEmpty() || it == "." }) throw ArtifactUnavailable()
            com.kiyori.platform.storage.ArtifactPathRules.resolveRelative("/artifacts", relative)
            val file = File(root, relative)
            if (!root.isDirectory || file.canonicalFile != file || !file.toPath().startsWith(root.toPath()) ||
                file.toPath().toRealPath() != file.toPath()) {
                throw ArtifactUnavailable()
            }
            val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (!attributes.isRegularFile || !file.canRead() || attributes.size() == 0L) throw ArtifactUnavailable()
            return digest(listOf(file.path, attributes.size(), attributes.lastModifiedTime().toMillis()).joinToString("\u0000"))
        } catch (_: java.io.IOException) {
            throw ArtifactUnavailable()
        } catch (_: SecurityException) {
            throw ArtifactUnavailable()
        } catch (_: IllegalArgumentException) {
            throw ArtifactUnavailable()
        }
    }
}
