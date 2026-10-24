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
// 文件摘要/安装事务/lease 由模型 owner 验证，必须在调用全程保持文件不变。
struct QwenModelFiles {
    std::string embedding, finalNorm;
    std::array<std::string, 28> layers;
    EmbeddingStorage embeddingStorage = EmbeddingStorage::BF16;
};
struct QwenEncoding {
    size_t tokens = 0;
    std::vector<float> hidden;
    std::vector<int> actualCpuBackends;
    double loadSeconds = 0, forwardSeconds = 0;
    // MNN 自报 session 估计值；不是进程 RSS 或设备峰值。
    float maximumEstimatedMemoryMB = 0;
};

// 固定 batch=1、1..512 非 padding token、FP32 MNN CPU；每层释放后才加载下一层。
// 同步执行边界观察取消，空 optional 不发布部分 hidden；驱动计算期间不强行释放。
// observer 在该层 MNN 资源释放后调用，异常直接传播，不更换后端。
std::optional<QwenEncoding> encodeQwen(
    const QwenModelFiles& files, const std::vector<uint32_t>& ids, int threads,
    const std::atomic_bool& cancel, const std::function<void(size_t)>& observer = {});
}  // namespace kiyori::anima
