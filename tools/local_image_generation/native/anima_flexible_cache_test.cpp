#include "anima_flexible_cache.hpp"
#include <cassert>
#include <iostream>
#include <limits>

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
  auto admit = [&](uint64_t) { ++admissions; if (fail_admission) throw std::runtime_error("memory"); return true; };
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
  assert(phaseCacheBudget(0) == 0 && phaseCacheBudget(1ULL << 30) == 0);
  assert(phaseCacheBudget(3ULL << 30) == 1ULL << 30);
  assert(phaseCacheBudget(32ULL << 30) == 4ULL << 30);
  int checks = 0; bool pressure = true;
  PhaseGraphCache bounded(loader, [](const std::string &) { return 10; },
      [&](uint64_t) { ++checks; return !pressure; }, [](uint64_t) {}, 20, true, true);
  bounded.open("b00-qkv"); // 余量不足的图确定为流式，不能下一步反复尝试改变集合。
  pressure = false;
  bounded.open("b01-qkv"); bounded.open("b01-post"); bounded.open("b02-qkv");
  const auto checks_after_first = checks;
  for (int step = 0; step < 5; ++step) {
    bounded.open("b00-qkv"); bounded.open("b01-qkv"); bounded.open("b01-post"); bounded.open("b02-qkv");
  }
  assert(checks == checks_after_first && bounded.size() == 2 && bounded.bytes() == 20 && live == 2);
  fail_open = true;
  try { bounded.open("b03-post"); assert(false); } catch (const std::runtime_error &) {}
  fail_open = false; bounded.clear(); assert(live == 0);
  bool room = false; int dynamic_checks = 0;
  PhaseGraphCache adaptive(loader, [](const std::string &) { return 10; }, [&](uint64_t) {
    ++dynamic_checks; return room;
  }, [](uint64_t) {}, 30, true, true, true);
  adaptive.beginStep(); adaptive.open("b00-qkv"); adaptive.open("b00-qkv");
  assert(dynamic_checks == 1 && adaptive.size() == 0);
  room = true; adaptive.beginStep(); adaptive.open("b00-qkv"); adaptive.open("b01-qkv");
  assert(adaptive.size() == 2 && adaptive.bytes() == 20);
  room = false; adaptive.beginStep(); adaptive.open("b00-qkv"); adaptive.open("b01-qkv"); adaptive.open("b02-qkv");
  assert(adaptive.size() == 2 && adaptive.bytes() == 20); // 压力下不新增，不驱逐或重新加载命中图。
  room = true; adaptive.beginStep(); adaptive.open("b02-qkv"); assert(adaptive.size() == 3);
  adaptive.clear(); assert(live == 0);
  // 覆盖每个向量化批次与尾部；NaN、正负Inf都不能漏检，有限极值和负零合法。
  for (size_t count = 1; count <= 25; ++count) {
    std::vector<float> values(count, std::numeric_limits<float>::max()); finite(values.data(), values.size());
    for (size_t index = 0; index < count; ++index) for (float bad : {std::numeric_limits<float>::infinity(),
        -std::numeric_limits<float>::infinity(), std::numeric_limits<float>::quiet_NaN()}) {
      values[index] = bad; bool failed = false;
      try { finite(values.data(), values.size()); } catch (const std::runtime_error &) { failed = true; }
      assert(failed); values[index] = -0.f;
    }
  }
  std::cout << "phase graph cache: six-step reuse, exact outputs, lifetime, budget and failure tests passed\n";
}
