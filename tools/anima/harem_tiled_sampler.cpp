#include "harem_tiled_sampler.h"
#include "harem_host_kernels.h"
#include "flow_host_kernels.h"
#include "performance_counters.h"

#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
bool stopped(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
template<class T> NeuronInputBytes view(const std::vector<T>& data) { return {data.data(), data.size() * sizeof(T)}; }
struct Coordinate { size_t first, second; double weight; };
Coordinate coordinate(size_t target, size_t sourceSize, size_t targetSize) {
    const double at = std::clamp((static_cast<double>(target) + .5) * static_cast<double>(sourceSize) /
                                 static_cast<double>(targetSize) - .5, 0., static_cast<double>(sourceSize - 1));
    const auto first = static_cast<size_t>(std::floor(at));
    return {first, std::min(first + 1, sourceSize - 1), at - static_cast<double>(first)};
}
}  // namespace

std::vector<float> prepareHaremRefinement(size_t baseHeight, size_t baseWidth, const std::vector<float>& baseLatent,
    const HaremTilingPlan& plan, const std::vector<float>& noise, float sigma) {
    const size_t baseElements = flowLatentElements(baseHeight, baseWidth, FlowGridContract::Harem1MP);
    const size_t count = haremTiledElements(plan);
    require(baseLatent.size() == baseElements && noise.size() == count && plan.height >= baseHeight && plan.width >= baseWidth &&
            std::isfinite(sigma) && sigma > 0 && sigma <= 1, "Harem refinement input/transition invalid");
    for (auto value : baseLatent) require(std::isfinite(value), "Harem refinement non-finite base");
    for (auto value : noise) require(std::isfinite(value), "Harem refinement non-finite noise");
    std::vector<Coordinate> ys, xs;
    for (size_t y = 0; y < plan.height; ++y) ys.push_back(coordinate(y, baseHeight, plan.height));
    for (size_t x = 0; x < plan.width; ++x) xs.push_back(coordinate(x, baseWidth, plan.width));
    std::vector<float> result(count);
    const float signal = 1.f - sigma;
    for (size_t c = 0; c < 16; ++c) for (size_t y = 0; y < plan.height; ++y) for (size_t x = 0; x < plan.width; ++x) {
        const auto yc = ys[y], xc = xs[x];
        auto at = [&](size_t row, size_t column) { return static_cast<double>(baseLatent[(c * baseHeight + row) * baseWidth + column]); };
        const auto top = at(yc.first, xc.first) * (1 - xc.weight) + at(yc.first, xc.second) * xc.weight;
        const auto bottom = at(yc.second, xc.first) * (1 - xc.weight) + at(yc.second, xc.second) * xc.weight;
        const float resized = static_cast<float>(top * (1 - yc.weight) + bottom * yc.weight);
        const auto index = (c * plan.height + y) * plan.width + x;
        result[index] = resized * signal + noise[index] * sigma;
        require(std::isfinite(result[index]), "Harem refinement non-finite output");
    }
    return result;
}

