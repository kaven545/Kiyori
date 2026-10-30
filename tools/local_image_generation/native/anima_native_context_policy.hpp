#pragma once

#include <QnnContext.h>
#include <QnnProperty.h>
#include <HTP/QnnHtpContext.h>
#include <array>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace kiyori::anima_qnn {
// QAIRT 2.51 Graph Switching合同：非零hint是按需装载开关，不是1MB的实际内存上限。
// 配置和名称由QnnModel成员持有；二进制映射另由同一owner持有至context_free之后。
class NativeGlobalContextPolicy {
 public:
  static constexpr int graph_count = 7;
  static constexpr uint64_t read_budget_mb = 25;
  NativeGlobalContextPolicy() = default;
  NativeGlobalContextPolicy(const NativeGlobalContextPolicy &) = delete;
  NativeGlobalContextPolicy &operator=(const NativeGlobalContextPolicy &) = delete;
  NativeGlobalContextPolicy(NativeGlobalContextPolicy &&) = delete;
  NativeGlobalContextPolicy &operator=(NativeGlobalContextPolicy &&) = delete;

  void configure(int part, const std::vector<std::string> &names,
                 const QnnContext_Config_t *const *existing = nullptr) {
    if (configured_ || (part != 1 && part != 2) || names.size() != graph_count)
      throw std::runtime_error("ANIMA_QNN_CONTEXT_POLICY_INVALID");
    for (int segment = 0; segment < graph_count; ++segment) {
      const auto name = "unet_part" + std::to_string(part) + "_g0" + std::to_string(segment);
      size_t matches = 0;
      for (const auto &candidate : names) if (candidate == name) ++matches;
      if (matches != 1) throw std::runtime_error("ANIMA_QNN_CONTEXT_POLICY_INVALID");
      names_[segment] = name;
      enabled_[segment] = names_[segment].c_str();
    }
    if (existing) {
      bool terminated = false;
      for (size_t index = 0; index < 16; ++index) {
        const auto *config = existing[index];
        if (!config) { terminated = true; break; }
        if (config->option == QNN_CONTEXT_CONFIG_PERSISTENT_BINARY ||
            config->option == QNN_CONTEXT_CONFIG_MEMORY_LIMIT_HINT ||
            config->option == QNN_CONTEXT_CONFIG_ENABLE_GRAPHS)
          throw std::runtime_error("ANIMA_QNN_CONTEXT_POLICY_INVALID");
        if (config->option == QNN_CONTEXT_CONFIG_OPTION_CUSTOM && config->customConfig) {
          const auto *htp = static_cast<const QnnHtpContext_CustomConfig_t *>(config->customConfig);
          // 原固定1024共享组只有约601MB，不能承载新图的约1.18GB scratch；
          // SHARE_RESOURCES与图切换也不兼容。新全局图使用自身按需装载资源，不加入该旧组。
          if (htp->option == QNN_HTP_CONTEXT_CONFIG_OPTION_REGISTER_MULTI_CONTEXTS ||
              htp->option == QNN_HTP_CONTEXT_CONFIG_OPTION_SHARE_RESOURCES) {
            removed_shared_config_ = true;
            continue;
          }
          if (htp->option == QNN_HTP_CONTEXT_CONFIG_OPTION_FILE_READ_MEMORY_BUDGET)
            throw std::runtime_error("ANIMA_QNN_CONTEXT_POLICY_INVALID");
        }
        configs_.push_back(config);
      }
      if (!terminated) throw std::runtime_error("ANIMA_QNN_CONTEXT_POLICY_INVALID");
    }
    persistent_.option = QNN_CONTEXT_CONFIG_PERSISTENT_BINARY;
    persistent_.isPersistentBinary = 1;
    memory_.option = QNN_CONTEXT_CONFIG_MEMORY_LIMIT_HINT;
    memory_.memoryLimitHint = 1;
    graphs_.option = QNN_CONTEXT_CONFIG_ENABLE_GRAPHS;
    graphs_.enableGraphs = enabled_.data();
    read_.option = QNN_HTP_CONTEXT_CONFIG_OPTION_FILE_READ_MEMORY_BUDGET;
    read_.fileReadMemoryBudgetInMb = read_budget_mb;
    custom_.option = QNN_CONTEXT_CONFIG_OPTION_CUSTOM;
    custom_.customConfig = &read_;
    configs_.insert(configs_.end(), {&persistent_, &memory_, &graphs_, &custom_, nullptr});
    configured_ = true;
  }
  bool configured() const { return configured_; }
  bool removedSharedConfig() const { return removed_shared_config_; }
  const QnnContext_Config_t **data() { return configs_.data(); }
  template <typename Query> std::pair<int, Qnn_ErrorHandle_t> firstUnsupported(Query query) const {
    if (!configured_) throw std::runtime_error("ANIMA_QNN_CONTEXT_POLICY_INVALID");
    const QnnProperty_Key_t keys[] = {QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_PERSISTENT_BINARY,
        QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_MEMORY_LIMIT_HINT, QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_ENABLE_GRAPHS};
    for (int index = 0; index < 3; ++index) {
      const auto status = query(keys[index]);
      if (status != QNN_PROPERTY_SUPPORTED) return {index + 1, status};
    }
    return {0, QNN_SUCCESS};
  }

 private:
  bool configured_ = false;
  bool removed_shared_config_ = false;
  std::array<std::string, graph_count> names_{};
  std::array<const char *, graph_count + 1> enabled_{};
  QnnContext_Config_t persistent_{}, memory_{}, graphs_{}, custom_{};
  QnnHtpContext_CustomConfig_t read_{};
  std::vector<const QnnContext_Config_t *> configs_;
};
}  // namespace kiyori::anima_qnn
