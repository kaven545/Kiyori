#pragma once

#include "neuron_compiled_source.h"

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
class NeuronByteGraph;
// 仅用于受限诊断；-1/-1 表示独立图，其余必须为28层/五图中的固定编号。
struct NeuronGraphLocation { int block = -1; int graph = -1; };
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
    friend class NeuronByteGraph;
};

struct NeuronInputBytes { const void* data; size_t size; };
struct NeuronOutputBytes { void* data; size_t size; };
struct NeuronLogicalOutput {
    std::vector<uint32_t> dimensions;
    size_t elementBytes;
};

// 给显式量化/多 IO 后端使用；上层负责已验证的 dtype、尺度、布局和图路由。
// 此处只借用原始缓冲区，不转换精度、不自动 padding、不选择其他设备。
class NeuronByteGraph {
public:
    NeuronByteGraph(const NeuronRuntime& runtime, std::shared_ptr<const std::vector<uint8_t>> compiled,
                    std::vector<size_t> inputBytes, std::vector<size_t> outputBytes,
                    std::vector<NeuronLogicalOutput> logicalOutputs = {}, NeuronGraphLocation location = {});
    NeuronByteGraph(const NeuronRuntime& runtime, NeuronCompiledSource compiled,
                    std::vector<size_t> inputBytes, std::vector<size_t> outputBytes,
                    std::vector<NeuronLogicalOutput> logicalOutputs = {}, NeuronGraphLocation location = {});
    ~NeuronByteGraph();
    NeuronByteGraph(const NeuronByteGraph&) = delete;
    NeuronByteGraph& operator=(const NeuronByteGraph&) = delete;
    // 同步执行，缓冲区至少活到返回；输出不得与任何输入或其他输出重叠。
    // 原始字节没有通用的 NaN 哨兵，调用方必须核验对应 dtype 的输出与成功条件。
    void execute(const std::vector<NeuronInputBytes>& inputs, const std::vector<NeuronOutputBytes>& outputs);
private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};

class NeuronGraph {
public:
    // 已核验的 DLA 原始字节由模型 owner 提供，保留至 graph 释放；不在此重新选择模型。
    // 边界大小来自已审计清单，当前仅接收无额外 padding 的 FP32 输入/输出。
    NeuronGraph(const NeuronRuntime& runtime, std::shared_ptr<const std::vector<uint8_t>> compiled,
                std::vector<size_t> inputBytes, size_t outputBytes, NeuronGraphLocation location = {});
    ~NeuronGraph();
    NeuronGraph(const NeuronGraph&) = delete;
    NeuronGraph& operator=(const NeuronGraph&) = delete;
    void execute(const std::vector<const std::vector<float>*>& inputs, std::vector<float>& output);
private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};
}  // namespace kiyori::anima
