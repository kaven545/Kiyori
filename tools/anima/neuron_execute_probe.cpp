// 独立图执行/数值探针；不编入 APK，不自动选择库、回退后端或操作设备。
#include "neuron_runtime.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <sys/stat.h>

using namespace kiyori::anima;
namespace {
using Clock = std::chrono::steady_clock;
template <typename Value> std::vector<Value> read(const char* path, size_t maximum) {
    std::ifstream stream(path, std::ios::binary | std::ios::ate);
    const auto bytes = stream.tellg();
    if (!stream || bytes <= 0 || static_cast<uint64_t>(bytes) > maximum || bytes % sizeof(Value) != 0)
        throw std::runtime_error("input must be nonempty, bounded and exactly aligned");
    std::vector<Value> values(static_cast<size_t>(bytes) / sizeof(Value));
    stream.seekg(0);
    stream.read(reinterpret_cast<char*>(values.data()), static_cast<std::streamsize>(bytes));
    if (!stream) throw std::runtime_error("input read failed");
    return values;
}
void finite(const std::vector<float>& values) {
    for (float value : values) if (!std::isfinite(value)) throw std::runtime_error("non-finite reference or input");
}
long long micros(Clock::time_point begin, Clock::time_point end) {
    return std::chrono::duration_cast<std::chrono::microseconds>(end - begin).count();
}
}

int main(int argc, char** argv) {
    try {
        if (argc < 6 || argc > 8)
            throw std::runtime_error("usage: neuron_execute_probe ADAPTER DLA NEW_OUTPUT_DIR EXPECTED_FP32 INPUT_FP32...");
        const uint32_t littleEndian = 1;
        if (sizeof(float) != 4 || !std::numeric_limits<float>::is_iec559 ||
                *reinterpret_cast<const uint8_t*>(&littleEndian) != 1)
            throw std::runtime_error("probe requires little-endian IEEE FP32");
        auto data = std::make_shared<const std::vector<uint8_t>>(read<uint8_t>(argv[2], 512 * 1024 * 1024));
        const auto expected = read<float>(argv[4], 256 * 1024 * 1024);
        finite(expected);
        std::vector<std::vector<float>> values;
        for (int index = 5; index < argc; ++index) {
            values.push_back(read<float>(argv[index], 256 * 1024 * 1024));
            finite(values.back());
        }
        std::vector<const std::vector<float>*> inputs;
        std::vector<size_t> bytes;
        for (const auto& value : values) { inputs.push_back(&value); bytes.push_back(value.size() * sizeof(float)); }
        // 必须是新目录；不覆盖旧报告或将部分失败写成成功。输入在此之前已读取并核对。
        if (mkdir(argv[3], 0700) != 0) throw std::runtime_error("output directory must be new with an existing parent");
        NeuronRuntime runtime(argv[1]);
        const auto version = runtime.version();
        const auto devices = runtime.deviceNames();
        std::vector<float> actual;
        const auto restoreBegin = Clock::now();
        Clock::time_point restoreEnd, executeEnd;
        {
            NeuronGraph graph(runtime, data, bytes, expected.size() * sizeof(float));
            restoreEnd = Clock::now();
            graph.execute(inputs, actual);
            executeEnd = Clock::now();
        }
        double squared = 0, baseline = 0, maximum = 0;
        for (size_t index = 0; index < expected.size(); ++index) {
            const double delta = static_cast<double>(actual[index]) - expected[index];
            squared += delta * delta;
            baseline += static_cast<double>(expected[index]) * expected[index];
            maximum = std::max(maximum, std::abs(delta));
        }
        const double rmse = std::sqrt(squared / expected.size());
        const double relative = rmse / std::max(std::sqrt(baseline / expected.size()), 1e-30);
        const std::string directory = argv[3];
        std::ofstream tensor(directory + "/output.bin", std::ios::binary);
        tensor.write(reinterpret_cast<const char*>(actual.data()), actual.size() * sizeof(float));
        tensor.close();
        if (!tensor) throw std::runtime_error("probe output write failed");
        std::ofstream report(directory + "/report.json");
        report.precision(17);
        report << "{\"schema_version\":1,\"status\":\"adapter_graph_compute_completed\",\"runtime\":["
               << static_cast<unsigned>(version.major) << ',' << static_cast<unsigned>(version.minor) << ','
               << static_cast<unsigned>(version.patch) << "],\"enumerated_device_count\":" << devices.size()
               << ",\"input_count\":" << inputs.size() << ",\"output_bytes\":" << actual.size() * sizeof(float)
               << ",\"restore_elapsed_us\":" << micros(restoreBegin, restoreEnd)
               << ",\"execute_elapsed_us\":" << micros(restoreEnd, executeEnd)
               << ",\"rmse\":" << rmse << ",\"relative_rmse\":" << relative << ",\"max_absolute_error\":" << maximum
               << ",\"adapter_compute_completed\":true,\"hardware_execution_verified\":false,"
                  "\"application_context_verified\":false,\"numerical_accepted\":false,"
                  "\"limits\":[\"Explicit operator-supplied DLA, FP32 inputs and expected output; no source authentication.\","
                  "\"Successful compute or device enumeration does not identify the actual execution hardware.\","
                  "\"Call timings include wrapper and driver work; not isolated NPU kernel or generation timings.\","
                  "\"Standalone process permissions and linker namespace do not validate application execution.\"]}\n";
        report.close();
        if (!report) throw std::runtime_error("probe report write failed");
        std::cout << "adapter compute completed; output and errors recorded, hardware and numerical acceptance unverified\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "neuron_execute_probe: " << error.what() << '\n';
        return 1;
    }
}
