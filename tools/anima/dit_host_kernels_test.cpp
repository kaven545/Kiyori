#include "dit_host_kernels.h"
#include "host_kernels.h"

#include <cmath>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
size_t rejected = 0;
void check(bool condition) {
    if (!condition) throw std::runtime_error("DiT native scalar/indexing test failed");
}
template<class F> void rejects(F operation) {
    try { operation(); } catch (const std::runtime_error&) { ++rejected; return; }
    throw std::runtime_error("invalid DiT API call accepted");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 2) throw std::runtime_error("expected report path");
        using namespace kiyori::anima;
        DitOuterWeights weights;
        const size_t counts[] = {2048 * 68, 2048 * 2048, 6144 * 2048, 2048, 256 * 2048, 4096 * 256, 64 * 2048};
        for (size_t index = 0; index < 7; ++index) weights[index].assign(counts[index], 0);
        for (size_t index = 0; index < 68; ++index) weights[0][index * 68 + index] = 1;
        weights[3].assign(2048, 1);
        for (size_t index = 0; index < 64; ++index) weights[6][index * 2048 + index] = 1;
        std::vector<float> latent(16 * 4 * 6);
        for (size_t index = 0; index < latent.size(); ++index) latent[index] = static_cast<float>(index);
        auto prepared = prepareDit(4, 6, .75f, latent, weights);
        for (size_t token = 0; token < 6; ++token) {
            for (size_t channel = 0; channel < 17; ++channel) {
                for (size_t offset = 0; offset < 4; ++offset) {
                    const float expected = channel == 16 ? 0 : latent[(channel * 4 + token / 3 * 2 + offset / 2) * 6 + token % 3 * 2 + offset % 2];
                    check(prepared.image[token * 2048 + channel * 4 + offset] == expected);
                }
            }
            for (size_t index = 0; index < 64; ++index) {
                double angle = 0;
                if (index >= 22) angle = (index < 43 ? token / 3 : token % 3)
                    / std::pow(10000 * std::pow(4.0, 42.0 / 40), 2.0 * ((index - 22) % 21) / 42);
                check(std::abs(prepared.cosine[token * 64 + index] - std::cos(angle)) < 1e-6);
                check(std::abs(prepared.sine[token * 64 + index] - std::sin(angle)) < 1e-6);
            }
        }
        for (size_t index = 0; index < 1024; ++index) {
            const double angle = .75 * std::exp(-std::log(10000.0) * index / 1024);
            const double inverse = 1 / std::sqrt(.5 + 1e-6);
            check(std::abs(prepared.embedding[index] - std::cos(angle) * inverse) < 1e-6);
            check(std::abs(prepared.embedding[1024 + index] - std::sin(angle) * inverse) < 1e-6);
        }
        std::vector<float> block(6 * 2048), prediction;
        for (size_t index = 0; index < block.size(); ++index) block[index] = 260000 + index % 2048;
        finishDit(prepared, block, weights, prediction);
        for (size_t channel = 0; channel < 16; ++channel) {
            for (size_t y = 0; y < 4; ++y) {
                for (size_t x = 0; x < 6; ++x) {
                    const size_t column = ((y % 2) * 2 + x % 2) * 16 + channel;
                    const double expected = (static_cast<double>(column) - 1023.5)
                        / std::sqrt((2048.0 * 2048 - 1) / 12 + 1e-6);
                    check(std::abs(prediction[(channel * 4 + y) * 6 + x] - expected) < 1e-6);
                }
            }
        }
        rejects([&] { prepareDit(3, 6, .5f, latent, weights); });
        rejects([&] { prepareDit(4, 66, .5f, latent, weights); });
        rejects([&] { prepareDit(4, 6, -1, latent, weights); });
        rejects([&] { prepareDit(4, 6, std::numeric_limits<float>::quiet_NaN(), latent, weights); });
        latent[0] = std::numeric_limits<float>::infinity();
        rejects([&] { prepareDit(4, 6, .5f, latent, weights); });
        rejects([&] { finishDit(prepared, block, weights, block); });
        rejects([&] { finishDit(prepared, block, weights, weights[0]); });
        prepared.embedding.pop_back();
        rejects([&] { finishDit(prepared, block, weights, prediction); });
        weights[0].pop_back();
        rejects([&] { prepareDit(4, 6, .5f, std::vector<float>(384), weights); });
        std::vector<float> input{1, 2}, weight{1, 2}, output;
        rejects([&] { linearFp32(1, 2, 1, input, weight, input); });
        rejects([&] { linearFp32(1, 2, 24577, input, weight, output); });
        rejects([&] { layerNormFp32(1, 2, input, input); });
        rejects([&] { siluFp32(input, input); });
        std::ofstream report(argv[1]);
        report << "{\"valid_cases\":4,\"invalid_calls_rejected\":" << rejected << "}\n";
        report.close();
        if (!report) throw std::runtime_error("test report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
