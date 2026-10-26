#include "harem_graph_metadata.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void require(bool value) { if (!value) throw std::runtime_error("Harem metadata probe failed"); }
std::vector<uint8_t> read(const std::filesystem::path& path) {
    std::ifstream input(path, std::ios::binary | std::ios::ate);
    const auto count = input.tellg();
    require(input.good() && count > 0 && count <= 2 * 1024 * 1024);
    std::vector<uint8_t> bytes(static_cast<size_t>(count)); input.seekg(0);
    require(static_cast<bool>(input.read(reinterpret_cast<char*>(bytes.data()), count)));
    return bytes;
}
HaremGraphMetadata parse(const std::filesystem::path& path) {
    const auto bytes = read(path); return parseHaremGraphStub(bytes.data(), bytes.size());
}
std::vector<uint8_t> serialize(const HaremGraphMetadata& graph) {
    std::vector<uint8_t> result;
    auto u32 = [&](uint32_t value) { for (size_t i = 0; i < 4; ++i) result.push_back(static_cast<uint8_t>(value >> (i * 8))); };
    for (const auto* values : {&graph.inputs, &graph.outputs}) {
        u32(static_cast<uint32_t>(values->size()));
        for (const auto& value : *values) {
            u32(static_cast<uint32_t>(value.shape.size()));
            for (auto dimension : value.shape) u32(dimension);
            u32(value.storage); u32(value.quantization); u32(static_cast<uint32_t>(value.zeroPoint));
            const auto* scale = reinterpret_cast<const uint8_t*>(&value.scale);
            result.insert(result.end(), scale, scale + 4);
        }
    }
    return result;
}
template<class F> void reject(F action, size_t& count) {
    try { action(); } catch (const std::runtime_error&) { ++count; return; }
    throw std::runtime_error("bad Harem metadata accepted");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        require(argc == 3);
        const std::filesystem::path assets(argv[1]), fixture(argv[2]);
        constexpr const char* Names[]{"dva1_w8_w16L4032s4", "dva2_w8_w16L4032s4", "dva3_w8_w16L4032s4",
            "ditc1c_w8_w16L4032s4", "vaedec_112x144", "vaedec_144x112", "vaedec_168x96", "vaedec_96x168", "vaedec_126x128"};
        std::array<HaremGraphMetadata, 4> chain;
        size_t accepted = 0, rejected = 0;
        for (size_t i = 0; i < 9; ++i) {
            auto graph = parse(assets / (std::string(Names[i]) + ".npug"));
            require(serialize(graph) == read(fixture / (std::string(Names[i]) + ".io")));
            ++accepted;
            if (i < 4) chain[i] = std::move(graph);
            else {
                constexpr size_t h[]{112, 144, 168, 96, 126}, w[]{144, 112, 96, 168, 128};
                validateHaremDecodeMetadata(graph, h[i - 4], w[i - 4]); ++accepted;
                reject([&] { validateHaremDecodeMetadata(graph, w[i - 4], h[i - 4]); }, rejected);
            }
        }
        validateHaremDenoiseMetadata(chain); ++accepted;
        parse(fixture / "valid.npug"); ++accepted;
        for (const auto& file : std::filesystem::directory_iterator(fixture / "invalid"))
            reject([&] { const auto bytes = read(file.path()); parseHaremGraphStub(bytes.data(), bytes.size()); }, rejected);
        for (size_t mode = 0; mode < 16; ++mode) {
            auto bad = chain;
            if (mode == 0) bad[0].inputs.pop_back();
            if (mode == 1) bad[3].outputs.clear();
            if (mode == 2) bad[0].inputs[0].shape.back() = 2048;
            if (mode == 3) bad[2].inputs[1].shape[1] = 512;
            if (mode == 4) bad[1].inputs[2].shape.clear();
            if (mode == 5) bad[2].inputs[3].shape[2] = 2047;
            if (mode == 6) bad[3].inputs.back().shape[0] = 4096;
            if (mode == 7) bad[3].outputs[0].shape = {1, 56, 72, 2048};
            if (mode == 8) bad[1].inputs[0].scale *= 2;
            if (mode == 9) bad[2].inputs[1].scale *= 2;
            if (mode == 10) bad[3].inputs[2].scale *= 2;
            if (mode == 11) bad[1].inputs.back().scale *= 2;
            if (mode == 12) bad[0].inputs[3].scale = 0;
            if (mode == 13) bad[2].outputs[0].scale = std::numeric_limits<float>::infinity();
            if (mode == 14) bad[1].inputs[0].zeroPoint = 1;
            if (mode == 15) bad[3].outputs[0].storage = 0;
            reject([&] { validateHaremDenoiseMetadata(bad); }, rejected);
        }
        for (size_t mode = 0; mode < 6; ++mode) {
            auto bad = parse(assets / "vaedec_112x144.npug");
            if (mode == 0) bad.inputs.clear();
            if (mode == 1) bad.outputs[0].shape[3] = 4;
            if (mode == 2) bad.inputs[0].scale = std::numeric_limits<float>::quiet_NaN();
            if (mode == 3) bad.outputs[0].quantization = 0;
            if (mode == 4) bad.inputs[0].shape[3] = 17;
            reject([&] { validateHaremDecodeMetadata(bad, mode == 5 ? 128 : 112, 144); }, rejected);
        }
        reject([&] { parseHaremGraphStub(nullptr, 12); }, rejected);
        std::cout << "{\"accepted\":" << accepted << ",\"rejected\":" << rejected
                  << ",\"real_stub_io_byte_exact\":true,\"device_executed\":false}\n";
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
