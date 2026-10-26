#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>

namespace kiyori::anima {
struct HaremTensorBoundary {
    std::vector<uint32_t> shape;
    float scale = 0;
    uint8_t storage = 0, quantization = 0;
    int32_t zeroPoint = 0;
};
struct HaremGraphMetadata {
    std::vector<HaremTensorBoundary> inputs, outputs;
};
struct HaremDenoiseScales { float patch, context, velocity; };
struct HaremDecodeScales { float input, output; };

// 仅接受完整NPUG v1 stub元数据，常量由另行核验的DLA提供；不把stub当可执行图。
// 全部计数、拓扑、常量范围、IO身份和最终长度均受限；完整SHA与lease仍由资产owner持有。
HaremGraphMetadata parseHaremGraphStub(const uint8_t* bytes, size_t size);
HaremDenoiseScales validateHaremDenoiseMetadata(const std::array<HaremGraphMetadata, 4>& graphs);
HaremDecodeScales validateHaremDecodeMetadata(const HaremGraphMetadata& graph, size_t height, size_t width);
}  // namespace kiyori::anima
