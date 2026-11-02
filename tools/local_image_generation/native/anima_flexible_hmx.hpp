#pragma once

#include "anima_flexible_engine.hpp"
#include "anima_flexible_metrics.hpp"
#include <cstdint>
#include <cstdio>
#include <dlfcn.h>

namespace kiyori::anima_qnn::flexible {

class HmxAttention {
 public:
  static std::unique_ptr<HmxAttention> open(const std::string &library_path) {
    auto owner = std::unique_ptr<HmxAttention>(new HmxAttention);
    owner->library_ = dlopen(library_path.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!owner->library_) throw std::runtime_error("ANIMA_FLEXIBLE_HMX_CLIENT_LOAD_FAILED");
    owner->open_ = owner->symbol<Open>("kiyori_attention_client_open");
    owner->close_ = owner->symbol<Close>("kiyori_attention_client_close");
    owner->run_ = owner->symbol<Run>("kiyori_attention_client_run");
    const auto result = owner->open_(&owner->handle_);
    nativeDiagnostic(NativeOperation::FlexibleAttentionOpen, result ? 2 : 1, static_cast<uint32_t>(result));
    if (result || !owner->handle_)
      throw std::runtime_error("ANIMA_FLEXIBLE_HMX_OPEN_FAILED:" + std::to_string(result));
    return owner;
  }
  HmxAttention(const HmxAttention &) = delete;
  HmxAttention &operator=(const HmxAttention &) = delete;
  ~HmxAttention() {
    if (handle_) {
      const auto error = close_(handle_);
      if (error) std::fprintf(stderr, "HMX close failed: %d\n", error);
    }
    if (library_) dlclose(library_);
  }
  void close() {
    if (!handle_) return;
    const auto error = close_(handle_);
    // 关闭失败不重试同一个可能已经失效的DSP句柄；显式调用方必须中止本次完成发布。
    handle_ = 0;
    nativeDiagnostic(NativeOperation::FlexibleAttentionClose, error ? 2 : 1, static_cast<uint32_t>(error));
    if (error) throw std::runtime_error("ANIMA_FLEXIBLE_HMX_CLOSE_FAILED:" + std::to_string(error));
  }
  void execute(const float *query, const float *key, const float *value,
               size_t queries, size_t keys, size_t heads, size_t dimension, float *output) {
    if (!handle_ || !output || !queries || !keys || !heads || heads > 16 ||
        (dimension != 128 && dimension != 384) ||
        (dimension == 128 && (queries > 16384 || keys > 16384)) ||
        (dimension == 384 && (heads != 1 || queries > 65536 || keys > 65536)))
      throw std::runtime_error("ANIMA_FLEXIBLE_HMX_SHAPE_INVALID");
    const size_t count = queries * heads * dimension, kv_count = keys * heads * dimension;
    finite(query, count); finite(key, kv_count); finite(value, kv_count);
    buffer_.resize(count + 14);
    const auto started = nativeClockUs();
    const auto error = run_(handle_, query, key, value, static_cast<int>(queries), static_cast<int>(keys),
                            static_cast<int>(heads), static_cast<int>(dimension), buffer_.data(), static_cast<int>(buffer_.size()));
    metrics.us[3] += nativeClockUs() - started;
    if (error) {
      nativeDiagnostic(NativeOperation::FlexibleAttentionExecute, 2, static_cast<uint32_t>(error), nativeClockUs() - started);
      throw std::runtime_error("ANIMA_FLEXIBLE_HMX_EXECUTE_FAILED:" + std::to_string(error));
    }
    finite(buffer_.data(), buffer_.size());
    if (buffer_[count + 1] != 1.f) throw std::runtime_error("ANIMA_FLEXIBLE_HMX_COMPLETION_INVALID");
    std::copy_n(buffer_.data(), count, output);
  }
 private:
  using Open = int (*)(uint64_t *);
  using Close = int (*)(uint64_t);
  using Run = int (*)(uint64_t, const float *, const float *, const float *, int, int, int, int, float *, int);
  HmxAttention() = default;
  template <typename T> T symbol(const char *name) {
    auto pointer = dlsym(library_, name);
    if (!pointer) throw std::runtime_error(std::string("ANIMA_FLEXIBLE_HMX_SYMBOL_MISSING:") + name);
    return reinterpret_cast<T>(pointer);
  }
  void *library_ = nullptr;
  uint64_t handle_ = 0;
  Open open_ = nullptr;
  Close close_ = nullptr;
  Run run_ = nullptr;
  std::vector<float> buffer_;
};
}  // namespace kiyori::anima_qnn::flexible
