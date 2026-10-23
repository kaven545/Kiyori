#include "mnn_text_encoder.h"

#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <limits>
#include <memory>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
double seconds(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count();
}
void finite(const std::vector<float>& value) {
    for (float item : value) require(std::isfinite(item), "non-finite Qwen value");
}
void tensorBoundary(MNN::Tensor* tensor, const std::vector<int>& shape) {
    require(tensor && tensor->shape() == shape, "MNN Qwen shape mismatch");
    const auto type = tensor->getType();
    require(type.code == halide_type_float && type.bits == 32 && type.lanes == 1, "MNN Qwen must be FP32");
}
void copyInput(MNN::Tensor* tensor, const std::vector<int>& shape, const std::vector<float>& values) {
    tensorBoundary(tensor, shape);
    MNN::Tensor host(tensor, MNN::Tensor::CAFFE);
    require(host.host<float>() && host.elementSize() == static_cast<int>(values.size()), "Qwen host input allocation failed");
    std::copy(values.begin(), values.end(), host.host<float>());
    require(tensor->copyFromHostTensor(&host), "Qwen host input copy failed");
}
}

std::optional<QwenEncoding> encodeQwen(
    const QwenModelFiles& files, const std::vector<uint32_t>& ids, int threads,
    const std::atomic_bool& cancel, const std::function<void(size_t)>& observer) {
    require(!ids.empty() && ids.size() <= 512 && threads >= 1 && threads <= 8, "invalid Qwen tokens or threads");
    for (uint32_t id : ids) require(id < 151936 && id != 151643, "unsupported Qwen token ID");
    if (cancel.load()) return std::nullopt;
    require(std::filesystem::file_size(files.embedding) == 311164928 &&
                std::filesystem::file_size(files.finalNorm) == 4096, "Qwen host weight size mismatch");
    for (const auto& path : files.layers) {
        const auto size = std::filesystem::file_size(path);
        require(size >= 1024 * 1024 && size <= 128 * 1024 * 1024, "invalid Qwen layer file size");
    }
    const auto initialStart = std::chrono::steady_clock::now();
    QwenEncoding result;
    result.tokens = ids.size();
    const int tokens = static_cast<int>(ids.size());
    result.hidden.resize(ids.size() * 1024);
    std::ifstream embedding(files.embedding, std::ios::binary);
    require(embedding.good(), "Qwen embedding open failed");
    std::array<unsigned char, 2048> row{};
    for (size_t token = 0; token < ids.size(); ++token) {
        if (cancel.load()) return std::nullopt;
        embedding.seekg(static_cast<std::streamoff>(ids[token]) * 2048);
        require(static_cast<bool>(embedding.read(reinterpret_cast<char*>(row.data()), row.size())), "Qwen embedding row read failed");
        for (size_t channel = 0; channel < 1024; ++channel) {
            const uint32_t bits = (static_cast<uint32_t>(row[2 * channel]) |
                                  (static_cast<uint32_t>(row[2 * channel + 1]) << 8)) << 16;
            std::memcpy(&result.hidden[token * 1024 + channel], &bits, sizeof(float));
        }
    }
    finite(result.hidden);
    std::vector<float> norm(1024), bias(ids.size() * ids.size(), 0), cosine(ids.size() * 64), sine(ids.size() * 64);
    std::ifstream normInput(files.finalNorm, std::ios::binary);
    require(static_cast<bool>(normInput.read(reinterpret_cast<char*>(norm.data()), 4096)), "Qwen final norm read failed");
    finite(norm);
    for (size_t token = 0; token < ids.size(); ++token) {
        for (size_t key = token + 1; key < ids.size(); ++key)
            bias[token * ids.size() + key] = -std::numeric_limits<float>::max() / 4.0F;
        for (size_t channel = 0; channel < 64; ++channel) {
            const float frequency = 1.0F / std::pow(1000000.0F, static_cast<float>(channel * 2) / 128.0F);
            const float angle = static_cast<float>(token) * frequency;
            cosine[token * 64 + channel] = std::cos(angle);
            sine[token * 64 + channel] = std::sin(angle);
        }
    }
    result.loadSeconds = seconds(initialStart);
    for (size_t layer = 0; layer < files.layers.size(); ++layer) {
        if (cancel.load()) return std::nullopt;
        {
            const auto loadStart = std::chrono::steady_clock::now();
            std::unique_ptr<MNN::Interpreter> net(MNN::Interpreter::createFromFile(files.layers[layer].c_str()));
            require(static_cast<bool>(net), "MNN Qwen layer load failed");
            net->setSessionMode(MNN::Interpreter::Session_Release);
            net->setSessionMode(MNN::Interpreter::Session_Backend_Fix);
            MNN::BackendConfig backend;
            backend.precision = MNN::BackendConfig::Precision_High;
            backend.memory = MNN::BackendConfig::Memory_Low;
            MNN::ScheduleConfig config;
            config.type = MNN_FORWARD_CPU;
            config.numThread = threads;
            config.backendConfig = &backend;
            auto* session = net->createSession(config);
            require(session != nullptr, "MNN Qwen CPU session creation failed");
            const auto& inputs = net->getSessionInputAll(session);
            require(inputs.size() == 4 && inputs.count("hidden") && inputs.count("bias") &&
                        inputs.count("cosine") && inputs.count("sine"), "MNN Qwen named inputs mismatch");
            net->resizeTensor(inputs.at("hidden"), {1, tokens, 1024});
            net->resizeTensor(inputs.at("bias"), {1, 1, tokens, tokens});
            net->resizeTensor(inputs.at("cosine"), {1, 1, tokens, 64});
            net->resizeTensor(inputs.at("sine"), {1, 1, tokens, 64});
            net->resizeSession(session);
            int resizeStatus = -1;
            require(net->getSessionInfo(session, MNN::Interpreter::RESIZE_STATUS, &resizeStatus) && resizeStatus == 0,
                    "MNN Qwen session is not ready after resize");
            std::array<int, 2> backends{-1, -1};
            require(net->getSessionInfo(session, MNN::Interpreter::BACKENDS, backends.data()) &&
                        (backends[0] == MNN_FORWARD_CPU || backends[0] == MNN_FORWARD_CPU_EXTENSION),
                    "MNN Qwen session must report CPU implementation");
            result.actualCpuBackends.push_back(backends[0]);
            copyInput(inputs.at("hidden"), {1, tokens, 1024}, result.hidden);
            copyInput(inputs.at("bias"), {1, 1, tokens, tokens}, bias);
            copyInput(inputs.at("cosine"), {1, 1, tokens, 64}, cosine);
            copyInput(inputs.at("sine"), {1, 1, tokens, 64}, sine);
            result.loadSeconds += seconds(loadStart);
            const auto forwardStart = std::chrono::steady_clock::now();
            require(net->runSession(session) == MNN::NO_ERROR, "MNN Qwen CPU forward failed");
            result.forwardSeconds += seconds(forwardStart);
            const auto& outputs = net->getSessionOutputAll(session);
            require(outputs.size() == 1 && outputs.count("next_hidden"), "MNN Qwen named output mismatch");
            auto* output = outputs.at("next_hidden");
            tensorBoundary(output, {1, tokens, 1024});
            MNN::Tensor host(output, MNN::Tensor::CAFFE);
            require(output->copyToHostTensor(&host) && host.host<float>() &&
                        host.elementSize() == static_cast<int>(result.hidden.size()), "Qwen host output copy failed");
            std::copy(host.host<float>(), host.host<float>() + result.hidden.size(), result.hidden.begin());
            finite(result.hidden);
            float memory = -1;
            require(net->getSessionInfo(session, MNN::Interpreter::MEMORY, &memory) &&
                        std::isfinite(memory) && memory >= 0, "invalid Qwen MNN memory estimate");
            result.maximumEstimatedMemoryMB = std::max(result.maximumEstimatedMemoryMB, memory);
        }
        if (observer) observer(layer + 1);
        if (cancel.load()) return std::nullopt;
    }
    for (size_t token = 0; token < ids.size(); ++token) {
        double sum = 0;
        for (size_t channel = 0; channel < 1024; ++channel) {
            const double value = result.hidden[token * 1024 + channel];
            sum += value * value;
        }
        const float inverse = static_cast<float>(1 / std::sqrt(sum / 1024 + 1e-6));
        for (size_t channel = 0; channel < 1024; ++channel)
            result.hidden[token * 1024 + channel] = result.hidden[token * 1024 + channel] * inverse * norm[channel];
    }
    finite(result.hidden);
    if (cancel.load()) return std::nullopt;
    return result;
}
}  // namespace kiyori::anima
