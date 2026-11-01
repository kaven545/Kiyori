#pragma once

#include "anima_flexible_engine.hpp"
#include <cstdint>
#include <cstring>

namespace kiyori::anima_qnn::flexible {

// 文件映射由调用方持有；这里只借用锁定来源的BF16 embedding，不分配完整FP32词表。
struct Bf16Embedding {
  const uint16_t *data;
  size_t tokens, elements;
  float at(size_t token, size_t channel) const {
    const uint32_t bits = static_cast<uint32_t>(data[token * 1024 + channel]) << 16;
    float value;
    std::memcpy(&value, &bits, sizeof(value));
    if (!std::isfinite(value)) throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_EMBEDDING_NONFINITE");
    return value;
  }
};

class Text {
 public:
  Text(OpenGraph open, Checkpoint check, Bf16Embedding qwen, Bf16Embedding adapter)
      : open_(std::move(open)), check_(std::move(check)), qwen_(qwen), adapter_(adapter) {
    if (!qwen.data || qwen.tokens != 151936 || qwen.elements != 151936 * 1024 ||
        !adapter.data || adapter.tokens != 32128 || adapter.elements != 32128 * 1024)
      throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_EMBEDDING_INVALID");
  }

  std::vector<float> encode(const std::vector<uint32_t> &qwen_ids, const std::vector<uint32_t> &target_ids,
                            const std::vector<float> &target_weights) {
    validateIds(qwen_ids, qwen_.tokens); validateIds(target_ids, adapter_.tokens);
    if (target_weights.size() != target_ids.size())
      throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_WEIGHTS_INVALID");
    finite(target_weights.data(), target_weights.size()); check_();
    std::vector<float> source(512 * 1024), next(512 * 1024);
    auto hidden = embed(qwen_, qwen_ids);
    auto source_mask = mask(qwen_ids.size());
    auto target_mask = mask(target_ids.size());
    for (size_t index = 0; index < 28; ++index) {
      check_();
      {
        auto graph = open_("text-qwen-" + twoDigits(index));
        graph->execute({{"hidden", {hidden.data(), {1, 512, 1024}}},
                        {"valid_keys", {source_mask.data(), {1, 1, 1, 512}}}},
                       {{"out_hidden", {next.data(), {1, 512, 1024}}}});
        finite(next.data(), next.size());
      }
      hidden.swap(next);
    }
    check_();
    {
      auto graph = open_("text-qwen-final");
      graph->execute({{"hidden", {hidden.data(), {1, 512, 1024}}}},
                     {{"source", {source.data(), {1, 512, 1024}}}});
      finite(source.data(), source.size());
    }
    hidden = embed(adapter_, target_ids);
    for (size_t index = 0; index < 6; ++index) {
      check_();
      {
        auto graph = open_("text-adapter-" + twoDigits(index));
        graph->execute({{"hidden", {hidden.data(), {1, 512, 1024}}}, {"source", {source.data(), {1, 512, 1024}}},
                        {"valid_source", {source_mask.data(), {1, 1, 1, 512}}},
                        {"valid_target", {target_mask.data(), {1, 1, 1, 512}}}},
                       {{"out_hidden", {next.data(), {1, 512, 1024}}}});
        finite(next.data(), next.size());
      }
      hidden.swap(next);
    }
    check_();
    {
      auto graph = open_("text-adapter-final");
      graph->execute({{"hidden", {hidden.data(), {1, 512, 1024}}},
                      {"valid_target", {target_mask.data(), {1, 1, 1, 512}}}},
                     {{"context", {next.data(), {1, 512, 1024}}}});
      finite(next.data(), next.size());
    }
    // 与上游一致，权重作用于adapter输出；不能再次乘到Qwen输入，也不能让pad位置进入条件。
    for (size_t position = 0; position < 512; ++position) {
      check_();
      for (size_t channel = 0; channel < 1024; ++channel) {
        auto &value = next[position * 1024 + channel];
        if (position < target_ids.size()) value *= target_weights[position];
        else value = 0.f;
      }
    }
    finite(next.data(), next.size());
    return next;
  }

 private:
  static std::string twoDigits(size_t index) {
    return std::string(index < 10 ? "0" : "") + std::to_string(index);
  }
  static void validateIds(const std::vector<uint32_t> &ids, size_t vocabulary) {
    if (ids.empty() || ids.size() > 512 || std::any_of(ids.begin(), ids.end(),
                                                   [&](uint32_t id) { return id >= vocabulary; }))
      throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_IDS_INVALID");
  }
  static std::vector<float> embed(const Bf16Embedding &table, const std::vector<uint32_t> &ids) {
    std::vector<float> values(512 * 1024);
    for (size_t position = 0; position < ids.size(); ++position)
      for (size_t channel = 0; channel < 1024; ++channel)
        values[position * 1024 + channel] = table.at(ids[position], channel) / 128.f;
    return values;
  }
  static std::vector<float> mask(size_t count) {
    std::vector<float> values(512);
    std::fill_n(values.begin(), count, 1.f);
    return values;
  }
  OpenGraph open_;
  Checkpoint check_;
  Bf16Embedding qwen_, adapter_;
};
}  // namespace kiyori::anima_qnn::flexible
