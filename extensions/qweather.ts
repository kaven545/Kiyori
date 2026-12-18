/* METADATA
{
  "name": "qweather",
  "version": "1.0.0",
  "api_version": "2.0.0",
  "display_name": {
        "zh": "天气与和风气象",
        "en": "Weather & QWeather"
    },
  "description": { "zh": "首选气象工具：复用 Kiyori 统一多源天气引擎（免费 Open-Meteo/MET Norway 与可选和风天气），提供实况、逐小时、1–30 日预报、AQI、灾害预警、分钟降水与多城市管理。", "en": "Primary weather suite powered by Kiyori unified weather engine (free Open-Meteo/MET Norway + optional QWeather): live conditions, hourly, 1-30d forecasts, AQI, alerts, minutely rain, and city management." },
  "enabledByDefault": true,
  "category": "Life",
  "env": [
    { "name": "QWEATHER_API_HOST", "description": { "zh": "可选；和风天气控制台提供的专属 API Host，例如 abc.re.qweatherapi.com（仅接受官方 *.qweatherapi.com HTTPS 主机，留空时自动使用免费气象源）。", "en": "Optional dedicated QWeather API Host, e.g. abc.re.qweatherapi.com (official *.qweatherapi.com HTTPS only; uses free weather sources when omitted)." }, "required": false },
    { "name": "QWEATHER_API_KEY", "description": { "zh": "可选；和风天气 API Key，仅经 X-QW-Api-Key 请求头发送，不写入 URL 或日志；也可在「工具箱 → 天气 → 设置」中可视化配置。", "en": "Optional QWeather API key sent only via X-QW-Api-Key header; also configurable in Toolbox -> Weather -> Settings." }, "required": false },
    { "name": "QWEATHER_DEFAULT_CITY", "description": { "zh": "可选默认城市名、Location ID 或经度,纬度，例如 北京；留空时自动跟随 Kiyori 天气主城市或当前定位。", "en": "Optional default city name, Location ID or longitude,latitude; falls back to Weather App active city or current location." }, "required": false }
  ],
  "tools": [
    { "name": "status", "description": { "zh": "查看当前生效的数据源策略、和风是否已配置（绝不暴露密钥）、已保存城市列表及主城市缓存摘要。", "en": "Inspect active source mode, QWeather readiness (without exposing keys), saved cities and cached primary summary." }, "parameters": [] },
    { "name": "search_city", "description": { "zh": "城市重名或需要 Location ID 时搜索候选城市；后续工具可用城市名或 ID 精确查询。", "en": "Search location candidates when names are ambiguous; pass returned name or Location ID to other tools." }, "parameters": [
      { "name": "query", "description": { "zh": "城市名称、Location ID 或经度,纬度。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": true },
      { "name": "adm", "description": { "zh": "可选上级行政区，用于消除重名。", "en": "Optional parent administrative area to disambiguate." }, "type": "string", "required": false }
    ] },
    { "name": "get_current", "description": { "zh": "查询指定城市或当前位置的实时天气（已归一化温度、湿度%、风速/风级、气压、能见度、UV 与简明中文摘要）；优先复用新鲜缓存。", "en": "Get normalized current weather for a city or current location, reusing fresh cache when available." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认城市或当前定位。", "en": "City name, Location ID or longitude,latitude; defaults to configured or active city." }, "type": "string", "required": false },
      { "name": "force_refresh", "description": { "zh": "是否跳过缓存强制联网刷新（默认 false）。", "en": "Bypass fresh cache and force network refresh (default false)." }, "type": "boolean", "required": false }
    ] },
    { "name": "get_hourly", "description": { "zh": "查询未来 1–240 小时逐小时天气预报与降雨窗口摘要。", "en": "Get 1–240 hours forecast with precipitation window summary." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": false },
      { "name": "hours", "description": { "zh": "预报小时数，1–240（免费源最多 168），默认 24。", "en": "Forecast hours, 1–240 (up to 168 on free source); defaults to 24." }, "type": "number", "required": false, "default": 24 }
    ] },
    { "name": "get_forecast", "description": { "zh": "查询未来 1–30 日每日预报（和风 1–10 日走 v1，11–30 日走 v7；免费源支持 1–16 日），含日出日落与月相。", "en": "Get 1–30 daily forecasts including sunrise/sunset and moon phase." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": false },
      { "name": "days", "description": { "zh": "预报天数，1–30，默认 7。", "en": "Forecast days, 1–30; defaults to 7." }, "type": "number", "required": false, "default": 7 }
    ] },
    { "name": "get_air_quality", "description": { "zh": "查询实时、未来 24 小时或 3 日空气质量，含 AQI、污染物与健康建议（免费源支持实时 AQI，和风支持全部时段）。", "en": "Get current, hourly or daily air quality with pollutants and health advice." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": false },
      { "name": "period", "description": { "zh": "current、hourly 或 daily；默认 current。", "en": "current, hourly or daily; defaults to current." }, "type": "string", "required": false, "default": "current" }
    ] },
    { "name": "get_weather_alerts", "description": { "zh": "查询官方实时天气预警（需配置和风天气）；无预警与服务失败分别明确返回。", "en": "Get active official weather alerts (requires QWeather); distinguishes empty alerts from errors." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": false }
    ] },
    { "name": "get_indices", "description": { "zh": "查询 1 或 3 日生活指数（运动、洗车、穿衣、紫外线、舒适度、感冒等，需配置和风天气）。", "en": "Get 1- or 3-day lifestyle indices (requires QWeather)." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": false },
      { "name": "days", "description": { "zh": "1 或 3，默认 1。", "en": "1 or 3; defaults to 1." }, "type": "number", "required": false, "default": 1 },
      { "name": "types", "description": { "zh": "逗号分隔官方指数编号，例如 1,2,3,5,8,9；0 表示全部。", "en": "Comma-separated official index IDs, e.g. 1,2,3,5,8,9; 0 means all." }, "type": "string", "required": false, "default": "1,2,3,5,8,9" }
    ] },
    { "name": "get_minutely", "description": { "zh": "查询中国地区未来两小时 5 分钟粒度降水预报与摘要（需配置和风天气）。", "en": "Get China next-2-hour 5-min precipitation forecast and summary (requires QWeather)." }, "parameters": [
      { "name": "city", "description": { "zh": "中国城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "Chinese city name, Location ID or longitude,latitude." }, "type": "string", "required": false }
    ] },
    { "name": "get_full_weather_report", "description": { "zh": "推荐首选！一次调用汇总实况、分钟降水、24h 降雨窗口、多日预报、空气质量、官方预警和生活指数，并附简明中文简报与逐项失败明细。", "en": "Preferred one-shot report combining current, minutely, hourly rain window, multi-day forecast, AQI, alerts, indices and concise Chinese briefing." }, "parameters": [
      { "name": "city", "description": { "zh": "城市名、Location ID 或经度,纬度；缺省使用默认或当前城市。", "en": "City name, Location ID or longitude,latitude." }, "type": "string", "required": false },
      { "name": "days", "description": { "zh": "预报天数（1–10，默认 5）。", "en": "Forecast days (1–10, default 5)." }, "type": "number", "required": false, "default": 5 },
      { "name": "hours", "description": { "zh": "逐小时条数（1–48，默认 24）。", "en": "Hourly entries (1–48, default 24)." }, "type": "number", "required": false, "default": 24 },
      { "name": "force_refresh", "description": { "zh": "是否跳过缓存强制联网刷新（默认 false）。", "en": "Force refresh bypassing fresh cache." }, "type": "boolean", "required": false }
    ] },
    { "name": "manage_cities", "description": { "zh": "查看或同步管理 Kiyori 天气应用的关注城市列表（list / add / select / remove）。", "en": "List, add, select, or remove cities in Kiyori Weather App." }, "parameters": [
      { "name": "command", "description": { "zh": "list（列出）、add（添加并切换）、select（切换）、remove（移除）。", "en": "list, add, select, or remove." }, "type": "string", "required": true },
      { "name": "city", "description": { "zh": "add / select / remove 时必填的城市名或 Location ID。", "en": "City name or Location ID for add / select / remove." }, "type": "string", "required": false }
    ] },
    { "name": "test", "description": { "zh": "检查免费源与和风天气专属主机/密钥配置和北京实时天气连通性；返回脱敏诊断。", "en": "Check free source and QWeather host/key configuration and Beijing live connectivity; returns redacted diagnostics." }, "parameters": [] }
  ]
}
*/

