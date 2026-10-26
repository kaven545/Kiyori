#include "neuron_runtime.h"
#include "performance_counters.h"
#include "host_parallel.h"

#include <neuron/api/NeuronAdapter.h>
#include <dlfcn.h>

#include <cmath>
#include <limits>
#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void check(int status, const char* stage) {
    if (status != NEURON_NO_ERROR) {
        throw std::runtime_error(std::string(stage) + " failed with Neuron status " + std::to_string(status));
    }
}
bool boundedBytes(size_t bytes) {
    return bytes > 0 && bytes <= 256 * 1024 * 1024 && bytes % sizeof(float) == 0;
}
bool rawBytes(size_t bytes) { return bytes > 0 && bytes <= 256 * 1024 * 1024; }
void boundary(bool input, size_t index, size_t expected, size_t actual, NeuronGraphLocation location = {}) {
    if (expected != actual) {
        // 数字直接来自已审计合同和驱动查询；不记录库、模型路径或缓冲区内容。
        throw std::runtime_error(std::string("Neuron boundary ") + (input ? "input" : "output")
            + " index=" + std::to_string(index) + " expected=" + std::to_string(expected)
            + " actual=" + std::to_string(actual) + " block=" + std::to_string(location.block)
            + " graph=" + std::to_string(location.graph));
    }
}
bool disjoint(const void* first, size_t firstSize, const void* second, size_t secondSize) {
    const auto a = reinterpret_cast<uintptr_t>(first), b = reinterpret_cast<uintptr_t>(second);
    // 差值比较避免 end = pointer + size 在恶意长度下溢出。
    return a <= b ? firstSize <= b - a : secondSize <= a - b;
}
void outputShape(size_t index, int axis, uint32_t expected, uint32_t actual, int graph) {
    if (expected != actual) throw std::runtime_error("Neuron output shape index=" + std::to_string(index) +
        " axis=" + std::to_string(axis) + " expected=" + std::to_string(expected) +
        " actual=" + std::to_string(actual) + " graph=" + std::to_string(graph));
}
template <typename Function> Function symbol(void* library, const char* name) {
    dlerror();
    void* result = dlsym(library, name);
    const char* error = dlerror();
    if (error || !result) throw std::runtime_error(std::string("missing Neuron symbol: ") + name);
    return reinterpret_cast<Function>(result);
}
}  // namespace

struct NeuronRuntime::Impl {
    void* library = nullptr;
    NeuronRuntimeVersion runtimeVersion{};
#define ANIMA_NEURON_FUNCTIONS(X) \
    X(Neuron_getVersion) X(Neuron_getDeviceCount) X(Neuron_getDevice) X(NeuronDevice_getName) \
    X(NeuronModel_restoreFromCompiledNetwork) X(NeuronModel_free) X(NeuronCompilation_free) \
    X(NeuronCompilation_getInputPaddedSize) X(NeuronCompilation_getOutputPaddedSize) \
    X(NeuronExecution_create) X(NeuronExecution_free) X(NeuronExecution_setInput) \
    X(NeuronExecution_setOutput) X(NeuronExecution_compute) \
    X(NeuronCompilation_getPreference) X(NeuronExecution_setBoostHint) \
    X(NeuronExecution_getOutputOperandRank) X(NeuronExecution_getOutputOperandDimensions)
#define DECLARE_FUNCTION(name) decltype(&::name) name = nullptr;
    ANIMA_NEURON_FUNCTIONS(DECLARE_FUNCTION)
#undef DECLARE_FUNCTION
    ~Impl() { if (library) dlclose(library); }
    void load(const std::string& path) {
        require(!path.empty() && path.front() == '/' && path.find('\0') == std::string::npos,
                "Neuron adapter requires one explicit absolute library path");
        library = dlopen(path.c_str(), RTLD_NOW | RTLD_LOCAL);
        require(library != nullptr, "cannot load explicitly selected Neuron adapter");
#define LOAD_FUNCTION(name) name = symbol<decltype(name)>(library, #name);
        ANIMA_NEURON_FUNCTIONS(LOAD_FUNCTION)
#undef LOAD_FUNCTION
#undef ANIMA_NEURON_FUNCTIONS
        check(Neuron_getVersion(&runtimeVersion), "getVersion");
        require(runtimeVersion.major == 8, "Neuron runtime major must be 8");
    }
};

