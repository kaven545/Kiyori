#pragma once

#include "package_assets.h"

namespace kiyori::anima {
enum class GenerationPhase { TextEncoder = 1, Adapter = 2, Diffusion = 3, Vae = 4 };
using GenerationObserver = std::function<void(GenerationPhase, size_t, size_t)>;
struct GenerationRequest {
    std::vector<uint32_t> qwenIds, t5Ids;
    std::vector<float> t5Weights, noise;
    size_t steps = 8;
    int threads = 4;
    bool cacheEnabled = true;
};
struct ImageGeneration {
    std::vector<uint8_t> rgb;
    NeuronVersion neuron;
    std::vector<std::string> devices;
};

std::optional<std::vector<float>> encodeCondition(const PackageAssets& assets, const GenerationRequest& request,
    const std::atomic_bool& cancel, const GenerationObserver& observer = {});
// 模型 lease 由 Android worker 持有。明确唯一 Neuron adapter，异常原样上报；不切换执行设备。
std::optional<ImageGeneration> generateImage(const PackageAssets& assets, const GenerationRequest& request,
    const std::string& adapterLibrary, const std::atomic_bool& cancel, const GenerationObserver& observer = {});
}  // namespace kiyori::anima
