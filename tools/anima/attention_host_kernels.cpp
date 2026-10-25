#include "attention_host_kernels.h"
#include "performance_counters.h"
#include "host_parallel.h"

#include <cmath>
#include <stdexcept>

namespace kiyori::anima {
namespace {
constexpr size_t heads = 16, headDimension = 128, dimension = heads * headDimension;
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void finite(const std::vector<float>& value) {
    hostParallelFor(value.size(), 32768, value.size() >= 262144, [&](size_t begin, size_t end) {
        for (size_t index = begin; index < end; ++index)
            require(std::isfinite(value[index]), "non-finite attention host tensor");
    });
}
void normalize(size_t rows, const std::vector<float>& input, const std::vector<float>& weight,
                bool rope, const std::vector<float>& cosine, const std::vector<float>& sine,
                std::vector<float>& output) {
    output.resize(rows * dimension);
    // 每个 token/head 使用独立输出范围，单个 head 内的累加及 FP32 运算顺序保持不变。
    hostParallelFor(rows * heads, 16, rows >= 64, [&](size_t begin, size_t end) {
      for (size_t index = begin; index < end; ++index) {
            const size_t token = index / heads, head = index % heads;
            const size_t source = token * dimension + head * headDimension;
            const size_t target = (head * rows + token) * headDimension;
            double squares = 0;
            for (size_t column = 0; column < headDimension; ++column) {
                const double value = input[source + column];
                squares += value * value;
            }
            const float inverse = static_cast<float>(1 / std::sqrt(squares / headDimension + 1e-6));
            for (size_t column = 0; column < headDimension / 2; ++column) {
                // 先归一化再乘 learned weight，保持参考的 FP32 乘法顺序。
                const float first = (input[source + column] * inverse) * weight[column];
                const float second = (input[source + column + 64] * inverse) * weight[column + 64];
                if (rope) {
                    const float cos = cosine[token * 64 + column], sin = sine[token * 64 + column];
                    output[target + column] = first * cos - second * sin;
                    output[target + column + 64] = second * cos + first * sin;
                } else {
                    output[target + column] = first;
                    output[target + column + 64] = second;
                }
            }
      }
    });
    finite(output);
}
}  // namespace

void prepareAttentionQk(AttentionKind kind, size_t queryRows, size_t keyRows,
                        const std::vector<float>& query, const std::vector<float>& key,
                        const std::vector<float>& queryNorm, const std::vector<float>& keyNorm,
                        const std::vector<float>& cosine, const std::vector<float>& sine,
                        std::vector<float>& normalizedQuery, std::vector<float>& normalizedKey) {
    PerformanceScope timer(PerformanceMetric::AttentionQk);
    const bool rope = kind == AttentionKind::Self;
    require(rope || kind == AttentionKind::Cross, "invalid attention kind");
    require(queryRows > 0 && queryRows <= 1024 && keyRows > 0 && keyRows <= 1024
                && (rope ? queryRows == keyRows : keyRows == 512), "invalid attention rows");
    require(query.size() == queryRows * dimension && key.size() == keyRows * dimension
                && queryNorm.size() == headDimension && keyNorm.size() == headDimension,
            "attention QK/weight shape mismatch");
    require(rope ? (cosine.size() == queryRows * 64 && sine.size() == queryRows * 64)
                 : (cosine.empty() && sine.empty()), "attention RoPE shape mismatch");
    require(&normalizedQuery != &normalizedKey, "attention outputs alias");
    for (const auto* input : {&query, &key, &queryNorm, &keyNorm, &cosine, &sine}) {
        require(input != &normalizedQuery && input != &normalizedKey, "attention output aliases input");
        finite(*input);
    }
    normalize(queryRows, query, queryNorm, rope, cosine, sine, normalizedQuery);
    normalize(keyRows, key, keyNorm, rope, cosine, sine, normalizedKey);
}
}  // namespace kiyori::anima
