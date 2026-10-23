#pragma once

#include "dit_host_kernels.h"
#include "mnn_adapter.h"
#include "mnn_text_encoder.h"
#include "neuron_backend.h"

#include <filesystem>
#include <string>

namespace kiyori::anima {
// Android 模型 owner 已完成逐文件 SHA/清单检查且持有跨进程 lease；
// 此类只解析固定布局，不扫描模型、不维护安装状态、不改写文件。
class PackageAssets {
public:
    explicit PackageAssets(const std::string& directory);
    DitOuterWeights loadOuter() const;
    LoadedBlock loadBlock(size_t index) const;
    QwenModelFiles qwenFiles() const;
    AdapterModelFiles adapterFiles() const;
    std::string vaeFile() const;
private:
    std::filesystem::path root_;
    std::string asset(const std::string& relative, size_t minimum, size_t maximum) const;
};
}  // namespace kiyori::anima