HaremSamplingResult sampleHaremTiledFlow(const HaremTiledSamplingRequest& request,
    const std::vector<float>& initialLatent, const std::vector<float>& context, const HaremModulations& modulations,
    HaremBackend& backend, const std::atomic_bool& cancel, const HaremProgress& progress) {
    const auto count = haremTiledElements(request.plan);
    const auto sigmas = haremSigmas(request.steps);
    require(request.firstStep > 0 && request.firstStep < request.steps && modulations.steps() == request.steps &&
            initialLatent.size() == count, "Harem tiled recipe/initial latent invalid");
    validateHaremQuantizationScale(request.patchScale);
    validateHaremQuantizationScale(request.contextScale);
    validateHaremQuantizationScale(request.velocityScale);
    // 在任何图调用之前验证RoPE尺度和完整输入，避免昂贵计算后才发现请求错误。
    require(std::isfinite(request.cosineScale) && request.cosineScale >= 1. / 32767 && request.cosineScale <= 1 &&
            std::isfinite(request.sineScale) && request.sineScale >= 1. / 32767 && request.sineScale <= 1,
            "Harem tiled RoPE scale invalid");
    for (auto value : initialLatent) require(std::isfinite(value), "Harem tiled non-finite initial latent");
    HaremSamplingResult result;
    if (stopped(cancel)) return result;
    std::vector<int16_t> condition, auxiliary, patches, predicted(4032 * 64), bridgeA(4032 * 2048), bridgeB(4032 * 2048);
    haremContextInput(context, request.contextScale, condition);
    haremAuxiliaryInput(auxiliary);
    const size_t total = (request.steps - request.firstStep) * request.plan.tiles.size() * 4;
    size_t completed = 0;
    if (progress) progress(0, total);
    if (stopped(cancel)) return result;
    auto latent = initialLatent;
    std::vector<float> next;
    for (size_t step = request.firstStep; step < request.steps; ++step) {
        size_t tileIndex = 0;
        auto velocity = blendHaremTileVelocity(request.plan, latent, [&](const HaremTile& tile, const std::vector<float>& input) {
            if (stopped(cancel)) return std::vector<float>{};
            auto positions = haremTilePositions(request.plan, tileIndex++, request.cosineScale, request.sineScale);
            {
                PerformanceScope timer(PerformanceMetric::HostMath);
                haremPatchInput(tile.height, tile.width, input, request.patchScale, patches);
            }
            for (size_t graph = 0; graph < 4; ++graph) {
                if (stopped(cancel)) return std::vector<float>{};
                const auto& primary = graph == 0 ? patches : (graph == 2 ? bridgeB : bridgeA);
                auto& output = graph == 3 ? predicted : (graph == 1 ? bridgeB : bridgeA);
                std::vector<NeuronInputBytes> inputs{view(primary), view(condition), view(auxiliary)};
                const auto vectors = modulations.graph(step, graph);
                inputs.insert(inputs.end(), vectors.begin(), vectors.end());
                inputs.push_back(view(positions.cosine)); inputs.push_back(view(positions.sine));
                backend.execute(graph, inputs, {output.data(), output.size() * sizeof(int16_t)});
                ++completed;
                if (progress) progress(completed, total);
                if (stopped(cancel)) return std::vector<float>{};
            }
            std::vector<float> values;
            {
                PerformanceScope timer(PerformanceMetric::HostMath);
                haremVelocity(tile.height, tile.width, predicted, request.velocityScale, values);
            }
            return values;
        }, cancel);
        if (!velocity || stopped(cancel)) return result;
        {
            PerformanceScope timer(PerformanceMetric::HostMath);
            eulerFlowStep(request.plan.height, request.plan.width, latent, *velocity, sigmas[step], sigmas[step + 1], next,
                          FlowGridContract::HaremTiled);
        }
        if (stopped(cancel)) return result;
        latent.swap(next);
        ++result.completedSteps;
    }
    if (stopped(cancel)) return result;
    result.completed = true;
    result.modelLatent = std::move(latent);
    return result;
}
HaremSamplingResult refineHaremTiledFlow(const HaremTiledSamplingRequest& request,
    size_t baseHeight, size_t baseWidth, const std::vector<float>& baseLatent, const std::vector<float>& noise,
    const std::vector<float>& context, const HaremModulations& modulations, HaremBackend& backend,
    const std::atomic_bool& cancel, const HaremProgress& progress) {
    const auto sigmas = haremSigmas(request.steps);
    require(request.firstStep > 0 && request.firstStep < request.steps, "Harem tiled refinement start invalid");
    if (stopped(cancel)) return {};
    std::vector<float> initial;
    {
        PerformanceScope timer(PerformanceMetric::HostMath);
        initial = prepareHaremRefinement(baseHeight, baseWidth, baseLatent, request.plan, noise, sigmas[request.firstStep]);
    }
    if (stopped(cancel)) return {};
    return sampleHaremTiledFlow(request, initial, context, modulations, backend, cancel, progress);
}
}  // namespace kiyori::anima
