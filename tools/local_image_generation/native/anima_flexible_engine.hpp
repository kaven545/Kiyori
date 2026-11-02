#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <functional>
#include <map>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

namespace kiyori::anima_qnn::flexible {

// 调度层只持有本请求的真实画布与缓冲。图装载、实际IO核对及RPC由原生适配器持有；
// 生产Pipeline和独立验证入口复用本调度；宿主调度检查不能代替手机实际图与采样验收。
struct Canvas {
  size_t width, height, latent_w, latent_h, grid_w, grid_h, tokens;
  Canvas(size_t w, size_t h) : width(w), height(h) {
    if (w < 8 || h < 8 || w > 2048 || h > 2048 || w % 8 || h % 8)
      throw std::runtime_error("ANIMA_FLEXIBLE_CANVAS_INVALID");
    latent_w = w / 8; latent_h = h / 8;
    grid_w = (w + 15) / 16; grid_h = (h + 15) / 16;
    tokens = grid_w * grid_h;
  }
};

inline void finite(const float *data, size_t count) {
  if (!data || !count) throw std::runtime_error("ANIMA_FLEXIBLE_BUFFER_INVALID");
  // 批内归约允许编译器向量化完整检查；仍拒绝每一个NaN/Inf，包括非整批尾部。
  size_t i = 0;
  for (; count - i >= 8; i += 8) {
    bool valid = true;
    for (size_t lane = 0; lane < 8; ++lane) valid &= std::isfinite(data[i + lane]);
    if (!valid) throw std::runtime_error("ANIMA_FLEXIBLE_NONFINITE");
  }
  for (; i < count; ++i)
    if (!std::isfinite(data[i])) throw std::runtime_error("ANIMA_FLEXIBLE_NONFINITE");
}

struct Input { const float *data; std::vector<size_t> shape; };
struct Output { float *data; std::vector<size_t> shape; };
using Inputs = std::map<std::string, Input>;
using Outputs = std::map<std::string, Output>;
using Checkpoint = std::function<void()>;

class Graph {
 public:
  virtual ~Graph() = default;
  // 适配器必须同时核对名称、维度、dtype与buffer字节数；不能只检查相同元素总数。
  virtual void execute(const Inputs &, const Outputs &) = 0;
  // true仅用于已在execute中逐个验证完整输出的适配器，调度层无需再扫同一块内存。
  virtual bool validatesOutputs() const { return false; }
};
using OpenGraph = std::function<std::unique_ptr<Graph>(const std::string &)>;
using Attention = std::function<void(const float *, const float *, const float *,
                                     size_t, size_t, size_t, size_t, float *)>;

inline std::string blockName(size_t block, const std::string &suffix) {
  if (block >= 28) throw std::runtime_error("ANIMA_FLEXIBLE_BLOCK_INVALID");
  return "b" + std::string(block < 10 ? "0" : "") + std::to_string(block) + "-" + suffix;
}

inline void patches(const Canvas &c, const float *latent, size_t begin, float *out) {
  std::fill(out, out + 512 * 68, 0.f);
  const size_t end = std::min(c.tokens, begin + 512), plane = c.latent_h * c.latent_w;
  for (size_t token = begin; token < end; ++token) {
    const size_t row = token / c.grid_w, col = token % c.grid_w;
    for (size_t channel = 0; channel < 16; ++channel)
      for (size_t dy = 0; dy < 2; ++dy) for (size_t dx = 0; dx < 2; ++dx)
        out[(token - begin) * 68 + channel * 4 + dy * 2 + dx] =
            latent[channel * plane + ((row * 2 + dy) % c.latent_h) * c.latent_w +
                   (col * 2 + dx) % c.latent_w];
  }
}

inline void rope(const Canvas &c, size_t begin, float *cosine, float *sine) {
  std::fill(cosine, cosine + 512 * 64, 1.f);
  std::fill(sine, sine + 512 * 64, 0.f);
  for (size_t token = begin; token < std::min(c.tokens, begin + 512); ++token)
    for (size_t axis = 0; axis < 2; ++axis) for (size_t i = 0; i < 21; ++i) {
      const double frequency = std::pow(10000. * std::pow(4., 42. / 40.), -(2. * i) / 42.);
      const double position = axis ? token % c.grid_w : token / c.grid_w;
      const double angle = position * frequency;
      const size_t index = (token - begin) * 64 + 22 + axis * 21 + i;
      cosine[index] = static_cast<float>(std::cos(angle));
      sine[index] = static_cast<float>(std::sin(angle));
    }
}

inline void unpatch(const Canvas &c, size_t begin, const float *prediction, float *latent) {
  const size_t plane = c.latent_w * c.latent_h;
  for (size_t token = begin; token < std::min(c.tokens, begin + 512); ++token) {
    const size_t row = token / c.grid_w, col = token % c.grid_w;
    for (size_t dy = 0; dy < 2; ++dy) for (size_t dx = 0; dx < 2; ++dx) {
      const size_t y = row * 2 + dy, x = col * 2 + dx;
      if (y >= c.latent_h || x >= c.latent_w) continue;
      for (size_t channel = 0; channel < 16; ++channel)
        latent[channel * plane + y * c.latent_w + x] =
            prediction[(token - begin) * 64 + (dy * 2 + dx) * 16 + channel];
    }
  }
}

// CFG分支的条件KV独立，但大图工作区按严格串行调用共享，避免两份峰值缓冲叠加。
struct DitWorkspace {
  std::vector<float> features = std::vector<float>(2048), embedding = std::vector<float>(2048),
      adaln = std::vector<float>(6144), hidden, attended;
  std::vector<float> tile = std::vector<float>(512 * 2048), patch = std::vector<float>(512 * 68),
      prediction = std::vector<float>(512 * 64);
  std::array<std::vector<float>, 9> mod;
  std::array<std::vector<float>, 3> qkv;
  std::array<std::vector<float>, 3> local_qkv{std::vector<float>(512 * 2048),
      std::vector<float>(512 * 2048), std::vector<float>(512 * 2048)};
};

class Dit {
 public:
  Dit(OpenGraph open, Attention attention, Checkpoint check, std::shared_ptr<DitWorkspace> workspace = {})
      : workspace_(workspace ? std::move(workspace) : std::make_shared<DitWorkspace>()),
        open_(std::move(open)), attention_(std::move(attention)), check_(std::move(check)) {}

