// 真实文本/条件资产与显式mock图的全链验证；输出不是模型生成的图片。
#include "harem_generation_pipeline.h"
#include "performance_counters.h"

#include <MNN/expr/ExecutorScope.hpp>
#include <algorithm>
#include <cstring>
#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <unistd.h>

namespace {
using namespace kiyori::anima;
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t maximum) {
    std::ifstream input(path, std::ios::binary | std::ios::ate);
    const auto bytes = input.tellg();
    require(input.good() && bytes > 0 && static_cast<size_t>(bytes) <= maximum * sizeof(T) && bytes % sizeof(T) == 0,
            "pipeline fixture extent invalid");
    std::vector<T> result(static_cast<size_t>(bytes) / sizeof(T)); input.seekg(0);
    require(static_cast<bool>(input.read(reinterpret_cast<char*>(result.data()), bytes)), "pipeline fixture read failed");
    return result;
}
void write(const std::filesystem::path& path, const void* data, size_t bytes) {
    require(!std::filesystem::exists(path), "pipeline result already exists");
    std::ofstream output(path, std::ios::binary);
    output.write(static_cast<const char*>(data), bytes); output.close();
    require(output.good(), "pipeline result write failed");
}
template<class F> void reject(F action, size_t& count) {
    const auto previous = MNN::Express::ExecutorScope::Current();
    try { action(); } catch (const std::exception&) {
        require(previous == MNN::Express::ExecutorScope::Current(), "pipeline exception changed caller executor");
        ++count; return;
    }
    throw std::runtime_error("invalid pipeline request accepted");
}
struct Temporary {
    std::filesystem::path root;
    Temporary() {
        char name[] = "/tmp/kiyori-harem-pipeline-XXXXXX";
        const auto path = ::mkdtemp(name); require(path != nullptr, "pipeline temporary root failed"); root = path;
    }
    ~Temporary() { std::error_code error; std::filesystem::remove_all(root, error); }
};
void assetTests(const std::filesystem::path& source, const HaremAssets& assets, size_t& rejected) {
    for (const std::string& root : {std::string{}, std::string("relative"), std::string("x\0y", 3), std::string(4097, 'x')})
        reject([&] { HaremAssets bad(root, 144, 112, 8); }, rejected);
    reject([&] { HaremAssets bad(source.string(), 128, 128, 8); }, rejected);
    reject([&] { HaremAssets bad(source.string(), 144, 112, 10); }, rejected);
    reject([&] { assets.denoiseSource(4); }, rejected);
    Temporary temporary;
    const auto link = temporary.root / "linked-root";
    std::filesystem::create_directory_symlink(source, link);
    reject([&] { HaremAssets bad(link.string(), 144, 112, 8); }, rejected);
    constexpr const char* Stubs[]{"dva1_w8_w16L4032s4", "dva2_w8_w16L4032s4", "dva3_w8_w16L4032s4",
                               "ditc1c_w8_w16L4032s4", "vaedec_144x112"};
    for (size_t mode = 0; mode < 9; ++mode) {
        const auto root = temporary.root / std::to_string(mode);
        std::filesystem::create_directories(root / "aot/stub");
        for (const auto* name : Stubs) {
            const auto relative = std::filesystem::path("aot/stub") / (std::string(name) + ".npug");
            std::filesystem::copy_file(source / relative, root / relative);
        }
        const auto first = root / "aot/stub/dva1_w8_w16L4032s4.npug";
        if (mode == 0) std::filesystem::remove(first);
        if (mode == 1) std::filesystem::resize_file(first, 10);
        if (mode == 2) { std::filesystem::remove(first); std::filesystem::create_symlink(source / "aot/stub/dva1_w8_w16L4032s4.npug", first); }
        if (mode == 3) {
            std::filesystem::rename(root / "aot/stub", root / "original-stubs");
            std::filesystem::create_directory_symlink(root / "original-stubs", root / "aot/stub");
        }
        if (mode == 4) std::filesystem::resize_file(root / "aot/stub/vaedec_144x112.npug", 10);
        if (mode >= 5) {
            const auto relative = mode == 5 ? "aot/mt6991/dva1_w8_w16L4032s4.dla" : mode == 6 ? "models/miaomiao8/text.bin" :
                                  mode == 7 ? "models/miaomiao8/rope_72x56.bin" : "models/miaomiao8/modsq16s4_4032_8.bin";
            const auto path = root / relative;
            std::filesystem::create_directories(path.parent_path());
            const uint8_t value = 0; write(path, &value, 1);
        }
        reject([&] {
            HaremAssets bad(root.string(), 144, 112, 8);
            if (mode == 5) bad.denoiseSource(0);
            if (mode == 6) bad.textWeights();
            if (mode == 7) bad.positions();
            if (mode == 8) bad.modulations();
        }, rejected);
    }
}
struct Trace {
    std::filesystem::path output;
    const HaremModulations* modulations;
    const HaremPositions* positions;
    std::vector<uint8_t> context;
    size_t graph = 0, step = 0;
    static void input(uint8_t branch, size_t index, const void* data, size_t bytes, void* opaque) {
        auto& self = *static_cast<Trace*>(opaque);
        require(branch == self.graph + 10, "pipeline graph order mismatch");
        const auto inputs = self.modulations->graph(self.step, self.graph);
        if (index == 0) {
            if (self.graph == 0) write(self.output / ("patch-" + std::to_string(self.step) + ".i16"), data, bytes);
            else {
                const auto* values = static_cast<const uint8_t*>(data);
                require(std::all_of(values, values + bytes, [&](auto value) { return value == branch - 1; }),
                        "pipeline bridge bytes changed");
            }
        } else if (index == 1) {
            if (self.context.empty()) {
                const auto* values = static_cast<const uint8_t*>(data);
                self.context.assign(values, values + bytes);
                write(self.output / "condition.i16", data, bytes);
            } else require(self.context.size() == bytes && !std::memcmp(self.context.data(), data, bytes), "pipeline context changed");
        } else if (index == 2) {
            const auto* values = static_cast<const uint8_t*>(data);
            require(std::all_of(values, values + bytes, [](auto value) { return value == 0; }), "pipeline auxiliary is not zero");
        } else if (index < inputs.size() + 3) {
            const auto expected = inputs[index - 3];
            require(expected.size == bytes && !std::memcmp(expected.data, data, bytes), "pipeline AMOD binding changed");
        } else {
            const auto& expected = index == inputs.size() + 3 ? self.positions->cosine : self.positions->sine;
            require(expected.size() * 2 == bytes && !std::memcmp(expected.data(), data, bytes), "pipeline RoPE binding changed");
            if (index == inputs.size() + 4) { if (++self.graph == 4) { self.graph = 0; ++self.step; } }
        }
    }
};
}  // namespace

