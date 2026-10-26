#include "harem_generation_pipeline.h"
#include "flow_host_kernels.h"
#include "harem_text_encoder.h"
#include "harem_host_kernels.h"
#include "neuron_harem_backend.h"
#include "neuron_harem_vae.h"
#include "host_parallel.h"

#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
bool cancelled(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
void validate(const HaremAssets& assets, const HaremGenerationRequest& request) {
    const auto elements = flowLatentElements(request.height, request.width, FlowGridContract::Harem1MP);
    require(assets.canvas().height == request.height && assets.canvas().width == request.width &&
            assets.steps() == request.steps && (request.steps == 8 || request.steps == 12) &&
            request.threads >= 1 && request.threads <= 8 && request.noise.size() == elements &&
            !request.qwenIds.empty() && request.qwenIds.size() <= 512 && !request.t5Ids.empty() &&
            request.t5Ids.size() <= 256 && request.t5Weights.size() == request.t5Ids.size(),
            "Harem generation request mismatch");
    for (auto id : request.qwenIds) require(id < 151936 && id != 151643, "Harem Qwen token invalid");
    for (auto id : request.t5Ids) require(id < 32128, "Harem T5 token invalid");
    for (auto value : request.t5Weights) require(std::isfinite(value), "Harem T5 weight invalid");
    require(request.t5Ids.back() == 1 && request.t5Weights.back() == 1, "Harem T5 EOS required");
    for (auto value : request.noise) require(std::isfinite(value), "Harem initial noise invalid");
}
}  // namespace

std::optional<std::vector<float>> encodeHaremCondition(const HaremAssets& assets, const HaremGenerationRequest& request,
    const std::atomic_bool& cancel, const GenerationObserver& observer) {
    validate(assets, request);
    if (cancelled(cancel)) return std::nullopt;
    auto weights = assets.textWeights();
    if (observer) observer(GenerationPhase::TextEncoder, 0, 28);
    auto qwen = encodeHaremQwen(*weights, request.qwenIds, request.threads, cancel, [&](size_t count) {
        if (observer) observer(GenerationPhase::TextEncoder, count, 28);
    });
    if (!qwen || cancelled(cancel)) return std::nullopt;
    if (observer) observer(GenerationPhase::Adapter, 0, 7);
    auto adapter = encodeHaremAdapter(*weights, qwen->hidden, request.t5Ids, request.t5Weights, request.threads, cancel,
        [&](size_t count) { if (observer) observer(GenerationPhase::Adapter, count, 7); });
    if (!adapter || cancelled(cancel)) return std::nullopt;
    return std::move(adapter->context);
}

std::optional<HaremImageGeneration> generateHaremImage(const HaremAssets& assets, const HaremGenerationRequest& request,
    const std::string& adapterLibrary, const std::atomic_bool& cancel, const GenerationObserver& observer) {
    validate(assets, request);
    if (cancelled(cancel)) return std::nullopt;
    // 先检查唯一指定的adapter，避免不支持的现场先执行完整CPU文本网络。
    NeuronRuntime runtime(adapterLibrary);
    HaremImageGeneration result;
    result.neuron = runtime.version(); result.devices = runtime.deviceNames();
    result.height = request.height * 8; result.width = request.width * 8;
    auto context = encodeHaremCondition(assets, request, cancel, observer);
    if (!context || cancelled(cancel)) return std::nullopt;
    std::vector<float> latent;
    {
        HostParallelScope hostThreads(request.threads);
        auto modulations = assets.modulations();
        auto positions = assets.positions();
        if (cancelled(cancel)) return std::nullopt;
        NeuronHaremBackend backend(runtime, HaremSourceLoader([&](size_t graph) { return assets.denoiseSource(graph); }),
                                   HaremAssets::DenoiseSourceBytes);
        const auto scales = assets.denoiseScales();
        auto sampled = sampleHarem({request.height, request.width, request.steps, scales.patch, scales.context, scales.velocity},
            request.noise, *context, *modulations, positions.cosine, positions.sine, backend, cancel,
            [&](size_t done, size_t total) { if (observer) observer(GenerationPhase::Diffusion, done, total); });
        if (!sampled.completed || cancelled(cancel)) return std::nullopt;
        latent = std::move(sampled.modelLatent);
        // 映射和驱动句柄以及AMOD/RoPE/桥接缓冲在进入VAE前全部释放，避免峰值重叠。
    }
    context.reset();
    if (cancelled(cancel)) return std::nullopt;
    if (observer) observer(GenerationPhase::Vae, 0, 1);
    const auto scales = assets.decodeScales();
    NeuronHaremVae decoder(runtime, {request.height, request.width, scales.input, scales.output, assets.canvas().vaeBytes},
                          HaremVaeSourceLoader([&] { return assets.decodeSource(); }));
    auto rgb = decoder.decode(latent, cancel);
    if (!rgb || cancelled(cancel)) return std::nullopt;
    if (observer) observer(GenerationPhase::Vae, 1, 1);
    if (cancelled(cancel)) return std::nullopt;
    require(rgb->size() == result.height * result.width * 3, "Harem completed RGB extent mismatch");
    result.rgb = std::move(*rgb);
    return result;
}
}  // namespace kiyori::anima
