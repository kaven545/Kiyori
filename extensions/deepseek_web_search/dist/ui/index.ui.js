"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.default = Screen;
const shared_1 = require("../shared");
function queryCodePointLength(text) {
    return [...text].length;
}
/** 主动查询才联网；状态与请求都由宿主服务持有，本页面不创建第二份配置或搜索实现。 */
function Screen(ctx) {
    const U = ctx.UI;
    const en = (getLang() ?? "").toLowerCase().startsWith("en");
    const t = (zh, english) => en ? english : zh;
    const section = (title, content) => U.Card({
        fillMaxWidth: true,
        elevation: 0,
        shape: { cornerRadius: 12 },
        containerColor: "surfaceContainerLow",
        border: { width: 1, color: "outlineVariant" },
    }, [
        U.Column({ fillMaxWidth: true, padding: 12, spacing: 10 }, [
            U.Text({ text: title, style: "titleSmall" }),
            ...content,
        ]),
    ]);
    const [query, setQuery] = ctx.useState("dsQuery", "");
    const [countText, setCountText] = ctx.useState("dsCount", "");
    const [needContent, setNeedContent] = ctx.useState("dsNeedContent", false);
    const [advanced, setAdvanced] = ctx.useState("dsAdvanced", false);
    const [busy, setBusy] = ctx.useState("dsBusy", false);
    const [cancelling, setCancelling] = ctx.useState("dsCancelling", false);
    const [result, setResult] = ctx.useState("dsResult", null);
    const [error, setError] = ctx.useState("dsError", "");
    const [notice, setNotice] = ctx.useState("dsNotice", "");
    const [status, setStatus] = ctx.useState("dsStatus", null);
    const [statusError, setStatusError] = ctx.useState("dsStatusError", "");
    const [readingStatus, setReadingStatus] = ctx.useState("dsReadingStatus", false);
    const [opening, setOpening] = ctx.useState("dsOpening", false);
    const lock = ctx.useRef("dsSearchLock", false);
    const cancelLock = ctx.useRef("dsCancelLock", false);
    const current = ctx.useRef("dsPending", null);
    const statusLock = ctx.useRef("dsStatusLock", false);
    const loaded = ctx.useRef("dsStatusLoaded", false);
    async function refreshStatus(refresh = false) {
        if ((!refresh && loaded.current) || statusLock.current || lock.current)
            return;
        statusLock.current = true;
        setReadingStatus(true);
        try {
            const response = await ToolPkg.services.deepSeekWebSearch.getStatus();
            setStatus(response.status);
            setStatusError("");
            loaded.current = true;
        }
        catch (failure) {
            console.error("[deepseek_web_search] status load failed", failure instanceof Error ? failure.name : typeof failure);
            setStatusError((0, shared_1.errorMessage)(failure));
            loaded.current = false;
        }
        finally {
            statusLock.current = false;
            setReadingStatus(false);
        }
    }
    async function search() {
        if (lock.current || statusLock.current || opening || !query.trim())
            return;
        let request;
        try {
            const requested = query.trim();
            const length = queryCodePointLength(requested);
            if (length === 0) {
                throw new Error(t("请输入搜索问题。", "Enter a search query."));
            }
            if (length > 128) {
                throw new Error(t("问题最多 128 个字符，请缩短后重试。", "Queries may contain up to 128 characters."));
            }
            request = { query: requested, need_content: needContent };
            const rawCount = countText.trim();
            if (rawCount !== "") {
                if (!/^\d+$/.test(rawCount)) {
                    throw new Error(t("结果数量必须是 1 到 50 的整数。", "Result count must be an integer from 1 to 50."));
                }
                const count = Number(rawCount);
                if (!Number.isInteger(count) || count < 1 || count > 50) {
                    throw new Error(t("结果数量必须是 1 到 50 的整数。", "Result count must be an integer from 1 to 50."));
                }
                request.count = count;
            }
        }
        catch (failure) {
            setError((0, shared_1.errorMessage)(failure));
            return;
        }
        lock.current = true;
        setBusy(true);
        setError("");
        setNotice("");
        try {
            const pending = ToolPkg.services.deepSeekWebSearch.search(request);
            current.current = pending;
            const next = await pending;
            setResult(next);
        }
        catch (failure) {
            console.error("[deepseek_web_search] search failed", failure instanceof Error ? failure.name : typeof failure);
            setError((0, shared_1.errorMessage)(failure));
        }
        finally {
            current.current = null;
            lock.current = false;
            cancelLock.current = false;
            setBusy(false);
            setCancelling(false);
        }
    }
    async function cancel() {
        const pending = current.current;
        if (!pending || cancelLock.current)
            return;
        cancelLock.current = true;
        setCancelling(true);
        try {
            const response = await ToolPkg.services.deepSeekWebSearch.cancel(pending.requestId);
            if (current.current !== pending)
                return;
            setNotice(response.cancelled
                ? t("已请求取消，等待当前请求结束。", "Cancellation requested; waiting for completion.")
                : t("请求已结束或无法取消，等待真实结果。", "Request ended or cannot be cancelled; waiting for its result."));
        }
        catch (failure) {
            console.error("[deepseek_web_search] cancel failed", failure instanceof Error ? failure.name : typeof failure);
            if (current.current === pending) {
                setError((0, shared_1.errorMessage)(failure));
                cancelLock.current = false;
                setCancelling(false);
            }
        }
    }
    async function openConfiguration() {
        if (statusLock.current || lock.current || opening)
            return;
        setOpening(true);
        setError("");
        setNotice("");
        try {
            await ToolPkg.services.deepSeekWebSearch.openConfiguration();
            loaded.current = false;
            setNotice(t("已打开原生服务配置；保存并返回后请刷新状态。", "Native service settings opened; refresh status after saving and returning."));
        }
        catch (failure) {
            console.error("[deepseek_web_search] open configuration failed", failure instanceof Error ? failure.name : typeof failure);
            setError((0, shared_1.errorMessage)(failure));
        }
        finally {
            setOpening(false);
        }
    }
    async function openSource(url) {
        if (!/^https?:\/\/[^\s/?#]+(?:[/?#]|$)/i.test(url)) {
            setError(t("此来源没有可打开的网页。", "This source has no web page."));
            return;
        }
        try {
            await ctx.callTool("execute_intent", { action: "android.intent.action.VIEW", uri: url, type: "activity" });
        }
        catch (failure) {
            console.error("[deepseek_web_search] source open failed", failure instanceof Error ? failure.name : typeof failure);
            setError((0, shared_1.errorMessage)(failure));
        }
    }
    const queryText = query.trim();
    const queryLength = queryCodePointLength(queryText);
    const configBusy = readingStatus || opening;
    const allBusy = busy || configBusy;
    const statusLine = status
        ? `${status.local_valid ? t("配置有效", "Configuration valid") : t("配置未完成", "Configuration incomplete")} · ${t("返回条数", "Results")} ${status.default_count ?? "—"} · ${t("正文", "Content")} ${status.need_content === null ? "—" : status.need_content ? t("开", "on") : t("关", "off")} · ${t("超时", "Timeout")} ${status.timeout_seconds ?? "—"} s`
        : t("正在读取服务状态…", "Loading service status…");
    const children = [];
    children.push(section(t("DeepSeek 搜索", "DeepSeek Search"), [
        U.Text({
            text: t("通过 DeepSeek 官方 Search API 获取结构化网页搜索结果，再由主聊天模型据此回答；主动搜索可能产生 API 费用。", "Fetch structured web search results from the official DeepSeek Search API; the primary chat model answers from them. Explicit searches may incur API charges."),
            style: "bodySmall",
            color: "onSurfaceVariant",
        }),
        U.Text({ text: statusLine, style: "labelSmall", color: "onSurfaceVariant" }),
        U.Text({
            text: t("搜索问题（最多 128 个字符）", "Search query (up to 128 characters)"),
            style: "labelLarge",
        }),
        U.TextField({
            shape: { cornerRadius: 12 },
            key: "query",
            value: query,
            onValueChange: setQuery,
            label: t("想查什么？", "What would you like to search?"),
            minLines: 2,
            maxLines: 5,
            readOnly: allBusy,
            isError: queryLength > 128,
            supportingText: U.Text({ text: `${queryLength} / 128`, style: "labelSmall" }),
        }),
        U.TextButton({
            shape: { cornerRadius: 12 },
            enabled: !allBusy,
            onClick: () => {
                if (!lock.current && !statusLock.current && !opening)
                    setAdvanced(!advanced);
            },
        }, [U.Text({ text: advanced ? t("收起搜索参数", "Hide search options") : t("搜索参数", "Search options") })]),
        ...(advanced ? [
            U.Text({
                text: t("仅对本次查询生效；留空沿用服务配置默认值。", "Applies to this query; leave blank to use service defaults."),
                style: "bodySmall",
                color: "onSurfaceVariant",
            }),
            U.TextField({
                shape: { cornerRadius: 12 },
                key: "count",
                value: countText,
                onValueChange: setCountText,
                readOnly: allBusy,
                singleLine: true,
                label: t("返回结果数量（1–50，可选）", "Result count (1–50, optional)"),
                placeholder: status?.default_count !== null && status?.default_count !== undefined ? `${status.default_count}` : "10",
            }),
            U.Row({ fillMaxWidth: true, verticalAlignment: "center", spacing: 8 }, [
                U.Text({ text: t("本次返回网页正文（可能增大结果）", "Include full page content (may be large)"), style: "bodySmall", weight: 1 }),
                U.Switch({
                    checked: needContent,
                    enabled: !allBusy,
                    onCheckedChange: value => {
                        if (!lock.current && !statusLock.current && !opening)
                            setNeedContent(value);
                    },
                }),
            ]),
            U.TextButton({
                shape: { cornerRadius: 12 },
                enabled: !allBusy,
                onClick: () => {
                    if (!lock.current && !statusLock.current && !opening) {
                        setCountText("");
                        setNeedContent(false);
                    }
                },
            }, [U.Text({ text: t("恢复默认参数", "Reset search options") })]),
        ] : []),
        U.Button({
            shape: { cornerRadius: 12 },
            text: busy
                ? cancelling
                    ? t("正在取消…", "Cancelling…")
                    : t("取消搜索", "Cancel search")
                : t("搜索", "Search"),
            enabled: busy
                ? !cancelling
                : queryLength > 0 && queryLength <= 128 && !configBusy,
            onClick: busy ? cancel : search,
            fillMaxWidth: true,
        }),
        ...(allBusy ? [U.LinearProgressIndicator({ fillMaxWidth: true })] : []),
    ]));
    if (error || statusError || notice) {
        children.push(section(t("状态与反馈", "Status"), [
            ...(statusError ? [U.Text({ text: statusError, color: "error", style: "bodySmall" })] : []),
            ...(error ? [U.Text({ text: error, color: "error", style: "bodySmall" })] : []),
            ...(notice ? [U.Text({ text: notice, style: "bodySmall" })] : []),
            ...(result && error ? [U.Text({
                    text: t("下方保留上次成功结果，查询名称见结果标题。", "The previous successful result is retained below."),
                    style: "bodySmall",
                    color: "onSurfaceVariant",
                })] : []),
            ...(statusError ? [U.TextButton({
                    shape: { cornerRadius: 12 },
                    enabled: !allBusy,
                    onClick: () => refreshStatus(true),
                }, [U.Text({ text: t("重新读取服务状态", "Retry service status") })])] : []),
        ]));
    }
    children.push(section(t("服务配置", "Service settings"), [
        U.Text({
            text: t("搜索端点固定为 DeepSeek 官方 Search API；只需在原生配置中填写 API Key、默认条数、是否取正文与超时。", "The endpoint is fixed to the official DeepSeek Search API; configure only the API key, default result count, content option, and timeout in native settings."),
            style: "bodySmall",
            color: "onSurfaceVariant",
        }),
        ...(status ? [
            U.Text({
                text: `${t("API Key", "API key")}: ${status.api_key_configured ? t("已配置 · 仅宿主可读", "Configured · host only") : t("未配置", "Missing")}`,
                style: "bodySmall",
            }),
            U.Text({
                text: `${t("默认条数", "Default count")}: ${status.default_count ?? "—"} · ${t("默认取正文", "Default content")}: ${status.need_content === null ? "—" : status.need_content ? t("是", "yes") : t("否", "no")} · ${t("超时", "Timeout")}: ${status.timeout_seconds ?? "—"} s`,
                style: "labelSmall",
                color: "onSurfaceVariant",
            }),
        ] : []),
        U.Button({
            shape: { cornerRadius: 12 },
            text: opening ? t("正在打开…", "Opening…") : t("打开服务配置", "Open service settings"),
            enabled: !allBusy,
            fillMaxWidth: true,
            onClick: openConfiguration,
        }),
        U.TextButton({
            shape: { cornerRadius: 12 },
            enabled: !allBusy,
            onClick: () => refreshStatus(true),
        }, [U.Text({ text: t("刷新服务状态", "Refresh service status") })]),
    ]));
    if (result) {
        const diagnostics = result.execution_diagnostics;
        children.push(section(t("搜索结果", "Search results"), [
            U.Text({ text: result.query, style: "titleSmall" }),
            U.Text({
                text: `${result.result_count} ${t("条结果", "results")} · ${t("尝试", "attempts")} ${diagnostics.attempts} · ${diagnostics.retry_wait_ms > 0 ? `${t("重试等待", "Retry wait")} ${diagnostics.retry_wait_ms} ms · ` : ""}${(diagnostics.total_elapsed_ms / 1000).toFixed(1)} s`,
                style: "labelSmall",
                color: "onSurfaceVariant",
            }),
            ...result.warnings.map(warning => U.Text({ text: warning, style: "bodySmall", color: "error" })),
            ...(result.results.length === 0
                ? [U.Text({
                        text: t("没有找到匹配的网页结果。", "No matching web results were returned."),
                        style: "bodySmall",
                        color: "onSurfaceVariant",
                    })]
                : []),
        ]));
        for (const item of result.results) {
            const meta = [item.site_name, item.date].filter((value) => typeof value === "string" && value.trim() !== "").join(" · ");
            children.push(section(`[${item.rank}] ${item.title}`, [
                U.Text({ text: meta || item.url, style: "labelSmall", color: "onSurfaceVariant" }),
                U.Text({ text: item.url, style: "bodySmall", color: "onSurfaceVariant" }),
                ...(item.snippet ? [U.SelectionContainer({}, [U.Text({ text: item.snippet, style: "bodySmall" })])] : []),
                ...(item.summary && item.summary !== item.snippet
                    ? [U.SelectionContainer({}, [U.Text({ text: item.summary, style: "bodyMedium" })])]
                    : []),
                ...(item.content
                    ? [U.SelectionContainer({}, [U.Text({
                                text: item.content.length > 600 ? `${item.content.slice(0, 600)}…` : item.content,
                                style: "bodySmall",
                                color: "onSurfaceVariant",
                            })])]
                    : []),
                U.TextButton({ shape: { cornerRadius: 12 }, onClick: () => openSource(item.url) }, [
                    U.Text({ text: t("查看来源", "Open source") }),
                ]),
            ]));
        }
    }
    else if (!busy) {
        children.push(section(t("开始一次搜索", "Start a search"), [
            U.Text({
                text: t("输入问题并点击“搜索”，结果列表将显示在这里。", "Enter a query and choose Search; results will appear here."),
                style: "bodySmall",
                color: "onSurfaceVariant",
            }),
        ]));
    }
    return U.LazyColumn({
        fillMaxSize: true,
        padding: 12,
        spacing: 12,
        onLoad: () => refreshStatus(),
    }, children);
}
