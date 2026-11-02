#pragma once

#include "anima_flexible_engine.hpp"
#include "anima_native_mapping.hpp"
#include "anima_flexible_metrics.hpp"
#include <QnnInterface.h>
#include <HTP/QnnHtpCommon.h>
#include <HTP/QnnHtpDevice.h>
#include <System/QnnSystemInterface.h>
#include <dlfcn.h>
#include <cstdio>
#include <limits>
#include <set>

namespace kiyori::anima_qnn::flexible {

inline void checked(Qnn_ErrorHandle_t status, const char *operation) {
  if (status != QNN_SUCCESS)
    throw std::runtime_error(std::string(operation) + ":" + std::to_string(status));
}

// 生产Pipeline与独立链路验证共享的适配器；仅由显式profile接线，不由文件存在自动启用。
class QnnRuntime : public std::enable_shared_from_this<QnnRuntime> {
 public:
  static std::shared_ptr<QnnRuntime> create(const std::string &library_dir) {
    auto runtime = std::shared_ptr<QnnRuntime>(new QnnRuntime);
    runtime->initialize(library_dir);
    return runtime;
  }
  QnnRuntime(const QnnRuntime &) = delete;
  QnnRuntime &operator=(const QnnRuntime &) = delete;
  ~QnnRuntime() {
    release();
  }
  void close() {
    if (active_contexts_) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_CONTEXT_STILL_ACTIVE");
    // 最后一个context成功释放并不足以证明backend/device清理成功；发布complete前显式检查。
    release();
    checkCleanup();
  }
  void healthy() const {
    checkCleanup();
    if (closed_) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_RUNTIME_CLOSED");
  }

