#pragma once

#include "neuron_runtime.h"

#include <atomic>
#include <functional>
#include <optional>

namespace kiyori::anima {
struct HaremVaeConfig {
    size_t height, width;
    float inputScale, outputScale;
    size_t sourceByteLimit;  // 逻辑源尺寸；文件映射不是同等私有堆驻留，也不含vendor分配。
};
using HaremVaeLoader = std::function<std::shared_ptr<const std::vector<uint8_t>>()>;
using HaremVaeSourceLoader = std::function<NeuronCompiledSource()>;
// 请求局部、串行使用。模型lease owner先核对来源、VAE桶和DLA身份；
// 创建此解码器前必须释放去噪后端，不持有第二份业务/任务状态。
class NeuronHaremVae {
public:
    NeuronHaremVae(NeuronRuntime runtime, HaremVaeConfig config, HaremVaeLoader loader);
    NeuronHaremVae(NeuronRuntime runtime, HaremVaeConfig config, HaremVaeSourceLoader loader);
    ~NeuronHaremVae();
    // 只接收扩散域latent。取消不提供RGB，异常原样传播；不切换CPU/GPU。
    std::optional<std::vector<uint8_t>> decode(const std::vector<float>& modelLatent, const std::atomic_bool& cancel);
private:
    NeuronRuntime runtime_;
    HaremVaeConfig config_;
    HaremVaeSourceLoader loader_;
    std::unique_ptr<NeuronByteGraph> graph_;
    bool failed_ = false;
};
}  // namespace kiyori::anima
