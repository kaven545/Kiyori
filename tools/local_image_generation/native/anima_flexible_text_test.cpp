#include "anima_flexible_text.hpp"
#include <cassert>
#include <iostream>
#include <limits>
#include <sys/mman.h>

using namespace kiyori::anima_qnn::flexible;

// 匿名映射保留完整合法词表地址空间，只触碰两个token；不以短数组冒充大词表。
struct Table {
  size_t tokens;
  uint16_t *data;
  Table(size_t count, uint16_t first, uint16_t second) : tokens(count) {
    data = static_cast<uint16_t *>(mmap(nullptr, tokens * 1024 * 2, PROT_READ | PROT_WRITE,
                                       MAP_PRIVATE | MAP_ANONYMOUS, -1, 0));
    assert(data != MAP_FAILED);
    std::fill_n(data, 1024, first); std::fill_n(data + 1024, 1024, second);
  }
  ~Table() { munmap(data, tokens * 1024 * 2); }
  Bf16Embedding view() { return {data, tokens, tokens * 1024}; }
};

struct State { int live = 0, opened = 0, checks = 0, cancel = 0; };
struct Fake final : Graph {
  State &state;
  std::string name;
  Fake(State &s, std::string n) : state(s), name(std::move(n)) {
    assert(state.live == 0); ++state.live; ++state.opened;
  }
  ~Fake() override { --state.live; }
  void execute(const Inputs &inputs, const Outputs &outputs) override {
    const bool qwen = name.rfind("text-qwen-", 0) == 0;
    const bool final = name.find("final") != std::string::npos;
    assert(inputs.at("hidden").shape == std::vector<size_t>({1, 512, 1024}));
    if (!final || !qwen) {
      const auto &mask = inputs.at(qwen ? "valid_keys" : "valid_target");
      assert(mask.shape == std::vector<size_t>({1, 1, 1, 512}));
      assert(mask.data[0] == 1 && mask.data[1] == 1 && mask.data[2] == 0 && mask.data[511] == 0);
    }
    const float *source = inputs.at("hidden").data;
    float *destination = outputs.begin()->second.data;
    if (name == "text-qwen-00") assert(source[0] == 2.f / 128 && source[1024] == 3.f / 128 && source[2048] == 0);
    if (name == "text-adapter-00") assert(source[0] == -1.f / 128 && source[1024] == .5f / 128 && source[2048] == 0);
    if (!qwen && !final) {
      assert(inputs.at("source").data[0] == 30.f);
      assert(inputs.at("valid_source").data[0] == 1 && inputs.at("valid_source").data[2] == 0);
    }
    assert(outputs.begin()->second.shape == std::vector<size_t>({1, 512, 1024}));
    for (size_t i = 0; i < 512 * 1024; ++i)
      destination[i] = final ? source[i] * 128 : source[i] + (qwen ? 1.f : 30.f) / 128;
  }
};

int main() {
  Table qwen(151936, 0x4000, 0x4040), adapter(32128, 0xbf80, 0x3f00);
  State state;
  OpenGraph open = [&](const std::string &name) { return std::make_unique<Fake>(state, name); };
  Checkpoint check = [&] { assert(state.live == 0); if (++state.checks == state.cancel) throw std::runtime_error("cancel"); };
  Text engine(open, check, qwen.view(), adapter.view());
  auto output = engine.encode({0, 1}, {0, 1}, {2.f, -.5f});
  assert(state.opened == 36 && state.live == 0);
  assert(output[0] == 358.f && output[1024] == -90.25f);
  assert(std::all_of(output.begin() + 2048, output.end(), [](float v) { return v == 0; }));
  const int all_checks = state.checks;
  // 覆盖每次打开图之前的取消，以及最终输出行循环的取消；异常后不得保留context。
  std::vector<int> cancellations;
  for (int cancel = 1; cancel <= 38; ++cancel) cancellations.push_back(cancel);
  cancellations.push_back(all_checks);
  for (int cancel : cancellations) {
    state = {}; state.cancel = cancel;
    bool rejected = false;
    try { engine.encode({0, 1}, {0, 1}, {2.f, -.5f}); } catch (const std::runtime_error &e) { rejected = std::string(e.what()) == "cancel"; }
    assert(rejected && state.live == 0);
  }
  auto invalid = [&](const std::vector<uint32_t> &q, const std::vector<uint32_t> &t, const std::vector<float> &w) {
    state = {}; bool rejected = false;
    try { engine.encode(q, t, w); } catch (const std::runtime_error &) { rejected = true; }
    assert(rejected && state.opened == 0 && state.live == 0);
  };
  invalid({}, {0}, {1}); invalid({151936}, {0}, {1}); invalid({0}, {32128}, {1});
  invalid(std::vector<uint32_t>(513), {0}, {1}); invalid({0}, {0}, {});
  invalid({0}, {0}, {std::numeric_limits<float>::infinity()});
  qwen.data[0] = 0x7fc0;
  invalid({0}, {0}, {1});
  std::cout << "BF16 lookup, 36 graph owners, mask/scale/weight/padding, cancellation and invalid inputs passed\n";
}
