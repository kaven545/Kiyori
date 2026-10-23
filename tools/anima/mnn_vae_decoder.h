#pragma once

#include <atomic>
#include <optional>
#include <string>
#include <vector>

namespace kiyori::anima {
struct VaeDecoding {
    std::vector<float> raw;
    int actualBackend = -1;
    double loadSeconds = 0, forwardSeconds = 0;
    float estimatedMemoryMB = 0;
};
// 固定 Wan T=1 的 512 档，FP32 CPU；输入已经过 Flow latent 反缩放。
// 取消只在同步边界生效，空 optional 不携带部分图像。
std::optional<VaeDecoding> decodeVae(const std::string& file, const std::vector<float>& latent,
    int threads, const std::atomic_bool& cancel);
}  // namespace kiyori::anima
