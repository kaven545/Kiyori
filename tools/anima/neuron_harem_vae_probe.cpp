#include "neuron_harem_vae.h"
#include "performance_counters.h"

#include <dlfcn.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("Harem NPU VAE probe failed"); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t count) {
    std::ifstream file(path, std::ios::binary);
    std::vector<T> result(count);
    file.read(reinterpret_cast<char*>(result.data()), count * sizeof(T));
    check(file.good() && file.peek() == std::char_traits<char>::eof());
    return result;
}
template<class T> void write(const std::filesystem::path& path, const std::vector<T>& values) {
    check(!std::filesystem::exists(path));
    std::ofstream file(path, std::ios::binary);
    file.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(T));
    file.close();
    check(file.good());
}
}  // namespace

int main(int argc, char** argv) {
    try {
        check(argc == 3);
        const std::filesystem::path directory(argv[2]);
        const auto grid = read<uint32_t>(directory / "grid.u32", 2);
        const auto scales = read<float>(directory / "scales.f32", 5);
        const size_t h = grid[0], w = grid[1];
        check(h <= 168 && w <= 168 && h * w == 16128);
        const auto latent = read<float>(directory / "latent.f32", h * w * 16);
        HaremVaeConfig config{h, w, scales[3], scales[4], 8};
        void* controls = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        check(controls != nullptr);
        auto fault = reinterpret_cast<void (*)(int)>(dlsym(controls, "animaFakeFault"));
        auto live = reinterpret_cast<int (*)(int)>(dlsym(controls, "animaFakeLive"));
        auto calls = reinterpret_cast<int (*)()>(dlsym(controls, "animaFakeCalls"));
        auto copied = reinterpret_cast<size_t (*)(void*, size_t)>(dlsym(controls, "animaFakeVaeInput"));
        auto hook = reinterpret_cast<void (*)(void (*)(void*), void*)>(dlsym(controls, "animaFakeComputeHook"));
        check(fault && live && calls && copied && hook);
        auto clear = [&] { check(live(0) == 0 && live(1) == 0 && live(2) == 0); };
        size_t loads = 0, accepted = 0, rejected = 0, cancelled = 0;
        HaremVaeLoader loader = [&] {
            ++loads;
            return std::make_shared<const std::vector<uint8_t>>(
                std::vector<uint8_t>{'A', 'N', 'I', 'M', 14, static_cast<uint8_t>(h), static_cast<uint8_t>(w), 0});
        };
        std::atomic_bool cancel{false};
        PerformanceCounters counters{};
        {
            PerformanceSession session(counters);
            NeuronRuntime runtime(argv[1]);
            NeuronHaremVae decoder(runtime, config, loader);
            auto first = decoder.decode(latent, cancel);
            auto second = decoder.decode(latent, cancel);
            check(first && second && *first == *second && first->size() == h * w * 64 * 3);
            check(loads == 1 && live(0) == 1 && live(1) == 1 && live(2) == 0);
            write(directory / "decoded.rgb", *first);
            std::vector<uint8_t> input(h * w * 16 * 2);
            check(copied(input.data(), input.size()) == input.size());
            write(directory / "bound-input.i16", input);
            ++accepted;
        }
        clear();
        check(counters[static_cast<size_t>(PerformanceMetric::Restore)].calls == 1
                && counters[static_cast<size_t>(PerformanceMetric::Compute)].calls == 2
                && counters[static_cast<size_t>(PerformanceMetric::GraphBoundary)].calls == 2
                && counters[static_cast<size_t>(PerformanceMetric::Release)].calls == 1
                && counters[static_cast<size_t>(PerformanceMetric::VaeLoad)].calls == 1
                && counters[static_cast<size_t>(PerformanceMetric::VaeCompute)].calls == 2
                && counters[static_cast<size_t>(PerformanceMetric::GraphCacheHit)].calls == 1);
        for (int mode : {24, 25}) {
            fault(mode);
            {
                NeuronRuntime runtime(argv[1]);
                NeuronHaremVae decoder(runtime, config, loader);
                check(decoder.decode(latent, cancel).has_value());
                ++accepted;
            }
            clear();
        }
        fault(0);
        auto rejects = [&](auto operation) {
            try { operation(); } catch (const std::runtime_error&) { ++rejected; return; }
            throw std::runtime_error("invalid Harem VAE call accepted");
        };
        for (size_t kind = 0; kind < 8; ++kind) {
            auto bad = config;
            if (kind == 0) bad.height = 128;
            if (kind == 1) bad.inputScale = 0;
            if (kind == 2) bad.outputScale = 0;
            if (kind == 3) bad.inputScale = std::numeric_limits<float>::quiet_NaN();
            if (kind == 4) bad.outputScale = std::numeric_limits<float>::infinity();
            if (kind == 5) bad.sourceByteLimit = 0;
            if (kind == 6) bad.sourceByteLimit = 64 * 1024 * 1024 + 1;
            rejects([&] { NeuronRuntime runtime(argv[1]); NeuronHaremVae decoder(runtime, bad, kind == 7 ? HaremVaeLoader{} : loader); });
            clear();
        }
        for (size_t kind = 0; kind < 3; ++kind) {
            auto bad = latent;
            if (kind == 0) bad.pop_back();
            if (kind == 1) bad.back() = std::numeric_limits<float>::quiet_NaN();
            if (kind == 2) bad.back() = std::numeric_limits<float>::infinity();
            const auto old = loads;
            {
                NeuronRuntime runtime(argv[1]);
                NeuronHaremVae decoder(runtime, config, loader);
                rejects([&] { decoder.decode(bad, cancel); });
                rejects([&] { decoder.decode(latent, cancel); });
            }
            check(loads == old);
            clear();
        }
        for (size_t kind = 0; kind < 3; ++kind) {
            auto limited = config;
            if (kind == 2) limited.sourceByteLimit = 7;
            HaremVaeLoader source = kind == 2 ? loader : HaremVaeLoader([&] {
                ++loads;
                return kind == 0 ? std::shared_ptr<const std::vector<uint8_t>>{}
                                 : std::make_shared<const std::vector<uint8_t>>();
            });
            {
                NeuronRuntime runtime(argv[1]);
                NeuronHaremVae decoder(runtime, limited, source);
                rejects([&] { decoder.decode(latent, cancel); });
                const auto old = loads;
                rejects([&] { decoder.decode(latent, cancel); });
                check(loads == old);
            }
            clear();
        }
        for (int mode : {3, 4, 5, 6, 7, 8, 12, 20, 21, 22, 23}) {
            fault(mode);
            {
                NeuronRuntime runtime(argv[1]);
                NeuronHaremVae decoder(runtime, config, loader);
                rejects([&] { decoder.decode(latent, cancel); });
                const auto old = loads;
                rejects([&] { decoder.decode(latent, cancel); });
                check(loads == old && live(2) == 0);
            }
            clear();
        }
        fault(0);
        {
            NeuronRuntime runtime(argv[1]);
            NeuronHaremVae decoder(runtime, config, loader);
            cancel.store(true);
            const auto old = loads;
            check(!decoder.decode(latent, cancel) && loads == old);
            ++cancelled;
        }
        clear();
        cancel.store(false);
        {
            NeuronRuntime runtime(argv[1]);
            NeuronHaremVae decoder(runtime, config, [&] { auto source = loader(); cancel.store(true); return source; });
            check(!decoder.decode(latent, cancel));
            clear();  // 文件读取后取消，不恢复图。
            ++cancelled;
        }
        cancel.store(false);
        {
            NeuronRuntime runtime(argv[1]);
            NeuronHaremVae decoder(runtime, config, loader);
            hook([](void* context) { static_cast<std::atomic_bool*>(context)->store(true); }, &cancel);
            auto value = decoder.decode(latent, cancel);
            hook(nullptr, nullptr);
            check(!value && live(2) == 0);
            const auto old = calls();
            check(!decoder.decode(latent, cancel) && calls() == old);
            ++cancelled;
        }
        clear();
        dlclose(controls);
        std::ofstream report(directory / "vae-report.json");
        report << "{\"valid_cases\":" << accepted << ",\"failures_rejected\":" << rejected
               << ",\"cancelled_without_rgb\":" << cancelled << ",\"mock_runtime\":true,\"device_executed\":false}\n";
        report.close();
        check(report.good());
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
