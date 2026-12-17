/* METADATA
{
    "name": "automatic_ui_base",
    "api_version": "1.0.0",

    "display_name": {
        "zh": "手机自动化",
        "en": "Phone Automation"
    },
    "description": {
        "zh": "统一手机自动化工具包。run_task 驱动手机 Agent 完成多步骤任务并独立核验；其余工具提供精准页面观察、截图、点击、输入、滑动与等待，所有任务自动记录到手机自动化任务日志。",
        "en": "Unified phone automation package. run_task executes self-contained multi-step tasks with independent completion verification, while step tools provide precise screen inspection, tapping, typing, swiping, and bounded waits. All runs are recorded in the phone automation task log."
    },
    "category": "Automatic",
    "enabledByDefault": true,
    "tools": [
        {
            "name": "run_task",
            "description": {
                "zh": "通过统一手机 Agent 完成自包含的多步骤任务（使用设置中的手机操作模型，实时展示步骤标题与补充/接管/暂停浮层，并独立核验结果）。默认 launch_mode=\"resume\" 会优先把后台已有应用原样切回前台（或迁移至虚拟屏小窗），直接从用户停留的当前页面继续，不重置回首页；设置 virtual_screen=true 或自定义 agent_id 可在独立悬浮小窗内执行自动化，与用户主屏操作互不干涉。返回时后台循环已彻底停止，失败或未确认完成时请先检查摘要与当前页面，切勿盲目重启。",
                "en": "Run a self-contained multi-step phone task using the configured UI model with live step controls and independent completion verification. Default launch_mode=\"resume\" brings an existing background app straight back to its parked page (or moves it to the virtual screen) without resetting to home; set virtual_screen=true or a custom agent_id to run inside an isolated floating PiP window without interfering with the user's main screen."
            },
            "parameters": [
                { "name": "intent", "type": "string", "required": true, "description": { "zh": "完整任务目标与明确的完成判定条件", "en": "Complete task goal and explicit success condition" } },
                { "name": "target_app", "type": "string", "required": false, "description": { "zh": "目标应用包名或名称（如 tv.danmaku.bili）；填 \"previous\" 自动接续用户上一个后台应用；分析当前屏幕时省略", "en": "Target package/app name (e.g. tv.danmaku.bili), or \"previous\" to resume the last background app; omit to inspect the current screen" } },
                { "name": "launch_mode", "type": "string", "required": false, "description": { "zh": "启动方式：'resume'（默认，保留后台已停留页面直接继续）、'current'（不切应用，直接操作当前画面）或 'fresh'（重新回到应用首页冷启）", "en": "Launch strategy: 'resume' (default, preserve existing background page), 'current' (stay on current screen), or 'fresh' (restart to app home)" } },
                { "name": "virtual_screen", "type": "boolean", "required": false, "description": { "zh": "设为 true 时在独立虚拟屏小窗内执行自动化，与用户主屏操作互不干涉（需 Shizuku/ADB 权限）", "en": "Set true to run inside an isolated floating virtual display window without interfering with the user's main screen (requires Shizuku/ADB)" } },
                { "name": "max_steps", "type": "number", "required": false, "description": { "zh": "最大步数，正整数，默认 20", "en": "Maximum steps as a positive integer, default 20" } },
                { "name": "agent_id", "type": "string", "required": false, "description": { "zh": "省略或 default 为主屏；其他 ID 复用或创建对应的独立虚拟屏小窗会话", "en": "Omit or default for main display; other IDs reuse or create an isolated virtual display session" } }
            ]
        },
        {
            "name": "usage_advice",
            "description": {
                "zh": "完整多步骤任务优先调用 run_task 并明确 target_app，一次只允许一条主屏操作链。若用户说“接着刚才的应用/在后台已经打开好的页面继续”，请保持默认 launch_mode=\"resume\"，并可传 target_app=\"previous\" 或先调用 list_recent_apps 确认包名；严禁在用户已停好页面时传 launch_mode=\"fresh\"。若用户希望后台小窗运行、不影响当前使用手机，请传 virtual_screen=true（或指定 agent_id）。run_task 返回时后台 Agent 已完全停止，若未确认完成请先阅读执行摘要或用 get_page_info 检查当前屏幕，避免重复返回与重复点击。单步操作优先用 click_element（按 text/contentDesc/resourceId）而非盲猜坐标；用户取消后不得擅自重新操作。",
                "en": "Prefer run_task with target_app for complete multi-step tasks; only one main-screen chain may run at a time. When the user already parked an app on a specific page in the background, keep default launch_mode=\"resume\" with target_app=\"previous\" or confirm the package via list_recent_apps—never pass launch_mode=\"fresh\". For non-interfering automation while the user keeps using their phone, set virtual_screen=true (or a custom agent_id). When run_task returns, the background agent has already stopped—read its summary before retrying. For manual steps, prefer click_element by text/contentDesc/resourceId over raw coordinates. Never resume after user cancellation without a new request."
            },
            "parameters": [],
            "advice": true
        },
        {
            "name": "list_recent_apps",
            "description": {
                "zh": "查询最近在后台停留的应用列表（按最近使用倒序，含包名、应用名、当前 Activity 与所在显示屏），便于直接接续用户已打开的页面。",
                "en": "List recently active background apps (most recent first, with package name, app label, top activity, and display id) so tasks can resume directly from the user's parked page."
            },
            "parameters": [
                { "name": "limit", "description": { "zh": "最多返回数量（1..20），默认 8", "en": "Maximum number of apps to return (1..20, default 8)." }, "type": "number", "required": false }
            ]
        },
        {
            "name": "app_launch",
            "description": {
                "zh": "按包名唤起应用。默认 launch_mode=\"resume\" 优先把后台已有页面原样切回前台，不重置回首页；传 launch_mode=\"fresh\" 可强制重开首页。若未找到对应应用，则返回已安装应用列表供选择。",
                "en": "Bring up or launch an app by package name. Default launch_mode=\"resume\" restores an existing background page without resetting to home; pass launch_mode=\"fresh\" to restart cleanly."
            },
            "parameters": [
                { "name": "package_name", "description": { "zh": "应用包名，例如 'tv.danmaku.bili' 或 'com.tencent.mm'", "en": "App package name, e.g. 'tv.danmaku.bili' or 'com.tencent.mm'." }, "type": "string", "required": true },
                { "name": "launch_mode", "description": { "zh": "启动方式：'resume'（默认，保留后台页面）或 'fresh'（重开首页）", "en": "Launch mode: 'resume' (default, preserve background page) or 'fresh' (cold home launch)." }, "type": "string", "required": false },
                { "name": "display_id", "description": { "zh": "可选目标显示屏 ID（如虚拟屏编号）", "en": "Optional target display ID (e.g. virtual display)." }, "type": "number", "required": false }
            ]
        },
        {
            "name": "get_page_info",
            "description": {
                "zh": "获取当前前台应用、Activity 及可见 UI 元素树（含文本、描述、资源 ID 与物理像素 bounds）。",
                "en": "Get the foreground app, current activity, and visible UI hierarchy with text, descriptions, resource IDs, and physical pixel bounds."
            },
            "parameters": [
                { "name": "format", "description": { "zh": "返回格式，可选 'xml' 或 'json'，默认 'xml'", "en": "Output format: 'xml' or 'json' (default 'xml')." }, "type": "string", "required": false },
                { "name": "detail", "description": { "zh": "详细程度，可选 'minimal'、'summary' 或 'full'，默认 'summary'", "en": "Detail level: 'minimal', 'summary', or 'full' (default 'summary')." }, "type": "string", "required": false }
            ]
        },
        {
            "name": "get_page_screenshot_image",
            "description": {
                "zh": "截取当前屏幕图像并注册为多模态图片返回，供视觉确认页面内容或播放器画面。",
                "en": "Capture the current screen as a multimodal image for visual inspection."
            },
            "parameters": []
        },
        {
            "name": "click_element",
            "description": {
                "zh": "按可见文本、无障碍描述、资源 ID、类名或物理边界精准点击页面元素，比盲算坐标更稳定。至少提供一个标识参数。",
                "en": "Click a UI element matched by text, contentDesc, resourceId, className, or physical bounds. Provide at least one selector."
            },
            "parameters": [
                { "name": "text", "description": { "zh": "元素可见文本（推荐）", "en": "Visible text of the element (recommended)." }, "type": "string", "required": false },
                { "name": "contentDesc", "description": { "zh": "元素无障碍描述 content-desc", "en": "Accessibility content description (content-desc)." }, "type": "string", "required": false },
                { "name": "resourceId", "description": { "zh": "元素资源 ID", "en": "Element resource ID." }, "type": "string", "required": false },
                { "name": "className", "description": { "zh": "元素类名", "en": "Element class name." }, "type": "string", "required": false },
                { "name": "index", "description": { "zh": "匹配项序号，从 0 开始，默认 0", "en": "0-based index among matched elements (default 0)." }, "type": "number", "required": false },
                { "name": "partialMatch", "description": { "zh": "是否启用包含/模糊匹配，默认 false", "en": "Enable partial substring matching (default false)." }, "type": "boolean", "required": false },
                { "name": "bounds", "description": { "zh": "元素物理边界，格式 '[left,top][right,bottom]'", "en": "Element physical bounds in '[left,top][right,bottom]' format." }, "type": "string", "required": false }
            ]
        },
        {
            "name": "tap",
            "description": {
                "zh": "在指定物理像素坐标模拟轻触点击（坐标基于完整屏幕物理像素）。",
                "en": "Simulate a tap at full-screen physical pixel coordinates."
            },
            "parameters": [
                { "name": "x", "description": { "zh": "物理像素 X 坐标", "en": "Physical pixel X coordinate." }, "type": "number", "required": true },
                { "name": "y", "description": { "zh": "物理像素 Y 坐标", "en": "Physical pixel Y coordinate." }, "type": "number", "required": true }
            ]
        },
        {
            "name": "double_tap",
            "description": {
                "zh": "在指定物理像素坐标模拟快速双击。",
                "en": "Simulate a double tap at full-screen physical pixel coordinates."
            },
            "parameters": [
                { "name": "x", "description": { "zh": "物理像素 X 坐标", "en": "Physical pixel X coordinate." }, "type": "number", "required": true },
                { "name": "y", "description": { "zh": "物理像素 Y 坐标", "en": "Physical pixel Y coordinate." }, "type": "number", "required": true }
            ]
        },
        {
            "name": "long_press",
            "description": {
                "zh": "在指定物理像素坐标模拟长按，适用于呼出菜单或长按交互。",
                "en": "Simulate a long press at full-screen physical pixel coordinates."
            },
            "parameters": [
                { "name": "x", "description": { "zh": "物理像素 X 坐标", "en": "Physical pixel X coordinate." }, "type": "number", "required": true },
                { "name": "y", "description": { "zh": "物理像素 Y 坐标", "en": "Physical pixel Y coordinate." }, "type": "number", "required": true }
            ]
        },
        {
            "name": "set_input_text",
            "description": {
                "zh": "向当前已聚焦的输入框写入文本（请先点击输入框使其获得焦点）。",
                "en": "Set text into the currently focused editable field."
            },
            "parameters": [
                { "name": "text", "description": { "zh": "要输入的文本内容", "en": "Text to input." }, "type": "string", "required": true }
            ]
        },
        {
            "name": "press_key",
            "description": {
                "zh": "模拟系统按键，例如 'KEYCODE_BACK'、'KEYCODE_HOME'、'KEYCODE_ENTER'。",
                "en": "Simulate a key press such as 'KEYCODE_BACK', 'KEYCODE_HOME', or 'KEYCODE_ENTER'."
            },
            "parameters": [
                { "name": "key_code", "description": { "zh": "Android 键码名称", "en": "Android key code name." }, "type": "string", "required": true }
            ]
        },
        {
            "name": "swipe",
            "description": {
                "zh": "在物理像素坐标间模拟滑动手势，用于翻页、滚动或下拉刷新。",
                "en": "Simulate a swipe gesture between full-screen physical pixel coordinates."
            },
            "parameters": [
                { "name": "start_x", "description": { "zh": "起始 X 坐标", "en": "Start X coordinate." }, "type": "number", "required": true },
                { "name": "start_y", "description": { "zh": "起始 Y 坐标", "en": "Start Y coordinate." }, "type": "number", "required": true },
                { "name": "end_x", "description": { "zh": "结束 X 坐标", "en": "End X coordinate." }, "type": "number", "required": true },
                { "name": "end_y", "description": { "zh": "结束 Y 坐标", "en": "End Y coordinate." }, "type": "number", "required": true },
                { "name": "duration", "description": { "zh": "滑动时长（毫秒），默认 300", "en": "Duration in milliseconds (default 300)." }, "type": "number", "required": false }
            ]
        },
        {
            "name": "wait",
            "description": {
                "zh": "短暂等待页面跳转或视频缓冲（0 到 10 秒），等待后请重新观察屏幕状态。",
                "en": "Wait briefly (0 to 10 seconds) for page transitions or media buffering, then observe the screen again."
            },
            "parameters": [
                { "name": "seconds", "description": { "zh": "等待秒数（0..10），默认 1.5", "en": "Wait duration in seconds (0..10), default 1.5." }, "type": "number", "required": false }
            ]
        }
    ]
}*/

