#pragma once

#include <cstddef>
#include <cstdint>
#include <vector>

namespace kiyori::anima {
// 4032-token Harem专用连续shift=3时间表。仅使用已固定6/8/10/12步AMOD，不能插值成任意步数。
std::vector<float> haremSigmas(size_t steps);
// 供执行入口在加载/恢复图前验证元数据，不分配虚假tensor或触发一次计算来探测尺度。
void validateHaremQuantizationScale(float scale);
// 所有尺度均由已经核验身份的图元数据提供，零点固定为0。
// FP32乘倒数、最近整数且中点远离0、饱和INT16；不承诺与封闭程序浮点舍入逐位相同。
void haremPatchInput(size_t height, size_t width, const std::vector<float>& latent,
                     float scale, std::vector<int16_t>& output);
void haremContextInput(const std::vector<float>& context, float scale, std::vector<int16_t>& output);
// 输入在图中实际参与ADD，不能将其删除；当前配方显式提供256个INT16零。
void haremAuxiliaryInput(std::vector<int16_t>& output);
void haremVelocity(size_t height, size_t width, const std::vector<int16_t>& patches,
                    float scale, std::vector<float>& output);
// 复用Flow唯一的Wan latent仿射变换，随后NCHW->NHWC及按指定VAE桶的尺度量化。
void haremVaeInput(size_t height, size_t width, const std::vector<float>& latent,
                   float scale, std::vector<int16_t>& output);
// VAE输出为NHWC RGB，规范[-1,1]域经钳制后舍入为RGB888，不包含编码/发布文件副作用。
void haremVaeRgb(size_t height, size_t width, const std::vector<int16_t>& decoded,
                 float scale, std::vector<uint8_t>& output);
}  // namespace kiyori::anima
