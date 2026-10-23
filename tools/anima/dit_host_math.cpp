// 独立宿主对照入口；生产 Android 引擎直接调用内存内核，不采用此文件协议。
#include "dit_host_kernels.h"

#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
template<class T> T read(std::ifstream& stream) {
    T result{};
    if (!stream.read(reinterpret_cast<char*>(&result), sizeof(T))) throw std::runtime_error("truncated DiT fixture");
    return result;
}
std::vector<float> tensor(std::ifstream& stream, size_t count) {
    std::vector<float> result(count);
    if (!stream.read(reinterpret_cast<char*>(result.data()), count * sizeof(float))) throw std::runtime_error("truncated DiT tensor");
    return result;
}
void end(std::ifstream& stream) {
    if (stream.peek() != std::char_traits<char>::eof()) throw std::runtime_error("trailing DiT bytes");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 4) throw std::runtime_error("expected outer-weights fixture output");
        const uint32_t endian = 1;
        if (*reinterpret_cast<const uint8_t*>(&endian) != 1) throw std::runtime_error("requires little-endian host");
        if (std::filesystem::exists(argv[3])) throw std::runtime_error("DiT output already exists");
        std::ifstream input(argv[2], std::ios::binary);
        char magic[8];
        if (!input.read(magic, 8) || std::memcmp(magic, "ANIMAD01", 8)) throw std::runtime_error("invalid DiT fixture magic");
        const auto height = read<uint32_t>(input), width = read<uint32_t>(input);
        const float sigma = read<float>(input);
        if (height < 2 || width < 2 || height > 64 || width > 64 || height % 2 || width % 2) throw std::runtime_error("unsupported DiT fixture grid");
        const auto latent = tensor(input, 16 * height * width);
        const auto block = tensor(input, height * width / 4 * 2048);
        end(input);
        std::ifstream source(argv[1], std::ios::binary);
        kiyori::anima::DitOuterWeights weights;
        const size_t counts[] = {2048 * 68, 2048 * 2048, 6144 * 2048, 2048, 256 * 2048, 4096 * 256, 64 * 2048};
        for (size_t index = 0; index < weights.size(); ++index) weights[index] = tensor(source, counts[index]);
        end(source);
        auto prepared = kiyori::anima::prepareDit(height, width, sigma, latent, weights);
        std::vector<float> prediction;
        kiyori::anima::finishDit(prepared, block, weights, prediction);
        std::ofstream output(argv[3], std::ios::binary);
        for (const auto* value : {&prepared.image, &prepared.embedding, &prepared.sharedAdaln,
                                 &prepared.cosine, &prepared.sine, &prediction}) {
            output.write(reinterpret_cast<const char*>(value->data()), value->size() * sizeof(float));
        }
        output.close();
        if (!output) throw std::runtime_error("DiT output write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "dit_host_math: " << error.what() << '\n';
        return 1;
    }
}
