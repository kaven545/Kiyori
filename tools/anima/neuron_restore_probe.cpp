// 显式 adapter/DLA 的恢复与边界探针，不创建 execution、不执行图。
#include "neuron_runtime.h"

#include <fstream>
#include <iostream>
#include <stdexcept>

using namespace kiyori::anima;
namespace {
size_t bytes(const std::string& value) {
    if (value.empty() || value.size() > 10 || value.find_first_not_of("0123456789") != std::string::npos) {
        throw std::runtime_error("IO size must be an unsigned decimal byte count");
    }
    const auto count = std::stoull(value);
    if (count == 0 || count > 256 * 1024 * 1024 || count % 4 != 0) {
        throw std::runtime_error("IO size must be a bounded positive FP32 byte count");
    }
    return static_cast<size_t>(count);
}
}
int main(int argc, char** argv) {
    try {
        if (argc < 6 || argc > 8) throw std::runtime_error("usage: neuron_restore_probe ADAPTER DLA REPORT OUTPUT_BYTES INPUT_BYTES...");
        const size_t outputBytes = bytes(argv[4]);
        std::vector<size_t> inputBytes;
        for (int index = 5; index < argc; ++index) inputBytes.push_back(bytes(argv[index]));
        std::ifstream source(argv[2], std::ios::binary | std::ios::ate);
        const auto size = source.tellg();
        if (!source || size <= 0 || size > 512 * 1024 * 1024) throw std::runtime_error("invalid compiled graph input");
        auto data = std::make_shared<std::vector<uint8_t>>(static_cast<size_t>(size));
        source.seekg(0);
        source.read(reinterpret_cast<char*>(data->data()), static_cast<std::streamsize>(size));
        if (!source) throw std::runtime_error("compiled graph read failed");
        NeuronRuntime runtime(argv[1]);
        const auto version = runtime.version();
        {
            NeuronGraph graph(runtime, data, inputBytes, outputBytes);
        }
        std::ofstream report(argv[3]);
        if (!report) throw std::runtime_error("cannot create restore probe report");
        report << "{\"status\":\"neuron_graph_restored\",\"runtime\":["
               << static_cast<unsigned>(version.major) << ',' << static_cast<unsigned>(version.minor)
               << ',' << static_cast<unsigned>(version.patch)
               << "],\"padding_matches\":true,\"device_executed\":false}\n";
        if (!report) throw std::runtime_error("restore report write failed");
        std::cout << "graph restored and boundary sizes verified; no execution\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
