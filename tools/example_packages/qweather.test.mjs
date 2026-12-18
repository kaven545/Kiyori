import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import vm from "node:vm";

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "../..");
const source = await readFile(path.join(root, "extensions/qweather.js"), "utf8");

function defaultNativeResponse(payload) {
    const city = payload.city || "北京";
    const baseLocation = { name: city, id: "101010100", lat: 39.92, lon: 116.41 };
    const provider = { id: "qweather", name: "和风天气" };
    switch (payload.action) {
        case "status":
            return { mode: "auto", qweatherConfigured: true, savedCities: [baseLocation], provider };
        case "search_city":
            return { query: payload.query, count: 1, locations: [baseLocation], provider };
        case "current":
            return { location: baseLocation, current: { condition: "晴", tempC: 20 }, summaryZh: "北京 20°C 晴", provider, fetchedAtEpochMillis: 1797600000000 };
        case "hourly":
            return { location: baseLocation, requestedHours: payload.hours ?? 24, returnedHours: 2, hours: [{ tempC: 20 }, { tempC: 21 }], provider };
        case "daily": {
            const days = payload.days ?? 7;
            if (!Number.isInteger(days) || days < 1 || days > 30) throw new Error("INVALID_ARGUMENT: days 必须是 1–30 的整数");
            const apiVersion = days <= 10 ? "v1" : "v7";
            return {
                location: baseLocation,
                requestedDays: days,
                returnedDays: days,
                apiVersion,
                ...(apiVersion === "v7" ? { deprecation: "和风城市天气 v7 接口将于 2027-06-01 停服" } : {}),
                days: Array.from({ length: days }, (_, i) => ({ date: `2026-10-${String(i + 1).padStart(2, "0")}` })),
                provider,
            };
        }
        case "air_quality": {
            const period = payload.period || "current";
            if (!["current", "hourly", "daily"].includes(period)) throw new Error("INVALID_ARGUMENT: period 无效");
            return { location: baseLocation, period, airQuality: { aqi: "40", category: "优" }, provider };
        }
        case "alerts":
            return { location: baseLocation, noActiveAlerts: true, count: 0, alerts: [], provider };
        case "indices":
            return { location: baseLocation, days: payload.days ?? 1, types: payload.types ?? "1,2,3,5,8,9", indices: [{ name: "穿衣", category: "舒适" }], provider };
        case "minutely":
            return { location: baseLocation, summary: "未来两小时无降雨", provider };
        case "full_report":
            return { location: baseLocation, current: { condition: "晴", tempC: 20 }, summaryZh: "北京 20°C 晴", partial: false, provider, fetchedAtEpochMillis: 1797600000000 };
        case "manage_cities":
            return { command: payload.command, cities: [baseLocation] };
        case "test":
            return { reachable: true, provider, apiKeyConfigured: true };
        default:
            throw new Error(`Unexpected native action: ${payload.action}`);
    }
}

function hostRuntime(handler = async (payload) => defaultNativeResponse(payload)) {
    const calls = [];
    const completions = [];
    const logs = [];
    const context = vm.createContext({
        exports: {},
        complete: (value) => completions.push(JSON.parse(JSON.stringify(value))),
        console: { error: (value) => logs.push(String(value)) },
        toolCall: async (toolName, args) => {
            assert.equal(toolName, "weather_service");
            const payload = JSON.parse(args.request);
            calls.push(payload);
            const res = await handler(payload);
            return typeof res === "string" ? res : JSON.stringify(res);
        },
    });
    new vm.Script(source, { filename: "qweather.js" }).runInContext(context);
    return {
        calls,
        logs,
        async invoke(name, params = {}) {
            const previous = completions.length;
            await context.exports[name](params);
            assert.equal(completions.length, previous + 1, `${name} must complete exactly once`);
            return completions.at(-1);
        },
    };
}

test("all 12 declared weather tools map cleanly to native weather_service and strip internal __operit_ keys", async () => {
    const metadata = JSON.parse(source.match(/\/\* METADATA\s*([\s\S]*?)\*\//)[1]);
    const runtime = hostRuntime();
    const expectedActions = {
        status: ["status", {}],
        search_city: ["search_city", { query: "北京", __operit_internal: "secret" }],
        get_current: ["current", { city: "北京" }],
        get_hourly: ["hourly", { hours: 12 }],
        get_forecast: ["daily", { days: 7 }],
        get_air_quality: ["air_quality", { period: "current" }],
        get_weather_alerts: ["alerts", {}],
        get_indices: ["indices", { days: 3, types: "0" }],
        get_minutely: ["minutely", {}],
        get_full_weather_report: ["full_report", { days: 5, hours: 24 }],
        manage_cities: ["manage_cities", { command: "list" }],
        test: ["test", {}],
    };
    assert.deepEqual(metadata.tools.map((tool) => tool.name), Object.keys(expectedActions));
    for (const [toolName, [nativeAction, params]] of Object.entries(expectedActions)) {
        const output = await runtime.invoke(toolName, params);
        assert.equal(output.success, true, `${toolName}: ${output.message}`);
        const lastCall = runtime.calls.at(-1);
        assert.equal(lastCall.action, nativeAction);
        assert.equal("__operit_internal" in lastCall, false);
    }
    assert.equal(runtime.logs.length, 0);
});

test("forecast preserves v1/v7 boundary and rejects invalid days from native service", async () => {
    const runtime = hostRuntime();
    assert.equal((await runtime.invoke("get_forecast", { days: 10 })).data.apiVersion, "v1");
    const fifteen = await runtime.invoke("get_forecast", { days: 15 });
    assert.equal(fifteen.data.apiVersion, "v7");
    assert.equal(fifteen.data.days.length, 15);
    assert.match(fifteen.data.deprecation, /2027-06-01/);
    assert.equal((await runtime.invoke("get_forecast", { days: 31 })).success, false);
    assert.equal((await runtime.invoke("get_forecast", { days: 1.5 })).success, false);
});

test("partial full_report marks message as partial and preserves failures map", async () => {
    const runtime = hostRuntime(async () => ({
        location: { name: "北京" },
        partial: true,
        failures: { alerts: "HTTP 403" },
        current: { condition: "晴", tempC: 20 },
    }));
    const result = await runtime.invoke("get_full_weather_report");
    assert.equal(result.success, true);
    assert.equal(result.data.partial, true);
    assert.match(result.message, /部分完成/);
    assert.equal(result.data.failures.alerts, "HTTP 403");
});

test("native errors and malformed JSON fail visibly without crashing", async () => {
    const failed = hostRuntime(async () => {
        throw new Error("AUTH_FAILED: HTTP 401 unauthorized");
    });
    const res1 = await failed.invoke("search_city", { query: "北京" });
    assert.equal(res1.success, false);
    assert.match(res1.message, /HTTP 401/);

    const malformed = hostRuntime(async () => "{invalid-json");
    const res2 = await malformed.invoke("get_current");
    assert.equal(res2.success, false);
    assert.match(res2.message, /实时天气查询失败/);
});
