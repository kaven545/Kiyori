#pragma once

#include "dit_host_kernels.h"

#include <array>
#include <atomic>
#include <functional>
#include <memory>
#include <optional>
#include <vector>

namespace kiyori::anima {
enum class Branch { SelfAttention = 0, CrossAttention = 1, Mlp = 2 };
struct BranchWeights {
    std::vector<float> first, second;
};
struct BranchInputs {
    size_t rows;
    const std::vector<float>& normalized;
    const std::vector<float>& context;
    const std::vector<float>& cosine;
    const std::vector<float>& sine;
};

// 一层的权重和三个已恢复分支共用一个 lease。析构完成后才打开下一层；
// Android 后端负责设备选择、图恢复和释放，核心不接管模型库或任务持久状态。
class BlockSession {
public:
    virtual ~BlockSession() = default;
    virtual const std::array<BranchWeights, 3>& hostWeights() const = 0;
    // 同步调用：返回前设备已停止访问借入的输入和输出；不得保留这些引用。
    // 失败抛出异常，禁止改用其他执行设备。取消不会中断仍在运行的驱动调用。
    virtual void execute(Branch branch, const BranchInputs& inputs, std::vector<float>& output) = 0;
};
class BlockBackend {
public:
    virtual ~BlockBackend() = default;
    // 同一后端实例仅允许串行使用；调用方冻结输入并保证其生命周期覆盖整个调用。
    virtual std::unique_ptr<BlockSession> open(size_t block) = 0;
};
struct EngineProgress {
    size_t step, steps, block;
    Branch branch;
};
using ProgressObserver = std::function<void(const EngineProgress&)>;

// 空 optional 仅表示在同步边界观察到取消；异常不转成取消/成功。
std::optional<std::vector<float>> predictDit(
    size_t height, size_t width, float sigma, const std::vector<float>& latent,
    const std::vector<float>& context, const DitOuterWeights& outer,
    BlockBackend& backend, const std::atomic_bool& cancel,
    size_t step, size_t steps, const ProgressObserver& progress = {});

struct FlowResult {
    bool completed = false;
    size_t completedSteps = 0;
    // 取消时不发布部分 latent；只有完整成功才提供给 VAE/保存阶段。
    std::vector<float> modelLatent, vaeLatent;
};
// 固定 8/12 步、CFG=1、shift=3；noise 由上层冻结的 RNG 提供。
FlowResult sampleFlow(size_t height, size_t width, size_t steps,
                      const std::vector<float>& noise, const std::vector<float>& context,
                      const DitOuterWeights& outer, BlockBackend& backend,
                      const std::atomic_bool& cancel, const ProgressObserver& progress = {});
}  // namespace kiyori::anima
