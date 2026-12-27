package com.abrah.nightmare.embedded

import android.content.Context
import android.os.Build
import com.abrah.nightmare.canvas.RunLogState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONException
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors

data class GenerationLogSession(val id: String, val title: String, val date: String, val bytes: Long, val running: Boolean = false)
data class GenerationLogEntry(val sequence: Long, val time: String, val source: String, val node: String,
    val message: String, val error: Boolean, val warning: Boolean = false)
data class GenerationLogPage(val entries: List<GenerationLogEntry>, val matches: Int,
    val summary: List<Pair<String, String>> = emptyList())

/** 后端空行和终端控制码不承载诊断事实；严重级别按显式标记判断，不能把“0 errors”当失败。 */
internal object GenerationLogText {
    private val ansi = Regex("\u001B\\[[0-?]*[ -/]*[@-~]")
    private val error = Regex("(?i)\\[\\s*(?:error|fatal)\\s*]|<(?:E|F)>|^\\s*(?:error|fatal):")
    private val warning = Regex("(?i)\\[\\s*(?:warning|warn)\\s*]|<W>|^\\s*(?:warning|warn):")
    fun clean(message: String) = ansi.replace(message, "").replace('\r', '\n').trim()
    fun isError(message: String) = error.containsMatchIn(message)
    fun isWarning(message: String) = warning.containsMatchIn(message)
}

/** 在日志进入磁盘/剪贴板前处理常见凭据，包括后端 exec 行的命令行令牌。 */
object GenerationLogRedactor {
    private val privateKey = Regex("-----BEGIN [^-]*PRIVATE KEY-----[\\s\\S]*?(?:-----END [^-]*PRIVATE KEY-----|$)")
    private val bearer = Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]+")
    private val secret = Regex("(?i)([\\\"']?(?:authorization|proxy-authorization|cookie|set-cookie|api[-_]?key|access[-_]?token|refresh[-_]?token|auth[-_]?token|token|password|passwd|secret|signature|x-amz-signature)[\\\"']?\\s*[:=]\\s*)(?:\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,;&}]+)")
    private val cli = Regex("(?i)(--(?:api[-_]?key|auth[-_]?token|token|password|secret)(?:=|\\s+))(?:\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,]+)")
    private val cookie = Regex("(?im)(\\b(?:Cookie|Set-Cookie)\\s*:\\s*)[^\\r\\n]*")
    fun redact(value: String): String = cookie.replace(cli.replace(secret.replace(bearer.replace(
        privateKey.replace(value, "[私钥已脱敏]"), "$1 [已脱敏]"), "$1[已脱敏]"), "$1[已脱敏]"), "$1[已脱敏]")
}

/**
 * 原执行 owner 的诊断旁车，不持有生成状态。单队列维持应用/后端事件顺序，所有磁盘操作在 IO 线程。
 * 每次任务单独存档且不按行数截断；文件留在 noBackupFilesDir，只有用户主动保存/分享才离开应用。
 */
class GenerationLogStore internal constructor(private val directory: File) {
    private val writer = Executors.newSingleThreadExecutor { job -> Thread(job, "generation-log-io").apply { isDaemon = true } }
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    private val mutableFailure = MutableStateFlow<String?>(null)
    val failure = mutableFailure.asStateFlow()
    private var active = UUID.randomUUID().toString()
    private var sequence = 0L
    private var eventTime = 0L
    private var previous = RunLogState()
    private enum class Phase { ENVIRONMENT, RUNNING, SEALED }
    private var phase = Phase.ENVIRONMENT
    private val running get() = phase == Phase.RUNNING
    @Volatile var activeId: String = active
        private set
    private var legacyId: String? = null

    private fun file(id: String): File {
        require(id.matches(Regex("[a-f0-9-]{36}"))) { "日志标识无效" }
        return File(directory, "$id.jsonl")
    }