int main(int argc, char** argv) {
    try {
        require(argc == 5, "expected mock, asset root, fixture and mode");
        const std::filesystem::path directory(argv[3]);
        const std::string mode(argv[4]);
        void* controls = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        require(controls != nullptr, "pipeline mock open failed");
        const auto live = reinterpret_cast<int (*)(int)>(dlsym(controls, "animaFakeLive"));
        const auto fault = reinterpret_cast<void (*)(int)>(dlsym(controls, "animaFakeFault"));
        const auto copyVae = reinterpret_cast<size_t (*)(void*, size_t)>(dlsym(controls, "animaFakeVaeInput"));
        const auto inputHook = reinterpret_cast<void (*)(void (*)(uint8_t, size_t, const void*, size_t, void*), void*)>(dlsym(controls, "animaFakeInputHook"));
        require(live && fault && copyVae && inputHook, "pipeline mock controls missing");
        auto clear = [&] { require(!live(0) && !live(1) && !live(2), "pipeline leaked driver handles"); };
        const auto config = read<uint32_t>(directory / "grid.u32", 3);
        require(config.size() == 3, "pipeline fixture grid missing");
        HaremAssets assets(argv[2], config[0], config[1], config[2]);
        HaremGenerationRequest request;
        request.height = config[0]; request.width = config[1]; request.steps = config[2];
        request.noise = read<float>(directory / "noise.f32", 258048);
        request.qwenIds = read<uint32_t>(directory / "qwen.ids", 512);
        request.t5Ids = read<uint32_t>(directory / "t5.ids", 256);
        request.t5Weights = read<float>(directory / "weights.f32", 256);
        std::atomic_bool cancel{mode == "pre"};
        const auto previous = MNN::Express::ExecutorScope::Current();
        if (mode == "reject") {
            size_t rejected = 0;
            for (size_t i = 0; i < 23; ++i) {
                auto bad = request;
                if (i == 0) bad.height = 128;
                if (i == 1) bad.width = SIZE_MAX;
                if (i == 2) bad.steps = 10;
                if (i == 3) bad.steps = 12;
                if (i == 4) bad.threads = 0;
                if (i == 5) bad.threads = 9;
                if (i == 6) bad.noise.pop_back();
                if (i == 7) bad.noise[0] = std::numeric_limits<float>::quiet_NaN();
                if (i == 8) bad.noise[0] = std::numeric_limits<float>::infinity();
                if (i == 9) bad.qwenIds.clear();
                if (i == 10) bad.qwenIds.resize(513);
                if (i == 11) bad.qwenIds[0] = 151643;
                if (i == 12) bad.qwenIds[0] = 151936;
                if (i == 13) bad.t5Ids.clear();
                if (i == 14) bad.t5Ids.resize(257);
                if (i == 15) bad.t5Ids[0] = 32128;
                if (i == 16) bad.t5Weights.pop_back();
                if (i == 17) bad.t5Weights[0] = std::numeric_limits<float>::infinity();
                if (i == 18) bad.t5Weights[0] = std::numeric_limits<float>::quiet_NaN();
                if (i == 19) bad.t5Ids.back() = 0;
                if (i == 20) bad.t5Weights.back() = .5F;
                if (i == 21) { bad.height = 112; bad.width = 144; }
                if (i == 22) bad.qwenIds[0] = UINT32_MAX;
                reject([&] { generateHaremImage(assets, bad, argv[1], cancel); }, rejected);
            }
            reject([&] { generateHaremImage(assets, request, "/missing/adapter.so", cancel); }, rejected);
            assetTests(std::filesystem::path(argv[2]), assets, rejected);
            clear(); dlclose(controls);
            std::cout << "{\"rejected\":" << rejected << ",\"partial_output\":false}\n"; return 0;
        }
        require(mode == "normal" || mode == "pre" || mode == "t0" || mode == "t1" || mode == "t28" ||
                mode == "a0" || mode == "a1" || mode == "a7" || mode == "d0" || mode == "d1" || mode == "d4" ||
                mode == "dlast" || mode == "v0" || mode == "v1" || mode == "tthrow" || mode == "dthrow" ||
                mode == "vthrow" || mode == "dfault" || mode == "vfault", "pipeline mode invalid");
        auto modulations = assets.modulations();
        auto positions = assets.positions();
        Trace trace{directory, modulations.get(), &positions, {}, 0, 0};
        if (mode == "normal") inputHook(Trace::input, &trace);
        std::vector<std::array<size_t, 3>> progress;
        bool threw = false, vaeEntered = false;
        PerformanceCounters counters{};
        std::optional<HaremImageGeneration> result;
        try {
            PerformanceSession session(counters);
            result = generateHaremImage(assets, request, argv[1], cancel, [&](GenerationPhase phase, size_t done, size_t total) {
                progress.push_back({static_cast<size_t>(phase), done, total});
                if (phase == GenerationPhase::Vae && done == 0) { clear(); vaeEntered = true; }
                if ((phase == GenerationPhase::TextEncoder && ((mode == "t0" && done == 0) || (mode == "t1" && done == 1) || (mode == "t28" && done == 28))) ||
                    (phase == GenerationPhase::Adapter && ((mode == "a0" && done == 0) || (mode == "a1" && done == 1) || (mode == "a7" && done == 7))) ||
                    (phase == GenerationPhase::Diffusion && ((mode == "d0" && done == 0) || (mode == "d1" && done == 1) || (mode == "d4" && done == 4) || (mode == "dlast" && done == total))) ||
                    (phase == GenerationPhase::Vae && ((mode == "v0" && done == 0) || (mode == "v1" && done == 1)))) cancel.store(true);
                if ((mode == "tthrow" && phase == GenerationPhase::TextEncoder && done == 1) ||
                    (mode == "dthrow" && phase == GenerationPhase::Diffusion && done == 1) ||
                    (mode == "vthrow" && phase == GenerationPhase::Vae && done == 1)) throw std::runtime_error("test observer");
                if (mode == "dfault" && phase == GenerationPhase::Diffusion && done == 0) fault(3);
                if (mode == "vfault" && phase == GenerationPhase::Vae && done == 0) fault(8);
            });
        } catch (const std::runtime_error&) { if (mode == "normal") throw; threw = true; }
        inputHook(nullptr, nullptr); fault(0); clear();
        require(previous == MNN::Express::ExecutorScope::Current(), "pipeline changed caller executor");
        if (mode != "normal") {
            const bool expectedThrow = mode == "tthrow" || mode == "dthrow" || mode == "vthrow" || mode == "dfault" || mode == "vfault";
            require(!result && threw == expectedThrow && (cancel.load() || expectedThrow), "pipeline failure published output");
            std::cout << "{\"cancelled\":" << (cancel.load() ? "true" : "false") << ",\"exception\":" << (threw ? "true" : "false")
                      << ",\"partial_output\":false,\"caller_executor_restored\":true}\n";
        } else {
            require(!threw && result && vaeEntered && trace.step == request.steps && trace.graph == 0 &&
                    result->height == request.height * 8 && result->width == request.width * 8 &&
                    result->rgb.size() == 1032192 * 3 && result->neuron.major == 8 && result->devices == std::vector<std::string>{"FAKE-MDLA"},
                    "pipeline full result mismatch");
            require(counters[static_cast<size_t>(PerformanceMetric::Restore)].calls == 5 &&
                    counters[static_cast<size_t>(PerformanceMetric::Release)].calls == 5 &&
                    counters[static_cast<size_t>(PerformanceMetric::Compute)].calls == request.steps * 4 + 1 &&
                    counters[static_cast<size_t>(PerformanceMetric::GraphCacheHit)].calls == (request.steps - 1) * 4,
                    "pipeline graph cache counters mismatch");
            std::vector<uint8_t> bound(258048 * 2);
            require(copyVae(bound.data(), bound.size()) == bound.size(), "pipeline VAE input capture failed");
            write(directory / "vae-input.i16", bound.data(), bound.size());
            write(directory / "mock.rgb", result->rgb.data(), result->rgb.size());
            std::ofstream out(directory / "execution.json");
            out << "{\"mock_runtime\":true,\"device_executed\":false,\"width\":" << result->width << ",\"height\":" << result->height
                << ",\"restores\":5,\"releases\":5,\"compute_calls\":" << request.steps * 4 + 1
                << ",\"dit_released_before_vae\":true,\"caller_executor_restored\":true,\"progress\":[";
            for (size_t i = 0; i < progress.size(); ++i) {
                if (i) out << ',';
                out << '[' << progress[i][0] << ',' << progress[i][1] << ',' << progress[i][2] << ']';
            }
            out << "]}\n"; out.close(); require(out.good(), "pipeline report write failed");
        }
        dlclose(controls); return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
