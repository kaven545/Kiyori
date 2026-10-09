#include "file_access_channel.h"

#include <flutter/standard_method_codec.h>
#include <shobjidl.h>
#include <wrl/client.h>

#include <map>
#include <mutex>
#include <set>
#include <thread>
#include <utility>

#include "file_access_reader.h"

namespace {
using Value = flutter::EncodableValue;
using Map = flutter::EncodableMap;
using Result = flutter::MethodResult<Value>;
using Microsoft::WRL::ComPtr;

std::string StringField(const Map& fields, const char* key) {
  const auto found = fields.find(Value(key));
  if (found == fields.end()) return {};
  const auto* value = std::get_if<std::string>(&found->second);
  return value ? *value : std::string{};
}
std::string Utf8(const wchar_t* text) {
  const int count = WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, text, -1,
                                       nullptr, 0, nullptr, nullptr);
  if (count <= 0) return {};
  std::string value(count, '\0');
  WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, text, -1, value.data(), count,
                      nullptr, nullptr);
  value.pop_back();
  return value;
}
std::string Identity() {
  GUID guid{};
  if (FAILED(CoCreateGuid(&guid))) return {};
  wchar_t text[40]{};
  if (!StringFromGUID2(guid, text, 40)) return {};
  return Utf8(text);
}
}  // namespace

struct KiyoriFileAccessChannel::State {
  struct Operation {
    std::string request;
    std::string resource;
    std::unique_ptr<Result> result;
    std::atomic_bool cancelled{false};
    std::mutex mutex;
    bool done = false;
    kiyori::TextRead read;
  };
  struct Binding {
    std::string generation;
    std::map<std::string, std::shared_ptr<kiyori::SelectedFile>> resources;
    std::map<std::string, std::shared_ptr<Operation>> operations;
  };
  HWND window;
  UINT_PTR timer = 0;
  bool closed = false;
  // 已释放的请求仍可能正在退出 IO；不能通过反复 release 绕过真实 worker 上限。
  std::shared_ptr<std::atomic_int> workers = std::make_shared<std::atomic_int>(0);
  std::map<std::string, std::shared_ptr<Binding>> bindings;
  std::shared_ptr<Binding> picker_binding;
  ComPtr<IFileOpenDialog> picker;

