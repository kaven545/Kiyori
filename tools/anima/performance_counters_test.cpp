#include "performance_counters.h"
#include "neuron_runtime.h"
#include "host_parallel.h"

#include <dlfcn.h>
#include <stdexcept>
#include <thread>

using namespace kiyori::anima;
namespace {
void check(bool value) { if (!value) throw std::runtime_error("performance counter contract failed"); }
}
int main(int argc, char** argv) {
    check(argc == 2);
    void* control = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
    check(control != nullptr);
    auto fault = reinterpret_cast<void (*)(int)>(dlsym(control, "animaFakeFault"));
    auto live = reinterpret_cast<int (*)(int)>(dlsym(control, "animaFakeLive"));
    check(fault && live);
    PerformanceCounters counters{}, nested{};
    {
        PerformanceSession session(counters);
        {
            PerformanceSession other(nested);
            PerformanceScope scope(PerformanceMetric::AssetRead, 123);
        }
        check(activePerformanceCounters == &counters);
        std::thread worker([] { check(activePerformanceCounters == nullptr); });
        worker.join();
        NeuronRuntime runtime(argv[1]);
        auto compiled = std::make_shared<const std::vector<uint8_t>>(std::vector<uint8_t>{1});
        for (int i = 0; i < 2; ++i) {
            NeuronGraph graph(runtime, compiled, {16}, 16);
            std::vector<float> input(4, 1), output;
            graph.execute({&input}, output);
        }
        fault(3);
        bool rejected = false;
        try { NeuronGraph graph(runtime, compiled, {16}, 16); }
        catch (const std::runtime_error&) { rejected = true; }
        check(rejected);
        fault(0);
    }
    check(activePerformanceCounters == nullptr);
    check(nested[0].calls == 1 && nested[0].bytes == 123 && counters[0].calls == 0);
    check(counters[static_cast<size_t>(PerformanceMetric::Restore)].calls == 3);
    check(counters[static_cast<size_t>(PerformanceMetric::Compute)].calls == 2);
    check(counters[static_cast<size_t>(PerformanceMetric::GraphBoundary)].calls == 2);
    check(counters[static_cast<size_t>(PerformanceMetric::Release)].calls == 3);
    check(live(0) == 0 && live(1) == 0 && live(2) == 0);
    {
        HostParallel pool(4);
        for (size_t count : {1, 31, 33, 1023, 8193}) {
            std::vector<int> output(count, 0);
            pool.run(count, 32, [&](size_t begin, size_t end) {
                for (size_t i = begin; i < end; ++i) ++output[i];
            });
            for (int value : output) check(value == 1);
        }
        bool rejected = false;
        try { pool.run(1000, 32, [](size_t, size_t) { throw std::runtime_error("expected"); }); }
        catch (const std::runtime_error&) { rejected = true; }
        check(rejected);
        std::atomic_size_t total{0};
        pool.run(1000, 32, [&](size_t begin, size_t end) { total += end - begin; });
        check(total == 1000);
        rejected = false;
        try { pool.run(100, 1, [&](size_t, size_t) { pool.run(1, 1, [](size_t, size_t) {}); }); }
        catch (const std::runtime_error&) { rejected = true; }
        check(rejected);
    }
    dlclose(control);
}
