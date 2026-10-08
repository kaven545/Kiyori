import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const source = await readFile(path.join(root, "extensions/qweather.js"), "utf8");
const host = "fixture.re.qweatherapi.com";
const sampleCity = { name: "北京", id: "101010100", lat: "39.92", lon: "116.41", adm1: "北京", country: "中国", tz: "Asia/Shanghai" };

function fixture(url) {
    const pathname = new URL(url).pathname;
    if (pathname === "/geo/v2/city/lookup") return { code: "200", location: [sampleCity] };
    if (pathname.startsWith("/weather/v1/current/")) return { metadata: { attributions: ["QWeather"] }, condition: { text: "晴" }, temperature: { value: 20, unit: "°C" } };
    if (pathname.startsWith("/weather/v1/hourly/")) return { metadata: { attributions: ["QWeather"] }, hours: [{ forecastTime: "2026-09-23T16:00+08:00", temperature: { value: 21, unit: "°C" } }] };
    if (pathname.startsWith("/weather/v1/daily/")) return { metadata: { attributions: ["QWeather"] }, days: [{ forecastStartTime: "2026-09-23T00:00+08:00", temperatureMax: { value: 22, unit: "°C" } }] };
    if (pathname.startsWith("/airquality/v1/current/")) return { metadata: { attributions: ["QWeather"] }, indexes: [{ aqiDisplay: "40", category: "优" }], pollutants: [] };
    if (pathname.startsWith("/airquality/v1/hourly/")) return { metadata: { attributions: ["QWeather"] }, hours: [{ forecastTime: "2026-09-23T16:00+08:00", indexes: [] }] };
    if (pathname.startsWith("/airquality/v1/daily/")) return { metadata: { attributions: ["QWeather"] }, days: [{ forecastStartTime: "2026-09-23T00:00+08:00", indexes: [] }] };
    if (pathname.startsWith("/weatheralert/v1/current/")) return { metadata: { zeroResult: true, attributions: ["QWeather"] }, alerts: [] };
    if (pathname.startsWith("/v7/indices/")) return { code: "200", daily: [{ date: "2026-09-23", type: "1", category: "适宜" }], refer: { sources: ["QWeather"] } };
    if (pathname === "/v7/minutely/5m") return { code: "200", summary: "暂无降雨", minutely: [], refer: { sources: ["QWeather"] } };
    if (pathname.startsWith("/v7/weather/")) return { code: "200", daily: Array.from({ length: 30 }, (_, i) => ({ fxDate: `2026-10-${String(i + 1).padStart(2, "0")}` })), refer: { sources: ["QWeather"] } };
    throw new Error(`Unexpected request path ${pathname}`);
}

function hostRuntime(handler = async (url) => ({ statusCode: 200, payload: fixture(url) }), env = {}) {
    const requests = [];
    const completions = [];
    const logs = [];
    const context = vm.createContext({
        exports: {},
        getEnv: (name) => env[name] ?? ({ QWEATHER_API_HOST: host, QWEATHER_API_KEY: "fixture-key", QWEATHER_DEFAULT_CITY: "北京" })[name],
        complete: (value) => completions.push(JSON.parse(JSON.stringify(value))),
        console: { error: (value) => logs.push(String(value)) },
        OkHttp: {
            newBuilder() {
                const builder = {
                    connectTimeout: () => builder,
                    readTimeout: () => builder,
                    followRedirects: () => builder,
                    retryOnConnectionFailure: () => builder,
                    build() {
                        return {
                            newRequest() {
                                const request = { headers: {} };
                                const api = {
                                    url(value) { request.url = value; return api; },
                                    method(value) { request.method = value; return api; },
                                    header(name, value) { request.headers[name] = value; return api; },
                                    build() {
                                        return {
                                            async execute() {
                                                requests.push(request);
                                                const result = await handler(request.url, request.headers);
                                                return {
                                                    statusCode: result.statusCode,
                                                    content: JSON.stringify(result.payload),
                                                    isSuccessful: () => result.statusCode >= 200 && result.statusCode < 300,
                                                };
                                            },
                                        };
                                    },
                                };
                                return api;
                            },
                        };
                    },
                };
                return builder;
            },
        },
    });
    new vm.Script(source, { filename: "qweather.js" }).runInContext(context);
    return {
        requests,
        logs,
        async invoke(name, params = {}) {
            const previous = completions.length;
            await context.exports[name](params);
            assert.equal(completions.length, previous + 1, `${name} must complete exactly once`);
            return completions.at(-1);
        },
    };
}

