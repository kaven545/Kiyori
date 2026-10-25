#include "harem_modulations.h"

#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
uint32_t little32(const std::vector<uint8_t>& bytes, size_t offset) {
    return static_cast<uint32_t>(bytes[offset]) | (static_cast<uint32_t>(bytes[offset + 1]) << 8) |
           (static_cast<uint32_t>(bytes[offset + 2]) << 16) | (static_cast<uint32_t>(bytes[offset + 3]) << 24);
}
constexpr size_t vectorBytes = 2048 * sizeof(int16_t);
constexpr size_t vectorsPerStep = 28 * 9 + 2;
constexpr size_t headerBytes = 20;
}  // namespace

HaremModulations::HaremModulations(std::vector<uint8_t> bytes) : bytes_(std::move(bytes)) {
    const uint16_t little = 1;
    require(*reinterpret_cast<const uint8_t*>(&little) == 1, "Harem AMOD requires little-endian host");
    require(bytes_.size() >= headerBytes, "Harem AMOD header truncated");
    require(bytes_[0] == 'A' && bytes_[1] == 'M' && bytes_[2] == 'O' && bytes_[3] == 'D', "Harem AMOD magic mismatch");
    require(little32(bytes_, 4) == 1, "unsupported Harem AMOD version");
    steps_ = little32(bytes_, 8);
    require(steps_ == 8 || steps_ == 12, "Harem AMOD requires exactly 8 or 12 steps");
    require(little32(bytes_, 12) == 2048 && little32(bytes_, 16) == 28, "Harem AMOD dimension/layers mismatch");
    require(bytes_.size() == headerBytes + steps_ * vectorsPerStep * vectorBytes, "Harem AMOD payload size mismatch");
}

std::vector<NeuronInputBytes> HaremModulations::graph(size_t step, size_t graph) const {
    require(step < steps_ && graph < 4, "Harem AMOD step/graph out of range");
    // 各图连续持有7层；末图追加全局向量252/253。AMOD已按对应输入尺度量化，
    // 重新转浮点/量化既浪费时间，也可能破坏与目标图的尺度约定。
    const size_t count = 7 * 9 + (graph == 3 ? 2 : 0);
    const size_t first = step * vectorsPerStep + graph * 7 * 9;
    std::vector<NeuronInputBytes> result;
    result.reserve(count);
    for (size_t index = 0; index < count; ++index)
        result.push_back({bytes_.data() + headerBytes + (first + index) * vectorBytes, vectorBytes});
    return result;
}
}  // namespace kiyori::anima
