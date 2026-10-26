#pragma once

#include <cstddef>
#include <vector>

namespace kiyori::anima {
enum class FlowGridContract { Legacy, Harem1MP, HaremTiled };
// 显式区分旧模型、五个4032-token画布及有界全局分块网格；旧入口不接受高分辨率网格。
size_t flowLatentElements(size_t height, size_t width, FlowGridContract contract);
// 固定蒸馏配方：CFG=1，shift=3，1000 点离散 Flow 表，8 或 12 步 Euler。
// 随机噪声由任务 owner 提供；这里不拥有 seed、模型或任务状态。
std::vector<float> flowSigmas(size_t steps);
void eulerFlowStep(size_t height, size_t width, const std::vector<float>& latent,
                   const std::vector<float>& velocity, float sigma, float sigmaNext,
                   std::vector<float>& output);
void eulerFlowStep(size_t height, size_t width, const std::vector<float>& latent,
                   const std::vector<float>& velocity, float sigma, float sigmaNext,
                   std::vector<float>& output, FlowGridContract contract);
// [1,16,H,W] -> Wan21 [1,16,1,H,W]，存储连续且元素数量不变。
void modelToVaeLatent(size_t height, size_t width, const std::vector<float>& latent,
                      std::vector<float>& output);
void modelToVaeLatent(size_t height, size_t width, const std::vector<float>& latent,
                      std::vector<float>& output, FlowGridContract contract);
}  // namespace kiyori::anima