NeuronRuntime::NeuronRuntime(const std::string& libraryPath) : impl_(std::make_shared<Impl>()) {
    impl_->load(libraryPath);
}
NeuronVersion NeuronRuntime::version() const {
    const auto value = impl_->runtimeVersion;
    return {value.major, value.minor, value.patch};
}
std::vector<std::string> NeuronRuntime::deviceNames() const {
    uint32_t count = 0;
    check(impl_->Neuron_getDeviceCount(&count), "getDeviceCount");
    require(count > 0 && count <= 32, "invalid Neuron device count");
    std::vector<std::string> result;
    for (uint32_t index = 0; index < count; ++index) {
        NeuronDevice* device = nullptr;
        const char* name = nullptr;
        check(impl_->Neuron_getDevice(index, &device), "getDevice");
        require(device != nullptr, "Neuron returned no device");
        check(impl_->NeuronDevice_getName(device, &name), "getDeviceName");
        require(name != nullptr, "Neuron returned no device name");
        size_t length = 0;
        while (length < 1024 && name[length] != '\0') ++length;
        require(length > 0 && length < 1024, "invalid Neuron device name");
        result.emplace_back(name, length);
    }
    return result;
}

struct NeuronByteGraph::Impl {
    std::shared_ptr<NeuronRuntime::Impl> api;
    NeuronCompiledSource compiled;
    std::vector<size_t> inputs, outputs;
    std::vector<NeuronLogicalOutput> logicalOutputs;
    NeuronGraphLocation location;
    NeuronModel* model = nullptr;
    NeuronCompilation* compilation = nullptr;
    ~Impl() {
        PerformanceScope timer(PerformanceMetric::Release);
        if (compilation) api->NeuronCompilation_free(compilation);
        if (model) api->NeuronModel_free(model);
    }
};

NeuronByteGraph::NeuronByteGraph(const NeuronRuntime& runtime,
        std::shared_ptr<const std::vector<uint8_t>> compiled,
        std::vector<size_t> inputBytes, std::vector<size_t> outputBytes,
        std::vector<NeuronLogicalOutput> logicalOutputs, NeuronGraphLocation location)
    : NeuronByteGraph(runtime, NeuronCompiledSource(std::move(compiled)), std::move(inputBytes), std::move(outputBytes),
                      std::move(logicalOutputs), location) {}

