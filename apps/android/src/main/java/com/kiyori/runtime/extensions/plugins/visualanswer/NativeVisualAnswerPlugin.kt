package com.kiyori.runtime.extensions.plugins.visualanswer

import android.content.Context
import com.kiyori.data.preferences.DisplayPreferencesManager
import com.kiyori.data.preferences.VisualAnswerDensity
import com.kiyori.runtime.chat.hooks.PromptHookContext
import com.kiyori.runtime.chat.hooks.PromptHookMutation
import com.kiyori.runtime.chat.hooks.PromptHookRegistry
import com.kiyori.runtime.chat.hooks.SystemPromptComposeHook
import com.kiyori.runtime.extensions.plugins.OperitPlugin
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-chat override mode for Visual Answers.
 */
enum class ChatVisualAnswerMode {
    FOLLOW_GLOBAL,
    TEXT_ONLY,
    AUTO,
}

/**
 * Native built-in Visual Answers plugin (peer to NativePlanModePlugin, NativeSubagentPlugin,
 * and NativeScreenControlPlugin).
 *
 * Ownership invariants:
 * - Global enabled flag & density belong uniquely to [DisplayPreferencesManager].
 * - When disabled globally or set to [ChatVisualAnswerMode.TEXT_ONLY] for the active chat,
 *   the [SystemPromptComposeHook] returns `null` (0 prompt tokens added).
 * - Never injects into background summarization, title generation, or lightweight subagents.
 * - Visual Answers does NOT require tool execution to be enabled.
 */
object NativeVisualAnswerPlugin : OperitPlugin {
    override val id: String = "builtin.native.visual_answer"

    const val TOGGLE_ID = "visual_answer"

    private val installed = AtomicBoolean(false)
    private val pluginScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()
    private val enabledGeneration = AtomicLong(0L)
    private val densityGeneration = AtomicLong(0L)
    private val perChatModeOverrides = ConcurrentHashMap<String, ChatVisualAnswerMode>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var enabledCache: Boolean? = null

    @Volatile
    private var densityCache: VisualAnswerDensity? = null

    @Volatile
    private var stateChangedListener: (() -> Unit)? = null

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun setOnStateChangedListener(listener: (() -> Unit)?) {
        stateChangedListener = listener
    }

    private fun notifyStateChanged() {
        stateChangedListener?.invoke()
    }

    override fun register() {
        if (!installed.compareAndSet(false, true)) return
        PromptHookRegistry.registerSystemPromptComposeHook(visualAnswerSystemPromptHook)
    }

    fun isEnabledSync(context: Context? = appContext): Boolean {
        enabledCache?.let { return it }
        val ctx = context?.applicationContext ?: return true
        return runCatching {
            runBlocking { DisplayPreferencesManager.getInstance(ctx).enableVisualAnswers.first() }
        }.getOrDefault(true).also { enabledCache = it }
    }

    fun getDensitySync(context: Context? = appContext): VisualAnswerDensity {
        densityCache?.let { return it }
        val ctx = context?.applicationContext ?: return VisualAnswerDensity.AUTO
        return runCatching {
            runBlocking { DisplayPreferencesManager.getInstance(ctx).visualAnswerDensity.first() }
        }.getOrDefault(VisualAnswerDensity.AUTO).also { densityCache = it }
    }

    /** 串行持久化并校验代际；失败时恢复已确认缓存值并把真实错误返回给调用方。 */
    suspend fun setEnabled(context: Context, enabled: Boolean): Result<Unit> {
        val ctx = context.applicationContext
        attachContext(ctx)
        val generation = enabledGeneration.incrementAndGet()
        enabledCache = enabled
        notifyStateChanged()
        return writeMutex.withLock {
            try {
                DisplayPreferencesManager.getInstance(ctx).saveDisplaySettings(enableVisualAnswers = enabled)
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (enabledGeneration.get() == generation) {
                    val confirmed = runCatching {
                        DisplayPreferencesManager.getInstance(ctx).enableVisualAnswers.first()
                    }.getOrNull()
                    enabledCache = confirmed
                    notifyStateChanged()
                }
                Result.failure(error)
            }
        }
    }

    fun setEnabledAsync(context: Context, enabled: Boolean) {
        pluginScope.launch { setEnabled(context, enabled) }
    }

    fun toggleEnabledAsync(context: Context) {
        val next = !isEnabledSync(context)
        setEnabledAsync(context, next)
    }

