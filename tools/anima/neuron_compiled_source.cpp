#include "neuron_compiled_source.h"

#include <fcntl.h>
#include <stdexcept>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

namespace kiyori::anima {
namespace {
void require(bool condition, const char* reason) {
    if (!condition) throw std::runtime_error(reason);
}
bool same(const struct stat& expected, const struct stat& actual) {
    return S_ISREG(actual.st_mode) && expected.st_dev == actual.st_dev && expected.st_ino == actual.st_ino &&
        expected.st_size == actual.st_size && expected.st_mtim.tv_sec == actual.st_mtim.tv_sec &&
        expected.st_mtim.tv_nsec == actual.st_mtim.tv_nsec && expected.st_ctim.tv_sec == actual.st_ctim.tv_sec &&
        expected.st_ctim.tv_nsec == actual.st_ctim.tv_nsec;
}
struct Mapping {
    int fd = -1;
    void* data = MAP_FAILED;
    size_t size = 0;
    std::string path;
    struct stat stamp{};
    ~Mapping() {
        if (data != MAP_FAILED) ::munmap(data, size);
        if (fd >= 0) ::close(fd);
    }
    void unchanged() const {
        struct stat current{}, named{};
        require(::fstat(fd, &current) == 0 && ::lstat(path.c_str(), &named) == 0 &&
                same(stamp, current) && same(stamp, named), "compiled Neuron source changed");
    }
};
}  // namespace

NeuronCompiledSource NeuronCompiledSource::mapFile(const std::string& path, size_t expectedBytes) {
    require(!path.empty() && path.size() <= 4096 && path.find('\0') == std::string::npos,
            "compiled Neuron source path invalid");
    require(expectedBytes > 0 && expectedBytes <= 512 * 1024 * 1024, "compiled Neuron source extent invalid");
    auto mapping = std::make_shared<Mapping>();
    mapping->path = path;
    mapping->size = expectedBytes;
    // FIFO等错误目标不能在fstat类型检查之前阻塞；最终路径链接也不能被跟随。
    mapping->fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    require(mapping->fd >= 0, "compiled Neuron source open failed");
    require(::fstat(mapping->fd, &mapping->stamp) == 0 && S_ISREG(mapping->stamp.st_mode) &&
            mapping->stamp.st_size == static_cast<off_t>(expectedBytes), "compiled Neuron source extent mismatch");
    mapping->unchanged();
    mapping->data = ::mmap(nullptr, expectedBytes, PROT_READ, MAP_PRIVATE, mapping->fd, 0);
    require(mapping->data != MAP_FAILED, "compiled Neuron source mapping failed");
    mapping->unchanged();
    auto data = std::shared_ptr<const uint8_t>(mapping, static_cast<const uint8_t*>(mapping->data));
    return NeuronCompiledSource(std::move(data), expectedBytes, [mapping] { mapping->unchanged(); });
}
}  // namespace kiyori::anima
