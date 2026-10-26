#pragma once

#include "harem_graph_metadata.h"
#include "harem_modulations.h"
#include "harem_text_weights.h"

#include <filesystem>
#include <memory>
#include <string>

namespace kiyori::anima {
struct HaremCanvas {
    size_t height, width;  // latent尺寸；像素尺寸为8倍。
    const char* vae;
    const char* rope;
    size_t vaeBytes;
};
const HaremCanvas& haremCanvas(size_t height, size_t width);
struct HaremPositions { std::vector<int16_t> cosine, sine; };

// 只有已完成逐文件SHA、私有父目录检查且持有lease的模型owner可以创建此视图。
// 固定目录布局对应harem_1mp_source.json；不扫描、下载、改写或维护另一份安装状态。
class HaremAssets {
public:
    HaremAssets(const std::string& directory, size_t height, size_t width, size_t steps);
    const HaremCanvas& canvas() const { return canvas_; }
    size_t steps() const { return steps_; }
    const HaremDenoiseScales& denoiseScales() const { return denoise_; }
    const HaremDecodeScales& decodeScales() const { return decode_; }
    const std::array<float, 2>& positionScales() const { return positionScales_; }
    // 从同一已租用目录派生只读编译桶视图；不创建安装状态或公开私有路径。
    HaremAssets canvasView(size_t height, size_t width) const { return HaremAssets(root_.string(), height, width, steps_); }
    std::unique_ptr<HaremTextWeights> textWeights() const;
    std::unique_ptr<HaremModulations> modulations() const;
    HaremPositions positions() const;
    NeuronCompiledSource denoiseSource(size_t graph) const;
    NeuronCompiledSource decodeSource() const;
    static constexpr size_t DenoiseSourceBytes = 1795195773;
private:
    std::filesystem::path root_;
    const HaremCanvas& canvas_;
    size_t steps_;
    HaremDenoiseScales denoise_{};
    HaremDecodeScales decode_{};
    std::array<float, 2> positionScales_{};
    std::string asset(const std::string& relative, size_t bytes) const;
    HaremGraphMetadata metadata(const std::string& name, size_t bytes) const;
    std::vector<uint8_t> read(const std::string& relative, size_t bytes) const;
};
}  // namespace kiyori::anima