NeuronByteGraph::NeuronByteGraph(const NeuronRuntime& runtime, NeuronCompiledSource compiled,
        std::vector<size_t> inputBytes, std::vector<size_t> outputBytes,
        std::vector<NeuronLogicalOutput> logicalOutputs, NeuronGraphLocation location) : impl_(std::make_unique<Impl>()) {
    PerformanceScope timer(PerformanceMetric::Restore);
    require(!compiled.empty() && compiled.size() <= 512 * 1024 * 1024,
            "compiled Neuron graph must be nonempty and bounded");
    require(!inputBytes.empty() && inputBytes.size() <= 128 && !outputBytes.empty() && outputBytes.size() <= 8,
            "invalid raw graph IO count");
    for (size_t size : inputBytes) require(rawBytes(size), "invalid raw graph input size");
    for (size_t size : outputBytes) require(rawBytes(size), "invalid raw graph output size");
    require(logicalOutputs.empty() || logicalOutputs.size() == outputBytes.size(), "invalid logical output count");
    for (size_t index = 0; index < logicalOutputs.size(); ++index) {
        const auto& tensor = logicalOutputs[index];
        require(!tensor.dimensions.empty() && tensor.dimensions.size() <= 8 &&
                (tensor.elementBytes == 1 || tensor.elementBytes == 2 || tensor.elementBytes == 4), "invalid logical output type");
        size_t bytes = tensor.elementBytes;
        for (auto dimension : tensor.dimensions) {
            require(dimension > 0 && dimension <= 4096 && bytes <= outputBytes[index] / dimension, "invalid logical output extent");
            bytes *= dimension;
        }
        require(bytes == outputBytes[index], "logical output byte count mismatch");
    }
    require(location.block >= -1 && location.block < 28 && location.graph >= -1 && location.graph < 5,
            "invalid raw Neuron graph location");
    impl_->api = runtime.impl_;
    impl_->compiled = std::move(compiled);
    impl_->inputs = std::move(inputBytes);
    impl_->outputs = std::move(outputBytes);
    impl_->logicalOutputs = std::move(logicalOutputs);
    impl_->location = location;
    impl_->compiled.verifyUnchanged();
    check(impl_->api->NeuronModel_restoreFromCompiledNetwork(&impl_->model, &impl_->compilation,
          impl_->compiled.data(), impl_->compiled.size()), "restoreFromCompiledNetwork");
    require(impl_->model && impl_->compilation, "restore returned incomplete Neuron handles");
    impl_->compiled.verifyUnchanged();
    int preference = -1;
    check(impl_->api->NeuronCompilation_getPreference(impl_->compilation, &preference), "getPreference");
    require(preference == NEURON_PREFER_SUSTAINED_SPEED || preference == NEURON_PREFER_FAST_SINGLE_ANSWER
                || preference == NEURON_PREFER_TURBO_BOOST, "Neuron graph has low power or unknown preference");
    for (size_t index = 0; index < impl_->inputs.size(); ++index) {
        size_t actual = 0;
        check(impl_->api->NeuronCompilation_getInputPaddedSize(impl_->compilation,
              static_cast<int32_t>(index), &actual), "getInputPaddedSize");
        boundary(true, index, impl_->inputs[index], actual, location);
    }
    for (size_t index = 0; index < impl_->outputs.size(); ++index) {
        size_t actual = 0;
        check(impl_->api->NeuronCompilation_getOutputPaddedSize(impl_->compilation,
              static_cast<int32_t>(index), &actual), "getOutputPaddedSize");
        if (impl_->logicalOutputs.empty() || actual < impl_->outputs[index]) {
            boundary(false, index, impl_->outputs[index], actual, location);
        }
        // PaddedSize描述内部对齐布局，不可当作外部逻辑tensor尺寸或据此分配数GB。
        // 显式逻辑合同仍由setOutput(length)检查缓冲是否足够，完成后再核对完整rank/shape。
        // 未提供逻辑合同的既有调用继续严格要求字节相等，不按错误结果自动换模式。
    }
}
NeuronByteGraph::~NeuronByteGraph() = default;

