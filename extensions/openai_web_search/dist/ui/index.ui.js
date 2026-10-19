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
exports.default = Screen;
const configuration_ui_1 = __importStar(require("./configuration.ui"));
const shared_1 = require("../shared");
function searchTextChunks(text) {
    const chunks = [];
    let from = 0;
    while (from < text.length) {
        let end = Math.min(from + 1600, text.length);
        const last = text.charCodeAt(end - 1);
        if (end < text.length && (last >= 0xd800 && last <= 0xdbff || last === 13 && text.charCodeAt(end) === 10))
            end--;
        chunks.push(text.slice(from, end));
        from = end;
    }
    return chunks;
}
/** 只在用户主动搜索时请求网络；配置、请求身份、取消和引用仍归宿主搜索服务。 */
function Screen(ctx) {
    const U = ctx.UI;
    const en = (getLang() ?? "").toLowerCase().startsWith("en");
    const t = (zh, english) => en ? english : zh;
    const [tab, setTab] = ctx.useState("workbenchTab", 0);
    const [query, setQuery] = ctx.useState("searchQuery", "");
    const [domains, setDomains] = ctx.useState("searchDomains", "");
    const [advanced, setAdvanced] = ctx.useState("advancedSearch", false);
    const [busy, setBusy] = ctx.useState("searchBusy", false);
    const [cancelling, setCancelling] = ctx.useState("searchCancelling", false);
    const [result, setResult] = ctx.useState("searchResult", null);
    const [error, setError] = ctx.useState("searchError", "");
    const [notice, setNotice] = ctx.useState("searchNotice", "");
    const [history, setHistory] = ctx.useState("searchHistory", []);
    const lock = ctx.useRef("searchLock", false);
    const cancelLock = ctx.useRef("cancelLock", false);
    const current = ctx.useRef("searchPending", null);
    const [statusError] = ctx.useState("error", "");
    const configurationLock = ctx.useRef("configurationOperationLock", false);
    const [validating] = ctx.useState("loading", false);
    const [readingStatus] = ctx.useState("statusLoading", false);
    const [probing] = ctx.useState("probing", false);
    const [opening] = ctx.useState("openingConfiguration", false);
    const configBusy = readingStatus || validating || probing || opening;
    async function search() {
        if (lock.current || configurationLock.current || !query.trim())
            return;
        const requested = query.trim();
        const allowed = domains.split(/[,，\s]+/).map(value => value.trim()).filter(Boolean);
        if (allowed.some(value => !/^(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}$/i.test(value))) {
            setError(t("使用 example.com 形式的域名，以逗号或空格分隔。", "Use domains such as example.com, separated by spaces or commas."));
            return;
        }
        lock.current = true;
        setBusy(true);
        setError("");
        setNotice("");
        try {
            const pending = ToolPkg.services.openAIWebSearch.search({ query: requested, ...(allowed.length ? { allowed_domains: allowed } : {}) });
            current.current = pending;
            const next = await pending;
            setResult(next);
            setHistory([requested, ...history.filter(value => value !== requested)].slice(0, 8));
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
        if (!/^https?:\/\//i.test(url)) {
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
    const tabs = U.Row({ fillMaxWidth: true, spacing: 8 }, [0, 1].map(index => U.FilterChip({ selected: tab === index, enabled: !busy && !configBusy,
        onClick: async () => {
            if (lock.current || configurationLock.current)
                return;
            setTab(index);
            if (index === 1)
                await (0, configuration_ui_1.initializeConfiguration)(ctx);
        }, label: U.Text({ text: index === 0 ? t("联网搜索", "Web search") : t("服务配置", "Service settings") }) })));
    // 配置列表嵌入后，必须由页面根节点承接生命周期，不能依赖子节点 onLoad。
    if (tab === 1)
        return U.Column({ fillMaxSize: true, onLoad: () => (0, configuration_ui_1.initializeConfiguration)(ctx) }, [U.Box({ padding: 12, fillMaxWidth: true }, [tabs]), U.Box({ weight: 1, fillMaxWidth: true }, [(0, configuration_ui_1.default)(ctx)])]);
    const children = [tabs,
        U.Text({ text: t("联网搜索", "Web search"), style: "titleMedium" }),
        U.Text({ text: t("搜索网页、阅读回答并核对来源。使用已配置的搜索服务，主动搜索可能产生 API 费用。", "Search the web and inspect sources. Searches use your configured service and may incur API charges."), style: "bodySmall", color: "onSurfaceVariant" }),
        U.TextField({ key: "query", value: query, onValueChange: setQuery, label: t("想查什么？", "What would you like to search?"), minLines: 2, maxLines: 5, readOnly: busy }),
        U.TextButton({ enabled: !busy, onClick: () => setAdvanced(!advanced) }, [U.Text({ text: t("域名筛选", "Domain filter") })]),
        ...(advanced ? [U.TextField({ key: "domains", value: domains, onValueChange: setDomains, readOnly: busy, singleLine: true,
                label: t("仅搜索这些域名（可选）", "Only these domains (optional)"), placeholder: "example.com, example.org" })] : []),
        U.Button({ text: busy ? (cancelling ? t("正在取消…", "Cancelling…") : t("取消搜索", "Cancel search")) : t("搜索", "Search"), enabled: busy ? !cancelling : !!query.trim() && !configBusy, onClick: busy ? cancel : search, fillMaxWidth: true }),
        ...(busy || readingStatus ? [U.LinearProgressIndicator({ fillMaxWidth: true })] : []),
        ...(error ? [U.Text({ text: error, color: "error", style: "bodySmall" })] : []),
        ...(statusError ? [U.Text({ text: statusError, color: "error", style: "bodySmall" }),
            U.TextButton({ enabled: !busy && !configBusy, onClick: () => (0, configuration_ui_1.initializeConfiguration)(ctx) }, [U.Text({ text: t("重新读取服务状态", "Retry service status") })])] : []),
        ...(notice ? [U.Text({ text: notice, style: "bodySmall" })] : []),
    ];
    if (result) {
        children.push(U.Text({ text: t("结果", "Result"), style: "titleSmall" }), U.Text({ text: result.query, style: "bodySmall", color: "onSurfaceVariant" }));
        children.push(...searchTextChunks(result.answer_with_source_markers || result.answer).map(chunk => U.SelectionContainer({}, [U.Text({ text: chunk, style: "bodyMedium" })])));
        children.push(U.Text({ text: `${result.all_sources.length} ${t("个来源", "sources")} · ${result.mode} · ${Math.round(result.execution_diagnostics.total_elapsed_ms)} ms`, style: "labelSmall" }));
        for (const warning of result.warnings)
            children.push(U.Text({ text: warning, style: "bodySmall", color: "error" }));
        for (const source of result.all_sources)
            children.push(U.Card({ fillMaxWidth: true, elevation: 0, containerColor: "surfaceContainerLow", border: { width: 1, color: "outlineVariant" } }, [
                U.Column({ padding: 12, spacing: 4 }, [U.Text({ text: `[${source.source_id}] ${source.title}`, style: "titleSmall" }),
                    ...(source.url ? [U.Text({ text: source.url, style: "bodySmall" }), U.TextButton({ onClick: () => openSource(source.url ?? "") }, [U.Text({ text: t("查看来源", "Open source") })])] : [U.Text({ text: source.type, style: "bodySmall" })])])
            ]));
    }
    else if (!busy)
        children.push(U.Text({ text: t("输入问题开始搜索，结果与引用将在这里显示。", "Enter a query to see an answer and its sources here."), style: "bodySmall", color: "onSurfaceVariant" }));
    if (history.length) {
        children.push(U.Text({ text: t("本次会话搜索记录", "Session history"), style: "titleSmall" }));
        for (const item of history)
            children.push(U.TextButton({ enabled: !busy, onClick: () => setQuery(item) }, [U.Text({ text: item, maxLines: 2, overflow: "ellipsis" })]));
    }
    return U.LazyColumn({ fillMaxSize: true, padding: 12, spacing: 10, onLoad: () => (0, configuration_ui_1.initializeConfiguration)(ctx) }, children);
}
