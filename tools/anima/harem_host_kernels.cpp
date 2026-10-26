#include "harem_host_kernels.h"
#include "harem_modulations.h"
#include "flow_host_kernels.h"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
float inverseScale(float scale) {
    require(std::isfinite(scale) && scale > 0
                && scale <= std::numeric_limits<float>::max() / 32768.f, "invalid Harem quantization scale");
    const float inverse = 1.f / scale;
    require(std::isfinite(inverse), "invalid Harem quantization inverse");
    return inverse;
}
void finite(const std::vector<float>& values) {
    for (float value : values) require(std::isfinite(value), "non-finite Harem tensor");
}
int16_t quantize(float value, float inverse) {
    // 有限的极大输入允许饱和；先钳制乘法溢出的Inf，避免转整数触发未定义行为。
    const float bounded = std::clamp(value * inverse, -32768.f, 32767.f);
    return static_cast<int16_t>(std::round(bounded));
}
size_t elements(size_t height, size_t width) {
    return flowLatentElements(height, width, FlowGridContract::Harem1MP);
}
}  // namespace

void validateHaremQuantizationScale(float scale) { inverseScale(scale); }

std::vector<float> haremSigmas(size_t steps) {
    require(HaremModulations::supports(steps), "Harem AMOD requires exactly 6, 8, 10 or 12 steps");
    std::vector<float> result(steps + 1, 0);
    for (size_t index = 0; index < steps; ++index) {
        // 连续有理时间点在double计算后写FP32；不能用旧512的1000点取整时间表。
        const double time = 1.0 - static_cast<double>(index) / static_cast<double>(steps);
        result[index] = static_cast<float>(3.0 * time / (1.0 + 2.0 * time));
    }
    return result;
}

void haremPatchInput(size_t height, size_t width, const std::vector<float>& latent,
                     float scale, std::vector<int16_t>& output) {
    require(latent.size() == elements(height, width), "Harem latent shape mismatch");
    const float inverse = inverseScale(scale);
    finite(latent);
    output.assign(4032 * 68, 0);
    for (size_t y = 0; y < height; ++y) {
        for (size_t x = 0; x < width; ++x) {
            const size_t token = (y / 2) * (width / 2) + x / 2;
            for (size_t channel = 0; channel < 16; ++channel) {
                // 输入channel-major，末4元素为第17通道mask的2x2全零patch。
                output[token * 68 + channel * 4 + (y % 2) * 2 + x % 2] =
                    quantize(latent[(channel * height + y) * width + x], inverse);
            }
        }
    }
}

void haremContextInput(const std::vector<float>& context, float scale, std::vector<int16_t>& output) {
    require(context.size() == 256 * 1024, "Harem context shape mismatch");
    const float inverse = inverseScale(scale);
    finite(context);
    output.resize(context.size());
    for (size_t index = 0; index < context.size(); ++index) output[index] = quantize(context[index], inverse);
}

void haremAuxiliaryInput(std::vector<int16_t>& output) { output.assign(256, 0); }

void haremVelocity(size_t height, size_t width, const std::vector<int16_t>& patches,
                    float scale, std::vector<float>& output) {
    const size_t count = elements(height, width);
    require(patches.size() == 4032 * 64, "Harem velocity shape mismatch");
    inverseScale(scale);
    output.resize(count);
    for (size_t y = 0; y < height; ++y) {
        for (size_t x = 0; x < width; ++x) {
            const size_t token = (y / 2) * (width / 2) + x / 2;
            for (size_t channel = 0; channel < 16; ++channel) {
                // 输出patch-major (dy,dx,channel)，不是输入channel-major的逆reshape。
                output[(channel * height + y) * width + x] =
                    static_cast<float>(patches[token * 64 + ((y % 2) * 2 + x % 2) * 16 + channel]) * scale;
            }
        }
    }
}

void haremVaeInput(size_t height, size_t width, const std::vector<float>& latent,
                   float scale, std::vector<int16_t>& output) {
    const float inverse = inverseScale(scale);
    std::vector<float> transformed;
    modelToVaeLatent(height, width, latent, transformed, FlowGridContract::Harem1MP);
    output.resize(transformed.size());
    for (size_t y = 0; y < height; ++y) {
        for (size_t x = 0; x < width; ++x) {
            for (size_t channel = 0; channel < 16; ++channel) {
                output[(y * width + x) * 16 + channel] =
                    quantize(transformed[(channel * height + y) * width + x], inverse);
            }
        }
    }
}

void haremVaeRgb(size_t height, size_t width, const std::vector<int16_t>& decoded,
                 float scale, std::vector<uint8_t>& output) {
    const size_t count = elements(height, width) / 16 * 64 * 3;
    require(decoded.size() == count, "Harem decoded RGB shape mismatch");
    inverseScale(scale);
    output.resize(count);
    for (size_t index = 0; index < count; ++index) {
        const float value = std::clamp(static_cast<float>(decoded[index]) * scale, -1.f, 1.f);
        output[index] = static_cast<uint8_t>(std::round((value + 1.f) * 127.5f));
    }
}
}  // namespace kiyori::anima