const UIAutomationTools = (function () {

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: any;
    }

    interface AutomationRunResult {
        executionSuccess?: boolean;
        executionMessage?: string | null;
        executionError?: string | null;
        executionSteps?: number;
        agentId?: string | null;
        displayId?: number | null;
        finalState?: unknown;
        automationV2?: Record<string, unknown> | null;
    }

    function compactAutomationData(result: AutomationRunResult): Record<string, unknown> {
        // 完整执行摘要已置于顶层 message，data 中省略冗余的 executionMessage，避免主对话上下文重复占用 2-3 倍 token。
        const summary: Record<string, unknown> = {};
        if (typeof result.executionSuccess === 'boolean') summary.executionSuccess = result.executionSuccess;
        if (typeof result.executionSteps === 'number') summary.executionSteps = result.executionSteps;
        if (typeof result.agentId === 'string') summary.agentId = result.agentId;
        if (result.displayId !== undefined) summary.displayId = result.displayId;
        if (typeof result.executionError === 'string' && result.executionError.length > 0) {
            summary.executionError = result.executionError;
        }
        if (result.finalState !== undefined && result.finalState !== null) {
            summary.finalState = result.finalState;
        }
        if (result.automationV2 && typeof result.automationV2 === 'object' && !Array.isArray(result.automationV2)) {
            summary.automationV2 = result.automationV2;
        }
        return summary;
    }

    function parseOptionalBooleanFlag(raw: boolean | string | undefined, fieldName: string): boolean | undefined {
        if (raw === undefined) return undefined;
        if (typeof raw === 'boolean') return raw;
        if (typeof raw === 'string') {
            const normalized = raw.trim().toLowerCase();
            if (normalized === '') return undefined;
            if (normalized === 'true' || normalized === '1' || normalized === 'yes') return true;
            if (normalized === 'false' || normalized === '0' || normalized === 'no') return false;
        }
        throw new Error(`TARGET_CONFLICT: ${fieldName} 仅支持布尔值 true/false，收到: ${String(raw)}`);
    }

    function normalizeLaunchMode(raw: string | undefined): string | undefined {
        if (raw === undefined) return undefined;
        const normalized = raw.trim().toLowerCase();
        if (!normalized) return undefined;
        if (normalized === 'resume' || normalized === 'current' || normalized === 'fresh') {
            return normalized;
        }
        throw new Error(`launch_mode 仅支持 'resume'、'current' 或 'fresh'，收到: ${raw}`);
    }

    function extractErrorMessage(error: unknown): string {
        if (error instanceof Error) {
            return error.message.trim() || error.name || '未知错误';
        }
        if (typeof error === 'string') {
            return error.trim() || '未知错误';
        }
        if (error && typeof error === 'object') {
            const record = error as { message?: unknown; error?: unknown };
            if (typeof record.message === 'string' && record.message.trim()) {
                return record.message.trim();
            }
            if (typeof record.error === 'string' && record.error.trim()) {
                return record.error.trim();
            }
        }
        return '未知错误';
    }

    function extractErrorData(error: unknown): unknown {
        if (error && typeof error === 'object' && 'data' in error) {
            return (error as { data?: unknown }).data;
        }
        return undefined;
    }

    function isAutomationRunResult(value: unknown): value is AutomationRunResult {
        if (!value || typeof value !== 'object') return false;
        const record = value as Record<string, unknown>;
        return (
            typeof record.executionSuccess === 'boolean' ||
            typeof record.executionMessage === 'string' ||
            typeof record.executionError === 'string' ||
            typeof record.executionSteps === 'number'
        );
    }

    async function run_task(params: {
        intent: string;
        target_app?: string;
        launch_mode?: string;
        virtual_screen?: boolean | string;
        max_steps?: number | string;
        agent_id?: string;
    }): Promise<ToolResponse> {
        if (typeof params.intent !== 'string' || !params.intent.trim()) throw new Error('intent 必须为非空任务描述');
        const raw = params.max_steps;
        const limit = typeof raw === 'string' && /^\d+$/.test(raw.trim()) ? Number(raw.trim()) : raw;
        if (limit !== undefined && (typeof limit !== 'number' || !Number.isSafeInteger(limit) || limit < 1 || limit > 2147483647))
            throw new Error('max_steps 必须为有效正整数');
        const launchMode = normalizeLaunchMode(params.launch_mode);
        const explicitVirtual = parseOptionalBooleanFlag(params.virtual_screen, 'virtual_screen');
        const trimmedAgentId = typeof params.agent_id === 'string' ? params.agent_id.trim() : undefined;
        if (params.agent_id !== undefined && trimmedAgentId === '') {
            throw new Error('TARGET_CONFLICT: agent_id 不能为空白字符串，如需主屏请省略或传入 "default"');
        }
        // 在参数折算前严格拦截屏幕目标冲突，防止将虚拟屏请求静默落到主屏。
        if (trimmedAgentId === 'default' && explicitVirtual === true) {
            throw new Error('TARGET_CONFLICT: 不能同时指定 agent_id="default"（主屏）与 virtual_screen=true（虚拟屏）');
        }
        if (trimmedAgentId !== undefined && trimmedAgentId !== 'default' && explicitVirtual === false) {
            throw new Error(`TARGET_CONFLICT: 不能同时指定自定义虚拟屏 agent_id="${trimmedAgentId}" 与 virtual_screen=false`);
        }
        const resolvedAgentId = trimmedAgentId !== undefined
            ? trimmedAgentId
            : (explicitVirtual === true ? 'virtual_default' : undefined);
        try {
            const result = launchMode !== undefined
                ? await Tools.UI.runSubAgent(params.intent.trim(), limit, resolvedAgentId, params.target_app, launchMode)
                : await Tools.UI.runSubAgent(params.intent.trim(), limit, resolvedAgentId, params.target_app);
            return {
                success: result.executionSuccess === true,
                message: result.executionMessage || result.executionError || '手机自动化未确认完成',
                data: compactAutomationData(result),
            };
        } catch (error: unknown) {
            // 宿主 run_ui_subagent 在未确认完成时以 ToolResult(success=false, result=AutomationExecutionResult)
            // reject Promise；保留其结构化执行摘要和真实错误，避免退化成“未知错误”误导主模型。
            const detailData = extractErrorData(error);
            if (isAutomationRunResult(detailData)) {
                return {
                    success: false,
                    message: detailData.executionMessage || detailData.executionError || extractErrorMessage(error) || '手机自动化未确认完成',
                    data: compactAutomationData(detailData),
                };
            }
            return {
                success: false,
                message: `手机自动化任务未完成: ${extractErrorMessage(error)}`,
                ...(detailData !== undefined ? { data: detailData } : {}),
            };
        }
    }

    async function list_recent_apps(params: { limit?: number | string }): Promise<ToolResponse> {
        const raw = params?.limit;
        const limit = raw === undefined
            ? 8
            : (typeof raw === 'string' && /^\d+$/.test(raw.trim()) ? Number(raw.trim()) : raw);
        if (typeof limit !== 'number' || !Number.isSafeInteger(limit) || limit < 1 || limit > 20) {
            throw new Error('limit 必须为 1 到 20 之间的整数');
        }
        try {
            const rawJson = await Tools.System.listRecentApps(limit);
            let parsed: unknown = rawJson;
            if (typeof rawJson === 'string') {
                try {
                    parsed = JSON.parse(rawJson);
                } catch {
                    parsed = { raw: rawJson };
                }
            }
            const count = parsed && typeof parsed === 'object' && 'count' in parsed && typeof (parsed as { count?: unknown }).count === 'number'
                ? (parsed as { count: number }).count
                : 0;
            return {
                success: true,
                message: count > 0
                    ? `找到 ${count} 个近期后台应用（按最近使用排序）`
                    : '未检测到近期后台应用，请确认应用已在后台或开启 Shizuku/无障碍权限',
                data: parsed,
            };
        } catch (error: unknown) {
            const msg = extractErrorMessage(error);
            console.error(`list_recent_apps 执行失败: ${msg}`);
            return {
                success: false,
                message: `获取后台应用列表失败: ${msg}`,
            };
        }
    }

    async function get_page_info(params: { format?: 'xml' | 'json', detail?: 'minimal' | 'summary' | 'full' }): Promise<ToolResponse> {
        const format = params?.format || 'xml';
        const detail = params?.detail || 'summary';
        if (format === 'json') {
            const rawInfo = await Tools.UI.getPageInfo('json', detail);
            return { success: true, message: '成功获取页面信息', data: rawInfo };
        }
        if (typeof UINode !== 'undefined' && UINode && typeof UINode.getCurrentPage === 'function' && detail === 'summary') {
            const result = (await UINode.getCurrentPage()).toFormattedString!();
            return { success: true, message: '成功获取页面信息', data: result };
        }
        const pageInfo = await Tools.UI.getPageInfo(format, detail);
        if (typeof UINode !== 'undefined' && UINode && typeof UINode.fromPageInfo === 'function') {
            return { success: true, message: '成功获取页面信息', data: UINode.fromPageInfo(pageInfo).toFormattedString!() };
        }
        return { success: true, message: '成功获取页面信息', data: pageInfo };
    }

    async function get_page_screenshot_image(params: {}): Promise<ToolResponse> {
        try {
            // 截图路由与 UI 操作共用用户选择的执行器；无障碍不具有 shell 身份。
            const filePath = await Tools.UI.captureScreenshot();
            if (!filePath || !filePath.trim()) throw new Error('截图工具未返回有效图片路径');
            const imageLink = NativeInterface.registerImageFromPath(filePath);
            if (!/^<link type="image" id="[^"]+"><\/link>$/.test(imageLink)) throw new Error('截图图片注册失败');

            return {
                success: true,
                message: `截图已保存到 ${filePath}`,
                data: {
                    file_path: filePath,
                    image_link: imageLink,
                    raw_result: filePath,
                },
            };
        } catch (error: unknown) {
            const msg = extractErrorMessage(error);
            console.error(`获取屏幕截图失败: ${msg}`);
            return {
                success: false,
                message: `获取屏幕截图失败: ${msg}`,
            };
        }
    }

    async function tap(params: { x: number, y: number }): Promise<ToolResponse> {
        const result = await Tools.UI.tap(params.x, params.y);
        return { success: true, message: '点击操作成功', data: result };
    }

    async function double_tap(params: { x: number, y: number }): Promise<ToolResponse> {
        const first = await Tools.UI.tap(params.x, params.y);
        await Tools.System.sleep(120);
        const second = await Tools.UI.tap(params.x, params.y);
        return {
            success: true,
            message: '双击操作成功',
            data: { first, second },
        };
    }

    async function long_press(params: { x: number, y: number }): Promise<ToolResponse> {
        const result = await Tools.UI.longPress(params.x, params.y);
        return { success: true, message: '长按操作成功', data: result };
    }

    async function click_element(params: { text?: string, contentDesc?: string, resourceId?: string, className?: string, index?: number, partialMatch?: boolean, bounds?: string }): Promise<ToolResponse> {
        const result = await Tools.UI.clickElement(params);
        return { success: true, message: '点击元素操作成功', data: result };
    }

    async function set_input_text(params: { text: string }): Promise<ToolResponse> {
        const result = await Tools.UI.setText(params.text);
        return { success: true, message: '输入文本操作成功', data: result };
    }

    async function press_key(params: { key_code: string }): Promise<ToolResponse> {
        const result = await Tools.UI.pressKey(params.key_code);
        return { success: true, message: '按键操作成功', data: result };
    }

    async function swipe(params: { start_x: number, start_y: number, end_x: number, end_y: number, duration?: number }): Promise<ToolResponse> {
        const result = await Tools.UI.swipe(params.start_x, params.start_y, params.end_x, params.end_y, params.duration);
        return { success: true, message: '滑动操作成功', data: result };
    }

    async function wait(params: { seconds?: number | string }): Promise<ToolResponse> {
        const raw = params?.seconds;
        const seconds = raw === undefined ? 1.5 : (typeof raw === 'string' && raw.trim() !== '' ? Number(raw.trim()) : raw);
        if (typeof seconds !== 'number' || !Number.isFinite(seconds) || seconds < 0 || seconds > 10) {
            throw new Error('seconds 必须为 0 到 10 之间的有限数值');
        }
        const durationMs = Math.round(seconds * 1000);
        if (durationMs > 0) {
            await Tools.System.sleep(durationMs);
        }
        return {
            success: true,
            message: `已等待 ${seconds} 秒，请重新观察当前屏幕`,
            data: { seconds, duration_ms: durationMs },
        };
    }

    async function app_launch(params: { package_name: string; launch_mode?: string; display_id?: number | string }): Promise<ToolResponse> {
        if (!params.package_name) {
            return { success: false, message: '必须提供package_name参数' };
        }
        const launchMode = normalizeLaunchMode(params.launch_mode);
        const rawDisplay = params.display_id;
        const displayId = typeof rawDisplay === 'number'
            ? (Number.isFinite(rawDisplay) ? `${Math.trunc(rawDisplay)}` : undefined)
            : (rawDisplay !== undefined && rawDisplay.trim() !== '' ? rawDisplay.trim() : undefined);

        try {
            const startResult = (launchMode !== undefined || displayId !== undefined)
                ? await Tools.System.startApp(params.package_name, undefined, launchMode ?? 'resume', displayId)
                : await Tools.System.startApp(params.package_name);

            if (startResult && startResult.success) {
                return {
                    success: true,
                    message: launchMode === 'fresh' ? '应用已重新启动' : '应用已唤起（优先保留原页面）',
                    data: {
                        operation: startResult,
                    },
                };
            }

            const appList = await Tools.System.listApps(false);
            return {
                success: false,
                message: '未能启动应用，可能未安装或无法找到启动入口。已返回当前安装的应用列表。',
                data: {
                    operation: startResult,
                    installed_apps: appList,
                },
            };
        } catch (error: unknown) {
            const msg = extractErrorMessage(error);
            console.error(`app_launch 执行失败: ${msg}`);
            try {
                const appList = await Tools.System.listApps(false);
                return {
                    success: false,
                    message: `启动应用时发生错误: ${msg}。已返回当前安装的应用列表。`,
                    data: {
                        installed_apps: appList,
                    },
                };
            } catch (listError: unknown) {
                const listMsg = extractErrorMessage(listError);
                console.error(`获取应用列表失败: ${listMsg}`);
                return {
                    success: false,
                    message: `启动应用失败且无法获取应用列表: ${listMsg}`,
                };
            }
        }
    }

    async function wrapToolExecution<P>(func: (params: P) => Promise<ToolResponse>, params: P) {
        let result: ToolResponse;
        try {
            result = await func(params);
        } catch (error) {
            const errorName = error instanceof Error ? error.name : (error && typeof error === 'object' && 'name' in error && typeof (error as { name?: unknown }).name === 'string' ? (error as { name: string }).name : 'unknown error');
            const detailData = extractErrorData(error);
            console.error(`Tool ${func.name} failed (${errorName})`);
            result = {
                success: false,
                message: `工具执行时发生意外错误: ${extractErrorMessage(error)}`,
                ...(detailData !== undefined ? { data: detailData } : {}),
            };
        }
        // 回调失败不是设备动作失败；不能再次提交终态或重放操作。
        complete(result);
    }

    return {
        run_task: (params: {
            intent: string;
            target_app?: string;
            launch_mode?: string;
            virtual_screen?: boolean | string;
            max_steps?: number | string;
            agent_id?: string;
        }) => wrapToolExecution(run_task, params),
        list_recent_apps: (params: { limit?: number | string }) => wrapToolExecution(list_recent_apps, params ?? {}),
        get_page_info: (params: { format?: 'xml' | 'json', detail?: 'minimal' | 'summary' | 'full' }) => wrapToolExecution(get_page_info, params),
        app_launch: (params: { package_name: string; launch_mode?: string; display_id?: number | string }) => wrapToolExecution(app_launch, params),
        get_page_screenshot_image: () => wrapToolExecution(get_page_screenshot_image, {}),
        tap: (params: { x: number, y: number }) => wrapToolExecution(tap, params),
        double_tap: (params: { x: number, y: number }) => wrapToolExecution(double_tap, params),
        long_press: (params: { x: number, y: number }) => wrapToolExecution(long_press, params),
        click_element: (params: { text?: string, contentDesc?: string, resourceId?: string, className?: string, index?: number, partialMatch?: boolean, bounds?: string }) => wrapToolExecution(click_element, params),
        set_input_text: (params: { text: string }) => wrapToolExecution(set_input_text, params),
        press_key: (params: { key_code: string }) => wrapToolExecution(press_key, params),
        swipe: (params: { start_x: number, start_y: number, end_x: number, end_y: number, duration?: number }) => wrapToolExecution(swipe, params),
        wait: (params: { seconds?: number | string }) => wrapToolExecution(wait, params),
    };
})();

exports.run_task = UIAutomationTools.run_task;
exports.list_recent_apps = UIAutomationTools.list_recent_apps;
exports.get_page_info = UIAutomationTools.get_page_info;
exports.app_launch = UIAutomationTools.app_launch;
exports.get_page_screenshot_image = UIAutomationTools.get_page_screenshot_image;
exports.tap = UIAutomationTools.tap;
exports.double_tap = UIAutomationTools.double_tap;
exports.long_press = UIAutomationTools.long_press;
exports.click_element = UIAutomationTools.click_element;
exports.set_input_text = UIAutomationTools.set_input_text;
exports.press_key = UIAutomationTools.press_key;
exports.swipe = UIAutomationTools.swipe;
exports.wait = UIAutomationTools.wait;
