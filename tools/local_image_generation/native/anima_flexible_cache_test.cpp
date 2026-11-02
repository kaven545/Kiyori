#include "anima_flexible_cache.hpp"
#include <cassert>
#include <iostream>

using namespace kiyori::anima_qnn::flexible;

struct Probe final : Graph {
  explicit Probe(int &live) : live(live) { ++live; }
  ~Probe() override { --live; }
  void execute(const Inputs &inputs, const Outputs &outputs) override {
    const auto &input = inputs.at("x"); const auto &output = outputs.at("y");
    assert(input.shape == output.shape);
    for (size_t i = 0; i < input.shape[0]; ++i) output.data[i] = input.data[i] * 2.f + 1.f;
  }
  int &live;
};

int main() {
  int live = 0, opens = 0, admissions = 0; uint64_t hits = 0;
  bool fail_open = false, fail_admission = false;
  auto loader = [&](const std::string &) -> std::unique_ptr<Graph> {
    ++opens; if (fail_open) throw std::runtime_error("load"); return std::make_unique<Probe>(live);
  };
  auto admit = [&](uint64_t) { ++admissions; if (fail_admission) throw std::runtime_error("memory"); };
  PhaseGraphCache cache(loader, [](const std::string &) { return 10; }, admit,
      [&](uint64_t bytes) { hits += bytes; }, 310, false);
  float input[]{1.f, -2.f, 3.25f}, output[3]{};
  for (int step = 0; step < 6; ++step) {
    for (size_t block = 0; block < 28; ++block) {
      auto graph = cache.open("aux-" + blockName(block, "modulation"));
      graph->execute({{"x", {input, {3}}}}, {{"y", {output, {3}}}});
      assert(output[0] == 3.f && output[1] == -3.f && output[2] == 7.5f);
      cache.open(blockName(block, "qkv")); cache.open(blockName(block, "post"));
    }
    for (const auto &name : {"aux-time", "aux-input", "aux-finish"}) cache.open(name);
  }
  assert(cache.size() == 31 && cache.bytes() == 310 && live == 31);
  assert(opens == 31 + 56 * 6 && hits == 31 * 10 * 5 && admissions == 31);
  // 文本和VAE只用一次，不能挤走已经复用的辅助图。
  for (const auto &name : {"text-qwen-00", "aux-b00-text", "vae-tail"}) cache.open(name);
  assert(cache.size() == 31);
  auto borrowed = cache.open("aux-time"); cache.clear();
  assert(live == 1 && cache.bytes() == 0); borrowed.reset(); assert(live == 0);
  for (int failure = 0; failure < 2; ++failure) {
    fail_open = failure == 0; fail_admission = failure == 1;
    bool failed = false;
    try { cache.open("aux-time"); } catch (const std::runtime_error &) { failed = true; }
    assert(failed && cache.size() == 0 && cache.bytes() == 0 && live == 0);
  }
  fail_open = fail_admission = false;
  PhaseGraphCache too_small(loader, [](const std::string &) { return 20; }, admit, [](uint64_t) {}, 10, true);
  bool rejected = false;
  try { too_small.open("b00-qkv"); } catch (const std::runtime_error &) { rejected = true; }
  assert(rejected && too_small.bytes() == 0);
  PhaseGraphCache large(loader, [](const std::string &) { return 10; }, admit, [](uint64_t) {}, 1000, true);
  for (int step = 0; step < 2; ++step) for (size_t block = 0; block < 28; ++block) {
    large.open(blockName(block, "qkv")); large.open(blockName(block, "post"));
  }
  assert(large.size() == 56 && live == 56); large.clear(); assert(live == 0);
  PhaseGraphCache disabled(loader, [](const std::string &) -> uint64_t { assert(false); return 0; }, admit, [](uint64_t) {}, 0, false);
  disabled.open("aux-time"); assert(disabled.size() == 0 && live == 0);
  std::cout << "phase graph cache: six-step reuse, exact outputs, lifetime, budget and failure tests passed\n";
}
