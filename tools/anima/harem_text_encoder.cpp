#include "harem_text_encoder.h"

#include <MNN/expr/Executor.hpp>
#include <MNN/expr/ExecutorScope.hpp>
#include <MNN/expr/ExprCreator.hpp>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace kiyori::anima {
namespace {
using namespace MNN::Express;
using Clock = std::chrono::steady_clock;
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
double seconds(Clock::time_point start) { return std::chrono::duration<double>(Clock::now() - start).count(); }
void finite(const std::vector<float>& values) {
    for (const auto value : values) require(std::isfinite(value), "non-finite Harem text value");
}
std::shared_ptr<Executor> cpuExecutor(int threads) {
    require(threads >= 1 && threads <= 8, "Harem text threads invalid");
    MNN::BackendConfig config;
    config.precision = MNN::BackendConfig::Precision_High;
    config.memory = MNN::BackendConfig::Memory_Low;
    auto result = Executor::newExecutor(MNN_FORWARD_CPU, config, threads);
    require(static_cast<bool>(result), "Harem text CPU executor creation failed");
    return result;
}
void recordCpu(HaremTextMetrics& metrics) {
    const auto runtime = Executor::getRuntime();
    require(!runtime.first.empty(), "Harem text CPU runtime missing");
    for (const auto& entry : runtime.first) {
        require(entry.first == MNN_FORWARD_CPU || entry.first == MNN_FORWARD_CPU_EXTENSION,
                "Harem text runtime must be CPU");
        if (std::find(metrics.actualCpuBackends.begin(), metrics.actualCpuBackends.end(), entry.first) == metrics.actualCpuBackends.end())
            metrics.actualCpuBackends.push_back(entry.first);
    }
}
VARP input(const std::vector<float>& values, const INTS& shape) {
    auto result = _Input(shape, NCHW, halide_type_of<float>());
    const auto info = result.get() ? result->getInfo() : nullptr;
    require(info && info->size == values.size(), "Harem text input shape mismatch");
    auto target = result->writeMap<float>();
    require(target != nullptr, "Harem text input allocation failed");
    std::copy(values.begin(), values.end(), target);
    return result;
}
VARP constant(const HaremTextWeights& weights, const std::string& name) {
    const auto values = weights.tensor(name);
    const auto& shape = weights.index().at(name).shape;
    // 固定MNN的_Const/Expr::COPY复制数据；临时FP32解码缓冲不跨表达式生命周期借用。
    auto result = _Const(values.data(), INTS(shape.begin(), shape.end()), NCHW, halide_type_of<float>());
    require(result.get() != nullptr, "Harem text constant allocation failed");
    return result;
}
VARP norm(VARP value, VARP weight) {
    return value * _Rsqrt(_ReduceMean(_Square(value), {-1}, true) + _Scalar(1e-6F)) * weight;
}
VARP linear(VARP value, VARP weight, VARP bias = nullptr) {
    const auto in = value->getInfo(), matrix = weight->getInfo();
    require(in && matrix && in->dim.size() == 3 && matrix->dim.size() == 2 &&
        in->dim[0] == 1 && in->dim[2] == matrix->dim[1], "Harem text linear shape mismatch");
    auto product = _MatMul(_Reshape(value, {in->dim[1], in->dim[2]}), weight, false, true);
    if (bias.get()) product = product + bias;
    return _Reshape(product, {1, in->dim[1], matrix->dim[0]});
}
struct Position {
    std::vector<float> cosine, sine;
    INTS shape;
    Position(size_t tokens, size_t dimension, float theta, bool headsFirst) : cosine(tokens * dimension / 2),
        sine(tokens * dimension / 2), shape(headsFirst ? INTS{1, 1, static_cast<int>(tokens), static_cast<int>(dimension / 2)} :
            INTS{1, static_cast<int>(tokens), 1, static_cast<int>(dimension / 2)}) {
        for (size_t row = 0; row < tokens; ++row) {
            for (size_t col = 0; col < dimension / 2; ++col) {
                const float frequency = 1.0F / std::pow(theta, static_cast<float>(col * 2) / static_cast<float>(dimension));
                const float angle = static_cast<float>(row) * frequency;
                cosine[row * dimension / 2 + col] = std::cos(angle);
                sine[row * dimension / 2 + col] = std::sin(angle);
            }
        }
    }
};
VARP rotate(VARP value, const Position& position) {
    const auto halves = _Split(value, {2}, 3);
    require(halves.size() == 2, "Harem text RoPE split failed");
    const auto cosine = input(position.cosine, position.shape), sine = input(position.sine, position.shape);
    return _Concat({halves[0] * cosine - halves[1] * sine, halves[0] * sine + halves[1] * cosine}, 3);
}
std::vector<float> output(VARP value, int tokens, HaremTextMetrics& metrics) {
    const auto start = Clock::now();
    const auto info = value.get() ? value->getInfo() : nullptr;
    require(info && info->dim == INTS{1, tokens, 1024} && info->order == NCHW &&
        info->type.code == halide_type_float && info->type.bits == 32 && info->type.lanes == 1,
        "Harem text output must be NCHW FP32");
    const auto data = value->readMap<float>();
    require(data != nullptr, "Harem text CPU evaluation failed");
    std::vector<float> result(data, data + static_cast<size_t>(tokens) * 1024);
    finite(result);
    recordCpu(metrics);
    metrics.computeSeconds += seconds(start);
    return result;
}
VARP qwenLayer(const HaremTextWeights& weights, size_t index, VARP hidden, VARP bias, const Position& position, int tokens) {
    const auto prefix = "q." + std::to_string(index) + ".";
    auto w = [&](const char* name) { return constant(weights, prefix + name); };
    const auto value = norm(hidden, w("in_norm"));
    auto project = [&](const char* name, int heads) {
        return _Transpose(_Reshape(linear(value, w(name)), {1, tokens, heads, 128}), {0, 2, 1, 3});
    };
    auto query = rotate(norm(project("q", 16), w("qn")), position);
    auto key = rotate(norm(project("k", 8), w("kn")), position);
    auto val = project("v", 8);
    const int heads[]{0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7};
    const auto indices = _Const(heads, {16}, NCHW, halide_type_of<int>());
    key = _GatherV2(key, indices, _Scalar(1));
    val = _GatherV2(val, indices, _Scalar(1));
    auto scores = _MatMul(query, key, false, true) * _Scalar(1.0F / std::sqrt(128.0F)) + bias;
    auto attended = _Reshape(_Transpose(_MatMul(_Softmax(scores, 3), val), {0, 2, 1, 3}), {1, tokens, 2048});
    auto residual = hidden + linear(attended, w("o"));
    auto normalized = norm(residual, w("post_norm"));
    auto gate = linear(normalized, w("gate"));
    return residual + linear(gate * _Sigmoid(gate) * linear(normalized, w("up")), w("down"));
}
VARP adapterAttention(const HaremTextWeights& weights, const std::string& prefix, VARP value, VARP source,
                      const Position& targetPosition, const Position& sourcePosition, int tokens, int sourceTokens) {
    auto w = [&](const char* name) { return constant(weights, prefix + name); };
    auto query = _Reshape(linear(value, w("q")), {1, tokens, 16, 64});
    auto key = _Reshape(linear(source, w("k")), {1, sourceTokens, 16, 64});
    auto val = _Transpose(_Reshape(linear(source, w("v")), {1, sourceTokens, 16, 64}), {0, 2, 1, 3});
    query = _Transpose(rotate(norm(query, w("qn")), targetPosition), {0, 2, 1, 3});
    key = _Transpose(rotate(norm(key, w("kn")), sourcePosition), {0, 2, 1, 3});
    auto scores = _MatMul(query, key, false, true) * _Scalar(0.125F);
    auto attended = _Reshape(_Transpose(_MatMul(_Softmax(scores, 3), val), {0, 2, 1, 3}), {1, tokens, 1024});
    return linear(attended, w("o"));
}
VARP adapterLayer(const HaremTextWeights& weights, size_t index, VARP value, VARP source,
                  const Position& targetPosition, const Position& sourcePosition, int tokens, int sourceTokens) {
    const auto prefix = "a." + std::to_string(index) + ".";
    auto w = [&](const char* name) { return constant(weights, prefix + name); };
    auto normalized = norm(value, w("n_self"));
    value = value + adapterAttention(weights, prefix + "sa_", normalized, normalized, targetPosition, targetPosition, tokens, tokens);
    value = value + adapterAttention(weights, prefix + "ca_", norm(value, w("n_cross")), source,
                                      targetPosition, sourcePosition, tokens, sourceTokens);
    auto hidden = linear(norm(value, w("n_mlp")), w("fc1"), w("fc1b"));
    // 精确erf GELU，与参考approximate=none一致，不能换成tanh近似。
    auto activated = _Scalar(0.5F) * hidden * (_Scalar(1.0F) + _Erf(hidden * _Scalar(1.0F / std::sqrt(2.0F))));
    return value + linear(activated, w("fc2"), w("fc2b"));
}
}  // namespace

