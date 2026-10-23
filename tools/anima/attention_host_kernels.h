#pragma once

#include <cstddef>
#include <vector>

namespace kiyori::anima {
enum class AttentionKind { Self, Cross };
// 官方 2B：16 heads、head dimension=128。原始 Q/K 为 token-major，输出为 head-major。
// RMSNorm 平方/统计保留宿主精度，防止允许 FP16 的 NPU 图在 square 阶段溢出。
// Self 的 RoPE 为每 token 64 对 cos/sin；Cross 不使用 RoPE，两个输入必须为空。
// 输出不得与任一输入或彼此别名；不拥有模型、图或任务状态。
void prepareAttentionQk(AttentionKind kind, size_t queryRows, size_t keyRows,
                        const std::vector<float>& query, const std::vector<float>& key,
                        const std::vector<float>& queryNorm, const std::vector<float>& keyNorm,
                        const std::vector<float>& cosine, const std::vector<float>& sine,
                        std::vector<float>& normalizedQuery, std::vector<float>& normalizedKey);
}  // namespace kiyori::anima
