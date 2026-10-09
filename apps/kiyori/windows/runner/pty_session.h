#ifndef KIYORI_PTY_SESSION_H_
#define KIYORI_PTY_SESSION_H_

#include <windows.h>
#include <atomic>
#include <condition_variable>
#include <deque>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

namespace kiyori {
struct PtyFrame {
  std::vector<uint8_t> bytes;
  int64_t sequence = 0;
  bool eof = false;
  bool exited = false;
  int64_t exit_code = 0;
  std::string error;
};

// 一个真实 ConPTY 会话 owner。所有 OS 操作在 worker；Read/Stop 的句柄从不由 UI 持有。
class PtySession {
 public:
  static std::shared_ptr<PtySession> Open(int columns, int rows, std::string& error);
  ~PtySession();
  bool Write(const std::vector<uint8_t>& bytes, std::string& error);
  bool Resize(int columns, int rows, std::string& error);
  PtyFrame Read();
  void RequestClose();
  bool Close(std::string& error);
  static bool ValidSize(int columns, int rows);

 private:
  PtySession() = default;
  bool Start(int columns, int rows, std::string& error);
  void ReadLoop();
  HPCON console_ = nullptr;
  HANDLE input_ = INVALID_HANDLE_VALUE;
  HANDLE output_ = INVALID_HANDLE_VALUE;
  HANDLE process_ = nullptr;
  HANDLE job_ = nullptr;
  HANDLE closing_event_ = nullptr;
  HANDLE reader_stop_ = nullptr;
  std::atomic_bool closing_{false};
  std::mutex control_mutex_;
  std::mutex writer_mutex_;
  std::mutex process_mutex_;
  std::mutex queue_mutex_;
  std::condition_variable queue_space_;
  std::deque<std::vector<uint8_t>> output_queue_;
  size_t queued_bytes_ = 0;
  bool eof_ = false;
  std::string read_error_;
  int64_t sequence_ = 0;
  std::thread reader_;
};
}  // namespace kiyori
#endif
