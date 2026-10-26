#include "harem_graph_metadata.h"
#include "flow_host_kernels.h"
#include "harem_host_kernels.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <stdexcept>
#include <utility>

namespace kiyori::anima {
namespace {
constexpr uint64_t MaxPayload = 8ULL * 1024 * 1024 * 1024;
void require(bool value, const char* reason) { if (!value) throw std::runtime_error(reason); }
class Reader {
public:
    Reader(const uint8_t* bytes, size_t size) : bytes_(bytes), size_(size) {
        require(bytes && size >= 12 && size <= 2 * 1024 * 1024, "Harem stub extent invalid");
    }
    uint8_t u8() { require(position_ < size_, "Harem stub truncated"); return bytes_[position_++]; }
    uint32_t u32() { uint32_t value = 0; for (size_t i = 0; i < 4; ++i) value |= uint32_t(u8()) << (i * 8); return value; }
    uint64_t u64() { const auto lo = u32(); return lo | (uint64_t(u32()) << 32); }
    float f32() { const auto bits = u32(); float value; std::memcpy(&value, &bits, 4); return value; }
    int32_t i32() { const auto bits = u32(); int32_t value; std::memcpy(&value, &bits, 4); return value; }
    uint32_t count(uint32_t maximum) {
        const auto value = u32(); require(value > 0 && value <= maximum, "Harem stub count invalid"); return value;
    }
    bool ended() const { return position_ == size_; }
private:
    const uint8_t* bytes_;
    size_t size_, position_ = 0;
};
struct Operand {
    HaremTensorBoundary boundary;
    uint8_t kind;
    uint64_t offset, bytes;
};
void quantized(const HaremTensorBoundary& tensor) {
    require(tensor.storage == 1 && tensor.quantization == 1 && tensor.zeroPoint == 0,
            "Harem boundary requires symmetric INT16");
    validateHaremQuantizationScale(tensor.scale);
}
void shape(const HaremTensorBoundary& value, std::initializer_list<uint32_t> expected) {
    require(value.shape == std::vector<uint32_t>(expected), "Harem boundary shape mismatch");
}
void sameScale(float a, float b) { require(a == b, "Harem shared boundary scale mismatch"); }
}  // namespace

HaremGraphMetadata parseHaremGraphStub(const uint8_t* bytes, size_t size) {
    Reader reader(bytes, size);
    require(reader.u32() == 0x4755504e && reader.u32() == 1, "Harem stub header invalid");
    const size_t count = reader.count(50000);
    std::vector<Operand> operands;
    operands.reserve(count);
    std::vector<bool> available(count), externalInput(count), externalOutput(count);
    std::vector<std::pair<uint64_t, uint64_t>> constants;
    for (size_t index = 0; index < count; ++index) {
        Operand operand{};
        operand.kind = reader.u8();
        auto& value = operand.boundary;
        value.storage = reader.u8(); value.quantization = reader.u8();
        const auto rank = reader.u8();
        require(operand.kind <= 3 && value.storage <= 4 && rank <= 8, "Harem stub operand invalid");
        uint64_t elements = 1;
        for (size_t axis = 0; axis < rank; ++axis) {
            const auto dimension = reader.u32();
            require(dimension > 0 && dimension <= 1000000 && elements <= MaxPayload / dimension,
                    "Harem stub shape invalid");
            elements *= dimension; value.shape.push_back(dimension);
        }
        constexpr uint8_t widths[]{1, 2, 4, 4, 1};
        require(elements <= MaxPayload / widths[value.storage], "Harem stub tensor too large");
        const uint64_t logicalBytes = elements * widths[value.storage];
        if (value.quantization == 2) {
            const auto axis = reader.u32(), scales = reader.count(16384);
            require(value.storage == 0 && axis < rank && scales == value.shape[axis],
                    "Harem stub channel quantization invalid");
            for (size_t i = 0; i < scales; ++i) {
                const auto scale = reader.f32();
                require(std::isfinite(scale) && scale > 0, "Harem stub channel scale invalid");
            }
        } else {
            require(value.quantization <= 1, "Harem stub quantization invalid");
            value.scale = reader.f32(); value.zeroPoint = reader.i32();
            require(std::isfinite(value.scale), "Harem stub scale invalid");
            if (value.quantization == 1) {
                require(value.storage == 1 && value.scale > 0 && value.zeroPoint == 0,
                        "Harem stub symmetric quantization invalid");
            } else {
                require(value.storage >= 2 && value.scale == 0 && value.zeroPoint == 0,
                        "Harem stub unquantized type invalid");
            }
        }
        operand.offset = reader.u64(); operand.bytes = reader.u64();
        if (operand.kind == 1) {
            require(operand.bytes == logicalBytes && operand.offset <= MaxPayload &&
                    operand.bytes <= MaxPayload - operand.offset, "Harem stub constant range invalid");
            constants.emplace_back(operand.offset, operand.offset + operand.bytes);
        } else {
            require(operand.offset == 0 && operand.bytes == 0, "Harem stub unexpected payload");
        }
        available[index] = operand.kind <= 1;
        externalInput[index] = operand.kind == 0;
        externalOutput[index] = operand.kind == 3;
        operands.push_back(std::move(operand));
    }
    const auto operations = reader.count(100000);
    for (size_t op = 0; op < operations; ++op) {
        require(reader.u32() <= 65535, "Harem stub operation code invalid");
        const auto inputs = reader.count(256);
        for (size_t i = 0; i < inputs; ++i) {
            const auto index = reader.u32();
            require(index < count && available[index], "Harem stub undefined operation input");
        }
        const auto outputs = reader.count(256);
        std::vector<uint32_t> written;
        written.reserve(outputs);
        for (size_t i = 0; i < outputs; ++i) {
            const auto index = reader.u32();
            require(index < count && !available[index] && operands[index].kind >= 2 &&
                    std::find(written.begin(), written.end(), index) == written.end(),
                    "Harem stub operation output invalid");
            written.push_back(index);
        }
        for (auto index : written) available[index] = true;
    }
    HaremGraphMetadata result;
    for (size_t direction = 0; direction < 2; ++direction) {
        const auto entries = reader.count(256);
        auto expected = direction == 0 ? externalInput : externalOutput;
        auto& output = direction == 0 ? result.inputs : result.outputs;
        for (size_t i = 0; i < entries; ++i) {
            const auto index = reader.u32();
            require(index < count && expected[index] && available[index], "Harem stub IO identity invalid");
            expected[index] = false;
            output.push_back(operands[index].boundary);
        }
        require(std::find(expected.begin(), expected.end(), true) == expected.end(), "Harem stub IO missing");
    }
    require(reader.ended() && !constants.empty(), "Harem stub extent mismatch");
    std::sort(constants.begin(), constants.end());
    uint64_t end = 0;
    for (const auto& range : constants) {
        require(range.first >= end, "Harem stub constants overlap"); end = range.second;
    }
    require(end <= MaxPayload - size, "Harem stub payload extent invalid");
    return result;
}

HaremDenoiseScales validateHaremDenoiseMetadata(const std::array<HaremGraphMetadata, 4>& graphs) {
    for (size_t graph = 0; graph < graphs.size(); ++graph) {
        const auto& value = graphs[graph];
        require(value.inputs.size() == (graph == 3 ? 70 : 68) && value.outputs.size() == 1,
                "Harem denoise IO count mismatch");
        for (const auto& input : value.inputs) quantized(input);
        quantized(value.outputs[0]);
        shape(value.inputs[0], {1, 4032, graph == 0 ? 68u : 2048u});
        shape(value.inputs[1], {1, 256, 1024}); shape(value.inputs[2], {1, 1, 256});
        for (size_t i = 3; i < value.inputs.size() - 2; ++i) shape(value.inputs[i], {1, 1, 2048});
        shape(value.inputs[value.inputs.size() - 2], {4032, 128});
        shape(value.inputs.back(), {4032, 128});
        if (graph == 3) shape(value.outputs[0], {4032, 64});
        else shape(value.outputs[0], {1, 56, 72, 2048});
        if (graph) {
            sameScale(graphs[graph - 1].outputs[0].scale, value.inputs[0].scale);
            for (size_t index : {size_t(1), size_t(2)}) sameScale(graphs[0].inputs[index].scale, value.inputs[index].scale);
            for (size_t tail = 1; tail <= 2; ++tail)
                sameScale(graphs[0].inputs[graphs[0].inputs.size() - tail].scale, value.inputs[value.inputs.size() - tail].scale);
        }
    }
    return {graphs[0].inputs[0].scale, graphs[0].inputs[1].scale, graphs[3].outputs[0].scale};
}

HaremDecodeScales validateHaremDecodeMetadata(const HaremGraphMetadata& graph, size_t height, size_t width) {
    flowLatentElements(height, width, FlowGridContract::Harem1MP);
    require(graph.inputs.size() == 1 && graph.outputs.size() == 1, "Harem decode IO count mismatch");
    quantized(graph.inputs[0]); quantized(graph.outputs[0]);
    shape(graph.inputs[0], {1, static_cast<uint32_t>(height), static_cast<uint32_t>(width), 16});
    shape(graph.outputs[0], {1, static_cast<uint32_t>(height * 8), static_cast<uint32_t>(width * 8), 3});
    return {graph.inputs[0].scale, graph.outputs[0].scale};
}
}  // namespace kiyori::anima
