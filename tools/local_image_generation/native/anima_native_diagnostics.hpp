#pragma once

#include <chrono>
#include <cstdint>
#include <cstdio>
#include <functional>
#include <string>
#include <sys/resource.h>
#include <unistd.h>
#include <utility>

namespace kiyori::anima_qnn {
// 数值协议由应用的LocalImageEngineDiagnostic验证；禁止加入文本、路径、tensor值或token。
enum class NativeOperation : int {
  RuntimeInit = 1, BackendInit = 2, DeviceCreate = 3, ProfileInit = 4, Packages = 5,
  ModelMap = 6, BinaryInfo = 7, ContextCreate = 8, GraphRetrieve = 9,
  PerformanceMode = 10, IoAllocate = 11, ShapeCheck = 12, GraphExecute = 13,
  ModelRelease = 14, ContextPolicy = 16, MappedPageReclaim = 17, TensorFinite = 18,
  FlexibleLoad = 19, FlexibleExecute = 20, FlexibleRelease = 21, FlexibleAttention = 22, FlexibleCacheHit = 23,
  FlexibleIoValidation = 24, FlexibleCacheBudget = 25, FlexibleCacheResident = 26,
  FlexibleAttentionOpen = 27, FlexibleAttentionExecute = 28, FlexibleAttentionClose = 29
};
struct NativeDiagnostic {
  int operation, component, graph, state, sampling_step;
  uint64_t status, elapsed_us, bytes, rss_bytes, peak_rss_bytes;
  int detail = 0;
};
using NativeDiagnosticSink = std::function<void(const NativeDiagnostic &)>;
inline thread_local NativeDiagnosticSink native_diagnostic_sink;
inline thread_local int native_diagnostic_component = 0;
inline thread_local int native_diagnostic_sampling_step = 0;

inline int nativeComponent(const std::string &name) {
  const auto base = name.substr(name.find_last_of("/\\") + 1);
  if (base == "clip" || base == "CLIP" || base == "clip.bin") return 1;
  if (base == "unet_part1" || base == "UNET_PART1" || base == "unet_part1.bin") return 2;
  if (base == "unet_part2" || base == "UNET_PART2" || base == "unet_part2.bin") return 3;
  if (base == "vae_decoder" || base == "VAEDecoder" || base == "vae_decoder.bin") return 4;
  return 0;
}
inline int nativeGraphIndex(const char *name) {
  if (!name) return -1;
  const std::string value(name);
  if (value.size() != 14 || value.substr(0, 9) != "unet_part" ||
      (value[9] != '1' && value[9] != '2') || value.substr(10, 3) != "_g0" ||
      value[13] < '0' || value[13] > '6') return -1;
  return value[13] - '0';
}

class NativeDiagnosticScope {
 public:
  explicit NativeDiagnosticScope(NativeDiagnosticSink sink)
      : previous_(std::move(native_diagnostic_sink)), component_(native_diagnostic_component), step_(native_diagnostic_sampling_step) {
    native_diagnostic_sink = std::move(sink);
    native_diagnostic_sampling_step = 0;
  }
  ~NativeDiagnosticScope() {
    native_diagnostic_sink = std::move(previous_);
    native_diagnostic_component = component_;
    native_diagnostic_sampling_step = step_;
  }
  NativeDiagnosticScope(const NativeDiagnosticScope &) = delete;
  NativeDiagnosticScope &operator=(const NativeDiagnosticScope &) = delete;
 private:
  NativeDiagnosticSink previous_;
  int component_;
  int step_;
};

inline uint64_t nativeClockUs() {
  return std::chrono::duration_cast<std::chrono::microseconds>(
      std::chrono::steady_clock::now().time_since_epoch()).count();
}
inline void nativeDiagnostic(NativeOperation operation, int state, uint64_t status = 0,
                             uint64_t elapsed_us = 0, uint64_t bytes = 0, int graph = -1, int detail = 0) {
  if (!native_diagnostic_sink) return;
  unsigned long long pages = 0, resident = 0;
  if (auto *file = std::fopen("/proc/self/statm", "r")) {
    if (std::fscanf(file, "%llu %llu", &pages, &resident) != 2) resident = 0;
    std::fclose(file);
  }
  const long page_size = sysconf(_SC_PAGESIZE);
  struct rusage usage{};
  getrusage(RUSAGE_SELF, &usage);
  NativeDiagnostic value{static_cast<int>(operation), native_diagnostic_component, graph, state, native_diagnostic_sampling_step,
      // QNN_GET_ERROR_CODE公开的是低16位；不导出opaque error handle的其余位。
      // FastRPC返回明确的32位整数（含DSP错误域）；它不是QNN opaque handle。
      status & (static_cast<int>(operation) >= 27 && static_cast<int>(operation) <= 29 ? 0xffffffffULL : 0xffffULL),
      elapsed_us, bytes, page_size > 0 ? resident * page_size : 0,
      usage.ru_maxrss > 0 ? static_cast<uint64_t>(usage.ru_maxrss) * 1024 : 0};
  value.detail = detail;
  native_diagnostic_sink(value);
}
}  // namespace kiyori::anima_qnn
