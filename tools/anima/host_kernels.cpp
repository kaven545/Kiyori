#include "host_kernels.h"
#include "host_parallel.h"

#include <cmath>
#include <stdexcept>
#include <string>

namespace kiyori::anima {
namespace {
void require(bool value, const char* message) {
    if (!value) throw std::runtime_error(message);
}

void finite(const std::vector<float>& value) {
    hostParallelFor(value.size(), 32768, value.size() >= 262144, [&](size_t begin, size_t end) {
        for (size_t index = begin; index < end; ++index) require(std::isfinite(value[index]), "non-finite host tensor");
    });
}

void dimensions(size_t rows, size_t dimension, size_t hidden) {
    require(rows > 0 && rows <= 65536 && dimension > 0 && dimension <= 8192 && hidden <= 8192,
            "invalid host dimensions");
    require(rows * dimension <= 100000000, "host tensor exceeds bound");
}
}  // namespace

void linearFp32(size_t rows, size_t inputDimension, size_t outputDimension,
                const std::vector<float>& input, const std::vector<float>& weight,
                std::vector<float>& output) {
    dimensions(rows, inputDimension, 0);
    require(outputDimension > 0 && outputDimension <= 24576
                && rows * outputDimension <= 100000000, "invalid linear output dimensions");
    require(input.size() == rows * inputDimension
                && weight.size() == outputDimension * inputDimension, "linear shape mismatch");
    require(&output != &input && &output != &weight, "linear output aliases input");
    finite(input);
    finite(weight);
    output.resize(rows * outputDimension);
    hostParallelFor(rows * outputDimension, 32, rows * outputDimension * inputDimension >= 262144,
        [&](size_t begin, size_t end) {
        for (size_t index = begin; index < end; ++index) {
            const size_t row = index / outputDimension, channel = index % outputDimension;
            float sum = 0;
            for (size_t column = 0; column < inputDimension; ++column) {
                sum = std::fma(weight[channel * inputDimension + column],
                               input[row * inputDimension + column], sum);
            }
            output[index] = sum;
        }
    });
    finite(output);
}

void siluFp32(const std::vector<float>& input, std::vector<float>& output) {
    require(!input.empty() && input.size() <= 100000000 && &output != &input, "invalid SiLU input/output");
    finite(input);
    output.resize(input.size());
    for (size_t index = 0; index < input.size(); ++index) {
        const float value = input[index];
        // 分符号写 sigmoid，负大数时避免 exp(-x) 溢出。
        const float exponent = std::exp(value >= 0 ? -value : value);
        output[index] = value >= 0 ? value / (1 + exponent) : value * exponent / (1 + exponent);
    }
    finite(output);
}

void layerNormFp32(size_t rows, size_t dimension, const std::vector<float>& input,
                   std::vector<float>& output) {
    dimensions(rows, dimension, 0);
    require(input.size() == rows * dimension && &input != &output, "invalid LayerNorm input/output");
    finite(input);
    output.resize(input.size());
    hostParallelFor(rows, 8, rows * dimension >= 262144, [&](size_t begin, size_t end) {
      for (size_t row = begin; row < end; ++row) {
        double mean = 0, variance = 0;
        for (size_t column = 0; column < dimension; ++column) mean += input[row * dimension + column];
        mean /= dimension;
        for (size_t column = 0; column < dimension; ++column) {
            const double difference = static_cast<double>(input[row * dimension + column]) - mean;
            variance += difference * difference;
        }
        const double inverse = 1 / std::sqrt(variance / dimension + 1e-6);
        for (size_t column = 0; column < dimension; ++column) {
            output[row * dimension + column] = static_cast<float>((input[row * dimension + column] - mean) * inverse);
        }
      }
    });
    finite(output);
}

void prepareBranch(size_t rows, size_t dimension, size_t hidden,
                   const std::vector<float>& residual, const std::vector<float>& embedding,
                   const std::vector<float>& sharedAdaln, const std::vector<float>& firstWeight,
                   const std::vector<float>& secondWeight, std::vector<float>& modulation,
                   std::vector<float>& normalized) {
    dimensions(rows, dimension, hidden);
    require(hidden > 0 && residual.size() == rows * dimension && embedding.size() == dimension
                && sharedAdaln.size() == 3 * dimension && firstWeight.size() == hidden * dimension
                && secondWeight.size() == 3 * dimension * hidden, "host prepare shape mismatch");
    require(&modulation != &normalized, "host outputs alias");
    for (const auto* input : {&residual, &embedding, &sharedAdaln, &firstWeight, &secondWeight}) {
        require(input != &modulation && input != &normalized, "host output aliases input");
        finite(*input);
    }
    std::vector<float> silu, intermediate;
    siluFp32(embedding, silu);
    linearFp32(1, dimension, hidden, silu, firstWeight, intermediate);
    linearFp32(1, hidden, 3 * dimension, intermediate, secondWeight, modulation);
    for (size_t row = 0; row < 3 * dimension; ++row) {
        modulation[row] += sharedAdaln[row];
    }
    layerNormFp32(rows, dimension, residual, normalized);
    hostParallelFor(rows, 16, rows * dimension >= 262144, [&](size_t begin, size_t end) {
      for (size_t row = begin; row < end; ++row) {
        for (size_t column = 0; column < dimension; ++column) {
            const float value = normalized[row * dimension + column];
            const float scaled = value * (1 + modulation[dimension + column]);
            normalized[row * dimension + column] = scaled + modulation[column];
        }
      }
    });
    finite(modulation);
    finite(normalized);
}

void finishBranch(size_t rows, size_t dimension, const std::vector<float>& residual,
                  const std::vector<float>& branch, const std::vector<float>& gate,
                  std::vector<float>& output) {
    dimensions(rows, dimension, 0);
    require(residual.size() == rows * dimension && branch.size() == residual.size() && gate.size() == dimension,
            "host finish shape mismatch");
    require(&output != &residual && &output != &branch && &output != &gate, "host output aliases input");
    finite(residual);
    finite(branch);
    finite(gate);
    output.resize(residual.size());
    // 与 FP32 addcmul 的数学合同一致，使用显式 fma，避免先把乘积舍入到半精度。
    hostParallelFor(output.size(), 4096, output.size() >= 262144, [&](size_t begin, size_t end) {
      for (size_t index = begin; index < end; ++index) {
        output[index] = std::fma(gate[index % dimension], branch[index], residual[index]);
      }
    });
    finite(output);
}
}  // namespace kiyori::anima
