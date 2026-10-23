#include "flow_host_kernels.h"

#include <cmath>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
size_t rejected = 0;
void check(bool condition) {
    if (!condition) throw std::runtime_error("Flow native scalar test failed");
}
template<class F> void rejects(F operation) {
    try { operation(); } catch (const std::runtime_error&) { ++rejected; return; }
    throw std::runtime_error("invalid Flow API call accepted");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        if (argc != 2) throw std::runtime_error("expected report path");
        using namespace kiyori::anima;
        auto sigmas = flowSigmas(8);
        check(sigmas.front() == 1 && sigmas.back() == 0);
        for (size_t index = 0; index < 8; ++index) check(sigmas[index] > sigmas[index + 1]);
        check(std::abs(flowSigmas(12)[1] - 3 * .917 / (1 + 2 * .917)) < 1e-7);
        std::vector<float> latent(128, 3), velocity(128, 2), output;
        for (size_t index = 0; index < 8; ++index) {
            eulerFlowStep(2, 4, latent, velocity, sigmas[index], sigmas[index + 1], output);
            latent.swap(output);
        }
        for (float value : latent) check(std::abs(value - 1) < 1e-6);
        modelToVaeLatent(2, 4, latent, output);
        check(std::abs(output[0] - (2.8184f - .7571f)) < 2e-6);
        check(std::abs(output[127] - (1.9160f - .2921f)) < 2e-6);
        rejects([&] { flowSigmas(0); });
        rejects([&] { flowSigmas(9); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 0, 0, output); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, .5f, .6f, output); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 1.1f, 0, output); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 1, -1, output); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 1, std::numeric_limits<float>::quiet_NaN(), output); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 1, 0, latent); });
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 1, 0, velocity); });
        rejects([&] { eulerFlowStep(2, 6, latent, velocity, 1, 0, output); });
        rejects([&] { modelToVaeLatent(2, 4, latent, latent); });
        rejects([&] { modelToVaeLatent(3, 4, latent, output); });
        velocity[0] = std::numeric_limits<float>::infinity();
        rejects([&] { eulerFlowStep(2, 4, latent, velocity, 1, 0, output); });
        latent[0] = std::numeric_limits<float>::quiet_NaN();
        rejects([&] { modelToVaeLatent(2, 4, latent, output); });
        std::ofstream report(argv[1]);
        report << "{\"valid_cases\":3,\"invalid_calls_rejected\":" << rejected << "}\n";
        report.close();
        if (!report) throw std::runtime_error("Flow test report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
