#include "file_access_reader.h"

#include <future>
#include <iostream>
#include <stdexcept>

namespace {
void Check(bool condition, const char* message) {
  if (!condition) throw std::runtime_error(message);
}
struct Fixture {
  std::wstring path;
  Fixture() {
    wchar_t root[MAX_PATH]{};
    wchar_t file[MAX_PATH]{};
    Check(GetTempPathW(MAX_PATH, root) != 0, "temp path");
    Check(GetTempFileNameW(root, L"kyr", 0, file) != 0, "temp file");
    path = file;
  }
  ~Fixture() { DeleteFileW(path.c_str()); }
  void Write(const std::vector<uint8_t>& bytes) {
    HANDLE file = CreateFileW(path.c_str(), GENERIC_WRITE, 0, nullptr,
                             TRUNCATE_EXISTING, FILE_ATTRIBUTE_NORMAL, nullptr);
    Check(file != INVALID_HANDLE_VALUE, "fixture open");
    DWORD written = 0;
    const BOOL status = WriteFile(file, bytes.data(), static_cast<DWORD>(bytes.size()),
                                 &written, nullptr);
    CloseHandle(file);
    Check(status && written == bytes.size(), "fixture write");
  }
  std::shared_ptr<kiyori::SelectedFile> Open() {
    std::string error;
    auto file = kiyori::OpenSelectedFile(path, error);
    Check(file && error.empty(), "selected open");
    return file;
  }
};
}  // namespace

int main() {
  try {
    Fixture fixture;
    std::atomic_bool cancelled{false};
    const std::vector<uint8_t> sample{0xef, 0xbb, 0xbf, 0xe4, 0xb8, 0xad,
                                      '\r', '\n', 'x'};
    fixture.Write(sample);
    {
      auto file = fixture.Open();
      auto one = std::async(std::launch::async, [&] { return kiyori::ReadSelectedText(*file, cancelled); });
      auto two = std::async(std::launch::async, [&] { return kiyori::ReadSelectedText(*file, cancelled); });
      Check(one.get().bytes == sample && two.get().bytes == sample, "concurrent full reads/BOM");
      Check(kiyori::ReadSelectedText(*file, cancelled).bytes == sample, "repeat read offset");
      cancelled.store(true);
      Check(kiyori::ReadSelectedText(*file, cancelled).error == "operation_cancelled", "cancel before read");
      cancelled.store(false);
      HANDLE writer = CreateFileW(fixture.path.c_str(), GENERIC_WRITE, FILE_SHARE_READ,
                                  nullptr, OPEN_EXISTING, 0, nullptr);
      Check(writer == INVALID_HANDLE_VALUE && GetLastError() == ERROR_SHARING_VIOLATION,
            "selected identity excludes concurrent writer");
    }
    fixture.Write({});
    const auto empty = kiyori::ReadSelectedText(*fixture.Open(), cancelled);
    Check(empty.error.empty() && empty.bytes.empty(), "empty document");
    fixture.Write({0xc3, 0x28});
    Check(kiyori::ReadSelectedText(*fixture.Open(), cancelled).error == "invalid_encoding", "invalid UTF-8");
    fixture.Write({'a', 0, 'b'});
    Check(kiyori::ReadSelectedText(*fixture.Open(), cancelled).error == "invalid_document", "binary document");
    fixture.Write(std::vector<uint8_t>(kiyori::kTextDocumentLimit, 'a'));
    Check(kiyori::ReadSelectedText(*fixture.Open(), cancelled).bytes.size() == kiyori::kTextDocumentLimit,
          "exact size limit");
    fixture.Write(std::vector<uint8_t>(kiyori::kTextDocumentLimit + 1, 'a'));
    const auto oversized = kiyori::ReadSelectedText(*fixture.Open(), cancelled);
    Check(oversized.error == "invalid_document" && oversized.bytes.empty(), "oversize returns no truncated text");
    std::string error;
    Check(!kiyori::OpenSelectedFile(L"\\\\server\\share\\file.txt", error) && error == "unsupported",
          "network path is not a local resource");
    error.clear();
    Check(!kiyori::OpenSelectedFile(fixture.path + L".missing", error) && error == "read_failed", "missing file");
    wchar_t root[MAX_PATH]{};
    GetTempPathW(MAX_PATH, root);
    error.clear();
    Check(!kiyori::OpenSelectedFile(root, error), "directory rejected");
    // 测试文件由本程序独占；取消任何阶段都不得把前缀正文当作完整结果返回。
    fixture.Write(std::vector<uint8_t>(kiyori::kTextDocumentLimit, 'a'));
    auto file = fixture.Open();
    auto pending = std::async(std::launch::async, [&] { return kiyori::ReadSelectedText(*file, cancelled); });
    cancelled.store(true);
    const auto stopped = pending.get();
    Check((stopped.error == "operation_cancelled" && stopped.bytes.empty()) ||
          (stopped.error.empty() && stopped.bytes.size() == kiyori::kTextDocumentLimit),
          "concurrent cancellation never publishes a prefix");
    std::cout << "Windows file reader: 13 scenarios passed\n";
    return 0;
  } catch (const std::exception& error) {
    std::cerr << "Windows file reader test failed: " << error.what() << '\n';
    return 1;
  }
}
