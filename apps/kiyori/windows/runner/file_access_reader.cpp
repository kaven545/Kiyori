#include "file_access_reader.h"

#include <algorithm>
#include <array>

namespace kiyori {
SelectedFile::~SelectedFile() {
  if (!CloseHandle(handle_)) {
    OutputDebugStringW(L"Kiyori file handle cleanup could not be confirmed\n");
  }
}

std::shared_ptr<SelectedFile> OpenSelectedFile(const std::wstring& path,
                                               std::string& error) {
  const auto drive_path = path.rfind(L"\\\\?\\", 0) == 0 ? path.substr(4) : path;
  if (drive_path.size() < 3 || drive_path[1] != L':' || drive_path[2] != L'\\') {
    error = "unsupported";
    return nullptr;
  }
  const auto drive = drive_path.substr(0, 3);
  const auto drive_type = GetDriveTypeW(drive.c_str());
  // 网络 provider 另有取消与授权合同；首端口不在 UI 线程尝试不可控的远端打开。
  if (drive_type != DRIVE_FIXED && drive_type != DRIVE_REMOVABLE &&
      drive_type != DRIVE_CDROM && drive_type != DRIVE_RAMDISK) {
    error = "unsupported";
    return nullptr;
  }
  HANDLE handle = CreateFileW(path.c_str(), GENERIC_READ, FILE_SHARE_READ,
      nullptr, OPEN_EXISTING, FILE_FLAG_OPEN_REPARSE_POINT | FILE_FLAG_OVERLAPPED,
      nullptr);
  if (handle == INVALID_HANDLE_VALUE) {
    error = GetLastError() == ERROR_ACCESS_DENIED ? "permission_denied" : "read_failed";
    return nullptr;
  }
  auto file = std::make_shared<SelectedFile>(handle);
  FILE_ATTRIBUTE_TAG_INFO attributes{};
  if (GetFileType(handle) != FILE_TYPE_DISK ||
      !GetFileInformationByHandleEx(handle, FileAttributeTagInfo, &attributes,
                                    sizeof(attributes)) ||
      (attributes.FileAttributes & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT))) {
    error = "invalid_resource";
    return nullptr;
  }
  return file;
}

TextRead ReadSelectedText(const SelectedFile& file,
                          const std::atomic_bool& cancelled) {
  TextRead output;
  auto fail = [&](const char* error) {
    output.bytes.clear();
    output.error = error;
    return output;
  };
  if (cancelled.load()) return fail("operation_cancelled");
  FILE_STANDARD_INFO before{};
  FILE_BASIC_INFO before_basic{};
  if (!GetFileInformationByHandleEx(file.handle(), FileStandardInfo, &before, sizeof(before)) ||
      !GetFileInformationByHandleEx(file.handle(), FileBasicInfo, &before_basic, sizeof(before_basic))) {
    return fail("read_failed");
  }
  if (before.EndOfFile.QuadPart < 0 ||
      before.EndOfFile.QuadPart > static_cast<LONGLONG>(kTextDocumentLimit)) {
    return fail("invalid_document");
  }
  HANDLE event = CreateEventW(nullptr, TRUE, FALSE, nullptr);
  if (!event) return fail("read_failed");
  SelectedFile event_owner(event);
  std::array<uint8_t, 16 * 1024> buffer{};
  // 每次操作独占 OVERLAPPED/event/offset，重复或并发读取同一资源不共享游标。
  for (;;) {
    if (cancelled.load()) return fail("operation_cancelled");
    OVERLAPPED overlap{};
    overlap.hEvent = event;
    overlap.Offset = static_cast<DWORD>(output.bytes.size());
    if (!ResetEvent(event)) return fail("read_failed");
    DWORD count = 0;
    if (!ReadFile(file.handle(), buffer.data(), static_cast<DWORD>(buffer.size()),
                  nullptr, &overlap)) {
      const DWORD status = GetLastError();
      if (status == ERROR_HANDLE_EOF) break;
      if (status != ERROR_IO_PENDING) return fail("read_failed");
      bool interrupted = false;
      for (;;) {
        const DWORD wait = WaitForSingleObject(event, 20);
        if (wait == WAIT_OBJECT_0) break;
        if (wait != WAIT_TIMEOUT || cancelled.load()) {
          interrupted = true;
          CancelIoEx(file.handle(), &overlap);
          // 取消只提交请求；完成前 buffer/OVERLAPPED 仍须有效，不能提前退栈。
          GetOverlappedResult(file.handle(), &overlap, &count, TRUE);
          break;
        }
      }
      if (interrupted) return fail(cancelled.load() ? "operation_cancelled" : "read_failed");
    }
    // 即使立即完成，也从该 OVERLAPPED 读取字节数，避免异步 API 的计数歧义。
    if (!GetOverlappedResult(file.handle(), &overlap, &count, FALSE)) {
      if (GetLastError() == ERROR_HANDLE_EOF) break;
      return fail("read_failed");
    }
    if (count == 0) break;
    if (output.bytes.size() + count > kTextDocumentLimit) return fail("invalid_document");
    output.bytes.insert(output.bytes.end(), buffer.begin(), buffer.begin() + count);
  }
  if (cancelled.load()) return fail("operation_cancelled");
  FILE_STANDARD_INFO after{};
  FILE_BASIC_INFO after_basic{};
  if (!GetFileInformationByHandleEx(file.handle(), FileStandardInfo, &after, sizeof(after)) ||
      !GetFileInformationByHandleEx(file.handle(), FileBasicInfo, &after_basic, sizeof(after_basic))) {
    return fail("read_failed");
  }
  if (before.EndOfFile.QuadPart != after.EndOfFile.QuadPart ||
      after.EndOfFile.QuadPart != static_cast<LONGLONG>(output.bytes.size()) ||
      before_basic.LastWriteTime.QuadPart != after_basic.LastWriteTime.QuadPart ||
      before_basic.ChangeTime.QuadPart != after_basic.ChangeTime.QuadPart) {
    return fail("resource_changed");
  }
  if (std::find(output.bytes.begin(), output.bytes.end(), 0) != output.bytes.end()) {
    return fail("invalid_document");
  }
  if (!output.bytes.empty() && !MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS,
      reinterpret_cast<const char*>(output.bytes.data()), static_cast<int>(output.bytes.size()),
      nullptr, 0)) {
    return fail("invalid_encoding");
  }
  return output;
}
}  // namespace kiyori
