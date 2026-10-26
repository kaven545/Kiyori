#include "neuron_harem_vae.h"
#include "harem_host_kernels.h"
#include "flow_host_kernels.h"
#include "performance_counters.h"

#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
void require(bool value, const char* message) { if (!value) throw std::runtime_error(message); }
bool cancelled(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
HaremVaeSourceLoader ownedLoader(HaremVaeLoader loader) {
    if (!loader) return {};
    return [loader = std::move(loader)] { return NeuronCompiledSource(loader()); };
}
}  // namespace

NeuronHaremVae::NeuronHaremVae(NeuronRuntime runtime, HaremVaeConfig config, HaremVaeLoader loader)
    : NeuronHaremVae(std::move(runtime), config, ownedLoader(std::move(loader))) {}

NeuronHaremVae::NeuronHaremVae(NeuronRuntime runtime, HaremVaeConfig config, HaremVaeSourceLoader loader)
    : runtime_(std::move(runtime)), config_(config), loader_(std::move(loader)) {
    flowLatentElements(config_.height, config_.width, FlowGridContract::Harem1MP);
    validateHaremQuantizationScale(config_.inputScale);
    validateHaremQuantizationScale(config_.outputScale);
    // 当前五份冻结VAE DLA均约27MB，不允许错误路由把数百MB的DiT当解码器驻留。
    require(loader_ && config_.sourceByteLimit > 0 && config_.sourceByteLimit <= 64 * 1024 * 1024,
            "invalid Harem VAE source residency policy");
}
NeuronHaremVae::~NeuronHaremVae() = default;

std::optional<std::vector<uint8_t>> NeuronHaremVae::decode(
    const std::vector<float>& modelLatent, const std::atomic_bool& cancel) {
    require(!failed_, "Harem VAE cannot continue after failure");
    try {
        if (cancelled(cancel)) return std::nullopt;
        std::vector<int16_t> input;
        {
            PerformanceScope timer(PerformanceMetric::HostMath);
            // 这里是唯一仿射入口；sampler返回扩散域latent，不能预先转成VAE域后再传入。
            haremVaeInput(config_.height, config_.width, modelLatent, config_.inputScale, input);
        }
        if (cancelled(cancel)) return std::nullopt;
        std::vector<int16_t> decoded(config_.height * config_.width * 64 * 3);
        if (!graph_) {
            PerformanceScope timer(PerformanceMetric::VaeLoad);
            auto compiled = loader_();
            require(!compiled.empty() && compiled.size() <= config_.sourceByteLimit,
                    "Harem VAE exceeds explicit source residency limit");
            if (cancelled(cancel)) return std::nullopt;
            graph_ = std::make_unique<NeuronByteGraph>(runtime_, std::move(compiled),
                std::vector<size_t>{input.size() * sizeof(int16_t)},
                std::vector<size_t>{decoded.size() * sizeof(int16_t)},
                std::vector<NeuronLogicalOutput>{}, NeuronGraphLocation{-1, 4});
        } else {
            PerformanceScope hit(PerformanceMetric::GraphCacheHit);
        }
        if (cancelled(cancel)) return std::nullopt;
        {
            PerformanceScope timer(PerformanceMetric::VaeCompute);
            graph_->execute({{input.data(), input.size() * sizeof(int16_t)}},
                            {{decoded.data(), decoded.size() * sizeof(int16_t)}});
        }
        if (cancelled(cancel)) return std::nullopt;
        std::vector<uint8_t> rgb;
        {
            PerformanceScope timer(PerformanceMetric::HostMath);
            haremVaeRgb(config_.height, config_.width, decoded, config_.outputScale, rgb);
        }
        if (cancelled(cancel)) return std::nullopt;
        return rgb;
    } catch (...) {
        failed_ = true;
        throw;
    }
}
}  // namespace kiyori::anima
