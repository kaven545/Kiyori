#include "host_kernels.h"

#include <cmath>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
size_t rejected = 0;
template<class F> void rejects(F operation) {
    try {
        operation();
    } catch (const std::runtime_error&) {
        ++rejected;
        return;
    }
    throw std::runtime_error("invalid host API call was accepted");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 2) throw std::runtime_error("expected report path");
        std::vector<float> residual(8, 90000), branch(8, 0.25f), gate(4, 1), output;
        kiyori::anima::finishBranch(2, 4, residual, branch, gate, output);
        for (const float value : output) if (value != 90000.25f) throw std::runtime_error("FP32 residual changed");
        rejects([&] { kiyori::anima::finishBranch(2, 4, residual, branch, gate, residual); });
        rejects([&] { kiyori::anima::finishBranch(0, 4, residual, branch, gate, output); });
        rejects([&] { kiyori::anima::finishBranch(2, 3, residual, branch, gate, output); });
        branch[0] = std::numeric_limits<float>::infinity();
        rejects([&] { kiyori::anima::finishBranch(2, 4, residual, branch, gate, output); });
        std::vector<float> embedding(4, 0), shared(12, 0), first(8, 0), second(24, 0), modulation, normalized;
        kiyori::anima::prepareBranch(2, 4, 2, residual, embedding, shared, first, second, modulation, normalized);
        for (const float value : normalized) if (value != 0) throw std::runtime_error("constant LayerNorm changed");
        rejects([&] { kiyori::anima::prepareBranch(2, 4, 2, residual, embedding, shared, first, second, modulation, modulation); });
        rejects([&] { kiyori::anima::prepareBranch(2, 4, 2, residual, embedding, shared, first, second, modulation, residual); });
        rejects([&] { kiyori::anima::prepareBranch(2, 4, 0, residual, embedding, shared, first, second, modulation, normalized); });
        first[0] = std::numeric_limits<float>::quiet_NaN();
        rejects([&] { kiyori::anima::prepareBranch(2, 4, 2, residual, embedding, shared, first, second, modulation, normalized); });
        std::ofstream report(argv[1]);
        report << "{\"valid_cases\":2,\"invalid_calls_rejected\":" << rejected << "}\n";
        report.close();
        if (!report) throw std::runtime_error("API test report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
