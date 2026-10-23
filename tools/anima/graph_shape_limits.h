#pragma once

#include <cstdint>
#include <stdexcept>
#include <vector>

namespace kiyori::anima {
constexpr uint64_t maxGraphTensorElements = 64ULL * 1024 * 1024;
inline uint64_t checkedGraphElements(const std::vector<uint32_t>& dimensions) {
    if (dimensions.size() > 4) throw std::runtime_error("invalid graph tensor rank");
    uint64_t elements = 1;
    for (uint32_t dimension : dimensions) {
        // Q/K/V 单输出会超过旧的逐轴 100 万限制。改为先除后乘的总预算检查，
        // 同时拒绝零维度和乘积溢出；与运行时 256 MiB FP32 边界上限相符。
        if (!dimension || dimension > maxGraphTensorElements / elements)
            throw std::runtime_error("graph tensor exceeds element budget");
        elements *= dimension;
    }
    return elements;
}
}  // namespace kiyori::anima
