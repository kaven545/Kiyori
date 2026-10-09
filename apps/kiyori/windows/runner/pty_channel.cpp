#include "pty_channel.h"
#include "pty_session.h"
#include <flutter/standard_method_codec.h>
#include <functional>
#include <algorithm>
#include <map>
#include <set>
#include <thread>
#include <deque>

namespace {
using Value = flutter::EncodableValue;
using Map = flutter::EncodableMap;
using Result = flutter::MethodResult<Value>;
const Value* Field(const Map& fields, const char* key) {
  auto found = fields.find(Value(key));
  return found == fields.end() ? nullptr : &found->second;
}
std::string Text(const Map& fields, const char* key) {
  const auto* value = Field(fields, key);
  const auto* text = value ? std::get_if<std::string>(value) : nullptr;
  return text ? *text : std::string{};
}
int64_t Number(const Map& fields, const char* key) {
  const auto* value = Field(fields, key);
  if (value) {
    if (const auto* number = std::get_if<int32_t>(value)) return *number;
    if (const auto* number = std::get_if<int64_t>(value)) return *number;
  }
  return -1;
}
bool Exact(const Map& fields, std::set<std::string> names) {
  names.insert("protocolVersion");
  if (fields.size() != names.size()) return false;
  for (const auto& entry : fields) {
    const auto* key = std::get_if<std::string>(&entry.first);
    if (!key || !names.count(*key)) return false;
  }
  return Number(fields, "protocolVersion") == 1;
}
std::string Identity() {
  GUID guid{};
  wchar_t text[40]{};
  if (FAILED(CoCreateGuid(&guid)) || !StringFromGUID2(guid, text, 40)) return {};
  std::string result;
  for (const wchar_t* current = text; *current; ++current) result.push_back(static_cast<char>(*current));
  return result;
}
bool Sequence(const std::string& request, int64_t& last) {
  const std::string prefix = "request-";
  if (request.compare(0, prefix.size(), prefix) != 0) return false;
  auto digits = request.substr(prefix.size());
  if (digits.empty() || digits.size() > 19 || digits.front() == '0') return false;
  int64_t value = 0;
  for (const auto digit : digits) {
    if (digit < '0' || digit > '9' || value > (INT64_MAX - (digit - '0')) / 10) return false;
    value = value * 10 + digit - '0';
  }
  if (value <= last) return false;
  last = value;
  return true;
}
// 关闭绑定后尚未退出的会话仍占容量，避免反复关闭/打开累积阻塞 OS 工作。
std::atomic_int live_sessions{0};
struct Session : std::enable_shared_from_this<Session> {
  Session() { ++live_sessions; }
  ~Session() { native.reset(); --live_sessions; }
  std::shared_ptr<kiyori::PtySession> native;
  std::mutex mutex;
  std::deque<std::function<void()>> queue;
  bool running = false;
  // 在主线程受理顺序入队，单 worker 执行；互斥 Write 只能防交错，不能保证键入顺序。
  bool Enqueue(std::function<void()> work) {
    std::lock_guard<std::mutex> lock(mutex);
    queue.push_back(std::move(work));
    if (running) return true;
    running = true;
    try {
      std::thread([self = shared_from_this()] {
        while (true) {
          std::function<void()> next;
          {
            std::lock_guard<std::mutex> lock(self->mutex);
            if (self->queue.empty()) { self->running = false; return; }
            next = std::move(self->queue.front()); self->queue.pop_front();
          }
          next();
        }
      }).detach();
    } catch (...) { running = false; queue.pop_back(); return false; }
    return true;
  }
};
}  // namespace

