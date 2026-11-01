#include "anima_flexible_vae.hpp"
#include <iostream>

using namespace kiyori::anima_qnn::flexible;

static void require(bool value) { if (!value) throw std::runtime_error("VAE dispatch fixture mismatch"); }

class GeometryGraph final : public Graph {
 public:
  GeometryGraph(std::string name, size_t &active) : name_(std::move(name)), active_(active) {
    require(active_ == 0); ++active_;
  }
  ~GeometryGraph() override { --active_; }
  void execute(const Inputs &inputs, const Outputs &outputs) override {
    const auto &input = inputs.at("feature"); const auto &mask = inputs.at("valid_mask");
    const auto &output = outputs.at("out_feature");
    require(input.shape.size() == 4 && output.shape.size() == 4);
    const size_t side = input.shape[2], out_side = output.shape[2], channels = input.shape[1];
    require(side == input.shape[3] && out_side == output.shape[3] &&
            (out_side == side || out_side == 2 * side));
    const size_t scale = out_side / side;
    for (size_t c = 0; c < output.shape[1]; ++c) for (size_t y = 0; y < out_side; ++y)
      for (size_t x = 0; x < out_side; ++x) {
        const size_t position = (y / scale) * side + x / scale;
        float value = 0;
        if (name_ == "vae-02-attention_qkv") {
          if (c >= 768) value = input.data[((c - 768) % 384) * side * side + position];
        } else if (name_ == "vae-03-attention_post") {
          require(channels == 768);
          value = input.data[c * side * side + position] + input.data[(c + 384) * side * side + position];
        } else value = input.data[(c % channels) * side * side + position];
        output.data[(c * out_side + y) * out_side + x] = value * mask.data[position];
      }
  }
 private:
  std::string name_;
  size_t &active_;
};

int main() {
  for (auto [width, height] : std::vector<std::pair<size_t, size_t>>{{8, 8}, {8, 520}, {520, 8}, {312, 280}}) {
    Canvas c(width, height);
    const size_t plane = c.latent_w * c.latent_h;
    std::vector<float> latent(16 * plane), output(3 * width * height, -999.f);
    std::array<double, 16> mean{};
    for (size_t channel = 0; channel < 16; ++channel)
      for (size_t y = 0; y < c.latent_h; ++y) for (size_t x = 0; x < c.latent_w; ++x) {
        const float value = channel * .125f + (y % 7) * .03125f + (x % 5) * .015625f;
        latent[(channel * c.latent_h + y) * c.latent_w + x] = value;
        mean[channel] += value / static_cast<double>(plane);
      }
    size_t active = 0, attention_calls = 0;
    Vae decoder([&](const std::string &name) -> std::unique_ptr<Graph> {
      return std::make_unique<GeometryGraph>(name, active);
    }, [&](const float *q, const float *k, const float *v, size_t nq, size_t nk, size_t h, size_t d, float *out) {
      require(nq == plane && nk == plane && h == 1 && d == 384 && active == 0); ++attention_calls;
      for (size_t token = 0; token < plane; ++token) for (size_t channel = 0; channel < d; ++channel) {
        require(q[token * d + channel] == 0.f && k[token * d + channel] == 0.f);
        require(v[token * d + channel] == latent[(channel % 16) * plane + token]);
        out[token * d + channel] = static_cast<float>(mean[channel % 16]);
      }
    }, [] {});
    decoder.decode(c, latent.data(), latent.size(), output.data());
    require(active == 0 && attention_calls == 1);
    for (size_t channel = 0; channel < 3; ++channel) for (size_t y = 0; y < height; ++y)
      for (size_t x = 0; x < width; ++x) {
        const float value = latent[(channel * c.latent_h + y / 8) * c.latent_w + x / 8] + static_cast<float>(mean[channel]);
        const float expected = static_cast<float>(static_cast<_Float16>(value));
        require(output[(channel * height + y) * width + x] == expected);
      }
    std::cout << "VAE dispatch " << width << "x" << height << " full global positions " << plane << " passed\n";
  }
  // 每个可取消检查点都必须释放当前图；不能只有成功路径满足单context约束。
  Canvas small(8, 8);
  std::vector<float> latent(16), output(3 * 8 * 8);
  size_t checkpoints = 0;
  {
    size_t active = 0;
    Vae decoder([&](const std::string &name) -> std::unique_ptr<Graph> {
      return std::make_unique<GeometryGraph>(name, active);
    }, [](const float *, const float *, const float *, size_t nq, size_t, size_t, size_t d, float *out) {
      std::fill(out, out + nq * d, 0.f);
    }, [&] { ++checkpoints; });
    decoder.decode(small, latent.data(), latent.size(), output.data());
    require(active == 0);
  }
  for (size_t cancel = 1; cancel <= checkpoints; ++cancel) {
    size_t active = 0, seen = 0;
    bool cancelled = false;
    try {
      Vae decoder([&](const std::string &name) -> std::unique_ptr<Graph> {
        return std::make_unique<GeometryGraph>(name, active);
      }, [](const float *, const float *, const float *, size_t nq, size_t, size_t, size_t d, float *out) {
        std::fill(out, out + nq * d, 0.f);
      }, [&] { if (++seen == cancel) throw std::runtime_error("fixture cancellation"); });
      decoder.decode(small, latent.data(), latent.size(), output.data());
    } catch (const std::runtime_error &error) {
      cancelled = std::string(error.what()) == "fixture cancellation";
    }
    require(cancelled && active == 0 && seen == cancel);
  }
  Feature feature(1, 1, 1);
  for (float value : {std::numeric_limits<float>::infinity(), std::numeric_limits<float>::quiet_NaN(), 70000.f}) {
    bool rejected = false;
    try { feature.put(0, 0, 0, value); } catch (const std::runtime_error &) { rejected = true; }
    require(rejected);
  }
  std::cout << "VAE cancellation " << checkpoints << " checkpoints and nonfinite/FP16 overflow rejection passed\n";
}
