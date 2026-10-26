#pragma once

#include "harem_text_weights.h"
#include <atomic>
#include <functional>
#include <optional>

namespace kiyori::anima {
struct HaremTextMetrics {
    double loadSeconds = 0, computeSeconds = 0;
    std::vector<int> actualCpuBackends;
};
struct HaremQwenEncoding {
    std::vector<float> hidden;
    HaremTextMetrics metrics;
};
struct HaremAdapterEncoding {
    std::vector<float> output, context;
    HaremTextMetrics metrics;
};

// 固定CPU FP32表达式，每层释放权重与图后才观察进度；不改调用者的executor配置。
// 同步计算前后取消，空optional不发布中间hidden/context；异常直接传播。
std::optional<HaremQwenEncoding> encodeHaremQwen(const HaremTextWeights& weights,
    const std::vector<uint32_t>& ids, int threads, const std::atomic_bool& cancel,
    const std::function<void(size_t)>& observer = {});
std::optional<HaremAdapterEncoding> encodeHaremAdapter(const HaremTextWeights& weights,
    const std::vector<float>& source, const std::vector<uint32_t>& ids, const std::vector<float>& tokenWeights,
    int threads, const std::atomic_bool& cancel, const std::function<void(size_t)>& observer = {});
}  // namespace kiyori::anima
