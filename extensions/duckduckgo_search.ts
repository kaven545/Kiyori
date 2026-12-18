/*
METADATA
{
    "name": "duckduckgo_search",
    "version": "1.0.0",
    "api_version": "1.0.0",

    "display_name": {
        "zh": "DuckDuckGo 搜索",
        "en": "DuckDuckGo Search"
    },
    "description": { "zh": "免 API Key 国际网页搜索首选：通过 DuckDuckGo 搜索全球网页结果并提取指定页面纯净正文。无需配置密钥，开箱即用。", "en": "Zero-key global web search via DuckDuckGo with clean webpage content extraction. Ready out of the box with no API key required." },
    "enabledByDefault": true,
    "category": "Search",
    "tools": [
        {
            "name": "search",
            "description": { "zh": "执行DuckDuckGo搜索并返回格式化的结果。", "en": "Run a DuckDuckGo search and return formatted results." },
            "parameters": [
                {
                    "name": "query",
                    "description": { "zh": "搜索查询字符串", "en": "Search query string." },
                    "type": "string",
                    "required": true
                },
                {
                    "name": "max_results",
                    "description": { "zh": "返回结果上限：1–50 的整数（默认 10）。", "en": "Maximum results: an integer from 1 to 50 (default: 10)." },
                    "type": "number",
                    "required": false
                },
                {
                    "name": "region",
                    "description": { "zh": "可选地区代码（kl 参数），如 wt-wt（全球，默认）、cn-zh、us-en。", "en": "Optional region code (kl parameter), e.g. wt-wt (global, default), cn-zh, or us-en." },
                    "type": "string",
                    "required": false
                },
                {
                    "name": "time_range",
                    "description": { "zh": "可选时效过滤（df 参数）：d(一天内)、w(一周内)、m(一月内)、y(一年内)。", "en": "Optional recency filter (df parameter): d (day), w (week), m (month), or y (year)." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "fetch_content",
            "description": { "zh": "从网页URL抓取和解析内容。", "en": "Fetch and parse content from a webpage URL." },
            "parameters": [
                {
                    "name": "url",
                    "description": { "zh": "要抓取内容的网页URL", "en": "Webpage URL to fetch and parse." },
                    "type": "string",
                    "required": true
                }
            ]
        }
    ]
}*/