struct KiyoriPtyChannel::State {
  struct Operation {
    std::unique_ptr<Result> result;
    std::string request;
    std::string resource;
    std::mutex mutex;
    bool done = false;
    std::string error;
    Map data;
    std::shared_ptr<Session> session;
    bool opening = false;
  };
  struct Binding {
    std::string generation;
    int64_t sequence = 0;
    std::map<std::string, std::shared_ptr<Session>> sessions;
    std::map<std::string, std::shared_ptr<Operation>> operations;
  };
  struct Cleanup {
    std::unique_ptr<Result> result;
    std::mutex mutex;
    size_t pending = 0;
    bool failed = false;
    std::string generation;
  };
  HWND window = nullptr;
  UINT_PTR timer = 0;
  bool closed = false;
  std::map<std::string, std::shared_ptr<Binding>> bindings;
  std::vector<std::shared_ptr<Cleanup>> cleanups;

  Map Base(const std::shared_ptr<Binding>& binding, const std::string& request = {}) {
    Map fields{{Value("protocolVersion"), Value(1)}, {Value("bindingGeneration"), Value(binding->generation)}};
    if (!request.empty()) fields[Value("requestId")] = Value(request);
    return fields;
  }
  void CloseBinding(const std::shared_ptr<Binding>& binding, std::unique_ptr<Result> result = nullptr) {
    bindings.erase(binding->generation);
    std::set<std::shared_ptr<Session>> sessions;
    for (const auto& entry : binding->sessions) {
      entry.second->native->RequestClose();
      sessions.insert(entry.second);
    }
    for (const auto& entry : binding->operations) {
      entry.second->result->Error("binding_closed", "PTY binding closed before acknowledgement");
      sessions.insert(entry.second->session);
      // worker owns its OS results; Poll no longer touches this binding or its messenger.
    }
    binding->sessions.clear();
    binding->operations.clear();
    auto cleanup = std::make_shared<Cleanup>();
    cleanup->result = std::move(result);
    cleanup->generation = binding->generation;
    cleanup->pending = sessions.size();
    if (cleanup->result) {
      cleanups.push_back(cleanup);
      if (!timer) timer = SetTimer(window, reinterpret_cast<UINT_PTR>(this), 16, nullptr);
    }
    for (const auto& session : sessions) {
      if (!session->Enqueue([session, cleanup] {
        std::string error;
        try { if (session->native) session->native->Close(error); }
        catch (...) { error = "cleanup_unconfirmed"; }
        std::lock_guard<std::mutex> lock(cleanup->mutex);
        cleanup->failed |= !error.empty();
        --cleanup->pending;
      })) {
        std::lock_guard<std::mutex> lock(cleanup->mutex);
        cleanup->failed = true; --cleanup->pending;
      }
    }
    if (cleanup->result && !timer) {
      cleanup->result->Error("cleanup_unconfirmed", "PTY completion dispatcher unavailable");
      cleanup->result.reset();
    }
  }
  void Start(const std::shared_ptr<Binding>& binding, const std::shared_ptr<Operation>& operation,
             std::function<void(Operation&)> work) {
    if (!timer) timer = SetTimer(window, reinterpret_cast<UINT_PTR>(this), 16, nullptr);
    if (!timer) {
      // closeSession 已撤销资源，但启动失败时仍保留 owner，交由 binding 清理。
      if (!operation->opening) binding->sessions[operation->resource] = operation->session;
      operation->result->Error("unavailable", "PTY completion dispatcher unavailable"); return;
    }
    binding->operations[operation->request] = operation;
    if (!operation->session->Enqueue([operation, work = std::move(work)] {
        try { work(*operation); }
        catch (...) { operation->error = "operation_failed"; }
        std::lock_guard<std::mutex> lock(operation->mutex);
        operation->done = true;
      })) {
      binding->operations.erase(operation->request);
      if (!operation->opening) binding->sessions[operation->resource] = operation->session;
      operation->result->Error("unavailable", "PTY worker unavailable");
    }
  }
  void Handle(const flutter::MethodCall<Value>& call, std::unique_ptr<Result> result) {
    if (closed) { result->Error("bridge_closed", "PTY bridge closed"); return; }
    const auto* fields = call.arguments() ? std::get_if<Map>(call.arguments()) : nullptr;
    std::set<std::string> expected;
    const auto method = call.method_name();
    if (method == "openBinding") expected = {};
    else if (method == "closeBinding") expected = {"bindingGeneration"};
    else if (method == "createSession") expected = {"bindingGeneration", "requestId", "columns", "rows"};
    else if (method == "read" || method == "closeSession") expected = {"bindingGeneration", "requestId", "resourceId"};
    else if (method == "write") expected = {"bindingGeneration", "requestId", "resourceId", "inputBytes"};
    else if (method == "resize") expected = {"bindingGeneration", "requestId", "resourceId", "columns", "rows"};
    else { result->NotImplemented(); return; }
    if (!fields || !Exact(*fields, expected)) { result->Error("protocol_mismatch", "PTY requires protocol 1 and exact fields"); return; }
    if (method == "openBinding") {
      if (bindings.size() + cleanups.size() >= 8) { result->Error("resource_limit", "Too many PTY bindings including cleanup"); return; }
      auto binding = std::make_shared<Binding>();
      binding->generation = Identity();
      if (binding->generation.empty()) { result->Error("unavailable", "PTY binding identity unavailable"); return; }
      bindings[binding->generation] = binding;
      result->Success(Value(Base(binding))); return;
    }
    const auto found = bindings.find(Text(*fields, "bindingGeneration"));
    if (found == bindings.end()) { result->Error("stale_binding", "PTY binding is closed"); return; }
    auto binding = found->second;
    if (method == "closeBinding") { CloseBinding(binding, std::move(result)); return; }
    const auto request = Text(*fields, "requestId");
    if (!Sequence(request, binding->sequence)) { result->Error("invalid_request", "PTY request is invalid or reused"); return; }
    const auto columns = Number(*fields, "columns"), rows = Number(*fields, "rows");
    if ((method == "createSession" || method == "resize") &&
        (columns > 512 || rows > 256 || !kiyori::PtySession::ValidSize(static_cast<int>(columns), static_cast<int>(rows)))) {
      result->Error("invalid_size", "PTY dimensions exceed supported limits"); return;
    }
    std::shared_ptr<Session> session;
    const auto resource = Text(*fields, "resourceId");
    if (method != "createSession") {
      const auto current = binding->sessions.find(resource);
      if (current == binding->sessions.end()) { result->Error("stale_resource", "PTY session closed or belongs to another binding"); return; }
      session = current->second;
    }
    if (method == "read") {
      const auto frame = session->native->Read();
      if (!frame.error.empty()) { result->Error(frame.error, "PTY output failed"); return; }
      auto response = Base(binding, request);
      response[Value("resourceId")] = Value(resource);
      response[Value("sequence")] = Value(frame.sequence);
      response[Value("outputBytes")] = Value(frame.bytes);
      response[Value("eof")] = Value(frame.eof);
      response[Value("exited")] = Value(frame.exited);
      response[Value("exitCode")] = frame.exited ? Value(frame.exit_code) : Value();
      result->Success(Value(response)); return;
    }
    if (method != "closeSession" && binding->operations.size() >= 8) {
      result->Error("resource_limit", "Too many pending PTY operations"); return;
    }
    auto operation = std::make_shared<Operation>();
    operation->result = std::move(result);
    operation->request = request;
    operation->resource = resource;
    operation->session = session;
    if (method == "createSession") {
      if (live_sessions.load() >= 8) { operation->result->Error("resource_limit", "Too many live PTY sessions"); return; }
      operation->opening = true;
      operation->resource = Identity();
      if (operation->resource.empty()) { operation->result->Error("unavailable", "PTY resource identity unavailable"); return; }
      operation->session = std::make_shared<Session>();
      Start(binding, operation, [columns, rows](Operation& task) {
        task.session->native = kiyori::PtySession::Open(static_cast<int>(columns), static_cast<int>(rows), task.error);
        task.data[Value("shell")] = Value("cmd");
      });
    } else if (method == "closeSession") {
      binding->sessions.erase(resource);
      session->native->RequestClose();
      Start(binding, operation, [](Operation& task) {
        task.session->native->Close(task.error);
        task.data[Value("settled")] = Value(task.error.empty());
      });
    } else if (method == "resize") {
      Start(binding, operation, [columns, rows](Operation& task) {
        task.session->native->Resize(static_cast<int>(columns), static_cast<int>(rows), task.error);
      });
    } else {
      const auto* value = Field(*fields, "inputBytes");
      const auto* bytes = value ? std::get_if<std::vector<uint8_t>>(value) : nullptr;
      if (!bytes || bytes->empty() || bytes->size() > 65536 || std::find(bytes->begin(), bytes->end(), 0) != bytes->end()) {
        operation->result->Error("invalid_input", "PTY input must be bounded non-NUL bytes"); return;
      }
      auto input = *bytes;
      Start(binding, operation, [input = std::move(input)](Operation& task) {
        task.session->native->Write(input, task.error);
        task.data[Value("byteCount")] = Value(static_cast<int64_t>(input.size()));
      });
    }
  }
  void Poll() {
    bool pending = false;
    for (auto it = cleanups.begin(); it != cleanups.end();) {
      auto cleanup = *it;
      std::lock_guard<std::mutex> lock(cleanup->mutex);
      if (cleanup->pending) { pending = true; ++it; continue; }
      if (cleanup->result) {
        if (cleanup->failed) cleanup->result->Error("cleanup_unconfirmed", "PTY process tree cleanup unconfirmed");
        else cleanup->result->Success(Value(Map{{Value("protocolVersion"), Value(1)},
          {Value("bindingGeneration"), Value(cleanup->generation)}, {Value("settled"), Value(true)}}));
      }
      it = cleanups.erase(it);
    }
    for (const auto& binding_entry : bindings) {
      const auto binding = binding_entry.second;
      auto operations = binding->operations;
      for (const auto& entry : operations) {
        auto task = entry.second;
        std::lock_guard<std::mutex> lock(task->mutex);
        if (!task->done) { pending = true; continue; }
        if (task->error.empty()) {
          if (task->opening) binding->sessions[task->resource] = task->session;
          auto response = Base(binding, task->request);
          response[Value("resourceId")] = Value(task->resource);
          response.insert(task->data.begin(), task->data.end());
          task->result->Success(Value(response));
        } else { task->result->Error(task->error, "PTY operation could not be completed"); }
        binding->operations.erase(task->request);
      }
    }
    if (!pending && timer) { KillTimer(window, timer); timer = 0; }
  }
};

