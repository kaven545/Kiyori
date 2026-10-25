#include "neuron_backend.h"
#include "performance_counters.h"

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
        check(argc == 3, "usage: neuron_backend_test MOCK REPORT");
        void* control = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
        check(control != nullptr, "mock control load failed");
        auto fault = reinterpret_cast<void (*)(int)>(dlsym(control, "animaFakeFault"));
        auto live = reinterpret_cast<int (*)(int)>(dlsym(control, "animaFakeLive"));
        auto calls = reinterpret_cast<int (*)()>(dlsym(control, "animaFakeCalls"));
        check(fault && live && calls, "mock controls missing");
        NeuronRuntime runtime(argv[1]);
        LoadedBlock loaded;
        for (size_t branch = 0; branch < 3; ++branch) {
            loaded.hostWeights[branch].first.resize(256 * 2048, 0);
            loaded.hostWeights[branch].second.resize(3 * 2048 * 256, 0);
            loaded.compiled[branch] = std::make_shared<const std::vector<uint8_t>>(
                std::vector<uint8_t>{'A', 'N', 'I', 'M', static_cast<uint8_t>(branch), 1, 0, 0});
        }
        size_t loadedCount = 0, progressCount = 0, valid = 0, rejected = 0;
        auto clear = [&] { check(live(0) == 0 && live(1) == 0 && live(2) == 0, "branch graph remained resident"); };
        NeuronBlockBackend backend(runtime, 2, 2, [&](size_t block) {
            check(block == loadedCount++ % 28, "loader block order mismatch");
            clear();
            return loaded;
        });
        const std::array<size_t, 7> sizes = {2048 * 68, 2048 * 2048, 3 * 2048 * 2048,
                                            2048, 256 * 2048, 2 * 2048 * 256, 64 * 2048};
        DitOuterWeights outer;
        for (size_t index = 0; index < 7; ++index) outer[index].resize(sizes[index], 0);
        std::vector<float> latent(64, .25f), context(512 * 1024, 0), normalized(2048, 0), rope(64, 1), output;
        std::atomic_bool cancel{false};
        auto prediction = predictDit(2, 2, 1, latent, context, outer, backend, cancel, 0, 8,
            [&](const EngineProgress&) { ++progressCount; clear(); });
        check(prediction && *prediction == std::vector<float>(64, 0) && loadedCount == 28
                    && progressCount == 84, "native engine and Neuron backend integration failed");
        clear();
        ++valid;
        prediction = predictDit(2, 2, 1, latent, context, outer, backend, cancel, 0, 8,
            [&](const EngineProgress&) { clear(); cancel = true; });
        check(!prediction, "backend integration cancellation failed");
        clear();
        ++valid;
        cancel = false;
        auto rejects = [&](auto operation) {
            bool threw = false;
            try { operation(); } catch (const std::runtime_error&) { threw = true; }
            check(threw, "invalid backend contract accepted");
            clear();
            ++rejected;
        };
        rejects([&] { NeuronBlockBackend invalid(runtime, 3, 2, [&](size_t) { return loaded; }); });
        rejects([&] { NeuronBlockBackend invalid(runtime, 2, 2, {}); });
        rejects([&] { backend.open(28); });
        rejects([&] { NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) { return loaded; }, NeuronPartition::HostModulation, {1024ULL * 1024 * 1024 + 1, 1}); });
        rejects([&] { NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) { return loaded; }, NeuronPartition::HostModulation, {1, 141}); });
        rejects([&] {
            NeuronBlockBackend invalid(runtime, 2, 2, [](size_t) -> LoadedBlock { throw std::runtime_error("load failed"); });
            invalid.open(0);
        });
        rejects([&] { NeuronBlockBackend invalid(runtime, 2, 2, [](size_t) { return LoadedBlock{}; }); invalid.open(0); });
        rejects([&] {
            NeuronBlockBackend invalid(runtime, 2, 2, [&](size_t) { auto bad = loaded; bad.hostWeights[0].first.pop_back(); return bad; });
            invalid.open(0);
        });
        auto session = [&] { return NeuronBlockBackend(runtime, 2, 2, [&](size_t) { return loaded; }).open(0); };
        rejects([&] { session()->execute(Branch::Mlp, {1, normalized, context, rope, rope}, output); });
        rejects([&] { session()->execute(Branch::SelfAttention, {2, normalized, context, rope, rope}, output); });
        rejects([&] { session()->execute(Branch::SelfAttention, {1, normalized, context, {}, rope}, output); });
        rejects([&] {
            auto current = session();
            current->execute(Branch::SelfAttention, {1, normalized, context, rope, rope}, output);
            current->execute(Branch::SelfAttention, {1, normalized, context, rope, rope}, output);
        });
        rejects([&] {
            auto current = session();
            current->execute(Branch::SelfAttention, {1, normalized, context, rope, rope}, output);
            current->execute(Branch::CrossAttention, {1, normalized, {}, rope, rope}, output);
        });
        rejects([&] {
            fault(8);
            session()->execute(Branch::SelfAttention, {1, normalized, context, rope, rope}, output);
        });
        fault(0);
        LoadedBlock split = loaded;
        for (auto& weight : split.qkNorm) weight.resize(128, 1.f);
        for (size_t index = 0; index < 5; ++index) {
            split.compiled[index] = std::make_shared<const std::vector<uint8_t>>(
                std::vector<uint8_t>{'A', 'N', 'I', 'M', static_cast<uint8_t>(index + 3), 1, 0, 0});
        }
        NeuronBlockBackend splitBackend(runtime, 2, 2, [&](size_t) { clear(); return split; }, NeuronPartition::HostQk);
        const int beforeSplit = calls();
        prediction = predictDit(2, 2, 1, latent, context, outer, splitBackend, cancel, 0, 8,
            [&](const EngineProgress&) { clear(); });
        check(prediction && *prediction == std::vector<float>(64, 0) && calls() - beforeSplit == 140,
              "five-graph backend integration failed");
        ++valid;
        clear();
        prediction = predictDit(2, 2, 1, latent, context, outer, splitBackend, cancel, 0, 8,
            [&](const EngineProgress&) { clear(); cancel = true; });
        check(!prediction, "split backend cancellation published a prediction");
        ++valid;
        cancel = false;
        auto splitSession = [&] { return splitBackend.open(0); };
        // 四 token 输入检查 token/head 排列；单 token 无法暴露 transpose 次序错误。
        LoadedBlock split4 = split;
        for (size_t index = 0; index < 5; ++index) {
            split4.compiled[index] = std::make_shared<const std::vector<uint8_t>>(
                std::vector<uint8_t>{'A', 'N', 'I', 'M', static_cast<uint8_t>(index + 3), 4, 0, 0});
        }
        {
            auto current = NeuronBlockBackend(runtime, 4, 4, [&](size_t) { return split4; }, NeuronPartition::HostQk).open(0);
            std::vector<float> tokens(4 * 2048, 0), cosine(4 * 64, 1), sine(4 * 64, 0);
            for (auto branch : {Branch::SelfAttention, Branch::CrossAttention, Branch::Mlp}) {
                current->execute(branch, {4, tokens, context, cosine, sine}, output);
                check(output.size() == tokens.size(), "multi-token split output shape mismatch");
                clear();
            }
        }
        ++valid;
        rejects([&] { NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) { return loaded; }, NeuronPartition::HostQk); bad.open(0); });
        rejects([&] { NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) { return split; }); bad.open(0); });
        rejects([&] { NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) { return split; }, static_cast<NeuronPartition>(99)); });
        rejects([&] {
            NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) { auto result = split; result.qkNorm[0].pop_back(); return result; }, NeuronPartition::HostQk);
            bad.open(0);
        });
        rejects([&] { splitSession()->execute(Branch::SelfAttention, {1, normalized, context, {}, rope}, output); });
        rejects([&] {
            auto current = splitSession();
            std::vector<float> sine(64, 0);
            current->execute(Branch::SelfAttention, {1, normalized, context, rope, sine}, output);
            current->execute(Branch::CrossAttention, {1, normalized, {}, rope, sine}, output);
        });
        rejects([&] {
            NeuronBlockBackend bad(runtime, 2, 2, [&](size_t) {
                auto result = split; result.qkNorm[0][0] = std::numeric_limits<float>::quiet_NaN(); return result;
            }, NeuronPartition::HostQk);
            bad.open(0);
        });
        rejects([&] {
            fault(13);
            std::vector<float> sine(64, 0);
            splitSession()->execute(Branch::SelfAttention, {1, normalized, context, rope, sine}, output);
        });
        fault(0);
        PerformanceCounters residentCounters{};
        {
            PerformanceSession measured(residentCounters);
            size_t loads = 0;
            NeuronBlockBackend resident(runtime, 2, 2, [&](size_t) { ++loads; return split; },
                NeuronPartition::HostQk, {64 * 1024 * 1024, 2});
            std::vector<float> sine(64, 0);
            std::array<std::vector<float>, 3> previous;
            for (size_t step = 0; step < 3; ++step) {
                auto current = resident.open(0);
                for (auto branch : {Branch::SelfAttention, Branch::CrossAttention, Branch::Mlp}) {
                    current->execute(branch, {1, normalized, context, rope, sine}, output);
                    auto& expected = previous[static_cast<size_t>(branch)];
                    if (!expected.empty()) check(output == expected, "resident graph changed numerical output");
                    expected = output;
                    check(live(2) == 0, "borrowed execution outlived synchronous call");
                }
            }
            check(loads == 1 && live(0) == 2 && live(1) == 2, "bounded prefix cache failed to reuse or exceeded graph limit");
        }
        check(residentCounters[static_cast<size_t>(PerformanceMetric::Restore)].calls == 11 &&
              residentCounters[static_cast<size_t>(PerformanceMetric::Compute)].calls == 15 &&
              residentCounters[static_cast<size_t>(PerformanceMetric::AssetCacheHit)].calls == 2 &&
              residentCounters[static_cast<size_t>(PerformanceMetric::GraphCacheHit)].calls == 4,
              "cache diagnostics disagree with physical restore/compute counts");
        clear(); ++valid;
        {
            size_t loads = 0;
            NeuronBlockBackend tooSmall(runtime, 2, 2, [&](size_t) { ++loads; return split; },
                NeuronPartition::HostQk, {1, 2});
            for (int repeat = 0; repeat < 2; ++repeat) {
                auto current = tooSmall.open(0);
                std::vector<float> sine(64, 0);
                current->execute(Branch::SelfAttention, {1, normalized, context, rope, sine}, output);
                clear();
            }
            check(loads == 2, "oversized block admitted to asset cache");
        }
        clear(); ++valid;
        {
            std::unique_ptr<BlockSession> retained;
            { NeuronBlockBackend owner(runtime, 2, 2, [&](size_t) { return split; },
                NeuronPartition::HostQk, {64 * 1024 * 1024, 5}); retained = owner.open(0); }
            std::vector<float> sine(64, 0);
            retained->execute(Branch::SelfAttention, {1, normalized, context, rope, sine}, output);
            check(live(2) == 0, "execution leaked after backend destruction");
            retained.reset(); clear();
        }
        ++valid;
        dlclose(control);
        std::ofstream report(argv[2]);
        check(report.good(), "cannot create backend test report");
        report << "{\"valid_cases\":" << valid << ",\"failures_rejected\":" << rejected
               << ",\"mock_runtime\":true,\"device_executed\":false}\n";
        check(report.good(), "backend report write failed");
        std::cout << "native engine and Neuron ABI backend integration verified\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
