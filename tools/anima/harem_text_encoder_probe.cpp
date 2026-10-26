#include "harem_text_encoder.h"
#include <MNN/expr/ExecutorScope.hpp>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void require(bool valid, const char* reason) { if (!valid) throw std::runtime_error(reason); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t maximum) {
    std::ifstream input(path, std::ios::binary | std::ios::ate);
    const auto size = input.tellg();
    require(input.good() && size > 0 && static_cast<size_t>(size) <= maximum * sizeof(T) && size % sizeof(T) == 0,
        "text expression fixture size invalid");
    std::vector<T> result(static_cast<size_t>(size) / sizeof(T));
    input.seekg(0);
    require(static_cast<bool>(input.read(reinterpret_cast<char*>(result.data()), size)), "text expression fixture read failed");
    return result;
}
void write(const std::filesystem::path& path, const std::vector<float>& values) {
    require(!std::filesystem::exists(path), "text expression output already exists");
    std::ofstream out(path, std::ios::binary);
    out.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(float)); out.close();
    require(out.good(), "text expression output write failed");
}
template<class F> void rejected(F action, size_t& count) {
    const auto previous = MNN::Express::ExecutorScope::Current();
    try { action(); } catch (const std::runtime_error&) {
        require(previous == MNN::Express::ExecutorScope::Current(), "failed text call changed caller executor");
        ++count; return;
    }
    throw std::runtime_error("invalid text expression request accepted");
}
size_t tests(const HaremTextWeights& weights) {
    size_t count = 0;
    std::atomic_bool cancel{false};
    for (const auto& ids : {std::vector<uint32_t>{}, std::vector<uint32_t>(513, 0), std::vector<uint32_t>{151643},
            std::vector<uint32_t>{151936}, std::vector<uint32_t>{UINT32_MAX}})
        rejected([&] { encodeHaremQwen(weights, ids, 4, cancel); }, count);
    for (int threads : {0, 9}) rejected([&] { encodeHaremQwen(weights, {1}, threads, cancel); }, count);
    auto adapter = [&](const std::vector<float>& source, const std::vector<uint32_t>& ids,
                       const std::vector<float>& values, int threads = 4) {
        encodeHaremAdapter(weights, source, ids, values, threads, cancel);
    };
    std::vector<float> source(1024, 0), nanSource(1024, 0);
    nanSource[42] = std::numeric_limits<float>::quiet_NaN();
    for (const auto& value : {std::vector<float>{}, std::vector<float>(1025, 0), std::vector<float>(513 * 1024, 0), nanSource})
        rejected([&] { adapter(value, {1}, {1}); }, count);
    rejected([&] { adapter(source, {}, {}); }, count);
    rejected([&] { adapter(source, std::vector<uint32_t>(257, 1), std::vector<float>(257, 1)); }, count);
    rejected([&] { adapter(source, {0, 1}, {1}); }, count);
    rejected([&] { adapter(source, {0, 1}, {std::numeric_limits<float>::quiet_NaN(), 1}); }, count);
    rejected([&] { adapter(source, {32128, 1}, {1, 1}); }, count);
    rejected([&] { adapter(source, {0}, {1}); }, count);
    rejected([&] { adapter(source, {1}, {0.5F}); }, count);
    for (int threads : {0, 9}) rejected([&] { adapter(source, {1}, {1}, threads); }, count);
    return count;
}
void metrics(std::ostream& out, const HaremTextMetrics& value) {
    out << "{\"load_seconds\":" << value.loadSeconds << ",\"compute_seconds\":" << value.computeSeconds << ",\"actual_cpu_backends\":[";
    for (size_t i = 0; i < value.actualCpuBackends.size(); ++i) { if (i) out << ','; out << value.actualCpuBackends[i]; }
    out << "]}";
}
}  // namespace

int main(int argc, char** argv) {
    try {
        require(argc == 4, "expected weights, fixture directory and mode");
        const std::filesystem::path root = argv[2];
        const std::string mode = argv[3];
        require(mode == "normal" || mode == "reject" || mode == "qcancel0" || mode == "qcancel1" || mode == "qcancel28" ||
            mode == "acancel0" || mode == "acancel1" || mode == "acancel7" || mode == "qthrow1" || mode == "athrow1", "invalid text probe mode");
        HaremTextWeights weights(argv[1]);
        const auto previous = MNN::Express::ExecutorScope::Current();
        if (mode == "reject") {
            const auto count = tests(weights);
            std::cout << "{\"rejected\":" << count << ",\"caller_executor_restored\":true}\n";
            return 0;
        }
        const auto qids = read<uint32_t>(root / "qwen.ids", 512), ids = read<uint32_t>(root / "t5.ids", 256);
        const auto tokenWeights = read<float>(root / "weights.f32", 256);
        std::atomic_bool cancel{mode == "qcancel0"};
        size_t qsteps = 0, asteps = 0;
        std::optional<HaremQwenEncoding> qwen;
        std::optional<HaremAdapterEncoding> adapter;
        bool observerThrew = false;
        try {
            if (mode[0] != 'a') {
                qwen = encodeHaremQwen(weights, qids, 4, cancel, [&](size_t done) {
                    require(done == ++qsteps, "Qwen progress order invalid");
                    if (mode == "qthrow1") { observerThrew = true; throw std::runtime_error("test observer rejected"); }
                    if ((mode == "qcancel1" && done == 1) || (mode == "qcancel28" && done == 28)) cancel.store(true);
                });
                require(previous == MNN::Express::ExecutorScope::Current(), "Qwen changed caller executor");
            }
            if (mode == "normal" || mode[0] == 'a') {
                const auto source = mode == "normal" ? qwen->hidden : read<float>(root / "expected-qwen.f32", 512 * 1024);
                cancel.store(mode == "acancel0");
                adapter = encodeHaremAdapter(weights, source, ids, tokenWeights, 4, cancel, [&](size_t done) {
                    require(done == ++asteps, "Adapter progress order invalid");
                    if (mode == "athrow1") { observerThrew = true; throw std::runtime_error("test observer rejected"); }
                    if ((mode == "acancel1" && done == 1) || (mode == "acancel7" && done == 7)) cancel.store(true);
                });
            }
        } catch (const std::runtime_error&) { if (!observerThrew) throw; }
        require(previous == MNN::Express::ExecutorScope::Current(), "Adapter/error changed caller executor");
        if (mode != "normal") {
            require((mode[0] == 'a' ? !adapter : !qwen) && (cancel.load() || observerThrew), "partial text result was published");
            std::cout << "{\"cancelled\":" << (cancel.load() ? "true" : "false") << ",\"observer_rejected\":"
                << (observerThrew ? "true" : "false") << ",\"caller_executor_restored\":true,\"partial_output\":false}\n";
            return 0;
        }
        require(qwen && adapter && qsteps == 28 && asteps == 7, "text chain progress incomplete");
        write(root / "actual-qwen.f32", qwen->hidden);
        write(root / "actual-adapter.f32", adapter->output);
        write(root / "actual-context.f32", adapter->context);
        std::ofstream report(root / "execution.json");
        report << "{\"status\":\"harem_raw_text_cpu_executed\",\"qwen_layers\":28,\"adapter_graphs\":7,\"qwen\":";
        metrics(report, qwen->metrics); report << ",\"adapter\":"; metrics(report, adapter->metrics);
        report << ",\"caller_executor_restored\":true,\"device_executed\":false}\n"; report.close();
        require(report.good(), "text execution report failed");
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
