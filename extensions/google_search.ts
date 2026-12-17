/* METADATA
{
    "name": "google_search",
    "api_version": "1.0.0",

    "display_name": {
        "zh": "Google 搜索",
        "en": "Google Search"
    },
    "description": {
        "zh": "提供 Google 普通搜索与 Google Scholar 学术搜索能力，支持设置语言与返回条数。",
        "en": "Google web search and Google Scholar search, with configurable language and result count."
    },
    "enabledByDefault": false,
    "category": "Search",
    "tools": [
        {
            "name": "search_web",
            "description": { "zh": "执行 Google 普通搜索，返回网页搜索结果。", "en": "Perform a regular Google search and return web results." },
            "parameters": [
                { "name": "query", "description": { "zh": "搜索关键词", "en": "Search query" }, "type": "string", "required": true },
                { "name": "max_results", "description": { "zh": "返回结果数量，默认 10，最大 20", "en": "Number of results to return (default: 10, max: 20)" }, "type": "number", "required": false },
                { "name": "language", "description": { "zh": "界面语言参数，默认 en", "en": "Interface language (default: en)" }, "type": "string", "required": false },
                { "name": "region", "description": { "zh": "地区参数，例如 us、cn。默认 us", "en": "Region parameter, e.g. us, cn (default: us)" }, "type": "string", "required": false },
                { "name": "time_range", "description": { "zh": "可选时效过滤：d(一天内)、w(一周内)、m(一月内)、y(一年内)。", "en": "Optional recency filter: d (past day), w (past week), m (past month), or y (past year)." }, "type": "string", "required": false },
                { "name": "includeLinks", "description": { "zh": "是否在结果中包含可点击的链接列表，默认为false。", "en": "Whether to include a clickable link list in results (default: false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "search_scholar",
            "description": { "zh": "执行 Google Scholar 学术搜索，返回学术文献结果。", "en": "Perform a Google Scholar search and return academic results." },
            "parameters": [
                { "name": "query", "description": { "zh": "搜索关键词", "en": "Search query" }, "type": "string", "required": true },
                { "name": "max_results", "description": { "zh": "返回结果数量，默认 10，最大 20", "en": "Number of results to return (default: 10, max: 20)" }, "type": "number", "required": false },
                { "name": "language", "description": { "zh": "界面语言参数，默认 en", "en": "Interface language (default: en)" }, "type": "string", "required": false },
                { "name": "includeLinks", "description": { "zh": "是否在结果中包含可点击的链接列表，默认为false。", "en": "Whether to include a clickable link list in results (default: false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "search_scholar_mirror",
            "description": { "zh": "通过镜像站执行 Google Scholar 学术搜索，以绕过人机验证。", "en": "Use a mirror site to perform Google Scholar searches to bypass CAPTCHA checks." },
            "parameters": [
                { "name": "query", "description": { "zh": "搜索关键词", "en": "Search query" }, "type": "string", "required": true },
                { "name": "max_results", "description": { "zh": "返回结果数量，默认 10，最大 20", "en": "Number of results to return (default: 10, max: 20)" }, "type": "number", "required": false },
                { "name": "language", "description": { "zh": "界面语言参数，默认 en", "en": "Interface language (default: en)" }, "type": "string", "required": false },
                { "name": "includeLinks", "description": { "zh": "是否在结果中包含可点击的链接列表，默认为false。", "en": "Whether to include a clickable link list in results (default: false)" }, "type": "boolean", "required": false }
            ]
        }
    ]
}*/

