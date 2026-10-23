#include "engine_core.h"
#include "flow_host_kernels.h"

#include <cmath>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <string>

using namespace kiyori::anima;
namespace {
void check(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
DitOuterWeights outerWeights() {
    const std::array<size_t, 7> sizes = {2048 * 68, 2048 * 2048, 3 * 2048 * 2048,
                                        2048, 256 * 2048, 2 * 2048 * 256, 64 * 2048};
    DitOuterWeights result;
    for (size_t index = 0; index < sizes.size(); ++index) result[index].resize(sizes[index], 0);
    return result;
}
struct Backend final : BlockBackend {
    enum class Fault { None, OpenThrows, NullSession, ExecuteThrows, CancelAndThrow, WrongSize, Nonfinite };
    std::array<BranchWeights, 3> weights;
    size_t opened = 0, closed = 0, executed = 0, live = 0, cancelAtCall = 0;
    std::atomic_bool& cancel;
    Fault fault = Fault::None;
    explicit Backend(std::atomic_bool& flag) : cancel(flag) {
        for (auto& weight : weights) {
            weight.first.resize(256 * 2048, 0);
            weight.second.resize(3 * 2048 * 256, 0);
        }
    }
    struct Session final : BlockSession {
        Backend& owner;
        size_t block, calls = 0;
        Session(Backend& backend, size_t index) : owner(backend), block(index) { ++owner.live; }
        ~Session() override { --owner.live; ++owner.closed; }
        const std::array<BranchWeights, 3>& hostWeights() const override { return owner.weights; }
        void execute(Branch branch, const BranchInputs& inputs, std::vector<float>& output) override {
            check(owner.live == 1 && static_cast<size_t>(branch) == calls, "branch order or lease overlap");
            check(block == (owner.executed / 3) % 28, "block order mismatch");
            check(inputs.rows == 1 && inputs.normalized.size() == 2048
                        && inputs.context.size() == 512 * 1024
                        && inputs.cosine.size() == 64 && inputs.sine.size() == 64, "borrowed boundary mismatch");
            ++calls;
            ++owner.executed;
            if (owner.fault == Fault::ExecuteThrows) throw std::runtime_error("backend execution failed");
            if (owner.fault == Fault::CancelAndThrow) {
                owner.cancel = true;
                throw std::runtime_error("backend failed while cancellation was pending");
            }
            output.assign(inputs.normalized.size(), .25f);
            if (owner.fault == Fault::WrongSize) output.pop_back();
            if (owner.fault == Fault::Nonfinite) output[0] = std::numeric_limits<float>::infinity();
            if (owner.cancelAtCall == owner.executed) owner.cancel = true;
        }
    };
    std::unique_ptr<BlockSession> open(size_t index) override {
        check(live == 0 && index == opened % 28, "block release or open order mismatch");
        if (fault == Fault::OpenThrows) throw std::runtime_error("backend restore failed");
        if (fault == Fault::NullSession) return {};
        ++opened;
        return std::make_unique<Session>(*this, index);
    }
    void reset() {
        check(live == 0 && opened == closed, "previous lease leaked");
        opened = closed = executed = cancelAtCall = 0;
        cancel = false;
        fault = Fault::None;
    }
};
}  // namespace

int main(int argc, char** argv) {
    try {
        check(argc == 2, "usage: engine_core_test REPORT");
        auto outer = outerWeights();
        std::vector<float> noise(64), context(512 * 1024, 0);
        for (size_t index = 0; index < noise.size(); ++index) noise[index] = static_cast<float>(index) / 64;
        std::atomic_bool cancel{false};
        Backend backend(cancel);
        size_t progressCalls = 0, valid = 0, rejected = 0;
        auto progress = [&](const EngineProgress& item) {
            check(item.steps == 8 && item.step < 8 && item.block == (progressCalls / 3) % 28
                        && static_cast<size_t>(item.branch) == progressCalls % 3, "progress order mismatch");
            ++progressCalls;
        };
        auto complete = sampleFlow(2, 2, 8, noise, context, outer, backend, cancel, progress);
        check(complete.completed && complete.completedSteps == 8 && complete.modelLatent == noise
                    && backend.opened == 224 && backend.closed == 224 && backend.executed == 672
                    && progressCalls == 672, "complete flow or resource release mismatch");
        std::vector<float> expectedVae;
        modelToVaeLatent(2, 2, noise, expectedVae);
        check(complete.vaeLatent == expectedVae, "VAE conversion missing");
        ++valid;
        backend.reset();
        cancel = true;
        auto stopped = sampleFlow(2, 2, 12, noise, context, outer, backend, cancel);
        check(!stopped.completed && stopped.completedSteps == 0 && stopped.modelLatent.empty()
                    && stopped.vaeLatent.empty() && backend.opened == 0, "pre-cancel executed backend");
        ++valid;
        backend.reset();
        backend.cancelAtCall = 2;
        stopped = sampleFlow(2, 2, 8, noise, context, outer, backend, cancel);
        check(!stopped.completed && stopped.completedSteps == 0 && stopped.modelLatent.empty()
                    && stopped.vaeLatent.empty() && backend.executed == 2 && backend.closed == 1
                    && backend.live == 0, "in-call cancellation failed to release lease");
        ++valid;
        backend.reset();
        stopped = sampleFlow(2, 2, 8, noise, context, outer, backend, cancel,
            [&](const EngineProgress&) { cancel = true; });
        check(!stopped.completed && backend.executed == 1 && backend.closed == 1
                    && stopped.modelLatent.empty(), "observer cancellation ignored");
        ++valid;
        auto rejects = [&](auto operation) {
            backend.reset();
            bool threw = false;
            try { operation(); } catch (const std::runtime_error&) { threw = true; }
            check(threw && backend.live == 0 && backend.opened == backend.closed, "failure swallowed or lease leaked");
            ++rejected;
        };
        for (const auto fault : {Backend::Fault::OpenThrows, Backend::Fault::NullSession,
                                Backend::Fault::ExecuteThrows, Backend::Fault::CancelAndThrow,
                                Backend::Fault::WrongSize, Backend::Fault::Nonfinite}) {
            rejects([&] { backend.fault = fault; sampleFlow(2, 2, 8, noise, context, outer, backend, cancel); });
        }
        rejects([&] { sampleFlow(3, 2, 8, noise, context, outer, backend, cancel); });
        rejects([&] { sampleFlow(66, 2, 8, noise, context, outer, backend, cancel); });
        rejects([&] { sampleFlow(2, 2, 9, noise, context, outer, backend, cancel); });
        rejects([&] { sampleFlow(2, 2, 8, {}, context, outer, backend, cancel); });
        rejects([&] { sampleFlow(2, 2, 8, noise, {}, outer, backend, cancel); });
        rejects([&] {
            auto bad = noise;
            bad[0] = std::numeric_limits<float>::quiet_NaN();
            sampleFlow(2, 2, 8, bad, context, outer, backend, cancel);
        });
        rejects([&] { predictDit(2, 2, 0, noise, context, outer, backend, cancel, 0, 8); });
        rejects([&] { predictDit(2, 2, 1, noise, context, outer, backend, cancel, 8, 8); });
        rejects([&] {
            auto bad = outer;
            bad[0].pop_back();
            sampleFlow(2, 2, 8, noise, context, bad, backend, cancel);
        });
        rejects([&] {
            backend.weights[0].first.pop_back();
            sampleFlow(2, 2, 8, noise, context, outer, backend, cancel);
        });
        backend.weights[0].first.push_back(0);
        rejects([&] {
            sampleFlow(2, 2, 8, noise, context, outer, backend, cancel,
                       [](const EngineProgress&) { throw std::runtime_error("observer failed"); });
        });
        std::ofstream report(argv[1]);
        check(report.good(), "cannot create report");
        report << "{\"valid_cases\":" << valid << ",\"failures_rejected\":" << rejected
               << ",\"synthetic_backend\":true,\"device_executed\":false}\n";
        check(report.good(), "report write failed");
        std::cout << "native engine lifecycle verified\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
