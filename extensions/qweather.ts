/* METADATA
{
  "name": "qweather",
  "api_version": "1.0.0",
  "display_name": { "zh": "和风天气", "en": "QWeather" },
  "description": { "zh": "查询和风天气的城市、实况、逐小时与每日预报、空气质量、预警、生活指数和中国分钟降水；需配置专属 API Host 与 API Key。", "en": "Query QWeather locations, current conditions, hourly and daily forecasts, air quality, alerts, lifestyle indices and China minutely rain. Requires a dedicated API Host and API key." },
  "enabledByDefault": false,
  "category": "Life",
  "env": [
    { "name": "QWEATHER_API_HOST", "description": { "zh": "控制台提供的专属 API Host，例如 abc.xy.qweatherapi.com；仅接受和风天气官方 HTTPS 主机。", "en": "Dedicated API Host from the console, e.g. abc.xy.qweatherapi.com; only official HTTPS hosts are accepted." }, "required": true },
    { "name": "QWEATHER_API_KEY", "description": { "zh": "和风天气 API Key；仅经 X-QW-Api-Key 请求头发送，不写入 URL 或日志。", "en": "QWeather API key; sent only in the X-QW-Api-Key header, never in URLs or logs." }, "required": true },
    { "name": "QWEATHER_DEFAULT_CITY", "description": { "zh": "可选默认城市名、Location ID 或经度,纬度，例如 北京。", "en": "Optional default city name, Location ID or longitude,latitude, e.g. Beijing." }, "required": false }
  ],
  "tools": [
    { "name": "search_city", "description": { "zh": "城市重名或需要 Location ID 时搜索候选城市；后续工具可用 ID 精确查询。", "en": "Search location candidates when names are ambiguous; pass a returned Location ID to other tools." }, "parameters": [
      { "name": "query", "description": { "zh": "城市名称、Location ID 或经度,纬度。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": true },
      { "name": "adm", "description": { "zh": "可选上级行政区，用于消除重名。", "en": "Optional parent administrative area to disambiguate." }, "type": "string", "required": false }
    ] },
    { "name": "get_current", "description": { "zh": "查询指定城市或坐标的实时天气和观测细节。", "en": "Get current weather and observation details for a city or coordinates." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false }
    ] },
    { "name": "get_hourly", "description": { "zh": "查询未来 1–240 小时天气；保留每小时原始数值、单位与来源。", "en": "Get 1–240 hours of forecast with per-hour values, units and attribution." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false },
      { "name": "hours", "description": { "zh": "预报小时数，1–240，默认 24。", "en": "Forecast hours, 1–240; defaults to 24." }, "type": "number", "required": false, "default": 24 }
    ] },
    { "name": "get_forecast", "description": { "zh": "查询未来 1–30 日天气；1–10 日使用 v1，11–30 日使用将于 2027-06-01 停服的 v7 城市接口。", "en": "Get 1–30 daily forecasts; days 1–10 use v1 and days 11–30 use the v7 city endpoint scheduled to end on 2027-06-01." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false },
      { "name": "days", "description": { "zh": "预报天数，1–30，默认 7。", "en": "Forecast days, 1–30; defaults to 7." }, "type": "number", "required": false, "default": 7 }
    ] },
    { "name": "get_air_quality", "description": { "zh": "查询实时、未来 24 小时或 3 日空气质量，含 AQI、污染物与健康建议。", "en": "Get current, 24-hour or 3-day air quality, including AQI, pollutants and health advice." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false },
      { "name": "period", "description": { "zh": "current、hourly 或 daily；默认 current。", "en": "current, hourly or daily; defaults to current." }, "type": "string", "required": false, "default": "current" }
    ] },
    { "name": "get_weather_alerts", "description": { "zh": "查询官方实时天气预警；无预警与服务失败分别返回。", "en": "Get active official weather alerts; empty alerts and request failures are distinct." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false }
    ] },
    { "name": "get_indices", "description": { "zh": "查询 1 或 3 日生活指数；默认运动、穿衣和紫外线，类型可用官方编号指定。", "en": "Get 1- or 3-day lifestyle indices; defaults to sports, clothing and UV; accepts official type IDs." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false },
      { "name": "days", "description": { "zh": "1 或 3，默认 1。", "en": "1 or 3; defaults to 1." }, "type": "number", "required": false, "default": 1 },
      { "name": "types", "description": { "zh": "逗号分隔官方指数编号，例如 1,3,5；0 表示全部。", "en": "Comma-separated official index IDs, e.g. 1,3,5; 0 means all." }, "type": "string", "required": false, "default": "1,3,5" }
    ] },
    { "name": "get_minutely", "description": { "zh": "查询中国地区未来两小时的分钟级降水；其他地区可能无数据。", "en": "Get the next two hours of minutely precipitation in China; other regions may have no data." }, "parameters": [
      { "name": "city", "description": { "zh": "中国城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "Chinese city name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false }
    ] },
    { "name": "get_full_weather_report", "description": { "zh": "汇总实时天气、3 日预报、空气质量、预警和生活指数；逐项标出无数据或失败。", "en": "Combine current weather, 3-day forecast, AQI, alerts and indices, reporting missing data and section failures explicitly." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市。", "en": "City name, Location ID or longitude,latitude; defaults to configured city." }, "type": "string", "required": false }
    ] },
    { "name": "test", "description": { "zh": "检查环境变量、专属主机、城市搜索和实时天气连通性；返回脱敏诊断。", "en": "Check configuration, dedicated host, city lookup and current-weather connectivity; returns redacted diagnostics." }, "parameters": [] }
  ]
}
*/