const duckduckgo = (function () {
    const client = OkHttp.newBuilder()
        .connectTimeout(15000)
        .readTimeout(30000)
        .writeTimeout(30000)
        .followRedirects(true)
        .retryOnConnectionFailure(false)
        .build();
    const BASE_URL = "https://html.duckduckgo.com/html/";
    const USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    /**
     * A simple rate limiter to avoid sending too many requests.
     */
    class RateLimiter {
        private requests: number[] = [];
        constructor(private requestsPerMinute: number = 30) { }

        async acquire(): Promise<void> {
            const now = Date.now();
            this.requests = this.requests.filter(reqTime => now - reqTime < 60000);

            if (this.requests.length >= this.requestsPerMinute) {
                const timeSinceFirstRequest = now - this.requests[0];
                const waitTime = 60000 - timeSinceFirstRequest;
                if (waitTime > 0) {
                    await new Promise(resolve => setTimeout(resolve, waitTime));
                }
            }

            this.requests.push(Date.now());
        }
    }

    const searchRateLimiter = new RateLimiter(30);
    const fetchRateLimiter = new RateLimiter(20);

    function decodeHtmlEntities(text: string): string {
        return text
            .replace(/&amp;/g, '&')
            .replace(/&lt;/g, '<')
            .replace(/&gt;/g, '>')
            .replace(/&quot;/g, '"')
            .replace(/&apos;|&#39;|&#x27;/gi, "'")
            .replace(/&nbsp;/gi, ' ')
            .replace(/&mdash;/gi, '—')
            .replace(/&ndash;/gi, '–')
            .replace(/&#(\d+);/g, (_match, dec: string) => {
                const code = parseInt(dec, 10);
                return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : '';
            })
            .replace(/&#x([0-9a-f]+);/gi, (_match, hex: string) => {
                const code = parseInt(hex, 16);
                return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : '';
            });
    }

    function unwrapDuckDuckGoRedirect(rawHref: string): string {
        const href = decodeHtmlEntities(rawHref.trim());
        const uddgMatch = href.match(/[?&]uddg=([^&]+)/i);
        if (uddgMatch && uddgMatch[1]) {
            try {
                return decodeURIComponent(uddgMatch[1]);
            } catch (_error) {
                console.error('DuckDuckGo: 结果跳转 URL 解码失败，保留原链接');
            }
        }
        if (href.startsWith('//')) {
            return `https:${href}`;
        }
        return href;
    }

    function isBotChallenge(statusCode: number, html: string): boolean {
        if (statusCode === 202 || statusCode === 429) return true;
        return /anomaly-modal|bots use duckduckgo|select all squares|challenge-form/i.test(html);
    }

    /**
     * Search DuckDuckGo and return structured results (renders as rich search card in chat).
     */
    async function search(params: { query: string; max_results?: number | string; region?: string; time_range?: string }): Promise<any> {
        const query = typeof params?.query === 'string' ? params.query.trim() : '';
        if (!query) {
            throw new Error("查询不能为空");
        }
        let max_results = 10;
        if (params.max_results !== undefined && params.max_results !== null && `${params.max_results}`.trim() !== '') {
            max_results = Number(params.max_results);
            if (!Number.isInteger(max_results) || max_results < 1 || max_results > 50) {
                throw new Error('max_results 必须为 1–50 的整数');
            }
        }

        const region = typeof params.region === 'string' ? params.region.trim() : '';
        const rawTimeRange = typeof params.time_range === 'string' ? params.time_range.trim().toLowerCase() : '';
        let df = '';
        if (rawTimeRange) {
            if (rawTimeRange === 'd' || rawTimeRange === 'w' || rawTimeRange === 'm' || rawTimeRange === 'y') {
                df = rawTimeRange;
            } else {
                throw new Error('time_range 仅支持 d、w、m 或 y');
            }
        }

        await searchRateLimiter.acquire();
        console.log('DuckDuckGo: 开始搜索');

        const formBody: Record<string, string> = { q: query, b: '', kl: region };
        if (df) {
            formBody.df = df;
        }

        const request = client.newRequest()
            .url(BASE_URL)
            .method('POST')
            .body(formBody, 'form')
            .headers({
                "User-Agent": USER_AGENT,
                "Accept-Language": "en-US,en;q=0.9,zh-CN;q=0.8"
            });

        const response = await request.build().execute();
        if (!response.isSuccessful()) {
            throw new Error(`HTTP 错误! 状态码: ${response.statusCode}`);
        }

        const html = response.content;
        if (isBotChallenge(response.statusCode, html)) {
            throw new Error('DuckDuckGo 触发了反机器人校验（anomaly/CAPTCHA），请稍后重试或改用 API 搜索工具。');
        }

        const results: { rank: number; title: string; url: string; snippet: string }[] = [];
        const resultRegex = /<h2[^>]*class="[^"]*result__title[^"]*"[^>]*>[\s\S]*?<a[^>]*href="([^"]+)"[^>]*>([\s\S]+?)<\/a>[\s\S]*?<\/h2>[\s\S]*?<(?:a|div|span)[^>]*class="[^"]*result__snippet[^"]*"[^>]*>([\s\S]+?)<\/(?:a|div|span)>/gi;

        let match: RegExpExecArray | null;
        while ((match = resultRegex.exec(html)) !== null) {
            if (results.length >= max_results) {
                break;
            }

            const rawLink = match[1];
            if (rawLink.includes('y.js') || rawLink.includes('ad_domain=')) {
                continue; // Skip ads
            }

            const url = unwrapDuckDuckGoRedirect(rawLink);
            const title = decodeHtmlEntities(match[2].replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim());
            const snippet = decodeHtmlEntities(match[3].replace(/<[^>]*>/g, '').replace(/\s+/g, ' ').trim());
            if (!title && !snippet) continue;

            results.push({ rank: results.length + 1, title, url, snippet });
        }

        console.log(`成功找到 ${results.length} 个结果`);
        return {
            query,
            region: region || 'wt-wt',
            time_range: df || null,
            result_count: results.length,
            results,
            formatted: format_results_for_llm(results)
        };
    }

    /**
     * Fetch and parse content from a webpage URL.
     */
    async function fetch_content(params: { url: string }): Promise<string> {
        const url = typeof params?.url === 'string' ? params.url.trim() : '';
        if (!url) {
            throw new Error("URL不能为空");
        }
        if (!/^https?:\/\/[^\s/$.?#].[^\s]*$/i.test(url)) {
            throw new Error("仅支持有效的 http:// 或 https:// 网页 URL");
        }

        await fetchRateLimiter.acquire();
        console.log('DuckDuckGo: 开始抓取正文');

        const request = client.newRequest()
            .url(url)
            .method('GET')
            .headers({ "User-Agent": USER_AGENT });

        const response = await request.build().execute();
        if (!response.isSuccessful()) {
            throw new Error(`无法访问网页 (${response.statusCode})`);
        }

        let text = response.content;
        text = text.replace(/<!--[\s\S]*?-->/g, ' ');
        text = text.replace(/<style[^>]*>[\s\S]*?<\/style>/gi, ' ');
        text = text.replace(/<script[^>]*>[\s\S]*?<\/script>/gi, ' ');
        text = text.replace(/<noscript[^>]*>[\s\S]*?<\/noscript>/gi, ' ');
        text = text.replace(/<svg[^>]*>[\s\S]*?<\/svg>/gi, ' ');
        text = text.replace(/<iframe[^>]*>[\s\S]*?<\/iframe>/gi, ' ');
        text = text.replace(/<nav[^>]*>[\s\S]*?<\/nav>/gi, ' ');
        text = text.replace(/<header[^>]*>[\s\S]*?<\/header>/gi, ' ');
        text = text.replace(/<footer[^>]*>[\s\S]*?<\/footer>/gi, ' ');
        text = text.replace(/<[^>]+>/g, ' ');
        text = decodeHtmlEntities(text).replace(/\s+/g, ' ').trim();

        if (text.length > 8000) {
            text = text.substring(0, 8000) + "... [内容被截断]";
        }

        console.log(`成功抓取并解析内容 (${text.length} 字符)`);
        return text;
    }

    function format_results_for_llm(results: { rank: number; title: string; url: string; snippet: string }[]): string {
        if (!results || results.length === 0) {
            return "没有为您的搜索查询找到结果。这可能是由于DuckDuckGo的机器人检测或查询没有匹配项。请尝试重新措辞您的搜索或在几分钟后重试。";
        }

        const output = results.map(r =>
            `${r.rank}. ${r.title}\n   URL: ${r.url}\n   摘要: ${r.snippet}`
        );

        return `找到 ${results.length} 个搜索结果:\n\n${output.join('\n\n')}`;
    }

    async function duckduckgo_wrap<TParams>(
        func: (params: TParams) => Promise<any>,
        params: TParams,
        successMessage: string,
        failMessage: string
    ): Promise<void> {
        const startedAt = Date.now();
        try {
            console.log(`开始执行函数: ${func.name || '匿名函数'}`);
            const result = await func(params);
            complete({ success: true, provider: 'duckduckgo', durationMs: Date.now() - startedAt, message: successMessage, data: result });
        } catch (error) {
            console.error(`DuckDuckGo: ${func.name} 执行失败`);
            const detail = error instanceof Error ? error.message : '宿主未提供错误说明';
            complete({ success: false, provider: 'duckduckgo', durationMs: Date.now() - startedAt, message: `${failMessage}: ${detail}` });
        }
    }

    return {
        search: (params: { query: string; max_results?: number | string; region?: string; time_range?: string }) =>
            duckduckgo_wrap(search, params, '搜索完成', '搜索失败'),
        fetch_content: (params: { url: string }) =>
            duckduckgo_wrap(fetch_content, params, '内容抓取完成', '内容抓取失败'),
    };
})();

exports.search = duckduckgo.search;
exports.fetch_content = duckduckgo.fetch_content;