    /** 串行持久化密度并校验代际；失败时回滚缓存并向上回报。 */
    suspend fun setDensity(context: Context, density: VisualAnswerDensity): Result<Unit> {
        val ctx = context.applicationContext
        attachContext(ctx)
        val generation = densityGeneration.incrementAndGet()
        densityCache = density
        notifyStateChanged()
        return writeMutex.withLock {
            try {
                DisplayPreferencesManager.getInstance(ctx).saveDisplaySettings(visualAnswerDensity = density)
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (densityGeneration.get() == generation) {
                    val confirmed = runCatching {
                        DisplayPreferencesManager.getInstance(ctx).visualAnswerDensity.first()
                    }.getOrNull()
                    densityCache = confirmed
                    notifyStateChanged()
                }
                Result.failure(error)
            }
        }
    }

    fun setDensityAsync(context: Context, density: VisualAnswerDensity) {
        pluginScope.launch { setDensity(context, density) }
    }

    fun getChatMode(chatId: String?): ChatVisualAnswerMode {
        if (chatId.isNullOrBlank()) return ChatVisualAnswerMode.FOLLOW_GLOBAL
        return perChatModeOverrides[chatId] ?: ChatVisualAnswerMode.FOLLOW_GLOBAL
    }

    fun setChatMode(chatId: String, mode: ChatVisualAnswerMode) {
        if (chatId.isBlank()) return
        if (mode == ChatVisualAnswerMode.FOLLOW_GLOBAL) {
            perChatModeOverrides.remove(chatId)
        } else {
            perChatModeOverrides[chatId] = mode
        }
        notifyStateChanged()
    }

    fun clearChatMode(chatId: String) {
        perChatModeOverrides.remove(chatId)
    }

    fun isEffectiveEnabledForChat(context: Context?, chatId: String?): Boolean {
        if (!isEnabledSync(context)) return false
        return when (getChatMode(chatId)) {
            ChatVisualAnswerMode.TEXT_ONLY -> false
            ChatVisualAnswerMode.FOLLOW_GLOBAL, ChatVisualAnswerMode.AUTO -> true
        }
    }

    private fun usesChatPrompt(context: PromptHookContext): Boolean {
        val fn = context.functionType?.trim()?.uppercase(Locale.ROOT)
        return fn == null || fn == "CHAT"
    }

    private fun isEnglishUi(context: Context?): Boolean {
        val locale = context?.resources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        return locale.language.lowercase(Locale.ROOT).startsWith("en")
    }

