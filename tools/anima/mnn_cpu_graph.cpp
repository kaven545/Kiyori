#include "mnn_cpu_graph.h"

#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <filesystem>
#include <memory>
#include <set>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
size_t elements(const std::vector<int>& shape) {
    require(!shape.empty() && shape.size() <= 4, "invalid CPU graph rank");
    size_t count = 1;
    for (int dimension : shape) {
        require(dimension > 0 && static_cast<size_t>(dimension) <= 4 * 1024 * 1024 / count,
                "invalid CPU graph dimensions");
        count *= static_cast<size_t>(dimension);
    }
    return count;
}
void boundary(const MNN::Tensor* tensor, const std::vector<int>& shape) {
    require(tensor && tensor->shape() == shape, "CPU graph tensor shape mismatch");
    const auto type = tensor->getType();
    require(type.code == halide_type_float && type.bits == 32 && type.lanes == 1,
            "CPU graph tensor must be FP32");
}
void finite(const std::vector<float>& values) {
    for (float value : values) require(std::isfinite(value), "non-finite CPU graph tensor");
}
double seconds(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count();
}
}

std::optional<CpuGraphOutput> runCpuGraph(const std::string& path,
    const std::vector<CpuGraphInput>& inputs, const std::string& outputName,
    const std::vector<int>& outputShape, int threads, const std::atomic_bool& cancel) {
    require(threads >= 1 && threads <= 8 && !inputs.empty() && inputs.size() <= 6 && !outputName.empty(),
            "invalid CPU graph configuration");
    const size_t outputElements = elements(outputShape);
    std::set<std::string> names;
    for (const auto& input : inputs) {
        require(!input.name.empty() && names.insert(input.name).second && input.values &&
                    input.values->size() == elements(input.shape), "invalid CPU graph input");
        finite(*input.values);
    }
    if (cancel.load()) return std::nullopt;
    const auto size = std::filesystem::file_size(path);
    require(size >= 1024 * 1024 && size <= 256 * 1024 * 1024, "invalid CPU graph model size");
    const auto loadStart = std::chrono::steady_clock::now();
    std::unique_ptr<MNN::Interpreter> net(MNN::Interpreter::createFromFile(path.c_str()));
    require(static_cast<bool>(net), "CPU graph load failed");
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
    require(session != nullptr, "CPU graph session creation failed");
    const auto& tensors = net->getSessionInputAll(session);
    require(tensors.size() == inputs.size(), "CPU graph named inputs mismatch");
    for (const auto& input : inputs) {
        require(tensors.count(input.name) == 1, "CPU graph named input missing");
        net->resizeTensor(tensors.at(input.name), input.shape);
    }
    net->resizeSession(session);
    int resizeStatus = -1;
    require(net->getSessionInfo(session, MNN::Interpreter::RESIZE_STATUS, &resizeStatus) && resizeStatus == 0,
            "CPU graph session resize failed");
    std::array<int, 2> backends{-1, -1};
    require(net->getSessionInfo(session, MNN::Interpreter::BACKENDS, backends.data()) &&
                (backends[0] == MNN_FORWARD_CPU || backends[0] == MNN_FORWARD_CPU_EXTENSION),
            "CPU graph requires CPU implementation");
    for (const auto& input : inputs) {
        auto* tensor = tensors.at(input.name);
        boundary(tensor, input.shape);
        MNN::Tensor host(tensor, MNN::Tensor::CAFFE);
        require(host.host<float>() && host.elementSize() == static_cast<int>(input.values->size()),
                "CPU graph host input allocation failed");
        std::copy(input.values->begin(), input.values->end(), host.host<float>());
        require(tensor->copyFromHostTensor(&host), "CPU graph host input copy failed");
    }
    CpuGraphOutput result;
    result.actualBackend = backends[0];
    result.loadSeconds = seconds(loadStart);
    if (cancel.load()) return std::nullopt;
    const auto forwardStart = std::chrono::steady_clock::now();
    require(net->runSession(session) == MNN::NO_ERROR, "CPU graph forward failed");
    result.forwardSeconds = seconds(forwardStart);
    if (cancel.load()) return std::nullopt;
    const auto& outputs = net->getSessionOutputAll(session);
    require(outputs.size() == 1 && outputs.count(outputName), "CPU graph named output mismatch");
    auto* tensor = outputs.at(outputName);
    boundary(tensor, outputShape);
    MNN::Tensor host(tensor, MNN::Tensor::CAFFE);
    require(tensor->copyToHostTensor(&host) && host.host<float>() &&
                host.elementSize() == static_cast<int>(outputElements), "CPU graph host output copy failed");
    result.values.assign(host.host<float>(), host.host<float>() + outputElements);
    finite(result.values);
    require(net->getSessionInfo(session, MNN::Interpreter::MEMORY, &result.estimatedMemoryMB) &&
                std::isfinite(result.estimatedMemoryMB) && result.estimatedMemoryMB >= 0,
            "invalid CPU graph memory estimate");
    if (cancel.load()) return std::nullopt;
    return result;
}
}  // namespace kiyori::anima
