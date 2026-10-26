#pragma once

#include <cstddef>
#include <cstdint>
#include <map>
#include <memory>
#include <string>
#include <vector>

namespace kiyori::anima {
constexpr uint64_t HaremTextFileBytes = 1461438080;
constexpr size_t HaremTextHeaderBytes = 10880;

struct HaremTextTensor {
    std::vector<uint32_t> shape;
    uint64_t offset;
    size_t elements;
};
using HaremTextIndex = std::map<std::string, HaremTextTensor>;

// 只解析固定版本的元数据。来源 SHA 和安装 lease 仍由模型 owner 核验。
HaremTextIndex parseHaremTextHeader(const std::vector<uint8_t>& header, uint64_t fileBytes);

class HaremTextWeights {
public:
    explicit HaremTextWeights(const std::string& path);
    ~HaremTextWeights();
    HaremTextWeights(const HaremTextWeights&) = delete;
    HaremTextWeights& operator=(const HaremTextWeights&) = delete;

    const HaremTextIndex& index() const;
    // 单项最多 4096*1024 个 FP32；embedding 必须按行读取，禁止整表展开。
    std::vector<float> tensor(const std::string& name) const;
    std::vector<float> embeddingRows(const std::string& name, const std::vector<uint32_t>& ids) const;
    void verifyUnchanged() const;

private:
    struct Impl;
    std::unique_ptr<Impl> impl_;
};
}  // namespace kiyori::anima
