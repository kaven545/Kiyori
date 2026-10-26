// 真实ATXW全张量指纹/选定逐值输出与坏文件生命周期测试；不运行文本网络。
#include "harem_text_weights.h"

#include <algorithm>
#include <cstdlib>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <set>
#include <stdexcept>
#include <sys/stat.h>
#include <unistd.h>

namespace {
using namespace kiyori::anima;
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
template<class F> void rejected(F action, size_t& count) {
    try { action(); } catch (const std::runtime_error&) { ++count; return; }
    throw std::runtime_error("malformed Harem text weights accepted");
}
void put(std::vector<uint8_t>& data, size_t pos, uint64_t value, size_t width) {
    for (size_t i = 0; i < width; ++i) data.at(pos + i) = static_cast<uint8_t>(value >> (i * 8));
}
uint64_t word(const std::vector<uint8_t>& data, size_t pos, size_t width) {
    uint64_t value = 0;
    for (size_t i = 0; i < width; ++i) value |= static_cast<uint64_t>(data.at(pos + i)) << (i * 8);
    return value;
}
void write(const std::filesystem::path& path, const void* data, size_t size) {
    std::ofstream out(path, std::ios::binary | std::ios::trunc);
    require(static_cast<bool>(out.write(static_cast<const char*>(data), size)), "test write failed");
}
std::vector<uint8_t> header(const char* path) {
    std::vector<uint8_t> bytes(HaremTextHeaderBytes);
    std::ifstream input(path, std::ios::binary);
    require(static_cast<bool>(input.read(reinterpret_cast<char*>(bytes.data()), bytes.size())), "test header read failed");
    return bytes;
}
struct Temporary {
    std::filesystem::path root;
    Temporary() {
        char name[] = "/tmp/kiyori-atxw-XXXXXX";
        const auto value = ::mkdtemp(name);
        require(value != nullptr, "temporary test directory failed");
        root = value;
    }
    ~Temporary() { std::error_code error; std::filesystem::remove_all(root, error); }
};

size_t tests(const std::vector<uint8_t>& good) {
    size_t failures = 0;
    const auto index = parseHaremTextHeader(good, HaremTextFileBytes);
    require(index.size() == 428, "header tensor count differs");
    for (size_t size : {0U, 11U, 10879U, 10881U})
        rejected([&] { parseHaremTextHeader(std::vector<uint8_t>(size), HaremTextFileBytes); }, failures);
    rejected([&] { parseHaremTextHeader(good, HaremTextFileBytes - 1); }, failures);
    for (auto mutation : {std::pair<size_t, uint64_t>{0, 0}, {4, 2}, {8, 427}, {8, 0xffffffff}}) {
        auto bytes = good;
        put(bytes, mutation.first, mutation.second, 4);
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    // 定位真实头部字段，变异单个边界，不依赖张量条目顺序。
    size_t pos = 12;
    std::vector<size_t> lengths, ranks, dimensions, offsets, names;
    for (size_t i = 0; i < 428; ++i) {
        lengths.push_back(pos);
        const auto length = word(good, pos, 2); pos += 2;
        names.push_back(pos); pos += length;
        ranks.push_back(pos);
        const auto rank = good.at(pos++);
        dimensions.push_back(pos); pos += rank * 4;
        offsets.push_back(pos); pos += 8;
    }
    for (auto mutation : {std::pair<size_t, uint64_t>{lengths[0], 0}, {lengths[0], 129}}) {
        auto bytes = good; put(bytes, mutation.first, mutation.second, 2);
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    for (uint8_t value : {uint8_t{0}, uint8_t{'/'}, uint8_t{255}, uint8_t{'z'}}) {
        auto bytes = good; bytes[names[0]] = value;
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    for (uint8_t value : {uint8_t{0}, uint8_t{8}, uint8_t{255}}) {
        auto bytes = good; bytes[ranks[0]] = value;
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    for (uint64_t value : {uint64_t{0}, uint64_t{1}, uint64_t{0xffffffff}}) {
        auto bytes = good; put(bytes, dimensions[0], value, 4);
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    for (uint64_t value : {uint64_t{1}, HaremTextFileBytes, UINT64_MAX}) {
        auto bytes = good; put(bytes, offsets[0], value, 8);
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    {
        auto bytes = good; put(bytes, offsets[1], word(good, offsets[0], 8), 8);
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    bool duplicateTested = false;
    for (size_t i = 1; i < 428 && !duplicateTested; ++i) {
        if (word(good, lengths[0], 2) != word(good, lengths[i], 2)) continue;
        auto bytes = good;
        std::copy_n(good.data() + names[0], word(good, lengths[0], 2), bytes.data() + names[i]);
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
        duplicateTested = true;
    }
    require(duplicateTested && pos < good.size(), "duplicate/padding fixture missing");
    {
        auto bytes = good; bytes.back() = 1;
        rejected([&] { parseHaremTextHeader(bytes, HaremTextFileBytes); }, failures);
    }
    Temporary temporary;
    const auto path = temporary.root / "weights.bin";
    auto fixture = [&] {
        write(path, good.data(), good.size());
        require(::truncate(path.c_str(), HaremTextFileBytes) == 0, "sparse fixture extent failed");
    };
    fixture();
    {
        HaremTextWeights weights(path.string());
        for (const std::string name : {"", "unknown", "q.embed", "a.embed"})
            rejected([&] { weights.tensor(name); }, failures);
        rejected([&] { weights.embeddingRows("q.norm", {0}); }, failures);
        for (const std::string name : {"q.embed", "a.embed"}) {
            rejected([&] { weights.embeddingRows(name, {}); }, failures);
            rejected([&] { weights.embeddingRows(name, std::vector<uint32_t>(name == "q.embed" ? 513 : 257, 0)); }, failures);
            rejected([&] { weights.embeddingRows(name, {index.at(name).shape[0]}); }, failures);
            rejected([&] { weights.embeddingRows(name, {UINT32_MAX}); }, failures);
            require(weights.embeddingRows(name, {0, 1, 0}) == std::vector<float>(3072, 0), "sparse embedding differs");
        }
        require(weights.tensor("q.norm") == std::vector<float>(1024, 0), "sparse tensor differs");
        require(::truncate(path.c_str(), HaremTextFileBytes - 2) == 0, "truncate test failed");
        rejected([&] { weights.verifyUnchanged(); }, failures);
        rejected([&] { weights.tensor("q.norm"); }, failures);
        rejected([&] { weights.embeddingRows("q.embed", {0}); }, failures);
    }
    rejected([&] { HaremTextWeights weights(path.string()); }, failures);
    fixture();
    {
        HaremTextWeights weights(path.string());
        std::filesystem::rename(path, temporary.root / "old.bin");
        fixture();
        rejected([&] { weights.verifyUnchanged(); }, failures);
    }
    {
        HaremTextWeights weights(path.string());
        std::filesystem::remove(path);
        rejected([&] { weights.verifyUnchanged(); }, failures);
    }
    fixture();
    {
        HaremTextWeights weights(path.string());
        std::fstream file(path, std::ios::binary | std::ios::in | std::ios::out);
        const char value = 1;
        file.seekp(HaremTextHeaderBytes); file.write(&value, 1); file.flush();
        rejected([&] { weights.verifyUnchanged(); }, failures);
    }
    for (uint16_t value : {uint16_t{0x7c00}, uint16_t{0xfc00}, uint16_t{0x7e00}}) {
        fixture();
        std::fstream file(path, std::ios::binary | std::ios::in | std::ios::out);
        const uint8_t raw[2]{static_cast<uint8_t>(value), static_cast<uint8_t>(value >> 8)};
        for (const std::string name : {"q.norm", "q.embed"}) {
            file.seekp(HaremTextHeaderBytes + index.at(name).offset);
            file.write(reinterpret_cast<const char*>(raw), 2);
        }
        file.close();
        HaremTextWeights weights(path.string());
        rejected([&] { weights.tensor("q.norm"); }, failures);
        rejected([&] { weights.embeddingRows("q.embed", {0}); }, failures);
    }
    const auto link = temporary.root / "link.bin";
    std::filesystem::create_symlink(path, link);
    rejected([&] { HaremTextWeights weights(link.string()); }, failures);
    const auto fifo = temporary.root / "fifo";
    require(::mkfifo(fifo.c_str(), 0600) == 0, "FIFO fixture failed");
    rejected([&] { HaremTextWeights weights(fifo.string()); }, failures);
    rejected([&] { HaremTextWeights weights(temporary.root.string()); }, failures);
    rejected([&] { HaremTextWeights weights(""); }, failures);
    rejected([&] { HaremTextWeights weights(std::string("a\0b", 3)); }, failures);
    rejected([&] { HaremTextWeights weights(std::string(4097, 'a')); }, failures);
    rejected([&] { HaremTextWeights weights((temporary.root / "missing").string()); }, failures);
    return failures;
}
void dump(const std::filesystem::path& path, const std::vector<float>& values) {
    write(path, values.data(), values.size() * sizeof(float));
}
}  // namespace

int main(int argc, char** argv) {
    try {
        require(argc == 3, "expected ATXW and output directory");
        const std::filesystem::path output = argv[2];
        const auto rejectedCount = tests(header(argv[1]));
        HaremTextWeights weights(argv[1]);
        std::ofstream fingerprints(output / "fingerprints.tsv");
        const std::set<std::string> selected{"q.norm", "q.0.qn", "q.0.q", "q.27.down", "a.0.ca_kn",
            "a.0.fc1", "a.5.fc2", "a.out", "a.norm"};
        size_t decoded = 0;
        for (const auto& entry : weights.index()) {
            if (entry.first == "q.embed" || entry.first == "a.embed") continue;
            const auto values = weights.tensor(entry.first);
            uint64_t sum = 0, weighted = 0;
            for (size_t i = 0; i < values.size(); ++i) {
                uint32_t bits;
                std::memcpy(&bits, &values[i], sizeof(bits));
                sum += bits; weighted += static_cast<uint64_t>(bits) * (i + 1);
            }
            fingerprints << entry.first << '\t' << values.size() << '\t' << sum << '\t' << weighted << '\n';
            if (selected.count(entry.first)) dump(output / (entry.first + ".f32"), values);
            ++decoded;
        }
        for (const std::string name : {"q.embed", "a.embed"}) {
            const auto last = weights.index().at(name).shape[0] - 1;
            dump(output / (name + ".f32"), weights.embeddingRows(name, {0, 1, 42, last, 42}));
        }
        weights.verifyUnchanged();
        require(static_cast<bool>(fingerprints), "fingerprint write failed");
        std::cout << "{\"status\":\"harem_text_weights_decoded\",\"tensors\":" << decoded
                  << ",\"rejected\":" << rejectedCount << ",\"device_executed\":false}\n";
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
