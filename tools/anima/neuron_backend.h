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

class NeuronBlockBackend final : public BlockBackend {
public:
    NeuronBlockBackend(NeuronRuntime runtime, size_t latentHeight, size_t latentWidth, BlockLoader loader,
                       NeuronPartition partition = NeuronPartition::HostModulation);
    std::unique_ptr<BlockSession> open(size_t block) override;
private:
    NeuronRuntime runtime_;
    size_t rows_;
    BlockLoader loader_;
    NeuronPartition partition_;
};
}  // namespace kiyori::anima
