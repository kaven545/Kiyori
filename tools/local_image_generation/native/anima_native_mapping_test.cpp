#include "anima_native_mapping.hpp"
#include "anima_native_diagnostics.hpp"

#include <cassert>
#include <cstdlib>
#include <dirent.h>
#include <fstream>
#include <memory>
#include <new>
#include <stdexcept>
#include <thread>
#include <vector>

using namespace kiyori::anima_qnn;

static size_t descriptors() {
  auto *directory = opendir("/proc/self/fd");
  assert(directory);
  size_t count = 0;
  while (readdir(directory)) ++count;
  closedir(directory);
  return count;
}

static bool mapped(const std::string &path) {
  std::ifstream maps("/proc/self/maps");
  std::string line;
  while (std::getline(maps, line)) if (line.find(path) != std::string::npos) return true;
  return false;
}

int main() {
  char pattern[] = "/tmp/kiyori-mapping-owned-XXXXXX";
  const char *created = mkdtemp(pattern);
  assert(created);
  const std::string directory(created), path = directory + "/model.bin";
  const uint64_t bytes = 3ULL * 1024 * 1024 * 1024 + 4096;
  const int file = open(path.c_str(), O_CREAT | O_EXCL | O_RDWR, 0600);
  assert(file >= 0 && ftruncate(file, static_cast<off_t>(bytes)) == 0);
  const uint8_t first = 19, last = 231;
  assert(pwrite(file, &first, 1, 0) == 1);
  assert(pwrite(file, &last, 1, static_cast<off_t>(bytes - 1)) == 1);
  close(file);
  const auto before = descriptors();
#if !defined(__SANITIZE_ADDRESS__)
  // 映射>2GB仍能工作，且同尺寸的匿名副本确实无法再分配。ASan自身需要超大虚拟地址区。
  struct rlimit previous{};
  assert(getrlimit(RLIMIT_AS, &previous) == 0);
  struct rlimit bounded = previous;
  bounded.rlim_cur = 4ULL * 1024 * 1024 * 1024;
  assert(setrlimit(RLIMIT_AS, &bounded) == 0);
#endif
  try {
    NativeMappedContext input(path);
    assert(input.data() && input.error() == 0 && input.size() == bytes);
    assert(input.data()[0] == first && input.data()[bytes - 1] == last);
    assert(input.discardResidentPages() == 0);
    assert(mapped(path) && input.data()[0] == first && input.data()[bytes - 1] == last);
    assert(mapped(path) && descriptors() == before);
#if !defined(__SANITIZE_ADDRESS__)
    void *duplicate = mmap(nullptr, bytes, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    assert(duplicate == MAP_FAILED && errno == ENOMEM);
#endif
    throw std::runtime_error("owned test exception");
  } catch (const std::runtime_error &) {}
  assert(!mapped(path) && descriptors() == before);
#if !defined(__SANITIZE_ADDRESS__)
  assert(setrlimit(RLIMIT_AS, &previous) == 0);
#endif
  assert(NativeMappedContext(directory).error() == EINVAL);
  assert(NativeMappedContext(directory + "/missing").error() == ENOENT);
  const auto link = directory + "/link.bin";
  assert(symlink(path.c_str(), link.c_str()) == 0);
  assert(!NativeMappedContext(link).data());
  const auto empty = directory + "/empty.bin";
  const int empty_file = open(empty.c_str(), O_CREAT | O_EXCL | O_RDWR, 0600);
  assert(empty_file >= 0);
  close(empty_file);
  assert(NativeMappedContext(empty).error() == EINVAL);
  assert(descriptors() == before);

  std::vector<NativeDiagnostic> records;
  native_diagnostic_component = 2;
  {
    NativeDiagnosticScope scope([&](const NativeDiagnostic &value) { records.push_back(value); });
    native_diagnostic_sampling_step = 12;
    nativeDiagnostic(NativeOperation::ModelMap, 1, 0, 100, bytes);
    std::thread other([] { nativeDiagnostic(NativeOperation::ContextCreate, 2); });
    other.join();
    assert(records.size() == 1 && records[0].component == 2 && records[0].bytes == bytes && records[0].sampling_step == 12);
    {
      NativeDiagnosticScope nested([](const NativeDiagnostic &) { throw std::runtime_error("cancel"); });
      try { nativeDiagnostic(NativeOperation::GraphExecute, 0); assert(false); }
      catch (const std::runtime_error &) {}
    }
    nativeDiagnostic(NativeOperation::ContextCreate, 2, 0x123456789ULL);
    assert(records.size() == 2 && records.back().status == 0x6789ULL && records.back().sampling_step == 12);
    nativeDiagnostic(NativeOperation::FlexibleAttentionExecute, 2, 0x80000583ULL);
    assert(records.size() == 3 && records.back().status == 0x80000583ULL && records.back().sampling_step == 12);
  }
  nativeDiagnostic(NativeOperation::ModelRelease, 1);
  assert(records.size() == 3);
  assert(nativeComponent("/private/model/unet_part2.bin") == 3);
  assert(nativeGraphIndex("unet_part1_g06") == 6 && nativeGraphIndex("private") == -1);
  assert(unlink(link.c_str()) == 0 && unlink(empty.c_str()) == 0 && unlink(path.c_str()) == 0);
  assert(rmdir(directory.c_str()) == 0);
  puts("Large read-only mapping, ownership, cleanup and diagnostic scope: PASS");
}
