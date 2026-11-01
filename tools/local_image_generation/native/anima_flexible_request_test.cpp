#include "anima_flexible_request.hpp"
#include <cassert>
#include <limits>
using kiyori::anima_qnn::flexible::TextTokens;
int main() {
  TextTokens tokens{{16, 28552}, {209, 18722, 1}, {1.f, 1.f, 1.f}};
  tokens.validate(false);
  const auto key = tokens.cacheKey("1girl");
  assert(key == tokens.cacheKey("1girl"));
  assert(key != tokens.cacheKey("1girl "));
  auto changed = tokens; changed.qwen[0]++; assert(key != changed.cacheKey("1girl"));
  changed = tokens; changed.target[0]++; assert(key != changed.cacheKey("1girl"));
  changed = tokens; changed.weights[0] = std::nextafter(1.f, 2.f); assert(key != changed.cacheKey("1girl"));
  TextTokens empty{{151643}, {1}, {1.f}}; empty.validate(true);
  auto rejects = [](const TextTokens &value, bool negative) {
    bool rejected = false; try { value.validate(negative); } catch (const std::runtime_error &) { rejected = true; }
    assert(rejected);
  };
  rejects(empty, false); rejects(tokens, true);
  changed = empty; changed.target = {2,1}; changed.weights = {1,1}; rejects(changed, true);
  changed = tokens; changed.weights[0] = std::numeric_limits<float>::infinity(); rejects(changed, false);
  changed = tokens; changed.target.back() = 2; rejects(changed, false);
  assert((TextTokens{{1,2},{3,1},{1,1}}.cacheKey("x")) != (TextTokens{{1},{2,3,1},{1,1,1}}.cacheKey("x")));
}
