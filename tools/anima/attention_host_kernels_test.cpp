#include "attention_host_kernels.h"

#include <cmath>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

using namespace kiyori::anima;
namespace {
void check(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
}
int main(int argc, char** argv) {
    try {
        check(argc == 2, "usage: attention_host_kernels_test REPORT");
        std::vector<float> query(2048, 377), key(2048, 377), weight(128, 1), cosine(64, 1), sine(64, 0), outQ, outK;
        size_t valid = 0, rejected = 0;
        auto run = [&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, weight, cosine, sine, outQ, outK); };
        run();
        for (float value : outQ) check(std::abs(value - 1) < 1e-6, "large QK normalization failed");
        ++valid;
        query.assign(2048, 0); key.assign(2048, 0);
        run();
        for (float value : outQ) check(value == 0 && std::isfinite(value), "zero QK normalization failed");
        ++valid;
        query.assign(2048, 2e30f); key.assign(2048, -2e30f);
        run();
        for (float value : outQ) check(std::abs(value - 1) < 1e-6, "finite large QK square overflowed");
        for (float value : outK) check(std::abs(value + 1) < 1e-6, "finite large key square overflowed");
        ++valid;
        query.assign(2048, 1); key.assign(2048, 1);
        auto rejects = [&](auto operation) {
            bool threw = false;
            try { operation(); } catch (const std::runtime_error&) { threw = true; }
            check(threw, "invalid attention host input accepted");
            ++rejected;
        };
        rejects([&] { prepareAttentionQk(static_cast<AttentionKind>(7), 1, 1, query, key, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 0, 1, query, key, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1025, 1025, query, key, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 2, query, key, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Cross, 1, 1, query, key, weight, weight, {}, {}, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, {}, key, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, {}, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, {}, weight, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, {}, cosine, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, weight, {}, sine, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, weight, cosine, {}, outQ, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, weight, cosine, sine, outQ, outQ); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, weight, cosine, sine, query, outK); });
        rejects([&] { prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, weight, weight, cosine, sine, outQ, weight); });
        rejects([&] { auto bad = query; bad[0] = std::numeric_limits<float>::infinity(); prepareAttentionQk(AttentionKind::Self, 1, 1, bad, key, weight, weight, cosine, sine, outQ, outK); });
        rejects([&] { auto bad = weight; bad[0] = std::numeric_limits<float>::quiet_NaN(); prepareAttentionQk(AttentionKind::Self, 1, 1, query, key, bad, weight, cosine, sine, outQ, outK); });
        std::ofstream report(argv[1]);
        check(report.good(), "cannot create attention API report");
        report << "{\"valid_cases\":" << valid << ",\"invalid_calls_rejected\":" << rejected << "}\n";
        check(report.good(), "attention API report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
