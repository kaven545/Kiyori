#include "harem_assets.h"
#include "performance_counters.h"

#include <cstring>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
constexpr std::array<const char*, 4> Graphs{
    "dva1_w8_w16L4032s4", "dva2_w8_w16L4032s4", "dva3_w8_w16L4032s4", "ditc1c_w8_w16L4032s4"};
constexpr std::array<size_t, 4> Stubs{1444160, 1448348, 1482628, 1444112};
constexpr std::array<size_t, 4> Compiled{448746864, 448673371, 448984795, 448790743};
constexpr std::array<HaremCanvas, 5> Canvases{{
    {112, 144, "vaedec_112x144", "rope_56x72.bin", 27148896},
    {144, 112, "vaedec_144x112", "rope_72x56.bin", 27148896},
    {168, 96, "vaedec_168x96", "rope_84x48.bin", 27142912},
    {96, 168, "vaedec_96x168", "rope_48x84.bin", 27148896},
    {126, 128, "vaedec_126x128", "rope_63x64.bin", 27148704}}};
}  // namespace

const HaremCanvas& haremCanvas(size_t height, size_t width) {
    for (const auto& canvas : Canvases) if (canvas.height == height && canvas.width == width) return canvas;
    throw std::runtime_error("Harem canvas has no compiled artifact");
}

HaremAssets::HaremAssets(const std::string& directory, size_t height, size_t width, size_t steps)
    : canvas_(haremCanvas(height, width)), steps_(steps) {
    require(HaremModulations::supports(steps), "Harem assets require a supported AMOD recipe");
    require(!directory.empty() && directory.size() <= 4096 && directory.find('\0') == std::string::npos,
            "Harem root invalid");
    const std::filesystem::path path(directory);
    require(path.is_absolute() && std::filesystem::is_directory(path) && !std::filesystem::is_symlink(path),
            "Harem root must be an absolute owned directory");
    root_ = std::filesystem::canonical(path);
    std::array<HaremGraphMetadata, 4> graphs;
    for (size_t i = 0; i < graphs.size(); ++i) graphs[i] = metadata(Graphs[i], Stubs[i]);
    denoise_ = validateHaremDenoiseMetadata(graphs);
    positionScales_ = {graphs[0].inputs[graphs[0].inputs.size() - 2].scale, graphs[0].inputs.back().scale};
    decode_ = validateHaremDecodeMetadata(metadata(canvas_.vae, 114000), height, width);
}

std::string HaremAssets::asset(const std::string& relative, size_t bytes) const {
    const std::filesystem::path path(relative);
    require(!path.empty() && !path.is_absolute(), "Harem asset path invalid");
    auto current = root_;
    for (const auto& part : path) {
        require(part != "." && part != ".." && !part.empty(), "Harem asset segment invalid");
        current /= part;
        require(!std::filesystem::is_symlink(current), "Harem asset link rejected");
    }
    require(std::filesystem::is_regular_file(current) && std::filesystem::canonical(current) == current &&
            std::filesystem::file_size(current) == bytes, "Harem asset identity/extent mismatch");
    return current.string();
}

HaremGraphMetadata HaremAssets::metadata(const std::string& name, size_t bytes) const {
    PerformanceScope timer(PerformanceMetric::AssetRead, bytes);
    auto mapped = NeuronCompiledSource::mapFile(asset("aot/stub/" + name + ".npug", bytes), bytes);
    auto result = parseHaremGraphStub(mapped.data(), mapped.size());
    mapped.verifyUnchanged();
    return result;
}

std::vector<uint8_t> HaremAssets::read(const std::string& relative, size_t bytes) const {
    PerformanceScope timer(PerformanceMetric::AssetRead, bytes);
    auto mapped = NeuronCompiledSource::mapFile(asset(relative, bytes), bytes);
    std::vector<uint8_t> result(mapped.data(), mapped.data() + mapped.size());
    mapped.verifyUnchanged();
    return result;
}

std::unique_ptr<HaremTextWeights> HaremAssets::textWeights() const {
    return std::make_unique<HaremTextWeights>(asset("models/miaomiao8/text.bin", HaremTextFileBytes));
}
std::unique_ptr<HaremModulations> HaremAssets::modulations() const {
    const size_t bytes = 20 + steps_ * 254 * 2048 * sizeof(int16_t);
    return std::make_unique<HaremModulations>(read("models/miaomiao8/modsq16s4_4032_" + std::to_string(steps_) + ".bin", bytes));
}
HaremPositions HaremAssets::positions() const {
    const uint16_t marker = 1;
    require(*reinterpret_cast<const uint8_t*>(&marker) == 1, "Harem positions require little-endian host");
    const auto bytes = read(std::string("models/miaomiao8/") + canvas_.rope, 2064384);
    HaremPositions result;
    result.cosine.resize(4032 * 128); result.sine.resize(4032 * 128);
    const size_t half = bytes.size() / 2;
    std::memcpy(result.cosine.data(), bytes.data(), half);
    std::memcpy(result.sine.data(), bytes.data() + half, half);
    return result;
}
NeuronCompiledSource HaremAssets::denoiseSource(size_t graph) const {
    require(graph < Graphs.size(), "Harem compiled graph index invalid");
    // 这里只建立映射，不把整个虚拟映射长度计入实际AssetRead字节或宣称PSS占用。
    return NeuronCompiledSource::mapFile(asset(std::string("aot/mt6991/") + Graphs[graph] + ".dla", Compiled[graph]), Compiled[graph]);
}
NeuronCompiledSource HaremAssets::decodeSource() const {
    return NeuronCompiledSource::mapFile(asset(std::string("aot/mt6991/") + canvas_.vae + ".dla", canvas_.vaeBytes), canvas_.vaeBytes);
}
}  // namespace kiyori::anima