std::optional<HaremQwenEncoding> encodeHaremQwen(const HaremTextWeights& weights,
    const std::vector<uint32_t>& ids, int threads, const std::atomic_bool& cancel, const std::function<void(size_t)>& observer) {
    require(!ids.empty() && ids.size() <= 512 && threads >= 1 && threads <= 8, "Harem Qwen tokens or threads invalid");
    for (const auto id : ids) require(id < 151936 && id != 151643, "Harem Qwen token invalid");
    if (cancel.load()) return std::nullopt;
    const auto start = Clock::now();
    auto executor = cpuExecutor(threads);
    ExecutorScope scope(executor);
    HaremQwenEncoding result;
    result.hidden = weights.embeddingRows("q.embed", ids);
    const int tokens = static_cast<int>(ids.size());
    const Position position(ids.size(), 128, 1000000.0F, true);
    std::vector<float> bias(ids.size() * ids.size(), 0);
    for (size_t row = 0; row < ids.size(); ++row)
        for (size_t col = row + 1; col < ids.size(); ++col) bias[row * ids.size() + col] = -std::numeric_limits<float>::max() / 4.0F;
    result.metrics.loadSeconds += seconds(start);
    for (size_t layer = 0; layer < 29; ++layer) {
        if (cancel.load()) return std::nullopt;
        {
            const auto loadStart = Clock::now();
            auto hidden = input(result.hidden, {1, tokens, 1024});
            auto next = layer < 28 ? qwenLayer(weights, layer, hidden, input(bias, {1, 1, tokens, tokens}), position, tokens) :
                norm(hidden, constant(weights, "q.norm"));
            result.metrics.loadSeconds += seconds(loadStart);
            if (cancel.load()) return std::nullopt;
            result.hidden = output(next, tokens, result.metrics);
        }
        executor->gc(Executor::FULL);
        if (cancel.load()) return std::nullopt;
        if (observer && layer < 28) observer(layer + 1);
        if (cancel.load()) return std::nullopt;
    }
    weights.verifyUnchanged();
    return result;
}

