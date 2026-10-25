#include "neuron_backend.h"
#include "attention_host_kernels.h"

#include <cmath>
#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
class Session final : public BlockSession {
public:
    Session(NeuronRuntime runtime, size_t rows, LoadedBlock loaded, NeuronPartition partition, size_t block)
        : runtime_(std::move(runtime)), rows_(rows), loaded_(std::move(loaded)), partition_(partition), block_(block) {
        for (size_t index = 0; index < 3; ++index) {
            require(loaded_.hostWeights[index].first.size() == 256 * 2048
                        && loaded_.hostWeights[index].second.size() == 3 * 2048 * 256, "invalid loaded host weights");
        }
        const size_t count = partition_ == NeuronPartition::HostQk ? 5 : 3;
        for (size_t index = 0; index < 5; ++index) {
            require(index < count ? loaded_.compiled[index] && !loaded_.compiled[index]->empty()
                                  : !loaded_.compiled[index], "compiled branches differ from explicit profile");
        }
        for (const auto& weight : loaded_.qkNorm) {
            require(partition_ == NeuronPartition::HostQk ? weight.size() == 128 : weight.empty(),
                    "QK weights differ from explicit profile");
            for (float value : weight) require(std::isfinite(value), "non-finite loaded QK weight");
        }
    }
    const std::array<BranchWeights, 3>& hostWeights() const override { return loaded_.hostWeights; }
    void execute(Branch branch, const BranchInputs& inputs, std::vector<float>& output) override {
        const size_t index = static_cast<size_t>(branch);
        require(index < 3 && index == next_, "Neuron block branches must execute once in order");
        require(inputs.rows == rows_ && inputs.normalized.size() == rows_ * 2048, "Neuron branch grid mismatch");
        if (partition_ == NeuronPartition::HostQk) {
            executeHostQk(branch, inputs, output);
            ++next_;
            return;
        }
        std::vector<const std::vector<float>*> values{&inputs.normalized};
        if (branch == Branch::SelfAttention) {
            require(inputs.cosine.size() == rows_ * 64 && inputs.sine.size() == rows_ * 64, "Neuron RoPE boundary mismatch");
            values.push_back(&inputs.cosine);
            values.push_back(&inputs.sine);
        } else if (branch == Branch::CrossAttention) {
            require(inputs.context.size() == 512 * 1024, "Neuron context boundary mismatch");
            values.push_back(&inputs.context);
        }
        std::vector<size_t> bytes;
        for (const auto* value : values) bytes.push_back(value->size() * sizeof(float));
        // 每次只恢复一个分支；同步执行及 execution 释放完成后释放 compilation/model，
        // 避免把同层三个设备图同时驻留。输入文件仍由当前层 lease 保留。
        NeuronGraph graph(runtime_, loaded_.compiled[index], std::move(bytes), rows_ * 2048 * sizeof(float),
                          {static_cast<int>(block_), static_cast<int>(index)});
        graph.execute(values, output);
        ++next_;
    }
private:
    void run(size_t index, const std::vector<const std::vector<float>*>& values,
             size_t outputElements, std::vector<float>& output) {
        std::vector<size_t> bytes;
        for (const auto* value : values) bytes.push_back(value->size() * sizeof(float));
        NeuronGraph graph(runtime_, loaded_.compiled[index], std::move(bytes), outputElements * sizeof(float),
                          {static_cast<int>(block_), static_cast<int>(index)});
        graph.execute(values, output);
    }
    void executeHostQk(Branch branch, const BranchInputs& inputs, std::vector<float>& output) {
        if (branch == Branch::Mlp) {
            run(4, {&inputs.normalized}, rows_ * 2048, output);
            return;
        }
        const bool self = branch == Branch::SelfAttention;
        require(self ? inputs.cosine.size() == rows_ * 64 && inputs.sine.size() == rows_ * 64
                     : inputs.context.size() == 512 * 1024, "split attention boundary mismatch");
        const size_t keyRows = self ? rows_ : 512;
        const size_t queryCount = rows_ * 2048, keyCount = keyRows * 2048;
        std::vector<const std::vector<float>*> inputsPre{&inputs.normalized};
        if (!self) inputsPre.push_back(&inputs.context);
        std::vector<float> packed;
        // run 返回前释放前半图，归一化和后半图期间不保留其设备句柄。
        run(self ? 0 : 2, inputsPre, queryCount + keyCount * 2, packed);
        std::vector<float> query(packed.begin(), packed.begin() + queryCount);
        std::vector<float> key(packed.begin() + queryCount, packed.begin() + queryCount + keyCount);
        std::vector<float> value(packed.begin() + queryCount + keyCount, packed.end());
        std::vector<float>().swap(packed);
        std::vector<float> normalizedQ, normalizedK;
        const std::vector<float> empty;
        const size_t normIndex = self ? 0 : 2;
        prepareAttentionQk(self ? AttentionKind::Self : AttentionKind::Cross, rows_, keyRows,
                           query, key, loaded_.qkNorm[normIndex], loaded_.qkNorm[normIndex + 1],
                           self ? inputs.cosine : empty, self ? inputs.sine : empty, normalizedQ, normalizedK);
        std::vector<float>().swap(query);
        std::vector<float>().swap(key);
        run(self ? 1 : 3, {&normalizedQ, &normalizedK, &value}, queryCount, output);
    }
    NeuronRuntime runtime_;
    size_t rows_, next_ = 0;
    LoadedBlock loaded_;
    NeuronPartition partition_;
    size_t block_;
};
}  // namespace

NeuronBlockBackend::NeuronBlockBackend(NeuronRuntime runtime, size_t height, size_t width, BlockLoader loader,
                                     NeuronPartition partition)
    : runtime_(std::move(runtime)), rows_(0), loader_(std::move(loader)), partition_(partition) {
    require(height >= 2 && height <= 64 && width >= 2 && width <= 64
                && height % 2 == 0 && width % 2 == 0 && static_cast<bool>(loader_), "invalid Neuron backend configuration");
    require(partition == NeuronPartition::HostModulation || partition == NeuronPartition::HostQk,
            "unknown Neuron partition profile");
    rows_ = height * width / 4;
}
std::unique_ptr<BlockSession> NeuronBlockBackend::open(size_t block) {
    require(block < 28, "Neuron block index exceeds official 2B structure");
    return std::make_unique<Session>(runtime_, rows_, loader_(block), partition_, block);
}
}  // namespace kiyori::anima