const googleSearch = (function () {
    type SearchParams = {
        query: string;
        max_results?: number;
        language?: string;
        region?: string;
        time_range?: string;
        includeLinks?: boolean;
    };

    type ScholarSearchParams = {
        query: string;
        max_results?: number;
        language?: string;
        includeLinks?: boolean;
    };

    type SearchOutcome = {
        success: boolean;
        provider: string;
        durationMs: number;
        message: string;
        data?: string;
    };

    function errorMessage(error: unknown): string {
        return error instanceof Error ? error.message : "Unknown error";
    }

    function normalizeMaxResults(rawValue?: number): number {
        if (rawValue === undefined || rawValue === null) return 10;
        const parsed = Number(rawValue);
        if (!Number.isFinite(parsed)) return 10;
        return Math.min(Math.max(Math.trunc(parsed), 1), MAX_RESULTS);
    }

    function resolveTbs(timeRange?: string): string | undefined {
        const normalized = (timeRange ?? "").trim().toLowerCase();
        if (!normalized) return undefined;
        if (normalized === "d" || normalized === "day") return "qdr:d";
        if (normalized === "w" || normalized === "week") return "qdr:w";
        if (normalized === "m" || normalized === "month") return "qdr:m";
        if (normalized === "y" || normalized === "year") return "qdr:y";
        throw new Error("time_range must be one of d, w, m, or y.");
    }

    const GOOGLE_SEARCH_URL = "https://www.google.com/search";
    const GOOGLE_SCHOLAR_URL = "https://scholar.google.com/scholar";
    const GOOGLE_SCHOLAR_MIRRORS = [
        "https://xs.cntpj.com/scholar",
    ];
    const MAX_RESULTS = 20;

    function buildUrl(base: string, params: Record<string, string>): string {
        const queryString = Object.entries(params)
            .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(value)}`)
            .join("&");
        return `${base}?${queryString}`;
    }

    function getHostname(rawUrl: string): string {
        const match = rawUrl.trim().match(/^[a-zA-Z][a-zA-Z\d+\-.]*:\/\/([^/?#]+)/);
        if (!match || !match[1]) {
            return rawUrl;
        }
        const authority = match[1];
        const host = authority.includes("@") ? authority.split("@").pop() || authority : authority;
        return host.replace(/:\d+$/, "");
    }

    async function fetchHtmlViaWebVisit(url: string): Promise<VisitWebResultData> {
        const result = await Tools.Net.visit(url);
        // The result can be a string if the underlying tool returns a simple string.
        // We'll normalize it to a VisitWebResultData object.
        if (typeof result === "string") {
            return {
                url: url,
                title: "",
                content: result,
                links: [],
                toString: () => result,
            };
        }
        return result;
    }

    // 解析相关逻辑已移除，直接返回 visit 的纯文本结果

    const CAPTCHA_PATTERNS: RegExp[] = [
        /\/sorry\/index/i,
        /unusual traffic/i,
        /detected unusual traffic/i,
        /\brecaptcha\b/i,
        /not a robot/i,
        /人机身份?验证/i,
        /安全验证/i,
    ];

    function isCaptchaPage(result: VisitWebResultData): boolean {
        const combined = `${result.url || ''}\n${result.title || ''}\n${result.content || ''}`;
        return CAPTCHA_PATTERNS.some((pattern) => pattern.test(combined));
    }

    async function performSearch(url: string, includeLinks: boolean = false, sourceName: string): Promise<SearchOutcome> {
        const startedAt = Date.now();
        try {
            const result = await fetchHtmlViaWebVisit(url);
            const content = (result.content || '').trim();

            if (isCaptchaPage(result)) {
                return {
                    success: false,
                    provider: "google",
                    durationMs: Date.now() - startedAt,
                    message: `${sourceName} 搜索失败: 上游返回了人机验证/验证码页面，未获取到真实搜索结果。`
                };
            }

            if (!content) {
                return {
                    success: false,
                    provider: "google",
                    durationMs: Date.now() - startedAt,
                    message: `${sourceName} 搜索失败: 上游页面未返回有效正文内容。`
                };
            }

            const parts: string[] = [];
            if (result.visitKey) {
                parts.push(`visit_key: ${result.visitKey}`);
            }
            if (includeLinks && result.links && result.links.length > 0) {
                const linksLines = result.links.map((link, index) => `[${index + 1}] ${link.text}`);
                parts.push(linksLines.join('\n'));
            }
            parts.push(content);

            return {
                success: true,
                provider: "google",
                durationMs: Date.now() - startedAt,
                message: `${sourceName} 搜索成功`,
                data: parts.join('\n\n')
            };
        } catch (error) {
            const detail = errorMessage(error);
            console.error(`google_search failed (${sourceName}): ${detail}`);
            return {
                success: false,
                provider: "google",
                durationMs: Date.now() - startedAt,
                message: `${sourceName} 搜索失败: ${detail}`
            };
        }
    }

    async function searchWeb(params: SearchParams): Promise<SearchOutcome> {
        const query = typeof params?.query === "string" ? params.query.trim() : "";
        if (!query) {
            throw new Error("请提供有效的 query 参数。");
        }
        const maxResults = normalizeMaxResults(params.max_results);
        const language = (params.language ?? "en").trim() || "en";
        const region = (params.region ?? "us").trim() || "us";
        const queryParams: Record<string, string> = {
            q: query,
            hl: language,
            gl: region,
            num: `${maxResults}`,
            pws: "0",
        };
        const tbs = resolveTbs(params.time_range);
        if (tbs) {
            queryParams.tbs = tbs;
        }
        const url = buildUrl(GOOGLE_SEARCH_URL, queryParams);

        return performSearch(url, params.includeLinks, "Google");
    }

    async function searchScholar(params: ScholarSearchParams): Promise<SearchOutcome> {
        const query = typeof params?.query === "string" ? params.query.trim() : "";
        if (!query) {
            throw new Error("请提供有效的 query 参数。");
        }
        const maxResults = normalizeMaxResults(params.max_results);
        const language = (params.language ?? "en").trim() || "en";
        const url = buildUrl(GOOGLE_SCHOLAR_URL, {
            q: query,
            hl: language,
            as_sdt: "0,5",
            num: `${maxResults}`
        });

        return performSearch(url, params.includeLinks, "Google Scholar");
    }

    async function searchScholarMirror(params: ScholarSearchParams): Promise<SearchOutcome> {
        const startedAt = Date.now();
        const query = typeof params?.query === "string" ? params.query.trim() : "";
        if (!query) {
            throw new Error("请提供有效的 query 参数。");
        }
        const maxResults = normalizeMaxResults(params.max_results);
        const language = (params.language ?? "en").trim() || "en";

        const mirrorUrls = GOOGLE_SCHOLAR_MIRRORS.map(mirror => buildUrl(mirror, {
            q: query,
            hl: language,
            as_sdt: "0,5",
            num: `${maxResults}`
        }));

        if (mirrorUrls.length === 0) {
            return {
                success: false,
                provider: "google",
                durationMs: Date.now() - startedAt,
                message: "没有可用的 Google Scholar 镜像地址。"
            };
        }

        let lastErrorMessage = "Unknown error";

        for (const currentUrl of mirrorUrls) {
            try {
                const searchResult = await performSearch(currentUrl, params.includeLinks, `Google Scholar 镜像 (${getHostname(currentUrl)})`);
                if (searchResult.success && searchResult.data) {
                    if (/recaptcha|人机身份?验证/i.test(searchResult.data)) {
                        lastErrorMessage = "CAPTCHA required";
                        continue;
                    }
                    return searchResult;
                }
                // performSearch catches its own failures and returns { success: false }; preserve the real error message.
                lastErrorMessage = searchResult.message || lastErrorMessage;
            } catch (error) {
                lastErrorMessage = errorMessage(error);
                console.error(`Attempt with ${getHostname(currentUrl)} failed: ${lastErrorMessage}`);
            }
        }

        return {
            success: false,
            provider: "google",
            durationMs: Date.now() - startedAt,
            message: `Google Scholar 镜像搜索在尝试所有镜像后失败: ${lastErrorMessage}`
        };
    }

    async function main() {
        console.log("--- Testing Web Search ---");
        const webResult = await searchWeb({ query: "TypeScript" });
        console.log(JSON.stringify(webResult, null, 2));

        console.log("\n--- Testing Scholar Search ---");
        const scholarResult = await searchScholar({ query: "Large Language Models" });
        console.log(JSON.stringify(scholarResult, null, 2));

        console.log("\n--- Testing Scholar Mirror Search ---");
        const scholarMirrorResult = await searchScholarMirror({ query: "Quantum Computing" });
        console.log(JSON.stringify(scholarMirrorResult, null, 2));
    }

    function wrap(coreFunction: (params: any) => Promise<any>) {
        return async (params: any) => {
            // The core function expects the params object directly.
            return coreFunction(params);
        };
    }

    return {
        search_web: searchWeb,
        search_scholar: searchScholar,
        search_scholar_mirror: searchScholarMirror,
        main,
        wrap,
    };
})();

exports.search_web = googleSearch.wrap(googleSearch.search_web);
exports.search_scholar = googleSearch.wrap(googleSearch.search_scholar);
exports.search_scholar_mirror = googleSearch.wrap(googleSearch.search_scholar_mirror);
exports.main = googleSearch.main;

