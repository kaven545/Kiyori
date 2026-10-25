#include "generation_pipeline.h"
#include "mnn_vae_decoder.h"
#include "host_parallel.h"

#include <algorithm>
#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void validate(const GenerationRequest& request) {
    if ((request.steps != 8 && request.steps != 12) || request.threads < 1 || request.threads > 8 ||
        request.qwenIds.empty() || request.qwenIds.size() > 512 || request.t5Ids.empty() ||
        request.t5Ids.size() > 512 || request.t5Weights.size() != request.t5Ids.size() ||
        request.noise.size() != 16 * 64 * 64) throw std::runtime_error("invalid Anima generation request");
    // 151643 是排除的 EOS；其后的 added tokens 仍有合法 embedding 行。
    // 与 Rust 分词器和 Qwen 执行器保持同一边界，避免合法提示词在进入模型前被误拒绝。
    for (auto id : request.qwenIds) if (id >= 151936 || id == 151643) throw std::runtime_error("invalid Qwen token");
    for (auto id : request.t5Ids) if (id >= 32128) throw std::runtime_error("invalid T5 token");
    for (auto weight : request.t5Weights) if (!std::isfinite(weight)) throw std::runtime_error("invalid T5 weight");
    if (request.t5Ids.back() != 1 || request.t5Weights.back() != 1) throw std::runtime_error("T5 EOS required");
    for (auto value : request.noise) if (!std::isfinite(value)) throw std::runtime_error("invalid initial noise");
}
}

std::optional<std::vector<float>> encodeCondition(const PackageAssets& assets, const GenerationRequest& request,
    const std::atomic_bool& cancel, const GenerationObserver& observer) {
    validate(request);
    if (cancel.load()) return std::nullopt;
    if (observer) observer(GenerationPhase::TextEncoder, 0, 28);
    auto qwen = encodeQwen(assets.qwenFiles(), request.qwenIds, request.threads, cancel, [&](size_t count) {
        if (observer) observer(GenerationPhase::TextEncoder, count, 28);
    });
    if (!qwen || cancel.load()) return std::nullopt;
    if (observer) observer(GenerationPhase::Adapter, 0, 7);
    auto adapter = encodeAdapter(assets.adapterFiles(), qwen->hidden, request.t5Ids, request.t5Weights,
        request.threads, cancel, [&](size_t count) {
            if (observer) observer(GenerationPhase::Adapter, count, 7);
        });
    if (!adapter || cancel.load()) return std::nullopt;
    return std::move(adapter->context);
}

std::optional<ImageGeneration> generateImage(const PackageAssets& assets, const GenerationRequest& request,
    const std::string& adapterLibrary, const std::atomic_bool& cancel, const GenerationObserver& observer) {
    validate(request);
    if (cancel.load()) return std::nullopt;
    // 先检查实际运行时，避免不支持的设备在耗时编码后才报错。
    NeuronRuntime runtime(adapterLibrary);
    ImageGeneration result;
    result.neuron = runtime.version();
    result.devices = runtime.deviceNames();
    auto condition = encodeCondition(assets, request, cancel, observer);
    if (!condition || cancel.load()) return std::nullopt;
    std::vector<float> vaeLatent;
    {
        HostParallelScope hostThreads(request.threads);
        auto outer = assets.loadOuter();
        NeuronBlockBackend backend(runtime, 64, 64, [&](size_t block) { return assets.loadBlock(block); },
            NeuronPartition::HostQk, request.cacheEnabled ? BlockCacheLimits{512ULL * 1024 * 1024, 20} : BlockCacheLimits{});
        if (observer) observer(GenerationPhase::Diffusion, 0, request.steps * 84);
        auto sampled = sampleFlow(64, 64, request.steps, request.noise, *condition, outer, backend, cancel,
            [&](const EngineProgress& progress) {
                if (observer) observer(GenerationPhase::Diffusion,
                    progress.step * 84 + progress.block * 3 + static_cast<size_t>(progress.branch) + 1, progress.steps * 84);
            });
        if (!sampled.completed || cancel.load()) return std::nullopt;
        vaeLatent = std::move(sampled.vaeLatent);
        // VAE 只需最终 latent；先释放约 71 MiB 的 DiT outer 权重及采样临时量，
        // 避免其存活期与解码器的大型会话重叠。同步采样已结束，设备不再借用这些内存。
    }
    condition.reset();
    if (observer) observer(GenerationPhase::Vae, 0, 1);
    auto decoded = decodeVae(assets.vaeFile(), vaeLatent, request.threads, cancel);
    if (!decoded || cancel.load()) return std::nullopt;
    constexpr size_t pixels = 512 * 512;
    result.rgb.resize(pixels * 3);
    for (size_t pixel = 0; pixel < pixels; ++pixel) {
        for (size_t channel = 0; channel < 3; ++channel) {
            const float normalized = std::clamp((decoded->raw[channel * pixels + pixel] + 1.0f) * 0.5f, 0.0f, 1.0f);
            result.rgb[pixel * 3 + channel] = static_cast<uint8_t>(normalized * 255.0f);
        }
    }
    if (cancel.load()) return std::nullopt;
    if (observer) observer(GenerationPhase::Vae, 1, 1);
    return result;
}
}  // namespace kiyori::anima
