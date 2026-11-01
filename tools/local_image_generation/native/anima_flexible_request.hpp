#pragma once

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <stdexcept>
#include <string>
#include <vector>
#include "anima_flexible_engine.hpp"

namespace kiyori::anima_qnn::flexible {
// 文本前处理由既有Rust双分词器持有；原生只核对并执行同一请求的实际ID与末端权重。
struct TextTokens {
  std::vector<uint32_t> qwen, target;
  std::vector<float> weights;
  std::string cacheKey(const std::string &prompt) const {
    // HTTP边界传入实际token，缓存必须绑定ID和末端权重，不能仅凭显示提示词命中另一条件。
    // 长度前缀及固定小端位模式避免列表分界、浮点打印精度或宿主字节序产生碰撞。
    std::string result = "kiyori.anima.flexible.v1";
    auto word = [&](uint32_t value) { for (unsigned shift = 0; shift < 32; shift += 8) result.push_back(static_cast<char>((value >> shift) & 255)); };
    if (prompt.size() > UINT32_MAX) throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_TOKENS_INVALID");
    word(static_cast<uint32_t>(prompt.size())); result += prompt;
    word(static_cast<uint32_t>(qwen.size())); for (auto id : qwen) word(id);
    word(static_cast<uint32_t>(target.size())); for (auto id : target) word(id);
    word(static_cast<uint32_t>(weights.size()));
    for (float value : weights) { uint32_t bits; std::memcpy(&bits, &value, sizeof(bits)); word(bits); }
    return result;
  }
  void validate(bool empty_condition) const {
    const bool singleton_pad = qwen.size() == 1 && qwen[0] == 151643;
    if (qwen.empty() || qwen.size() > 512 || target.empty() || target.size() > 512 ||
        weights.size() != target.size() || target.back() != 1 || weights.back() != 1.f ||
        (empty_condition != singleton_pad) || (empty_condition && target.size() != 1) ||
        std::any_of(qwen.begin(), qwen.end(), [&](uint32_t id) { return id >= 151936 || (id == 151643 && !empty_condition); }) ||
        std::any_of(target.begin(), target.end(), [](uint32_t id) { return id >= 32128; }) ||
        std::any_of(weights.begin(), weights.end(), [](float weight) { return !std::isfinite(weight); }))
      throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_TOKENS_INVALID");
  }
};
}  // namespace kiyori::anima_qnn::flexible