KiyoriPtyChannel::KiyoriPtyChannel(HWND window, flutter::BinaryMessenger* messenger)
    : state_(std::make_shared<State>()) {
  state_->window = window;
  channel_ = std::make_unique<flutter::MethodChannel<Value>>(messenger, "kiyori/pty/v1", &flutter::StandardMethodCodec::GetInstance());
  auto state = state_;
  channel_->SetMethodCallHandler([state](const auto& call, auto result) { state->Handle(call, std::move(result)); });
}
KiyoriPtyChannel::~KiyoriPtyChannel() {
  channel_->SetMethodCallHandler(nullptr);
  state_->closed = true;
  auto bindings = state_->bindings;
  for (const auto& entry : bindings) state_->CloseBinding(entry.second);
  for (const auto& cleanup : state_->cleanups) {
    if (cleanup->result) { cleanup->result->Error("bridge_closed", "PTY bridge destroyed before cleanup acknowledgement"); cleanup->result.reset(); }
  }
  state_->cleanups.clear();
  if (state_->timer) KillTimer(state_->window, state_->timer);
}
bool KiyoriPtyChannel::HandleMessage(UINT message, WPARAM wparam) {
  if (message != WM_TIMER || !state_->timer || wparam != state_->timer) return false;
  state_->Poll(); return true;
}
