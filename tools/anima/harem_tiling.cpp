#include "harem_tiling.h"
#include "flow_host_kernels.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) { if (!condition) throw std::runtime_error(message); }
bool stopped(const std::atomic_bool& cancel) { return cancel.load(std::memory_order_relaxed); }
void grid(size_t height, size_t width) {
    require(height >= 2 && width >= 2 && height <= 512 && width <= 512 && height % 2 == 0 && width % 2 == 0,
            "Harem tiled global grid invalid");
}
std::vector<size_t> axis(size_t extent, size_t tile, size_t overlap) {
    require(extent >= tile && overlap >= 2 && overlap % 2 == 0 && overlap < tile / 2,
            "Harem tiled overlap/extent invalid");
    if (extent == tile) return {0};
    const auto distance = extent - tile, stride = tile - overlap;
    const auto intervals = (distance + stride - 1) / stride;
    std::vector<size_t> positions;
    // 均匀分配端点，向下取偶数；最后原点精确触及边界，避免最后一块只移动2格。
    for (size_t index = 0; index <= intervals; ++index) positions.push_back((distance * index / intervals) & ~size_t{1});
    return positions;
}
void validate(const HaremTilingPlan& plan) {
    grid(plan.height, plan.width);
    require(!plan.tiles.empty() && plan.tiles.size() <= 64, "Harem tiled plan count invalid");
    const auto& first = plan.tiles.front();
    const auto expected = planHaremTiles(plan.height, plan.width, first.height, first.width, plan.overlap);
    require(plan.tiles.size() == expected.tiles.size(), "Harem tiled plan coverage invalid");
    for (size_t index = 0; index < plan.tiles.size(); ++index) {
        const auto& a = plan.tiles[index]; const auto& b = expected.tiles[index];
        require(a.top == b.top && a.left == b.left && a.height == b.height && a.width == b.width,
                "Harem tiled plan identity invalid");
    }
}
size_t weight(size_t position, size_t extent, size_t overlap) {
    return std::min({position + 1, extent - position, overlap});
}
int16_t quantize(double value, float scale) {
    return static_cast<int16_t>(std::clamp(std::round(value / static_cast<double>(scale)), -32768., 32767.));
}
}  // namespace

HaremTilingPlan planHaremTiles(size_t height, size_t width, size_t tileHeight, size_t tileWidth, size_t overlap) {
    grid(height, width);
    flowLatentElements(tileHeight, tileWidth, FlowGridContract::Harem1MP);
    const auto ys = axis(height, tileHeight, overlap), xs = axis(width, tileWidth, overlap);
    require(ys.size() * xs.size() <= 64, "Harem tiled plan count invalid");
    HaremTilingPlan result{height, width, overlap, {}};
    for (auto y : ys) for (auto x : xs) result.tiles.push_back({y, x, tileHeight, tileWidth});
    return result;
}
HaremTilingPlan bestHaremTiles(size_t height, size_t width, size_t overlap) {
    grid(height, width);
    require(overlap >= 2 && overlap % 2 == 0, "Harem tiled overlap/extent invalid");
    std::optional<HaremTilingPlan> best;
    constexpr std::array<std::array<size_t, 2>, 5> canvases{{{144, 112}, {112, 144}, {168, 96}, {96, 168}, {126, 128}}};
    for (const auto& canvas : canvases) {
        if (height < canvas[0] || width < canvas[1] || overlap >= std::min(canvas[0], canvas[1]) / 2) continue;
        auto plan = planHaremTiles(height, width, canvas[0], canvas[1], overlap);
        if (!best || plan.tiles.size() < best->tiles.size()) best = std::move(plan);
    }
    require(best.has_value(), "Harem tiled canvas has no compiled bucket");
    return std::move(*best);
}

