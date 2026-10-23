// 宿主验证二进制夹具入口；产品通过 prepareAttentionQk 的内存接口调用。
#include "attention_host_kernels.h"

#include <cstdint>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>

using namespace kiyori::anima;
namespace {
uint32_t word(std::istream& input) {
    unsigned char data[4]{};
    input.read(reinterpret_cast<char*>(data), 4);
    if (!input) throw std::runtime_error("truncated attention header");
    return data[0] | (uint32_t(data[1]) << 8) | (uint32_t(data[2]) << 16) | (uint32_t(data[3]) << 24);
}
std::vector<float> tensor(std::istream& input, size_t count) {
    std::vector<float> result(count);
    input.read(reinterpret_cast<char*>(result.data()), static_cast<std::streamsize>(count * sizeof(float)));
    if (!input) throw std::runtime_error("truncated attention tensor");
    return result;
}
}
int main(int argc, char** argv) {
    try {
        if (argc != 3) throw std::runtime_error("usage: attention_host_math INPUT OUTPUT");
        std::ifstream input(argv[1], std::ios::binary);
        char magic[8]{};
        input.read(magic, 8);
        if (std::string(magic, 8) != "ANIMAQ01") throw std::runtime_error("invalid attention magic");
        const auto kind = word(input), queryRows = word(input), keyRows = word(input);
        if (kind > 1 || queryRows == 0 || queryRows > 1024 || keyRows == 0 || keyRows > 1024
                || (kind == 0 ? queryRows != keyRows : keyRows != 512)) {
            throw std::runtime_error("unsupported attention dimensions");
        }
        auto query = tensor(input, queryRows * 2048), key = tensor(input, keyRows * 2048);
        auto queryNorm = tensor(input, 128), keyNorm = tensor(input, 128);
        auto cosine = tensor(input, kind == 0 ? queryRows * 64 : 0);
        auto sine = tensor(input, kind == 0 ? queryRows * 64 : 0);
        if (input.peek() != std::char_traits<char>::eof()) throw std::runtime_error("trailing attention fixture data");
        std::vector<float> outputQuery, outputKey;
        prepareAttentionQk(kind == 0 ? AttentionKind::Self : AttentionKind::Cross, queryRows, keyRows,
                           query, key, queryNorm, keyNorm, cosine, sine, outputQuery, outputKey);
        std::ofstream output(argv[2], std::ios::binary);
        for (const auto* value : {&outputQuery, &outputKey}) {
            output.write(reinterpret_cast<const char*>(value->data()), static_cast<std::streamsize>(value->size() * sizeof(float)));
        }
        if (!output) throw std::runtime_error("attention output write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
