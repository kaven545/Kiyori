#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace kiyori::anima {
struct NeuronVersion {
    uint8_t major, minor, patch;
};
class NeuronGraph;
// 显式指定唯一 adapter 路径；不扫描候选库、不回退 CPU/GPU、不直接访问 /dev/apusys。
// 同一 runtime/graph 实例串行调用。Android 的 linker namespace 可达性仍需真机验证。
class NeuronRuntime {
public:
    explicit NeuronRuntime(const std::string& libraryPath);
    NeuronVersion version() const;
    std::vector<std::string> deviceNames() const;
private:
    struct Impl;
    std::shared_ptr<Impl> impl_;
    friend class NeuronGraph;
};

class NeuronGraph {
public:
    // 已核验的 DLA 原始字节由模型 owner 提供，保留至 graph 释放；不在此重新选择模型。
    // 边界大小来自已审计清单，当前仅接收无额外 padding 的 FP32 输入/输出。
    NeuronGraph(const NeuronRuntime& runtime, std::shared_ptr<const std::vector<uint8_t>> compiled,
                std::vector<size_t> inputBytes, size_t outputBytes);
    ~NeuronGraph();
    NeuronGraph(const NeuronGraph&) = delete;
    NeuronGraph& operator=(const NeuronGraph&) = delete;
    void execute(const std::vector<const std::vector<float>*>& inputs, std::vector<float>& output);
private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};
}  // namespace kiyori::anima
