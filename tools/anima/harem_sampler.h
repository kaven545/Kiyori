#pragma once

#include "harem_modulations.h"

#include <atomic>
#include <functional>
#include <vector>

namespace kiyori::anima {
// 四图后端只同步借用字节；测试可显式注入合成实现，产品不得在失败后切换后端。
class HaremBackend {
public:
    virtual ~HaremBackend() = default;
    virtual void execute(size_t graph, const std::vector<NeuronInputBytes>& inputs, NeuronOutputBytes output) = 0;
};
struct HaremSamplingRequest {
    size_t height, width, steps;
    float patchScale, contextScale, velocityScale;
};
struct HaremSamplingResult {
    bool completed = false;
    size_t completedSteps = 0;
    // 未完成/取消时恒为空；此处是扩散域latent，VAE仿射只能在解码入口做一次。
    std::vector<float> modelLatent;
};
using HaremProgress = std::function<void(size_t completedGraphs, size_t totalGraphs)>;
// 来源、canvas与AMOD/RoPE文件身份由模型lease owner先验证。每请求使用一个串行后端，
// 退出其作用域释放去噪图后才进入VAE；取消不声称中断尚未返回的驱动compute。
HaremSamplingResult sampleHarem(const HaremSamplingRequest& request,
    const std::vector<float>& noise, const std::vector<float>& context,
    const HaremModulations& modulations, const std::vector<int16_t>& cosine, const std::vector<int16_t>& sine,
    HaremBackend& backend, const std::atomic_bool& cancel, const HaremProgress& progress = {});
}  // namespace kiyori::anima
