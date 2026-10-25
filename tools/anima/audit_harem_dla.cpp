// 只恢复已冻结DLA并查询IO；禁止在此工具执行图或连接Android设备。
#include "neuron_runtime.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
uint64_t number(std::ifstream& stream) {
    uint64_t value = 0;
    if (!stream.read(reinterpret_cast<char*>(&value), sizeof(value))) throw std::runtime_error("truncated IO contract");
    return value;
}
std::vector<size_t> sizes(std::ifstream& stream, size_t maximum) {
    const uint64_t count = number(stream);
    if (!count || count > maximum) throw std::runtime_error("invalid IO count");
    std::vector<size_t> result;
    for (uint64_t index = 0; index < count; ++index) {
        const auto size = number(stream);
        if (!size || size > 256 * 1024 * 1024) throw std::runtime_error("invalid IO size");
        result.push_back(static_cast<size_t>(size));
    }
    return result;
}
}
int main(int argc, char** argv) {
    try {
        if (argc != 5) throw std::runtime_error("expected adapter, DLA, IO contract, report");
        if (std::filesystem::exists(argv[4])) throw std::runtime_error("report already exists");
        const auto bytes = std::filesystem::file_size(argv[2]);
        if (!bytes || bytes > 512 * 1024 * 1024) throw std::runtime_error("DLA exceeds bound");
        auto compiled = std::make_shared<std::vector<uint8_t>>(bytes);
        std::ifstream source(argv[2], std::ios::binary), contract(argv[3], std::ios::binary);
        if (!source.read(reinterpret_cast<char*>(compiled->data()), bytes)) throw std::runtime_error("truncated DLA");
        const auto input = sizes(contract, 128), output = sizes(contract, 8);
        if (contract.peek() != std::char_traits<char>::eof()) throw std::runtime_error("unexpected IO bytes");
        kiyori::anima::NeuronRuntime runtime(argv[1]);
        {
            kiyori::anima::NeuronByteGraph graph(runtime, compiled, input, output);
        }
        const auto version = runtime.version();
        std::ofstream report(argv[4]);
        report << "{\"status\":\"host_restore_io_verified\",\"runtime\":\"" << int(version.major) << '.'
               << int(version.minor) << '.' << int(version.patch)
               << "\",\"compiled_bytes\":" << bytes << ",\"inputs\":" << input.size()
               << ",\"outputs\":" << output.size() << ",\"device_executed\":false}\n";
        report.close();
        if (!report) throw std::runtime_error("report write failed");
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