void NeuronByteGraph::execute(const std::vector<NeuronInputBytes>& inputs,
                              const std::vector<NeuronOutputBytes>& outputs) {
    PerformanceScope timer(PerformanceMetric::GraphBoundary);
    require(inputs.size() == impl_->inputs.size() && outputs.size() == impl_->outputs.size(), "raw graph IO count mismatch");
    for (size_t index = 0; index < inputs.size(); ++index) {
        require(inputs[index].data && inputs[index].size == impl_->inputs[index], "raw graph input mismatch");
    }
    for (size_t index = 0; index < outputs.size(); ++index) {
        const auto output = outputs[index];
        require(output.data && output.size == impl_->outputs[index], "raw graph output mismatch");
        for (const auto input : inputs)
            require(disjoint(input.data, input.size, output.data, output.size), "raw graph input/output alias");
        for (size_t previous = 0; previous < index; ++previous)
            require(disjoint(outputs[previous].data, outputs[previous].size, output.data, output.size), "raw graph output alias");
    }
    impl_->compiled.verifyUnchanged();
    auto destroy = [&](NeuronExecution* execution) { if (execution) impl_->api->NeuronExecution_free(execution); };
    NeuronExecution* raw = nullptr;
    const int created = impl_->api->NeuronExecution_create(impl_->compilation, &raw);
    std::unique_ptr<NeuronExecution, decltype(destroy)> execution(raw, destroy);
    check(created, "createExecution");
    require(execution != nullptr, "Neuron returned no execution");
    check(impl_->api->NeuronExecution_setBoostHint(execution.get(), 100), "setBoostHint");
    for (size_t index = 0; index < inputs.size(); ++index)
        check(impl_->api->NeuronExecution_setInput(execution.get(), static_cast<int32_t>(index), nullptr,
              inputs[index].data, inputs[index].size), "setInput");
    for (size_t index = 0; index < outputs.size(); ++index)
        check(impl_->api->NeuronExecution_setOutput(execution.get(), static_cast<int32_t>(index), nullptr,
              outputs[index].data, outputs[index].size), "setOutput");
    {
        PerformanceScope compute(PerformanceMetric::Compute);
        // 细分已定位的Harem四图耗时；不改变boost、精度、图或执行状态。
        if (impl_->location.graph >= 0 && impl_->location.graph < 4) {
            PerformanceScope graphTimer(static_cast<PerformanceMetric>(
                static_cast<size_t>(PerformanceMetric::DitGraph0) + static_cast<size_t>(impl_->location.graph)));
            check(impl_->api->NeuronExecution_compute(execution.get()), "compute");
        } else check(impl_->api->NeuronExecution_compute(execution.get()), "compute");
    }
    for (size_t index = 0; index < impl_->logicalOutputs.size(); ++index) {
        const auto& expected = impl_->logicalOutputs[index].dimensions;
        uint32_t rank = 0;
        check(impl_->api->NeuronExecution_getOutputOperandRank(execution.get(), static_cast<int32_t>(index), &rank), "getOutputOperandRank");
        outputShape(index, -1, static_cast<uint32_t>(expected.size()), rank, impl_->location.graph);
        std::vector<uint32_t> actual(rank);
        check(impl_->api->NeuronExecution_getOutputOperandDimensions(execution.get(), static_cast<int32_t>(index), actual.data()),
              "getOutputOperandDimensions");
        for (size_t dimension = 0; dimension < expected.size(); ++dimension)
            outputShape(index, static_cast<int>(dimension), expected[dimension], actual[dimension], impl_->location.graph);
    }
    impl_->compiled.verifyUnchanged();
}

struct NeuronGraph::Impl {
    // API 必须最后释放，DLA 必须覆盖 model/compilation 的整个生命周期。
    std::shared_ptr<NeuronRuntime::Impl> api;
    std::shared_ptr<const std::vector<uint8_t>> compiled;
    std::vector<size_t> inputBytes;
    size_t outputBytes = 0;
    NeuronModel* model = nullptr;
    NeuronCompilation* compilation = nullptr;
    ~Impl() {
        PerformanceScope timer(PerformanceMetric::Release);
        if (compilation) api->NeuronCompilation_free(compilation);
        if (model) api->NeuronModel_free(model);
    }
};

