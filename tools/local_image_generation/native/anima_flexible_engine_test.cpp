#include "anima_flexible_engine.hpp"
#include <fstream>
#include <iostream>

using namespace kiyori::anima_qnn::flexible;

static void require(bool value) { if (!value) throw std::runtime_error("fixture mismatch"); }
static std::vector<float> read(const std::string &path, size_t count) {
  std::ifstream input(path, std::ios::binary);
  std::vector<float> values(count);
  require(bool(input.read(reinterpret_cast<char *>(values.data()), count * 4)));
  require(input.peek() == std::ifstream::traits_type::eof());
  return values;
}

struct LifetimeGraph final : Graph {
  size_t &closed;
  explicit LifetimeGraph(size_t &value) : closed(value) {}
  ~LifetimeGraph() override { ++closed; }
  void execute(const Inputs &, const Outputs &outputs) override {
    for (const auto &[name, output] : outputs) {
      size_t count = 1;
      for (auto dimension : output.shape) count *= dimension;
      std::fill_n(output.data, count, 0.f);
    }
  }
};

int main(int argc, char **argv) {
  if (argc != 4) return 2;
  const Canvas c(std::stoul(argv[1]), std::stoul(argv[2]));
  const std::string root = argv[3];
  const size_t plane = c.latent_w * c.latent_h;
  auto latent = read(root + "-latent.raw", plane * 16);
  auto expected_patches = read(root + "-patches.raw", c.tokens * 68);
  auto expected_cos = read(root + "-cos.raw", c.tokens * 64);
  auto expected_sin = read(root + "-sin.raw", c.tokens * 64);
  auto prediction = read(root + "-prediction.raw", c.tokens * 64);
  auto expected_output = read(root + "-output.raw", plane * 16);
  std::vector<float> patch(512 * 68), cos(512 * 64), sin(512 * 64), out(plane * 16, -999.f);
  float max_rope_error = 0;
  for (size_t begin = 0; begin < c.tokens; begin += 512) {
    const size_t valid = std::min(size_t(512), c.tokens - begin);
    patches(c, latent.data(), begin, patch.data());
    rope(c, begin, cos.data(), sin.data());
    require(std::equal(patch.begin(), patch.begin() + valid * 68, expected_patches.begin() + begin * 68));
    require(std::all_of(patch.begin() + valid * 68, patch.end(), [](float x) { return x == 0.f; }));
    for (size_t i = 0; i < valid * 64; ++i) {
      max_rope_error = std::max(max_rope_error, std::abs(cos[i] - expected_cos[begin * 64 + i]));
      max_rope_error = std::max(max_rope_error, std::abs(sin[i] - expected_sin[begin * 64 + i]));
    }
    require(std::all_of(cos.begin() + valid * 64, cos.end(), [](float x) { return x == 1.f; }));
    require(std::all_of(sin.begin() + valid * 64, sin.end(), [](float x) { return x == 0.f; }));
    unpatch(c, begin, prediction.data() + begin * 64, out.data());
  }
  require(max_rope_error < 2e-5f);
  require(out == expected_output);
  size_t opened = 0, closed = 0, checks = 0;
  {
    Dit dit([&](const std::string &) -> std::unique_ptr<Graph> {
      ++opened; return std::make_unique<LifetimeGraph>(closed);
    }, [](const float *, const float *, const float *, size_t, size_t, size_t, size_t, float *) {
      throw std::runtime_error("unexpected attention");
    }, [&] { if (++checks == 4) throw std::runtime_error("cancelled"); });
    std::vector<float> context(512 * 1024);
    bool cancelled = false;
    try { dit.prepareText(context.data(), context.size()); }
    catch (const std::runtime_error &error) { cancelled = std::string(error.what()) == "cancelled"; }
    require(cancelled && opened == 3 && closed == opened);
  }
  for (const auto &size : std::vector<std::pair<size_t, size_t>>{{0, 8}, {8, 0}, {7, 2048}, {1081, 1920}, {2056, 8}}) {
    bool rejected = false;
    try { Canvas invalid(size.first, size.second); }
    catch (const std::runtime_error &error) { rejected = std::string(error.what()) == "ANIMA_FLEXIBLE_CANVAS_INVALID"; }
    require(rejected);
  }
  std::cout << "canvas " << c.width << "x" << c.height << " tokens " << c.tokens
            << " independent_geometry_passed rope_max_abs " << max_rope_error << " cancellation_lifetime_passed\n";
}
