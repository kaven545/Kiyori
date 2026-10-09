#include "pty_session.h"

#include <algorithm>
#include <array>
#include <chrono>
#include <cwchar>
#include <stdexcept>

namespace kiyori {
namespace {
constexpr size_t kQueueLimit = 1024 * 1024;
constexpr size_t kFrameLimit = 65536;
bool Valid(HANDLE handle) { return handle && handle != INVALID_HANDLE_VALUE; }
void CloseHandleIf(HANDLE& handle) {
  if (handle && handle != INVALID_HANDLE_VALUE) CloseHandle(handle);
  handle = INVALID_HANDLE_VALUE;
}

// ConPTY 得到同步 client 端；宿主端支持 overlapped 与可取消等待，避免强杀 IO 线程。
bool Pipe(bool host_reads, HANDLE& host, HANDLE& client) {
  GUID guid{};
  if (FAILED(CoCreateGuid(&guid))) return false;
  wchar_t id[40]{};
  if (!StringFromGUID2(guid, id, 40)) return false;
  const auto name = std::wstring(L"\\\\.\\pipe\\kiyori-pty-") + id;
  host = CreateNamedPipeW(name.c_str(), (host_reads ? PIPE_ACCESS_INBOUND : PIPE_ACCESS_OUTBOUND) |
      FILE_FLAG_OVERLAPPED | FILE_FLAG_FIRST_PIPE_INSTANCE,
      PIPE_TYPE_BYTE | PIPE_READMODE_BYTE | PIPE_WAIT | PIPE_REJECT_REMOTE_CLIENTS,
      1, 65536, 65536, 0, nullptr);
  if (host == INVALID_HANDLE_VALUE) return false;
  client = CreateFileW(name.c_str(), host_reads ? GENERIC_WRITE : GENERIC_READ,
      0, nullptr, OPEN_EXISTING, 0, nullptr);
  if (client == INVALID_HANDLE_VALUE) return false;
  OVERLAPPED connect{};
  connect.hEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
  if (!connect.hEvent) return false;
  const BOOL connected = ConnectNamedPipe(host, &connect);
  const DWORD status = connected ? ERROR_SUCCESS : GetLastError();
  bool success = connected || status == ERROR_PIPE_CONNECTED;
  if (status == ERROR_IO_PENDING) {
    DWORD ignored = 0;
    success = GetOverlappedResult(host, &connect, &ignored, TRUE) != FALSE;
  }
  CloseHandle(connect.hEvent);
  return success;
}

bool Io(HANDLE handle, bool read, uint8_t* bytes, DWORD count, HANDLE cancel,
        DWORD& transferred, DWORD& error) {
  OVERLAPPED operation{};
  operation.hEvent = CreateEventW(nullptr, TRUE, FALSE, nullptr);
  if (!operation.hEvent) { error = GetLastError(); return false; }
  const BOOL immediate = read ? ReadFile(handle, bytes, count, &transferred, &operation)
                             : WriteFile(handle, bytes, count, &transferred, &operation);
  error = immediate ? ERROR_SUCCESS : GetLastError();
  bool success = immediate != FALSE;
  if (error == ERROR_IO_PENDING) {
    HANDLE events[]{operation.hEvent, cancel};
    const DWORD waiting = WaitForMultipleObjects(2, events, FALSE, INFINITE);
    if (waiting != WAIT_OBJECT_0) CancelIoEx(handle, &operation);
    // 无论取消/失败都等待 OS 交还 buffer，OVERLAPPED/event 才能退出栈。
    success = GetOverlappedResult(handle, &operation, &transferred, TRUE) != FALSE;
    error = success ? ERROR_SUCCESS : GetLastError();
  }
  CloseHandle(operation.hEvent);
  return success;
}
}  // namespace

bool PtySession::ValidSize(int columns, int rows) {
  return columns >= 2 && columns <= 512 && rows >= 2 && rows <= 256;
}
std::shared_ptr<PtySession> PtySession::Open(int columns, int rows, std::string& error) {
  if (!ValidSize(columns, rows)) { error = "invalid_size"; return nullptr; }
  auto session = std::shared_ptr<PtySession>(new PtySession());
  if (!session->Start(columns, rows, error)) return nullptr;
  return session;
}
bool PtySession::Start(int columns, int rows, std::string& error) {
  closing_event_ = CreateEventW(nullptr, TRUE, FALSE, nullptr);
  reader_stop_ = CreateEventW(nullptr, TRUE, FALSE, nullptr);
  HANDLE input_read = INVALID_HANDLE_VALUE, output_write = INVALID_HANDLE_VALUE;
  if (!closing_event_ || !reader_stop_ || !Pipe(false, input_, input_read) || !Pipe(true, output_, output_write)) {
    CloseHandleIf(input_read); CloseHandleIf(output_write); error = "pipe_failed"; return false;
  }
  const HRESULT status = CreatePseudoConsole(COORD{static_cast<SHORT>(columns), static_cast<SHORT>(rows)},
      input_read, output_write, 0, &console_);
  CloseHandleIf(input_read); CloseHandleIf(output_write);
  if (FAILED(status)) { error = "pty_unavailable"; return false; }
  // 启动/关闭期间也持续抽取最后一帧，避免旧 Windows ClosePseudoConsole 同步死锁。
  try { reader_ = std::thread([this] { ReadLoop(); }); }
  catch (...) { error = "reader_failed"; return false; }
  job_ = CreateJobObjectW(nullptr, nullptr);
  JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits{};
  limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
  if (!job_ || !SetInformationJobObject(job_, JobObjectExtendedLimitInformation, &limits, sizeof(limits))) {
    error = "process_group_failed"; return false;
  }
  SIZE_T required = 0;
  InitializeProcThreadAttributeList(nullptr, 1, 0, &required);
  std::vector<uint8_t> storage(required);
  auto attributes = reinterpret_cast<LPPROC_THREAD_ATTRIBUTE_LIST>(storage.data());
  if (!InitializeProcThreadAttributeList(attributes, 1, 0, &required)) { error = "startup_failed"; return false; }
  const BOOL configured = UpdateProcThreadAttribute(attributes, 0, PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE,
      console_, sizeof(console_), nullptr, nullptr);
  wchar_t system[MAX_PATH]{};
  const UINT system_size = GetSystemDirectoryW(system, MAX_PATH);
  // 固定系统 shell，显式 application 参数，不接受搜索路径/调用方 command line 注入。
  const auto shell = std::wstring(system) + L"\\cmd.exe";
  std::wstring command = L"\"" + shell + L"\" /d /q";
  STARTUPINFOEXW startup{};
  startup.StartupInfo.cb = sizeof(startup);
  // 控制台启动宿主时，默认复制父 std handles 会把 cmd 输出送回父 console。
  // 让 pseudoconsole 为 client 提供终端句柄，不继承宿主 std handles。
  startup.StartupInfo.dwFlags = STARTF_USESTDHANDLES;
  startup.lpAttributeList = attributes;
  PROCESS_INFORMATION process{};
  const BOOL created = configured && system_size && system_size < MAX_PATH &&
      CreateProcessW(shell.c_str(), command.data(), nullptr, nullptr, FALSE,
          EXTENDED_STARTUPINFO_PRESENT | CREATE_SUSPENDED, nullptr, nullptr, &startup.StartupInfo, &process);
  DeleteProcThreadAttributeList(attributes);
  if (!created) { error = "spawn_failed"; return false; }
  process_ = process.hProcess;
  const BOOL assigned = AssignProcessToJobObject(job_, process_);
  const DWORD resumed = assigned ? ResumeThread(process.hThread) : static_cast<DWORD>(-1);
  CloseHandle(process.hThread);
  if (!assigned || resumed == static_cast<DWORD>(-1)) {
    TerminateProcess(process_, 1); error = "process_group_failed"; return false;
  }
  return true;
}

void PtySession::ReadLoop() {
  std::array<uint8_t, 16384> bytes{};
  while (true) {
    DWORD count = 0, error = 0;
    if (!Io(output_, true, bytes.data(), static_cast<DWORD>(bytes.size()), reader_stop_, count, error) || !count) {
      std::lock_guard<std::mutex> lock(queue_mutex_);
      if (error != ERROR_SUCCESS && error != ERROR_BROKEN_PIPE && error != ERROR_PIPE_NOT_CONNECTED &&
          !(closing_ && error == ERROR_OPERATION_ABORTED)) read_error_ = "output_failed";
      eof_ = true;
      return;
    }
    std::unique_lock<std::mutex> lock(queue_mutex_);
    queue_space_.wait(lock, [&] { return closing_ || queued_bytes_ + count <= kQueueLimit; });
    // 明确关闭屏幕消费者后仅 drain，不再发布用户已撤销的末尾屏幕帧。
    if (closing_) continue;
    output_queue_.emplace_back(bytes.begin(), bytes.begin() + count);
    queued_bytes_ += count;
  }
}

bool PtySession::Write(const std::vector<uint8_t>& bytes, std::string& error) {
  if (bytes.empty() || bytes.size() > kFrameLimit || std::find(bytes.begin(), bytes.end(), 0) != bytes.end()) {
    error = "invalid_input"; return false;
  }
  std::lock_guard<std::mutex> lock(writer_mutex_);
  if (closing_) { error = "session_closed"; return false; }
  size_t offset = 0;
  while (offset < bytes.size()) {
    DWORD count = 0, status = 0;
    if (!Io(input_, false, const_cast<uint8_t*>(bytes.data() + offset),
        static_cast<DWORD>(bytes.size() - offset), closing_event_, count, status) || !count) {
      error = closing_ ? "session_closed" : "input_failed"; return false;
    }
    offset += count;
  }
  return true;
}
bool PtySession::Resize(int columns, int rows, std::string& error) {
  if (!ValidSize(columns, rows)) { error = "invalid_size"; return false; }
  std::lock_guard<std::mutex> lock(control_mutex_);
  if (closing_ || !console_) { error = "session_closed"; return false; }
  if (FAILED(ResizePseudoConsole(console_, COORD{static_cast<SHORT>(columns), static_cast<SHORT>(rows)}))) {
    error = "resize_failed"; return false;
  }
  return true;
}
PtyFrame PtySession::Read() {
  PtyFrame frame;
  std::lock_guard<std::mutex> lock(queue_mutex_);
  while (!output_queue_.empty() && frame.bytes.size() + output_queue_.front().size() <= kFrameLimit) {
    const auto& bytes = output_queue_.front();
    frame.bytes.insert(frame.bytes.end(), bytes.begin(), bytes.end());
    queued_bytes_ -= bytes.size();
    output_queue_.pop_front();
  }
  queue_space_.notify_all();
  frame.sequence = ++sequence_;
  frame.eof = eof_ && output_queue_.empty();
  frame.error = read_error_;
  std::lock_guard<std::mutex> process_lock(process_mutex_);
  if (Valid(process_) && WaitForSingleObject(process_, 0) == WAIT_OBJECT_0) {
    DWORD code = 0;
    if (GetExitCodeProcess(process_, &code)) { frame.exited = true; frame.exit_code = code; }
  }
  return frame;
}
void PtySession::RequestClose() {
  closing_ = true;
  if (closing_event_) SetEvent(closing_event_);
  queue_space_.notify_all();
}
bool PtySession::Close(std::string& error) {
  RequestClose();
  std::lock_guard<std::mutex> control(control_mutex_);
  // Job 的 ActiveProcesses=0 可早于进程对象发出退出信号；保留真实子进程句柄验收退出。
  struct ProcessHandles {
    std::vector<HANDLE> values;
    ~ProcessHandles() { for (const auto handle : values) CloseHandle(handle); }
  } children;
  if (Valid(job_)) {
    size_t capacity = 128;
    while (true) {
      std::vector<uint8_t> storage(sizeof(JOBOBJECT_BASIC_PROCESS_ID_LIST) + capacity * sizeof(ULONG_PTR));
      auto list = reinterpret_cast<JOBOBJECT_BASIC_PROCESS_ID_LIST*>(storage.data());
      const BOOL queried = QueryInformationJobObject(job_, JobObjectBasicProcessIdList, list,
          static_cast<DWORD>(storage.size()), nullptr);
      if (!queried) {
        if (GetLastError() == ERROR_MORE_DATA && capacity < 65536) {
          capacity = std::min<size_t>(65536, std::max(capacity * 2, static_cast<size_t>(list->NumberOfAssignedProcesses)));
          continue;
        }
        error = "cleanup_unconfirmed"; break;
      }
      for (DWORD i = 0; i < list->NumberOfProcessIdsInList; ++i) {
        HANDLE child = OpenProcess(SYNCHRONIZE, FALSE, static_cast<DWORD>(list->ProcessIdList[i]));
        if (child) children.values.push_back(child);
        else if (GetLastError() != ERROR_INVALID_PARAMETER) error = "cleanup_unconfirmed";
      }
      break;
    }
  }
  // 清理不是主线程操作；先结束真实进程树，再关闭 HPCON，reader 同时 drain。
  if (Valid(job_) && !TerminateJobObject(job_, 1)) error = "cleanup_unconfirmed";
  if (console_) { ClosePseudoConsole(console_); console_ = nullptr; }
  if (reader_stop_) SetEvent(reader_stop_);
  if (reader_.joinable()) reader_.join();
  std::lock_guard<std::mutex> writer(writer_mutex_);
  std::lock_guard<std::mutex> process_lock(process_mutex_);
  if (Valid(process_) && WaitForSingleObject(process_, 5000) != WAIT_OBJECT_0) error = "cleanup_unconfirmed";
  const auto children_deadline = std::chrono::steady_clock::now() + std::chrono::seconds(5);
  for (const auto child : children.values) {
    const auto remaining = std::max<int64_t>(0, std::chrono::duration_cast<std::chrono::milliseconds>(
        children_deadline - std::chrono::steady_clock::now()).count());
    if (WaitForSingleObject(child, static_cast<DWORD>(remaining)) != WAIT_OBJECT_0) error = "cleanup_unconfirmed";
  }
  if (Valid(job_)) {
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(5);
    JOBOBJECT_BASIC_ACCOUNTING_INFORMATION facts{};
    while (true) {
      if (!QueryInformationJobObject(job_, JobObjectBasicAccountingInformation, &facts, sizeof(facts), nullptr)) {
        error = "cleanup_unconfirmed"; break;
      }
      if (!facts.ActiveProcesses) break;
      if (std::chrono::steady_clock::now() >= deadline) { error = "cleanup_unconfirmed"; break; }
      std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }
  }
  CloseHandleIf(input_); CloseHandleIf(output_); CloseHandleIf(process_); CloseHandleIf(job_);
  return error.empty();
}
PtySession::~PtySession() {
  std::string ignored;
  Close(ignored);
  CloseHandleIf(closing_event_); CloseHandleIf(reader_stop_);
}
}  // namespace kiyori