test("every declared weather tool completes successfully and sends the key only in a header", async () => {
    const metadata = JSON.parse(source.match(/\/\* METADATA\s*([\s\S]*?)\*\//)[1]);
    const runtime = hostRuntime();
    const examples = {
        search_city: { query: "北京" }, get_current: {}, get_hourly: { hours: 2 },
        get_forecast: { days: 7 }, get_air_quality: {}, get_weather_alerts: {},
        get_indices: {}, get_minutely: {}, get_full_weather_report: {}, test: {},
    };
    assert.deepEqual(metadata.tools.map((tool) => tool.name), Object.keys(examples));
    for (const [name, params] of Object.entries(examples)) {
        const output = await runtime.invoke(name, params);
        assert.equal(output.success, true, `${name}: ${output.message}`);
    }
    assert.ok(runtime.requests.length > metadata.tools.length);
    for (const request of runtime.requests) {
        assert.equal(request.headers["X-QW-Api-Key"], "fixture-key");
        assert.equal(request.method, "GET");
        assert.ok(request.url.startsWith(`https://${host}/`));
        assert.ok(!request.url.includes("fixture-key") && !new URL(request.url).searchParams.has("key"));
    }
    assert.equal(runtime.logs.length, 0);
});

test("forecast selects the v1 boundary and the deprecated 15/30 day tiers without inventing days", async () => {
    const runtime = hostRuntime();
    assert.equal((await runtime.invoke("get_forecast", { days: 10 })).data.apiVersion, "v1");
    const fifteen = await runtime.invoke("get_forecast", { days: 15 });
    assert.equal(fifteen.data.apiVersion, "v7");
    assert.equal(fifteen.data.days.length, 15);
    assert.match(fifteen.data.deprecation, /2027-06-01/);
    const thirty = await runtime.invoke("get_forecast", { days: 30 });
    assert.equal(thirty.data.days.length, 30);
    assert.ok(runtime.requests.some((request) => request.url.includes("/v7/weather/15d")));
    assert.ok(runtime.requests.some((request) => request.url.includes("/v7/weather/30d")));
    assert.equal((await runtime.invoke("get_forecast", { days: 31 })).success, false);
    assert.equal((await runtime.invoke("get_forecast", { days: 1.5 })).success, false);
});

test("air quality modes, 3-day indices and no-alert state remain distinct", async () => {
    const runtime = hostRuntime();
    for (const period of ["current", "hourly", "daily"]) {
        const output = await runtime.invoke("get_air_quality", { period });
        assert.equal(output.success, true);
        assert.equal(output.data.period, period);
    }
    assert.equal((await runtime.invoke("get_air_quality", { period: "weekly" })).success, false);
    const indices = await runtime.invoke("get_indices", { days: 3, types: "0" });
    assert.equal(indices.success, true);
    assert.ok(runtime.requests.some((request) => request.url.includes("/v7/indices/3d") && new URL(request.url).searchParams.get("type") === "0"));
    assert.equal((await runtime.invoke("get_indices", { types: "0,5" })).success, false);
    assert.equal((await runtime.invoke("get_weather_alerts")).data.noActiveAlerts, true);
});

test("HTTP, business-code and malformed success responses fail visibly", async () => {
    const denied = hostRuntime(async () => ({ statusCode: 401, payload: {} }));
    assert.match((await denied.invoke("search_city", { query: "北京" })).message, /HTTP 401/);
    const business = hostRuntime(async () => ({ statusCode: 200, payload: { code: "402" } }));
    assert.match((await business.invoke("search_city", { query: "北京" })).message, /业务码 402/);
    const malformed = hostRuntime(async (url) => ({ statusCode: 200, payload: url.includes("/geo/") ? fixture(url) : {} }));
    assert.match((await malformed.invoke("get_current")).message, /缺少天气或温度/);
});

test("full report marks a failed optional section instead of claiming it is empty", async () => {
    const runtime = hostRuntime(async (url) => url.includes("/weatheralert/")
        ? { statusCode: 403, payload: {} }
        : { statusCode: 200, payload: fixture(url) });
    const result = await runtime.invoke("get_full_weather_report");
    assert.equal(result.success, true);
    assert.equal(result.data.partial, true);
    assert.match(result.message, /部分完成/);
    assert.match(result.data.failures.alerts, /HTTP 403/);
    assert.equal(result.data.sections.alerts, undefined);
    assert.ok(result.data.sections.current.weather.condition);
});

test("invalid API Host is rejected before the key can be sent", async () => {
    const runtime = hostRuntime(undefined, { QWEATHER_API_HOST: "https://example.com" });
    const result = await runtime.invoke("get_current");
    assert.equal(result.success, false);
    assert.equal(runtime.requests.length, 0);
    assert.ok(!JSON.stringify(result).includes("fixture-key"));
});

test("transport exceptions retain diagnostics while redacting the credential", async () => {
    const runtime = hostRuntime(async () => { throw new Error("connection failed for fixture-key"); });
    const result = await runtime.invoke("search_city", { query: "北京" });
    assert.equal(result.success, false);
    assert.match(result.message, /connection failed/);
    assert.ok(!JSON.stringify(result).includes("fixture-key"));
    assert.ok(!runtime.logs.join(" ").includes("fixture-key"));
});

test("live account exercises every entry point when explicitly enabled", { skip: !process.env.QWEATHER_LIVE_KEY }, async () => {
    const runtime = hostRuntime(async (url, headers) => {
        const response = await fetch(url, { headers, signal: AbortSignal.timeout(30000) });
        return { statusCode: response.status, payload: await response.json() };
    }, { QWEATHER_API_HOST: process.env.QWEATHER_LIVE_HOST, QWEATHER_API_KEY: process.env.QWEATHER_LIVE_KEY });
    const cases = [
        ["search_city", { query: "北京" }], ["get_current", { city: "北京" }],
        ["get_hourly", { city: "北京", hours: 3 }], ["get_forecast", { city: "北京", days: 7 }],
        ["get_forecast", { city: "北京", days: 15 }], ["get_forecast", { city: "北京", days: 30 }],
        ["get_air_quality", { city: "北京" }],
        ["get_air_quality", { city: "北京", period: "hourly" }],
        ["get_air_quality", { city: "北京", period: "daily" }],
        ["get_weather_alerts", { city: "北京" }], ["get_indices", { city: "北京" }],
        ["get_indices", { city: "北京", days: 3, types: "0" }],
        ["get_minutely", { city: "北京" }], ["get_full_weather_report", { city: "北京" }], ["test", {}],
    ];
    for (const [name, params] of cases) {
        const output = await runtime.invoke(name, params);
        assert.equal(output.success, true, `${name}: ${output.message}`);
        assert.equal(output.data.provider.name, "和风天气");
        if (name === "search_city") assert.ok(output.data.locations.length > 0);
        if (name === "get_current") assert.ok(output.data.weather.condition && output.data.weather.temperature);
        if (name === "get_hourly") assert.ok(output.data.hours.length > 0);
        if (name === "get_forecast") assert.equal(output.data.days.length, params.days);
        if (name === "get_air_quality") {
            const field = params.period === "hourly" ? "hours" : params.period === "daily" ? "days" : "indexes";
            assert.ok(output.data.airQuality[field].length > 0);
        }
        if (name === "get_weather_alerts") assert.ok(Array.isArray(output.data.alerts));
        if (name === "get_indices") assert.ok(output.data.days.length > 0);
        if (name === "get_minutely") assert.ok(Array.isArray(output.data.minutely));
        if (name === "get_full_weather_report") assert.equal(output.data.partial, false, JSON.stringify(output.data.failures));
    }
    assert.ok(runtime.requests.every((request) => !request.url.includes(process.env.QWEATHER_LIVE_KEY)));
});
