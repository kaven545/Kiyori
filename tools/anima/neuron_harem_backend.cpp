#include "neuron_harem_backend.h"
#include "performance_counters.h"

#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
void require(bool value, const char* message) {
    if (!value) throw std::runtime_error(message);
}
HaremSourceLoader ownedLoader(HaremGraphLoader loader) {
    if (!loader) return {};
    return [loader = std::move(loader)](size_t graph) { return NeuronCompiledSource(loader(graph)); };
}
std::vector<size_t> boundaries(size_t graph) {
    require(graph < 4, "invalid Harem graph index");
    std::vector<size_t> result{4032 * (graph == 0 ? 68u : 2048u) * 2, 256 * 1024 * 2, 256 * 2};
    result.insert(result.end(), graph == 3 ? 65 : 63, 2048 * 2);
    result.insert(result.end(), 2, 4032 * 128 * 2);
    return result;
}
}  // namespace

NeuronHaremBackend::NeuronHaremBackend(NeuronRuntime runtime, HaremGraphLoader loader, size_t sourceByteLimit)
    : NeuronHaremBackend(std::move(runtime), ownedLoader(std::move(loader)), sourceByteLimit) {}

NeuronHaremBackend::NeuronHaremBackend(NeuronRuntime runtime, HaremSourceLoader loader, size_t sourceByteLimit)
    : runtime_(std::move(runtime)), loader_(std::move(loader)), limit_(sourceByteLimit) {
    require(static_cast<bool>(loader_) && limit_ > 0 && limit_ <= 2ULL * 1024 * 1024 * 1024,
            "invalid Harem source residency policy");
}
NeuronHaremBackend::~NeuronHaremBackend() = default;

void NeuronHaremBackend::execute(size_t graph, const std::vector<NeuronInputBytes>& inputs, NeuronOutputBytes output) {
    require(!failed_, "Harem backend cannot continue after failure");
    try {
        const auto bytes = boundaries(graph);
        require(inputs.size() == bytes.size(), "Harem graph input count mismatch");
        for (size_t index = 0; index < inputs.size(); ++index)
            require(inputs[index].data && inputs[index].size == bytes[index], "Harem graph input boundary mismatch");
        const size_t outputBytes = 4032 * (graph == 3 ? 64u : 2048u) * 2;
        require(output.data && output.size == outputBytes, "Harem graph output boundary mismatch");
        auto& cached = graphs_[graph];
        if (!cached) {
            auto compiled = loader_(graph);
            require(!compiled.empty() && compiled.size() <= limit_ - resident_,
                    "Harem graph exceeds explicit source residency limit");
            const auto size = compiled.size();
            std::vector<NeuronLogicalOutput> logicalOutputs;
            if (graph == 3) logicalOutputs.push_back({{4032, 64}, 2});
            cached = std::make_unique<NeuronByteGraph>(runtime_, std::move(compiled), bytes,
                std::vector<size_t>{outputBytes}, std::move(logicalOutputs),
                NeuronGraphLocation{-1, static_cast<int>(graph)});
            resident_ += size;
        } else {
            PerformanceScope hit(PerformanceMetric::GraphCacheHit);
        }
        cached->execute(inputs, {output});
    } catch (...) {
        // 一个请求只走一次图链；失败后不能复用可能部分执行的状态或自动重试。
        failed_ = true;
        throw;
    }
}
}  // namespace kiyori::anima
