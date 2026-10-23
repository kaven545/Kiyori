#include "package_assets.h"

#include <cmath>
#include <iostream>
#include <stdexcept>

int main(int argc, char** argv) {
    try {
        if (argc != 2) throw std::runtime_error("usage: package_assets_probe MODEL_DIRECTORY");
        kiyori::anima::PackageAssets assets(argv[1]);
        const auto outer = assets.loadOuter();
        size_t outerElements = 0, blockElements = 0, compiledBytes = 0;
        for (const auto& tensor : outer) outerElements += tensor.size();
        for (size_t index = 0; index < 28; ++index) {
            // 每次只保留一层，覆盖实际包的全部 140 个图及 host FP32 权重读取。
            const auto block = assets.loadBlock(index);
            for (const auto& branch : block.hostWeights) blockElements += branch.first.size() + branch.second.size();
            for (const auto& norm : block.qkNorm) blockElements += norm.size();
            for (const auto& graph : block.compiled) compiledBytes += graph->size();
        }
        const auto qwen = assets.qwenFiles();
        const auto adapter = assets.adapterFiles();
        if (qwen.layers.size() != 28 || adapter.layers.size() != 6 || assets.vaeFile().empty())
            throw std::runtime_error("incomplete runtime asset coverage");
        bool rejected = false;
        try { assets.loadBlock(28); } catch (const std::exception&) { rejected = true; }
        if (!rejected) throw std::runtime_error("out-of-range block accepted");
        std::cout << "{\"status\":\"package_assets_loaded\",\"blocks\":28,\"graphs\":140,\"outer_elements\":"
                  << outerElements << ",\"block_elements\":" << blockElements << ",\"compiled_bytes\":"
                  << compiledBytes << ",\"device_executed\":false}\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
