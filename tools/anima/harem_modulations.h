#pragma once

#include "neuron_runtime.h"

#include <cstdint>
#include <vector>

namespace kiyori::anima {
// Harem 4032-token图专用AMOD v1：每步28层×9条向量及2条最终投影向量。
// 来源/完整SHA由模型资产owner先验证；此类只验证结构并独占原始INT16字节。
class HaremModulations {
public:
    explicit HaremModulations(std::vector<uint8_t> bytes);
    HaremModulations(const HaremModulations&) = delete;
    HaremModulations& operator=(const HaremModulations&) = delete;
    HaremModulations(HaremModulations&&) = delete;
    HaremModulations& operator=(HaremModulations&&) = delete;
    size_t steps() const noexcept { return steps_; }
    static constexpr bool supports(size_t steps) noexcept {
        return steps == 6 || steps == 8 || steps == 10 || steps == 12;
    }
    // 依序对应指定图的输入3至倒数第3项；最后2项RoPE不属于AMOD。
    // 只借用本对象数据，必须在本对象析构前完成同步Neuron执行。禁止再量化或按FP16解释。
    std::vector<NeuronInputBytes> graph(size_t step, size_t graph) const;
private:
    const std::vector<uint8_t> bytes_;
    size_t steps_ = 0;
};
}  // namespace kiyori::anima
