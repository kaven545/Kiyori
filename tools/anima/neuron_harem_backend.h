#pragma once

#include "harem_sampler.h"

#include <array>
#include <memory>

namespace kiyori::anima {
// loader必须来自持有模型lease且已核验身份的owner；此层不选下载源或其他模型。
using HaremGraphLoader = std::function<std::shared_ptr<const std::vector<uint8_t>>(size_t graph)>;
class NeuronHaremBackend final : public HaremBackend {
public:
    // 显式给出源字节驻留限额，不隐式选择低内存/重载回退。限额不包含vendor句柄实际占用。
    NeuronHaremBackend(NeuronRuntime runtime, HaremGraphLoader loader, size_t sourceByteLimit);
    ~NeuronHaremBackend() override;
    void execute(size_t graph, const std::vector<NeuronInputBytes>& inputs, NeuronOutputBytes output) override;
private:
    NeuronRuntime runtime_;
    HaremGraphLoader loader_;
    size_t limit_, resident_ = 0;
    bool failed_ = false;
    std::array<std::unique_ptr<NeuronByteGraph>, 4> graphs_;
};
}  // namespace kiyori::anima
