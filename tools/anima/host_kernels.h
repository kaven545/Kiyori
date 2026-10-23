#pragma once

#include <cstddef>
#include <vector>

namespace kiyori::anima {
// 无 bias 的行主序 FC、SiLU 与 LayerNorm；供块调制和 DiT 外层共同使用。
void linearFp32(size_t rows, size_t inputDimension, size_t outputDimension,
                const std::vector<float>& input, const std::vector<float>& weight,
                std::vector<float>& output);
void siluFp32(const std::vector<float>& input, std::vector<float>& output);
void layerNormFp32(size_t rows, size_t dimension, const std::vector<float>& input,
                   std::vector<float>& output);
// 固定混合执行方案的 CPU 数据层。输入/输出保留 FP32；LayerNorm 统计用 double
// 累加减轻大残差的消减误差。不得启用 fast-math 或把 residual 降成 FP16。
// 输出 vector 不得与输入 alias；调用方可复用容量，核心不拥有模型或任务状态。
void prepareBranch(size_t rows, size_t dimension, size_t hidden,
                   const std::vector<float>& residual, const std::vector<float>& embedding,
                   const std::vector<float>& sharedAdaln, const std::vector<float>& firstWeight,
                   const std::vector<float>& secondWeight, std::vector<float>& modulation,
                   std::vector<float>& normalized);

void finishBranch(size_t rows, size_t dimension, const std::vector<float>& residual,
                  const std::vector<float>& branch, const std::vector<float>& gate,
                  std::vector<float>& output);
}  // namespace kiyori::anima
