// 固定真实512边界的CPU热路径对照；不加载驱动，不代表手机耗时。
#include "host_kernels.h"
#include "attention_host_kernels.h"
#include "host_parallel.h"

#include <chrono>
#include <cmath>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
std::vector<float> values(size_t count, float scale) {
    std::vector<float> result(count);
    for (size_t i = 0; i < count; ++i) result[i] = static_cast<float>(static_cast<int>(i % 251) - 125) * scale;
    return result;
}
}
int main(int argc, char** argv) {
    try {
        if (argc != 4) throw std::runtime_error("expected output, timing paths and thread count");
        kiyori::anima::HostParallelScope parallel(std::stoi(argv[3]));
        constexpr size_t rows = 1024, dimension = 2048;
        auto residual = values(rows * dimension, .01f), embedding = values(dimension, .002f);
        auto shared = values(3 * dimension, .0001f), first = values(256 * dimension, .00002f);
        auto second = values(3 * dimension * 256, .00001f), projection = values(64 * dimension, .0001f);
        auto norm = values(128, .0001f), cos = values(rows * 64, .001f), sin = values(rows * 64, .0001f);
        std::vector<float> modulation, normalized, query, key, output, patches;
        const auto started = std::chrono::steady_clock::now();
        kiyori::anima::prepareBranch(rows, dimension, 256, residual, embedding, shared, first, second, modulation, normalized);
        kiyori::anima::prepareAttentionQk(kiyori::anima::AttentionKind::Self, rows, rows,
            normalized, residual, norm, norm, cos, sin, query, key);
        std::vector<float> gate(modulation.begin() + 2 * dimension, modulation.end());
        kiyori::anima::finishBranch(rows, dimension, residual, normalized, gate, output);
        kiyori::anima::linearFp32(rows, dimension, 64, output, projection, patches);
        const auto elapsed = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - started).count();
        std::ofstream binary(argv[1], std::ios::binary);
        for (const auto* tensor : {&modulation, &normalized, &query, &key, &output, &patches})
            binary.write(reinterpret_cast<const char*>(tensor->data()), tensor->size() * sizeof(float));
        binary.close();
        std::ofstream report(argv[2]);
        report << "{\"elapsed_us\":" << elapsed << ",\"rows\":1024,\"dimension\":2048,\"device_executed\":false}\n";
        report.close();
        if (!binary || !report) throw std::runtime_error("benchmark output failed");
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