  bool Active(const std::shared_ptr<Binding>& binding,
              const std::shared_ptr<Operation>& operation) const {
    const auto found = bindings.find(binding->generation);
    const auto request = binding->operations.find(operation->request);
    return !closed && found != bindings.end() && found->second == binding &&
        request != binding->operations.end() && request->second == operation;
  }
  Map Base(const Binding& binding) const {
    return {{Value("protocolVersion"), Value(1)},
            {Value("bindingGeneration"), Value(binding.generation)}};
  }
  void Complete(const std::shared_ptr<Binding>& binding,
                const std::shared_ptr<Operation>& operation, Map fields) {
    if (!Active(binding, operation)) return;
    fields.merge(Base(*binding));
    fields.emplace(Value("requestId"), Value(operation->request));
    binding->operations.erase(operation->request);
    auto result = std::move(operation->result);
    result->Success(Value(fields));
  }
  void Fail(const std::shared_ptr<Binding>& binding,
            const std::shared_ptr<Operation>& operation, const char* code) {
    if (!Active(binding, operation)) return;
    binding->operations.erase(operation->request);
    auto result = std::move(operation->result);
    result->Error(code, "File access operation could not be completed");
  }
  bool CloseBinding(const std::shared_ptr<Binding>& binding) {
    bool cleaned = true;
    if (picker_binding == binding && picker) {
      cleaned = SUCCEEDED(picker->Close(HRESULT_FROM_WIN32(ERROR_CANCELLED)));
    }
    auto operations = binding->operations;
    for (const auto& entry : operations) {
      entry.second->cancelled.store(true);
      Fail(binding, entry.second, "binding_closed");
    }
    binding->resources.clear();
    bindings.erase(binding->generation);
    return cleaned;
  }
  void Select(const std::shared_ptr<Binding>& binding,
              const std::shared_ptr<Operation>& operation) {
    if (picker) { Fail(binding, operation, "picker_busy"); return; }
    if (binding->resources.size() >= 16) { Fail(binding, operation, "resource_limit"); return; }
    ComPtr<IFileOpenDialog> dialog;
    HRESULT status = CoCreateInstance(CLSID_FileOpenDialog, nullptr, CLSCTX_INPROC_SERVER,
                                      IID_PPV_ARGS(&dialog));
    if (FAILED(status)) { Fail(binding, operation, "unsupported"); return; }
    FILEOPENDIALOGOPTIONS options{};
    status = dialog->GetOptions(&options);
    if (SUCCEEDED(status)) status = dialog->SetOptions(options | FOS_FORCEFILESYSTEM |
        FOS_FILEMUSTEXIST | FOS_PATHMUSTEXIST | FOS_NOCHANGEDIR | FOS_DONTADDTORECENT |
        FOS_NODEREFERENCELINKS);
    const COMDLG_FILTERSPEC filters[] = {{L"UTF-8 text", L"*.txt;*.md;*.json;*.csv;*.log;*.xml;*.yaml;*.yml"},
                                        {L"All files", L"*.*"}};
    if (SUCCEEDED(status)) status = dialog->SetFileTypes(2, filters);
    if (FAILED(status)) { Fail(binding, operation, "provider_failed"); return; }
    picker_binding = binding;
    picker = dialog;
    // Show 的 STA 模态循环继续泵窗口消息，closeBinding/窗口销毁可在同线程关闭对话框。
    // Method handler 捕获 shared State，销毁窗口期间 Show 返回不会访问已释放的 channel。
    status = dialog->Show(window);
    picker.Reset();
    picker_binding.reset();
    if (!Active(binding, operation)) return;
    if (status == HRESULT_FROM_WIN32(ERROR_CANCELLED)) {
      Complete(binding, operation, {{Value("cancelled"), Value(true)}}); return;
    }
    if (FAILED(status)) { Fail(binding, operation, "provider_failed"); return; }
    ComPtr<IShellItem> item;
    status = dialog->GetResult(&item);
    PWSTR path = nullptr;
    PWSTR name = nullptr;
    if (SUCCEEDED(status)) status = item->GetDisplayName(SIGDN_FILESYSPATH, &path);
    if (SUCCEEDED(status)) status = item->GetDisplayName(SIGDN_NORMALDISPLAY, &name);
    std::string error;
    auto file = SUCCEEDED(status) ? kiyori::OpenSelectedFile(path, error) : nullptr;
    const std::string display_name = name ? Utf8(name) : std::string{};
    CoTaskMemFree(path);
    CoTaskMemFree(name);
    if (!file || display_name.empty()) {
      Fail(binding, operation, error.empty() ? "invalid_resource" : error.c_str()); return;
    }
    if (binding->resources.size() >= 16) { Fail(binding, operation, "resource_limit"); return; }
    const auto resource = Identity();
    if (resource.empty()) { Fail(binding, operation, "provider_failed"); return; }
    binding->resources.emplace(resource, std::move(file));
    Complete(binding, operation, {{Value("cancelled"), Value(false)},
        {Value("resourceId"), Value(resource)}, {Value("displayName"), Value(display_name)}});
  }
  void Handle(const flutter::MethodCall<Value>& call, std::unique_ptr<Result> result) {
    if (closed) { result->Error("bridge_closed", "File access bridge is closed"); return; }
    const auto& method = call.method_name();
    std::set<std::string> expected{"protocolVersion"};
    if (method == "closeBinding") expected.insert("bindingGeneration");
    else if (method == "selectTextFile" || method == "readText" || method == "release") {
      expected.insert("bindingGeneration"); expected.insert("requestId");
      if (method != "selectTextFile") expected.insert("resourceId");
    } else if (method != "openBinding") { result->NotImplemented(); return; }
    const auto* fields = call.arguments() ? std::get_if<Map>(call.arguments()) : nullptr;
    std::set<std::string> actual;
    if (fields) for (const auto& field : *fields) {
      const auto* key = std::get_if<std::string>(&field.first);
      if (key) actual.insert(*key);
    }
    const auto version = fields ? fields->find(Value("protocolVersion")) : Map::const_iterator{};
    if (!fields || actual != expected || fields->size() != expected.size() ||
        version == fields->end() || !std::holds_alternative<int32_t>(version->second) ||
        std::get<int32_t>(version->second) != 1) {
      result->Error("protocol_mismatch", "File access requires protocol 1 and exact fields"); return;
    }
    if (method == "openBinding") {
      if (bindings.size() >= 8) { result->Error("resource_limit", "Too many file bindings"); return; }
      auto binding = std::make_shared<Binding>();
      binding->generation = Identity();
      if (binding->generation.empty()) { result->Error("provider_failed", "Binding identity unavailable"); return; }
      bindings.emplace(binding->generation, binding);
      result->Success(Value(Base(*binding))); return;
    }
    const auto found = bindings.find(StringField(*fields, "bindingGeneration"));
    if (found == bindings.end()) { result->Error("stale_binding", "File binding is closed"); return; }
    auto binding = found->second;
    if (method == "closeBinding") {
      if (CloseBinding(binding)) result->Success();
      else result->Error("cleanup_failed", "File picker cleanup could not be confirmed");
      return;
    }
    const auto request = StringField(*fields, "requestId");
    const auto resource = StringField(*fields, "resourceId");
    if (request.empty() || request.size() > 64 || binding->operations.count(request)) {
      result->Error("invalid_request", "Invalid or duplicate request identity"); return;
    }
    if (method != "selectTextFile" && !binding->resources.count(resource)) {
      result->Error("stale_resource", "File resource is released or belongs to another binding"); return;
    }
    if (method != "release" && binding->operations.size() >= 4) {
      result->Error("resource_limit", "Too many active file operations"); return;
    }
    if (method == "readText" && workers->load() >= 32) {
      result->Error("resource_limit", "Too many pending file reads"); return;
    }
    auto operation = std::make_shared<Operation>();
    operation->request = request; operation->resource = resource;
    operation->result = std::move(result);
    binding->operations.emplace(request, operation);
    if (method == "selectTextFile") { Select(binding, operation); return; }
    if (method == "release") {
      auto operations = binding->operations;
      for (const auto& entry : operations) {
        if (entry.second != operation && entry.second->resource == resource) {
          entry.second->cancelled.store(true);
          Fail(binding, entry.second, "resource_released");
        }
      }
      binding->resources.erase(resource);
      Complete(binding, operation, {}); return;
    }
    auto file = binding->resources.at(resource);
    // 只在存在实际读取时轮询完成；空闲窗口不维持 50Hz 定时器。
    if (!timer) timer = SetTimer(window, reinterpret_cast<UINT_PTR>(this), 20, nullptr);
    if (!timer) { Fail(binding, operation, "unsupported"); return; }
    auto worker_count = workers;
    worker_count->fetch_add(1);
    try {
      // Worker 持有真实句柄，不触碰 Flutter/COM/窗口；主线程轮询发布并再次验证绑定。
      std::thread([operation, file, worker_count] {
        kiyori::TextRead output;
        try { output = kiyori::ReadSelectedText(*file, operation->cancelled); }
        catch (...) { output.error = "read_failed"; }
        std::lock_guard<std::mutex> lock(operation->mutex);
        operation->read = std::move(output);
        operation->done = true;
        worker_count->fetch_sub(1);
      }).detach();
    } catch (const std::exception&) {
      worker_count->fetch_sub(1);
      Fail(binding, operation, "read_failed");
    }
  }
  void Poll() {
    const auto current_bindings = bindings;
    for (const auto& binding_entry : current_bindings) {
      auto binding = binding_entry.second;
      auto operations = binding->operations;
      for (const auto& entry : operations) {
        auto operation = entry.second;
        std::lock_guard<std::mutex> lock(operation->mutex);
        if (!operation->done) continue;
        if (!operation->read.error.empty()) {
          Fail(binding, operation, operation->read.error.c_str());
        } else {
          const auto count = static_cast<int32_t>(operation->read.bytes.size());
          Complete(binding, operation, {{Value("resourceId"), Value(operation->resource)},
              {Value("byteCount"), Value(count)}, {Value("textBytes"), Value(operation->read.bytes)}});
        }
      }
    }
    bool reading = false;
    for (const auto& binding : bindings) {
      for (const auto& operation : binding.second->operations) {
        if (!operation.second->resource.empty()) reading = true;
      }
    }
    if (!reading && timer) {
      KillTimer(window, timer);
      timer = 0;
    }
  }
};