HaremTilePositions haremTilePositions(const HaremTilingPlan& plan, size_t index, float cosineScale, float sineScale) {
    validate(plan);
    require(index < plan.tiles.size(), "Harem tiled index invalid");
    for (auto scale : {cosineScale, sineScale})
        require(std::isfinite(scale) && scale >= 1. / 32767 && scale <= 1, "Harem tiled RoPE scale invalid");
    const auto& tile = plan.tiles[index];
    const size_t h = tile.height / 2, w = tile.width / 2;
    HaremTilePositions result{std::vector<int16_t>(4032 * 128), std::vector<int16_t>(4032 * 128)};
    const double base = 10000 * std::pow(4., 42. / 40);
    std::vector<std::array<int16_t, 42>> rows(h), columns(w);
    for (size_t frequency = 0; frequency < 21; ++frequency) {
        const double omega = 1. / std::pow(base, static_cast<double>(frequency) / 21);
        for (size_t y = 0; y < h; ++y) {
            const auto angle = static_cast<double>(tile.top / 2 + y) * omega;
            rows[y][frequency] = quantize(std::cos(angle), cosineScale);
            rows[y][frequency + 21] = quantize(std::sin(angle), sineScale);
        }
        for (size_t x = 0; x < w; ++x) {
            const auto angle = static_cast<double>(tile.left / 2 + x) * omega;
            columns[x][frequency] = quantize(std::cos(angle), cosineScale);
            columns[x][frequency + 21] = quantize(std::sin(angle), sineScale);
        }
    }
    for (size_t y = 0; y < h; ++y) for (size_t x = 0; x < w; ++x) {
        const size_t start = (y * w + x) * 128;
        for (size_t half : {0u, 64u}) {
            std::fill_n(result.cosine.begin() + start + half, 22, quantize(1, cosineScale));
            for (size_t k = 0; k < 21; ++k) {
                result.cosine[start + half + 22 + k] = rows[y][k];
                result.sine[start + half + 22 + k] = rows[y][k + 21];
                result.cosine[start + half + 43 + k] = columns[x][k];
                result.sine[start + half + 43 + k] = columns[x][k + 21];
            }
        }
    }
    return result;
}

size_t haremTiledElements(const HaremTilingPlan& plan) {
    validate(plan);
    return 16 * plan.height * plan.width;
}

std::optional<std::vector<float>> blendHaremTileVelocity(const HaremTilingPlan& plan, const std::vector<float>& latent,
    const HaremTilePredictor& predict, const std::atomic_bool& cancel, const std::function<void(size_t, size_t)>& progress) {
    validate(plan);
    const size_t plane = plan.height * plan.width;
    require(latent.size() == 16 * plane && static_cast<bool>(predict), "Harem tiled predictor/input invalid");
    for (auto value : latent) require(std::isfinite(value), "Harem tiled non-finite input");
    if (stopped(cancel)) return std::nullopt;
    std::vector<double> sum(16 * plane, 0), weights(plane, 0);
    if (progress) progress(0, plan.tiles.size());
    for (size_t index = 0; index < plan.tiles.size(); ++index) {
        if (stopped(cancel)) return std::nullopt;
        const auto& tile = plan.tiles[index]; const size_t local = tile.height * tile.width;
        std::vector<float> input(16 * local);
        for (size_t c = 0; c < 16; ++c) for (size_t y = 0; y < tile.height; ++y)
            std::copy_n(latent.begin() + c * plane + (tile.top + y) * plan.width + tile.left, tile.width,
                        input.begin() + c * local + y * tile.width);
        auto velocity = predict(tile, input);
        if (stopped(cancel)) return std::nullopt;
        require(velocity.size() == input.size(), "Harem tiled prediction size invalid");
        for (auto value : velocity) require(std::isfinite(value), "Harem tiled non-finite prediction");
        for (size_t y = 0; y < tile.height; ++y) for (size_t x = 0; x < tile.width; ++x) {
            const auto global = (tile.top + y) * plan.width + tile.left + x;
            const double factor = static_cast<double>(weight(y, tile.height, plan.overlap) * weight(x, tile.width, plan.overlap));
            weights[global] += factor;
            for (size_t c = 0; c < 16; ++c) sum[c * plane + global] += static_cast<double>(velocity[c * local + y * tile.width + x]) * factor;
        }
        if (progress) progress(index + 1, plan.tiles.size());
    }
    if (stopped(cancel)) return std::nullopt;
    std::vector<float> output(latent.size());
    for (size_t i = 0; i < plane; ++i) {
        require(weights[i] > 0, "Harem tiled uncovered coordinate");
        for (size_t c = 0; c < 16; ++c) output[c * plane + i] = static_cast<float>(sum[c * plane + i] / weights[i]);
    }
    if (stopped(cancel)) return std::nullopt;
    return output;
}
}  // namespace kiyori::anima