/// <reference path="./types/index.d.ts" />

type WeatherRecord = Record<string, unknown>;

const QWeather = (function () {
    function cleanParams(params: unknown): WeatherRecord {
        if (!params || typeof params !== "object" || Array.isArray(params)) return {};
        const out: WeatherRecord = {};
        const source = params as WeatherRecord;
        for (const key of Object.keys(source)) {
            if (!key.startsWith("__operit_") && source[key] !== undefined && source[key] !== null) {
                out[key] = source[key];
            }
        }
        return out;
    }

    function safeMessage(error: unknown): string {
        if (error && typeof error === "object" && typeof (error as { message?: unknown }).message === "string") {
            const msg = String((error as { message: string }).message).trim();
            if (msg) return msg.slice(0, 300);
        }
        if (typeof error === "string" && error.trim()) return error.trim().slice(0, 300);
        return "未知错误";
    }

    async function callNative(action: string, params: unknown): Promise<WeatherRecord> {
        const payload = { ...cleanParams(params), action };
        const raw = await toolCall("weather_service", { request: JSON.stringify(payload) });
        if (typeof raw === "string") {
            return JSON.parse(raw) as WeatherRecord;
        }
        if (raw && typeof raw === "object") {
            return raw as WeatherRecord;
        }
        throw new Error("原生天气服务返回无效结果");
    }

    async function run(actionLabel: string, nativeAction: string, params?: unknown): Promise<void> {
        try {
            const data = await callNative(nativeAction, params);
            complete({
                success: true,
                message: actionLabel + (data.partial === true ? "部分完成" : "成功"),
                data
            });
        } catch (error) {
            const message = safeMessage(error);
            complete({
                success: false,
                message: actionLabel + "失败：" + message
            });
        }
    }

    return {
        status: () => run("天气状态查询", "status"),
        search_city: (p: { query: string; adm?: string }) => run("城市搜索", "search_city", p),
        get_current: (p?: { city?: string; force_refresh?: boolean }) => run("实时天气查询", "current", p),
        get_hourly: (p?: { city?: string; hours?: number }) => run("逐小时预报查询", "hourly", p),
        get_forecast: (p?: { city?: string; days?: number }) => run("每日预报查询", "daily", p),
        get_air_quality: (p?: { city?: string; period?: string }) => run("空气质量查询", "air_quality", p),
        get_weather_alerts: (p?: { city?: string }) => run("天气预警查询", "alerts", p),
        get_indices: (p?: { city?: string; days?: number; types?: string }) => run("生活指数查询", "indices", p),
        get_minutely: (p?: { city?: string }) => run("分钟降水查询", "minutely", p),
        get_full_weather_report: (p?: { city?: string; days?: number; hours?: number; force_refresh?: boolean }) =>
            run("综合天气报告", "full_report", p),
        manage_cities: (p: { command: string; city?: string }) => run("天气城市管理", "manage_cities", p),
        test: () => run("天气连通性检查", "test")
    };
})();

exports.status = QWeather.status;
exports.search_city = QWeather.search_city;
exports.get_current = QWeather.get_current;
exports.get_hourly = QWeather.get_hourly;
exports.get_forecast = QWeather.get_forecast;
exports.get_air_quality = QWeather.get_air_quality;
exports.get_weather_alerts = QWeather.get_weather_alerts;
exports.get_indices = QWeather.get_indices;
exports.get_minutely = QWeather.get_minutely;
exports.get_full_weather_report = QWeather.get_full_weather_report;
exports.manage_cities = QWeather.manage_cities;
exports.test = QWeather.test;
