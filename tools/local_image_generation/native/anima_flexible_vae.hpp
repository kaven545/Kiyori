#pragma once

#include "anima_flexible_engine.hpp"
#include <limits>

namespace kiyori::anima_qnn::flexible {

// 候选FP16工作区调度；尚未完成整条VAE手机数值与资源验收。
// 最高分辨率96通道特征每份768MiB，双缓冲约1.5GiB，禁止使用两份完整FP32扩张特征。
struct Feature {
  size_t channels, height, width;
  std::vector<_Float16> values;
  Feature(size_t c, size_t h, size_t w) : channels(c), height(h), width(w) {
    if (!c || c > 1152 || !h || !w || h > 2048 || w > 2048 || c * h * w > 512 * 1024 * 1024)
      throw std::runtime_error("ANIMA_FLEXIBLE_VAE_BUFFER_INVALID");
    values.resize(c * h * w);
  }
  float at(size_t channel, size_t y, size_t x) const {
    return static_cast<float>(values[(channel * height + y) * width + x]);
  }
  void put(size_t channel, size_t y, size_t x, float value) {
    const _Float16 rounded = static_cast<_Float16>(value);
    if (!std::isfinite(static_cast<float>(rounded))) throw std::runtime_error("ANIMA_FLEXIBLE_VAE_NONFINITE");
    values[(channel * height + y) * width + x] = rounded;
  }
};

class Vae {
 public:
  Vae(OpenGraph open, Attention attention, Checkpoint check)
      : open_(std::move(open)), attention_(std::move(attention)), check_(std::move(check)) {}

  void decode(const Canvas &canvas, const float *latent, size_t count, float *out) {
    if (count != 16 * canvas.latent_h * canvas.latent_w || !out)
      throw std::runtime_error("ANIMA_FLEXIBLE_VAE_INPUT_INVALID");
    finite(latent, count); check_();
    Feature feature(16, canvas.latent_h, canvas.latent_w);
    for (size_t index = 0; index < count; ++index) {
      feature.values[index] = static_cast<_Float16>(latent[index]);
      if (!std::isfinite(static_cast<float>(feature.values[index])))
        throw std::runtime_error("ANIMA_FLEXIBLE_VAE_NONFINITE");
    }
    feature = local(feature, "vae-00-stem", 384, 1, 1);
    feature = local(feature, "vae-01-residual", 384, 2, 1);
    feature = global(feature);
    feature = local(feature, "vae-04-residual", 384, 2, 1);
    for (size_t index = 0; index < 15; ++index) {
      const bool up = index == 3 || index == 7 || index == 11;
      const size_t channels = index < 3 ? 384 : index == 3 ? 192 : index < 7 ? 384 : index < 11 ? 192 : 96;
      const size_t stage = 5 + index;
      const std::string name = "vae-" + std::string(stage < 10 ? "0" : "") + std::to_string(stage) + (up ? "-upsample" : "-residual");
      feature = local(feature, name, channels, up ? 1 : 2, up ? 2 : 1);
    }
    feature = local(feature, "vae-20-head", 3, 1, 1);
    if (feature.height != canvas.height || feature.width != canvas.width || feature.channels != 3)
      throw std::runtime_error("ANIMA_FLEXIBLE_VAE_OUTPUT_SHAPE_INVALID");
    check_();
    for (size_t index = 0; index < feature.values.size(); ++index) out[index] = static_cast<float>(feature.values[index]);
    finite(out, 3 * canvas.height * canvas.width);
  }

