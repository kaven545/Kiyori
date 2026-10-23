// 取消先于模型/驱动加载，但不能绕过请求验证；词表边界跟随真实 embedding，不能混用 BPE 大小。
#include "generation_pipeline.h"

#include <iostream>
#include <limits>
#include <stdexcept>

using namespace kiyori::anima;

int main(int argc, char** argv) {
    try {
        if (argc != 2) throw std::runtime_error("requires an existing absolute test directory");
        PackageAssets assets(argv[1]);
        std::atomic_bool cancelled{true};
        size_t accepted = 0, rejected = 0;
        const auto baseline = [] {
            GenerationRequest request;
            request.qwenIds = {42}; request.t5Ids = {1}; request.t5Weights = {1};
            request.noise.resize(16 * 64 * 64, 0);
            return request;
        };
        const auto valid = [&](const GenerationRequest& request) {
            if (encodeCondition(assets, request, cancelled) ||
                generateImage(assets, request, "/must-not-load-neuron.so", cancelled))
                throw std::runtime_error("cancelled request produced output");
            ++accepted;
        };
        const auto invalid = [&](const GenerationRequest& request) {
            for (bool image : {false, true}) {
                bool refused = false;
                try {
                    if (image) (void)generateImage(assets, request, "/must-not-load-neuron.so", cancelled);
                    else (void)encodeCondition(assets, request, cancelled);
                } catch (const std::runtime_error&) { refused = true; }
                if (!refused) throw std::runtime_error("invalid request bypassed validation through cancellation");
                ++rejected;
            }
        };
        for (uint32_t id : {0U, 151642U, 151644U, 151935U}) {
            auto request = baseline(); request.qwenIds = {id}; valid(request);
        }
        for (uint32_t id : {151643U, 151936U, std::numeric_limits<uint32_t>::max()}) {
            auto request = baseline(); request.qwenIds = {id}; invalid(request);
        }
        auto request = baseline(); request.steps = 12; request.threads = 8; valid(request);
        request = baseline(); request.qwenIds.assign(512, 42); request.t5Ids.assign(512, 32127);
        request.t5Ids.back() = 1; request.t5Weights.assign(512, 1); valid(request);
        request = baseline(); request.qwenIds.clear(); invalid(request);
        request = baseline(); request.qwenIds.assign(513, 42); invalid(request);
        request = baseline(); request.t5Ids.clear(); request.t5Weights.clear(); invalid(request);
        request = baseline(); request.t5Ids = {32128, 1}; request.t5Weights = {1, 1}; invalid(request);
        request = baseline(); request.t5Ids = {2}; invalid(request);
        request = baseline(); request.t5Weights = {0.5f}; invalid(request);
        request = baseline(); request.t5Weights.clear(); invalid(request);
        request = baseline(); request.t5Weights = {std::numeric_limits<float>::quiet_NaN()}; invalid(request);
        request = baseline(); request.noise.pop_back(); invalid(request);
        request = baseline(); request.noise[0] = std::numeric_limits<float>::infinity(); invalid(request);
        for (int threads : {0, 9}) { request = baseline(); request.threads = threads; invalid(request); }
        for (size_t steps : {7U, 9U}) { request = baseline(); request.steps = steps; invalid(request); }
        std::cout << "{\"status\":\"generation_request_boundaries_verified\",\"valid_cancelled\":" << accepted
                  << ",\"invalid_rejected\":" << rejected << ",\"device_executed\":false}\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
