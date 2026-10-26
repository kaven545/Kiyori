#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <optional>
#include <vector>

namespace kiyori::anima {
struct HaremTile {
    size_t top, left, height, width;  // 全部为latent坐标，原点与尺寸均按2对齐。
};
struct HaremTilingPlan {
    size_t height, width, overlap;
    std::vector<HaremTile> tiles;
};
// 只规划五种真实编译桶。限制4096像素边长；不隐式缩放、补边或修改请求尺寸。
HaremTilingPlan planHaremTiles(size_t height, size_t width, size_t tileHeight, size_t tileWidth, size_t overlap);
HaremTilingPlan bestHaremTiles(size_t height, size_t width, size_t overlap = 16);
size_t haremTiledElements(const HaremTilingPlan& plan);
struct HaremTilePositions { std::vector<int16_t> cosine, sine; };
// 与固定Cosmos T/H/W频率合同相同；按全局patch坐标生成，不能给每块重复局部原点。
HaremTilePositions haremTilePositions(const HaremTilingPlan& plan, size_t tile, float cosineScale, float sineScale);
using HaremTilePredictor = std::function<std::vector<float>(const HaremTile&, const std::vector<float>&)>;
// 回调同步返回一块NCHW16速度；这里只做预测融合，不拥有sigma、seed、模型或文件发布。
// 所有块读取同一份const全局latent，禁止在块间更新latent而改变后续块的输入。
std::optional<std::vector<float>> blendHaremTileVelocity(const HaremTilingPlan& plan, const std::vector<float>& latent,
    const HaremTilePredictor& predict, const std::atomic_bool& cancel,
    const std::function<void(size_t, size_t)>& progress = {});
}  // namespace kiyori::anima
