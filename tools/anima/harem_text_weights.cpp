#include "harem_text_weights.h"
#include "embedding_storage.h"

#include <algorithm>
#include <cerrno>
#include <fcntl.h>
#include <stdexcept>
#include <sys/stat.h>
#include <unistd.h>
#include <utility>

namespace kiyori::anima {
namespace {
void require(bool valid, const char* error) {
    if (!valid) throw std::runtime_error(error);
}

using Shapes = std::map<std::string, std::vector<uint32_t>>;
Shapes shapes() {
    Shapes result{{"q.embed", {151936, 1024}}, {"q.norm", {1024}},
                  {"a.embed", {32128, 1024}}, {"a.out", {1024, 1024}},
                  {"a.outb", {1024}}, {"a.norm", {1024}}};
    const Shapes qwen{{"in_norm", {1024}}, {"post_norm", {1024}}, {"qn", {128}}, {"kn", {128}},
                      {"gate", {3072, 1024}}, {"up", {3072, 1024}}, {"down", {1024, 3072}},
                      {"q", {2048, 1024}}, {"k", {1024, 1024}}, {"v", {1024, 1024}}, {"o", {1024, 2048}}};
    Shapes adapter{{"n_self", {1024}}, {"n_cross", {1024}}, {"n_mlp", {1024}},
                   {"fc1", {4096, 1024}}, {"fc1b", {4096}}, {"fc2", {1024, 4096}}, {"fc2b", {1024}}};
    for (const std::string prefix : {"sa_", "ca_"}) {
        for (const std::string suffix : {"q", "k", "v", "o"}) adapter.emplace(prefix + suffix, std::vector<uint32_t>{1024, 1024});
        for (const std::string suffix : {"qn", "kn"}) adapter.emplace(prefix + suffix, std::vector<uint32_t>{64});
    }
    for (size_t layer = 0; layer < 28; ++layer)
        for (const auto& entry : qwen) result.emplace("q." + std::to_string(layer) + "." + entry.first, entry.second);
    for (size_t layer = 0; layer < 6; ++layer)
        for (const auto& entry : adapter) result.emplace("a." + std::to_string(layer) + "." + entry.first, entry.second);
    return result;
}

class HeaderReader {
public:
    explicit HeaderReader(const std::vector<uint8_t>& bytes) : bytes_(bytes) {}
    uint64_t word(size_t size) {
        require(size <= 8 && position_ <= bytes_.size() && size <= bytes_.size() - position_, "Harem text header truncated");
        uint64_t value = 0;
        for (size_t i = 0; i < size; ++i) value |= static_cast<uint64_t>(bytes_[position_++]) << (i * 8);
        return value;
    }
    size_t position() const { return position_; }
private:
    const std::vector<uint8_t>& bytes_;
    size_t position_ = 0;
};

bool sameFile(const struct stat& left, const struct stat& right) {
    return left.st_dev == right.st_dev && left.st_ino == right.st_ino && left.st_size == right.st_size &&
        left.st_mtim.tv_sec == right.st_mtim.tv_sec && left.st_mtim.tv_nsec == right.st_mtim.tv_nsec &&
        left.st_ctim.tv_sec == right.st_ctim.tv_sec && left.st_ctim.tv_nsec == right.st_ctim.tv_nsec && S_ISREG(right.st_mode);
}
}  // namespace

HaremTextIndex parseHaremTextHeader(const std::vector<uint8_t>& header, uint64_t fileBytes) {
    require(fileBytes == HaremTextFileBytes && header.size() == HaremTextHeaderBytes, "Harem text file extent mismatch");
    HeaderReader reader(header);
    require(reader.word(4) == 0x57585441 && reader.word(4) == 1, "Harem text header version mismatch");
    const auto expected = shapes();
    require(reader.word(4) == expected.size(), "Harem text tensor count mismatch");
    HaremTextIndex result;
    std::vector<std::pair<uint64_t, uint64_t>> ranges;
    for (size_t i = 0; i < expected.size(); ++i) {
        const auto length = reader.word(2);
        require(length > 0 && length <= 128, "Harem text tensor name length invalid");
        std::string name;
        for (size_t j = 0; j < length; ++j) {
            const auto value = reader.word(1);
            require((value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z') ||
                    (value >= '0' && value <= '9') || value == '.' || value == '_', "Harem text tensor name invalid");
            name.push_back(static_cast<char>(value));
        }
        const auto found = expected.find(name);
        require(found != expected.end() && result.count(name) == 0, "Harem text tensor identity mismatch");
        const auto rank = reader.word(1);
        require(rank == found->second.size(), "Harem text tensor rank mismatch");
        size_t elements = 1;
        std::vector<uint32_t> shape;
        for (size_t j = 0; j < rank; ++j) {
            const auto dimension = reader.word(4);
            require(dimension == found->second[j], "Harem text tensor shape mismatch");
            elements *= static_cast<size_t>(dimension);  // 精确固定形状后乘法，最大为 151936*1024。
            shape.push_back(static_cast<uint32_t>(dimension));
        }
        const uint64_t offset = reader.word(8), size = static_cast<uint64_t>(elements) * 2;
        const uint64_t payload = fileBytes - HaremTextHeaderBytes;
        require(offset % 2 == 0 && offset <= payload && size <= payload - offset, "Harem text tensor range invalid");
        ranges.emplace_back(offset, offset + size);
        result.emplace(name, HaremTextTensor{std::move(shape), offset, elements});
    }
    require((reader.position() + 63) / 64 * 64 == header.size(), "Harem text header alignment mismatch");
    while (reader.position() < header.size()) require(reader.word(1) == 0, "Harem text header padding invalid");
    std::sort(ranges.begin(), ranges.end());
    for (size_t i = 1; i < ranges.size(); ++i)
        require(ranges[i - 1].second <= ranges[i].first, "Harem text tensor ranges overlap");
    require(ranges.back().second + HaremTextHeaderBytes == fileBytes, "Harem text payload extent mismatch");
    return result;
}

struct HaremTextWeights::Impl {
    int fd = -1;
    std::string path;
    struct stat stamp{};
    HaremTextIndex index;
    ~Impl() { if (fd >= 0) ::close(fd); }

    void unchanged() const {
        struct stat current{}, named{};
        require(::fstat(fd, &current) == 0 && ::lstat(path.c_str(), &named) == 0 &&
                sameFile(stamp, current) && sameFile(stamp, named), "Harem text source changed");
    }
    std::vector<uint8_t> bytes(uint64_t offset, size_t count) const {
        require(count <= 8 * 1024 * 1024 && offset <= HaremTextFileBytes && count <= HaremTextFileBytes - offset,
                "Harem text read exceeds bound");
        unchanged();
        std::vector<uint8_t> result(count);
        size_t done = 0;
        while (done < count) {
            const auto read = ::pread(fd, result.data() + done, count - done, static_cast<off_t>(offset + done));
            if (read < 0 && errno == EINTR) continue;
            require(read > 0, "Harem text read incomplete");
            done += static_cast<size_t>(read);
        }
        unchanged();
        return result;
    }
};

HaremTextWeights::HaremTextWeights(const std::string& path) : impl_(std::make_unique<Impl>()) {
    require(!path.empty() && path.size() <= 4096 && path.find('\0') == std::string::npos, "Harem text path invalid");
    impl_->path = path;
    // 先非阻塞打开再检查regular，避免损坏安装路径指向FIFO时卡在open、无法响应取消。
    impl_->fd = ::open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NOFOLLOW | O_NONBLOCK);
    require(impl_->fd >= 0, "Harem text open failed");
    require(::fstat(impl_->fd, &impl_->stamp) == 0 && S_ISREG(impl_->stamp.st_mode) &&
            impl_->stamp.st_size == static_cast<off_t>(HaremTextFileBytes), "Harem text file extent mismatch");
    impl_->index = parseHaremTextHeader(impl_->bytes(0, HaremTextHeaderBytes), HaremTextFileBytes);
}
HaremTextWeights::~HaremTextWeights() = default;
const HaremTextIndex& HaremTextWeights::index() const { return impl_->index; }
void HaremTextWeights::verifyUnchanged() const { impl_->unchanged(); }

std::vector<float> HaremTextWeights::tensor(const std::string& name) const {
    const auto found = impl_->index.find(name);
    require(found != impl_->index.end() && name != "q.embed" && name != "a.embed", "Harem text tensor selection invalid");
    const auto& info = found->second;
    require(info.elements <= 4096 * 1024, "Harem text tensor exceeds decode bound");
    const auto raw = impl_->bytes(HaremTextHeaderBytes + info.offset, info.elements * 2);
    std::vector<float> result(info.elements);
    for (size_t i = 0; i < result.size(); ++i) result[i] = embeddingValue(raw.data() + i * 2, EmbeddingStorage::FP16);
    impl_->unchanged();
    return result;
}

std::vector<float> HaremTextWeights::embeddingRows(const std::string& name, const std::vector<uint32_t>& ids) const {
    require(name == "q.embed" || name == "a.embed", "Harem text embedding selection invalid");
    const auto& info = impl_->index.at(name);
    require(!ids.empty() && ids.size() <= (name == "q.embed" ? 512U : 256U), "Harem text token count invalid");
    for (const auto id : ids) require(id < info.shape[0], "Harem text token out of range");
    std::vector<float> result(ids.size() * 1024);
    // 重复token只读取一次；缓存仅在本调用内，最多512行，不驻留完整embedding。
    std::map<uint32_t, size_t> decoded;
    for (size_t row = 0; row < ids.size(); ++row) {
        const auto previous = decoded.find(ids[row]);
        if (previous != decoded.end()) {
            std::copy_n(result.data() + previous->second * 1024, 1024, result.data() + row * 1024);
        } else {
            const auto raw = impl_->bytes(HaremTextHeaderBytes + info.offset + static_cast<uint64_t>(ids[row]) * 2048, 2048);
            for (size_t col = 0; col < 1024; ++col)
                result[row * 1024 + col] = embeddingValue(raw.data() + col * 2, EmbeddingStorage::FP16);
            decoded.emplace(ids[row], row);
        }
    }
    impl_->unchanged();
    return result;
}
}  // namespace kiyori::anima
