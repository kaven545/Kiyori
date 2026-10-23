#pragma once

#include <cstddef>
#include <vector>

namespace kiyori::anima {
// 固定蒸馏配方：CFG=1，shift=3，1000 点离散 Flow 表，8 或 12 步 Euler。
// 随机噪声由任务 owner 提供；这里不拥有 seed、模型或任务状态。
std::vector<float> flowSigmas(size_t steps);
void eulerFlowStep(size_t height, size_t width, const std::vector<float>& latent,
                   const std::vector<float>& velocity, float sigma, float sigmaNext,
                   std::vector<float>& output);
// [1,16,H,W] -> Wan21 [1,16,1,H,W]，存储连续且元素数量不变。
void modelToVaeLatent(size_t height, size_t width, const std::vector<float>& latent,
                      std::vector<float>& output);
}  // namespace kiyori::anima