 private:
  static void gather(const Feature &feature, size_t y, size_t x, size_t halo,
                     std::vector<float> &input, std::vector<float> &mask) {
    const size_t side = 32 + 2 * halo;
    std::fill(input.begin(), input.end(), 0.f); std::fill(mask.begin(), mask.end(), 0.f);
    const size_t y0 = y > halo ? y - halo : 0, x0 = x > halo ? x - halo : 0;
    const size_t y1 = std::min(feature.height, y + 32 + halo), x1 = std::min(feature.width, x + 32 + halo);
    for (size_t iy = y0; iy < y1; ++iy) for (size_t ix = x0; ix < x1; ++ix)
      mask[(iy + halo - y) * side + ix + halo - x] = 1.f;
    for (size_t channel = 0; channel < feature.channels; ++channel)
      for (size_t iy = y0; iy < y1; ++iy) for (size_t ix = x0; ix < x1; ++ix)
        input[(channel * side + iy + halo - y) * side + ix + halo - x] = feature.at(channel, iy, ix);
  }
  Feature local(const Feature &source, const std::string &name, size_t channels, size_t halo, size_t scale) {
    check_();
    const size_t side = 32 + 2 * halo, output_side = side * scale;
    Feature result(channels, source.height * scale, source.width * scale);
    std::vector<float> input(source.channels * side * side), mask(side * side), output(channels * output_side * output_side);
    auto graph = open_(name);
    for (size_t y = 0; y < source.height; y += 32) for (size_t x = 0; x < source.width; x += 32) {
      check_(); gather(source, y, x, halo, input, mask);
      graph->execute({{"feature", {input.data(), {1, source.channels, side, side}}},
                      {"valid_mask", {mask.data(), {1, 1, side, side}}}},
                     {{"out_feature", {output.data(), {1, channels, output_side, output_side}}}});
      finite(output.data(), output.size());
      const size_t height = std::min(size_t(32), source.height - y) * scale;
      const size_t width = std::min(size_t(32), source.width - x) * scale;
      for (size_t channel = 0; channel < channels; ++channel)
        for (size_t iy = 0; iy < height; ++iy) for (size_t ix = 0; ix < width; ++ix)
          result.put(channel, y * scale + iy, x * scale + ix,
                     output[(channel * output_side + iy + halo * scale) * output_side + ix + halo * scale]);
    }
    return result;
  }
  Feature global(const Feature &source) {
    if (source.channels != 384) throw std::runtime_error("ANIMA_FLEXIBLE_VAE_ATTENTION_SHAPE_INVALID");
    check_();
    const size_t count = source.height * source.width;
    std::vector<float> attended(count * 384);
    {
      std::array<std::vector<float>, 3> qkv;
      for (auto &value : qkv) value.resize(count * 384);
      std::vector<float> input(384 * 32 * 32), mask(32 * 32), output(1152 * 32 * 32);
      {
        auto graph = open_("vae-02-attention_qkv");
        for (size_t y = 0; y < source.height; y += 32) for (size_t x = 0; x < source.width; x += 32) {
          check_(); gather(source, y, x, 0, input, mask);
          graph->execute({{"feature", {input.data(), {1, 384, 32, 32}}}, {"valid_mask", {mask.data(), {1, 1, 32, 32}}}},
                         {{"out_feature", {output.data(), {1, 1152, 32, 32}}}});
          finite(output.data(), output.size());
          for (size_t item = 0; item < 3; ++item) for (size_t channel = 0; channel < 384; ++channel)
            for (size_t iy = 0; iy < std::min(size_t(32), source.height - y); ++iy)
              for (size_t ix = 0; ix < std::min(size_t(32), source.width - x); ++ix)
                qkv[item][((y + iy) * source.width + x + ix) * 384 + channel] =
                    output[((item * 384 + channel) * 32 + iy) * 32 + ix];
        }
      }
      check_(); attention_(qkv[0].data(), qkv[1].data(), qkv[2].data(), count, count, 1, 384, attended.data());
      finite(attended.data(), attended.size());
    }
    Feature result(384, source.height, source.width);
    auto graph = open_("vae-03-attention_post");
    std::vector<float> input(768 * 32 * 32), mask(32 * 32), output(384 * 32 * 32);
    for (size_t y = 0; y < source.height; y += 32) for (size_t x = 0; x < source.width; x += 32) {
      check_(); std::fill(input.begin(), input.end(), 0.f); std::fill(mask.begin(), mask.end(), 0.f);
      const size_t height = std::min(size_t(32), source.height - y), width = std::min(size_t(32), source.width - x);
      for (size_t iy = 0; iy < height; ++iy) for (size_t ix = 0; ix < width; ++ix) mask[iy * 32 + ix] = 1.f;
      for (size_t channel = 0; channel < 384; ++channel)
        for (size_t iy = 0; iy < height; ++iy) for (size_t ix = 0; ix < width; ++ix) {
          input[(channel * 32 + iy) * 32 + ix] = attended[((y + iy) * source.width + x + ix) * 384 + channel];
          input[((channel + 384) * 32 + iy) * 32 + ix] = source.at(channel, y + iy, x + ix);
        }
      graph->execute({{"feature", {input.data(), {1, 768, 32, 32}}}, {"valid_mask", {mask.data(), {1, 1, 32, 32}}}},
                     {{"out_feature", {output.data(), {1, 384, 32, 32}}}});
      finite(output.data(), output.size());
      for (size_t channel = 0; channel < 384; ++channel)
        for (size_t iy = 0; iy < height; ++iy) for (size_t ix = 0; ix < width; ++ix)
          result.put(channel, y + iy, x + ix, output[(channel * 32 + iy) * 32 + ix]);
    }
    return result;
  }
  OpenGraph open_;
  Attention attention_;
  Checkpoint check_;
};
}  // namespace kiyori::anima_qnn::flexible
