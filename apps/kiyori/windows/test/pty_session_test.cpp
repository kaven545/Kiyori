#include "pty_session.h"
#include <chrono>
#include <future>
#include <iostream>
#include <stdexcept>

namespace {
void Check(bool condition, const char* message) {
  if (!condition) throw std::runtime_error(message);
}
void Write(kiyori::PtySession& session, const std::string& input) {
  std::string error;
  Check(session.Write(std::vector<uint8_t>(input.begin(), input.end()), error), "write");
}
std::string Wait(kiyori::PtySession& session, const std::string& expected) {
  std::string output;
  int64_t previous = 0;
  const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(10);
  while (std::chrono::steady_clock::now() < deadline) {
    auto frame = session.Read();
    Check(frame.error.empty() && frame.sequence > previous && frame.bytes.size() <= 65536, "frame facts");
    previous = frame.sequence;
    output.append(frame.bytes.begin(), frame.bytes.end());
    if (output.find(expected) != std::string::npos) return output;
    std::this_thread::sleep_for(std::chrono::milliseconds(10));
  }
  throw std::runtime_error("output deadline");
}
}
int main() {
  try {
    std::string error;
    Check(!kiyori::PtySession::Open(1, 24, error) && error == "invalid_size", "size rejection");
    error.clear();
    auto session = kiyori::PtySession::Open(100, 30, error);
    Check(session && error.empty(), "ConPTY create");
    Check(!session->Write({0}, error) && error == "invalid_input", "NUL rejected");
    error.clear();
    Check(session->Resize(120, 40, error), "resize");
    Write(*session, "chcp 65001\r");
    Wait(*session, "65001");
    Write(*session, "echo KIYORI_\xe4\xb8\xad\xe6\x96\x87\r");
    auto output = Wait(*session, "KIYORI_\xe4\xb8\xad\xe6\x96\x87");
    Check(!output.empty(), "Unicode UTF-8 output");
    Write(*session, "exit 37\r");
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(10);
    bool exited = false;
    while (std::chrono::steady_clock::now() < deadline) {
      auto frame = session->Read();
      if (frame.exited) { Check(frame.exit_code == 37, "natural exit code"); exited = true; break; }
      std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }
    Check(exited, "natural exit observed");
    Check(session->Close(error), "natural exit cleanup");
    session = kiyori::PtySession::Open(120, 30, error);
    Check(session != nullptr, "child create");
    Write(*session, "powershell.exe -NoLogo -NoProfile -Command \"Write-Host ('KYR_PID=' + $PID + ';'); Start-Sleep -Seconds 120\"\r");
    auto child_output = Wait(*session, "KYR_PID=");
    // 命令回显也含 marker，只有 marker 后紧接数字才是实际 child 输出。
    const auto child_deadline = std::chrono::steady_clock::now() + std::chrono::seconds(10);
    DWORD child_pid = 0;
    while (!child_pid && std::chrono::steady_clock::now() < child_deadline) {
      size_t at = 0;
      while ((at = child_output.find("KYR_PID=", at)) != std::string::npos) {
        at += 8;
        if (at < child_output.size() && child_output[at] >= '0' && child_output[at] <= '9') {
          const auto end = child_output.find(';', at);
          if (end != std::string::npos) { child_pid = static_cast<DWORD>(std::stoul(child_output.substr(at, end - at))); break; }
        }
      }
      if (!child_pid) {
        auto frame = session->Read();
        child_output.append(frame.bytes.begin(), frame.bytes.end());
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
      }
    }
    Check(child_pid != 0, "real child pid");
    HANDLE child = OpenProcess(SYNCHRONIZE, FALSE, child_pid);
    Check(child && WaitForSingleObject(child, 0) == WAIT_TIMEOUT, "child alive");
    Check(session->Close(error), "child process tree settled");
    const auto child_wait = WaitForSingleObject(child, 0);
    CloseHandle(child);
    Check(child_wait == WAIT_OBJECT_0, "child really exited");
    session = kiyori::PtySession::Open(80, 24, error);
    Check(session != nullptr, "second create");
    Write(*session, "for /L %i in (1,1,500000) do @echo KIYORI_OUTPUT_PRESSURE\r");
    std::this_thread::sleep_for(std::chrono::milliseconds(500));
    auto writing = std::async(std::launch::async, [&] {
      std::string failure;
      return session->Write(std::vector<uint8_t>(65536, 'x'), failure);
    });
    auto reading = std::async(std::launch::async, [&] {
      for (int i = 0; i < 1000; ++i) session->Read();
    });
    Check(session->Close(error), "backpressure/concurrent close settled");
    writing.get(); reading.get();
    Check(!session->Write({'x'}, error) && error == "session_closed", "closed write rejected");
    error.clear();
    Check(session->Close(error), "idempotent close");
    std::cout << "PASS: real ConPTY Unicode, resize, exit, child process tree, pressure and concurrent cleanup\n";
    return 0;
  } catch (const std::exception& failure) {
    std::cerr << "FAIL: " << failure.what() << '\n'; return 1;
  }
}
