#include "neuron_backend.h"
#include "attention_host_kernels.h"
#include "performance_counters.h"

#include <cmath>
#include <stdexcept>
#include <utility>

namespace kiyori::anima {
struct CachedNeuronBlock {
    LoadedBlock loaded;
    std::array<std::unique_ptr<NeuronGraph>, 5> graphs;
    bool resident = false;
};
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
class Session final : public BlockSession {
public:
    Session(NeuronRuntime runtime, size_t rows, std::shared_ptr<CachedNeuronBlock> state,
            NeuronPartition partition, size_t block, std::shared_ptr<size_t> graphCount, size_t graphLimit)
        : runtime_(std::move(runtime)), rows_(rows), state_(std::move(state)), loaded_(state_->loaded),
          partition_(partition), block_(block), graphCount_(std::move(graphCount)), graphLimit_(graphLimit) {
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
        // 未准入驻留策略的图仍然同步执行并立即释放，execution 始终不跨调用保留。
        run(index, values, rows_ * 2048, output);
        ++next_;
    }
private:
    void run(size_t index, const std::vector<const std::vector<float>*>& values,
             size_t outputElements, std::vector<float>& output) {
        std::vector<size_t> bytes;
        for (const auto* value : values) bytes.push_back(value->size() * sizeof(float));
        auto& cached = state_->graphs[index];
        if (cached) {
            { PerformanceScope hit(PerformanceMetric::GraphCacheHit); }
            cached->execute(values, output); return;
        }
        if (state_->resident && *graphCount_ < graphLimit_) {
            auto graph = std::make_unique<NeuronGraph>(runtime_, loaded_.compiled[index], std::move(bytes),
                outputElements * sizeof(float), NeuronGraphLocation{static_cast<int>(block_), static_cast<int>(index)});
            graph->execute(values, output);
            cached = std::move(graph);
            ++*graphCount_;
            return;
        }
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
        // 输入/输出只借用到同步 run 返回；只有显式准入的 compilation/model 可以保留。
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
    std::shared_ptr<CachedNeuronBlock> state_;
    const LoadedBlock& loaded_;
    NeuronPartition partition_;
    size_t block_;
    std::shared_ptr<size_t> graphCount_;
    size_t graphLimit_;
};
}  // namespace

NeuronBlockBackend::NeuronBlockBackend(NeuronRuntime runtime, size_t height, size_t width, BlockLoader loader,
                                     NeuronPartition partition, BlockCacheLimits cache)
    : runtime_(std::move(runtime)), rows_(0), loader_(std::move(loader)), partition_(partition), limits_(cache),
      graphCount_(std::make_shared<size_t>(0)) {
    require(height >= 2 && height <= 64 && width >= 2 && width <= 64
                && height % 2 == 0 && width % 2 == 0 && static_cast<bool>(loader_), "invalid Neuron backend configuration");
    require(partition == NeuronPartition::HostModulation || partition == NeuronPartition::HostQk,
            "unknown Neuron partition profile");
    rows_ = height * width / 4;
    require(cache.assetBytes <= 1024ULL * 1024 * 1024 && cache.graphs <= 140,
            "Neuron cache exceeds explicit memory policy");
}
NeuronBlockBackend::~NeuronBlockBackend() = default;
std::unique_ptr<BlockSession> NeuronBlockBackend::open(size_t block) {
    require(block < 28, "Neuron block index exceeds official 2B structure");
    auto state = cached_[block];
    if (state) { PerformanceScope hit(PerformanceMetric::AssetCacheHit); }
    if (!state) {
        state = std::make_shared<CachedNeuronBlock>();
        state->loaded = loader_(block);
        size_t bytes = 0;
        for (const auto& weight : state->loaded.hostWeights)
            bytes += (weight.first.size() + weight.second.size()) * sizeof(float);
        for (const auto& weight : state->loaded.qkNorm) bytes += weight.size() * sizeof(float);
        for (const auto& compiled : state->loaded.compiled) if (compiled) bytes += compiled->size();
        // 不驱逐已固定驻留的前缀，避免后续层把下轮会复用的句柄全部冲掉。
        state->resident = bytes <= limits_.assetBytes - assetBytes_;
        if (state->resident) { cached_[block] = state; assetBytes_ += bytes; }
    }
    return std::make_unique<Session>(runtime_, rows_, std::move(state), partition_, block, graphCount_, limits_.graphs);
}
}  // namespace kiyori::anima
