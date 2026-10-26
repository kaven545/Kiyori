// 真实文本与条件、显式mock DLA的高分辨率串行链验证，不生成模型图片。
#include "harem_generation_pipeline.h"
#include "performance_counters.h"
#include <MNN/expr/ExecutorScope.hpp>
#include <cstring>
#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("high resolution probe failed"); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t maximum) {
    std::ifstream input(path, std::ios::binary | std::ios::ate); auto bytes = input.tellg();
    check(input.good() && bytes > 0 && static_cast<size_t>(bytes) <= maximum * sizeof(T) && bytes % sizeof(T) == 0);
    std::vector<T> result(static_cast<size_t>(bytes) / sizeof(T)); input.seekg(0);
    input.read(reinterpret_cast<char*>(result.data()), bytes); check(input.good()); return result;
}
struct Trace {
    std::filesystem::path root;
    size_t patches = 0, computes = 0, vaes = 0, denoiseGraphs;
    size_t (*copyVae)(void*, size_t);
    PerformanceCounters* counters;
    static void input(uint8_t branch, size_t index, const void* data, size_t bytes, void* opaque) {
        auto& trace = *static_cast<Trace*>(opaque);
        if (branch == 10 && index == 0) {
            const auto expected = read<uint8_t>(trace.root / ("expected-patch-" + std::to_string(trace.patches++) + ".i16"), 4032 * 68 * 2);
            check(bytes == expected.size() && std::memcmp(data, expected.data(), bytes) == 0);
        }
    }
    static void compute(void* opaque) {
        auto& trace = *static_cast<Trace*>(opaque);
        if (++trace.computes <= trace.denoiseGraphs) return;
        check((*trace.counters)[static_cast<size_t>(PerformanceMetric::Release)].calls == 4);
        const auto expected = read<uint8_t>(trace.root / ("expected-vae-" + std::to_string(trace.vaes++) + ".i16"), 258048 * 2);
        std::vector<uint8_t> bound(expected.size());
        check(trace.copyVae(bound.data(), bound.size()) == bound.size() && bound == expected);
    }
};
}  // namespace
int main(int argc, char** argv) {
    try {
        check(argc == 5); const std::filesystem::path root(argv[3]); const std::string mode(argv[4]);
        auto grid = read<uint32_t>(root / "grid.u32", 4); check(grid.size() == 4);
        HaremAssets assets(argv[2], 144, 112, grid[2]);
        HaremHighResolutionRequest request;
        request.composition.qwenIds = {151935}; request.composition.t5Ids = {1}; request.composition.t5Weights = {1};
        request.composition.steps = grid[2]; request.plan = bestHaremTiles(grid[0], grid[1]); request.firstRefinementStep = grid[3];
        request.composition.noise = read<float>(root / "base-noise.f32", 258048);
        request.refinementNoise = read<float>(root / "noise.f32", 16 * 512 * 512);
        const size_t graphs = grid[2] * 4 + (grid[2] - grid[3]) * request.plan.tiles.size() * 4;
        void* controls = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL); check(controls != nullptr);
        auto live = reinterpret_cast<int (*)(int)>(dlsym(controls, "animaFakeLive"));
        auto copyVae = reinterpret_cast<size_t (*)(void*, size_t)>(dlsym(controls, "animaFakeVaeInput"));
        auto input = reinterpret_cast<void (*)(void (*)(uint8_t, size_t, const void*, size_t, void*), void*)>(dlsym(controls, "animaFakeInputHook"));
        auto compute = reinterpret_cast<void (*)(void (*)(void*), void*)>(dlsym(controls, "animaFakeComputeHook"));
        auto fault = reinterpret_cast<void (*)(int)>(dlsym(controls, "animaFakeFault"));
        check(live && copyVae && input && compute && fault);
        PerformanceCounters counters{}; Trace trace{root, 0, 0, 0, graphs, copyVae, &counters};
        std::atomic_bool cancel{mode == "pre"};
        const auto previous = MNN::Express::ExecutorScope::Current();
        if (mode == "normal") { input(Trace::input, &trace); compute(Trace::compute, &trace); }
        size_t diffusionEvents = 0, vaeEvents = 0, rejected = 0;
        if (mode == "reject") {
            for (size_t i = 0; i < 7; ++i) {
                auto bad = request;
                if (i == 0) bad.firstRefinementStep = 0;
                if (i == 1) bad.firstRefinementStep = grid[2];
                if (i == 2) bad.refinementNoise.pop_back();
                if (i == 3) bad.refinementNoise[0] = std::numeric_limits<float>::infinity();
                if (i == 4) bad.plan.tiles.back().left += 2;
                if (i == 5) bad.composition.height = 128;
                if (i == 6) bad.plan = bestHaremTiles(144, 112);
                try { generateHaremHighResolutionImage(assets, bad, argv[1], cancel); }
                catch (const std::exception&) { ++rejected; }
            }
            check(rejected == 7);
        } else {
            std::optional<HaremImageGeneration> result; bool exception = false;
            {
                PerformanceSession session(counters);
                try {
                    result = generateHaremHighResolutionImage(assets, request, argv[1], cancel,
                        [&](GenerationPhase phase, size_t done, size_t total) {
                            if (phase == GenerationPhase::Diffusion) {
                                check(done == diffusionEvents++ && total == graphs);
                                if (done == grid[2] * 4 + 1) {
                                    if (mode == "refine") cancel = true;
                                    if (mode == "throw") throw std::runtime_error("observer");
                                    if (mode == "fault") fault(8);
                                }
                            }
                            if (phase == GenerationPhase::Vae) {
                                check(done == vaeEvents++ && total == request.plan.tiles.size());
                                if ((mode == "vae0" && done == 0) || (mode == "vae1" && done == 1)) cancel = true;
                            }
                        });
                } catch (const std::exception&) { exception = true; }
            }
            check(exception == (mode == "throw" || mode == "fault"));
            if (mode == "normal") {
                check(result && result->width == grid[1] * 8 && result->height == grid[0] * 8 &&
                      trace.patches == graphs / 4 && trace.vaes == request.plan.tiles.size() &&
                      trace.computes == graphs + request.plan.tiles.size());
                for (const auto metric : {PerformanceMetric::Restore, PerformanceMetric::Release})
                    check(counters[static_cast<size_t>(metric)].calls == 5);
                check(counters[static_cast<size_t>(PerformanceMetric::Compute)].calls == trace.computes);
                check(!std::filesystem::exists(root / "decoded.rgb"));
                std::ofstream output(root / "decoded.rgb", std::ios::binary);
                output.write(reinterpret_cast<const char*>(result->rgb.data()), result->rgb.size()); output.close(); check(output.good());
            } else check(!result);
        }
        input(nullptr, nullptr); compute(nullptr, nullptr); fault(0);
        check(!live(0) && !live(1) && !live(2) && previous == MNN::Express::ExecutorScope::Current());
        dlclose(controls);
        std::cout << "{\"verified\":true,\"mode\":\"" << mode << "\",\"rejected\":" << rejected << ",\"device_executed\":false}\n";
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
