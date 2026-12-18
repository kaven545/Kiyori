/* METADATA
{
  "name": "serpapi_search",
  "version": "1.0.0",
  "api_version": "1.0.0",
  "display_name": {
        "zh": "SerpApi 聚合搜索",
        "en": "SerpApi Search"
    },
  "description": { "zh": "通过 SerpApi 获取 Google、Google Scholar、Bing、新闻、购物等真实搜索引擎结构化 SERP 数据与知识图谱（需配置 API Key）。", "en": "Fetch structured SERP data, answer boxes, and knowledge graphs from Google, Google Scholar, Bing, News, and Shopping via SerpApi (API key required)." },
  "enabledByDefault": false,
  "env": [
    {
      "name": "SERPAPI_API_KEYS",
      "description": {
        "zh": "一个或多个 SerpApi API Key；多个 Key 用英文逗号分隔并按请求轮询。",
        "en": "One or more SerpApi API keys; separate multiple keys with commas for request rotation."
      },
      "required": true
    }
  ],
  "category": "Search",
  "tools": [
    {
      "name": "search",
      "description": {
        "zh": "调用任意 SerpApi 引擎。使用官方 engine 名，其他引擎参数放入 params；可返回 JSON、原始 HTML 或 Markdown。",
        "en": "Call any SerpApi engine. Use an official engine name and put all other engine parameters in params; returns JSON, raw HTML, or Markdown."
      },
      "parameters": [
        { "name": "engine", "description": { "zh": "官方引擎名，例如 google、google_scholar、bing、baidu、search_index。", "en": "Official engine name, e.g. google, google_scholar, bing, baidu, or search_index." }, "type": "string", "required": true },
        { "name": "params", "description": { "zh": "该引擎的官方参数对象，包括 q、num、tbs(时效如 qdr:d/qdr:w/qdr:m)、location、hl、gl、async、no_cache、zero_trace、json_restrictor 等；禁止 api_key、engine、output。", "en": "Official engine parameters such as q, num, tbs (recency e.g. qdr:d/qdr:w/qdr:m), location, hl, gl, async, no_cache, zero_trace, and json_restrictor; api_key, engine, and output are forbidden here." }, "type": "object", "required": false },
        { "name": "output", "description": { "zh": "输出格式：json（默认）、html 或 markdown。", "en": "Output format: json (default), html, or markdown." }, "type": "string", "required": false, "default": "json" },
        { "name": "compact", "description": { "zh": "是否精简 JSON 响应中的 base64 缩略图与内部埋点链接，默认 true（可节省 60%+ token）；传 false 返回完整原始 JSON。", "en": "Whether to strip base64 thumbnails and noisy tracking/internal links from JSON output (default true, saves 60%+ tokens); pass false for full raw JSON." }, "type": "boolean", "required": false, "default": true }
      ]
    },
    {
      "name": "get_search",
      "description": { "zh": "按 search_id 读取已完成或异步搜索归档。", "en": "Retrieve a completed or asynchronous search archive by search_id." },
      "parameters": [
        { "name": "search_id", "description": { "zh": "SerpApi 搜索 ID。", "en": "SerpApi search ID." }, "type": "string", "required": true },
        { "name": "key_index", "description": { "zh": "search 结果中的 keyIndex；归档必须使用发起搜索的同一 Key。", "en": "keyIndex from search; the archive must use the same key that started the search." }, "type": "number", "required": true },
        { "name": "output", "description": { "zh": "归档格式：json（默认）、html 或 pixel（带位置的 JSON）。", "en": "Archive format: json (default), html, or pixel-position JSON." }, "type": "string", "required": false, "default": "json" }
      ]
    },
    {
      "name": "locations",
      "description": { "zh": "查询 SerpApi 支持的规范地点；用于生成搜索的 location 参数。", "en": "Query canonical SerpApi locations for a later search location parameter." },
      "parameters": [
        { "name": "query", "description": { "zh": "可选地点关键词。", "en": "Optional location query." }, "type": "string", "required": false },
        { "name": "limit", "description": { "zh": "可选最大结果数。", "en": "Optional maximum result count." }, "type": "number", "required": false }
      ]
    },
    {
      "name": "account",
      "description": { "zh": "读取轮询选中 Key 的账户、套餐、搜索额度与当月用量。", "en": "Read account, plan, search quota, and current usage for the rotated key." },
      "parameters": []
    },
    {
      "name": "test_keys",
      "description": { "zh": "并行调用官方 Account API，检查 SERPAPI_API_KEYS 中每个 Key 并返回脱敏结果。", "en": "Check every SERPAPI_API_KEYS entry concurrently through the official Account API and return redacted results." },
      "parameters": []
    }
  ]
}
*/

