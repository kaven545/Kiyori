#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include "kiyori_quickjs.h"

static void Require(bool condition, const char* message) {
    if (!condition) {
        std::fprintf(stderr, "FAIL: %s\n", message);
        std::exit(1);
    }
}

static void Eval(JSContext* ctx, const char* script, bool expect_exception = false) {
    JSValue value = JS_Eval(ctx, script, std::strlen(script), "regression.js", JS_EVAL_TYPE_GLOBAL);
    if (JS_IsException(value) != expect_exception) {
        JSValue exception = JS_GetException(ctx);
        const char* message = JS_ToCString(ctx, exception);
        std::fprintf(stderr, "Unexpected result: %s\n", message ? message : "no exception");
        JS_FreeCString(ctx, message);
        JS_FreeValue(ctx, exception);
        Require(false, "script evaluation result");
    }
    JS_FreeValue(ctx, value);
    if (expect_exception) JS_FreeValue(ctx, JS_GetException(ctx));
}

static int Interrupt(JSRuntime*, void* opaque) {
    return ++*static_cast<int*>(opaque) > 10;
}

int main(int argc, char** argv) {
    // 不解引用合成地址；直接检查不同 top byte 及高地址位的完整往返。
    for (uint64_t tag : {UINT64_C(0x00), UINT64_C(0x01), UINT64_C(0xab), UINT64_C(0xb4), UINT64_C(0xff)}) {
        for (uint64_t address : {UINT64_C(0x70da977690), UINT64_C(0x008070da977690)}) {
            uintptr_t bits = (tag << 56) | address;
            void* pointer = reinterpret_cast<void*>(bits);
            for (int type : {JS_TAG_OBJECT, JS_TAG_STRING, JS_TAG_BIG_INT}) {
                JSValue value = JS_MKPTR(type, pointer);
                Require(JS_VALUE_GET_TAG(value) == type, "JS type tag round trip");
                Require(reinterpret_cast<uintptr_t>(JS_VALUE_GET_PTR(value)) == bits, "heap pointer tag round trip");
            }
        }
    }
    JSRuntime* rt = JS_NewRuntime();
    Require(rt != nullptr, "create runtime");
    JSContext* ctx = JS_NewContext(rt);
    Require(ctx != nullptr, "create context");
    if (argc == 2) {
        std::ifstream input(argv[1]);
        Require(input.good(), "open production compatibility script");
        std::string script((std::istreambuf_iterator<char>(input)), {});
        Eval(ctx, script.c_str());
        Eval(ctx, "localStorage.setItem('测试', 'ok'); if(localStorage.getItem('测试') !== 'ok') throw Error('storage');");
    }
    Eval(ctx, "if (JSON.stringify({a:'中文',b:1.25}) !== '{\"a\":\"中文\",\"b\":1.25}') throw Error('json');"
              "if (String(2n ** 100n) !== '1267650600228229401496703205376') throw Error('bigint');"
              "if (!Number.isNaN(NaN) || 1/(-0) !== -Infinity) throw Error('number');"
              "for(let i=0;i<2000;i++){ let x={text:'abcdef'.repeat(40),list:[i,{n:i+1}]}; JSON.stringify(x); }"
              "globalThis.promiseResult=0; Promise.resolve(42).then(x=>promiseResult=x);");
    JSContext* job_ctx = nullptr;
    while (JS_IsJobPending(rt)) Require(JS_ExecutePendingJob(rt, &job_ctx) >= 0, "promise job");
    Eval(ctx, "if(promiseResult!==42) throw Error('promise');");
    Eval(ctx, "throw new Error('expected');", true);
    JS_RunGC(rt);
    JS_SetMemoryLimit(rt, 512 * 1024);
    Eval(ctx, "new ArrayBuffer(4 * 1024 * 1024);", true);
    JS_SetMemoryLimit(rt, static_cast<size_t>(-1));
    int polls = 0;
    JS_SetInterruptHandler(rt, Interrupt, &polls);
    Eval(ctx, "while(true) {}", true);
    JS_SetInterruptHandler(rt, nullptr, nullptr);
    Eval(ctx, "if(6*7!==42) throw Error('recovery');");
    JS_FreeContext(ctx);
    JS_FreeRuntime(rt);
    if (argc == 2) std::puts("PASS: production compatibility script and storage");
    std::puts("PASS: full pointer tags, JSON, BigInt, GC, promise, OOM, interrupt and recovery");
}
