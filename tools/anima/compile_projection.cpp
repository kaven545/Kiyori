// P1 宿主编译实验：真实 Anima Q 投影 + 可选 Turbo LoRA，不能代表完整生图。
#include <neuron/api/NeuronAdapter.h>

#include <algorithm>
#include <cmath>
#include <cstring>
#include <dlfcn.h>
#include <fstream>
#include <iomanip>
#include <iostream>
#include <limits>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
constexpr uint32_t kDimension = 2048;
constexpr uint32_t kTokens = 1024;  // 512 图像、8 倍 VAE 下采样、2x2 patch：32x32 token。

void check(int status, const char* stage) {
    if (status != NEURON_NO_ERROR) {
        throw std::runtime_error(std::string(stage) + ": Neuron status " + std::to_string(status));
    }
}

std::vector<float> readBf16(const char* path, uint64_t offset, size_t count) {
    std::ifstream stream(path, std::ios::binary);
    stream.seekg(static_cast<std::streamoff>(offset));
    std::vector<uint16_t> raw(count);
    if (!stream.read(reinterpret_cast<char*>(raw.data()), static_cast<std::streamsize>(count * 2))) {
        throw std::runtime_error("BF16 input truncated");
    }
    std::vector<float> result(count);
    for (size_t i = 0; i < count; ++i) {
        const uint32_t bits = static_cast<uint32_t>(raw[i]) << 16;
        std::memcpy(&result[i], &bits, sizeof(float));
        if (!std::isfinite(result[i])) throw std::runtime_error("non-finite source weight");
    }
    return result;
}

