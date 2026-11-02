#pragma once

#include "anima_flexible_engine.hpp"
#include <cstdint>
#include <utility>

namespace kiyori::anima_qnn::flexible {

// 顺序扫描56张大图时普通LRU不会产生跨步命中。显式保留会重复使用的整组图，
// 不驱逐已保留图，也不缓存只执行一次的文本/VAE图。预算指源二进制，并非DSP总内存。
class PhaseGraphCache {
 public:
  using Size = std::function<uint64_t(const std::string &)>;
  using Admit = std::function<void(uint64_t)>;
  using Hit = std::function<void(uint64_t)>;
  PhaseGraphCache(OpenGraph open, Size size, Admit admit, Hit hit, uint64_t budget, bool main_graphs)
      : open_(std::move(open)), size_(std::move(size)), admit_(std::move(admit)), hit_(std::move(hit)),
        budget_(budget), main_graphs_(main_graphs) {}
  std::unique_ptr<Graph> open(const std::string &name) {
    if (!budget_ || !eligible(name)) return open_(name);
    auto found = entries_.find(name);
    if (found != entries_.end()) {
      hit_(found->second.bytes);
      return std::make_unique<Borrow>(found->second.graph);
    }
    const uint64_t bytes = size_(name);
    if (!bytes || bytes > budget_ - used_) throw std::runtime_error("ANIMA_FLEXIBLE_CACHE_BUDGET_EXCEEDED");
    admit_(bytes);
    auto graph = std::shared_ptr<Graph>(open_(name));
    if (!graph) throw std::runtime_error("ANIMA_FLEXIBLE_CACHE_GRAPH_INVALID");
    entries_.emplace(name, Entry{graph, bytes});
    used_ += bytes;
    return std::make_unique<Borrow>(std::move(graph));
  }
  void clear() { entries_.clear(); used_ = 0; }
  uint64_t bytes() const { return used_; }
  size_t size() const { return entries_.size(); }

 private:
  bool eligible(const std::string &name) const {
    if (name == "aux-time" || name == "aux-input" || name == "aux-finish") return true;
    for (size_t block = 0; block < 28; ++block) {
      if (name == "aux-" + blockName(block, "modulation")) return true;
      if (main_graphs_ && (name == blockName(block, "qkv") || name == blockName(block, "post"))) return true;
    }
    return false;
  }
  class Borrow final : public Graph {
   public:
    explicit Borrow(std::shared_ptr<Graph> graph) : graph_(std::move(graph)) {}
    void execute(const Inputs &input, const Outputs &output) override { graph_->execute(input, output); }
   private:
    // 借用者比cache活得更久时仍不能悬垂；正常Pipeline在阶段边界已结束全部借用。
    std::shared_ptr<Graph> graph_;
  };
  struct Entry { std::shared_ptr<Graph> graph; uint64_t bytes; };
  OpenGraph open_;
  Size size_;
  Admit admit_;
  Hit hit_;
  uint64_t budget_, used_ = 0;
  bool main_graphs_;
  std::map<std::string, Entry> entries_;
};
}  // namespace kiyori::anima_qnn::flexible
