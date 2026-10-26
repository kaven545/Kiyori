#pragma once

#include <array>
#include <chrono>
#include <cstddef>
#include <cstdint>

namespace kiyori::anima {
enum class PerformanceMetric : size_t {
    AssetRead, Restore, Compute, HostMath, AttentionQk, Release, GraphBoundary, VaeLoad, VaeCompute,
    AssetCacheHit, GraphCacheHit, DitGraph0, DitGraph1, DitGraph2, DitGraph3, Count
};
struct PerformanceValue { uint64_t microseconds = 0, calls = 0, bytes = 0; };
using PerformanceCounters = std::array<PerformanceValue, static_cast<size_t>(PerformanceMetric::Count)>;
// 只在同步生成线程中启用；不持有任务状态，也不把时钟/日志引入每个元素的热循环。
inline thread_local PerformanceCounters* activePerformanceCounters = nullptr;
class PerformanceSession {
public:
    explicit PerformanceSession(PerformanceCounters& counters) : previous_(activePerformanceCounters) {
        activePerformanceCounters = &counters;
    }
    ~PerformanceSession() { activePerformanceCounters = previous_; }
    PerformanceSession(const PerformanceSession&) = delete;
    PerformanceSession& operator=(const PerformanceSession&) = delete;
private:
    PerformanceCounters* previous_;
};
class PerformanceScope {
public:
    explicit PerformanceScope(PerformanceMetric metric, uint64_t bytes = 0)
        : counters_(activePerformanceCounters), metric_(metric), bytes_(bytes),
          started_(counters_ ? Clock::now() : Clock::time_point{}) {}
    ~PerformanceScope() {
        if (!counters_) return;
        auto& value = (*counters_)[static_cast<size_t>(metric_)];
        value.microseconds += static_cast<uint64_t>(
            std::chrono::duration_cast<std::chrono::microseconds>(Clock::now() - started_).count());
        ++value.calls;
        value.bytes += bytes_;
    }
    PerformanceScope(const PerformanceScope&) = delete;
    PerformanceScope& operator=(const PerformanceScope&) = delete;
    void addBytes(uint64_t bytes) { bytes_ += bytes; }
private:
    using Clock = std::chrono::steady_clock;
    PerformanceCounters* counters_;
    PerformanceMetric metric_;
    uint64_t bytes_;
    Clock::time_point started_;
};
}  // namespace kiyori::anima
