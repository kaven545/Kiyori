"use strict";
var __createBinding = (this && this.__createBinding) || (Object.create ? (function(o, m, k, k2) {
    if (k2 === undefined) k2 = k;
    var desc = Object.getOwnPropertyDescriptor(m, k);
    if (!desc || ("get" in desc ? !m.__esModule : desc.writable || desc.configurable)) {
      desc = { enumerable: true, get: function() { return m[k]; } };
    }
    Object.defineProperty(o, k2, desc);
}) : (function(o, m, k, k2) {
    if (k2 === undefined) k2 = k;
    o[k2] = m[k];
}));
var __setModuleDefault = (this && this.__setModuleDefault) || (Object.create ? (function(o, v) {
    Object.defineProperty(o, "default", { enumerable: true, value: v });
}) : function(o, v) {
    o["default"] = v;
});
var __importStar = (this && this.__importStar) || (function () {
    var ownKeys = function(o) {
        ownKeys = Object.getOwnPropertyNames || function (o) {
            var ar = [];
            for (var k in o) if (Object.prototype.hasOwnProperty.call(o, k)) ar[ar.length] = k;
            return ar;
        };
        return ownKeys(o);
    };
    return function (mod) {
        if (mod && mod.__esModule) return mod;
        var result = {};
        if (mod != null) for (var k = ownKeys(mod), i = 0; i < k.length; i++) if (k[i] !== "default") __createBinding(result, mod, k[i]);
        __setModuleDefault(result, mod);
        return result;
    };
})();
Object.defineProperty(exports, "__esModule", { value: true });
exports.searchTextChunks = searchTextChunks;
exports.searchDomains = searchDomains;
exports.sourceMatches = sourceMatches;
exports.default = Screen;
const configuration_ui_1 = __importStar(require("./configuration.ui"));
const shared_1 = require("../shared");
function searchTextChunks(text) {
    const chunks = [];
    for (let from = 0; from < text.length;) {
        let end = Math.min(from + 1600, text.length);
        const last = text.charCodeAt(end - 1);
        if (end < text.length && (last >= 0xd800 && last <= 0xdbff || last === 13 && text.charCodeAt(end) === 10))
            end--;
        chunks.push(text.slice(from, end));
        from = end;
    }
    return chunks;
}
/** 与宿主上限一致；不把 URL、端口或路径偷偷改成域名，避免改变筛选意图。 */
function searchDomains(text) {
    const values = [...new Set(text.split(/[,，;；\s]+/).filter(Boolean).map(value => value.toLowerCase()))];
    if (values.length > 100 || values.some(value => value.length > 253 ||
        !/^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$/.test(value))) {
        throw new Error("使用 example.com 形式的域名，以逗号或空格分隔，最多 100 个。 / Use up to 100 domain names without URL schemes or paths.");
    }
    return values;
}
function sourceMatches(source, filter) {
    return filter.trim().split(/\s+/).every(word => `${source.source_id} ${source.title} ${source.url ?? ""} ${source.type}`.toLowerCase().includes(word.toLowerCase()));
}
/** 主动查询才联网；参数和结果只是宿主 owner 的投影，不创建第二个搜索服务。 */
function Screen(ctx) {
    const U = ctx.UI;
    const en = (getLang() ?? "").toLowerCase().startsWith("en");
    const t = (zh, english) => en ? english : zh;
    const section = (title, content) => U.Card({ fillMaxWidth: true, elevation: 0,
        shape: { cornerRadius: 12 }, containerColor: "surfaceContainerLow", border: { width: 1, color: "outlineVariant" } }, [U.Column({ fillMaxWidth: true, padding: 12, spacing: 10 }, [U.Text({ text: title, style: "titleSmall" }), ...content])]);
    const [tab, setTab] = ctx.useState("workbenchTab", 0);
    const [query, setQuery] = ctx.useState("searchQuery", "");
    const [domains, setDomains] = ctx.useState("searchDomains", "");
    const [blockedDomains, setBlockedDomains] = ctx.useState("blockedSearchDomains", "");
    const [context, setContext] = ctx.useState("searchContext", "default");
    const [location, setLocation] = ctx.useState("searchUseLocation", false);
    const [advanced, setAdvanced] = ctx.useState("advancedSearch", false);
    const [busy, setBusy] = ctx.useState("searchBusy", false);
    const [cancelling, setCancelling] = ctx.useState("searchCancelling", false);
    const [result, setResult] = ctx.useState("searchResult", null);
    const [error, setError] = ctx.useState("searchError", "");
    const [notice, setNotice] = ctx.useState("searchNotice", "");
    const [history, setHistory] = ctx.useState("searchHistory", []);
    const [historyRequests, setHistoryRequests] = ctx.useState("searchHistoryRequests", []);
    const [resultTab, setResultTab] = ctx.useState("searchResultTab", 0);
    const [sourceFilter, setSourceFilter] = ctx.useState("searchSourceFilter", "");
    const [citedOnly, setCitedOnly] = ctx.useState("searchCitedOnly", false);
    const [diagnostics, setDiagnostics] = ctx.useState("searchDiagnostics", false);
    const lock = ctx.useRef("searchLock", false);
    const cancelLock = ctx.useRef("cancelLock", false);
    const current = ctx.useRef("searchPending", null);
    const [status] = ctx.useState("status", null);
    const [statusError] = ctx.useState("error", "");
    const configurationLock = ctx.useRef("configurationOperationLock", false);
    const [validating] = ctx.useState("loading", false);
    const [readingStatus] = ctx.useState("statusLoading", false);
    const [probing] = ctx.useState("probing", false);
    const [opening] = ctx.useState("openingConfiguration", false);
    const configBusy = readingStatus || validating || probing || opening;
    const available = () => !lock.current && !configurationLock.current;
    async function search() {
        if (!available() || !query.trim())
            return;
        let request;
        try {
            const requested = query.trim();
            if (requested.length > 8000)
                throw new Error(t("问题最多 8000 字符，请缩短后重试。", "Queries may contain up to 8000 characters."));
            const allowed = searchDomains(domains), blocked = searchDomains(blockedDomains);
            if (allowed.some(domain => blocked.some(excluded => domain === excluded || domain.endsWith(`.${excluded}`))))
                throw new Error(t("允许和屏蔽的域名存在冲突，请检查参数。", "Allowed and blocked domains conflict. Review the filters."));
            request = { query: requested, ...(allowed.length ? { allowed_domains: allowed } : {}),
                ...(blocked.length ? { blocked_domains: blocked } : {}), ...(context === "default" ? {} : { context_size: context }),
                ...(location ? { use_configured_location: true } : {}) };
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
            const pending = ToolPkg.services.openAIWebSearch.search(request);
            current.current = pending;
            const next = await pending;
            setResult(next);
            setResultTab(0);
            setSourceFilter("");
            setCitedOnly(false);
            setHistory([request.query, ...history.filter(value => value !== request.query)].slice(0, 8));
            setHistoryRequests([request, ...historyRequests.filter(value => value.query !== request.query)].slice(0, 8));
        }
        catch (failure) {
            console.error("[search_workbench] Search failed", failure instanceof Error ? failure.name : typeof failure);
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
            const response = await ToolPkg.services.openAIWebSearch.cancel(pending.requestId);
            if (current.current !== pending)
                return;
            setNotice(response.cancelled ? t("已请求取消，等待当前请求结束。", "Cancellation requested; waiting for completion.") : t("请求已结束或无法取消，等待真实结果。", "Request ended or cannot be cancelled; waiting for its result."));
        }
        catch (failure) {
            console.error("[search_workbench] Cancel failed", failure instanceof Error ? failure.name : typeof failure);
            if (current.current === pending) {
                setError((0, shared_1.errorMessage)(failure));
                cancelLock.current = false;
                setCancelling(false);
            }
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
            console.error("[search_workbench] Source open failed", failure instanceof Error ? failure.name : typeof failure);
            setError((0, shared_1.errorMessage)(failure));
        }
    }
    const chip = (label, selected, onClick) => U.FilterChip({ shape: { cornerRadius: 12 }, selected,
        enabled: !busy && !configBusy, onClick: () => { if (available())
            onClick(); }, label: U.Text({ text: label }) });
    const tabs = U.Row({ fillMaxWidth: true, spacing: 8 }, [0, 1].map(index => U.FilterChip({ shape: { cornerRadius: 12 }, selected: tab === index, enabled: !busy && !configBusy,
        onClick: async () => { if (!available())
            return; setTab(index); if (index === 1)
            await (0, configuration_ui_1.initializeConfiguration)(ctx); },
        label: U.Text({ text: index === 0 ? t("OpenAI 搜索", "OpenAI Search") : t("服务配置", "Service settings") }) })));
    if (tab === 1)
        return U.Column({ fillMaxSize: true, onLoad: () => (0, configuration_ui_1.initializeConfiguration)(ctx) }, [U.Box({ padding: 12, fillMaxWidth: true }, [tabs]), U.Box({ weight: 1, fillMaxWidth: true }, [(0, configuration_ui_1.default)(ctx)])]);
    const children = [tabs, section(t("搜索网页与来源", "Search the web"), [
            U.Text({ text: t("输入问题获取回答与引用。主动搜索使用已配置的服务，可能产生 API 费用。", "Ask a question to get answers and citations. Explicit searches may incur API charges."), style: "bodySmall", color: "onSurfaceVariant" }),
            U.Text({ text: status?.model ? `${status.model} · ${status.endpoint_host ?? ""} · ${status.mode === "indexed" ? t("索引搜索", "Indexed") : t("实时搜索", "Live")}` : t("在服务配置中设置地址、模型与密钥。", "Configure an endpoint, model and key in service settings."), style: "labelSmall", color: "onSurfaceVariant" }),
            U.TextField({ shape: { cornerRadius: 12 }, key: "query", value: query, onValueChange: setQuery, label: t("想查什么？", "What would you like to search?"), minLines: 2, maxLines: 5, readOnly: busy,
                isError: query.trim().length > 8000, supportingText: U.Text({ text: `${query.trim().length} / 8000`, style: "labelSmall" }) }),
            U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy && !configBusy, onClick: () => { if (available())
                    setAdvanced(!advanced); } }, [U.Text({ text: advanced ? t("收起搜索参数", "Hide search options") : t("搜索参数", "Search options") })]),
            ...(advanced ? [
                U.Text({ text: t("仅对本次请求生效；默认沿用服务配置，域名只会进一步收窄。", "Applies to this request. Defaults follow service settings; domain filters only narrow access."), style: "bodySmall", color: "onSurfaceVariant" }),
                U.Text({ text: t("搜索上下文", "Search context"), style: "labelLarge" }),
                // 两行双列，避免四个选项在小屏挤出视口。
                U.Row({ spacing: 8 }, [chip(t("默认", "Default"), context === "default", () => setContext("default")), chip(t("精简", "Low"), context === "low", () => setContext("low"))]),
                U.Row({ spacing: 8 }, [chip(t("标准", "Medium"), context === "medium", () => setContext("medium")), chip(t("深入", "High"), context === "high", () => setContext("high"))]),
                U.TextField({ shape: { cornerRadius: 12 }, key: "domains", value: domains, onValueChange: setDomains, readOnly: busy, singleLine: true, label: t("限定域名（可选）", "Allowed domains (optional)"), placeholder: "example.com, example.org" }),
                U.TextField({ shape: { cornerRadius: 12 }, key: "blockedDomains", value: blockedDomains, onValueChange: setBlockedDomains, readOnly: busy, singleLine: true, label: t("屏蔽域名（可选）", "Blocked domains (optional)"), placeholder: "example.net" }),
                U.Row({ fillMaxWidth: true, verticalAlignment: "center", spacing: 8 }, [U.Text({ text: t("本次使用已配置的大致位置", "Use configured approximate location"), style: "bodySmall", weight: 1 }),
                    U.Switch({ checked: location, enabled: !busy && !configBusy, onCheckedChange: value => { if (available())
                            setLocation(value); } })]),
                U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy && !configBusy, onClick: () => { if (available()) {
                        setDomains("");
                        setBlockedDomains("");
                        setContext("default");
                        setLocation(false);
                    } } }, [U.Text({ text: t("恢复默认参数", "Reset search options") })]),
            ] : []),
            U.Button({ shape: { cornerRadius: 12 }, text: busy ? (cancelling ? t("正在取消…", "Cancelling…") : t("取消搜索", "Cancel search")) : t("搜索", "Search"), enabled: busy ? !cancelling : !!query.trim() && query.trim().length <= 8000 && !configBusy, onClick: busy ? cancel : search, fillMaxWidth: true }),
            ...(busy || readingStatus ? [U.LinearProgressIndicator({ fillMaxWidth: true })] : []),
        ])];
    if (error || statusError || notice)
        children.push(section(t("状态与反馈", "Status"), [
            ...(error ? [U.Text({ text: error, color: "error", style: "bodySmall" })] : []),
            ...(statusError ? [U.Text({ text: statusError, color: "error", style: "bodySmall" }), U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy && !configBusy, onClick: () => (0, configuration_ui_1.initializeConfiguration)(ctx) }, [U.Text({ text: t("重新读取服务状态", "Retry service status") })])] : []),
            ...(notice ? [U.Text({ text: notice, style: "bodySmall" })] : []),
            ...(result && error ? [U.Text({ text: t("下方保留上次成功结果，查询名称见结果标题。", "The previous successful result is retained below."), style: "bodySmall", color: "onSurfaceVariant" })] : []),
        ]));
    if (result) {
        const cited = new Set(result.cited_sources?.map(source => source.source_id) ?? []);
        const sources = result.all_sources.filter(source => (!citedOnly || cited.has(source.source_id)) && sourceMatches(source, sourceFilter));
        children.push(section(t("搜索结果", "Search result"), [
            U.Text({ text: result.query, style: "titleSmall" }),
            U.Text({ text: `${result.all_sources.length} ${t("个来源", "sources")} · ${result.mode === "live" ? t("实时", "Live") : t("索引", "Indexed")} · ${(result.execution_diagnostics.total_elapsed_ms / 1000).toFixed(1)} s`, style: "labelSmall", color: "onSurfaceVariant" }),
            U.Row({ spacing: 8 }, [chip(t("回答", "Answer"), resultTab === 0, () => setResultTab(0)), chip(t("来源", "Sources"), resultTab === 1, () => setResultTab(1))]),
            ...result.warnings.map(warning => U.Text({ text: warning, style: "bodySmall", color: "error" })),
        ]));
        if (resultTab === 0) {
            children.push(...searchTextChunks(result.answer_with_source_markers || result.answer).map(chunk => U.SelectionContainer({}, [U.Text({ text: chunk, style: "bodyMedium" })])));
            children.push(U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy, onClick: () => { if (available())
                    setResultTab(1); } }, [U.Text({ text: t("浏览全部来源", "Browse all sources") })]));
        }
        else
            children.push(section(t("筛选来源", "Filter sources"), [
                U.TextField({ shape: { cornerRadius: 12 }, value: sourceFilter, onValueChange: setSourceFilter, singleLine: true, label: t("标题、网址或来源编号", "Title, URL or source number") }),
                U.FilterChip({ shape: { cornerRadius: 12 }, selected: citedOnly, onClick: () => setCitedOnly(!citedOnly), label: U.Text({ text: t("仅显示正文引用", "Cited in answer only") }) }),
                U.Text({ text: `${sources.length} / ${result.all_sources.length}`, style: "labelSmall" }),
            ]));
        for (const source of (resultTab === 1 ? sources : result.all_sources.slice(0, 3)))
            children.push(section(`[${source.source_id}] ${source.title}`, [
                U.Text({ text: source.url ?? source.type, style: "bodySmall", color: "onSurfaceVariant" }),
                ...(source.url ? [U.TextButton({ shape: { cornerRadius: 12 }, onClick: () => openSource(source.url ?? "") }, [U.Text({ text: t("查看来源", "Open source") })])] : []),
            ]));
        if (resultTab === 1 && !sources.length)
            children.push(U.Text({ text: t("没有符合筛选条件的来源。", "No sources match these filters."), style: "bodySmall" }));
        children.push(U.TextButton({ shape: { cornerRadius: 12 }, onClick: () => setDiagnostics(!diagnostics) }, [U.Text({ text: diagnostics ? t("收起请求详情", "Hide request details") : t("请求详情", "Request details") })]));
        if (diagnostics)
            children.push(section(t("请求详情", "Request details"), [U.SelectionContainer({}, [U.Text({ text: `${t("模型", "Model")}: ${result.model ?? "—"}\n${t("输入 / 输出 token", "Input / output tokens")}: ${result.usage?.input_tokens ?? "—"} / ${result.usage?.output_tokens ?? "—"}\n${t("搜索调用", "Search calls")}: ${result.usage?.web_search_calls ?? "—"}\n${t("请求 ID", "Request ID")}: ${result.request_id ?? "—"}`,
                        style: "bodySmall" })]),
                U.Text({ text: `${t("排队 / 网络耗时（毫秒）", "Queue / HTTP time (ms)")}: ${result.execution_diagnostics.queue_wait_ms ?? "—"} / ${result.execution_diagnostics.http_elapsed_ms ?? "—"}`,
                    style: "bodySmall", color: "onSurfaceVariant" }),
                U.Text({ text: result.execution_diagnostics.location?.location_applied ? t("已使用配置的大致位置", "Configured approximate location applied") : t("本次未应用位置", "No location applied to this query"), style: "bodySmall", color: "onSurfaceVariant" }),
                ...(result.search_actions ?? []).map(action => U.SelectionContainer({}, [U.Text({ text: `${action.type} · ${action.query ?? action.url ?? action.pattern ?? ""}`, style: "bodySmall" })])),
            ]));
    }
    else if (!busy)
        children.push(section(t("开始一次搜索", "Start a search"), [U.Text({ text: t("结果与可核对的来源将在这里显示。", "Answers and verifiable sources appear here."), style: "bodySmall", color: "onSurfaceVariant" })]));
    if (history.length)
        children.push(section(t("本次会话搜索记录", "Session history"), [
            ...history.map(item => U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy && !configBusy, onClick: () => {
                    if (!available())
                        return;
                    const previous = historyRequests.find(request => request.query === item);
                    setQuery(item);
                    setDomains(previous?.allowed_domains?.join(", ") ?? "");
                    setBlockedDomains(previous?.blocked_domains?.join(", ") ?? "");
                    setContext(previous?.context_size ?? "default");
                    setLocation(previous?.use_configured_location ?? false);
                    setError("");
                } }, [U.Text({ text: item, maxLines: 2, overflow: "ellipsis" })])),
            U.TextButton({ shape: { cornerRadius: 12 }, enabled: !busy && !configBusy, onClick: () => { if (available()) {
                    setHistory([]);
                    setHistoryRequests([]);
                } } }, [U.Text({ text: t("清空会话记录", "Clear session history") })]),
        ]));
    return U.LazyColumn({ fillMaxSize: true, padding: 12, spacing: 12, onLoad: () => (0, configuration_ui_1.initializeConfiguration)(ctx) }, children);
}
