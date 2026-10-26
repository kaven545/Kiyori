#include "harem_sampler.h"
#include "harem_host_kernels.h"
#include "flow_host_kernels.h"
#include "performance_counters.h"

#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
bool cancelled(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
template<class T> NeuronInputBytes view(const std::vector<T>& values) {
    return {values.data(), values.size() * sizeof(T)};
}
}  // namespace

HaremSamplingResult sampleHarem(const HaremSamplingRequest& request,
    const std::vector<float>& noise, const std::vector<float>& context,
    const HaremModulations& modulations, const std::vector<int16_t>& cosine, const std::vector<int16_t>& sine,
    HaremBackend& backend, const std::atomic_bool& cancel, const HaremProgress& progress) {
    const size_t count = flowLatentElements(request.height, request.width, FlowGridContract::Harem1MP);
    const auto sigmas = haremSigmas(request.steps);
    if (modulations.steps() != request.steps || cosine.size() != 4032 * 128 || sine.size() != 4032 * 128)
        throw std::runtime_error("Harem modulation/position recipe mismatch");
    HaremSamplingResult result;
    if (cancelled(cancel)) return result;
    std::vector<int16_t> patches, condition, auxiliary, predicted(4032 * 64);
    std::vector<float> velocity;
    {
        PerformanceScope timer(PerformanceMetric::HostMath);
        haremPatchInput(request.height, request.width, noise, request.patchScale, patches);
        haremContextInput(context, request.contextScale, condition);
        haremAuxiliaryInput(auxiliary);
        // 在任何图恢复/执行之前验证输出尺度，不让配置错误先触发一次NPU计算。
        haremVelocity(request.height, request.width, predicted, request.velocityScale, velocity);
    }
    if (cancelled(cancel)) return result;
    if (progress) progress(0, request.steps * 4);
    if (cancelled(cancel)) return result;
    // 相邻图的量化尺度与原始字节合同完全相同。两块桥接缓冲交替写入，
    // 禁止就地覆盖仍被驱动借用的输入，也不每张图复制16.5MB的中间结果。
    std::vector<int16_t> bridgeA(4032 * 2048), bridgeB(4032 * 2048);
    auto latent = noise;
    std::vector<float> next;
    for (size_t step = 0; step < request.steps; ++step) {
        if (cancelled(cancel)) return result;
        if (step) {
            PerformanceScope timer(PerformanceMetric::HostMath);
            haremPatchInput(request.height, request.width, latent, request.patchScale, patches);
        }
        for (size_t graph = 0; graph < 4; ++graph) {
            if (cancelled(cancel)) return result;
            const auto& primary = graph == 0 ? patches : (graph == 2 ? bridgeB : bridgeA);
            auto& output = graph == 3 ? predicted : (graph == 1 ? bridgeB : bridgeA);
            std::vector<NeuronInputBytes> inputs{view(primary), view(condition), view(auxiliary)};
            const auto vectors = modulations.graph(step, graph);
            inputs.insert(inputs.end(), vectors.begin(), vectors.end());
            inputs.push_back(view(cosine));
            inputs.push_back(view(sine));
            backend.execute(graph, inputs, {output.data(), output.size() * sizeof(int16_t)});
            // 同步返回后才能复用缓冲。取消不发布本步或部分latent，也不执行下一张图。
            if (cancelled(cancel)) return result;
            if (progress) progress(step * 4 + graph + 1, request.steps * 4);
            if (cancelled(cancel)) return result;
        }
        {
            PerformanceScope timer(PerformanceMetric::HostMath);
            haremVelocity(request.height, request.width, predicted, request.velocityScale, velocity);
            eulerFlowStep(request.height, request.width, latent, velocity, sigmas[step], sigmas[step + 1],
                          next, FlowGridContract::Harem1MP);
            latent.swap(next);
        }
        result.completedSteps = step + 1;
    }
    if (cancelled(cancel)) return result;
    if (latent.size() != count) throw std::runtime_error("Harem sampler result shape mismatch");
    result.modelLatent = std::move(latent);
    result.completed = true;
    return result;
}
}  // namespace kiyori::anima
