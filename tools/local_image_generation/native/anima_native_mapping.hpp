#pragma once

#include <cerrno>
#include <cstdint>
#include <fcntl.h>
#include <limits>
#include <string>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

namespace kiyori::anima_qnn {
// context 先复制到匿名堆会额外占用数GB。只读文件页可被内核回收，映射与持有者同寿命；
// 图切换时必须由QnnModel持有到context_free之后，不能在createFromBinary返回时解除。
// 不修改已校验的模型，不在映射失败时回退到整文件堆复制。
class NativeMappedContext {
 public:
  explicit NativeMappedContext(const std::string &path) {
    const int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (fd < 0) { error_ = errno; return; }
    struct stat info{};
    if (fstat(fd, &info) != 0) error_ = errno;
    else if (!S_ISREG(info.st_mode) || info.st_size <= 0 ||
             static_cast<uint64_t>(info.st_size) > 16ULL * 1024 * 1024 * 1024 ||
             static_cast<uint64_t>(info.st_size) > std::numeric_limits<size_t>::max()) error_ = EINVAL;
    else {
      bytes_ = static_cast<size_t>(info.st_size);
      void *value = mmap(nullptr, bytes_, PROT_READ, MAP_PRIVATE, fd, 0);
      if (value == MAP_FAILED) { error_ = errno; bytes_ = 0; }
      else data_ = value;
    }
    close(fd);
  }
  ~NativeMappedContext() { if (data_) munmap(data_, bytes_); }
  NativeMappedContext(const NativeMappedContext &) = delete;
  NativeMappedContext &operator=(const NativeMappedContext &) = delete;
  const uint8_t *data() const { return static_cast<const uint8_t *>(data_); }
  size_t size() const { return bytes_; }
  int error() const { return error_; }
  int discardResidentPages() const {
    if (!data_) return EINVAL;
    return madvise(data_, bytes_, MADV_DONTNEED) == 0 ? 0 : errno;
  }
 private:
  void *data_ = nullptr;
  size_t bytes_ = 0;
  int error_ = 0;
};
}  // namespace kiyori::anima_qnn