 private:
  friend class QnnGraph;
  QnnRuntime() = default;
  void checkCleanup() const {
    if (cleanup_error_) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_CLEANUP_FAILED:" + std::to_string(cleanup_error_));
  }
  void release() noexcept {
    if (closed_) return;
    closed_ = true;
    if (power_active_) {
      record(performance_.destroyPowerConfigId(power_id_), "performance_release"); power_active_ = false;
    }
    if (device_) { record(api_.deviceFree(device_), "device_free"); device_ = nullptr; }
    if (backend_) { record(api_.backendFree(backend_), "backend_free"); backend_ = nullptr; }
    if (system_library_) { dlclose(system_library_); system_library_ = nullptr; }
    if (backend_library_) { dlclose(backend_library_); backend_library_ = nullptr; }
  }
  template <typename T> static T symbol(void *library, const char *name) {
    auto address = dlsym(library, name);
    if (!address) throw std::runtime_error(std::string("ANIMA_FLEXIBLE_QNN_SYMBOL_MISSING:") + name);
    return reinterpret_cast<T>(address);
  }
  void initialize(const std::string &directory) {
    backend_library_ = dlopen((directory + "/libQnnHtp.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!backend_library_) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_BACKEND_LOAD_FAILED");
    system_library_ = dlopen((directory + "/libQnnSystem.so").c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!system_library_) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_SYSTEM_LOAD_FAILED");
    const QnnInterface_t **providers = nullptr;
    uint32_t count = 0;
    auto backend_provider = symbol<decltype(&QnnInterface_getProviders)>(backend_library_, "QnnInterface_getProviders");
    checked(backend_provider(&providers, &count), "backend_provider");
    bool found = false;
    for (uint32_t index = 0; index < count; ++index) {
      if (providers[index] && providers[index]->backendId == QNN_BACKEND_ID_HTP &&
          providers[index]->apiVersion.coreApiVersion.major == QNN_API_VERSION_MAJOR &&
          providers[index]->apiVersion.coreApiVersion.minor >= QNN_API_VERSION_MINOR) {
        api_ = providers[index]->QNN_INTERFACE_VER_NAME; found = true; break;
      }
    }
    if (!found) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_API_INCOMPATIBLE");
    const QnnSystemInterface_t **system_providers = nullptr;
    auto system_provider = symbol<decltype(&QnnSystemInterface_getProviders)>(system_library_, "QnnSystemInterface_getProviders");
    checked(system_provider(&system_providers, &count), "system_provider");
    found = false;
    for (uint32_t index = 0; index < count; ++index) {
      if (system_providers[index] && system_providers[index]->systemApiVersion.major == QNN_SYSTEM_API_VERSION_MAJOR &&
          system_providers[index]->systemApiVersion.minor >= QNN_SYSTEM_API_VERSION_MINOR) {
        system_ = system_providers[index]->QNN_SYSTEM_INTERFACE_VER_NAME; found = true; break;
      }
    }
    if (!found || !api_.backendCreate || !api_.backendFree || !api_.deviceCreate || !api_.deviceFree ||
        !api_.contextCreateFromBinary || !api_.contextFree || !api_.graphRetrieve || !api_.graphExecute ||
        !system_.systemContextCreate || !system_.systemContextFree || !system_.systemContextGetBinaryInfo)
      throw std::runtime_error("ANIMA_FLEXIBLE_QNN_API_MISSING");
    checked(api_.backendCreate(nullptr, nullptr, &backend_), "backend_create");
    checked(api_.deviceCreate(nullptr, nullptr, &device_), "device_create");
    // 旧Pipeline会设置性能请求，新统一图此前遗漏。仅向驱动投票，不修改系统温控或频率文件。
    if (!api_.deviceGetInfrastructure) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_PERFORMANCE_API_MISSING");
    QnnDevice_Infrastructure_t infrastructure = nullptr;
    checked(api_.deviceGetInfrastructure(&infrastructure), "performance_infrastructure");
    auto *htp = static_cast<QnnHtpDevice_Infrastructure_t *>(infrastructure);
    if (!htp || htp->infraType != QNN_HTP_DEVICE_INFRASTRUCTURE_TYPE_PERF ||
        !htp->perfInfra.createPowerConfigId || !htp->perfInfra.destroyPowerConfigId || !htp->perfInfra.setPowerConfig)
      throw std::runtime_error("ANIMA_FLEXIBLE_QNN_PERFORMANCE_API_MISSING");
    performance_ = htp->perfInfra;
    checked(performance_.createPowerConfigId(0, 0, &power_id_), "performance_create"); power_active_ = true;
    QnnHtpPerfInfrastructure_PowerConfig_t dcvs{};
    dcvs.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_DCVS_V3;
    auto &config = dcvs.dcvsV3Config;
    config.contextId = power_id_;
    config.setDcvsEnable = 1; config.dcvsEnable = 1;
    config.powerMode = QNN_HTP_PERF_INFRASTRUCTURE_POWERMODE_PERFORMANCE_MODE;
    config.setSleepLatency = 1; config.sleepLatency = 40;
    config.setSleepDisable = 1; config.sleepDisable = 1;
    config.setBusParams = 1; config.setCoreParams = 1;
    config.busVoltageCornerMin = DCVS_VOLTAGE_VCORNER_SVS2;
    config.coreVoltageCornerMin = DCVS_VOLTAGE_VCORNER_SVS2;
    config.busVoltageCornerTarget = DCVS_VOLTAGE_VCORNER_TURBO;
    config.coreVoltageCornerTarget = DCVS_VOLTAGE_VCORNER_TURBO;
    config.busVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    config.coreVoltageCornerMax = DCVS_VOLTAGE_VCORNER_MAX_VOLTAGE_CORNER;
    QnnHtpPerfInfrastructure_PowerConfig_t latency{};
    latency.option = QNN_HTP_PERF_INFRASTRUCTURE_POWER_CONFIGOPTION_RPC_CONTROL_LATENCY;
    latency.rpcControlLatencyConfig = 100;
    const QnnHtpPerfInfrastructure_PowerConfig_t *settings[]{&dcvs, &latency, nullptr};
    const auto status = performance_.setPowerConfig(power_id_, settings);
    nativeDiagnostic(NativeOperation::PerformanceMode, status == QNN_SUCCESS ? 1 : 2, status);
    checked(status, "performance_configure");
  }
  void record(Qnn_ErrorHandle_t status, const char *operation) {
    if (status != QNN_SUCCESS) {
      if (!cleanup_error_) cleanup_error_ = status;
      std::fprintf(stderr, "%s failed: %llu\n", operation, static_cast<unsigned long long>(status));
    }
  }
  void *backend_library_ = nullptr, *system_library_ = nullptr;
  QNN_INTERFACE_VER_TYPE api_{};
  QNN_SYSTEM_INTERFACE_VER_TYPE system_{};
  Qnn_BackendHandle_t backend_ = nullptr;
  Qnn_DeviceHandle_t device_ = nullptr;
  Qnn_ErrorHandle_t cleanup_error_ = 0;
  size_t active_contexts_ = 0;
  QnnHtpDevice_PerfInfrastructure_t performance_{};
  uint32_t power_id_ = 0;
  bool power_active_ = false;
  bool closed_ = false;
};

class QnnGraph final : public Graph {
 public:
  bool validatesOutputs() const override { return true; }
  static std::unique_ptr<QnnGraph> open(std::shared_ptr<QnnRuntime> runtime, const std::string &path,
                                        const std::string &name) {
    runtime->healthy();
    // 缓存只延长上下文生命期，仍在唯一采样线程串行执行；禁止无限上下文增长。
    if (runtime->active_contexts_ >= 96) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_CONTEXT_LIMIT");
    Measure measurement(0);
    auto graph = std::unique_ptr<QnnGraph>(new QnnGraph(std::move(runtime), path));
    graph->initialize(name);
    graph->counted_ = true; ++graph->runtime_->active_contexts_;
    return graph;
  }
  ~QnnGraph() override {
    Measure measurement(2);
    // metadata借用的名称/维度由system context持有；context先释放，再解除二进制映射。
    if (context_) runtime_->record(runtime_->api_.contextFree(context_, nullptr), "context_free");
    if (system_context_) runtime_->record(runtime_->system_.systemContextFree(system_context_), "system_context_free");
    if (counted_) --runtime_->active_contexts_;
  }
  void execute(const Inputs &inputs, const Outputs &outputs) override {
    runtime_->healthy();
    if (inputs.size() != inputs_.size() || outputs.size() != outputs_.size())
      throw std::runtime_error("ANIMA_FLEXIBLE_QNN_IO_COUNT_INVALID");
    {
      Measure measurement(5);
      for (auto &tensor : inputs_) bind(tensor, inputs, true);
      for (auto &tensor : outputs_) bind(tensor, outputs, false);
    }
    const auto started = nativeClockUs();
    const auto status = runtime_->api_.graphExecute(graph_, inputs_.data(), static_cast<uint32_t>(inputs_.size()),
                                       outputs_.data(), static_cast<uint32_t>(outputs_.size()), nullptr, nullptr);
    metrics.us[1] += nativeClockUs() - started;
    checked(status, "graph_execute");
    Measure validation(5);
    for (const auto &[name, output] : outputs) {
      size_t count = 1;
      for (auto dimension : output.shape) count *= dimension;
      finite(output.data, count);
    }
  }