KiyoriFileAccessChannel::KiyoriFileAccessChannel(HWND window,
    flutter::BinaryMessenger* messenger) : state_(std::make_shared<State>()) {
  state_->window = window;
  channel_ = std::make_unique<flutter::MethodChannel<Value>>(messenger,
      "kiyori/file_access/v1", &flutter::StandardMethodCodec::GetInstance());
  auto state = state_;
  channel_->SetMethodCallHandler([state](const auto& call, auto result) {
    // 模态 Show 可重入窗口销毁并移除当前 handler；局部副本保持调用所需 state。
    auto active_state = state;
    active_state->Handle(call, std::move(result));
  });
}
KiyoriFileAccessChannel::~KiyoriFileAccessChannel() {
  channel_->SetMethodCallHandler(nullptr);
  auto bindings = state_->bindings;
  for (const auto& entry : bindings) {
    if (!state_->CloseBinding(entry.second)) {
      OutputDebugStringW(L"Kiyori file picker cleanup could not be confirmed\n");
    }
  }
  state_->closed = true;
  if (state_->timer) KillTimer(state_->window, state_->timer);
}
bool KiyoriFileAccessChannel::HandleMessage(UINT message, WPARAM wparam) {
  if (!state_->timer || message != WM_TIMER || wparam != state_->timer) return false;
  state_->Poll();
  return true;
}
