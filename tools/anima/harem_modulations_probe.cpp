// 与Android共用的AMOD实现：真实资产字节对照及结构/索引拒绝测试，不执行NPU。
#include "harem_modulations.h"

#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <string>
#include <utility>

namespace {
using kiyori::anima::HaremModulations;
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
void put(std::vector<uint8_t>& bytes, size_t offset, uint32_t value) {
    for (size_t i = 0; i < 4; ++i) bytes[offset + i] = static_cast<uint8_t>(value >> (i * 8));
}
std::vector<uint8_t> fixture(size_t steps) {
    std::vector<uint8_t> bytes(20 + steps * 254 * 4096);
    std::memcpy(bytes.data(), "AMOD", 4);
    put(bytes, 4, 1); put(bytes, 8, steps); put(bytes, 12, 2048); put(bytes, 16, 28);
    for (size_t i = 20; i < bytes.size(); ++i) bytes[i] = static_cast<uint8_t>((i * 31 + i / 4096 * 7) % 251);
    // 这在FP16中是NaN，在本合同中只是合法的INT16，不能进行FP16有限值检查。
    bytes[20] = 0; bytes[21] = 0x7e;
    return bytes;
}
template<class F> void rejected(F action, size_t& count) {
    try { action(); } catch (const std::runtime_error&) { ++count; return; }
    throw std::runtime_error("malformed Harem AMOD was accepted");
}
void tests() {
    size_t accepted = 0, failures = 0;
    for (size_t steps : {6, 8, 10, 12}) {
        auto expected = fixture(steps);
        HaremModulations model(fixture(steps));
        require(model.steps() == steps, "AMOD step count mismatch");
        size_t offset = 20;
        for (size_t step = 0; step < steps; ++step) {
            for (size_t graph = 0; graph < 4; ++graph) {
                auto inputs = model.graph(step, graph);
                require(inputs.size() == (graph == 3 ? 65 : 63), "AMOD input count mismatch");
                for (const auto& input : inputs) {
                    require(input.size == 4096 && std::memcmp(input.data, expected.data() + offset, 4096) == 0,
                            "AMOD vector route/contents mismatch");
                    offset += 4096;
                }
            }
        }
        require(offset == expected.size(), "AMOD route did not consume every vector exactly once");
        rejected([&] { model.graph(steps, 0); }, failures);
        rejected([&] { model.graph(0, 4); }, failures);
        rejected([&] { model.graph(std::numeric_limits<size_t>::max(), 0); }, failures);
        rejected([&] { model.graph(0, std::numeric_limits<size_t>::max()); }, failures);
        ++accepted;
    }
    for (size_t length : {0U, 4U, 19U})
        rejected([&] { HaremModulations model(std::vector<uint8_t>(length, 0)); }, failures);
    for (auto change : {std::pair<size_t, uint32_t>{0, 0}, {4, 2}, {8, 9}, {8, 0xffffffffU}, {12, 1024}, {16, 27}}) {
        auto bytes = fixture(8);
        put(bytes, change.first, change.second);
        rejected([&] { HaremModulations model(std::move(bytes)); }, failures);
    }
    auto shortFile = fixture(8), longFile = fixture(8);
    shortFile.pop_back(); longFile.push_back(0);
    rejected([&] { HaremModulations model(std::move(shortFile)); }, failures);
    rejected([&] { HaremModulations model(std::move(longFile)); }, failures);
    std::cout << "{\"status\":\"harem_amod_native_tests_passed\",\"accepted\":" << accepted
              << ",\"rejected\":" << failures << "}\n";
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc == 1) { tests(); return 0; }
        require(argc == 4, "expected AMOD source, output and report");
        require(!std::filesystem::exists(argv[2]) && !std::filesystem::exists(argv[3]), "AMOD probe output already exists");
        std::ifstream source(argv[1], std::ios::binary | std::ios::ate);
        const auto size = source.tellg();
        require(source.good() && size >= 20 && size <= 12484628, "AMOD probe source size invalid");
        std::vector<uint8_t> bytes(static_cast<size_t>(size));
        source.seekg(0);
        require(static_cast<bool>(source.read(reinterpret_cast<char*>(bytes.data()), size)), "AMOD probe source truncated");
        HaremModulations model(std::move(bytes));
        std::ofstream output(argv[2], std::ios::binary);
        size_t vectors = 0;
        for (size_t step = 0; step < model.steps(); ++step) {
            for (size_t graph = 0; graph < 4; ++graph) {
                for (const auto& input : model.graph(step, graph)) {
                    output.write(static_cast<const char*>(input.data), input.size);
                    ++vectors;
                }
            }
        }
        output.close();
        require(output.good(), "AMOD probe output write failed");
        std::ofstream report(argv[3]);
        report << "{\"status\":\"harem_amod_native_bound\",\"steps\":" << model.steps()
               << ",\"graphs\":" << model.steps() * 4 << ",\"vectors\":" << vectors
               << ",\"vector_bytes\":4096,\"storage\":\"int16\",\"device_executed\":false}\n";
        report.close();
        require(report.good(), "AMOD probe report write failed");
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
    return 0;
}
