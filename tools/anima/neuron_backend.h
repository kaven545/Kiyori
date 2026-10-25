#pragma once

#include "engine_core.h"
#include "neuron_runtime.h"

namespace kiyori::anima {
enum class NeuronPartition { HostModulation, HostQk };
struct LoadedBlock {
    std::array<BranchWeights, 3> hostWeights;
    // HostModulation: self/cross/mlp；HostQk: self.pre/self.post/cross.pre/cross.post/mlp。
    std::array<std::shared_ptr<const std::vector<uint8_t>>, 5> compiled;
    std::array<std::vector<float>, 4> qkNorm;  // self.q/self.k/cross.q/cross.k，HostQk 独有。
};
// 模型 owner 在交付前核对来源、层号、shape、原始布局与整文件摘要；不能交付未验证下载。
using BlockLoader = std::function<LoadedBlock(size_t)>;
// 按首次访问固定驻留；140 张图顺序环流时，小 LRU 会每步全量失效。
// 字节上限仅涵盖自有模型源数据，vendor compilation 的实际占用由设备诊断另行核验。
struct BlockCacheLimits { size_t assetBytes = 0; size_t graphs = 0; };
struct CachedNeuronBlock;

class NeuronBlockBackend final : public BlockBackend {
public:
    NeuronBlockBackend(NeuronRuntime runtime, size_t latentHeight, size_t latentWidth, BlockLoader loader,
                       NeuronPartition partition = NeuronPartition::HostModulation,
                       BlockCacheLimits cache = {});
    ~NeuronBlockBackend();
    std::unique_ptr<BlockSession> open(size_t block) override;
private:
    NeuronRuntime runtime_;
    size_t rows_;
    BlockLoader loader_;
    NeuronPartition partition_;
    BlockCacheLimits limits_;
    size_t assetBytes_ = 0;
    std::shared_ptr<size_t> graphCount_;
    std::array<std::shared_ptr<CachedNeuronBlock>, 28> cached_;
};
}  // namespace kiyori::anima
