#pragma once

#include <algorithm>
#include <atomic>
#include <condition_variable>
#include <exception>
#include <functional>
#include <mutex>
#include <stdexcept>
#include <thread>
#include <vector>

namespace kiyori::anima {
// 仅在一次DiT同步调用内复用CPU工作线程，与MNN阶段不重叠。
// 每个输出元素仍按原顺序累加；只划分互不重叠的输出，禁止并行归约改变FP32合同。
class HostParallel {
public:
    explicit HostParallel(int threads) {
        if (threads < 1 || threads > 8) throw std::runtime_error("invalid host thread count");
        try {
            for (int i = 1; i < threads; ++i) workers_.emplace_back([this] { worker(); });
        } catch (...) { stop(); throw; }
    }
    ~HostParallel() { stop(); }
    HostParallel(const HostParallel&) = delete;
    HostParallel& operator=(const HostParallel&) = delete;
    void run(size_t count, size_t grain, const std::function<void(size_t, size_t)>& operation) {
        if (!count || !grain || !operation) throw std::runtime_error("invalid host parallel range");
        if (workers_.empty()) { operation(0, count); return; }
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (running_) throw std::runtime_error("host parallel nested dispatch rejected");
            operation_ = operation;
            running_ = true;
            count_ = count; grain_ = grain; cursor_ = 0; error_ = nullptr;
            remaining_ = workers_.size();
            ++epoch_;
        }
        ready_.notify_all();
        consume();
        std::unique_lock<std::mutex> lock(mutex_);
        finished_.wait(lock, [&] { return remaining_ == 0; });
        operation_ = {};
        running_ = false;
        if (error_) std::rethrow_exception(error_);
    }
private:
    void consume() {
        try {
            for (;;) {
                const size_t begin = cursor_.fetch_add(grain_, std::memory_order_relaxed);
                if (begin >= count_) return;
                operation_(begin, std::min(count_, begin + grain_));
            }
        } catch (...) {
            std::lock_guard<std::mutex> lock(mutex_);
            if (!error_) error_ = std::current_exception();
        }
    }
    void worker() {
        size_t previous = 0;
        std::unique_lock<std::mutex> lock(mutex_);
        for (;;) {
            ready_.wait(lock, [&] { return stopping_ || epoch_ != previous; });
            if (stopping_) return;
            previous = epoch_;
            lock.unlock();
            consume();
            lock.lock();
            if (--remaining_ == 0) finished_.notify_one();
        }
    }
    void stop() {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            stopping_ = true;
        }
        ready_.notify_all();
        for (auto& worker : workers_) if (worker.joinable()) worker.join();
    }
    std::vector<std::thread> workers_;
    std::mutex mutex_;
    std::condition_variable ready_, finished_;
    std::function<void(size_t, size_t)> operation_;
    std::atomic_size_t cursor_{0};
    size_t count_ = 0, grain_ = 0, epoch_ = 0, remaining_ = 0;
    bool stopping_ = false, running_ = false;
    std::exception_ptr error_;
};
inline thread_local HostParallel* activeHostParallel = nullptr;
class HostParallelScope {
public:
    explicit HostParallelScope(int threads) : pool_(threads), previous_(activeHostParallel) { activeHostParallel = &pool_; }
    ~HostParallelScope() { activeHostParallel = previous_; }
    HostParallelScope(const HostParallelScope&) = delete;
    HostParallelScope& operator=(const HostParallelScope&) = delete;
private:
    HostParallel pool_;
    HostParallel* previous_;
};
template<class Operation>
void hostParallelFor(size_t count, size_t grain, bool worthwhile, const Operation& operation) {
    if (activeHostParallel && worthwhile) activeHostParallel->run(count, grain, operation);
    else operation(0, count);
}
}  // namespace kiyori::anima