    internal fun buildSystemPromptSection(
        useEnglish: Boolean,
        density: VisualAnswerDensity,
    ): String {
        val densityGuidance =
            if (useEnglish) {
                when (density) {
                    VisualAnswerDensity.COMPACT -> "Density: COMPACT — emit at most 1 visual block only when data comparison or interactive calculation clearly saves reading effort."
                    VisualAnswerDensity.AUTO -> "Density: AUTO — use visual blocks selectively for comparisons, trends, KPIs, timelines, tradeoffs, checklists, or interactive simulations."
                    VisualAnswerDensity.RICH -> "Density: RICH — proactively pair concise prose conclusions with structured visual blocks whenever comparisons, quantitative data, steps, or interactive models apply."
                }
            } else {
                when (density) {
                    VisualAnswerDensity.COMPACT -> "密度：精简 —— 仅在多维对比、数据趋势或交互试算明显提升理解效率时插入至多 1 块图示。"
                    VisualAnswerDensity.AUTO -> "密度：智能 —— 遇到方案对比、数值趋势、KPI 指标、时间轴、利弊权衡、行动清单或交互演示时按需插入图示。"
                    VisualAnswerDensity.RICH -> "密度：丰富 —— 凡涉及对比、量化数据、步骤流程、关系图或参数试算，积极用原生可视化卡片与精炼结论混排。"
                }
            }

        return if (useEnglish) {
            """
            [Kiyori Native Visual Answers (kiyori-viz v1)]
            Write the direct answer in the user's language first so the prose stands on its own.
            NEVER use visual blocks for casual greetings, simple one-line facts, pure code requests, or when the user asks for plain text.
            $densityGuidance
            When a visual genuinely helps, insert a top-level fenced code block with language `kiyori-viz` containing ONE strict JSON object:
            {"v":1,"id":"unique_id","kind":"...","title":"<=60 chars","summary":"<=240 chars","basis":"user|evidence|derived|simulated|illustrative","data":{...}}
            Complete `comparison` example (recommended is a zero-based column index, one value per column):
            {"v":1,"id":"routes","kind":"comparison","title":"Travel time","summary":"B is faster.","basis":"illustrative","data":{"columns":["A","B"],"recommended":1,"rows":[{"metric":"Minutes","values":["30","20"]}],"verdict":"B saves 10 minutes."}}
            Other kinds below show only the contents of the required `data` object. Never move these fields to the root.
            - `metrics`: {"items":[{"label":"","value":"","delta":"+12%","tone":"positive|negative|neutral"}]}
            - `bar`: {"labels":["A","B"],"unit":"","series":[{"name":"","values":[10,20]}]}
            - `line`: {"x":[1,2,3],"xUnit":"","unit":"","series":[{"name":"","values":[1,null,4]}]}
            - `donut` / `pie`: {"unit":"","slices":[{"label":"","value":40}]}
            - `scatter`: {"xUnit":"","yUnit":"","points":[{"x":1,"y":2,"label":"A"}]}
            - `heatmap`: {"rows":["R1"],"columns":["C1"],"unit":"","values":[[1]]}
            - `timeline`: {"unit":"s","spans":[{"id":"a","label":"","start":0,"duration":12,"lane":"Serial|Parallel"}]} OR {"steps":[{"badge":"Step 1","title":"","subtitle":"","detail":"","status":"done|active|upcoming"}]}
            - `tradeoff`: {"pros":[""],"cons":[""],"verdict":""}
            - `checklist`: {"items":[{"label":"","checked":false}]}
            - `review`: {"breadcrumb":"Project / Space","statusBadge":"Draft","actionLabel":"Mark Verified","tabs":[{"label":"Changed","items":[{"title":"","status":"Pending","entries":[{"badge":"A","source":"v1","content":""}],"verified":false}]}]}
            - `graph`: {"nodes":[{"id":"a","label":""}],"edges":[{"from":"a","to":"b","label":"","directed":false,"style":"solid|dashed|dotted"}]}
            - `calculator`: {"template":"weighted_mix_v1","coldMl":300,"hotMl":200,"coldC":20,"hotC":80} OR {"inputs":[{"id":"x","label":"","min":0,"max":100,"step":1,"default":10,"unit":""}],"outputs":[{"label":"","expr":"x * 2","unit":"","decimals":2}]}
            - `geometry`: {"template":"cube_slice_v1","edgeCm":2,"normal":"face|diagonal|body","offset":0,"yawDeg":18}
            - `grid`: {"template":"shortest_path_v1","rows":4,"cols":5,"start":[0,0],"end":[3,4],"walls":[[1,1]]}
            - `callout`: {"tone":"info|success|warning|tip","body":""}
            Keep kiyori-viz strictly declarative. No scripts or URLs. Mark illustrative/simulated data honestly in basis. Never fabricate sources or repeat every cell.
            For custom UI mockups, interactive explanations, algorithms or simulations beyond those shapes, use a separate top-level `kiyori-widget` fence with a self-contained HTML fragment (up to 256 KiB). Use inline CSS, SVG, Canvas and local JS. No network, file access, external imports, tools or navigation. No HTML document wrapper. All visible controls must work. Use responsive layouts from 240px, CSS var(--foreground), var(--card), var(--muted-foreground), var(--viz-series-1) through 6, .viz-grid, .btn, .form-range, .table-responsive, accessible labels, units, and live readouts. Use touch-action:pan-y on horizontal interactions. Restore window.openai.widgetState and save small non-sensitive JSON via window.openai.setWidgetState(state) on committed edits only. Handle rejected saves. Keep tab activation, panels and readouts synchronized. Pause motion on request. Show assumptions, distinguish examples. Do not wrap teaching code or standalone files as widgets.
            """.trimIndent()
        } else {
            """
            [Kiyori 原生可视化回答协议（kiyori-viz v1）]
            始终先用用户的语言写出可独立阅读的直接结论。
            日常寒暄、简单单句事实、纯代码编写或用户要求纯文本时，禁止输出可视化块。
            $densityGuidance
            当图示明显有助于理解时，在对应段落插入顶层反引号代码块（语言固定为 `kiyori-viz`），内含单个严格 JSON 对象：
            {"v":1,"id":"唯一ID","kind":"类型","title":"标题<=60字","summary":"摘要<=240字","basis":"user|evidence|derived|simulated|illustrative","data":{...}}
            `comparison` 对比矩阵完整示例（recommended 从 0 开始，每行 values 与列一一对应）：
            {"v":1,"id":"routes","kind":"comparison","title":"路线耗时","summary":"B 更快。","basis":"illustrative","data":{"columns":["A","B"],"recommended":1,"rows":[{"metric":"分钟","values":["30","20"]}],"verdict":"B 节省 10 分钟。"}}
            其他 kind 仅列出必填的 `data` 对象内容，禁止把这些字段移到根对象。
            - `metrics` 指标宫格：{"items":[{"label":"","value":"","delta":"+12%","tone":"positive|negative|neutral"}]}
            - `bar` 柱状图：{"labels":["A","B"],"unit":"","series":[{"name":"","values":[10,20]}]}
            - `line` 折线图：{"x":[1,2,3],"xUnit":"","unit":"","series":[{"name":"","values":[1,null,4]}]}
            - `donut` / `pie` 环形图：{"unit":"","slices":[{"label":"","value":40}]}
            - `scatter` 散点图：{"xUnit":"","yUnit":"","points":[{"x":1,"y":2,"label":"A"}]}
            - `heatmap` 热力图：{"rows":["上"],"columns":["左"],"unit":"","values":[[1]]}
            - `timeline` 时间轴：{"unit":"秒","spans":[{"id":"a","label":"","start":0,"duration":12,"lane":"串行执行|并行执行"}]} 或 {"steps":[{"badge":"第1步","title":"","subtitle":"","detail":"","status":"done|active|upcoming"}]}
            - `tradeoff` 利弊权衡：{"pros":[""],"cons":[""],"verdict":""}
            - `checklist` 可勾选清单：{"items":[{"label":"","checked":false}]}
            - `review` 交互对照原型：{"breadcrumb":"项目 / 空间","statusBadge":"草稿","actionLabel":"标记已核对","tabs":[{"label":"变化","items":[{"title":"","status":"未核对","entries":[{"badge":"A","source":"v1.md","content":""}],"verified":false}]}]}
            - `graph` 关系网络：{"nodes":[{"id":"a","label":""}],"edges":[{"from":"a","to":"b","label":"","directed":false,"style":"solid|dashed|dotted"}]}
            - `calculator` 交互计算器：{"template":"weighted_mix_v1","coldMl":300,"hotMl":200,"coldC":20,"hotC":80} 或 {"inputs":[{"id":"x","label":"","min":0,"max":100,"step":1,"default":10,"unit":""}],"outputs":[{"label":"","expr":"x * 2","unit":"","decimals":2}]}
            - `geometry` 三维正方体截面：{"template":"cube_slice_v1","edgeCm":2,"normal":"face|diagonal|body","offset":0,"yawDeg":18}
            - `grid` 网格最短路演练：{"template":"shortest_path_v1","rows":4,"cols":5,"start":[0,0],"end":[3,4],"walls":[[1,1]]}
            - `callout` 高亮结论卡：{"tone":"info|success|warning|tip","body":""}
            kiyori-viz 只允许声明数据，严禁脚本、外链或虚构来源。模拟/示意数据必须在 basis 如实标明，图后直接衔接观点，勿逐条复述图表内容。
            对以上结构无法充分表达的交互原型、算法、模拟实验或技术图解，单独使用顶层 `kiyori-widget` 围栏。内含独立 HTML 片段（上限 256 KiB），可使用内联 CSS、SVG、Canvas 和局部 JS，无需文档外壳。禁止联网、外部依赖、文件、工具调用和跳转。所有可见控件必须有效，宽度从 240px 起自适应。使用 var(--foreground)、var(--card)、var(--muted-foreground)、var(--viz-series-1) 至 6，.viz-grid、.btn、.form-range、.table-responsive。给出单位、标签、实时读数，横拖区设 touch-action:pan-y。读取 window.openai.widgetState，确认操作后用 window.openai.setWidgetState(state) 保存少量非敏感 JSON 并处理异步失败。标签选择、面板和读数同步，动画可暂停。标注假设和模拟数据。教学代码或独立文件请求不可用该围栏。
            """.trimIndent()
        }
    }

    private val visualAnswerSystemPromptHook = object : SystemPromptComposeHook {
        override val id: String = "native.visual_answer.system_prompt"

        override fun onEvent(context: PromptHookContext): PromptHookMutation? {
            if (context.stage != "after_compose_system_prompt") return null
            if (!usesChatPrompt(context)) return null
            if (context.metadata["isSubagent"] == true && context.metadata["subagentLightweight"] == true) return null
            val chatId = context.chatId
            if (!isEffectiveEnabledForChat(appContext, chatId)) return null

            val useEnglish = context.useEnglish ?: isEnglishUi(appContext)
            val density = getDensitySync(appContext)
            val base = context.systemPrompt.orEmpty().trim()
            val extra = buildSystemPromptSection(useEnglish = useEnglish, density = density)
            val merged = if (base.isEmpty()) extra else "$base\n\n$extra"
            return PromptHookMutation(systemPrompt = merged)
        }
    }
}