void addOperand(NeuronModel* model, int32_t type, std::initializer_list<uint32_t> dims, float scale = 0) {
    NeuronOperandType operand{type, static_cast<uint32_t>(dims.size()), dims.begin(), scale, 0};
    check(NeuronModel_addOperand(model, &operand), "add_operand");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 6 && argc != 10) throw std::runtime_error("expected base offset dla report quantization [lora Aoffset Boffset rank]");
        const bool perChannel = std::string(argv[5]) == "per-channel";
        if (!perChannel && std::string(argv[5]) != "per-tensor") throw std::runtime_error("unknown quantization");
        auto weights = readBf16(argv[1], std::stoull(argv[2]), kDimension * kDimension);
        if (argc == 10) {
            const size_t rank = std::stoul(argv[9]);
            if (rank != 32) throw std::runtime_error("expected official Turbo v0.2 rank 32");
            const auto a = readBf16(argv[6], std::stoull(argv[7]), rank * kDimension);
            const auto b = readBf16(argv[6], std::stoull(argv[8]), kDimension * rank);
            // 此 LoRA 没有 alpha 张量；官方 A/B 配方的强度固定 1，先 FP32 合并再量化。
            for (size_t row = 0; row < kDimension; ++row) {
                for (size_t r = 0; r < rank; ++r) {
                    for (size_t column = 0; column < kDimension; ++column) {
                        weights[row * kDimension + column] += b[row * rank + r] * a[r * kDimension + column];
                    }
                }
            }
        }
        float maximum = 0;
        for (float value : weights) {
            if (!std::isfinite(value)) throw std::runtime_error("non-finite merged weight");
            maximum = std::max(maximum, std::abs(value));
        }
        if (maximum == 0) throw std::runtime_error("zero projection weight");
        const float weightScale = maximum / 127;
        std::vector<float> scales(kDimension, weightScale);
        if (perChannel) {
            for (size_t row = 0; row < kDimension; ++row) {
                float rowMaximum = 0;
                for (size_t col = 0; col < kDimension; ++col) {
                    rowMaximum = std::max(rowMaximum, std::abs(weights[row * kDimension + col]));
                }
                scales[row] = rowMaximum == 0 ? 1.0f : rowMaximum / 127;
            }
        }
        std::vector<int8_t> quantized(weights.size());
        double squaredError = 0, squaredSignal = 0;
        for (size_t i = 0; i < weights.size(); ++i) {
            const float scale = scales[i / kDimension];
            quantized[i] = static_cast<int8_t>(std::clamp(std::lround(weights[i] / scale), -127L, 127L));
            const double difference = weights[i] - quantized[i] * scale;
            squaredError += difference * difference;
            squaredSignal += static_cast<double>(weights[i]) * weights[i];
        }

        NeuronRuntimeVersion version{};
        check(Neuron_getVersion(&version), "get_version");
        if (version.major != 8) throw std::runtime_error("expected Neuron 8 host compiler");
        NeuronModel* rawModel = nullptr;
        check(NeuronModel_create(&rawModel), "model_create");
        std::unique_ptr<NeuronModel, decltype(&NeuronModel_free)> model(rawModel, NeuronModel_free);
        // 激活范围只是编译探针参数，尚未经过校准，不能作为可发布模型参数。
        constexpr float inputScale = 1.0f / 1024;
        constexpr float outputScale = 1.0f / 256;
        addOperand(model.get(), NEURON_TENSOR_QUANT16_SYMM, {kTokens, kDimension}, inputScale);  // 0
        addOperand(model.get(), perChannel ? NEURON_TENSOR_QUANT8_SYMM_PER_CHANNEL : NEURON_TENSOR_QUANT8_SYMM,
                   {kDimension, kDimension}, perChannel ? 0 : weightScale);  // 1
        addOperand(model.get(), perChannel ? NEURON_EXT_TENSOR_INT32_SYMM_PER_CHANNEL : NEURON_TENSOR_INT32,
                   {kDimension}, perChannel ? 0 : inputScale * weightScale);  // 2
        addOperand(model.get(), NEURON_INT32, {});  // 3: no fused activation
        addOperand(model.get(), NEURON_TENSOR_QUANT16_SYMM, {kTokens, kDimension}, outputScale);  // 4
        std::vector<float> biasScales(kDimension);
        if (perChannel) {
            const NeuronSymmPerChannelQuantParams weightParams{0, kDimension, scales.data()};
            check(NeuronModel_setOperandSymmPerChannelQuantParams(model.get(), 1, &weightParams), "weight_channel_scales");
            for (size_t row = 0; row < kDimension; ++row) biasScales[row] = inputScale * scales[row];
            const NeuronSymmPerChannelQuantParams biasParams{0, kDimension, biasScales.data()};
            check(NeuronModel_setOperandSymmPerChannelQuantParams(model.get(), 2, &biasParams), "bias_channel_scales");
        }
        const std::vector<int32_t> bias(kDimension, 0);
        const int32_t activation = 0;
        check(NeuronModel_setOperandValue(model.get(), 1, quantized.data(), quantized.size()), "set_weights");
        check(NeuronModel_setOperandValue(model.get(), 2, bias.data(), bias.size() * sizeof(int32_t)), "set_bias");
        check(NeuronModel_setOperandValue(model.get(), 3, &activation, sizeof(activation)), "set_activation");
        const uint32_t inputs[]{0, 1, 2, 3}, output[]{4}, modelInput[]{0};
        check(NeuronModel_addOperation(model.get(), NEURON_FULLY_CONNECTED, 4, inputs, 1, output), "fully_connected");
        check(NeuronModel_identifyInputsAndOutputs(model.get(), 1, modelInput, 1, output), "identify_io");
        check(NeuronModel_finish(model.get()), "model_finish");

        // 官方 LiteRT AOT 路径采用 createWithOptions；旧头文件未声明该导出符号。
        // 只绑定公开源码所列 C ABI，不复制或修改 SDK 实现。
        using CreateWithOptions = int (*)(NeuronModel*, NeuronCompilation**, const char*);
        const auto create = reinterpret_cast<CreateWithOptions>(dlsym(RTLD_DEFAULT, "NeuronCompilation_createWithOptions"));
        if (!create) throw std::runtime_error("missing NeuronCompilation_createWithOptions");
        NeuronCompilation* rawCompilation = nullptr;
        check(create(model.get(), &rawCompilation, "--opt-accuracy --opt 3"), "compilation_create_aot");
        std::unique_ptr<NeuronCompilation, decltype(&NeuronCompilation_free)> compilation(rawCompilation, NeuronCompilation_free);
        check(NeuronCompilation_setPreference(compilation.get(), NEURON_PREFER_SUSTAINED_SPEED), "set_preference");
        bool supported = false;
        check(NeuronCompilation_getSupportedOperations(compilation.get(), 1, &supported), "supported_operations");
        if (!supported) throw std::runtime_error("W8A16 fully connected unsupported; refusing fallback");
        check(NeuronCompilation_finish(compilation.get()), "compilation_finish");
        size_t size = 0;
        check(NeuronCompilation_getCompiledNetworkSize(compilation.get(), &size), "compiled_size");
        if (!size || size > 1024ULL * 1024 * 1024) throw std::runtime_error("invalid DLA size");
        std::vector<uint8_t> dla(size);
        check(NeuronCompilation_storeCompiledNetwork(compilation.get(), dla.data(), size), "store_dla");
        std::ofstream outputStream(argv[3], std::ios::binary);
        outputStream.write(reinterpret_cast<const char*>(dla.data()), static_cast<std::streamsize>(size));
        outputStream.close();
        if (!outputStream) throw std::runtime_error("DLA write failed");
        std::ofstream report(argv[4]);
        report << std::setprecision(10) << "{\n  \"neuron_major\": " << int(version.major)
               << ",\n  \"neuron_version\": \"" << int(version.major) << "." << int(version.minor) << "." << int(version.patch)
               << "\",\n  \"operation_supported\": true,\n  \"shape\": [1024, 2048],\n  \"max_weight_scale\": " << weightScale
               << ",\n  \"weight_relative_rmse\": " << std::sqrt(squaredError / squaredSignal)
               << ",\n  \"weight_quantization\": \"" << argv[5] << "\""
               << ",\n  \"lora_premerged\": " << (argc == 10 ? "true" : "false")
               << ",\n  \"activation_calibrated\": false,\n  \"device_executed\": false,\n  \"weight_samples\": [";
        const size_t indices[]{0, 1, 2047, 2048, kDimension * kDimension - 1};
        for (size_t i = 0; i < 5; ++i) {
            if (i) report << ", ";
            const size_t index = indices[i];
            report << "{\"index\": " << index << ", \"merged\": " << weights[index]
                   << ", \"dequantized\": " << quantized[index] * scales[index / kDimension] << "}";
        }
        report << "]\n}\n";
        report.close();
        if (!report) throw std::runtime_error("report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "compile_projection: " << error.what() << '\n';
        return 1;
    }
}