 private:
  QnnGraph(std::shared_ptr<QnnRuntime> runtime, const std::string &path)
      : runtime_(std::move(runtime)), mapping_(path) {
    if (!mapping_.data()) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_MAPPING_FAILED:" + std::to_string(mapping_.error()));
    metrics.bytes[0] += mapping_.size();
  }
  template <typename Info> void setMetadata(const Info &info, const std::string &name) {
    if (!info.graphName || name != info.graphName || !info.numGraphInputs || !info.numGraphOutputs ||
        !info.graphInputs || !info.graphOutputs || info.numGraphInputs > 32 || info.numGraphOutputs > 16)
      throw std::runtime_error("ANIMA_FLEXIBLE_QNN_GRAPH_INVALID");
    inputs_.assign(info.graphInputs, info.graphInputs + info.numGraphInputs);
    outputs_.assign(info.graphOutputs, info.graphOutputs + info.numGraphOutputs);
    for (const auto *tensors : {&inputs_, &outputs_}) {
      std::set<std::string> names;
      for (const auto &tensor : *tensors) {
        const char *tensor_name = tensor.version == QNN_TENSOR_VERSION_1 ? tensor.v1.name :
                                  tensor.version == QNN_TENSOR_VERSION_2 ? tensor.v2.name : nullptr;
        if (!tensor_name || !names.insert(tensor_name).second)
          throw std::runtime_error("ANIMA_FLEXIBLE_QNN_TENSOR_NAME_INVALID");
      }
    }
  }
  template <typename Info> void graphMetadata(const Info &info, const std::string &name) {
    if (info.numGraphs != 1 || !info.graphs) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_GRAPH_COUNT_INVALID");
    const auto &graph = info.graphs[0];
    switch (graph.version) {
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_1: setMetadata(graph.graphInfoV1, name); break;
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_2: setMetadata(graph.graphInfoV2, name); break;
      case QNN_SYSTEM_CONTEXT_GRAPH_INFO_VERSION_3: setMetadata(graph.graphInfoV3, name); break;
      default: throw std::runtime_error("ANIMA_FLEXIBLE_QNN_METADATA_VERSION_INVALID");
    }
  }
  void initialize(const std::string &name) {
    checked(runtime_->system_.systemContextCreate(&system_context_), "system_context_create");
    const QnnSystemContext_BinaryInfo_t *info = nullptr;
    Qnn_ContextBinarySize_t bytes = 0;
    checked(runtime_->system_.systemContextGetBinaryInfo(system_context_, const_cast<uint8_t *>(mapping_.data()),
                                                        mapping_.size(), &info, &bytes), "binary_info");
    if (!info) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_METADATA_MISSING");
    switch (info->version) {
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_1: graphMetadata(info->contextBinaryInfoV1, name); break;
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_2: graphMetadata(info->contextBinaryInfoV2, name); break;
      case QNN_SYSTEM_CONTEXT_BINARY_INFO_VERSION_3: graphMetadata(info->contextBinaryInfoV3, name); break;
      default: throw std::runtime_error("ANIMA_FLEXIBLE_QNN_METADATA_VERSION_INVALID");
    }
    checked(runtime_->api_.contextCreateFromBinary(runtime_->backend_, runtime_->device_, nullptr,
                const_cast<uint8_t *>(mapping_.data()), mapping_.size(), &context_, nullptr), "context_create");
    checked(runtime_->api_.graphRetrieve(context_, name.c_str(), &graph_), "graph_retrieve");
  }
  template <typename Tensor, typename Views> static void bindTyped(Tensor &tensor, const Views &views, bool input) {
    if (!tensor.name || tensor.dataType != QNN_DATATYPE_FLOAT_32 ||
        tensor.dataFormat != QNN_TENSOR_DATA_FORMAT_DENSE || !tensor.rank || tensor.rank > 8 || !tensor.dimensions)
      throw std::runtime_error("ANIMA_FLEXIBLE_QNN_TENSOR_INVALID");
    const auto found = views.find(tensor.name);
    if (found == views.end() || found->second.shape.size() != tensor.rank || !found->second.data)
      throw std::runtime_error("ANIMA_FLEXIBLE_QNN_TENSOR_NAME_INVALID");
    size_t count = 1;
    for (uint32_t axis = 0; axis < tensor.rank; ++axis) {
      if (!tensor.dimensions[axis] || tensor.dimensions[axis] != found->second.shape[axis] ||
          count > std::numeric_limits<uint32_t>::max() / 4 / tensor.dimensions[axis])
        throw std::runtime_error("ANIMA_FLEXIBLE_QNN_TENSOR_SHAPE_INVALID");
      count *= tensor.dimensions[axis];
    }
    if (input) finite(found->second.data, count);
    tensor.memType = QNN_TENSORMEMTYPE_RAW;
    tensor.clientBuf = {const_cast<float *>(found->second.data), static_cast<uint32_t>(count * 4)};
  }
  template <typename Views> static void bind(Qnn_Tensor_t &tensor, const Views &views, bool input) {
    if (tensor.version == QNN_TENSOR_VERSION_1) bindTyped(tensor.v1, views, input);
    else if (tensor.version == QNN_TENSOR_VERSION_2) {
      if (tensor.v2.rank > 8) throw std::runtime_error("ANIMA_FLEXIBLE_QNN_TENSOR_INVALID");
      for (uint32_t axis = 0; axis < tensor.v2.rank; ++axis)
        if (tensor.v2.isDynamicDimensions && tensor.v2.isDynamicDimensions[axis])
          throw std::runtime_error("ANIMA_FLEXIBLE_QNN_DYNAMIC_TENSOR_UNEXPECTED");
      bindTyped(tensor.v2, views, input);
    } else throw std::runtime_error("ANIMA_FLEXIBLE_QNN_TENSOR_VERSION_INVALID");
  }
  std::shared_ptr<QnnRuntime> runtime_;
  NativeMappedContext mapping_;
  QnnSystemContext_Handle_t system_context_ = nullptr;
  Qnn_ContextHandle_t context_ = nullptr;
  Qnn_GraphHandle_t graph_ = nullptr;
  std::vector<Qnn_Tensor_t> inputs_, outputs_;
  bool counted_ = false;
};
}  // namespace kiyori::anima_qnn::flexible
