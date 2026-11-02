#pragma once

#include "anima_native_diagnostics.hpp"
#include <array>

namespace kiyori::anima_qnn::flexible {
// 每阶段/每步聚合后发送，避免数千次执行分别写SSE和读取/proc引入测量开销。
struct Metrics {
  std::array<uint64_t, 6> us{}, bytes{};
  void reset() { us.fill(0); bytes.fill(0); }
  void flush(int component) {
    const int previous = native_diagnostic_component;
    native_diagnostic_component = component;
    for (size_t i = 0; i < us.size(); ++i) {
      if (us[i] || bytes[i]) nativeDiagnostic(static_cast<NativeOperation>(19 + i), 1, 0, us[i], bytes[i]);
    }
    native_diagnostic_component = previous;
    reset();
  }
};
inline thread_local Metrics metrics;
class Measure {
 public:
  explicit Measure(size_t metric, uint64_t bytes = 0) : metric_(metric), bytes_(bytes), start_(nativeClockUs()) {}
  ~Measure() { metrics.us[metric_] += nativeClockUs() - start_; metrics.bytes[metric_] += bytes_; }
 private:
  size_t metric_;
  uint64_t bytes_, start_;
};
}  // namespace kiyori::anima_qnn::flexible
