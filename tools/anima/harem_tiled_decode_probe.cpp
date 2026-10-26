#include "harem_tiled_decode.h"

#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("tiled decode probe failed"); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t count) {
    std::ifstream stream(path, std::ios::binary); std::vector<T> result(count);
    stream.read(reinterpret_cast<char*>(result.data()), count * sizeof(T));
    check(stream.good() && stream.peek() == std::char_traits<char>::eof()); return result;
}
template<class F> void rejects(F action, size_t& count) {
    try { action(); } catch (const std::exception&) { ++count; return; }
    throw std::runtime_error("invalid tiled decode accepted");
}
}  // namespace
int main(int argc, char** argv) {
    try {
        check(argc == 2); const std::filesystem::path root(argv[1]);
        auto grid = read<uint32_t>(root / "grid.u32", 2);
        auto plan = bestHaremTiles(grid[0], grid[1]);
        const auto latent = read<float>(root / "latent.f32", haremTiledElements(plan));
        std::atomic_bool cancel{false}; size_t calls = 0, events = 0, rejected = 0, cancelled = 0;
        HaremTileDecoder decoder = [&](const HaremTile& tile, const std::vector<float>& input) -> std::optional<std::vector<uint8_t>> {
            auto wanted = read<float>(root / ("input-" + std::to_string(calls) + ".f32"), tile.height * tile.width * 16);
            check(input.size() == wanted.size() && std::memcmp(input.data(), wanted.data(), input.size() * 4) == 0);
            return read<uint8_t>(root / ("tile-" + std::to_string(calls++) + ".rgb"), tile.height * tile.width * 64 * 3);
        };
        auto result = decodeHaremTiles(plan, latent, decoder, cancel, [&](size_t done, size_t total) {
            check(done == events++ && total == plan.tiles.size());
        });
        check(result && calls == plan.tiles.size() && events == calls + 1);
        check(!std::filesystem::exists(root / "decoded.rgb"));
        std::ofstream output(root / "decoded.rgb", std::ios::binary);
        output.write(reinterpret_cast<const char*>(result->data()), result->size()); output.close(); check(output.good());
        auto bad = latent; bad.pop_back();
        rejects([&] { decodeHaremTiles(plan, bad, decoder, cancel); }, rejected);
        bad = latent; bad[0] = std::numeric_limits<float>::quiet_NaN();
        rejects([&] { decodeHaremTiles(plan, bad, decoder, cancel); }, rejected);
        rejects([&] { decodeHaremTiles(plan, latent, {}, cancel); }, rejected);
        auto malformed = plan; malformed.tiles.back().left += 2;
        rejects([&] { decodeHaremTiles(malformed, latent, decoder, cancel); }, rejected);
        HaremTileDecoder wrong = [](const HaremTile&, const std::vector<float>&) { return std::optional<std::vector<uint8_t>>(std::vector<uint8_t>(1)); };
        rejects([&] { decodeHaremTiles(plan, latent, wrong, cancel); }, rejected);
        HaremTileDecoder failure = [](const HaremTile&, const std::vector<float>&) -> std::optional<std::vector<uint8_t>> { throw std::runtime_error("synthetic VAE failure"); };
        rejects([&] { decodeHaremTiles(plan, latent, failure, cancel); }, rejected);
        calls = 0;
        rejects([&] { decodeHaremTiles(plan, latent, decoder, cancel, [](size_t, size_t) { throw std::runtime_error("observer"); }); }, rejected);
        cancel = true; calls = 0;
        check(!decodeHaremTiles(plan, latent, decoder, cancel) && calls == 0); ++cancelled;
        for (size_t boundary = 0; boundary <= plan.tiles.size(); ++boundary) {
            calls = 0; cancel = false;
            check(!decodeHaremTiles(plan, latent, decoder, cancel, [&](size_t done, size_t) { if (done == boundary) cancel = true; }));
            check(calls == boundary); ++cancelled;
        }
        cancel = false; calls = 0;
        HaremTileDecoder interrupted = [&](const HaremTile& tile, const std::vector<float>& input) {
            auto rgb = decoder(tile, input); cancel = true; return rgb;
        };
        check(!decodeHaremTiles(plan, latent, interrupted, cancel) && calls == 1); ++cancelled;
        cancel = false;
        HaremTileDecoder empty = [](const HaremTile&, const std::vector<float>&) -> std::optional<std::vector<uint8_t>> { return std::nullopt; };
        check(!decodeHaremTiles(plan, latent, empty, cancel)); ++cancelled;
        std::cout << "{\"tiles\":" << plan.tiles.size() << ",\"rejected\":" << rejected << ",\"cancelled_without_rgb\":" << cancelled << "}\n";
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
