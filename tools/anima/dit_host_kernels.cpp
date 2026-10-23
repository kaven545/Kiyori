#include "dit_host_kernels.h"
#include "host_kernels.h"

#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
constexpr size_t dimension = 2048;
constexpr std::array<size_t, 7> weightCounts = {
    dimension * 68, dimension * dimension, 3 * dimension * dimension, dimension,
    256 * dimension, 2 * dimension * 256, 64 * dimension};

void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}

void finite(const std::vector<float>& value) {
    for (float item : value) require(std::isfinite(item), "non-finite DiT tensor");
}

size_t grid(size_t height, size_t width) {
    require(height >= 2 && width >= 2 && height <= 64 && width <= 64
                && height % 2 == 0 && width % 2 == 0, "unsupported DiT latent grid");
    return height * width / 4;
}

void validateWeights(const DitOuterWeights& weights) {
    for (size_t index = 0; index < weights.size(); ++index) {
        require(weights[index].size() == weightCounts[index], "DiT outer weight shape mismatch");
        finite(weights[index]);
    }
}
}  // namespace

DitPrepared prepareDit(size_t height, size_t width, float sigma,
                       const std::vector<float>& latent, const DitOuterWeights& weights) {
    const size_t rows = grid(height, width);
    require(std::isfinite(sigma) && sigma >= 0 && sigma <= 1, "invalid DiT flow timestep");
    require(latent.size() == 16 * height * width, "DiT latent shape mismatch");
    finite(latent);
    validateWeights(weights);
    DitPrepared result;
    result.latentHeight = height;
    result.latentWidth = width;
    std::vector<float> patches(rows * 68, 0);
    for (size_t y = 0; y < height; ++y) {
        for (size_t x = 0; x < width; ++x) {
            const size_t token = (y / 2) * (width / 2) + x / 2;
            for (size_t channel = 0; channel < 16; ++channel) {
                // 输入 channel-major；第 17 通道是全零 mask，不能采用输出 patch 的顺序。
                patches[token * 68 + channel * 4 + (y % 2) * 2 + x % 2] = latent[(channel * height + y) * width + x];
            }
        }
    }
    linearFp32(rows, 68, dimension, patches, weights[0], result.image);
    std::vector<float> sample(dimension), firstTime, activated;
    const float coefficient = static_cast<float>(-std::log(10000.0));
    for (size_t index = 0; index < dimension / 2; ++index) {
        const float exponent = coefficient * static_cast<float>(index) / (dimension / 2);
        const float angle = sigma * std::exp(exponent);
        sample[index] = std::cos(angle);
        sample[dimension / 2 + index] = std::sin(angle);
    }
    linearFp32(1, dimension, dimension, sample, weights[1], firstTime);
    siluFp32(firstTime, activated);
    linearFp32(1, dimension, 3 * dimension, activated, weights[2], result.sharedAdaln);
    double squareSum = 0;
    for (float value : sample) squareSum += static_cast<double>(value) * value;
    const float inverse = static_cast<float>(1 / std::sqrt(squareSum / dimension + 1e-6));
    result.embedding.resize(dimension);
    for (size_t index = 0; index < dimension; ++index) {
        // RMSNorm 的输入是原始正弦 sample，而非 time FC 的 hidden。
        result.embedding[index] = (sample[index] * inverse) * weights[3][index];
    }
    result.cosine.resize(rows * 64);
    result.sine.resize(rows * 64);
    const float base = static_cast<float>(10000 * std::pow(4.0, 42.0 / 40));
    for (size_t row = 0; row < rows; ++row) {
        for (size_t index = 0; index < 64; ++index) {
            float angle = 0;
            if (index >= 22) {
                const size_t spatial = (index - 22) % 21;
                const float frequency = 1 / std::pow(base, static_cast<float>(2 * spatial) / 42);
                const size_t position = index < 43 ? row / (width / 2) : row % (width / 2);
                angle = static_cast<float>(position) * frequency;
            }
            result.cosine[row * 64 + index] = std::cos(angle);
            result.sine[row * 64 + index] = std::sin(angle);
        }
    }
    finite(result.embedding);
    return result;
}

void finishDit(const DitPrepared& prepared, const std::vector<float>& blockOutput,
               const DitOuterWeights& weights, std::vector<float>& prediction) {
    const size_t rows = grid(prepared.latentHeight, prepared.latentWidth);
    require(prepared.image.size() == rows * dimension && blockOutput.size() == rows * dimension
                && prepared.embedding.size() == dimension && prepared.sharedAdaln.size() == 3 * dimension
                && prepared.cosine.size() == rows * 64 && prepared.sine.size() == rows * 64,
            "DiT prepared shape mismatch");
    for (const auto* value : {&prepared.image, &prepared.embedding, &prepared.sharedAdaln,
                             &prepared.cosine, &prepared.sine, &blockOutput}) {
        require(value != &prediction, "DiT output aliases input");
        finite(*value);
    }
    for (const auto& weight : weights) require(&prediction != &weight, "DiT output aliases weight");
    validateWeights(weights);
    std::vector<float> activated, hidden, modulation, normalized, patches;
    siluFp32(prepared.embedding, activated);
    linearFp32(1, dimension, 256, activated, weights[4], hidden);
    // 两个 final AdaLN FC 之间没有激活；插入 SiLU 会改变模型。
    linearFp32(1, 256, 2 * dimension, hidden, weights[5], modulation);
    for (size_t index = 0; index < modulation.size(); ++index) modulation[index] += prepared.sharedAdaln[index];
    layerNormFp32(rows, dimension, blockOutput, normalized);
    for (size_t row = 0; row < rows; ++row) {
        for (size_t column = 0; column < dimension; ++column) {
            const size_t index = row * dimension + column;
            normalized[index] = normalized[index] * (1 + modulation[dimension + column]) + modulation[column];
        }
    }
    linearFp32(rows, dimension, 64, normalized, weights[6], patches);
    prediction.resize(16 * prepared.latentHeight * prepared.latentWidth);
    for (size_t y = 0; y < prepared.latentHeight; ++y) {
        for (size_t x = 0; x < prepared.latentWidth; ++x) {
            const size_t token = (y / 2) * (prepared.latentWidth / 2) + x / 2;
            for (size_t channel = 0; channel < 16; ++channel) {
                // 输出 patch-major (dy, dx, channel)，与输入的顺序不同。
                prediction[(channel * prepared.latentHeight + y) * prepared.latentWidth + x] =
                    patches[token * 64 + ((y % 2) * 2 + x % 2) * 16 + channel];
            }
        }
    }
    finite(prediction);
}
}  // namespace kiyori::anima
