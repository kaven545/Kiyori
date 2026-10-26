#include "harem_tiling.h"

#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("Harem tiling probe failed"); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t count) {
    std::ifstream stream(path, std::ios::binary | std::ios::ate);
    check(stream.good() && stream.tellg() == static_cast<std::streamoff>(count * sizeof(T)));
    std::vector<T> values(count); stream.seekg(0);
    check(static_cast<bool>(stream.read(reinterpret_cast<char*>(values.data()), count * sizeof(T))));
    return values;
}
template<class T> void write(const std::filesystem::path& path, const std::vector<T>& values) {
    check(!std::filesystem::exists(path));
    std::ofstream stream(path, std::ios::binary);
    stream.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(T));
    stream.close(); check(stream.good());
}
template<class F> void rejects(F f, size_t& count) {
    try { f(); } catch (const std::runtime_error&) { ++count; return; }
    throw std::runtime_error("malformed tiled request was accepted");
}
void tests() {
    size_t rejected = 0, cancelled = 0;
    for (const auto& dims : {std::pair<size_t, size_t>{0, 144}, {513, 144}, {113, 144}, {112, SIZE_MAX}, {2, 2}})
        rejects([&] { bestHaremTiles(dims.first, dims.second); }, rejected);
    for (size_t overlap : {0u, 1u, 3u, 56u, 1000u})
        rejects([&] { planHaremTiles(144, 112, 144, 112, overlap); }, rejected);
    rejects([&] { planHaremTiles(256, 192, 128, 128, 16); }, rejected);
    auto plan = bestHaremTiles(256, 192);
    const auto wideOverlap = bestHaremTiles(256, 192, 62);
    check(wideOverlap.tiles[0].height == 126 && wideOverlap.tiles[0].width == 128);
    std::vector<float> latent(plan.height * plan.width * 16, .25f);
    std::atomic_bool cancel{false};
    const HaremTilePredictor identity = [](const HaremTile&, const std::vector<float>& input) { return input; };
    auto output = blendHaremTileVelocity(plan, latent, identity, cancel);
    check(output && *output == latent);
    for (size_t mode = 0; mode < 4; ++mode) {
        auto bad = plan;
        if (mode == 0) bad.tiles.clear();
        if (mode == 1) bad.tiles[0].left = 2;
        if (mode == 2) bad.tiles.push_back(bad.tiles[0]);
        if (mode == 3) bad.width = SIZE_MAX;
        rejects([&] { blendHaremTileVelocity(bad, latent, identity, cancel); }, rejected);
    }
    rejects([&] { blendHaremTileVelocity(plan, {}, identity, cancel); }, rejected);
    rejects([&] { blendHaremTileVelocity(plan, latent, {}, cancel); }, rejected);
    for (auto invalid : {std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::infinity()}) {
        auto bad = latent; bad[0] = invalid;
        rejects([&] { blendHaremTileVelocity(plan, bad, identity, cancel); }, rejected);
        rejects([&] { blendHaremTileVelocity(plan, latent, [&](const HaremTile&, const std::vector<float>& input) {
            auto value = input; value[0] = invalid; return value;
        }, cancel); }, rejected);
    }
    rejects([&] { blendHaremTileVelocity(plan, latent, [](const HaremTile&, const std::vector<float>&) { return std::vector<float>{}; }, cancel); }, rejected);
    rejects([&] { blendHaremTileVelocity(plan, latent, [](const HaremTile&, const std::vector<float>&) -> std::vector<float> {
        throw std::runtime_error("prediction failed");
    }, cancel); }, rejected);
    rejects([&] { blendHaremTileVelocity(plan, latent, identity, cancel, [](size_t, size_t) { throw std::runtime_error("observer failed"); }); }, rejected);
    for (size_t boundary = 0; boundary <= plan.tiles.size(); ++boundary) {
        cancel.store(false);
        auto result = blendHaremTileVelocity(plan, latent, identity, cancel, [&](size_t done, size_t) { if (done == boundary) cancel.store(true); });
        check(!result); ++cancelled;
    }
    cancel.store(true);
    check(!blendHaremTileVelocity(plan, latent, identity, cancel)); ++cancelled;
    cancel.store(false);
    check(!blendHaremTileVelocity(plan, latent, [&](const HaremTile&, const std::vector<float>& input) {
        cancel.store(true); return input;
    }, cancel)); ++cancelled;
    cancel.store(false);
    for (float scale : {0.f, -1.f, .000001f, 2.f, std::numeric_limits<float>::quiet_NaN()})
        rejects([&] { haremTilePositions(plan, 0, scale, .000042f); }, rejected);
    rejects([&] { haremTilePositions(plan, plan.tiles.size(), .000042f, .000042f); }, rejected);
    std::cout << "{\"rejected\":" << rejected << ",\"cancelled_without_prediction\":" << cancelled << ",\"identity_byte_exact\":true}\n";
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc == 1) { tests(); return 0; }
        check(argc == 2);
        const std::filesystem::path root(argv[1]);
        auto config = read<uint32_t>(root / "grid.u32", 5);
        const auto plan = planHaremTiles(config[0], config[1], config[2], config[3], config[4]);
        const auto best = bestHaremTiles(config[0], config[1], config[4]);
        std::vector<uint32_t> tiles;
        for (const auto& tile : plan.tiles) for (auto v : {tile.top, tile.left, tile.height, tile.width}) tiles.push_back(static_cast<uint32_t>(v));
        write(root / "tiles.u32", tiles);
        write(root / "best.u32", std::vector<uint32_t>{static_cast<uint32_t>(best.tiles[0].height),
            static_cast<uint32_t>(best.tiles[0].width), static_cast<uint32_t>(best.tiles.size())});
        auto scales = read<float>(root / "scales.f32", 2);
        for (size_t index : {size_t{0}, plan.tiles.size() - 1}) {
            auto rope = haremTilePositions(plan, index, scales[0], scales[1]);
            // 单块的first和last重合，避免重复覆盖产物。
            const auto name = index == 0 ? "first" : "last";
            write(root / (std::string(name) + "-cos.i16"), rope.cosine);
            write(root / (std::string(name) + "-sin.i16"), rope.sine);
            if (plan.tiles.size() == 1) break;
        }
        const auto latent = read<float>(root / "latent.f32", 16 * plan.height * plan.width);
        std::atomic_bool cancel{false}; size_t index = 0, events = 0;
        auto result = blendHaremTileVelocity(plan, latent, [&](const HaremTile& tile, const std::vector<float>& input) {
            auto expected = read<float>(root / ("input-" + std::to_string(index) + ".f32"), input.size());
            check(input == expected);
            auto velocity = read<float>(root / ("velocity-" + std::to_string(index++) + ".f32"), 16 * tile.height * tile.width);
            return velocity;
        }, cancel, [&](size_t done, size_t total) { check(total == plan.tiles.size() && done == events++); });
        check(result && index == plan.tiles.size() && events == plan.tiles.size() + 1);
        write(root / "blended.f32", *result);
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