  void prepareText(const float *context, size_t count) {
    if (prepared_ || count != 512 * 1024) throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_INVALID");
    finite(context, count);
    for (size_t block = 0; block < 28; ++block) {
      check_();
      text_[block][0].resize(16 * 512 * 128);
      text_[block][1].resize(16 * 512 * 128);
      auto graph = open_("aux-" + blockName(block, "text"));
      graph->execute({{"context", {context, {1, 512, 1024}}}},
          {{"text_key", {text_[block][0].data(), {1, 16, 512, 128}}},
           {"text_value", {text_[block][1].data(), {1, 16, 512, 128}}}});
      if (!graph->validatesOutputs()) {
        finite(text_[block][0].data(), text_[block][0].size());
        finite(text_[block][1].data(), text_[block][1].size());
      }
    }
    // Dit对象每请求新建，不能让不同提示词、模型或CFG分支错误复用文本KV。
    prepared_ = true;
  }

  void predict(const Canvas &c, const float *latent, size_t count, float timestamp, float *out) {
    if (!prepared_ || !out || count != 16 * c.latent_h * c.latent_w ||
        !std::isfinite(timestamp) || timestamp < 0 || timestamp > 1)
      throw std::runtime_error("ANIMA_FLEXIBLE_REQUEST_INVALID");
    finite(latent, count);
    check_();
    if (rope_width_ != c.width || rope_height_ != c.height) {
      const size_t capacity = ((c.tokens + 511) / 512) * 512 * 64;
      cosine_.resize(capacity); sine_.resize(capacity);
      for (size_t begin = 0; begin < c.tokens; begin += 512) {
        check_(); rope(c, begin, cosine_.data() + begin * 64, sine_.data() + begin * 64);
      }
      rope_width_ = c.width; rope_height_ = c.height;
    }
    auto &features = workspace_->features; auto &embedding = workspace_->embedding; auto &adaln = workspace_->adaln;
    for (size_t i = 0; i < 1024; ++i) {
      const double angle = timestamp * std::exp(-std::log(10000.) * i / 1024.);
      features[i] = static_cast<float>(std::cos(angle));
      features[i + 1024] = static_cast<float>(std::sin(angle));
    }
    {
      auto graph = open_("aux-time");
      graph->execute({{"time_features", {features.data(), {1, 1, 2048}}}},
          {{"embedding", {embedding.data(), {1, 1, 2048}}}, {"adaln", {adaln.data(), {1, 1, 6144}}}});
      if (!graph->validatesOutputs()) { finite(embedding.data(), embedding.size()); finite(adaln.data(), adaln.size()); }
    }
    const size_t full = c.tokens * 2048;
    auto &hidden = workspace_->hidden; auto &tile = workspace_->tile; auto &patch = workspace_->patch;
    hidden.resize(full);
    auto &qkv = workspace_->qkv; auto &local_qkv = workspace_->local_qkv;
    for (auto &value : qkv) value.resize(full);
    auto &attended = workspace_->attended; attended.resize(full);
    {
      auto graph = open_("aux-input");
      for (size_t begin = 0; begin < c.tokens; begin += 512) {
        check_(); patches(c, latent, begin, patch.data());
        graph->execute({{"patches", {patch.data(), {1, 512, 68}}}}, {{"out_hidden", {tile.data(), {1, 512, 2048}}}});
        if (!graph->validatesOutputs()) finite(tile.data(), tile.size());
        std::copy_n(tile.data(), std::min(size_t(512), c.tokens - begin) * 2048, hidden.data() + begin * 2048);
      }
    }
    for (size_t block = 0; block < 28; ++block) {
      check_();
      auto &mod = workspace_->mod;
      Outputs mod_outputs;
      static const char *mod_names[] = {"self_shift", "self_scale", "self_gate", "cross_shift", "cross_scale",
                                       "cross_gate", "mlp_shift", "mlp_scale", "mlp_gate"};
      for (size_t i = 0; i < mod.size(); ++i) {
        mod[i].resize(2048); mod_outputs[mod_names[i]] = {mod[i].data(), {1, 1, 2048}};
      }
      {
        auto graph = open_("aux-" + blockName(block, "modulation"));
        graph->execute({{"embedding", {embedding.data(), {1, 1, 2048}}}, {"adaln", {adaln.data(), {1, 1, 6144}}}}, mod_outputs);
        if (!graph->validatesOutputs()) for (const auto &value : mod) finite(value.data(), value.size());
      }
      {
        auto graph = open_(blockName(block, "qkv"));
        for (size_t begin = 0; begin < c.tokens; begin += 512) {
          check_(); const size_t valid = std::min(size_t(512), c.tokens - begin);
          std::fill(tile.begin(), tile.end(), 0.f);
          std::copy_n(hidden.data() + begin * 2048, valid * 2048, tile.data());
          graph->execute({{"hidden", {tile.data(), {1, 512, 2048}}}, {"shift", {mod[0].data(), {1, 1, 2048}}},
              {"scale", {mod[1].data(), {1, 1, 2048}}}, {"cosine", {cosine_.data() + begin * 64, {1, 512, 1, 64}}},
              {"sine", {sine_.data() + begin * 64, {1, 512, 1, 64}}}},
              {{"query", {local_qkv[0].data(), {1, 16, 512, 128}}},
               {"key", {local_qkv[1].data(), {1, 16, 512, 128}}},
               {"value", {local_qkv[2].data(), {1, 16, 512, 128}}}});
          for (size_t item = 0; item < 3; ++item) {
            if (!graph->validatesOutputs()) finite(local_qkv[item].data(), local_qkv[item].size());
            for (size_t head = 0; head < 16; ++head)
              std::copy_n(local_qkv[item].data() + head * 512 * 128, valid * 128,
                          qkv[item].data() + (head * c.tokens + begin) * 128);
          }
        }
      }
      check_(); attention_(qkv[0].data(), qkv[1].data(), qkv[2].data(), c.tokens, c.tokens, 16, 128, attended.data());
      finite(attended.data(), attended.size());
      {
        auto graph = open_(blockName(block, "post"));
        for (size_t begin = 0; begin < c.tokens; begin += 512) {
          check_(); const size_t valid = std::min(size_t(512), c.tokens - begin);
          std::fill(tile.begin(), tile.end(), 0.f);
          std::fill(local_qkv[0].begin(), local_qkv[0].end(), 0.f);
          std::copy_n(hidden.data() + begin * 2048, valid * 2048, tile.data());
          for (size_t head = 0; head < 16; ++head)
            std::copy_n(attended.data() + (head * c.tokens + begin) * 128, valid * 128,
                        local_qkv[0].data() + head * 512 * 128);
          Inputs inputs = {{"hidden", {tile.data(), {1, 512, 2048}}},
              {"self_attention", {local_qkv[0].data(), {1, 16, 512, 128}}},
              {"text_key", {text_[block][0].data(), {1, 16, 512, 128}}},
              {"text_value", {text_[block][1].data(), {1, 16, 512, 128}}}};
          for (size_t i = 2; i < 9; ++i) inputs[mod_names[i]] = {mod[i].data(), {1, 1, 2048}};
          graph->execute(inputs, {{"out_hidden", {local_qkv[1].data(), {1, 512, 2048}}}});
          if (!graph->validatesOutputs()) finite(local_qkv[1].data(), local_qkv[1].size());
          std::copy_n(local_qkv[1].data(), valid * 2048, hidden.data() + begin * 2048);
        }
      }
    }
    auto graph = open_("aux-finish");
    auto &prediction = workspace_->prediction;
    for (size_t begin = 0; begin < c.tokens; begin += 512) {
      check_(); const size_t valid = std::min(size_t(512), c.tokens - begin);
      std::fill(tile.begin(), tile.end(), 0.f);
      std::copy_n(hidden.data() + begin * 2048, valid * 2048, tile.data());
      graph->execute({{"hidden", {tile.data(), {1, 512, 2048}}}, {"embedding", {embedding.data(), {1, 1, 2048}}},
                      {"adaln", {adaln.data(), {1, 1, 6144}}}},
                     {{"prediction_patches", {prediction.data(), {1, 512, 64}}}});
      if (!graph->validatesOutputs()) finite(prediction.data(), prediction.size());
      unpatch(c, begin, prediction.data(), out);
    }
    finite(out, count);
  }

 private:
  // 全部输出在使用前完整写入；去噪结束释放，VAE不会与工作区同时驻留。
  std::shared_ptr<DitWorkspace> workspace_;
  OpenGraph open_;
  Attention attention_;
  Checkpoint check_;
  bool prepared_ = false;
  size_t rope_width_ = 0, rope_height_ = 0;
  std::vector<float> cosine_, sine_;
  std::array<std::array<std::vector<float>, 2>, 28> text_;
};
}  // namespace kiyori::anima_qnn::flexible
