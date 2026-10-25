#include "engine_core.h"
#include "flow_host_kernels.h"
#include "host_kernels.h"
#include "performance_counters.h"

#include <cmath>
#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
constexpr size_t dimension = 2048;
constexpr size_t hidden = 256;
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void validateInput(size_t height, size_t width, const std::vector<float>& latent,
                   const std::vector<float>& context) {
    require(height >= 2 && height <= 64 && width >= 2 && width <= 64
                && height % 2 == 0 && width % 2 == 0, "unsupported engine latent grid");
    require(latent.size() == 16 * height * width && context.size() == 512 * 1024,
            "engine input shape mismatch");
    for (const auto* tensor : {&latent, &context}) {
        for (float value : *tensor) require(std::isfinite(value), "non-finite engine input");
    }
}
bool cancelled(const std::atomic_bool& cancel) {
    return cancel.load(std::memory_order_relaxed);
}
}  // namespace

std::optional<std::vector<float>> predictDit(
    size_t height, size_t width, float sigma, const std::vector<float>& latent,
    const std::vector<float>& context, const DitOuterWeights& outer,
    BlockBackend& backend, const std::atomic_bool& cancel,
    size_t step, size_t steps, const ProgressObserver& progress) {
    validateInput(height, width, latent, context);
    require((steps == 8 || steps == 12) && step < steps && std::isfinite(sigma)
                && sigma > 0 && sigma <= 1, "invalid engine step");
    if (cancelled(cancel)) return std::nullopt;
    auto prepared = [&] {
        PerformanceScope timer(PerformanceMetric::HostMath);
        return prepareDit(height, width, sigma, latent, outer);
    }();
    const size_t rows = height * width / 4;
    for (size_t block = 0; block < 28; ++block) {
        if (cancelled(cancel)) return std::nullopt;
        auto session = backend.open(block);
        require(session != nullptr, "backend returned no block session");
        if (cancelled(cancel)) return std::nullopt;
        const auto& weights = session->hostWeights();
        for (size_t branchIndex = 0; branchIndex < 3; ++branchIndex) {
            if (cancelled(cancel)) return std::nullopt;
            const auto branch = static_cast<Branch>(branchIndex);
            const auto& weight = weights[branchIndex];
            std::vector<float> modulation, normalized, branchOutput, output;
            {
                PerformanceScope timer(PerformanceMetric::HostMath);
                prepareBranch(rows, dimension, hidden, prepared.image, prepared.embedding,
                              prepared.sharedAdaln, weight.first, weight.second, modulation, normalized);
            }
            if (cancelled(cancel)) return std::nullopt;
            session->execute(branch, {rows, normalized, context, prepared.cosine, prepared.sine}, branchOutput);
            // 驱动返回后先检查取消，再处理结果；不能在调用尚未返回时声称已释放。
            if (cancelled(cancel)) return std::nullopt;
            std::vector<float> gate(modulation.begin() + 2 * dimension, modulation.end());
            {
                PerformanceScope timer(PerformanceMetric::HostMath);
                finishBranch(rows, dimension, prepared.image, branchOutput, gate, output);
            }
            prepared.image = std::move(output);
            if (progress) progress({step, steps, block, branch});
        }
    }
    if (cancelled(cancel)) return std::nullopt;
    std::vector<float> prediction;
    {
        PerformanceScope timer(PerformanceMetric::HostMath);
        finishDit(prepared, prepared.image, outer, prediction);
    }
    if (cancelled(cancel)) return std::nullopt;
    return prediction;
}

FlowResult sampleFlow(size_t height, size_t width, size_t steps,
                      const std::vector<float>& noise, const std::vector<float>& context,
                      const DitOuterWeights& outer, BlockBackend& backend,
                      const std::atomic_bool& cancel, const ProgressObserver& progress) {
    validateInput(height, width, noise, context);
    const auto sigmas = flowSigmas(steps);
    FlowResult result;
    auto latent = noise;
    for (size_t step = 0; step < steps; ++step) {
        auto prediction = predictDit(height, width, sigmas[step], latent, context, outer,
                                     backend, cancel, step, steps, progress);
        if (!prediction) return result;
        std::vector<float> next;
        eulerFlowStep(height, width, latent, *prediction, sigmas[step], sigmas[step + 1], next);
        latent = std::move(next);
        result.completedSteps = step + 1;
    }
    if (cancelled(cancel)) return result;
    modelToVaeLatent(height, width, latent, result.vaeLatent);
    if (cancelled(cancel)) {
        result.vaeLatent.clear();
        return result;
    }
    result.modelLatent = std::move(latent);
    result.completed = true;
    return result;
}
}  // namespace kiyori::anima
