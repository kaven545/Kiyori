#pragma once

#include "harem_tiling.h"

namespace kiyori::anima {
// 输入是扩散域NCHW16。回调复用同一编译桶的VAE，负责且仅负责一次Wan变换。
using HaremTileDecoder = std::function<std::optional<std::vector<uint8_t>>(
    const HaremTile&, const std::vector<float>&)>;
// 像素域正权重融合；取消或异常不返回部分图片，不执行缩放或隐式换桶。
std::optional<std::vector<uint8_t>> decodeHaremTiles(const HaremTilingPlan& plan,
    const std::vector<float>& modelLatent, const HaremTileDecoder& decode, const std::atomic_bool& cancel,
    const std::function<void(size_t, size_t)>& progress = {});
}  // namespace kiyori::anima
