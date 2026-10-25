#include "neuron_runtime.h"
#include "host_parallel.h"

#include <dlfcn.h>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

using namespace kiyori::anima;
namespace {
void check(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
}
int main(int argc, char** argv) {
    try {
        check(argc == 3, "usage: neuron_runtime_test MOCK REPORT");
        void* control = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        check(control != nullptr, "mock control load failed");
        auto fault = reinterpret_cast<void (*)(int)>(dlsym(control, "animaFakeFault"));
        auto live = reinterpret_cast<int (*)(int)>(dlsym(control, "animaFakeLive"));
        check(fault && live, "mock controls missing");
        size_t valid = 0, rejected = 0;
        auto clear = [&] { check(live(0) == 0 && live(1) == 0 && live(2) == 0, "Neuron handle leaked"); };
        auto compiled = std::make_shared<const std::vector<uint8_t>>(std::vector<uint8_t>{1, 2, 3, 4});
        std::vector<float> input{1, -2, 0, 4}, output;
        {
            auto runtime = std::make_unique<NeuronRuntime>(argv[1]);
            check(runtime->version().major == 8 && runtime->version().patch == 26
                        && runtime->deviceNames() == std::vector<std::string>{"FAKE-MDLA"}, "runtime identity mismatch");
            NeuronGraph graph(*runtime, compiled, {16}, 16);
            // wrapper 先释放，graph 仍须保留 API/library 生命周期。
            runtime.reset();
            graph.execute({&input}, output);
            check(output == std::vector<float>({2, -4, 0, 8}) && live(2) == 0, "compute or execution release mismatch");
            graph.execute({&input}, output);
            check(live(0) == 1 && live(1) == 1 && live(2) == 0, "execution was retained between calls");
            ++valid;
        }
        clear();
        for (int mode : {24, 25}) {
            fault(mode);
            {
                NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16);
                graph.execute({&input}, output);
                check(output == std::vector<float>({2, -4, 0, 8}), "valid fast/turbo preference rejected");
                ++valid;
            }
            clear();
        }
        for (int mode : {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 20, 21, 22, 23}) {
            fault(mode);
            bool threw = false;
            try {
                NeuronRuntime runtime(argv[1]);
                runtime.deviceNames();
                NeuronGraph graph(runtime, compiled, {16}, 16);
                graph.execute({&input}, output);
            } catch (const std::runtime_error&) { threw = true; }
            check(threw, "injected runtime failure accepted");
            clear();
            ++rejected;
        }
        fault(0);
        {
            HostParallelScope threads(4);
            NeuronRuntime runtime(argv[1]);
            auto compiledLarge = std::make_shared<const std::vector<uint8_t>>(
                std::vector<uint8_t>{'A', 'N', 'I', 'M', 7, 128, 0, 0});
            NeuronGraph graph(runtime, compiledLarge, {128 * 2048 * sizeof(float)}, 128 * 2048 * sizeof(float));
            std::vector<float> large(128 * 2048, 1), answer;
            large.back() = std::numeric_limits<float>::infinity();
            bool failed = false;
            try { graph.execute({&large}, answer); } catch (const std::runtime_error&) { failed = true; }
            check(failed && live(2) == 0, "parallel validation accepted infinity or leaked execution"); ++rejected;
            large.back() = 1; fault(9); failed = false;
            try { graph.execute({&large}, answer); } catch (const std::runtime_error&) { failed = true; }
            check(failed && live(2) == 0, "parallel validation accepted unwritten output or leaked execution"); ++rejected;
            fault(0); graph.execute({&large}, answer);
            check(answer == std::vector<float>(large.size(), 2), "parallel graph failed after validation error"); ++valid;
        }
        clear();
        for (int mode : {4, 12, 18}) {
            fault(mode);
            std::string detail;
            try {
                NeuronRuntime runtime(argv[1]);
                NeuronGraph graph(runtime, compiled, {16}, 16, {0, 0});
            } catch (const std::runtime_error& error) { detail = error.what(); }
            const std::string expected = std::string("Neuron boundary ") + (mode == 4 ? "input" : "output")
                + " index=0 expected=16 actual=" + (mode == 18 ? "0" : "32") + " block=0 graph=0";
            check(detail == expected, "boundary diagnostics lost numeric context");
            clear();
            ++rejected;
        }
        fault(0);
        auto rejects = [&](auto operation) {
            bool threw = false;
            try { operation(); } catch (const std::runtime_error&) { threw = true; }
            check(threw, "invalid ABI contract accepted");
            clear();
            ++rejected;
        };
        rejects([&] { NeuronRuntime runtime("relative.so"); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16, {28, 0}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16, {0, 5}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16, {-1, 0}); });
        rejects([&] { NeuronRuntime runtime("/anima/not-present.so"); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, {}, {16}, 16); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {}, 16); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {15}, 16); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 0); });
        rejects([&] {
            NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16);
            graph.execute({}, output);
        });
        rejects([&] {
            NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16);
            graph.execute({nullptr}, output);
        });
        rejects([&] {
            NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16);
            graph.execute({&input}, input);
        });
        rejects([&] {
            NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16);
            auto invalid = input; invalid.pop_back(); graph.execute({&invalid}, output);
        });
        rejects([&] {
            NeuronRuntime runtime(argv[1]); NeuronGraph graph(runtime, compiled, {16}, 16);
            auto invalid = input; invalid[0] = std::numeric_limits<float>::infinity(); graph.execute({&invalid}, output);
        });
        // libc 有效但缺少 Neuron 导出，验证符号缺失不触发候选库扫描。
        rejects([&] { NeuronRuntime runtime("/usr/lib/x86_64-linux-gnu/libc.so.6"); });
        dlclose(control);
        std::ofstream report(argv[2]);
        check(report.good(), "cannot create runtime test report");
        report << "{\"valid_cases\":" << valid << ",\"failures_rejected\":" << rejected
               << ",\"mock_runtime\":true,\"device_executed\":false}\n";
        check(report.good(), "report write failed");
        std::cout << "Neuron ABI and handle lifecycle verified\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
