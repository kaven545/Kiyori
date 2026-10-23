// 宿主验证入口；文件传输仅供实验，Android 引擎应直接调用内存内核。
#include "host_kernels.h"

#include <cstdint>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>

namespace {
template<class T> T read(std::ifstream& stream) {
    T value{};
    if (!stream.read(reinterpret_cast<char*>(&value), sizeof(T))) throw std::runtime_error("truncated host fixture");
    return value;
}

std::vector<float> tensor(std::ifstream& stream, uint64_t count) {
    if (count > 100000000) throw std::runtime_error("host fixture tensor exceeds bound");
    std::vector<float> result(count);
    if (!stream.read(reinterpret_cast<char*>(result.data()), count * sizeof(float))) throw std::runtime_error("truncated host tensor");
    return result;
}

void write(std::ofstream& stream, const std::vector<float>& value) {
    stream.write(reinterpret_cast<const char*>(value.data()), value.size() * sizeof(float));
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 4 || (std::string(argv[1]) != "prepare" && std::string(argv[1]) != "finish")) {
            throw std::runtime_error("expected prepare|finish input output");
        }
        const uint32_t endian = 1;
        if (*reinterpret_cast<const uint8_t*>(&endian) != 1) throw std::runtime_error("requires little-endian host");
        if (std::filesystem::exists(argv[3])) throw std::runtime_error("host output already exists");
        std::ifstream input(argv[2], std::ios::binary);
        char magic[8];
        if (!input.read(magic, 8) || std::memcmp(magic, "ANIMAH01", 8)) throw std::runtime_error("invalid host fixture magic");
        const uint64_t rows = read<uint32_t>(input), dimension = read<uint32_t>(input), hidden = read<uint32_t>(input);
        if (!rows || rows > 65536 || !dimension || dimension > 8192 || hidden > 8192) throw std::runtime_error("invalid host shape");
        const auto residual = tensor(input, rows * dimension);
        std::vector<float> firstOutput, secondOutput;
        if (std::string(argv[1]) == "prepare") {
            const auto embedding = tensor(input, dimension), shared = tensor(input, 3 * dimension);
            const auto first = tensor(input, hidden * dimension), second = tensor(input, 3 * dimension * hidden);
            kiyori::anima::prepareBranch(rows, dimension, hidden, residual, embedding, shared, first, second, firstOutput, secondOutput);
        } else {
            if (hidden) throw std::runtime_error("finish fixture hidden dimension must be zero");
            const auto branch = tensor(input, rows * dimension), gate = tensor(input, dimension);
            kiyori::anima::finishBranch(rows, dimension, residual, branch, gate, firstOutput);
        }
        if (input.peek() != std::char_traits<char>::eof()) throw std::runtime_error("trailing host fixture bytes");
        std::ofstream output(argv[3], std::ios::binary);
        write(output, firstOutput);
        write(output, secondOutput);
        output.close();
        if (!output) throw std::runtime_error("host output write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "host_math: " << error.what() << '\n';
        return 1;
    }
}
