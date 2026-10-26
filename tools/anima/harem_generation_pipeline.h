#pragma once

#include "generation_pipeline.h"
#include "harem_assets.h"
#include "harem_tiling.h"

namespace kiyori::anima {
struct HaremGenerationRequest {
    std::vector<uint32_t> qwenIds, t5Ids;
    std::vector<float> t5Weights, noise;
    size_t height = 144, width = 112, steps = 8;  // 默认896×1152像素，7:9。
    int threads = 4;
};
struct HaremImageGeneration {
    size_t height = 0, width = 0;  // 实际像素尺寸。
    std::vector<uint8_t> rgb;
    NeuronVersion neuron;
    std::vector<std::string> devices;
};
std::optional<std::vector<float>> encodeHaremCondition(const HaremAssets& assets, const HaremGenerationRequest& request,
    const std::atomic_bool& cancel, const GenerationObserver& observer = {});
// 原始文本、四图与VAE的唯一串行接线；模型lease与发布图片仍归Android owner。
// 不接收替代执行器，不自动换模型/设备，取消与错误不返回中间图片。
std::optional<HaremImageGeneration> generateHaremImage(const HaremAssets& assets, const HaremGenerationRequest& request,
    const std::string& adapterLibrary, const std::atomic_bool& cancel, const GenerationObserver& observer = {});
struct HaremHighResolutionRequest {
    HaremGenerationRequest composition;
    HaremTilingPlan plan;
    std::vector<float> refinementNoise;
    size_t firstRefinementStep;  // 同一AMOD配方的尾段起点；不能替换成另一个步数配方。
};
// 先1MP构图，再高分辨率重叠去噪与分块VAE。当前仅原生验证入口，Android UI尚未开放。
std::optional<HaremImageGeneration> generateHaremHighResolutionImage(const HaremAssets& assets,
    const HaremHighResolutionRequest& request, const std::string& adapterLibrary,
    const std::atomic_bool& cancel, const GenerationObserver& observer = {});
}  // namespace kiyori::anima