/// <reference path="./types/index.d.ts" />

type SerpPrimitive = string | number | boolean | null;
type SerpValue = SerpPrimitive | SerpObject | SerpValue[];
interface SerpObject {
    [key: string]: SerpValue | undefined;
}

interface SerpAttempt extends SerpObject {
    keyIndex: number;
    maskedKey: string;
    statusCode: number;
    message: string;
}

const SerpApiSearch = (function () {
    const BASE_URL = "https://serpapi.com";
    const ENV_NAME = "SERPAPI_API_KEYS";
    const ROTATION_NAMESPACE = "serpapi_search:SERPAPI_API_KEYS";
    const client = OkHttp.newBuilder()
        .connectTimeout(15000)
        .readTimeout(90000)
        .writeTimeout(90000)
        .followRedirects(true)
        .retryOnConnectionFailure(false)
        .build();

    function errorText(error: unknown): string {
        return error instanceof Error ? error.message : String(error);
    }

    function configuredKeysOrEmpty(): string[] {
        const raw = getEnv(ENV_NAME);
        const keys: string[] = [];
        const seen: Record<string, boolean> = {};
        (raw ?? "").split(",").forEach((entry) => {
            const key = entry.trim();
            if (key && !seen[key]) {
                seen[key] = true;
                keys.push(key);
            }
        });
        return keys;
    }

    function configuredKeys(): string[] {
        const keys = configuredKeysOrEmpty();
        if (keys.length === 0) {
            throw new Error("SERPAPI_API_KEYS is empty; configure one or more comma-separated SerpApi API keys.");
        }
        return keys;
    }

    function maskedKey(key: string): string {
        if (key.length < 10) return "*".repeat(Math.max(4, key.length));
        return key.slice(0, 4) + "..." + key.slice(-4);
    }

    function nextStartIndex(keyCount: number): number {
        return Number(Java.callStatic(
            "com.ai.assistance.operit.core.tools.javascript.ApiKeyRoundRobin",
            "nextIndex",
            ROTATION_NAMESPACE,
            keyCount
        ));
    }

    function sanitizeText(text: string, keys: string[], maxLength?: number): string {
        let sanitized = text;
        keys.forEach((key) => {
            if (!key) return;
            sanitized = sanitized.split(key).join("[REDACTED]");
            const encoded = encodeURIComponent(key);
            if (encoded !== key) {
                sanitized = sanitized.split(encoded).join("[REDACTED]");
            }
        });
        sanitized = sanitized.replace(/([?&](?:serp_)?api_key=)[^&#\s"'<>]+/gi, "$1[REDACTED]");
        if (maxLength !== undefined && sanitized.length > maxLength) {
            return sanitized.slice(0, maxLength) + "...";
        }
        return sanitized;
    }

    function sanitize(text: string, keys: string[]): string {
        return sanitizeText(text, keys, 2000);
    }

    function isSensitiveKeyField(fieldName: string): boolean {
        const normalized = fieldName.toLowerCase();
        return normalized === "api_key" || normalized === "serp_api_key" || normalized === "private_api_key";
    }

    // 上游 /account.json 与部分 search_metadata URL 会原样回显 api_key，
    // 返回给模型前必须统一脱敏，保持与 test_keys 一致。
    function redactValue(value: SerpValue, keys: string[]): SerpValue {
        if (typeof value === "string") {
            return sanitizeText(value, keys);
        }
        if (Array.isArray(value)) {
            return value.map((entry) => redactValue(entry, keys));
        }
        if (value !== null && typeof value === "object") {
            const redacted: SerpObject = {};
            Object.keys(value).forEach((field) => {
                const entry = value[field];
                if (entry === undefined) return;
                if (isSensitiveKeyField(field)) {
                    redacted[field] = typeof entry === "string" && entry.trim()
                        ? maskedKey(entry.trim())
                        : "[REDACTED]";
                } else {
                    redacted[field] = redactValue(entry, keys);
                }
            });
            return redacted;
        }
        return value;
    }

    const NOISY_SERP_FIELDS: Record<string, boolean> = {
        raw_html_file: true,
        prettify_html_file: true,
        pixel_position_endpoint: true,
        serpapi_link: true,
        serpapi_thumbnail: true,
        serpapi_pagination: true,
        serpapi_product_api: true,
        serpapi_cite_link: true,
        serpapi_related_content_link: true,
        cached_page_link: true,
        related_pages_link: true,
        tracking_link: true,
        thumbnail: true,
        favicon: true
    };

    // 默认剔除 base64 缩略图和 SerpApi 内部翻页/埋点链接，将 50KB+ 响应压缩到可读预算内，
    // 同时完整保留 search_metadata.id、organic_results、answer_box、knowledge_graph、ai_overview。
    function compactSerpValue(value: SerpValue): SerpValue {
        if (typeof value === "string") {
            if (value.indexOf("data:image/") === 0 && value.length > 128) {
                return "[image_data_omitted]";
            }
            return value;
        }
        if (Array.isArray(value)) {
            return value.map((entry) => compactSerpValue(entry));
        }
        if (value !== null && typeof value === "object") {
            const compacted: SerpObject = {};
            Object.keys(value).forEach((field) => {
                if (NOISY_SERP_FIELDS[field]) return;
                const entry = value[field];
                if (entry === undefined) return;
                compacted[field] = compactSerpValue(entry);
            });
            return compacted;
        }
        return value;
    }

    function encodeQuery(params: SerpObject): string {
        const parts: string[] = [];
        Object.keys(params).forEach((name) => {
            const value = params[name];
            if (value === undefined || value === null) return;
            const values = Array.isArray(value) ? value : [value];
            values.forEach((entry) => {
                const encoded = typeof entry === "object" ? JSON.stringify(entry) : String(entry);
                parts.push(encodeURIComponent(name) + "=" + encodeURIComponent(encoded));
            });
        });
        return parts.length === 0 ? "" : "?" + parts.join("&");
    }

    function searchParams(engine: string, params?: SerpObject): SerpObject {
        const normalizedEngine = typeof engine === "string" ? engine.trim() : "";
        if (!normalizedEngine) {
            throw new Error("engine must be a non-empty official SerpApi engine name.");
        }
        const result: SerpObject = { engine: normalizedEngine };
        if (!params) return result;
        Object.keys(params).forEach((name) => {
            const normalized = name.toLowerCase();
            if (["api_key", "serp_api_key", "engine", "output"].indexOf(normalized) >= 0) {
                throw new Error(name + " must not be supplied in params; use the dedicated tool field or environment configuration.");
            }
            const value = params[name];
            if (value !== undefined) result[name] = value;
        });
        return result;
    }

    function parseJson(text: string): SerpValue {
        try {
            return JSON.parse(text) as SerpValue;
        } catch (error) {
            console.error("SerpApi returned invalid JSON: " + errorText(error));
            return text;
        }
    }

    function extractSerpApiError(content: string): string {
        try {
            const parsed = JSON.parse(content) as { error?: unknown };
            return typeof parsed.error === "string" ? parsed.error : "";
        } catch (_error) {
            return "";
        }
    }

    function keyError(statusCode: number, content: string): boolean {
        if ([401, 403, 429].indexOf(statusCode) >= 0) return true;
        // HTTP 2xx organic search snippets can legitimately mention "rate limit" or "invalid api key"
        // (e.g. searching API docs). On 2xx responses, inspect only SerpApi's top-level `error` field.
        const errorTextCandidate = statusCode >= 200 && statusCode < 300
            ? extractSerpApiError(content)
            : (extractSerpApiError(content) || content);
        if (!errorTextCandidate) return false;
        const normalized = errorTextCandidate.toLowerCase();
        return normalized.indexOf("invalid api key") >= 0 ||
            normalized.indexOf("out of searches") >= 0 ||
            normalized.indexOf("account limit") >= 0 ||
            normalized.indexOf("rate limit") >= 0;
    }

    async function requestWithKey(path: string, query: SerpObject, key: string): Promise<OkHttpResponse> {
        const fullQuery: SerpObject = {};
        Object.keys(query).forEach((name) => { fullQuery[name] = query[name]; });
        fullQuery.api_key = key;
        return client.get(BASE_URL + path + encodeQuery(fullQuery), { "Accept": "*/*" });
    }

    async function requestWithRotation(path: string, query: SerpObject, expectsJson: boolean, preferredKeyIndex?: number, compactJson: boolean = false): Promise<SerpObject> {
        const startedAt = Date.now();
        const keys = configuredKeys();
        if (preferredKeyIndex !== undefined && (!Number.isInteger(preferredKeyIndex) || preferredKeyIndex < 1 || preferredKeyIndex > keys.length)) {
            throw new Error("key_index must identify a configured SerpApi key (1-" + keys.length + ").");
        }
        const start = preferredKeyIndex === undefined ? nextStartIndex(keys.length) : preferredKeyIndex - 1;
        const attemptCount = preferredKeyIndex === undefined ? keys.length : 1;
        const attempts: SerpAttempt[] = [];

        for (let offset = 0; offset < attemptCount; offset += 1) {
            const keyIndex = (start + offset) % keys.length;
            const key = keys[keyIndex];
            let response: OkHttpResponse;
            try {
                response = await requestWithKey(path, query, key);
            } catch (error) {
                const safeMessage = sanitize(errorText(error), keys);
                console.error("SerpApi network request failed without key switching: " + safeMessage);
                throw new Error(safeMessage);
            }
            const content = response.text();
            const credentialFailure = keyError(response.statusCode, content);
            if (response.isSuccessful() && !credentialFailure) {
                const rawData: SerpValue = expectsJson ? parseJson(content) : content;
                const redacted = redactValue(rawData, keys);
                return {
                    success: true,
                    provider: "serpapi",
                    endpoint: path,
                    statusCode: response.statusCode,
                    durationMs: Date.now() - startedAt,
                    keyIndex: keyIndex + 1,
                    maskedKey: maskedKey(key),
                    data: expectsJson && compactJson ? compactSerpValue(redacted) : redacted
                };
            }

            attempts.push({
                keyIndex: keyIndex + 1,
                maskedKey: maskedKey(key),
                statusCode: response.statusCode,
                message: sanitize(content || response.statusMessage || "Request failed", keys)
            });
            if (!credentialFailure) {
                return {
                    success: false,
                    message: "SerpApi request failed with a business or request error; no key switch was attempted.",
                    provider: "serpapi",
                    endpoint: path,
                    statusCode: response.statusCode,
                    durationMs: Date.now() - startedAt,
                    attempts
                };
            }
        }

        return {
            success: false,
            message: preferredKeyIndex === undefined
                ? "All configured SerpApi keys were rejected, rate-limited, or out of searches."
                : "The SerpApi key selected by key_index was rejected, rate-limited, or out of searches.",
            provider: "serpapi",
            endpoint: path,
            durationMs: Date.now() - startedAt,
            attempts
        };
    }

    async function runTool(name: string, action: () => Promise<SerpObject>): Promise<SerpObject> {
        try {
            return await action();
        } catch (error) {
            const message = sanitize(errorText(error), configuredKeysOrEmpty());
            console.error("serpapi_search." + name + " failed: " + message);
            return { success: false, message, provider: "serpapi", tool: name };
        }
    }

    function searchPath(output?: string): { path: string; json: boolean } {
        const normalized = (output ?? "json").toLowerCase();
        if (normalized === "json") return { path: "/search.json", json: true };
        if (normalized === "html") return { path: "/search", json: false };
        if (normalized === "markdown" || normalized === "md") return { path: "/search.md", json: false };
        throw new Error("output must be json, html, or markdown.");
    }

    function archivePath(searchId: string, output?: string): { path: string; json: boolean } {
        const base = "/searches/" + encodeURIComponent(searchId);
        const normalized = (output ?? "json").toLowerCase();
        if (normalized === "json") return { path: base + ".json", json: true };
        if (normalized === "html") return { path: base, json: false };
        if (normalized === "pixel") return { path: base + ".json_with_pixel_position", json: true };
        throw new Error("output must be json, html, or pixel.");
    }

    async function search(params: { engine: string; params?: SerpObject; output?: string; compact?: boolean }): Promise<SerpObject> {
        return runTool("search", () => {
            const target = searchPath(params.output);
            const compactJson = target.json && params.compact !== false;
            return requestWithRotation(target.path, searchParams(params.engine, params.params), target.json, undefined, compactJson);
        });
    }

    async function getSearch(params: { search_id: string; key_index: number; output?: string }): Promise<SerpObject> {
        return runTool("get_search", () => {
            const searchId = typeof params.search_id === "string" ? params.search_id.trim() : "";
            if (!searchId) throw new Error("search_id must not be empty.");
            const target = archivePath(searchId, params.output);
            return requestWithRotation(target.path, {}, target.json, params.key_index);
        });
    }

    async function locations(params: { query?: string; limit?: number }): Promise<SerpObject> {
        const query: SerpObject = {};
        if (params.query) query.q = params.query;
        if (params.limit !== undefined) query.limit = params.limit;
        return runTool("locations", () => requestWithRotation("/locations.json", query, true));
    }

    async function account(): Promise<SerpObject> {
        return runTool("account", () => requestWithRotation("/account.json", {}, true));
    }

    async function testOneKey(key: string, keyIndex: number, allKeys: string[]): Promise<SerpObject> {
        const startedAt = Date.now();
        try {
            const response = await requestWithKey("/account.json", {}, key);
            const content = response.text();
            const success = response.isSuccessful() && !keyError(response.statusCode, content);
            return {
                category: "serpapi",
                keyIndex: keyIndex + 1,
                maskedKey: maskedKey(key),
                success,
                statusCode: response.statusCode,
                durationMs: Date.now() - startedAt,
                message: success ? "Official Account API is reachable." : sanitize(content, allKeys)
            };
        } catch (error) {
            const safeMessage = sanitize(errorText(error), allKeys);
            console.error("serpapi_search.test_keys key " + (keyIndex + 1) + " failed: " + safeMessage);
            return {
                category: "serpapi",
                keyIndex: keyIndex + 1,
                maskedKey: maskedKey(key),
                success: false,
                statusCode: 0,
                durationMs: Date.now() - startedAt,
                message: safeMessage
            };
        }
    }

    async function testKeys(): Promise<SerpObject> {
        return runTool("test_keys", async () => {
            const keys = configuredKeys();
            const results = await Promise.all(keys.map((key, index) => testOneKey(key, index, keys)));
            const passed = results.filter((result) => result.success === true).length;
            return {
                success: true,
                provider: "serpapi",
                allKeysReachable: passed === results.length,
                total: results.length,
                passed,
                results
            };
        });
    }

    return { search, get_search: getSearch, locations, account, test_keys: testKeys };
})();

exports.search = SerpApiSearch.search;
exports.get_search = SerpApiSearch.get_search;
exports.locations = SerpApiSearch.locations;
exports.account = SerpApiSearch.account;
exports.test_keys = SerpApiSearch.test_keys;
