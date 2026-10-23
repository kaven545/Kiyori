#pragma once

#include <array>
#include <cstddef>
#include <vector>

namespace kiyori::anima {
// 固定官方 2B 结构，顺序对应 dit_reference.OUTER_NAMES；由模型 owner 验证文件并加载。
using DitOuterWeights = std::array<std::vector<float>, 7>;
struct DitPrepared {
    size_t latentHeight = 0, latentWidth = 0;
    std::vector<float> image, embedding, sharedAdaln, cosine, sine;
};

// 当前只开放 512 档以内的偶数 latent 网格；不会静默更改尺寸或模型。
DitPrepared prepareDit(size_t height, size_t width, float sigma,
                       const std::vector<float>& latent, const DitOuterWeights& weights);
// prepared 由 prepareDit 产生，blockOutput 是经过 28 个块的 FP32 残差。
void finishDit(const DitPrepared& prepared, const std::vector<float>& blockOutput,
               const DitOuterWeights& weights, std::vector<float>& prediction);
}  // namespace kiyori::anima
