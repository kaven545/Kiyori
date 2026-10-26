#pragma once

#include "harem_sampler.h"
#include "harem_tiling.h"

namespace kiyori::anima {
struct HaremTiledSamplingRequest {
    HaremTilingPlan plan;
    size_t steps, firstStep;  // 固定AMOD的真实全局索引；不把尾段当作新的短配方。
    float patchScale, contextScale, velocityScale, cosineScale, sineScale;
};
// 输入输出始终为扩散域NCHW16；双线性align_corners=false，随后Flow信号/噪声混合。
// sigma由调用方从同一固定AMOD时间表选取；不拥有随机数或提示词状态。
std::vector<float> prepareHaremRefinement(size_t baseHeight, size_t baseWidth, const std::vector<float>& baseLatent,
    const HaremTilingPlan& plan, const std::vector<float>& noise, float sigma);
// 所有tile共享一个串行四图后端，调用者在完成/取消/异常后统一释放，不自动切换设备或配方。
HaremSamplingResult sampleHaremTiledFlow(const HaremTiledSamplingRequest& request,
    const std::vector<float>& initialLatent, const std::vector<float>& context, const HaremModulations& modulations,
    HaremBackend& backend, const std::atomic_bool& cancel, const HaremProgress& progress = {});
HaremSamplingResult refineHaremTiledFlow(const HaremTiledSamplingRequest& request,
    size_t baseHeight, size_t baseWidth, const std::vector<float>& baseLatent, const std::vector<float>& noise,
    const std::vector<float>& context, const HaremModulations& modulations, HaremBackend& backend,
    const std::atomic_bool& cancel, const HaremProgress& progress = {});
}  // namespace kiyori::anima
