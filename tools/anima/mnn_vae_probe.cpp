// 固定 512/T=1 CPU VAE 探针；文件摘要由调用方预检，不是 Android 模型安装器。
#include <MNN/Interpreter.hpp>
#include <MNN/Tensor.hpp>

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void checkTensor(const MNN::Tensor* tensor, const std::vector<int>& shape) {
    require(tensor && tensor->shape() == shape, "MNN VAE boundary shape mismatch");
    const auto type = tensor->getType();
    require(type.code == halide_type_float && type.bits == 32 && type.lanes == 1,
            "MNN VAE boundary must be FLOAT32");
}
double seconds(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count();
}
}

int main(int argc, char** argv) {
    try {
        require(argc == 6, "usage: mnn_vae_probe MODEL INPUT OUTPUT REPORT THREADS");
        size_t consumed = 0;
        const auto threads = std::stoul(argv[5], &consumed);
        require(consumed == std::string(argv[5]).size() && threads >= 1 && threads <= 8, "invalid CPU threads");
        require(!std::filesystem::exists(argv[3]) && !std::filesystem::exists(argv[4]), "probe output already exists");
        constexpr size_t inputElements = 16 * 64 * 64, outputElements = 3 * 512 * 512;
        std::ifstream input(argv[2], std::ios::binary | std::ios::ate);
        require(input.good() && input.tellg() == static_cast<std::streamoff>(inputElements * sizeof(float)),
                "VAE raw input size mismatch");
        std::vector<float> values(inputElements);
        input.seekg(0);
        require(static_cast<bool>(input.read(reinterpret_cast<char*>(values.data()), values.size() * sizeof(float))),
                "VAE raw input truncated");
        for (float value : values) require(std::isfinite(value), "non-finite VAE input");
        require(std::filesystem::is_regular_file(argv[1]) && std::filesystem::file_size(argv[1]) > 0 &&
                    std::filesystem::file_size(argv[1]) <= 256 * 1024 * 1024, "invalid MNN model size");
        const auto loadStart = std::chrono::steady_clock::now();
        std::unique_ptr<MNN::Interpreter> net(MNN::Interpreter::createFromFile(argv[1]));
        require(static_cast<bool>(net), "MNN model load failed");
        net->setSessionMode(MNN::Interpreter::Session_Release);
        net->setSessionMode(MNN::Interpreter::Session_Backend_Fix);
        MNN::BackendConfig backend;
        backend.precision = MNN::BackendConfig::Precision_High;
        backend.memory = MNN::BackendConfig::Memory_Low;
        MNN::ScheduleConfig config;
        config.type = MNN_FORWARD_CPU;
        config.numThread = static_cast<int>(threads);
        config.backendConfig = &backend;
        auto* session = net->createSession(config);
        require(session != nullptr, "MNN CPU session creation failed");
        std::array<int, 2> backends{-1, -1};
        // 固定 MNN 会将显式 CPU 映射为内部 CPU_EXTENSION（如 x86 AVX2）。
        // 只接纳头文件明确声明的这两种 CPU 类型，报告实际值，禁止接受其他设备。
        require(net->getSessionInfo(session, MNN::Interpreter::BACKENDS, backends.data()) &&
                    (backends[0] == MNN_FORWARD_CPU || backends[0] == MNN_FORWARD_CPU_EXTENSION),
                "MNN session does not report a CPU backend");
        const auto& inputs = net->getSessionInputAll(session);
        const auto& outputs = net->getSessionOutputAll(session);
        require(inputs.size() == 1 && outputs.size() == 1 && inputs.count("vae_latent") && outputs.count("raw_decoded"),
                "MNN VAE named boundary mismatch");
        auto* deviceInput = inputs.at("vae_latent");
        auto* deviceOutput = outputs.at("raw_decoded");
        checkTensor(deviceInput, {1, 16, 1, 64, 64});
        checkTensor(deviceOutput, {1, 3, 1, 512, 512});
        MNN::Tensor hostInput(deviceInput, MNN::Tensor::CAFFE);
        require(hostInput.host<float>() != nullptr && hostInput.elementSize() == static_cast<int>(inputElements),
                "MNN host input allocation failed");
        std::copy(values.begin(), values.end(), hostInput.host<float>());
        require(deviceInput->copyFromHostTensor(&hostInput), "MNN input copy failed");
        const double loadSeconds = seconds(loadStart);
        const auto forwardStart = std::chrono::steady_clock::now();
        require(net->runSession(session) == MNN::NO_ERROR, "MNN CPU forward failed");
        const double forwardSeconds = seconds(forwardStart);
        MNN::Tensor hostOutput(deviceOutput, MNN::Tensor::CAFFE);
        require(deviceOutput->copyToHostTensor(&hostOutput) && hostOutput.host<float>() &&
                    hostOutput.elementSize() == static_cast<int>(outputElements), "MNN output copy failed");
        const float* result = hostOutput.host<float>();
        for (size_t index = 0; index < outputElements; ++index) require(std::isfinite(result[index]), "non-finite MNN output");
        std::ofstream output(argv[3], std::ios::binary);
        output.write(reinterpret_cast<const char*>(result), outputElements * sizeof(float));
        output.close();
        require(output.good(), "MNN raw output write failed");
        float memory = -1;
        require(net->getSessionInfo(session, MNN::Interpreter::MEMORY, &memory) &&
                    std::isfinite(memory) && memory >= 0, "invalid MNN memory estimate");
        std::ofstream report(argv[4]);
        report << "{\"status\":\"mnn_vae_cpu_executed\",\"requested_backend\":0,\"backend\":" << backends[0]
               << ",\"threads\":" << threads
               << ",\"load_seconds\":" << loadSeconds << ",\"forward_seconds\":" << forwardSeconds
               << ",\"session_estimated_memory_MB\":" << memory << ",\"device_executed\":false}\n";
        report.close();
        require(report.good(), "MNN probe report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
