#include "mnn_adapter.h"
#include "mnn_cpu_graph.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
std::pair<std::vector<float>, std::vector<float>> position(size_t tokens) {
    std::vector<float> cosine(tokens * 32), sine(tokens * 32);
    for (size_t token = 0; token < tokens; ++token) {
        for (size_t channel = 0; channel < 32; ++channel) {
            const float frequency = 1.0F / std::pow(10000.0F, static_cast<float>(channel * 2) / 64.0F);
            const float angle = static_cast<float>(token) * frequency;
            cosine[token * 32 + channel] = std::cos(angle);
            sine[token * 32 + channel] = std::sin(angle);
        }
    }
    return {std::move(cosine), std::move(sine)};
}
}

std::optional<AdapterEncoding> encodeAdapter(const AdapterModelFiles& files,
    const std::vector<float>& source, const std::vector<uint32_t>& ids, const std::vector<float>& weights,
    int threads, const std::atomic_bool& cancel, const std::function<void(size_t)>& observer) {
    validateEmbeddingStorage(files.embeddingStorage);
    require(files.contextTokens == 256 || files.contextTokens == 512, "unsupported adapter context length");
    require(!source.empty() && source.size() <= 512 * 1024 && source.size() % 1024 == 0 &&
                !ids.empty() && ids.size() <= files.contextTokens && ids.size() == weights.size() && threads >= 1 && threads <= 8,
            "invalid adapter input lengths or threads");
    for (float value : source) require(std::isfinite(value), "non-finite adapter source");
    for (float value : weights) require(std::isfinite(value), "non-finite adapter weight");
    for (uint32_t id : ids) require(id < 32128, "unsupported adapter token ID");
    require(ids.back() == 1 && weights.back() == 1.0F, "adapter requires terminal EOS weight 1");
    if (cancel.load()) return std::nullopt;
    require(std::filesystem::file_size(files.embedding) == 65798144, "adapter embedding size mismatch");
    std::ifstream embedding(files.embedding, std::ios::binary);
    require(embedding.good(), "adapter embedding open failed");
    std::array<unsigned char, 2048> row{};
    std::vector<float> value(ids.size() * 1024);
    for (size_t token = 0; token < ids.size(); ++token) {
        if (cancel.load()) return std::nullopt;
        embedding.seekg(static_cast<std::streamoff>(ids[token]) * 2048);
        require(static_cast<bool>(embedding.read(reinterpret_cast<char*>(row.data()), row.size())),
                "adapter embedding row read failed");
        for (size_t channel = 0; channel < 1024; ++channel) {
            value[token * 1024 + channel] = embeddingValue(row.data() + 2 * channel, files.embeddingStorage);
        }
    }
    const auto targetPosition = position(ids.size()), sourcePosition = position(source.size() / 1024);
    const int targetTokens = static_cast<int>(ids.size()), sourceTokens = static_cast<int>(source.size() / 1024);
    AdapterEncoding result;
    for (size_t index = 0; index < 7; ++index) {
        if (cancel.load()) return std::nullopt;
        std::vector<CpuGraphInput> inputs{{"value", {1, targetTokens, 1024}, &value}};
        if (index < 6) {
            inputs.push_back({"source", {1, sourceTokens, 1024}, &source});
            inputs.push_back({"target_cos", {1, targetTokens, 1, 32}, &targetPosition.first});
            inputs.push_back({"target_sin", {1, targetTokens, 1, 32}, &targetPosition.second});
            inputs.push_back({"source_cos", {1, sourceTokens, 1, 32}, &sourcePosition.first});
            inputs.push_back({"source_sin", {1, sourceTokens, 1, 32}, &sourcePosition.second});
        }
        auto output = runCpuGraph(index < 6 ? files.layers[index] : files.finalProjection,
            inputs, "next_value", {1, targetTokens, 1024}, threads, cancel);
        if (!output) return std::nullopt;
        value = std::move(output->values);
        result.actualCpuBackends.push_back(output->actualBackend);
        result.loadSeconds += output->loadSeconds;
        result.forwardSeconds += output->forwardSeconds;
        result.maximumEstimatedMemoryMB = std::max(result.maximumEstimatedMemoryMB, output->estimatedMemoryMB);
        if (observer) observer(index + 1);
        if (cancel.load()) return std::nullopt;
    }
    result.output = std::move(value);
    result.context.resize(files.contextTokens * 1024, 0);
    for (size_t token = 0; token < ids.size(); ++token) {
        for (size_t channel = 0; channel < 1024; ++channel) {
            const float weighted = result.output[token * 1024 + channel] * weights[token];
            require(std::isfinite(weighted), "non-finite weighted adapter output");
            result.context[token * 1024 + channel] = weighted;
        }
    }
    if (cancel.load()) return std::nullopt;
    return result;
}
}  // namespace kiyori::anima
