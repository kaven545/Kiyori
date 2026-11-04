// SPDX-License-Identifier: CC-BY-NC-4.0
// Part of the standalone Local Dream derived engine; not linked into the Android application process.
#pragma once

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <functional>
#include <initializer_list>
#include <limits>
#include <stdexcept>
#include <vector>

namespace kiyori::anima_qnn {

// 这里只融合卷积 VAE 的重叠解码；不参与 DiT 预测、随机数或采样器状态。
// 所有解码块读取同一份 const 潜空间，不放大或裁剪最终画布。
struct NativeCanvas {
    size_t width, height;
    std::vector<size_t> xs, ys;
};

inline void require(bool condition, const char* reason) {
    if (!condition) throw std::invalid_argument(reason);
}

inline bool nativeFinite(const float* values, size_t elements) {
    if (!values || elements == 0) return false;
    for (size_t i = 0; i < elements; ++i)
        if (!std::isfinite(values[i])) return false;
    return true;
}

inline bool nativeTensorShape(std::uint32_t rank, const std::uint32_t* dimensions,
    std::initializer_list<std::uint32_t> expected) {
    // 元素总数相同不代表 NCHW 语义相同，尤其是横竖画布互换。
    return dimensions && expected.size() > 0 && rank == expected.size() &&
        std::equal(expected.begin(), expected.end(), dimensions);
}

inline bool nativeAnimaLatentShape(std::uint32_t rank, const std::uint32_t* dimensions,
    std::uint32_t height, std::uint32_t width, bool singleFrame) {
    // 原始 Anima DiT 是 NCTHW 单帧，原生多图模型是 NCHW；T=1 不改变连续内存顺序。
    // 不接受任意同元素数量的布局，也不把视频帧或转置画布当作静态图输入。
    return singleFrame ? nativeTensorShape(rank, dimensions, {1, 16, 1, height, width}) :
        nativeTensorShape(rank, dimensions, {1, 16, height, width});
}

inline std::vector<size_t> nativeOrigins(size_t extent, size_t tile) {
    require(extent >= tile, "ANIMA_NATIVE_CANVAS_INVALID");
    if (extent == tile) return {0};
    const size_t distance = extent - tile;
    const size_t intervals = (distance + tile * 3 / 4 - 1) / (tile * 3 / 4);
    std::vector<size_t> result;
    for (size_t i = 0; i <= intervals; ++i) result.push_back(i * distance / intervals);
    return result;
}

inline NativeCanvas nativeCanvas(size_t width, size_t height) {
    require(width >= 1024 && height >= 1024 && width <= 4096 && height <= 4096 &&
        width % 8 == 0 && height % 8 == 0 && width * height <= 4 * 1024 * 1024,
        "ANIMA_NATIVE_CANVAS_INVALID");
    return {width, height, nativeOrigins(width / 8, 128), nativeOrigins(height / 8, 128)};
}

inline float nativeAxisWeight(size_t coordinate, size_t tile, const std::vector<size_t>& origins,
    size_t index, size_t scale) {
    float result = 1.f;
    if (index > 0) {
        const float fade = static_cast<float>((tile - (origins[index] - origins[index - 1]) * scale)) / 2.f;
        result = std::min(result, (static_cast<float>(coordinate) + .5f) / fade);
    }
    if (index + 1 < origins.size()) {
        const float fade = static_cast<float>((tile - (origins[index + 1] - origins[index]) * scale)) / 2.f;
        result = std::min(result, (static_cast<float>(tile - coordinate) - .5f) / fade);
    }
    return result;
}

using NativeCheck = std::function<void()>;
using NativeTile = std::function<void(const std::vector<float>&, float, std::vector<float>&)>;

inline std::vector<float> fuseNativeDecodeTiles(const NativeCanvas& canvas, const float* latent,
    size_t elements, const NativeTile& evaluate, const NativeCheck& check) {
    // 输入恒为 NCHW16；QNN 图始终只收到 16×128×128，不把整张大画布越界交给固定图。
    const auto verified = nativeCanvas(canvas.width, canvas.height);
    require(canvas.xs == verified.xs && canvas.ys == verified.ys && latent != nullptr &&
        elements == 16 * (canvas.width / 8) * (canvas.height / 8) && evaluate, "ANIMA_NATIVE_BOUNDARY_INVALID");
    const size_t width = canvas.width / 8, height = canvas.height / 8;
    constexpr size_t tile = 1024, scale = 8, channels = 3;
    const size_t outWidth = width * scale, outHeight = height * scale;
    const size_t outPlane = outWidth * outHeight;
    for (size_t i = 0; i < elements; ++i)
        require(std::isfinite(latent[i]), "ANIMA_NATIVE_NONFINITE_INPUT");
    std::vector<double> accumulated(channels * outPlane, 0), weights(outPlane, 0);
    std::vector<float> input(16 * 128 * 128), output(channels * tile * tile);
    for (size_t yi = 0; yi < canvas.ys.size(); ++yi) for (size_t xi = 0; xi < canvas.xs.size(); ++xi) {
        if (check) check();
        const size_t x = canvas.xs[xi], y = canvas.ys[yi];
        for (size_t c = 0; c < 16; ++c) for (size_t row = 0; row < 128; ++row)
            std::copy_n(latent + c * width * height + (y + row) * width + x, 128,
                input.begin() + c * 128 * 128 + row * 128);
        std::fill(output.begin(), output.end(), std::numeric_limits<float>::quiet_NaN());
        evaluate(input, 0.f, output);
        if (check) check();
        require(output.size() == channels * tile * tile, "ANIMA_NATIVE_TILE_SIZE_INVALID");
        for (float value : output) require(std::isfinite(value), "ANIMA_NATIVE_NONFINITE_OUTPUT");
        for (size_t row = 0; row < tile; ++row) {
            if (check && row % 32 == 0) check();
            const float wy = nativeAxisWeight(row, tile, canvas.ys, yi, scale);
            for (size_t column = 0; column < tile; ++column) {
                const double weight = static_cast<double>(wy) * nativeAxisWeight(column, tile, canvas.xs, xi, scale);
                const size_t destination = (y * scale + row) * outWidth + x * scale + column;
                weights[destination] += weight;
                for (size_t c = 0; c < channels; ++c)
                    accumulated[c * outPlane + destination] += output[c * tile * tile + row * tile + column] * weight;
            }
        }
    }
    std::vector<float> result(channels * outPlane);
    for (size_t i = 0; i < outPlane; ++i) {
        if (check && i % outWidth == 0) check();
        require(std::isfinite(weights[i]) && weights[i] > 0, "ANIMA_NATIVE_TILE_COVERAGE_INVALID");
        for (size_t c = 0; c < channels; ++c) {
            const float value = static_cast<float>(accumulated[c * outPlane + i] / weights[i]);
            require(std::isfinite(value), "ANIMA_NATIVE_NONFINITE_OUTPUT");
            result[c * outPlane + i] = value;
        }
    }
    return result;
}

// 输入已由原管线做且只做一次 Wan 通道仿射；不缩放潜空间或最终图片，不裁剪成品图。
inline std::vector<float> nativeDecode(const NativeCanvas& canvas, const float* vaeLatent,
    size_t elements, const NativeTile& decode, const NativeCheck& check = {}) {
    return fuseNativeDecodeTiles(canvas, vaeLatent, elements, decode, check);
}

}  // namespace kiyori::anima_qnn