/// <reference path="./types/index.d.ts" />

type QwObject = Record<string, unknown>;

const QWeather = (function () {
    const GEO_TTL_MS = 10 * 60 * 1000;
    const cityCache = new Map<string, { expires: number; location: QwObject }>();
    const client = OkHttp.newBuilder()
        .connectTimeout(12000)
        .readTimeout(25000)
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .build();

    function object(value: unknown): QwObject {
        return value !== null && typeof value === "object" && !Array.isArray(value) ? value as QwObject : {};
    }

    function items(value: unknown): QwObject[] {
        return Array.isArray(value) ? value.map(object) : [];
    }

    function label(value: unknown): string {
        return value === null || value === undefined ? "" : String(value);
    }

    function requiredString(value: unknown, name: string): string {
        if (typeof value !== "string" || !value.trim()) throw new Error(name + " 必须是非空字符串");
        return value.trim();
    }

    function optionalCity(value: unknown): string {
        if (value !== undefined && typeof value !== "string") throw new Error("city 必须是字符串");
        const city = value === undefined ? getEnv("QWEATHER_DEFAULT_CITY") : value;
        return requiredString(city, "city 或 QWEATHER_DEFAULT_CITY");
    }

    function integer(value: unknown, name: string, min: number, max: number, fallback: number): number {
        const result = value === undefined ? fallback : value;
        if (typeof result !== "number" || !Number.isInteger(result) || result < min || result > max) {
            throw new Error(name + " 必须是 " + min + "–" + max + " 的整数");
        }
        return result;
    }

    function baseUrl(): string {
        const raw = requiredString(getEnv("QWEATHER_API_HOST"), "QWEATHER_API_HOST");
        const host = raw.replace(/^https:\/\//i, "").replace(/\/+$/, "").toLowerCase();
        // API Key 只发给官方专属主机，避免错误配置把凭据传给任意代理或 HTTP 端点。
        if (!/^[a-z0-9-]+(?:\.[a-z0-9-]+)*\.qweatherapi\.com$/.test(host)) {
            throw new Error("QWEATHER_API_HOST 必须是官方专属 HTTPS 主机");
        }
        return "https://" + host;
    }

    function apiKey(): string {
        return requiredString(getEnv("QWEATHER_API_KEY"), "QWEATHER_API_KEY");
    }

    function safeError(error: unknown): string {
        const key = getEnv("QWEATHER_API_KEY") ?? "";
        const candidate = object(error).message;
        const raw = error instanceof Error ? error.message
            : typeof candidate === "string" ? candidate
            : typeof error === "string" ? error : "未知错误";
        const redacted = key ? raw.split(key).join("[REDACTED]") : raw;
        return redacted.slice(0, 300);
    }

    function query(values: Record<string, string | number>): string {
        const parts = Object.keys(values).map((name) => encodeURIComponent(name) + "=" + encodeURIComponent(values[name]));
        return parts.length ? "?" + parts.join("&") : "";
    }

    async function request(path: string, params: Record<string, string | number> = {}): Promise<QwObject> {
        const response = await client.newRequest()
            .url(baseUrl() + path + query(params))
            .method("GET")
            .header("X-QW-Api-Key", apiKey())
            .header("Accept", "application/json")
            .build()
            .execute();
        if (!response.isSuccessful()) throw new Error("和风天气 HTTP " + response.statusCode + "（" + path + "）");
        let parsed: unknown;
        try {
            parsed = JSON.parse(response.content);
        } catch (_error) {
            throw new Error("和风天气返回非 JSON 响应（" + path + "）");
        }
        if (parsed === null || typeof parsed !== "object" || Array.isArray(parsed)) {
            throw new Error("和风天气返回无效对象（" + path + "）");
        }
        const data = parsed as QwObject;
        if (data.code !== undefined && data.code !== "200") {
            throw new Error("和风天气业务码 " + label(data.code) + "（" + path + "）");
        }
        return data;
    }

    function expectArray(data: QwObject, key: string, path: string): QwObject[] {
        if (!Array.isArray(data[key])) throw new Error("和风天气响应缺少 " + key + "（" + path + "）");
        return items(data[key]);
    }

    function attribution(data: QwObject): unknown[] {
        const metadata = object(data.metadata);
        const refer = object(data.refer);
        const entries = metadata.attributions ?? refer.sources;
        return Array.isArray(entries) ? entries : [];
    }

    function locationView(location: QwObject): QwObject {
        return {
            name: location.name, id: location.id, adm2: location.adm2,
            adm1: location.adm1, country: location.country,
            latitude: location.lat, longitude: location.lon, timeZone: location.tz
        };
    }

    async function searchCities(name: string, adm?: string): Promise<QwObject[]> {
        const params: Record<string, string | number> = { location: name, number: 10 };
        if (adm !== undefined) params.adm = requiredString(adm, "adm");
        const data = await request("/geo/v2/city/lookup", params);
        return expectArray(data, "location", "/geo/v2/city/lookup");
    }

    async function resolveCity(input: unknown): Promise<QwObject> {
        const name = optionalCity(input);
        const cached = cityCache.get(name);
        if (cached && cached.expires > Date.now()) return cached.location;
        const candidates = await searchCities(name);
        if (!candidates.length) throw new Error("未找到城市：" + name);
        // 城市名可能有重名；完整行政区和 ID 始终随结果返回，调用方可用 search_city 消歧。
        const city = candidates[0];
        if (!city.id || !Number.isFinite(Number(city.lat)) || !Number.isFinite(Number(city.lon))) {
            throw new Error("城市搜索结果缺少有效坐标或 Location ID");
        }
        cityCache.set(name, { expires: Date.now() + GEO_TTL_MS, location: city });
        return city;
    }

    function coordinatePath(city: QwObject): string {
        const lat = Number(city.lat);
        const lon = Number(city.lon);
        if (lat < -90 || lat > 90 || lon < -180 || lon > 180) throw new Error("城市坐标超出范围");
        return lat.toFixed(2) + "/" + lon.toFixed(2);
    }

    function coordinateQuery(city: QwObject): string {
        return Number(city.lon).toFixed(2) + "," + Number(city.lat).toFixed(2);
    }

    async function current(city: QwObject): Promise<QwObject> {
        const path = "/weather/v1/current/" + coordinatePath(city);
        const data = await request(path, { localTime: "true", lang: "zh" });
        if (!data.condition || !data.temperature) throw new Error("实时天气响应缺少天气或温度");
        return { weather: data, attributions: attribution(data) };
    }

    async function hourly(city: QwObject, hours: number): Promise<QwObject> {
        const path = "/weather/v1/hourly/" + coordinatePath(city);
        const data = await request(path, { hours, localTime: "true", lang: "zh" });
        const entries = expectArray(data, "hours", path);
        return { requestedHours: hours, returnedHours: entries.length, hours: entries, attributions: attribution(data) };
    }

    async function forecast(city: QwObject, days: number): Promise<QwObject> {
        if (days <= 10) {
            const path = "/weather/v1/daily/" + coordinatePath(city);
            const data = await request(path, { days, localTime: "true", lang: "zh" });
            const entries = expectArray(data, "days", path);
            return { requestedDays: days, returnedDays: entries.length, days: entries, apiVersion: "v1", attributions: attribution(data) };
        }
        // v7 城市预报是官网目前唯一的 11–30 日入口，已公告于 2027-06-01 停服。
        const tier = days <= 15 ? 15 : 30;
        const path = "/v7/weather/" + tier + "d";
        const data = await request(path, { location: label(city.id), lang: "zh" });
        const entries = expectArray(data, "daily", path).slice(0, days);
        return {
            requestedDays: days, returnedDays: entries.length, days: entries, apiVersion: "v7", updatedAt: data.updateTime,
            deprecation: "城市天气 v7 接口将于 2027-06-01 停服；v1 每日预报最多 10 日。",
            attributions: attribution(data)
        };
    }

    async function airQuality(city: QwObject, period: string): Promise<QwObject> {
        if (!["current", "hourly", "daily"].includes(period)) {
            throw new Error("period 只能是 current、hourly 或 daily");
        }
        const path = "/airquality/v1/" + period + "/" + coordinatePath(city);
        const data = await request(path, { lang: "zh" });
        const field = period === "current" ? "indexes" : period === "hourly" ? "hours" : "days";
        expectArray(data, field, path);
        return { period, airQuality: data, attributions: attribution(data) };
    }

    async function alerts(city: QwObject): Promise<QwObject> {
        const path = "/weatheralert/v1/current/" + coordinatePath(city);
        const data = await request(path, { localTime: "true", lang: "zh" });
        const active = expectArray(data, "alerts", path);
        return { alerts: active, noActiveAlerts: active.length === 0, attributions: attribution(data) };
    }

    function indexTypes(value: unknown): string {
        const raw = value === undefined ? "1,3,5" : requiredString(value, "types");
        const parts = raw.split(",").map((part) => part.trim());
        if (!parts.length || parts.some((part) => !/^(?:0|[1-9]|1[0-6])$/.test(part)) ||
            (parts.includes("0") && parts.length > 1)) {
            throw new Error("types 应为官方编号 0–16 的逗号列表；0 不可与其他编号并用");
        }
        return [...new Set(parts)].join(",");
    }

    async function indices(city: QwObject, days: number, types: string): Promise<QwObject> {
        const path = "/v7/indices/" + days + "d";
        const data = await request(path, { location: label(city.id), type: types, lang: "zh" });
        return { days: expectArray(data, "daily", path), updatedAt: data.updateTime, attributions: attribution(data) };
    }

    async function minutely(city: QwObject): Promise<QwObject> {
        const path = "/v7/minutely/5m";
        const data = await request(path, { location: coordinateQuery(city), lang: "zh" });
        return { summary: data.summary, minutely: expectArray(data, "minutely", path), updatedAt: data.updateTime, attributions: attribution(data) };
    }

    async function capture(task: Promise<QwObject>): Promise<{ value?: QwObject; error?: string }> {
        try {
            return { value: await task };
        } catch (error) {
            return { error: safeError(error) };
        }
    }

    async function run(action: string, job: () => Promise<QwObject>): Promise<void> {
        try {
            const result = await job();
            complete({
                success: true,
                message: action + (result.partial === true ? "部分完成" : "成功"),
                data: { provider: { name: "和风天气", url: "https://www.qweather.com" }, ...result }
            });
        } catch (error) {
            const message = safeError(error);
            console.error("[QWeather] " + action + "失败：" + message);
            complete({ success: false, message: action + "失败：" + message });
        }
    }

    return {
        search_city: (p: { query: string; adm?: string }) => run("城市搜索", async () => ({
            locations: (await searchCities(requiredString(p?.query, "query"), p?.adm)).map(locationView)
        })),
        get_current: (p: { city?: string }) => run("实时天气查询", async () => {
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await current(city) };
        }),
        get_hourly: (p: { city?: string; hours?: number }) => run("逐小时预报查询", async () => {
            const count = integer(p?.hours, "hours", 1, 240, 24);
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await hourly(city, count) };
        }),
        get_forecast: (p: { city?: string; days?: number }) => run("每日预报查询", async () => {
            const count = integer(p?.days, "days", 1, 30, 7);
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await forecast(city, count) };
        }),
        get_air_quality: (p: { city?: string; period?: string }) => run("空气质量查询", async () => {
            const period = p?.period === undefined ? "current" : requiredString(p.period, "period");
            if (!["current", "hourly", "daily"].includes(period)) throw new Error("period 只能是 current、hourly 或 daily");
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await airQuality(city, period) };
        }),
        get_weather_alerts: (p: { city?: string }) => run("天气预警查询", async () => {
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await alerts(city) };
        }),
        get_indices: (p: { city?: string; days?: number; types?: string }) => run("生活指数查询", async () => {
            const days = integer(p?.days, "days", 1, 3, 1);
            if (days !== 1 && days !== 3) throw new Error("days 只能是 1 或 3");
            const types = indexTypes(p?.types);
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await indices(city, days, types) };
        }),
        get_minutely: (p: { city?: string }) => run("分钟降水查询", async () => {
            const city = await resolveCity(p?.city);
            return { location: locationView(city), ...await minutely(city) };
        }),
        get_full_weather_report: (p: { city?: string }) => run("综合天气报告", async () => {
            const city = await resolveCity(p?.city);
            const currentWeather = await current(city);
            const names = ["forecast", "airQuality", "alerts", "indices"];
            const results = await Promise.all([
                capture(forecast(city, 3)), capture(airQuality(city, "current")),
                capture(alerts(city)), capture(indices(city, 1, "1,3,5"))
            ]);
            const sections: QwObject = { current: currentWeather };
            const failures: QwObject = {};
            results.forEach((result, index) => {
                if (result.value) sections[names[index]] = result.value;
                else failures[names[index]] = result.error;
            });
            return {
                location: locationView(city), sections, failures,
                partial: Object.keys(failures).length > 0,
                notice: "预警数据以发布机构原文为准；天气、空气及指数数据可能因地区和套餐而缺失。"
            };
        }),
        test: () => run("连通性检查", async () => {
            const started = Date.now();
            const host = baseUrl();
            apiKey();
            const matches = await searchCities("101010100");
            if (!matches.length) throw new Error("城市搜索未返回北京");
            const city = matches[0];
            await current(city);
            return { apiHost: host, keyConfigured: true, city: locationView(city), latencyMs: Date.now() - started };
        })
    };
})();

exports.search_city = QWeather.search_city;
exports.get_current = QWeather.get_current;
exports.get_hourly = QWeather.get_hourly;
exports.get_forecast = QWeather.get_forecast;
exports.get_air_quality = QWeather.get_air_quality;
exports.get_weather_alerts = QWeather.get_weather_alerts;
exports.get_indices = QWeather.get_indices;
exports.get_minutely = QWeather.get_minutely;
exports.get_full_weather_report = QWeather.get_full_weather_report;
exports.test = QWeather.test;