    private fun submit(action: () -> Unit): Boolean {
        val receivedAt = System.currentTimeMillis()
        try {
            writer.execute {
                try { eventTime = receivedAt; action() }
                catch (error: Exception) {
                    reportFailure(error)
                } finally { revision.value++ }
            }
            return true
        } catch (error: RuntimeException) {
            // 队列拒绝或创建工作线程失败时也不能阻断原任务启动及其 finally 中的清理。
            reportFailure(error)
            return false
        }
    }

    private fun write(source: String, message: String, node: String = "", error: Boolean = false) {
        check(directory.isDirectory || directory.mkdirs() || directory.isDirectory) { "无法创建日志目录" }
        val text = GenerationLogText.clean(message)
        if (text.isBlank()) return
        if (phase == Phase.SEALED) switchFile(UUID.randomUUID().toString())
        val entry = JSONObject().put("sequence", ++sequence)
            .put("time", SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.ROOT).format(Date(eventTime)))
            .put("source", source).put("node", GenerationLogRedactor.redact(node))
            .put("message", GenerationLogRedactor.redact(text))
            .put("error", error || (source in setOf("后端", "资源") && GenerationLogText.isError(text)))
            .put("warning", source in setOf("后端", "资源") && GenerationLogText.isWarning(text))
        file(active).appendText(entry.toString() + "\n", Charsets.UTF_8)
    }

    fun append(source: String, message: String, node: String = "", error: Boolean = false) {
        if (message.isBlank()) return
        submit { write(source, message, node, error) }
    }

    fun reportFailure(error: Exception) {
        val detail = GenerationLogRedactor.redact(error.message ?: error.javaClass.simpleName)
        mutableFailure.value = "日志记录失败：$detail"
        android.util.Log.e("GenerationLog", "Unable to persist generation diagnostics: $detail")
    }

    internal class Snapshot(val workflow: String, val modelSummary: String, val environment: String)

    private fun switchFile(id: String, next: Phase = Phase.ENVIRONMENT) {
        active = id
        activeId = id
        sequence = 0
        phase = next
    }

    /** 返回本轮身份，不从异步更新的 activeId 反查。快照求值前先排入任务头。 */
    internal fun openRecord(title: String): String? {
        val id = try {
            UUID.randomUUID().toString()
        } catch (error: RuntimeException) {
            reportFailure(error)
            return null
        }
        val accepted = submit {
            switchFile(id, Phase.RUNNING)
            previous = RunLogState()
            write("任务", "开始 · $title")
        }
        return id.takeIf { accepted }
    }

    internal fun attachSnapshot(id: String, capture: () -> Snapshot) {
        // 在调用方冻结画布，不能把可变的 ViewModel 留给异步 writer 读取。
        val frozen = try {
            capture()
        } catch (error: Exception) {
            // 异常正文可能带有工作流参数。只在对应任务中记录失败类别。
            val message = "任务快照读取失败：${error.javaClass.simpleName}"
            submit { if (running && active == id) write("记录错误", message, error = true) }
            return
        }
        submit {
            if (!running || active != id) return@submit
            write("环境", frozen.environment)
            write("模型", frozen.modelSummary)
            write("参数", frozen.workflow)
        }
    }

    @Synchronized
    fun begin(title: String, workflow: String, modelSummary: String, environment: String) {
        legacyId = openRecord(title)
        legacyId?.let { id -> attachSnapshot(id) { Snapshot(workflow, modelSummary, environment) } }
    }

    /** 直接观察每次赋值，避免异步 UI 订阅漏掉同一帧内的进度/节点事件。 */
    fun recordState(state: RunLogState) {
        submit { writeState(state) }
    }

    private fun writeState(state: RunLogState) {
        val old = previous
        // clearRunLog/批次重置只影响画布，不删除已落盘的历史。
        val prefix = if (state.lines === old.lines ||
            (state.lines.size >= old.lines.size && state.lines.take(old.lines.size) == old.lines)) old.lines.size else 0
        state.lines.drop(prefix).forEach { write("节点", it.text, it.id, it.bad) }
        if (state.now != old.now && state.now != null) write("进度", "开始节点", state.now)
        if (state.step != old.step || state.phase != old.phase) state.step?.let {
            write("进度", "${state.phase ?: "执行"} ${it.first}/${it.second} · ${state.stepLabel.orEmpty()}", state.now.orEmpty())
        }
        if (state.totalMs != old.totalMs && state.totalMs != null) write("耗时", "总耗时 ${state.totalMs} ms")
        if (state.keptCount != old.keptCount && state.keptCount > 0) write("作品", "已保留 ${state.keptCount} 件作品")
        previous = state
    }

    internal fun finishRecord(id: String, status: String, detail: String?) {
        submit {
            if (!running || active != id) return@submit
            try {
                write("终态", "$status${detail?.let { " · $it" }.orEmpty()}", error = status == "失败")
            } finally {
                // 磁盘写满也要解除本档删除保护。后续探测或应用事件只写独立的环境记录。
                phase = Phase.SEALED
            }
        }
    }

    @Synchronized
    fun end(status: String, detail: String?) {
        legacyId?.let { finishRecord(it, status, detail) }
        legacyId = null
    }

    // barrier 与读取在同一队列，导出固定在点击时已入队的事件边界，不受后续生成写入影响。
    private suspend fun <T> read(action: () -> T): T = withContext(Dispatchers.IO) {
        try { writer.submit<T> { action() }.get() }
        catch (error: java.util.concurrent.ExecutionException) { throw (error.cause ?: error) }
    }

    /** 删除与追加共用队列，先验证活动任务，再删除；绝不允许写入中的记录被清空后重新长出来。 */
    suspend fun delete(id: String) = read {
        check(id != active || !running) { "正在运行的记录不能删除，请等待任务结束" }
        val target = file(id)
        check(!target.exists() || target.delete()) { "无法删除运行记录" }
        if (id == active) switchFile(UUID.randomUUID().toString())
        revision.value++
    }

    suspend fun clearArchived(): Int = read {
        var removed = 0
        try {
            logFiles().filterNot { running && it.nameWithoutExtension == active }.forEach {
                check(it.delete()) { "部分记录未能删除，请重试" }
                removed++
                if (it.nameWithoutExtension == active) switchFile(UUID.randomUUID().toString())
            }
        } finally { revision.value++ }
        removed
    }

    private fun logFiles() = directory.listFiles().orEmpty().filter {
        it.isFile && it.name.matches(Regex("[a-f0-9-]{36}\\.jsonl"))
    }

    private fun entries(id: String, consume: (JSONObject) -> Unit) {
        file(id).useLines(Charsets.UTF_8) { lines -> lines.forEachIndexed { index, line ->
            val json = try { JSONObject(line).also { it.getLong("sequence"); it.getString("source"); it.getString("message"); it.getString("time") } }
            catch (_: JSONException) {
                // 进程在 append 中被杀可能留下半行。保留其余事实，显式标记缺口，不能伪装成完整成功记录。
                JSONObject().put("sequence", -(index + 1L)).put("time", "时间未知").put("source", "记录错误")
                    .put("message", "日志第 ${index + 1} 行不完整或损坏，该行无法还原；其余记录继续显示。")
                    .put("error", true)
            }
            val message = GenerationLogRedactor.redact(GenerationLogText.clean(json.getString("message")))
            if (message.isNotBlank()) {
                json.put("message", message)
                val backend = json.getString("source") in setOf("后端", "资源")
                json.put("error", json.optBoolean("error") || (backend && GenerationLogText.isError(message)))
                json.put("warning", json.optBoolean("warning") || (backend && GenerationLogText.isWarning(message)))
                consume(json)
            }
        } }
    }

    suspend fun sessions(): List<GenerationLogSession> = read {
        logFiles().sortedByDescending { it.lastModified() }.map { f ->
            val first = f.useLines(Charsets.UTF_8) { it.firstOrNull() }?.let { try { JSONObject(it) } catch (_: JSONException) { null } }
            GenerationLogSession(f.nameWithoutExtension, if (first?.optString("source") == "任务") first.optString("message") else "环境与应用记录",
                first?.optString("time").orEmpty(), f.length(), running && f.nameWithoutExtension == active)
        }
    }

    suspend fun page(id: String, query: String, tab: Int, errorsOnly: Boolean, limit: Int): GenerationLogPage = read {
        val selected = ArrayDeque<GenerationLogEntry>()
        var matches = 0
        val summary = GenerationLogSummary()
        entries(id) { json ->
            val source = json.getString("source")
            val entry = GenerationLogEntry(json.getLong("sequence"), json.getString("time"), source,
                json.optString("node"), json.getString("message"), json.optBoolean("error"), json.optBoolean("warning"))
            summary.accept(entry)
            val inTab = when (tab) {
                0 -> source !in setOf("后端", "应用", "参数", "环境", "模型", "资源")
                2 -> source in setOf("参数", "环境", "模型", "资源")
                else -> true
            }
            if (inTab && (!errorsOnly || entry.error) &&
                (query.isBlank() || listOf(entry.message, entry.node, source, entry.time).any { it.contains(query, ignoreCase = true) })) {
                matches++
                selected.addLast(entry)
                if (selected.size > limit) selected.removeFirst()
            }
        }
        GenerationLogPage(selected.toList(), matches, summary.rows())
    }

    suspend fun snapshot(id: String, destination: File, jsonl: Boolean): File = read {
        check(destination.parentFile!!.isDirectory || destination.parentFile!!.mkdirs()) { "无法创建导出目录" }
        // 读取已脱敏记录仍再次处理，旧版本或损坏来源不能绕过导出边界。
        destination.bufferedWriter(Charsets.UTF_8).use { output ->
            if (!jsonl) output.write("# Kiyori 图片生成日志\n\n任务 ID：$id\n\n包含本次记录的工作流、提示词、设备与运行日志；凭据已自动脱敏。\n\n")
            if (!jsonl) {
                val summary = GenerationLogSummary()
                entries(id) { summary.accept(it.toEntry()) }
                output.appendLine("## 运行摘要\n")
                summary.rows().forEach { (label, value) -> output.appendLine("- $label：$value") }
                output.appendLine("\n## 事件详情\n")
            }
            entries(id) { json ->
                if (jsonl) {
                    json.put("message", GenerationLogRedactor.redact(json.getString("message")))
                    json.put("node", GenerationLogRedactor.redact(json.optString("node")))
                    output.appendLine(json.toString())
                }
                else {
                    output.appendLine("### [${json.getString("time")}] ${json.getString("source")} ${json.optString("node")}${if (json.optBoolean("error")) " [错误]" else if (json.optBoolean("warning")) " [告警]" else ""}\n")
                    val message = GenerationLogRedactor.redact(json.getString("message"))
                    // 正文可能包含工作流 JSON、Markdown 或围栏；动态围栏避免提示词破坏导出结构。
                    val fence = "`".repeat(maxOf(3, (Regex("`+").findAll(message).maxOfOrNull { it.value.length } ?: 0) + 1))
                    output.appendLine(fence + if (json.getString("source") == "参数" && message.startsWith("{")) "json" else "text")
                    output.appendLine(message)
                    output.appendLine(fence)
                    output.appendLine()
                }
            }
        }
        destination
    }

    companion object {
        @Volatile private var instance: GenerationLogStore? = null
        fun get(context: Context): GenerationLogStore = instance ?: synchronized(this) {
            instance ?: GenerationLogStore(File(NightmareContext.wrap(context.applicationContext).noBackupFilesDir,
                "generation-logs")).also { instance = it }
        }

        fun environment(context: Context): String {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            return "Kiyori ${pkg.versionName} (${pkg.longVersionCode})\nAndroid ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}\n" +
                "${Build.MANUFACTURER} ${Build.MODEL} / ${Build.HARDWARE}\nABI ${Build.SUPPORTED_ABIS.joinToString()}\n" +
                "Nightmare ${com.abrah.nightmare.BuildConfig.VERSION_NAME} (${com.abrah.nightmare.BuildConfig.VERSION_CODE})"
        }
    }
}
