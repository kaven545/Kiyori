// P1 基础图宿主编译器；只接受本工具生成的 ANIMANG2，不提供 CPU 执行或替代后端。
#include <neuron/api/NeuronAdapter.h>
#include <dlfcn.h>
#include <cstring>
#include <cmath>
#include <fstream>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>
#include "graph_shape_limits.h"

namespace {
void check(int code, const char* stage) {
    if (code != NEURON_NO_ERROR) throw std::runtime_error(std::string(stage) + ": " + std::to_string(code));
}
template<class T> T read(std::ifstream& stream) {
    T value{};
    if (!stream.read(reinterpret_cast<char*>(&value), sizeof(T))) throw std::runtime_error("truncated graph");
    return value;
}
std::vector<uint32_t> indices(std::ifstream& stream, uint32_t count, uint32_t limit) {
    if (count > 10000) throw std::runtime_error("invalid index count");
    std::vector<uint32_t> values(count);
    for (auto& value : values) {
        value = read<uint32_t>(stream);
        if (value >= limit) throw std::runtime_error("operand index out of bounds");
    }
    return values;
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 6 || (std::string(argv[5]) != "true" && std::string(argv[5]) != "false")) {
            throw std::runtime_error("expected graph constants dla report allow-fp16(true|false)");
        }
        const bool allowFp16 = std::string(argv[5]) == "true";
        std::ifstream graph(argv[1], std::ios::binary), data(argv[2], std::ios::binary | std::ios::ate);
        if (!graph || !data) throw std::runtime_error("input open failed");
        char magic[8];
        if (!graph.read(magic, 8) || std::memcmp(magic, "ANIMANG2", 8)) throw std::runtime_error("invalid graph magic");
        const auto count = read<uint32_t>(graph), operations = read<uint32_t>(graph);
        const auto inputCount = read<uint32_t>(graph), outputCount = read<uint32_t>(graph);
        if (!count || count > 50000 || !operations || operations > 10000 || !inputCount || !outputCount) {
            throw std::runtime_error("invalid graph counts");
        }
        const auto dataSize = data.tellg();
        if (dataSize <= 0 || dataSize > 1024LL * 1024 * 1024) throw std::runtime_error("invalid constants size");
        std::vector<char> constants(static_cast<size_t>(dataSize));
        data.seekg(0);
        if (!data.read(constants.data(), dataSize)) throw std::runtime_error("truncated constants");
        NeuronRuntimeVersion version{};
        check(Neuron_getVersion(&version), "version");
        if (version.major != 8) throw std::runtime_error("expected Neuron 8");
        NeuronModel* rawModel = nullptr;
        check(NeuronModel_create(&rawModel), "model_create");
        std::unique_ptr<NeuronModel, decltype(&NeuronModel_free)> model(rawModel, NeuronModel_free);
        std::vector<size_t> operandBytes;
        for (uint32_t i = 0; i < count; ++i) {
            const auto type = read<int32_t>(graph);
            const auto rank = read<uint32_t>(graph);
            if (rank > 4 || (type != 0 && type != 1 && type != 3 && type != 4 && type != 6 && type != 7 && type != 11 && type != 9014)) {
                throw std::runtime_error("invalid operand type/rank");
            }
            std::vector<uint32_t> dimensions(rank);
            for (auto& dimension : dimensions) {
                dimension = read<uint32_t>(graph);
            }
            const auto elements = kiyori::anima::checkedGraphElements(dimensions);
            operandBytes.push_back(type == 3 ? elements * sizeof(float) : 0);
            const auto offset = read<uint64_t>(graph), size = read<uint64_t>(graph);
            if (offset > constants.size() || size > constants.size() - offset) throw std::runtime_error("constant out of bounds");
            const auto scale = read<float>(graph);
            const auto channel = read<int32_t>(graph);
            const auto channelCount = read<uint32_t>(graph);
            if (!std::isfinite(scale) || scale < 0 || (type == 7 && scale <= 0)) throw std::runtime_error("invalid operand scale");
            const bool perChannel = type == 11 || type == 9014;
            if (perChannel ? (channel < 0 || static_cast<uint32_t>(channel) >= rank || channelCount != dimensions[channel])
                           : (channel != -1 || channelCount != 0)) throw std::runtime_error("invalid channel scale shape");
            std::vector<float> scales(channelCount);
            for (auto& value : scales) {
                value = read<float>(graph);
                if (!std::isfinite(value) || value <= 0) throw std::runtime_error("invalid channel scale");
            }
            const NeuronOperandType operand{type, rank, dimensions.data(), scale, 0};
            check(NeuronModel_addOperand(model.get(), &operand), "add_operand");
            if (perChannel) {
                const NeuronSymmPerChannelQuantParams parameters{static_cast<uint32_t>(channel), channelCount, scales.data()};
                check(NeuronModel_setOperandSymmPerChannelQuantParams(model.get(), i, &parameters), "channel_scales");
            }
            if (size) check(NeuronModel_setOperandValue(model.get(), i, constants.data() + offset, size), "set_constant");
        }
        for (uint32_t i = 0; i < operations; ++i) {
            const auto code = read<int32_t>(graph);
            const auto inputs = indices(graph, read<uint32_t>(graph), count);
            const auto outputs = indices(graph, read<uint32_t>(graph), count);
            check(NeuronModel_addOperation(model.get(), static_cast<NeuronOperationType>(code), inputs.size(), inputs.data(),
                                           outputs.size(), outputs.data()), "add_operation");
        }
        const auto inputs = indices(graph, inputCount, count), outputs = indices(graph, outputCount, count);
        if (graph.peek() != std::char_traits<char>::eof()) throw std::runtime_error("trailing graph bytes");
        check(NeuronModel_identifyInputsAndOutputs(model.get(), inputCount, inputs.data(), outputCount, outputs.data()), "identify_io");
        check(NeuronModel_relaxComputationFloat32toFloat16(model.get(), allowFp16), "relax_fp16");
        check(NeuronModel_finish(model.get()), "model_finish");
        using Create = int (*)(NeuronModel*, NeuronCompilation**, const char*);
        const auto create = reinterpret_cast<Create>(dlsym(RTLD_DEFAULT, "NeuronCompilation_createWithOptions"));
        if (!create) throw std::runtime_error("missing AOT create API");
        NeuronCompilation* rawCompilation = nullptr;
        check(create(model.get(), &rawCompilation, "--opt-accuracy --opt 3"), "compilation_create");
        std::unique_ptr<NeuronCompilation, decltype(&NeuronCompilation_free)> compilation(rawCompilation, NeuronCompilation_free);
        check(NeuronCompilation_setPreference(compilation.get(), NEURON_PREFER_SUSTAINED_SPEED), "preference");
        auto supported = std::make_unique<bool[]>(operations);
        check(NeuronCompilation_getSupportedOperations(compilation.get(), operations, supported.get()), "supported_operations");
        bool allSupported = true;
        {
            std::ofstream report(argv[4]);
            report << "{\"status\": \"queried\", \"neuron_version\": \"" << int(version.major) << '.' << int(version.minor) << '.' << int(version.patch)
                   << "\", \"supported\": [";
            for (uint32_t i = 0; i < operations; ++i) {
                if (i) report << ',';
                report << (supported[i] ? "true" : "false");
                allSupported = allSupported && supported[i];
            }
            report << "], \"device_executed\": false}\n";
            report.close();
            if (!report) throw std::runtime_error("support query report write failed");
        }
        if (!allSupported) throw std::runtime_error("unsupported operations; see report, refusing fallback");
        check(NeuronCompilation_finish(compilation.get()), "compilation_finish");
        // 编译成功不保证外部 buffer 合同可用。一维 packed QKV 在锁定 SDK 中可出现
        // 查询成功却返回 0 字节；此处拒绝产物，不能留到手机首步才发现或猜测 padding。
        auto boundary = [&](const std::vector<uint32_t>& operands, bool input) {
            std::vector<size_t> sizes;
            for (size_t index = 0; index < operands.size(); ++index) {
                const size_t expected = operandBytes.at(operands[index]);
                size_t actual = 0;
                check(input ? NeuronCompilation_getInputPaddedSize(compilation.get(), index, &actual)
                            : NeuronCompilation_getOutputPaddedSize(compilation.get(), index, &actual),
                      input ? "input_padded_size" : "output_padded_size");
                if (!expected || actual != expected) {
                    throw std::runtime_error(std::string("compiled FP32 ") + (input ? "input" : "output")
                        + " boundary mismatch index=" + std::to_string(index)
                        + " expected=" + std::to_string(expected) + " actual=" + std::to_string(actual));
                }
                sizes.push_back(actual);
            }
            return sizes;
        };
        const auto inputBytes = boundary(inputs, true), outputBytes = boundary(outputs, false);
        size_t size = 0;
        check(NeuronCompilation_getCompiledNetworkSize(compilation.get(), &size), "compiled_size");
        if (!size || size > 2ULL * 1024 * 1024 * 1024) throw std::runtime_error("invalid DLA size");
        std::vector<char> binary(size);
        check(NeuronCompilation_storeCompiledNetwork(compilation.get(), binary.data(), size), "store_dla");
        std::ofstream artifact(argv[3], std::ios::binary);
        artifact.write(binary.data(), size);
        artifact.close();
        if (!artifact) throw std::runtime_error("DLA write failed");
        std::ofstream report(argv[4]);
        report << "{\"status\": \"compiled\", \"neuron_version\": \"" << int(version.major) << '.' << int(version.minor) << '.' << int(version.patch)
               << "\", \"all_operations_supported\": true, \"operation_count\": " << operations
               << ", \"dla_bytes\": " << size << ", \"fp16_relaxation\": " << (allowFp16 ? "true" : "false")
               << ", \"device_executed\": false, \"input_bytes\": [";
        for (size_t i = 0; i < inputBytes.size(); ++i) report << (i ? "," : "") << inputBytes[i];
        report << "], \"output_bytes\": [";
        for (size_t i = 0; i < outputBytes.size(); ++i) report << (i ? "," : "") << outputBytes[i];
        report << "]}\n";
        report.close();
        if (!report) throw std::runtime_error("report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "compile_graph: " << error.what() << '\n';
        return 1;
    }
}
