#include "harem_generation_pipeline.h"
#include "flow_host_kernels.h"
#include "harem_text_encoder.h"
#include "harem_host_kernels.h"
#include "neuron_harem_backend.h"
#include "neuron_harem_vae.h"
#include "host_parallel.h"
#include "harem_tiled_sampler.h"
#include "harem_tiled_decode.h"

#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
bool cancelled(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
void validate(const HaremAssets& assets, const HaremGenerationRequest& request) {
    const auto elements = flowLatentElements(request.height, request.width, FlowGridContract::Harem1MP);
    require(assets.canvas().height == request.height && assets.canvas().width == request.width &&
            assets.steps() == request.steps && HaremModulations::supports(request.steps) &&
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
std::optional<HaremImageGeneration> generateHaremHighResolutionImage(const HaremAssets& assets,
    const HaremHighResolutionRequest& request, const std::string& adapterLibrary,
    const std::atomic_bool& cancel, const GenerationObserver& observer) {
    const auto& composition = request.composition;
    validate(assets, composition);
    const auto elements = haremTiledElements(request.plan);
    require(request.plan.height >= composition.height && request.plan.width >= composition.width &&
            (request.plan.height > composition.height || request.plan.width > composition.width) &&
            request.refinementNoise.size() == elements && request.firstRefinementStep > 0 &&
            request.firstRefinementStep < composition.steps, "Harem high resolution request mismatch");
    for (auto value : request.refinementNoise) require(std::isfinite(value), "Harem refinement noise invalid");
    if (cancelled(cancel)) return std::nullopt;
    // 派生同一lease的只读桶；文本、AMOD、四个DiT和任务状态仍只有一份。
    const auto& tile = request.plan.tiles.front();
    auto tileAssets = assets.canvasView(tile.height, tile.width);
    NeuronRuntime runtime(adapterLibrary);
    HaremImageGeneration result;
    result.neuron = runtime.version(); result.devices = runtime.deviceNames();
    result.height = request.plan.height * 8; result.width = request.plan.width * 8;
    auto context = encodeHaremCondition(assets, composition, cancel, observer);
    if (!context || cancelled(cancel)) return std::nullopt;
    std::vector<float> latent;
    {
        HostParallelScope hostThreads(composition.threads);
        auto modulations = assets.modulations();
        auto positions = assets.positions();
        if (cancelled(cancel)) return std::nullopt;
        NeuronHaremBackend backend(runtime, HaremSourceLoader([&](size_t graph) { return assets.denoiseSource(graph); }),
                                   HaremAssets::DenoiseSourceBytes);
        const auto scales = assets.denoiseScales();
        const auto positionScales = assets.positionScales();
        const size_t baseGraphs = composition.steps * 4;
        const size_t total = baseGraphs + (composition.steps - request.firstRefinementStep) * request.plan.tiles.size() * 4;
        auto base = sampleHarem({composition.height, composition.width, composition.steps, scales.patch, scales.context, scales.velocity},
            composition.noise, *context, *modulations, positions.cosine, positions.sine, backend, cancel,
            [&](size_t done, size_t) { if (observer) observer(GenerationPhase::Diffusion, done, total); });
        if (!base.completed || cancelled(cancel)) return std::nullopt;
        // 尾段progress的0事件已由base末事件覆盖，避免进度重复/回退。
        auto refined = refineHaremTiledFlow({request.plan, composition.steps, request.firstRefinementStep,
                scales.patch, scales.context, scales.velocity, positionScales[0], positionScales[1]},
            composition.height, composition.width, base.modelLatent, request.refinementNoise, *context, *modulations,
            backend, cancel, [&](size_t done, size_t) {
                if (done && observer) observer(GenerationPhase::Diffusion, baseGraphs + done, total);
            });
        if (!refined.completed || cancelled(cancel)) return std::nullopt;
        latent = std::move(refined.modelLatent);
        // base、AMOD、RoPE和全部DiT驱动/映射在解码之前释放，禁止与VAE峰值重叠。
    }
    context.reset();
    if (cancelled(cancel)) return std::nullopt;
    const auto scales = tileAssets.decodeScales();
    NeuronHaremVae decoder(runtime, {tile.height, tile.width, scales.input, scales.output, tileAssets.canvas().vaeBytes},
        HaremVaeSourceLoader([&] { return tileAssets.decodeSource(); }));
    auto rgb = decodeHaremTiles(request.plan, latent,
        [&](const HaremTile&, const std::vector<float>& input) { return decoder.decode(input, cancel); }, cancel,
        [&](size_t done, size_t total) { if (observer) observer(GenerationPhase::Vae, done, total); });
    if (!rgb || cancelled(cancel)) return std::nullopt;
    require(rgb->size() == result.height * result.width * 3, "Harem high resolution RGB extent mismatch");
    result.rgb = std::move(*rgb);
    return result;
}
}  // namespace kiyori::anima
