#include "mnn_vae_decoder.h"
#include "performance_counters.h"

#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <filesystem>
#include <memory>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void boundary(const MNN::Tensor* tensor, const std::vector<int>& shape) {
    require(tensor && tensor->shape() == shape, "VAE boundary shape mismatch");
    const auto type = tensor->getType();
    require(type.code == halide_type_float && type.bits == 32 && type.lanes == 1, "VAE requires FP32 boundary");
}
double seconds(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count();
}
}

std::optional<VaeDecoding> decodeVae(const std::string& file, const std::vector<float>& latent,
    int threads, const std::atomic_bool& cancel) {
    require(threads >= 1 && threads <= 8 && latent.size() == 16 * 64 * 64, "invalid VAE configuration");
    for (float value : latent) require(std::isfinite(value), "non-finite VAE latent");
    if (cancel.load()) return std::nullopt;
    require(std::filesystem::is_regular_file(file) && std::filesystem::file_size(file) >= 1024 * 1024 &&
        std::filesystem::file_size(file) <= 256 * 1024 * 1024, "invalid VAE model file");
    const auto loadStart = std::chrono::steady_clock::now();
    // CPU解码的会话装载与实际forward分别记录，不将44秒都归因于算子。
    auto loadTimer = std::make_unique<PerformanceScope>(PerformanceMetric::VaeLoad);
    std::unique_ptr<MNN::Interpreter> net(MNN::Interpreter::createFromFile(file.c_str()));
    require(static_cast<bool>(net), "VAE model load failed");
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
    require(session != nullptr, "VAE CPU session creation failed");
    std::array<int, 2> backends{-1, -1};
    require(net->getSessionInfo(session, MNN::Interpreter::BACKENDS, backends.data()) &&
        (backends[0] == MNN_FORWARD_CPU || backends[0] == MNN_FORWARD_CPU_EXTENSION), "VAE CPU backend mismatch");
    const auto& inputs = net->getSessionInputAll(session);
    const auto& outputs = net->getSessionOutputAll(session);
    require(inputs.size() == 1 && outputs.size() == 1 && inputs.count("vae_latent") && outputs.count("raw_decoded"),
        "VAE named boundary mismatch");
    auto* input = inputs.at("vae_latent");
    auto* output = outputs.at("raw_decoded");
    boundary(input, {1, 16, 1, 64, 64});
    boundary(output, {1, 3, 1, 512, 512});
    MNN::Tensor hostInput(input, MNN::Tensor::CAFFE);
    require(hostInput.host<float>() && hostInput.elementSize() == static_cast<int>(latent.size()), "VAE input allocation failed");
    std::copy(latent.begin(), latent.end(), hostInput.host<float>());
    require(input->copyFromHostTensor(&hostInput), "VAE input copy failed");
    VaeDecoding result;
    result.actualBackend = backends[0];
    result.loadSeconds = seconds(loadStart);
    loadTimer.reset();
    if (cancel.load()) return std::nullopt;
    const auto forwardStart = std::chrono::steady_clock::now();
    {
        PerformanceScope timer(PerformanceMetric::VaeCompute);
        require(net->runSession(session) == MNN::NO_ERROR, "VAE forward failed");
    }
    result.forwardSeconds = seconds(forwardStart);
    if (cancel.load()) return std::nullopt;
    MNN::Tensor hostOutput(output, MNN::Tensor::CAFFE);
    constexpr size_t count = 3 * 512 * 512;
    require(output->copyToHostTensor(&hostOutput) && hostOutput.host<float>() &&
        hostOutput.elementSize() == static_cast<int>(count), "VAE output copy failed");
    result.raw.assign(hostOutput.host<float>(), hostOutput.host<float>() + count);
    for (float value : result.raw) require(std::isfinite(value), "non-finite VAE output");
    require(net->getSessionInfo(session, MNN::Interpreter::MEMORY, &result.estimatedMemoryMB) &&
        std::isfinite(result.estimatedMemoryMB) && result.estimatedMemoryMB >= 0, "invalid VAE memory estimate");
    if (cancel.load()) return std::nullopt;
    return result;
}
}  // namespace kiyori::anima
