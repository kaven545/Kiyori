#include "neuron_harem_backend.h"
#include "performance_counters.h"

#include <dlfcn.h>
#include <array>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("Harem backend test failed"); }
std::vector<size_t> sizes(size_t graph) {
    std::vector<size_t> values{4032 * (graph == 0 ? 68u : 2048u) * 2, 256 * 1024 * 2, 512};
    values.insert(values.end(), graph == 3 ? 65 : 63, 4096);
    values.insert(values.end(), 2, 4032 * 128 * 2);
    return values;
}
}  // namespace

int main(int argc, char** argv) {
    try {
        check(argc == 3);
        void* controls = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        check(controls != nullptr);
        auto fault = reinterpret_cast<void (*)(int)>(dlsym(controls, "animaFakeFault"));
        auto live = reinterpret_cast<int (*)(int)>(dlsym(controls, "animaFakeLive"));
        check(fault && live);
        auto clear = [&] { check(!live(0) && !live(1) && !live(2)); };
        std::array<size_t, 4> loads{};
        HaremGraphLoader loader = [&](size_t graph) {
            ++loads.at(graph);
            return std::make_shared<const std::vector<uint8_t>>(
                std::vector<uint8_t>{'A', 'N', 'I', 'M', static_cast<uint8_t>(10 + graph), 0, 0, 0});
        };
        std::vector<uint8_t> primary(4032 * 2048 * 2), condition(256 * 1024 * 2), aux(512),
                             mods(4096), rope(4032 * 128 * 2), output(4032 * 2048 * 2);
        auto inputs = [&](size_t graph) {
            auto expected = sizes(graph);
            std::vector<NeuronInputBytes> values{{primary.data(), expected[0]}, {condition.data(), expected[1]}, {aux.data(), expected[2]}};
            for (size_t index = 3; index < expected.size(); ++index)
                values.push_back({index < expected.size() - 2 ? mods.data() : rope.data(), expected[index]});
            return values;
        };
        auto out = [&](size_t graph) { return NeuronOutputBytes{output.data(), 4032 * (graph == 3 ? 64u : 2048u) * 2}; };
        size_t accepted = 0, rejected = 0;
        PerformanceCounters counters{};
        {
            PerformanceSession session(counters);
            NeuronRuntime runtime(argv[1]);
            NeuronHaremBackend backend(runtime, loader, 32);
            for (size_t iteration = 0; iteration < 3; ++iteration) {
                for (size_t graph = 0; graph < 4; ++graph) {
                    backend.execute(graph, inputs(graph), out(graph));
                    check(output.front() == graph + 10 && output[out(graph).size - 1] == graph + 10);
                    check(live(0) == static_cast<int>(iteration ? 4 : graph + 1) && live(2) == 0);
                }
            }
            check(loads == std::array<size_t, 4>{1, 1, 1, 1});
            ++accepted;
        }
        clear();
        for (size_t graph = 0; graph < 4; ++graph)
            check(counters[static_cast<size_t>(PerformanceMetric::DitGraph0) + graph].calls == 3);
        // 复现真实日志：末图PaddedSize膨胀4032倍，外部逻辑输出仍由setOutput长度检查。
        fault(26);
        {
            NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, loader, 32);
            backend.execute(3, inputs(3), out(3)); ++accepted;
        }
        fault(0); clear();
        check(counters[static_cast<size_t>(PerformanceMetric::Restore)].calls == 4
                && counters[static_cast<size_t>(PerformanceMetric::Compute)].calls == 12
                && counters[static_cast<size_t>(PerformanceMetric::GraphBoundary)].calls == 12
                && counters[static_cast<size_t>(PerformanceMetric::Release)].calls == 4
                && counters[static_cast<size_t>(PerformanceMetric::GraphCacheHit)].calls == 8);
        auto rejects = [&](auto operation) {
            try { operation(); } catch (const std::runtime_error&) { ++rejected; return; }
            throw std::runtime_error("invalid Harem backend call accepted");
        };
        for (int mode : {27, 28, 29, 30}) {
            fault(mode);
            rejects([&] { NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, loader, 32);
                backend.execute(3, inputs(3), out(3)); });
            clear();
        }
        fault(0);
        for (size_t limit : {0ULL, 2ULL * 1024 * 1024 * 1024 + 1}) {
            rejects([&] { NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, loader, limit); });
            clear();
        }
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronHaremBackend backend(runtime, HaremGraphLoader{}, 32); });
        clear();
        for (int mode : {0, 3, 4, 5, 6, 7, 8, 12, 20, 21, 22, 23}) {
            fault(mode);
            {
                NeuronRuntime runtime(argv[1]);
                NeuronHaremBackend backend(runtime, loader, mode == 0 ? 7 : 32);
                rejects([&] { backend.execute(0, inputs(0), out(0)); });
                const auto old = loads;
                rejects([&] { backend.execute(0, inputs(0), out(0)); });
                check(loads == old);  // 失败后不能自动重试或重新读取。
            }
            clear();
        }
        fault(0);
        for (size_t kind = 0; kind < 6; ++kind) {
            NeuronRuntime runtime(argv[1]);
            NeuronHaremBackend backend(runtime, loader, 32);
            auto values = inputs(0);
            auto target = out(0);
            if (kind == 0) values.pop_back();
            if (kind == 1) values[1].size -= 2;
            if (kind == 2) values[0].data = nullptr;
            if (kind == 3) target.size -= 2;
            if (kind == 4) target.data = nullptr;
            rejects([&] { backend.execute(kind == 5 ? 4 : 0, values, target); });
            clear();
        }
        {
            NeuronRuntime runtime(argv[1]);
            NeuronHaremBackend backend(runtime, loader, 31);
            for (size_t graph = 0; graph < 3; ++graph) backend.execute(graph, inputs(graph), out(graph));
            rejects([&] { backend.execute(3, inputs(3), out(3)); });
            check(live(0) == 3 && live(2) == 0);
        }
        clear();
        {
            NeuronRuntime runtime(argv[1]);
            NeuronHaremBackend backend(runtime, [](size_t) { return std::shared_ptr<const std::vector<uint8_t>>{}; }, 32);
            rejects([&] { backend.execute(0, inputs(0), out(0)); });
        }
        clear();
        dlclose(controls);
        std::ofstream report(argv[2]);
        report << "{\"valid_cases\":" << accepted << ",\"failures_rejected\":" << rejected
               << ",\"cached_graphs\":4,\"mock_runtime\":true,\"device_executed\":false}\n";
        report.close();
        check(report.good());
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
