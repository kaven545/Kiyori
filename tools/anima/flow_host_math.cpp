// 有界宿主实验入口；Android 引擎直接调用内存内核。
#include "flow_host_kernels.h"

#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
template<class T> T read(std::ifstream& stream) {
    T result{};
    if (!stream.read(reinterpret_cast<char*>(&result), sizeof(T))) throw std::runtime_error("truncated Flow fixture");
    return result;
}
std::vector<float> tensor(std::ifstream& stream, size_t count) {
    std::vector<float> result(count);
    if (!stream.read(reinterpret_cast<char*>(result.data()), count * sizeof(float))) throw std::runtime_error("truncated Flow tensor");
    return result;
}
void write(std::ofstream& stream, const std::vector<float>& value) {
    stream.write(reinterpret_cast<const char*>(value.data()), value.size() * sizeof(float));
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 3) throw std::runtime_error("expected input output");
        const uint32_t endian = 1;
        if (*reinterpret_cast<const uint8_t*>(&endian) != 1) throw std::runtime_error("requires little-endian host");
        if (std::filesystem::exists(argv[2])) throw std::runtime_error("Flow output already exists");
        std::ifstream input(argv[1], std::ios::binary);
        char magic[8];
        if (!input.read(magic, 8) || std::memcmp(magic, "ANIMAF01", 8)) throw std::runtime_error("invalid Flow fixture magic");
        const size_t steps = read<uint32_t>(input), height = read<uint32_t>(input), width = read<uint32_t>(input);
        if ((steps != 8 && steps != 12) || height < 2 || width < 2 || height > 64 || width > 64 || height % 2 || width % 2) {
            throw std::runtime_error("unsupported Flow fixture shape");
        }
        const size_t count = 16 * height * width;
        auto latent = tensor(input, count);
        std::vector<std::vector<float>> velocities;
        for (size_t index = 0; index < steps; ++index) velocities.push_back(tensor(input, count));
        if (input.peek() != std::char_traits<char>::eof()) throw std::runtime_error("trailing Flow bytes");
        const auto sigmas = kiyori::anima::flowSigmas(steps);
        std::vector<std::vector<float>> states;
        for (size_t index = 0; index < steps; ++index) {
            std::vector<float> next;
            kiyori::anima::eulerFlowStep(height, width, latent, velocities[index], sigmas[index], sigmas[index + 1], next);
            states.push_back(next);
            latent = std::move(next);
        }
        std::vector<float> vae;
        kiyori::anima::modelToVaeLatent(height, width, latent, vae);
        // 全部验证通过后才发布实验文件，坏输入不能留下半份成功结果。
        std::ofstream output(argv[2], std::ios::binary);
        write(output, sigmas);
        for (const auto& value : states) write(output, value);
        write(output, vae);
        output.close();
        if (!output) throw std::runtime_error("Flow output write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
