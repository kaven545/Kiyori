#pragma once

#include "embedding_storage.h"

#include <array>
#include <atomic>
#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <vector>

namespace kiyori::anima {
struct AdapterModelFiles {
    std::string embedding, finalProjection;
    std::array<std::string, 6> layers;
    EmbeddingStorage embeddingStorage = EmbeddingStorage::BF16;
    size_t contextTokens = 512;
};
struct AdapterEncoding {
    std::vector<float> output, context;
    std::vector<int> actualCpuBackends;
    double loadSeconds = 0, forwardSeconds = 0;
    float maximumEstimatedMemoryMB = 0;
};
// source 为真实长度 [1,Q,1024]，target IDs/weights 对齐且包含一次 EOS。
// 输出先乘 T5 权重，再补零至 files.contextTokens（256 或 512），不能在 Adapter 前补 token。
std::optional<AdapterEncoding> encodeAdapter(const AdapterModelFiles& files,
    const std::vector<float>& source, const std::vector<uint32_t>& ids, const std::vector<float>& weights,
    int threads, const std::atomic_bool& cancel, const std::function<void(size_t)>& observer = {});
}  // namespace kiyori::anima
