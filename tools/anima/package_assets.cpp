#include "package_assets.h"
#include "performance_counters.h"

#include <array>
#include <cmath>
#include <fstream>
#include <stdexcept>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
std::string number(size_t index) {
    return (index < 10 ? "0" : "") + std::to_string(index);
}
std::vector<float> readFloats(std::ifstream& stream, size_t count) {
    const uint16_t marker = 1;
    require(*reinterpret_cast<const unsigned char*>(&marker) == 1, "Anima package requires little-endian host");
    std::vector<float> result(count);
    require(static_cast<bool>(stream.read(reinterpret_cast<char*>(result.data()), count * sizeof(float))),
            "Anima package raw weight truncated");
    for (float value : result) require(std::isfinite(value), "non-finite Anima package host weight");
    return result;
}
}

PackageAssets::PackageAssets(const std::string& directory) {
    require(!directory.empty() && directory.size() <= 4096, "invalid Anima package root");
    const std::filesystem::path path(directory);
    require(path.is_absolute() && std::filesystem::is_directory(path) && !std::filesystem::is_symlink(path),
            "Anima package root must be an absolute directory");
    root_ = std::filesystem::canonical(path);
}

std::string PackageAssets::asset(const std::string& relative, size_t minimum, size_t maximum) const {
    const std::filesystem::path path(relative);
    require(!path.empty() && !path.is_absolute(), "invalid Anima asset path");
    auto current = root_;
    for (const auto& part : path) {
        require(part != "." && part != ".." && !part.empty(), "invalid Anima asset segment");
        current /= part;
        require(!std::filesystem::is_symlink(current), "Anima package asset link rejected");
    }
    require(std::filesystem::is_regular_file(current) && std::filesystem::canonical(current) == current,
            "Anima package asset is not a regular owned file");
    const auto bytes = std::filesystem::file_size(current);
    require(bytes >= minimum && bytes <= maximum, "Anima package asset size mismatch");
    return current.string();
}

DitOuterWeights PackageAssets::loadOuter() const {
    PerformanceScope timer(PerformanceMetric::AssetRead);
    const auto path = asset("dit/outer.bin", 74489856, 74489856);
    std::ifstream stream(path, std::ios::binary);
    require(stream.good(), "Anima outer weight open failed");
    constexpr std::array<size_t, 7> counts{2048 * 68, 2048 * 2048, 6144 * 2048, 2048,
                                         256 * 2048, 4096 * 256, 64 * 2048};
    DitOuterWeights weights;
    for (size_t index = 0; index < counts.size(); ++index) weights[index] = readFloats(stream, counts[index]);
    timer.addBytes(74489856);
    require(stream.peek() == std::char_traits<char>::eof(), "Anima outer weight extent mismatch");
    return weights;
}

LoadedBlock PackageAssets::loadBlock(size_t index) const {
    PerformanceScope timer(PerformanceMetric::AssetRead);
    require(index < 28, "Anima package block exceeds fixed 2B structure");
    const auto prefix = "dit/block-" + number(index) + "/";
    const auto path = asset(prefix + "host.bin", 25167872, 25167872);
    std::ifstream stream(path, std::ios::binary);
    require(stream.good(), "Anima block host weight open failed");
    LoadedBlock block;
    for (auto& weights : block.hostWeights) {
        weights.first = readFloats(stream, 256 * 2048);
        weights.second = readFloats(stream, 6144 * 256);
    }
    for (auto& norm : block.qkNorm) norm = readFloats(stream, 128);
    timer.addBytes(25167872);
    require(stream.peek() == std::char_traits<char>::eof(), "Anima block host weight extent mismatch");
    constexpr std::array<const char*, 5> branches{"self_attn.pre", "self_attn.post", "cross_attn.pre", "cross_attn.post", "mlp"};
    size_t total = 0;
    for (size_t branch = 0; branch < branches.size(); ++branch) {
        const auto compiledPath = asset(prefix + branches[branch] + ".dla", 1024, 256 * 1024 * 1024);
        const auto bytes = std::filesystem::file_size(compiledPath);
        require(bytes <= 256 * 1024 * 1024 - total, "Anima block compiled assets exceed memory boundary");
        total += bytes;
        auto compiled = std::make_shared<std::vector<uint8_t>>(bytes);
        std::ifstream input(compiledPath, std::ios::binary);
        require(static_cast<bool>(input.read(reinterpret_cast<char*>(compiled->data()), bytes)), "Anima compiled asset truncated");
        timer.addBytes(bytes);
        block.compiled[branch] = std::move(compiled);
    }
    return block;
}

QwenModelFiles PackageAssets::qwenFiles() const {
    QwenModelFiles files;
    files.embedding = asset("qwen/embedding.bf16", 311164928, 311164928);
    files.finalNorm = asset("qwen/final-norm.f32", 4096, 4096);
    for (size_t index = 0; index < 28; ++index)
        files.layers[index] = asset("qwen/qwen-layer-" + number(index) + ".mnn", 1024 * 1024, 128 * 1024 * 1024);
    return files;
}

AdapterModelFiles PackageAssets::adapterFiles() const {
    AdapterModelFiles files;
    files.embedding = asset("adapter/embedding.bf16", 65798144, 65798144);
    files.finalProjection = asset("adapter/adapter-final.mnn", 1024 * 1024, 16 * 1024 * 1024);
    for (size_t index = 0; index < 6; ++index)
        files.layers[index] = asset("adapter/adapter-layer-" + number(index) + ".mnn", 1024 * 1024, 128 * 1024 * 1024);
    return files;
}

std::string PackageAssets::vaeFile() const {
    return asset("vae/vae.mnn", 1024 * 1024, 256 * 1024 * 1024);
}
}  // namespace kiyori::anima
