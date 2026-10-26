// 仅供宿主 ABI/生命周期测试；不编译进产品，不是推理回退。
#include <neuron/api/NeuronAdapter.h>

#include <cstdint>
#include <array>
#include <cmath>
#include <cstring>
#include <vector>

struct NeuronModel {};
struct NeuronCompilation {
    size_t rows = 0;
    uint8_t branch = 0;
    int preference = NEURON_PREFER_SUSTAINED_SPEED;
    const uint8_t* compiled = nullptr;
    size_t compiledBytes = 0;
};
struct NeuronDevice {};
struct NeuronExecution {
    NeuronCompilation* compilation;
    std::array<const float*, 3> input{};
    float* output = nullptr;
    int boost = -1;
    std::array<const uint8_t*, 128> rawInput{};
    std::array<uint8_t*, 8> rawOutput{};
    bool completed = false;
};
namespace {
int fault = 0, models = 0, compilations = 0, executions = 0, calls = 0;
NeuronDevice device;
std::vector<uint8_t> vaeInput;
void (*computeHook)(void*) = nullptr;
void* hookContext = nullptr;
void (*inputHook)(uint8_t, size_t, const void*, size_t, void*) = nullptr;
void* inputContext = nullptr;
NeuronCompilation* latestCompilation = nullptr;
size_t inputCount(const NeuronCompilation* compilation) {
    if (compilation->branch == 14) return 1;
    if (compilation->branch >= 10 && compilation->branch <= 13) return compilation->branch == 13 ? 70 : 68;
    if (compilation->branch == 9) return 70;
    if (compilation->branch >= 3 && compilation->branch <= 7) {
        constexpr size_t counts[] = {1, 3, 2, 3, 1};
        return counts[compilation->branch - 3];
    }
    return compilation->rows == 0 ? 1 : 3 - compilation->branch;
}
size_t inputSize(const NeuronCompilation* compilation, size_t index) {
    if (compilation->branch == 14) return (compilation->rows % 256) * (compilation->rows / 256) * 16 * 2;
    if (compilation->branch >= 10 && compilation->branch <= 13) {
        if (index == 0) return 4032 * (compilation->branch == 10 ? 68u : 2048u) * 2;
        if (index == 1) return 256 * 1024 * 2;
        if (index == 2) return 256 * 2;
        return index < inputCount(compilation) - 2 ? 4096 : 4032 * 128 * 2;
    }
    if (compilation->branch == 9) return index == 0 ? 6 : 2;
    if (!compilation->rows) return 16;
    const auto branch = compilation->branch;
    if (branch >= 3) {
        if ((branch == 4 || branch == 6) && index > 0)
            return (branch == 4 ? compilation->rows : 512) * 2048 * sizeof(float);
        if (branch == 5 && index == 1) return 512 * 1024 * sizeof(float);
        return compilation->rows * 2048 * sizeof(float);
    }
    if (index == 0) return compilation->rows * 2048 * sizeof(float);
    return compilation->branch == 0 ? compilation->rows * 64 * sizeof(float) : 512 * 1024 * sizeof(float);
}
size_t outputSize(const NeuronCompilation* compilation, size_t index = 0) {
    if (compilation->branch == 14) return (compilation->rows % 256) * (compilation->rows / 256) * 64 * 3 * 2;
    if (compilation->branch >= 10 && compilation->branch <= 13) return 4032 * (compilation->branch == 13 ? 64u : 2048u) * 2;
    if (compilation->branch == 9) return index == 0 ? 6 : 2;
    const size_t base = inputSize(compilation, 0);
    if (compilation->branch == 3) return base * 3;
    if (compilation->branch == 5) return base + 2 * 512 * 2048 * sizeof(float);
    return base;
}
}
extern "C" int animaFakeLive(int kind) {
    return kind == 0 ? models : (kind == 1 ? compilations : executions);
}
extern "C" void animaFakeFault(int value) { fault = value; }
extern "C" int animaFakeCalls() { return calls; }
extern "C" int animaFakeCompiledByte(size_t offset) {
    return latestCompilation && offset < latestCompilation->compiledBytes ? latestCompilation->compiled[offset] : -1;
}
extern "C" size_t animaFakeVaeInput(void* output, size_t size) {
    if (!output || size != vaeInput.size()) return 0;
    std::memcpy(output, vaeInput.data(), size);
    return size;
}
extern "C" void animaFakeComputeHook(void (*hook)(void*), void* context) {
    computeHook = hook;
    hookContext = context;
}
extern "C" void animaFakeInputHook(void (*hook)(uint8_t, size_t, const void*, size_t, void*), void* context) {
    inputHook = hook; inputContext = context;
}
int NeuronCompilation_setPreference(NeuronCompilation*, int32_t) {
    // 与真实 SDK 一致：已恢复图已经 finished，禁止用一个过宽松的 mock 掩盖非法调用。
    return NEURON_BAD_STATE;
}
int NeuronCompilation_getPreference(NeuronCompilation* compilation, int* preference) {
    if (fault == 20) return NEURON_BAD_DATA;
    *preference = fault == 22 ? 4 : fault == 23 ? NEURON_PREFER_LOW_POWER
        : fault == 24 ? NEURON_PREFER_FAST_SINGLE_ANSWER : fault == 25 ? NEURON_PREFER_TURBO_BOOST
        : compilation->preference;
    return NEURON_NO_ERROR;
}
int NeuronExecution_setBoostHint(NeuronExecution* execution, uint8_t hint) {
    if (fault == 21 || hint != 100)
        return NEURON_BAD_DATA;
    execution->boost = hint; return NEURON_NO_ERROR;
}
int Neuron_getVersion(NeuronRuntimeVersion* version) {
    *version = {static_cast<uint8_t>(fault == 2 ? 9 : 8), 2, 26};
    return fault == 1 ? NEURON_BAD_DATA : NEURON_NO_ERROR;
}
int Neuron_getDeviceCount(uint32_t* count) { *count = fault == 11 ? 0 : 1; return NEURON_NO_ERROR; }
int Neuron_getDevice(uint32_t, NeuronDevice** result) { *result = &device; return NEURON_NO_ERROR; }
int NeuronDevice_getName(const NeuronDevice*, const char** name) { *name = "FAKE-MDLA"; return NEURON_NO_ERROR; }
int NeuronModel_restoreFromCompiledNetwork(NeuronModel** model, NeuronCompilation** compilation,
                                           const void* buffer, const size_t size) {
    *model = new NeuronModel;
    *compilation = new NeuronCompilation;
    const auto* bytes = static_cast<const uint8_t*>(buffer);
    (*compilation)->compiled = bytes;
    (*compilation)->compiledBytes = size;
    latestCompilation = *compilation;
    // 完整pipeline测试使用具有真实文件尺寸的稀疏fixture；ANIM仅为测试格式，不是真实DLA。
    if (size >= 8 && bytes[0] == 'A' && bytes[1] == 'N' && bytes[2] == 'I' && bytes[3] == 'M') {
        (*compilation)->branch = bytes[4];
        (*compilation)->rows = bytes[5] + 256 * bytes[6];
    }
    ++models;
    ++compilations;
    return fault == 3 ? NEURON_BAD_DATA : NEURON_NO_ERROR;
}
void NeuronModel_free(NeuronModel* model) { delete model; --models; }
void NeuronCompilation_free(NeuronCompilation* compilation) {
    if (latestCompilation == compilation) latestCompilation = nullptr;
    delete compilation; --compilations;
}
int NeuronCompilation_getInputPaddedSize(NeuronCompilation* compilation, int32_t index, size_t* size) {
    if (index < 0 || static_cast<size_t>(index) >= inputCount(compilation)) return NEURON_BAD_DATA;
    *size = fault == 4 || (fault == 14 && index == 69) ? 32 : inputSize(compilation, static_cast<size_t>(index));
    return NEURON_NO_ERROR;
}
int NeuronCompilation_getOutputPaddedSize(NeuronCompilation* compilation, int32_t index, size_t* size) {
    if (index < 0 || index >= (compilation->branch == 9 ? 2 : 1)) return NEURON_BAD_DATA;
    *size = fault == 18 ? 0 : fault == 12 || (fault == 15 && index == 1) ? 32 : outputSize(compilation, static_cast<size_t>(index));
    if (fault == 26 && compilation->branch == 13) *size = 2080899072;
    return NEURON_NO_ERROR;
}
int NeuronExecution_getOutputOperandRank(NeuronExecution* execution, int32_t index, uint32_t* rank) {
    if (!execution->completed || fault == 29 || index < 0 || index >= (execution->compilation->branch == 9 ? 2 : 1)) return NEURON_BAD_STATE;
    const auto branch = execution->compilation->branch;
    *rank = branch == 13 ? 2 : branch == 9 ? 1 : 4;
    if (fault == 27) ++*rank;
    return NEURON_NO_ERROR;
}
int NeuronExecution_getOutputOperandDimensions(NeuronExecution* execution, int32_t index, uint32_t* dimensions) {
    uint32_t rank = 0;
    if (fault == 30 || NeuronExecution_getOutputOperandRank(execution, index, &rank) != NEURON_NO_ERROR) return NEURON_BAD_STATE;
    const auto* compilation = execution->compilation;
    if (compilation->branch == 13) { dimensions[0] = 4032; dimensions[1] = 64; }
    else if (compilation->branch == 9) dimensions[0] = index == 0 ? 3 : 1;
    else if (compilation->branch == 14) {
        dimensions[0] = 1; dimensions[1] = compilation->rows % 256 * 8;
        dimensions[2] = compilation->rows / 256 * 8; dimensions[3] = 3;
    } else { dimensions[0] = 1; dimensions[1] = 56; dimensions[2] = 72; dimensions[3] = 2048; }
    if (fault == 28) ++dimensions[0];
    return NEURON_NO_ERROR;
}
int NeuronExecution_create(NeuronCompilation* compilation, NeuronExecution** result) {
    *result = new NeuronExecution{compilation, {}, nullptr};
    ++executions;
    return fault == 5 ? NEURON_BAD_DATA : NEURON_NO_ERROR;
}
void NeuronExecution_free(NeuronExecution* execution) { delete execution; --executions; }
int NeuronExecution_setInput(NeuronExecution* execution, int32_t index, const NeuronOperandType*,
                             const void* buffer, size_t length) {
    if (index < 0 || static_cast<size_t>(index) >= inputCount(execution->compilation)
            || length != inputSize(execution->compilation, static_cast<size_t>(index))) return NEURON_BAD_DATA;
    if (execution->compilation->branch >= 9) execution->rawInput[static_cast<size_t>(index)] = static_cast<const uint8_t*>(buffer);
    else execution->input[static_cast<size_t>(index)] = static_cast<const float*>(buffer);
    return fault == 6 || (fault == 16 && index == 69) ? NEURON_BAD_DATA : NEURON_NO_ERROR;
}
int NeuronExecution_setOutput(NeuronExecution* execution, int32_t index, const NeuronOperandType*,
                              void* buffer, size_t length) {
    if (index < 0 || index >= (execution->compilation->branch == 9 ? 2 : 1)
            || length != outputSize(execution->compilation, static_cast<size_t>(index))) return NEURON_BAD_DATA;
    if (execution->compilation->branch >= 9) execution->rawOutput[static_cast<size_t>(index)] = static_cast<uint8_t*>(buffer);
    else execution->output = static_cast<float*>(buffer);
    return fault == 7 || (fault == 17 && index == 1) ? NEURON_BAD_DATA : NEURON_NO_ERROR;
}
int NeuronExecution_compute(NeuronExecution* execution) {
    if (execution->boost != 100 || execution->compilation->preference != NEURON_PREFER_SUSTAINED_SPEED)
        return NEURON_BAD_DATA;
    ++calls;
    execution->completed = true;
    if (execution->compilation->branch == 14) {
        if (fault == 8 || !execution->rawInput[0] || !execution->rawOutput[0]) return NEURON_BAD_DATA;
        vaeInput.assign(execution->rawInput[0], execution->rawInput[0] + inputSize(execution->compilation, 0));
        for (size_t index = 0; index < outputSize(execution->compilation) / 2; ++index) {
            const int16_t value = static_cast<int16_t>(static_cast<int32_t>((index * 347) % 65536) - 32768);
            std::memcpy(execution->rawOutput[0] + index * 2, &value, 2);
        }
        if (computeHook) computeHook(hookContext);
        return NEURON_NO_ERROR;
    }
    if (execution->compilation->branch >= 10 && execution->compilation->branch <= 13) {
        if (fault == 8 || !execution->rawOutput[0]) return NEURON_BAD_DATA;
        for (size_t index = 0; index < inputCount(execution->compilation); ++index)
            if (!execution->rawInput[index]) return NEURON_BAD_DATA;
        if (inputHook) for (size_t index = 0; index < inputCount(execution->compilation); ++index)
            inputHook(execution->compilation->branch, index, execution->rawInput[index], inputSize(execution->compilation, index), inputContext);
        // 只核验原始字节ABI与句柄复用；这里不是融合图的数值替代实现。
        std::memset(execution->rawOutput[0], execution->compilation->branch, outputSize(execution->compilation));
        if (computeHook) computeHook(hookContext);
        return NEURON_NO_ERROR;
    }
    if (execution->compilation->branch == 9) {
        if (fault == 8 || !execution->rawOutput[0] || !execution->rawOutput[1]) return NEURON_BAD_DATA;
        for (size_t index = 0; index < 70; ++index) if (!execution->rawInput[index]) return NEURON_BAD_DATA;
        for (size_t index = 0; index < 3; ++index) {
            int16_t value = 0;
            std::memcpy(&value, execution->rawInput[0] + index * sizeof(value), sizeof(value));
            value = static_cast<int16_t>(-value);
            std::memcpy(execution->rawOutput[0] + index * sizeof(value), &value, sizeof(value));
        }
        std::memcpy(execution->rawOutput[1], execution->rawInput[69], 2);
        if (computeHook) computeHook(hookContext);
        return NEURON_NO_ERROR;
    }
    if (!execution->output || fault == 8) return NEURON_BAD_DATA;
    for (size_t index = 0; index < inputCount(execution->compilation); ++index) {
        if (!execution->input[index]) return NEURON_BAD_DATA;
    }
    if (fault != 9) {
        const auto* compilation = execution->compilation;
        if (fault == 13 && compilation->branch == 4) return NEURON_BAD_DATA;
        const size_t count = outputSize(compilation) / sizeof(float);
        if (compilation->branch == 3 || compilation->branch == 5) {
            const size_t queryCount = compilation->rows * 2048;
            const size_t keyCount = (count - queryCount) / 2;
            for (size_t index = 0; index < count; ++index) {
                const bool query = index < queryCount;
                const size_t local = query ? index : (index - queryCount) % keyCount;
                execution->output[index] = index >= queryCount + keyCount ? .25f + local % 128
                    : (query ? 300.f : 400.f) + 10.f * (local / 2048)
                        + (query ? 1.f : -1.f) * (local % 128);
            }
            return NEURON_NO_ERROR;
        }
        if (compilation->branch == 4 || compilation->branch == 6) {
            for (size_t input = 0; input < 3; ++input) {
                const size_t rows = input == 0 || compilation->branch == 4 ? compilation->rows : 512;
                for (size_t index = 0; index < rows * 2048; ++index) {
                    float expected = .25f + index % 128;
                    if (input < 2) {
                        const float base = (input == 0 ? 300.f : 400.f) + 10.f * ((index / 128) % rows);
                        const float sign = input == 0 ? 1.f : -1.f;
                        const double variance = double(base) * base + 2.0 * base * sign * 63.5 + 5397.5;
                        const float inverse = static_cast<float>(1.0 / std::sqrt(variance + 1e-6));
                        expected = (base + sign * (index % 128)) * inverse;
                    }
                    if (std::abs(execution->input[input][index] - expected) > 1e-5f) return NEURON_BAD_DATA;
                }
            }
        }
        for (size_t index = 0; index < (fault == 10 ? count - 1 : count); ++index) {
            execution->output[index] = execution->input[0][index] * 2;
        }
    }
    return NEURON_NO_ERROR;
}
