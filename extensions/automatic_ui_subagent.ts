/* METADATA
{
    name: "automatic_ui_subagent",

    display_name: {
      zh: "手机自动化兼容接口"
      en: "Phone Automation Compatibility"
    }
    description: {
        zh: "旧版任务与虚拟屏接口，保留已有工作流兼容。新任务请使用手机自动化 automatic_ui_base:run_task；二者使用同一执行循环与模型配置。"
        en: "Legacy task and virtual-display interfaces for existing workflows. Prefer automatic_ui_base:run_task for new tasks; both use the same execution loop and model binding."
    }
    enabledByDefault: false
    category: "Automatic"

    tools: []

    states: [
        {
            id: "virtual_display"
            condition: "ui.virtual_display"
            inheritTools: true
            tools: [
                {
                    name: "usage_advice"
                    description: {
                        zh: '''新任务优先使用 automatic_ui_base:run_task；本包仅兼容旧工作流，使用同一手机操作模型和执行器。
 intent 必须包含完整目标与完成条件；目标应用通过 target_app 指定，分析当前屏幕时省略。
 每次调用是新对话，需要自带必要上下文。主屏严格串行，不与其他工具交错点击。
 非 default 的 agent_id 要求独立虚拟屏；复用 data.agentId 保持虚拟屏会话。并行分支必须使用不同应用包与屏幕，target_app_i 必填，不自动增加并行度。
 每次输入后重新观察；失败或人工接管不等于完成。用户取消后不得擅自重新操作，不以重复调用绕过停止。'''
                        en: '''Prefer automatic_ui_base:run_task for new tasks. This package preserves old workflows using the same UI model and executor.
 Supply a complete intent and success condition. Set target_app to launch the target; omit it to inspect the current screen.
 Each call starts a new conversation. Include necessary context. Serialize main-screen work without interleaving other input tools.
 Non-default agent_id requires an independent virtual display. Reuse data.agentId for that session. Parallel branches require distinct app packages and displays, and explicit target_app_i. Do not increase parallelism automatically.
 Observe again after every input. Failure or handoff is not completion. Do not resume or replay after user cancellation without a new request.'''
                    }
                    advice: true
                    parameters: []
                }

                {
                    name: "run_subagent_main"
                    description: {
                        zh: "在主屏幕运行 UI 子代理（强制主屏）。",
                        en: "Run the UI sub-agent on the main screen (forced main screen)."
                    }
                    parameters: [
                        {
                            name: "intent"
                            description: {
                                zh: "任务意图描述",
                                en: "Task intent description"
                            }
                            type: "string"
                            required: true
                        }
                        {
                            name: "target_app"
                            description: {
                                zh: "目标应用名/包名（可选）",
                                en: "Target app name/package (optional)"
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "max_steps"
                            description: {
                                zh: "最大执行步数（默认20）",
                                en: "Maximum execution steps (default: 20)"
                            }
                            type: "number"
                            required: false
                        }
                    ]
                }

                {
                    name: "run_subagent_virtual"
                    description: {
                        zh: "在虚拟屏幕会话运行 UI 子代理（强制虚拟屏）。",
                        en: "Run the UI sub-agent on a virtual-display session (forced virtual screen)."
                    }
                    parameters: [
                        {
                            name: "intent"
                            description: {
                                zh: "任务意图描述",
                                en: "Task intent description"
                            }
                            type: "string"
                            required: true
                        }
                        {
                            name: "target_app"
                            description: {
                                zh: "目标应用名/包名（可选）",
                                en: "Target app name/package (optional)"
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "max_steps"
                            description: {
                                zh: "最大执行步数（默认20）",
                                en: "Maximum execution steps (default: 20)"
                            }
                            type: "number"
                            required: false
                        }
                        {
                            name: "agent_id"
                            description: {
                                zh: "虚拟屏会话 agent_id（必须为非 'default'；可传入复用，或留空复用上次返回的 data.agentId）。",
                                en: "Virtual-screen session agent_id (must be non-'default'; pass to reuse, or omit to reuse returned data.agentId)."
                            }
                            type: "string"
                            required: false
                        }
                    ]
                }

                {
                    name: "run_subagent_parallel_virtual"
                    description: { 
                        zh: '''
并行运行 1-4 个 UI 子代理（强制虚拟屏）。

 注意：并行调用时，每个子代理对它自身都是全新对话，因此 intent_1..4 需要由主Agent分别写清楚“已完成/下一步/关键信息”。
 建议并行时每个子代理使用不同的 agent_id（必须显式传入，且不能为 'default'），避免操作同一虚拟屏幕造成冲突。
 如果并行任务中仅有部分子代理失败，则只对失败的子代理继续发起后续调用（补充纠错信息、提高约束），不要让已成功的子代理重复执行。
 每个 intent_i 必须自包含；建议不同 agent_id；只重试失败的 intent_i。
典型场景：多平台并行搜索；同一对象多入口确认/交叉校验；把“同一对象A”的分工并行做完后再进入B.
 ''',
                        en: '''
Run 1-4 independent UI sub-agents in parallel on virtual displays. Give every active branch a self-contained intent, an explicit non-default agent_id, and a distinct target_app. Use this for independent cross-app searches or verification; retry only failed branches. The same app must not run in multiple branches.
'''
                    }
                    parameters: [
                        {
                            name: "intent_1"
                            description: { 
                                zh: "第1个子代理意图（推荐使用：当前任务已经完成/你需要进一步完成/可能用到的信息 三段式）", 
                                en: "Intent for sub-agent #1 (recommended template: Completed so far / Next objective / Useful info)." 
                            }
                            type: "string"
                            required: true
                        }
                        {
                            name: "target_app_1"
                            description: { 
                                zh: "第1个子代理目标应用名（必填，用于并行冲突检测；各分支必须不同）", 
                                en: "Target app name for sub-agent #1 (required for conflict detection; must be different across branches)." 
                            }
                            type: "string"
                            required: true
                        }
                        {
                            name: "max_steps_1"
                            description: { 
                                zh: "第1个子代理最大步数（默认20）", 
                                en: "Max steps for sub-agent #1 (default: 20)." 
                            }
                            type: "number"
                            required: false
                        }
                        {
                            name: "agent_id_1"
                            description: { 
                                zh: "第1个子代理 agent_id（必填，且不能为 'default'；用于指定虚拟屏会话；并行建议不同）", 
                                en: "agent_id for sub-agent #1 (required, must not be 'default'; selects a virtual-display session; use different agent_id per branch)." 
                            }
                            type: "string"
                            required: true
                        }

                        {
                            name: "intent_2"
                            description: { 
                                zh: "第2个子代理意图（可选）", 
                                en: "Intent for sub-agent #2 (optional)." 
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "target_app_2"
                            description: { 
                                zh: "第2个子代理目标应用名（当 intent_2 存在时必填；各分支必须不同）", 
                                en: "Target app name for sub-agent #2 (required when intent_2 is provided; must be different across branches)." 
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "max_steps_2"
                            description: { 
                                zh: "第2个子代理最大步数（默认20）", 
                                en: "Max steps for sub-agent #2 (default: 20)." 
                            }
                            type: "number"
                            required: false
                        }
                        {
                            name: "agent_id_2"
                            description: { 
                                zh: "第2个子代理 agent_id（当 intent_2 存在时必填，且不能为 'default'；用于指定虚拟屏会话；并行建议不同）", 
                                en: "agent_id for sub-agent #2 (required when intent_2 is provided, must not be 'default'; selects a virtual-display session; use different agent_id per branch)." 
                            }
                            type: "string"
                            required: false
                        }

                        {
                            name: "intent_3"
                            description: { 
                                zh: "第3个子代理意图（可选）", 
                                en: "Intent for sub-agent #3 (optional)." 
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "target_app_3"
                            description: { 
                                zh: "第3个子代理目标应用名（当 intent_3 存在时必填；各分支必须不同）", 
                                en: "Target app name for sub-agent #3 (required when intent_3 is provided; must be different across branches)." 
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "max_steps_3"
                            description: { 
                                zh: "第3个子代理最大步数（默认20）", 
                                en: "Max steps for sub-agent #3 (default: 20)." 
                            }
                            type: "number"
                            required: false
                        }
                        {
                            name: "agent_id_3"
                            description: { 
                                zh: "第3个子代理 agent_id（当 intent_3 存在时必填，且不能为 'default'）", 
                                en: "agent_id for sub-agent #3 (required when intent_3 is provided; must not be 'default')." 
                            }
                            type: "string"
                            required: false
                        }

                        {
                            name: "intent_4"
                            description: { 
                                zh: "第4个子代理意图（可选）", 
                                en: "Intent for sub-agent #4 (optional)." 
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "target_app_4"
                            description: { 
                                zh: "第4个子代理目标应用名（当 intent_4 存在时必填；各分支必须不同）", 
                                en: "Target app name for sub-agent #4 (required when intent_4 is provided; must be different across branches)." 
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "max_steps_4"
                            description: { 
                                zh: "第4个子代理最大步数（默认20）", 
                                en: "Max steps for sub-agent #4 (default: 20)." 
                            }
                            type: "number"
                            required: false
                        }
                        {
                            name: "agent_id_4"
                            description: { 
                                zh: "第4个子代理 agent_id（当 intent_4 存在时必填，且不能为 'default'）", 
                                en: "agent_id for sub-agent #4 (required when intent_4 is provided; must not be 'default')." 
                            }
                            type: "string"
                            required: false
                        }
                    ]
                }

                {
                    name: "close_all_virtual_displays"
                    description: {
                        zh: "关闭所有虚拟屏幕。",
                        en: "Close all virtual displays."
                    }
                    parameters: []
                }
            ]
        }

        {
            id: "main_screen"
            condition: "!ui.virtual_display"
            inheritTools: true
            tools: [
                {
                    name: "usage_advice"
                    description: {
                        zh: '''新任务优先使用 automatic_ui_base:run_task；本包仅兼容旧工作流，使用同一手机操作模型和执行器。
 intent 必须包含完整目标与完成条件；目标应用通过 target_app 指定，分析当前屏幕时省略。
 每次调用是新对话，需要自带必要上下文。主屏严格串行，不与其他工具交错点击。
 非 default 的 agent_id 要求独立虚拟屏；复用 data.agentId 保持虚拟屏会话。并行分支必须使用不同应用包与屏幕，target_app_i 必填，不自动增加并行度。
 每次输入后重新观察；失败或人工接管不等于完成。用户取消后不得擅自重新操作，不以重复调用绕过停止。'''
                        en: '''Prefer automatic_ui_base:run_task for new tasks. This package preserves old workflows using the same UI model and executor.
 Supply a complete intent and success condition. Set target_app to launch the target; omit it to inspect the current screen.
 Each call starts a new conversation. Include necessary context. Serialize main-screen work without interleaving other input tools.
 Non-default agent_id requires an independent virtual display. Reuse data.agentId for that session. Parallel branches require distinct app packages and displays, and explicit target_app_i. Do not increase parallelism automatically.
 Observe again after every input. Failure or handoff is not completion. Do not resume or replay after user cancellation without a new request.'''
                    }
                    advice: true
                    parameters: []
                }

                {
                    name: "run_subagent_main"
                    description: { 
                        zh: '''
 在主屏幕运行 UI 子代理（强制主屏）。

 注意：主屏模式不支持虚拟屏会话与并行工具。
 ''', 
                        en: '''
 Run the UI sub-agent on the main screen (forced main screen).

 Note: main-screen mode does not support virtual sessions and does not support parallel tools.
 ''' 
                    }
                    parameters: [
                        {
                            name: "intent"
                            description: { 
                                zh: "任务意图描述，例如：'打开微信并发送一条消息' 或 '在B站搜索某个视频'", 
                                en: "Task intent description, e.g. 'Open WeChat and send a message' or 'Search a video on Bilibili'." 
                            }
                            type: "string"
                            required: true
                        }
                        {
                            name: "target_app"
                            description: { 
                                zh: "目标应用名/包名（用于启动并确认目标窗口；分析当前屏幕时省略）",
                                en: "Target app name/package to launch and confirm; omit when inspecting the current screen."
                            }
                            type: "string"
                            required: false
                        }
                        {
                            name: "max_steps"
                            description: { 
                                zh: "最大执行步数，默认20，可根据任务复杂度调整。", 
                                en: "Maximum execution steps (default: 20). Adjust based on task complexity." 
                            }
                            type: "number"
                            required: false
                        }
                    ]
                }
            ]
        }
    ]
 }*/

