#include "flow_host_kernels.h"

#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void finite(const std::vector<float>& value) {
    for (float item : value) require(std::isfinite(item), "non-finite Flow tensor");
}
}  // namespace

size_t flowLatentElements(size_t height, size_t width, FlowGridContract contract) {
    if (contract == FlowGridContract::Legacy) {
        require(height >= 2 && width >= 2 && height <= 64 && width <= 64
                    && height % 2 == 0 && width % 2 == 0, "unsupported Flow latent grid");
    } else if (contract == FlowGridContract::Harem1MP) {
        // 先比较有界维度，再乘法；拒绝溢出和同面积但没有VAE/RoPE产物的画布。
        require((height == 112 && width == 144) || (height == 144 && width == 112)
                    || (height == 168 && width == 96) || (height == 96 && width == 168)
                    || (height == 126 && width == 128), "unsupported Harem 1MP latent grid");
    } else {
        require(contract == FlowGridContract::HaremTiled, "unknown Flow grid contract");
        require(height >= 2 && width >= 2 && height <= 512 && width <= 512 && height % 2 == 0 && width % 2 == 0,
                "unsupported Harem tiled latent grid");
    }
    return 16 * height * width;
}

std::vector<float> flowSigmas(size_t steps) {
    require(steps == 8 || steps == 12, "Flow recipe requires exactly 8 or 12 steps");
    std::vector<float> result(steps + 1, 0);
    for (size_t index = 0; index < steps; ++index) {
        const float time = static_cast<float>(1000 - index * 1000 / steps) / 1000;
        result[index] = 3 * time / (1 + 2 * time);
    }
    return result;
}

void eulerFlowStep(size_t height, size_t width, const std::vector<float>& latent,
                   const std::vector<float>& velocity, float sigma, float sigmaNext,
                   std::vector<float>& output) {
    eulerFlowStep(height, width, latent, velocity, sigma, sigmaNext, output, FlowGridContract::Legacy);
}

void eulerFlowStep(size_t height, size_t width, const std::vector<float>& latent,
                   const std::vector<float>& velocity, float sigma, float sigmaNext,
                   std::vector<float>& output, FlowGridContract contract) {
    const size_t count = flowLatentElements(height, width, contract);
    require(latent.size() == count && velocity.size() == count, "Flow velocity/latent shape mismatch");
    require(std::isfinite(sigma) && std::isfinite(sigmaNext)
                && sigma > sigmaNext && sigmaNext >= 0 && sigma <= 1, "invalid Flow sigma transition");
    require(&output != &latent && &output != &velocity, "Flow output aliases input");
    finite(latent);
    finite(velocity);
    output.resize(count);
    for (size_t index = 0; index < count; ++index) {
        // 与上游 CONST -> to_d -> Euler 保持逐步 FP32 舍入。禁止化简成 latent + velocity*dt，
        // 也不能用 fma 合并；这会改变对照轨迹及后续校准输入。
        const float denoised = latent[index] - velocity[index] * sigma;
        const float derivative = (latent[index] - denoised) / sigma;
        output[index] = latent[index] + derivative * (sigmaNext - sigma);
    }
    finite(output);
}

void modelToVaeLatent(size_t height, size_t width, const std::vector<float>& latent,
                      std::vector<float>& output) {
    modelToVaeLatent(height, width, latent, output, FlowGridContract::Legacy);
}

void modelToVaeLatent(size_t height, size_t width, const std::vector<float>& latent,
                      std::vector<float>& output, FlowGridContract contract) {
    const size_t count = flowLatentElements(height, width, contract);
    require(latent.size() == count && &output != &latent, "invalid VAE latent input/output");
    finite(latent);
    constexpr float mean[16] = {-.7571f, -.7089f, -.9113f, .1075f, -.1745f, .9653f, -.1517f, 1.5508f,
                                .4134f, -.0715f, .5517f, -.3632f, -.1922f, -.9497f, .2503f, -.2921f};
    constexpr float scale[16] = {2.8184f, 1.4541f, 2.3275f, 2.6558f, 1.2196f, 1.7708f, 2.6052f, 2.0743f,
                                 3.2687f, 2.1526f, 2.8652f, 1.5579f, 1.6382f, 1.1253f, 2.8251f, 1.9160f};
    output.resize(count);
    for (size_t index = 0; index < count; ++index) {
        const size_t channel = index / (height * width);
        output[index] = latent[index] * scale[channel] + mean[channel];
    }
    finite(output);
}
}  // namespace kiyori::anima
