#include "neuron_runtime.h"

#include <array>
#include <dlfcn.h>
#include <fstream>
#include <iostream>
#include <stdexcept>

using namespace kiyori::anima;
namespace {
void check(bool condition, const char* message) { if (!condition) throw std::runtime_error(message); }
}
int main(int argc, char** argv) {
    try {
        check(argc == 3, "usage: neuron_byte_runtime_test MOCK REPORT");
        void* control = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        check(control != nullptr, "cannot open mock controls");
        auto fault = reinterpret_cast<void (*)(int)>(dlsym(control, "animaFakeFault"));
        auto live = reinterpret_cast<int (*)(int)>(dlsym(control, "animaFakeLive"));
        check(fault && live, "missing mock controls");
        auto clear = [&] { check(live(0) == 0 && live(1) == 0 && live(2) == 0, "raw runtime handle leak"); };
        auto compiled = std::make_shared<const std::vector<uint8_t>>(std::vector<uint8_t>{'A', 'N', 'I', 'M', 9, 0, 0, 0});
        std::vector<size_t> sizes(70, 2); sizes[0] = 6;
        std::array<int16_t, 3> input{1, -234, 32767}, output{};
        int16_t last = 1234, second = 0;
        std::vector<NeuronInputBytes> inputs(70, NeuronInputBytes{&last, 2}); inputs[0] = {input.data(), 6};
        std::vector<NeuronOutputBytes> outputs{{output.data(), 6}, {&second, 2}};
        size_t valid = 0, rejected = 0;
        {
            auto runtime = std::make_unique<NeuronRuntime>(argv[1]);
            NeuronByteGraph graph(*runtime, compiled, sizes, {6, 2}); runtime.reset();
            for (int iteration = 0; iteration < 2; ++iteration) {
                graph.execute(inputs, outputs);
                check(output == std::array<int16_t, 3>{-1, 234, -32767} && second == last, "raw IO was converted or routed incorrectly");
                check(live(0) == 1 && live(1) == 1 && live(2) == 0, "raw execution retained");
            }
            ++valid;
        }
        clear();
        {
            NeuronRuntime runtime(argv[1]);
            NeuronByteGraph graph(runtime, compiled, sizes, {6, 2}, {{{3}, 2}, {{1}, 2}});
            graph.execute(inputs, outputs); ++valid;
        }
        clear();
        for (int mode : {24, 25}) {
            fault(mode);
            {
                NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
                graph.execute(inputs, outputs);
                check(output == std::array<int16_t, 3>{-1, 234, -32767}, "raw fast/turbo preference rejected");
                ++valid;
            }
            clear();
        }
        auto rejects = [&](auto operation) {
            bool threw = false;
            try { operation(); } catch (const std::runtime_error&) { threw = true; }
            check(threw, "invalid raw ABI accepted"); clear(); ++rejected;
        };
        for (int mode : {3, 4, 5, 6, 7, 8, 12, 14, 15, 16, 17, 20, 21, 22, 23}) {
            fault(mode);
            rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2}); graph.execute(inputs, outputs); });
        }
        fault(0);
        for (int mode : {27, 28, 29, 30}) {
            fault(mode);
            rejects([&] { NeuronRuntime runtime(argv[1]);
                NeuronByteGraph graph(runtime, compiled, sizes, {6, 2}, {{{3}, 2}, {{1}, 2}});
                graph.execute(inputs, outputs); });
        }
        fault(0);
        for (const std::vector<NeuronLogicalOutput>& tensors : {
                std::vector<NeuronLogicalOutput>{{{3}, 2}},
                std::vector<NeuronLogicalOutput>{{{}, 2}, {{1}, 2}},
                std::vector<NeuronLogicalOutput>{{{0}, 2}, {{1}, 2}},
                std::vector<NeuronLogicalOutput>{{{4}, 2}, {{1}, 2}},
                std::vector<NeuronLogicalOutput>{{{3}, 3}, {{1}, 2}}}) {
            rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2}, tensors); });
        }
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, std::shared_ptr<const std::vector<uint8_t>>{}, sizes, {6, 2}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, {}, {6, 2}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, std::vector<size_t>(129, 2), {6, 2}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, std::vector<size_t>(9, 2)); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, {0}, {6, 2}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {256u * 1024 * 1024 + 1}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2}); graph.execute({}, outputs); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2}); graph.execute(inputs, {}); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
            auto bad = inputs; bad[0].data = nullptr; graph.execute(bad, outputs); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
            auto bad = inputs; bad[0].size = 4; graph.execute(bad, outputs); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
            auto bad = outputs; bad[0].data = nullptr; graph.execute(inputs, bad); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
            auto bad = outputs; bad[1].size = 1; graph.execute(inputs, bad); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
            auto bad = outputs; bad[1].data = input.data() + 1; graph.execute(inputs, bad); });
        rejects([&] { NeuronRuntime runtime(argv[1]); NeuronByteGraph graph(runtime, compiled, sizes, {6, 2});
            auto bad = outputs; bad[1].data = output.data() + 1; graph.execute(inputs, bad); });
        dlclose(control);
        std::ofstream report(argv[2]); check(report.good(), "cannot create raw runtime report");
        report << "{\"valid_cases\":" << valid << ",\"failures_rejected\":" << rejected
               << ",\"mock_runtime\":true,\"device_executed\":false}\n";
        check(report.good(), "cannot write raw runtime report");
        std::cout << "Raw 70-input Neuron ABI verified\n";
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
