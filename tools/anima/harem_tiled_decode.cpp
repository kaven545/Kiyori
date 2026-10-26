#include "harem_tiled_decode.h"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
bool stopped(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
size_t ramp(size_t position, size_t extent, size_t overlap) {
    return std::min({position + 1, extent - position, overlap});
}
}  // namespace

std::optional<std::vector<uint8_t>> decodeHaremTiles(const HaremTilingPlan& plan,
    const std::vector<float>& modelLatent, const HaremTileDecoder& decode, const std::atomic_bool& cancel,
    const std::function<void(size_t, size_t)>& progress) {
    const auto elements = haremTiledElements(plan);
    require(modelLatent.size() == elements && static_cast<bool>(decode), "Harem tiled VAE input mismatch");
    for (const auto value : modelLatent) require(std::isfinite(value), "Harem tiled VAE latent invalid");
    // 先检查上界：单像素最多64块，最大合法权重(62*8)^2，RGB累积仍在uint32内。
    // 使用整数缓冲避免高分辨率解码再常驻三通道FP64数组。
    const uint64_t bound = uint64_t(plan.tiles.size()) * (plan.overlap * 8) * (plan.overlap * 8) * 255;
    require(bound <= std::numeric_limits<uint32_t>::max(), "Harem tiled VAE weight bound exceeded");
    if (stopped(cancel)) return std::nullopt;
    const size_t height = plan.height * 8, width = plan.width * 8, pixels = height * width;
    std::vector<uint32_t> sums(pixels * 3, 0), weights(pixels, 0);
    if (progress) progress(0, plan.tiles.size());
    for (size_t index = 0; index < plan.tiles.size(); ++index) {
        if (stopped(cancel)) return std::nullopt;
        const auto& tile = plan.tiles[index];
        const size_t localPixels = tile.height * tile.width, localHeight = tile.height * 8, localWidth = tile.width * 8;
        std::vector<float> local(localPixels * 16);
        for (size_t channel = 0; channel < 16; ++channel) {
            for (size_t y = 0; y < tile.height; ++y) {
                const auto source = modelLatent.begin() + channel * plan.height * plan.width +
                                    (tile.top + y) * plan.width + tile.left;
                std::copy_n(source, tile.width, local.begin() + channel * localPixels + y * tile.width);
            }
        }
        auto rgb = decode(tile, local);
        if (stopped(cancel) || !rgb) return std::nullopt;
        require(rgb->size() == localPixels * 64 * 3, "Harem tiled VAE RGB extent mismatch");
        for (size_t y = 0; y < localHeight; ++y) {
            if (stopped(cancel)) return std::nullopt;
            const auto wy = ramp(y, localHeight, plan.overlap * 8);
            for (size_t x = 0; x < localWidth; ++x) {
                const auto weight = static_cast<uint32_t>(wy * ramp(x, localWidth, plan.overlap * 8));
                const auto target = (tile.top * 8 + y) * width + tile.left * 8 + x;
                weights[target] += weight;
                for (size_t c = 0; c < 3; ++c) sums[target * 3 + c] += (*rgb)[(y * localWidth + x) * 3 + c] * weight;
            }
        }
        if (progress) progress(index + 1, plan.tiles.size());
    }
    if (stopped(cancel)) return std::nullopt;
    std::vector<uint8_t> result(pixels * 3);
    for (size_t y = 0; y < height; ++y) {
        if (stopped(cancel)) return std::nullopt;
        for (size_t x = 0; x < width; ++x) {
            const auto pixel = y * width + x;
            require(weights[pixel] != 0, "Harem tiled VAE uncovered pixel");
            for (size_t c = 0; c < 3; ++c) {
                result[pixel * 3 + c] = static_cast<uint8_t>((uint64_t(sums[pixel * 3 + c]) + weights[pixel] / 2) / weights[pixel]);
            }
        }
    }
    if (stopped(cancel)) return std::nullopt;
    return result;
}
}  // namespace kiyori::anima
