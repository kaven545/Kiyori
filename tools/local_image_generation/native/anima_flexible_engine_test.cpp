#include "anima_flexible_engine.hpp"
#include <fstream>
#include <iostream>
#include <limits>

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

// 完整走过预测调度；不同CFG分支的文本标记不能被共享工作区覆盖。
struct WorkspaceGraph final : Graph {
  float branch;
  explicit WorkspaceGraph(float value) : branch(value) {}
  bool validatesOutputs() const override { return branch < 0; }
  void execute(const Inputs &inputs, const Outputs &outputs) override {
    for (const auto &[name, input] : inputs) {
      size_t count = 1;
      for (auto dimension : input.shape) count *= dimension;
      finite(input.data, count);
      if (name == "text_key" || name == "text_value")
        require(std::all_of(input.data, input.data + count, [&](float x) { return x == branch; }));
    }
    for (const auto &[name, output] : outputs) {
      size_t count = 1;
      for (auto dimension : output.shape) count *= dimension;
      std::fill_n(output.data, count, branch);
      if (validatesOutputs()) finite(output.data, count);
    }
  }
};

static void workspaceReuse() {
  auto workspace = std::make_shared<DitWorkspace>();
  bool cancel = false;
  auto checkpoint = [&] { if (cancel) throw std::runtime_error("cancelled"); };
  auto attention = [](const float *q, const float *k, const float *v, size_t nq, size_t nk,
                      size_t heads, size_t dim, float *output) {
    finite(q, nq * heads * dim); finite(k, nk * heads * dim); finite(v, nk * heads * dim);
    std::fill_n(output, nq * heads * dim, .25f);
  };
  Dit positive([](const std::string &) { return std::make_unique<WorkspaceGraph>(.5f); }, attention, checkpoint, workspace);
  Dit negative([](const std::string &) { return std::make_unique<WorkspaceGraph>(-.5f); }, attention, checkpoint, workspace);
  std::vector<float> context(512 * 1024, .125f);
  positive.prepareText(context.data(), context.size());
  negative.prepareText(context.data(), context.size());
  const Canvas canvas(24, 40); // 不足整图块且latent有奇数边，验证尾部完整覆盖。
  std::vector<float> latent(16 * canvas.latent_w * canvas.latent_h, .25f), output(latent.size());
  positive.predict(canvas, latent.data(), latent.size(), .8f, output.data());
  require(std::all_of(output.begin(), output.end(), [](float x) { return x == .5f; }));
  const auto hidden = workspace->hidden.data(), q = workspace->qkv[0].data(), attended = workspace->attended.data();
  auto poison = [](std::vector<float> &values) {
    std::fill(values.begin(), values.end(), std::numeric_limits<float>::quiet_NaN());
  };
  poison(workspace->features); poison(workspace->embedding); poison(workspace->adaln);
  poison(workspace->hidden); poison(workspace->attended); poison(workspace->tile);
  poison(workspace->patch); poison(workspace->prediction);
  for (auto &value : workspace->qkv) poison(value);
  for (auto &value : workspace->local_qkv) poison(value);
  for (auto &value : workspace->mod) poison(value);
  negative.predict(canvas, latent.data(), latent.size(), .6f, output.data());
  require(std::all_of(output.begin(), output.end(), [](float x) { return x == -.5f; }));
  positive.predict(canvas, latent.data(), latent.size(), .4f, output.data());
  require(std::all_of(output.begin(), output.end(), [](float x) { return x == .5f; }));
  require(hidden == workspace->hidden.data() && q == workspace->qkv[0].data() && attended == workspace->attended.data());
  cancel = true;
  bool cancelled = false;
  try { positive.predict(canvas, latent.data(), latent.size(), .2f, output.data()); }
  catch (const std::runtime_error &error) { cancelled = std::string(error.what()) == "cancelled"; }
  require(cancelled);
  std::cout << "shared_workspace_reuse_overwrite_cfg_and_cancellation_passed\n";
}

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
  if (c.width == 8 && c.height == 8) workspaceReuse();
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
