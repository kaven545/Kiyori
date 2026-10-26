#pragma once

#include <cstddef>
#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <utility>
#include <vector>

namespace kiyori::anima {
// 只保存编译源的只读字节与寿命；安装身份、完整SHA和模型lease由调用方持有。
// 不公开裸指针构造，防止driver句柄借用的源在restore返回后被释放。
class NeuronCompiledSource {
public:
    NeuronCompiledSource() = default;
    explicit NeuronCompiledSource(std::shared_ptr<const std::vector<uint8_t>> bytes) noexcept
        : data_(bytes ? std::shared_ptr<const uint8_t>(bytes, bytes->data()) : nullptr),
          size_(bytes ? bytes->size() : 0) {}

    // 必须是已核验、持有lease的私有普通文件；不复制至堆，不选择其他装载模式。
    static NeuronCompiledSource mapFile(const std::string& path, size_t expectedBytes);
    const uint8_t* data() const { return data_.get(); }
    size_t size() const { return size_; }
    bool empty() const { return size_ == 0 || data_ == nullptr; }
    void verifyUnchanged() const { if (verify_) verify_(); }

private:
    NeuronCompiledSource(std::shared_ptr<const uint8_t> data, size_t size, std::function<void()> verify)
        : data_(std::move(data)), size_(size), verify_(std::move(verify)) {}
    std::shared_ptr<const uint8_t> data_;
    size_t size_ = 0;
    std::function<void()> verify_;
};
}  // namespace kiyori::anima