NeuronGraph::NeuronGraph(const NeuronRuntime& runtime, std::shared_ptr<const std::vector<uint8_t>> compiled,
                         std::vector<size_t> inputBytes, size_t outputBytes, NeuronGraphLocation location)
    : impl_(std::make_unique<Impl>()) {
    PerformanceScope timer(PerformanceMetric::Restore);
    require((location.block == -1 && location.graph == -1)
                || (location.block >= 0 && location.block < 28 && location.graph >= 0 && location.graph < 5),
            "invalid Neuron graph location");
    require(compiled && !compiled->empty() && compiled->size() <= 512 * 1024 * 1024,
            "compiled Neuron graph must be nonempty and bounded");
    require(!inputBytes.empty() && inputBytes.size() <= 3 && boundedBytes(outputBytes), "invalid graph IO contract");
    for (const auto bytes : inputBytes) require(boundedBytes(bytes), "invalid graph input size");
    impl_->api = runtime.impl_;
    impl_->compiled = std::move(compiled);
    impl_->inputBytes = std::move(inputBytes);
    impl_->outputBytes = outputBytes;
    check(impl_->api->NeuronModel_restoreFromCompiledNetwork(&impl_->model, &impl_->compilation,
          impl_->compiled->data(), impl_->compiled->size()), "restoreFromCompiledNetwork");
    require(impl_->model && impl_->compilation, "restore returned incomplete Neuron handles");
    // restore 返回已完成的 compilation；此时 setPreference 会 BAD_STATE。只查询既有偏好，
    // 编译器已选 sustained，恢复若为 fast/turbo 同样支持最高 boost，不能在运行时重写编译状态。
    int preference = -1;
    check(impl_->api->NeuronCompilation_getPreference(impl_->compilation, &preference), "getPreference");
    require(preference == NEURON_PREFER_SUSTAINED_SPEED || preference == NEURON_PREFER_FAST_SINGLE_ANSWER
                || preference == NEURON_PREFER_TURBO_BOOST, "Neuron graph has low power or unknown preference");
    for (size_t index = 0; index < impl_->inputBytes.size(); ++index) {
        size_t actual = 0;
        check(impl_->api->NeuronCompilation_getInputPaddedSize(impl_->compilation,
              static_cast<int32_t>(index), &actual), "getInputPaddedSize");
        boundary(true, index, impl_->inputBytes[index], actual, location);
    }
    size_t actual = 0;
    check(impl_->api->NeuronCompilation_getOutputPaddedSize(impl_->compilation, 0, &actual), "getOutputPaddedSize");
    boundary(false, 0, impl_->outputBytes, actual, location);
}
NeuronGraph::~NeuronGraph() = default;

void NeuronGraph::execute(const std::vector<const std::vector<float>*>& inputs, std::vector<float>& output) {
    PerformanceScope timer(PerformanceMetric::GraphBoundary);
    require(inputs.size() == impl_->inputBytes.size(), "Neuron graph input count mismatch");
    for (size_t index = 0; index < inputs.size(); ++index) {
        require(inputs[index] && inputs[index] != &output
                    && inputs[index]->size() == impl_->inputBytes[index] / sizeof(float), "Neuron graph input mismatch or alias");
        const auto& tensor = *inputs[index];
        hostParallelFor(tensor.size(), 32768, tensor.size() >= 262144, [&](size_t begin, size_t end) {
            for (size_t offset = begin; offset < end; ++offset)
                require(std::isfinite(tensor[offset]), "non-finite Neuron graph input");
        });
    }
    // C API 规定借入 buffer 必须活到 execution 释放；每次调用新建 execution，并在
    // 返回/异常之前释放，不能把它缓存到输入 vector 已析构之后。
    auto destroy = [&](NeuronExecution* execution) { if (execution) impl_->api->NeuronExecution_free(execution); };
    NeuronExecution* raw = nullptr;
    const int created = impl_->api->NeuronExecution_create(impl_->compilation, &raw);
    std::unique_ptr<NeuronExecution, decltype(destroy)> execution(raw, destroy);
    check(created, "createExecution");
    require(execution != nullptr, "Neuron returned no execution");
    check(impl_->api->NeuronExecution_setBoostHint(execution.get(), 100), "setBoostHint");
    for (size_t index = 0; index < inputs.size(); ++index) {
        check(impl_->api->NeuronExecution_setInput(execution.get(), static_cast<int32_t>(index), nullptr,
              inputs[index]->data(), impl_->inputBytes[index]), "setInput");
    }
    output.assign(impl_->outputBytes / sizeof(float), std::numeric_limits<float>::quiet_NaN());
    check(impl_->api->NeuronExecution_setOutput(execution.get(), 0, nullptr, output.data(), impl_->outputBytes), "setOutput");
    {
        PerformanceScope computeTimer(PerformanceMetric::Compute);
        check(impl_->api->NeuronExecution_compute(execution.get()), "compute");
    }
    hostParallelFor(output.size(), 32768, output.size() >= 262144, [&](size_t begin, size_t end) {
        for (size_t offset = begin; offset < end; ++offset)
            require(std::isfinite(output[offset]), "non-finite or unwritten Neuron graph output");
    });
}
}  // namespace kiyori::anima