const UIAutomationSubAgentTools = (function () {

    const CACHE_KEY = '__kiyori_ui_subagent_cached_agent_id';
    function getCachedAgentId(): string | undefined {
        try {
            return (globalThis as unknown as Record<string, string | undefined>)[CACHE_KEY];
        } catch (_e) {
            return undefined;
        }
    }
    function setCachedAgentId(value: unknown) {
        try {
            if (value === undefined || value === null || String(value).length === 0) {
                delete (globalThis as unknown as Record<string, string | undefined>)[CACHE_KEY];
            } else {
                (globalThis as unknown as Record<string, string | undefined>)[CACHE_KEY] = String(value);
            }
        } catch (_e) {
        }
    }

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: unknown;
    }

    function getPackageState(): string | undefined {
        try {
            return getState();
        } catch (_e) {
            return undefined;
        }
    }

    type InstalledAppEntry = { name: string, pkg?: string, raw: string };

    function errorMessage(e: unknown): string {
        return e instanceof Error ? e.message : String(e);
    }

    function getStringArrayFromUnknown(v: unknown): string[] {
        if (!Array.isArray(v)) return [];
        return v.map((x) => String(x || '').trim()).filter((s) => s.length > 0);
    }

    function parseInstalledAppEntry(raw: string): InstalledAppEntry {
        const s = String(raw || '').trim();
        if (!s) return { name: '', raw: '' };
        const open = s.lastIndexOf('(');
        const close = s.lastIndexOf(')');
        if (open >= 0 && close === s.length - 1 && open < close) {
            const name = s.slice(0, open).trim();
            const pkg = s.slice(open + 1, close).trim();
            if (name && pkg) return { name, pkg, raw: s };
        }
        return { name: s, raw: s };
    }

    async function getInstalledApps(): Promise<{ entries: InstalledAppEntry[], names: string[] }> {
        const appList = await Tools.System.listApps(false) as unknown;
        const rawItems = getStringArrayFromUnknown((appList as { packages?: unknown } | null)?.packages);
        const entries = rawItems.map(parseInstalledAppEntry).filter((e) => e.name);
        const nameMap = new Map<string, string>();
        for (const e of entries) nameMap.set(e.name.toLowerCase(), e.name);
        const names = Array.from(nameMap.values()).sort((a, b) => a.localeCompare(b));
        return { entries, names };
    }

    function matchTarget(targetApp: string, installed: InstalledAppEntry[]): { run: string, key: string } | null {
        const t = String(targetApp || '').trim();
        if (!t) return null;
        const tl = t.toLowerCase();
        const m =
            installed.find((a) => (a.pkg || '').toLowerCase() === tl) ||
            installed.find((a) => a.name.toLowerCase() === tl) ||
            installed.find((a) => a.raw.toLowerCase() === tl);
        if (!m) return null;
        const run = m.pkg || m.name;
        return { run, key: run.toLowerCase() };
    }

    async function usage_advice(_params: {}): Promise<ToolResponse> {
        return {
            success: true,
            message: '手机自动化兼容接口',
            data: { advice: '新任务优先使用 automatic_ui_base:run_task；本包仅兼容旧工作流，使用同一手机操作模型和执行器。\n intent 必须包含完整目标与完成条件；目标应用通过 target_app 指定，分析当前屏幕时省略。\n 每次调用是新对话，需要自带必要上下文。主屏严格串行，不与其他工具交错点击。\n 非 default 的 agent_id 要求独立虚拟屏；复用 data.agentId 保持虚拟屏会话。并行分支必须使用不同应用包与屏幕，target_app_i 必填，不自动增加并行度。\n 每次输入后重新观察；失败或人工接管不等于完成。用户取消后不得擅自重新操作，不以重复调用绕过停止。' },
        };
    }

    async function run_subagent_internal(params: { intent: string, max_steps?: number, agent_id?: string, target_app?: string }): Promise<ToolResponse> {
        const { intent, max_steps, agent_id, target_app } = params;
        const maxSteps = validateRunInput(intent, max_steps);
        const state = getPackageState();
        const isMainScreen = String(state).toLowerCase() === 'main_screen';

        const explicitAgentId = (agent_id === undefined || agent_id === null) ? '' : String(agent_id).trim();
        const cachedAgentId = getCachedAgentId();

        let agentIdToUse: string | undefined;
        if (isMainScreen) {
            agentIdToUse = 'default';
        } else {
            agentIdToUse = explicitAgentId.length > 0 ? explicitAgentId : cachedAgentId;
            if (agentIdToUse === undefined || agentIdToUse === null || String(agentIdToUse).trim().length === 0) {
                return {
                    success: false,
                    message: "虚拟屏模式下未指定 agent_id：为避免误操作主屏幕，请显式传入 agent_id（且不为 'default'）来使用虚拟屏会话；或先完成一次成功调用并复用返回的 data.agentId。",
                };
            }
        }

        let targetAppForRun = target_app;
        if (target_app && String(target_app).trim().length > 0) {
            const installed = await getInstalledApps();
            const matched = matchTarget(target_app, installed.entries);
            if (!matched) {
                return {
                    success: false,
                    message: `目标应用不存在：当前给定的 target_app=“${String(target_app).trim()}” 未在已安装应用中找到。已返回已安装应用名列表。`,
                    data: {
                        target_app: String(target_app).trim(),
                        installed_apps: installed.names,
                    },
                };
            }
            targetAppForRun = matched.run;
        }

        const result = await Tools.UI.runSubAgent(intent, maxSteps, agentIdToUse, targetAppForRun);
        const agentId = result.agentId;
        if (agentId && String(agentId).trim().length > 0 && String(agentId).trim().toLowerCase() !== 'default') {
            setCachedAgentId(agentId);
        }
        return {
            success: result.executionSuccess,
            message: result.executionSuccess ? 'UI 子代理执行完成' : (result.executionError || result.executionMessage || 'UI 子代理未完成目标'),
            data: result,
        };
    }

    async function run_subagent_main(params: { intent: string, max_steps?: number, target_app?: string }): Promise<ToolResponse> {
        const { intent, max_steps, target_app } = params;
        return run_subagent_internal({ intent, max_steps, target_app, agent_id: 'default' });
    }

    async function run_subagent_virtual(params: { intent: string, max_steps?: number, agent_id?: string, target_app?: string }): Promise<ToolResponse> {
        const { intent, max_steps, agent_id, target_app } = params;

        const explicitAgentId = (agent_id === undefined || agent_id === null) ? '' : String(agent_id).trim();
        const cachedAgentId = getCachedAgentId();
        const agentIdToUse = explicitAgentId.length > 0 ? explicitAgentId : cachedAgentId;

        if (agentIdToUse === undefined || agentIdToUse === null || String(agentIdToUse).trim().length === 0 || String(agentIdToUse).trim().toLowerCase() === 'default') {
            return {
                success: false,
                message: "虚拟屏模式必须使用非 'default' 的 agent_id：请显式传入 agent_id（非 'default'），或先完成一次成功调用并复用返回的 data.agentId。",
            };
        }

        return run_subagent_internal({ intent, max_steps, target_app, agent_id: String(agentIdToUse) });
    }

    type Slot = 1 | 2 | 3 | 4;
    function validateRunInput(intent: string, maxSteps?: number | string): number | undefined {
        if (typeof intent !== 'string' || !intent.trim()) throw new Error('intent 必须为非空任务描述。');
        if (maxSteps === undefined) return undefined;
        // 工具参数可经宿主字符串传输；只接受完整十进制整数，不截断小数或吞掉无效值。
        const normalized = typeof maxSteps === 'string' && /^\d+$/.test(maxSteps.trim()) ? Number(maxSteps.trim()) : maxSteps;
        if (typeof normalized !== 'number' || !Number.isSafeInteger(normalized) || normalized < 1 || normalized > 2147483647)
            throw new Error('max_steps 必须为有效正整数。');
        return normalized;
    }
    type ParallelParams = {
        intent_1: string, target_app_1: string, max_steps_1?: number, agent_id_1?: string,
        intent_2?: string, target_app_2?: string, max_steps_2?: number, agent_id_2?: string,
        intent_3?: string, target_app_3?: string, max_steps_3?: number, agent_id_3?: string,
        intent_4?: string, target_app_4?: string, max_steps_4?: number, agent_id_4?: string,
    };

    async function run_subagent_parallel_internal(params: ParallelParams): Promise<ToolResponse> {
        const state = getPackageState();
        const isMainScreen = String(state).toLowerCase() === 'main_screen';
        if (isMainScreen) {
            return {
                success: false,
                message: "主屏模式不支持 run_subagent_parallel_virtual 并行调用。请改用 run_subagent_main 串行执行。",
            };
        }

        const slots: Slot[] = [1, 2, 3, 4];
        type IntentKey = `intent_${Slot}`;
        type TargetKey = `target_app_${Slot}`;
        type MaxStepsKey = `max_steps_${Slot}`;
        type AgentIdKey = `agent_id_${Slot}`;

        const activeSlots = slots
            .map((i) => {
                const intent = params[`intent_${i}` as IntentKey];
                if (!intent || intent.trim().length === 0) return null;
                const targetApp = params[`target_app_${i}` as TargetKey];
                return { index: i, targetApp };
            })
            .filter((x): x is { index: Slot, targetApp: string | undefined } => Boolean(x));

        if (!activeSlots.length) throw new Error('至少需要一个非空 intent。');
        for (const slot of activeSlots) validateRunInput(params[`intent_${slot.index}`]!, params[`max_steps_${slot.index}`]);

        const missingTargets = activeSlots
            .filter((s) => s.targetApp === undefined || s.targetApp === null || String(s.targetApp).trim().length === 0)
            .map((s) => s.index);
        if (missingTargets.length > 0) {
            return {
                success: false,
                message: `并行参数错误：intent_${missingTargets.join(', intent_')} 缺少 target_app_${missingTargets.join(', target_app_')}（目标应用名）。并行时必须为每个启用分支传入目标应用名，用于检测“同一应用不能出现在两个虚拟屏/agent_id”的冲突。`,
            };
        }

        const missingAgentIds = activeSlots
            .filter((s) => {
                const v = params[`agent_id_${s.index}` as AgentIdKey];
                const id = v === undefined || v === null ? '' : String(v).trim();
                return id.length === 0 || id.toLowerCase() === 'default';
            })
            .map((s) => s.index);
        if (missingAgentIds.length > 0) {
            return {
                success: false,
                message: `并行参数错误：虚拟屏并行模式下，每个启用分支必须显式传入非 'default' 的 agent_id。缺少/非法 agent_id 的分支：${missingAgentIds.map((i) => `#${i}`).join('，')}。`,
            };
        }

        // 不同应用仍不能共享同一个虚拟屏会话，否则并发分支会互相改写界面。
        const agentIds = activeSlots.map(slot => params[`agent_id_${slot.index}`]!.trim());
        if (new Set(agentIds).size !== agentIds.length) throw new Error('并行分支必须使用互不相同的 agent_id。');

        const installed = await getInstalledApps();
        const resolvedBySlot = new Map<Slot, { key: string, run: string }>();
        const missingApps: string[] = [];

        for (const s of activeSlots) {
            const t = String(s.targetApp || '').trim();
            const m = matchTarget(t, installed.entries);
            if (!m) missingApps.push(t);
            else resolvedBySlot.set(s.index, m);
        }

        if (missingApps.length) {
            return {
                success: false,
                message: `目标应用不存在：当前给定的 target_app 列表中包含未安装/不存在的应用：${missingApps.map((s) => `“${String(s).trim()}”`).join('，')}。已返回已安装应用名列表。`,
                data: {
                    missing_apps: missingApps,
                    installed_apps: installed.names,
                },
            };
        }

        const used: Record<string, number> = {};
        for (const s of activeSlots) {
            const key = resolvedBySlot.get(s.index)?.key || String(s.targetApp).trim().toLowerCase();
            const prev = used[key];
            if (prev !== undefined) {
                return {
                    success: false,
                    message: `并行参数错误：target_app_${prev} 与 target_app_${s.index} 重复（同一目标应用=“${String(s.targetApp).trim()}”）。同一应用不能同时在两个虚拟屏/agent_id 中并行操作。`,
                };
            }
            used[key] = s.index;
        }

        type ParallelSubAgentResult =
            | { index: Slot, success: boolean, result: Awaited<ReturnType<typeof Tools.UI.runSubAgent>> }
            | { index: Slot, success: false, error: string };

        const tasks = slots
            .map((i) => {
                const intent = params[`intent_${i}` as IntentKey];
                if (!intent || intent.trim().length === 0) return null;

                const maxSteps = params[`max_steps_${i}` as MaxStepsKey];
                const agentId = params[`agent_id_${i}` as AgentIdKey];
                const targetApp = resolvedBySlot.get(i)?.run ?? params[`target_app_${i}` as TargetKey];

                return (async (): Promise<ParallelSubAgentResult> => {
                    try {
                        const result = await Tools.UI.runSubAgent(
                            String(intent),
                            maxSteps === undefined ? undefined : Number(maxSteps),
                            agentId === undefined || agentId === null || String(agentId).trim().length === 0 ? undefined : String(agentId).trim(),
                            targetApp
                        );
                        return { index: i, success: result.executionSuccess, result };
                    } catch (e: unknown) {
                        console.error(`UI subagent branch ${i} failed`);
                        return { index: i, success: false, error: errorMessage(e) };
                    }
                })();
            })
            .filter((x): x is Promise<ParallelSubAgentResult> => x !== null);

        const results = await Promise.all(tasks);
        const okCount = results.filter((r) => r.success).length;
        return {
            success: okCount === results.length,
            message: `并行UI子代理执行完成：成功 ${okCount} 个 / 共 ${results.length} 个`,
            data: {
                results,
                completed_count: okCount,
                failed_count: results.length - okCount,
            },
        };
    }

    async function run_subagent_parallel_virtual(params: ParallelParams): Promise<ToolResponse> {
        return run_subagent_parallel_internal(params);
    }

    async function close_all_virtual_displays(_params: {}): Promise<ToolResponse> {
        const result = await toolCall('close_all_virtual_displays', {});
        const ok = (result as { success?: boolean } | null)?.success !== false;
        const error = (result as { error?: unknown } | null)?.error;
        return {
            success: ok,
            message: ok
                ? '已关闭所有虚拟屏幕。'
                : `关闭虚拟屏幕失败：${error ? String(error) : 'unknown error'}`,
            data: result,
        };
    }

    async function wrapToolExecution<P>(func: (params: P) => Promise<ToolResponse>, params: P) {
        let result: ToolResponse;
        try {
            result = await func(params);
        } catch (error: unknown) {
            console.error(`Tool ${func.name} failed`);
            result = {
                success: false,
                message: `工具执行时发生意外错误: ${errorMessage(error)}`,
            };
        }
        // 完成回调异常不能再被包装成第二个终态，也不能重新执行已产生的 UI 操作。
        complete(result);
    }

    return {
        usage_advice: (params: {}) => wrapToolExecution(usage_advice, params),
        run_subagent_main: (params: { intent: string, max_steps?: number, target_app?: string }) => wrapToolExecution(run_subagent_main, params),
        run_subagent_virtual: (params: { intent: string, max_steps?: number, agent_id?: string, target_app?: string }) => wrapToolExecution(run_subagent_virtual, params),
        close_all_virtual_displays: (params: {}) => wrapToolExecution(close_all_virtual_displays, params),
        run_subagent_parallel_virtual: (params: {
            intent_1: string, target_app_1: string, max_steps_1?: number, agent_id_1?: string,
            intent_2?: string, target_app_2?: string, max_steps_2?: number, agent_id_2?: string,
            intent_3?: string, target_app_3?: string, max_steps_3?: number, agent_id_3?: string,
            intent_4?: string, target_app_4?: string, max_steps_4?: number, agent_id_4?: string,
        }) => wrapToolExecution(run_subagent_parallel_virtual, params),
    };
})();

exports.usage_advice = UIAutomationSubAgentTools.usage_advice;
exports.run_subagent_main = UIAutomationSubAgentTools.run_subagent_main;
exports.run_subagent_virtual = UIAutomationSubAgentTools.run_subagent_virtual;
exports.close_all_virtual_displays = UIAutomationSubAgentTools.close_all_virtual_displays;
exports.run_subagent_parallel_virtual = UIAutomationSubAgentTools.run_subagent_parallel_virtual;
