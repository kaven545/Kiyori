#pragma once

#include <atomic>
#include <optional>
#include <string>
#include <vector>

namespace kiyori::anima {
struct CpuGraphInput {
    std::string name;
    std::vector<int> shape;
    const std::vector<float>* values = nullptr;
};
struct CpuGraphOutput {
    std::vector<float> values;
    int actualBackend = -1;
    double loadSeconds = 0, forwardSeconds = 0;
    float estimatedMemoryMB = 0;
};
// 调用方持有模型 lease 并验证摘要。每次调用只持有一个 FP32 CPU session，
// 执行前后检查取消；不在驱动计算途中释放资源，不发布部分输出。
std::optional<CpuGraphOutput> runCpuGraph(const std::string& path,
    const std::vector<CpuGraphInput>& inputs, const std::string& outputName,
    const std::vector<int>& outputShape, int threads, const std::atomic_bool& cancel);
}  // namespace kiyori::anima
