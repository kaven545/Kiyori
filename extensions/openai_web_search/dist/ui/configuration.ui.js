"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.initializeConfiguration = initializeConfiguration;
exports.default = Screen;
const shared_1 = require("../shared");
/** 根节点生命周期共用初始化：成功幂等，手动刷新绕过缓存，但仍受同一操作锁保护。 */
async function initializeConfiguration(ctx, refresh = false) {
    const loaded = ctx.useRef("configurationStatusLoaded", false);
    const lock = ctx.useRef("configurationOperationLock", false);
    const searchLock = ctx.useRef("searchLock", false);
    if ((!refresh && loaded.current) || lock.current || searchLock.current)
        return;
    const [, setStatus] = ctx.useState("status", null);
    const [, setError] = ctx.useState("error", "");
    const [, setLoading] = ctx.useState("statusLoading", false);
    lock.current = true;
    setLoading(true);
    try {
        setStatus((await ToolPkg.services.openAIWebSearch.getStatus()).status);
        setError("");
        loaded.current = true;
    }
    catch (error) {
        console.error("[openai_web_search] status load failed", error instanceof Error ? error.name : typeof error);
        setError((0, shared_1.errorMessage)(error));
        loaded.current = false;
    }
    finally {
        lock.current = false;
        setLoading(false);
    }
}
function Screen(ctx) {
    const U = ctx.UI, text = (0, shared_1.strings)();
    const en = (getLang() ?? "").toLowerCase().startsWith("en");
    const t = (zh, english) => en ? english : zh;
    const [status, setStatus] = ctx.useState("status", null);
    const [message, setMessage] = ctx.useState("message", "");
    const [error, setError] = ctx.useState("error", "");
    const [loading, setLoading] = ctx.useState("loading", false);
    const [reading] = ctx.useState("statusLoading", false);
    const [probing, setProbing] = ctx.useState("probing", false);
    const [opening, setOpening] = ctx.useState("openingConfiguration", false);
    const [details, setDetails] = ctx.useState("configurationDetails", false);
    const [probeExpanded, setProbeExpanded] = ctx.useState("configurationProbeExpanded", false);
    const operation = ctx.useRef("configurationOperationLock", false);
    const search = ctx.useRef("searchLock", false);
    const loaded = ctx.useRef("configurationStatusLoaded", false);
    const busy = reading || loading || probing || opening;
    const section = (title, content, tone = "surfaceContainerLow") => U.Card({ fillMaxWidth: true, elevation: 0, containerColor: tone, shape: { cornerRadius: 12 }, border: { width: 1, color: "outlineVariant" } }, [U.Column({ fillMaxWidth: true, padding: 12, spacing: 10 }, [U.Text({ text: title, style: "titleSmall" }), ...content])]);
    const line = (label, value) => U.Column({ fillMaxWidth: true, spacing: 3 }, [
        U.Text({ text: label, style: "labelSmall", color: "onSurfaceVariant" }),
        U.SelectionContainer({}, [U.Text({ text: value === null || value === undefined || value === "" ? "—" : `${value}`, style: "bodySmall" })]),
    ]);
    const stateLabel = (state) => {
        const labels = { ready: "已就绪", missing: "未配置", invalid: "无效", configured: "已配置",
            valid: "有效", not_required: "无需探测", stale: "已变更", failed: "失败", not_configured: "未配置", optional: "可选" };
        return en ? state.replace(/_/g, " ") : labels[state] ?? state;
    };
    async function run(kind) {
        if (operation.current || search.current)
            return;
        operation.current = true;
        setMessage("");
        setError("");
        const setBusy = kind === "probe" ? setProbing : kind === "open" ? setOpening : setLoading;
        setBusy(true);
        try {
            if (kind === "validate") {
                const result = await ToolPkg.services.openAIWebSearch.validateLocalConfiguration();
                setStatus(result.status);
                loaded.current = true;
                setMessage(result.valid ? text.validationPassed : text.configurationIncomplete);
            }
            else if (kind === "open") {
                await ToolPkg.services.openAIWebSearch.openConfiguration();
                // 原生配置是另一个页面，返回后应重新读取，不能把导航受理当作保存成功。
                loaded.current = false;
            }
            else {
                await ToolPkg.services.openAIWebSearch.runCompatibilityProbe();
                setStatus((await ToolPkg.services.openAIWebSearch.getStatus()).status);
                loaded.current = true;
                setMessage(text.probePassed);
            }
        }
        catch (failure) {
            console.error(`[openai_web_search] ${kind} failed`, failure instanceof Error ? failure.name : typeof failure);
            // 探测失败后刷新指纹/诊断；刷新失败不能把探测或旧绑定伪装为有效。
            if (kind === "probe") {
                try {
                    setStatus((await ToolPkg.services.openAIWebSearch.getStatus()).status);
                }
                catch (refreshFailure) {
                    console.error("[openai_web_search] probe status refresh failed", refreshFailure instanceof Error ? refreshFailure.name : typeof refreshFailure);
                    loaded.current = false;
                }
            }
            setError((0, shared_1.errorMessage)(failure));
        }
        finally {
            operation.current = false;
            setBusy(false);
        }
    }
    const children = [section(t("服务连接", "Search service"), [
            U.Text({ text: t("设置搜索专用的地址、模型和密钥。使用 Responses API 与 web_search，配置由安全宿主持有。", "Configure a dedicated endpoint, model and key for Responses web_search. Settings remain with the secure host."), style: "bodySmall", color: "onSurfaceVariant" }),
            U.Button({ shape: { cornerRadius: 12 }, text: opening ? text.openingConfiguration : text.openConfiguration, enabled: !busy, fillMaxWidth: true, onClick: () => run("open") }),
            U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy, onClick: () => initializeConfiguration(ctx, true) }, [U.Text({ text: t("刷新服务状态", "Refresh service status") })]),
            U.Text({ text: t("修改并保存后点击刷新；主聊天模型的设置不会覆盖这里的连接。", "Refresh after saving. Main chat settings do not overwrite this connection."), style: "bodySmall", color: "onSurfaceVariant" }),
        ])];
    if (busy)
        children.push(U.LinearProgressIndicator({ fillMaxWidth: true }));
    if (status) {
        children.push(section(t("当前连接", "Current connection"), [
            line(t("服务地址", "Endpoint"), status.endpoint_host), line(t("模型", "Model"), status.model),
            line(t("密钥", "API key"), status.api_key_configured ? t("已配置 · 仅宿主可读", "Configured · host only") : t("未配置", "Missing")),
            line(t("配置检查", "Local readiness"), status.local_valid ? t("有效", "Valid") : t("需要完善配置", "Needs configuration")),
        ]));
        const labels = { provider_contract: t("服务接口", "Provider contract"), endpoint: t("地址", "Endpoint"), model: t("模型", "Model"),
            credential: t("密钥", "Credential"), auth: t("认证", "Authentication"), extra_headers: t("附加请求头", "Additional headers"),
            search_options: t("搜索参数", "Search options"), admission: t("请求限流", "Admission"), compatibility: t("兼容状态", "Compatibility") };
        const issues = Object.entries(status.readiness).filter(([key, value]) => key !== "compatibility" && value.state !== "ready");
        if (issues.length)
            children.push(section(t("需要检查", "Review these settings"), issues.map(([key, value]) => line(labels[key] ?? key, `${stateLabel(value.state)}${value.message ? ` · ${value.message}` : ""}`))));
        children.push(section(t("默认搜索参数", "Default search options"), [
            line(t("联网模式", "Web access"), status.mode === "live" ? t("实时网页", "Live web") : status.mode === "indexed" ? t("索引 / 缓存", "Indexed / cached") : null),
            line(t("搜索上下文", "Search context"), status.context_size), line(t("推理强度", "Reasoning effort"), status.reasoning_effort),
            line(t("最大输出 token", "Maximum output tokens"), status.max_output_tokens ?? t("由服务决定", "Service default")),
            U.Text({ text: t("限定/屏蔽域名、上下文和位置可在查询页按次调整。密钥、模型、超时与默认策略在原生配置内保存。", "Adjust domain filters, context and location per query. Save keys, models, timeouts and defaults in native settings."), style: "bodySmall", color: "onSurfaceVariant" }),
        ]));
        children.push(U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy, onClick: () => setDetails(!details) }, [U.Text({ text: details ? t("收起连接详情", "Hide connection details") : t("连接与限流详情", "Connection and limits") })]));
        if (details)
            children.push(section(t("连接与限流详情", "Connection and limits"), [
                line(t("服务接口", "Provider contract"), status.provider_contract), line(t("搜索返回预算", "Search return budget"), status.return_token_budget),
                line(t("排队 / 请求超时（秒）", "Queue / HTTP timeout (seconds)"), `${status.queue_timeout_seconds ?? "—"} / ${status.timeout_seconds ?? "—"}`),
                line(t("最大并发", "Maximum concurrent requests"), status.max_concurrent_requests),
                line(t("每分钟请求上限", "Requests per minute"), status.requests_per_minute === 0 ? t("未设置插件级限制", "No plugin limit") : status.requests_per_minute),
                line(t("附加请求头名称", "Additional header names"), status.header_names.join(", ")), line(t("认证方式", "Authentication"), status.auth_scheme_kind),
                line(t("密钥配置版本", "Credential revision"), status.api_key_revision),
                line(t("认证方案已配置", "Authentication scheme configured"), status.auth_scheme_present === null ? t("未报告", "Not reported") : status.auth_scheme_present ? t("是", "Yes") : t("否", "No")),
            ]));
    }
    else
        children.push(section(t("连接状态", "Connection status"), [U.Text({ text: text.noStatus, style: "bodySmall" })]));
    children.push(section(text.localValidation, [
        U.Text({ text: t("检查地址、认证、参数格式与限流，不发出搜索请求。", "Check endpoint, authentication, parameters and limits without a search request."), style: "bodySmall", color: "onSurfaceVariant" }),
        U.Button({ shape: { cornerRadius: 12 }, text: loading ? text.validating : text.validateButton, enabled: !busy, fillMaxWidth: true, onClick: () => run("validate") }),
    ]));
    children.push(U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy, onClick: () => setProbeExpanded(!probeExpanded) }, [U.Text({ text: t("兼容性诊断（可选）", "Compatibility diagnostics (optional)") })]));
    // 保留明确计费说明和原探测动作；折叠诊断只减少首屏负担，不替代显式操作。
    if (probeExpanded)
        children.push(section(text.probeTitle, [
            U.Text({ text: text.probeWarning, style: "bodySmall", color: "onSurfaceVariant" }),
            ...(status ? [line(t("上次探测", "Last probe"), stateLabel(status.compatibility.state)),
                line(t("探测时间", "Probe time"), status.compatibility.tested_at_epoch_millis === null ? null : new Date(status.compatibility.tested_at_epoch_millis).toISOString()),
                line(t("来源证据类型", "Evidence mode"), status.compatibility.evidence_mode),
                ...(status.compatibility.error_code ? [line(t("错误码", "Error code"), status.compatibility.error_code)] : []),
                ...(status.compatibility.http_status ? [line(t("HTTP 状态", "HTTP status"), status.compatibility.http_status)] : []),
                ...(status.compatibility.provider_error_type ? [line(t("上游错误类型", "Provider error type"), status.compatibility.provider_error_type)] : []),
                ...(status.compatibility.provider_error_code ? [line(t("上游错误码", "Provider error code"), status.compatibility.provider_error_code)] : []),
                ...(status.compatibility.provider_request_id ? [line(t("上游请求 ID", "Provider request ID"), status.compatibility.provider_request_id)] : []),
                ...(status.compatibility.message ? [line(t("诊断说明", "Diagnostic message"), status.compatibility.message)] : [])] : []),
            U.Button({ shape: { cornerRadius: 12 }, text: probing ? text.probing : text.probeButton, enabled: !busy, fillMaxWidth: true, onClick: () => run("probe") }),
        ]));
    if (message)
        children.push(section(t("操作结果", "Result"), [U.Text({ text: message, style: "bodySmall" })]));
    if (error)
        children.push(section(t("操作失败", "Operation failed"), [U.Text({ text: error, style: "bodySmall", color: "onErrorContainer" })], "errorContainer"));
    return U.LazyColumn({ fillMaxSize: true, padding: 12, spacing: 12, onLoad: () => initializeConfiguration(ctx) }, children);
}
