#ifndef KIYORI_FILE_ACCESS_READER_H_
#define KIYORI_FILE_ACCESS_READER_H_

#include <windows.h>

#include <atomic>
#include <memory>
#include <string>
#include <vector>

namespace kiyori {
constexpr size_t kTextDocumentLimit = 1024 * 1024;

// 只保留系统选择后打开的句柄；读操作不重新解释路径，也不创建工作区 owner。
class SelectedFile {
 public:
  explicit SelectedFile(HANDLE handle) : handle_(handle) {}
  ~SelectedFile();
  SelectedFile(const SelectedFile&) = delete;
  SelectedFile& operator=(const SelectedFile&) = delete;
  HANDLE handle() const { return handle_; }

 private:
  HANDLE handle_;
};

struct TextRead {
  std::vector<uint8_t> bytes;
  std::string error;
};
std::shared_ptr<SelectedFile> OpenSelectedFile(const std::wstring& path,
                                               std::string& error);
TextRead ReadSelectedText(const SelectedFile& file,
                          const std::atomic_bool& cancelled);
}  // namespace kiyori
#endif
