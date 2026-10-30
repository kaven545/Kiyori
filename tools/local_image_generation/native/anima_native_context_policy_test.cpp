#include "anima_native_context_policy.hpp"
#include <algorithm>
#include <cassert>
#include <cstdio>
#include <type_traits>

using kiyori::anima_qnn::NativeGlobalContextPolicy;
static_assert(QNN_CONTEXT_ERROR_MEM_ALLOC == 1002);
static_assert(!std::is_copy_constructible<NativeGlobalContextPolicy>::value);
static_assert(!std::is_move_constructible<NativeGlobalContextPolicy>::value);

static std::vector<std::string> names(int part) {
  std::vector<std::string> result;
  for (int index = 6; index >= 0; --index)
    result.push_back("unet_part" + std::to_string(part) + "_g0" + std::to_string(index));
  return result;
}
template <typename Action> static void invalid(Action action) {
  try { action(); assert(false); }
  catch (const std::runtime_error &error) { assert(std::string(error.what()) == "ANIMA_QNN_CONTEXT_POLICY_INVALID"); }
}

int main() {
  for (int part : {1, 2}) {
    QnnHtpContext_CustomConfig_t old_group{};
    old_group.option = QNN_HTP_CONTEXT_CONFIG_OPTION_REGISTER_MULTI_CONTEXTS;
    old_group.groupRegistration.maxSpillFillBuffer = 601096192;
    QnnContext_Config_t group{}, priority{};
    group.option = QNN_CONTEXT_CONFIG_OPTION_CUSTOM; group.customConfig = &old_group;
    priority.option = QNN_CONTEXT_CONFIG_OPTION_PRIORITY; priority.priority = QNN_PRIORITY_HIGH;
    const QnnContext_Config_t *original[] = {&group, &priority, nullptr};
    NativeGlobalContextPolicy policy;
    { auto temporary = names(part); policy.configure(part, temporary, original); }
    assert(policy.configured() && policy.removedSharedConfig());
    auto **configs = policy.data();
    assert(configs[0] == &priority);
    assert(configs[1]->option == QNN_CONTEXT_CONFIG_PERSISTENT_BINARY && configs[1]->isPersistentBinary == 1);
    assert(configs[2]->option == QNN_CONTEXT_CONFIG_MEMORY_LIMIT_HINT && configs[2]->memoryLimitHint == 1);
    assert(configs[3]->option == QNN_CONTEXT_CONFIG_ENABLE_GRAPHS);
    for (int index = 0; index < 7; ++index) {
      const auto expected = "unet_part" + std::to_string(part) + "_g0" + std::to_string(index);
      assert(std::string(configs[3]->enableGraphs[index]) == expected);
    }
    assert(configs[3]->enableGraphs[7] == nullptr);
    assert(configs[4]->option == QNN_CONTEXT_CONFIG_OPTION_CUSTOM && configs[5] == nullptr);
    const auto *htp = static_cast<const QnnHtpContext_CustomConfig_t *>(configs[4]->customConfig);
    assert(htp->option == QNN_HTP_CONTEXT_CONFIG_OPTION_FILE_READ_MEMORY_BUDGET && htp->fileReadMemoryBudgetInMb == 25);
    std::vector<QnnProperty_Key_t> called;
    auto supported = policy.firstUnsupported([&](QnnProperty_Key_t key) { called.push_back(key); return QNN_PROPERTY_SUPPORTED; });
    assert(supported.first == 0 && called == std::vector<QnnProperty_Key_t>({
        QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_PERSISTENT_BINARY,
        QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_MEMORY_LIMIT_HINT,
        QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_ENABLE_GRAPHS}));
    called.clear();
    auto failed = policy.firstUnsupported([&](QnnProperty_Key_t key) {
      called.push_back(key);
      return key == QNN_PROPERTY_CONTEXT_SUPPORT_CONFIG_MEMORY_LIMIT_HINT ? QNN_PROPERTY_NOT_SUPPORTED : QNN_PROPERTY_SUPPORTED;
    });
    assert(failed.first == 2 && failed.second == QNN_PROPERTY_NOT_SUPPORTED && called.size() == 2);
    invalid([&] { policy.configure(part, names(part)); });
  }
  for (int kind = 0; kind < 4; ++kind) {
    NativeGlobalContextPolicy policy;
    auto value = names(1);
    if (kind == 0) value.pop_back();
    if (kind == 1) value[0] = value[1];
    if (kind == 2) value[0] = "private/graph";
    invalid([&] { policy.configure(kind == 3 ? 2 : 1, value); });
  }
  for (auto option : {QNN_CONTEXT_CONFIG_PERSISTENT_BINARY, QNN_CONTEXT_CONFIG_MEMORY_LIMIT_HINT, QNN_CONTEXT_CONFIG_ENABLE_GRAPHS}) {
    NativeGlobalContextPolicy policy;
    QnnContext_Config_t duplicate{}; duplicate.option = option;
    const QnnContext_Config_t *existing[] = {&duplicate, nullptr};
    invalid([&] { policy.configure(1, names(1), existing); });
  }
  NativeGlobalContextPolicy empty;
  invalid([&] { empty.firstUnsupported([](QnnProperty_Key_t) { return QNN_PROPERTY_SUPPORTED; }); });
  {
    NativeGlobalContextPolicy policy;
    QnnHtpContext_CustomConfig_t shared{};
    shared.option = QNN_HTP_CONTEXT_CONFIG_OPTION_SHARE_RESOURCES;
    shared.shareResources = true;
    QnnContext_Config_t config{};
    config.option = QNN_CONTEXT_CONFIG_OPTION_CUSTOM; config.customConfig = &shared;
    const QnnContext_Config_t *existing[] = {&config, nullptr};
    policy.configure(1, names(1), existing);
    assert(policy.removedSharedConfig() && policy.data()[0]->option == QNN_CONTEXT_CONFIG_PERSISTENT_BINARY);
  }
  {
    NativeGlobalContextPolicy policy;
    QnnContext_Config_t priority{}; priority.option = QNN_CONTEXT_CONFIG_OPTION_PRIORITY;
    std::array<const QnnContext_Config_t *, 16> unterminated{}; unterminated.fill(&priority);
    invalid([&] { policy.configure(1, names(1), unterminated.data()); });
  }
  puts("Pinned SDK graph switching policy, names lifetime, order, groups and capability gates: PASS");
}