std::optional<HaremAdapterEncoding> encodeHaremAdapter(const HaremTextWeights& weights,
    const std::vector<float>& source, const std::vector<uint32_t>& ids, const std::vector<float>& tokenWeights,
    int threads, const std::atomic_bool& cancel, const std::function<void(size_t)>& observer) {
    require(!source.empty() && source.size() <= 512 * 1024 && source.size() % 1024 == 0 &&
        !ids.empty() && ids.size() <= 256 && ids.size() == tokenWeights.size() && threads >= 1 && threads <= 8,
        "Harem Adapter boundary invalid");
    finite(source); finite(tokenWeights);
    for (const auto id : ids) require(id < 32128, "Harem Adapter token invalid");
    require(ids.back() == 1 && tokenWeights.back() == 1.0F, "Harem Adapter terminal EOS weight invalid");
    if (cancel.load()) return std::nullopt;
    const auto start = Clock::now();
    auto executor = cpuExecutor(threads);
    ExecutorScope scope(executor);
    HaremAdapterEncoding result;
    result.output = weights.embeddingRows("a.embed", ids);
    const int tokens = static_cast<int>(ids.size()), sourceTokens = static_cast<int>(source.size() / 1024);
    const Position targetPosition(ids.size(), 64, 10000.0F, false), sourcePosition(sourceTokens, 64, 10000.0F, false);
    result.metrics.loadSeconds += seconds(start);
    for (size_t layer = 0; layer < 7; ++layer) {
        if (cancel.load()) return std::nullopt;
        {
            const auto loadStart = Clock::now();
            auto value = input(result.output, {1, tokens, 1024});
            auto next = layer < 6 ? adapterLayer(weights, layer, value, input(source, {1, sourceTokens, 1024}),
                targetPosition, sourcePosition, tokens, sourceTokens) :
                norm(linear(value, constant(weights, "a.out"), constant(weights, "a.outb")), constant(weights, "a.norm"));
            result.metrics.loadSeconds += seconds(loadStart);
            if (cancel.load()) return std::nullopt;
            result.output = output(next, tokens, result.metrics);
        }
        executor->gc(Executor::FULL);
        if (cancel.load()) return std::nullopt;
        if (observer) observer(layer + 1);
        if (cancel.load()) return std::nullopt;
    }
    result.context.resize(256 * 1024, 0);
    for (size_t row = 0; row < ids.size(); ++row)
        for (size_t col = 0; col < 1024; ++col) result.context[row * 1024 + col] = result.output[row * 1024 + col] * tokenWeights[row];
    finite(result.context);
    weights.verifyUnchanged();
    if (cancel.load()) return std::nullopt;
    return result;
}
}  // namespace kiyori::anima
