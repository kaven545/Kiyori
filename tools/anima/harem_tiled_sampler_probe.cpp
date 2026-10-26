#include "harem_tiled_sampler.h"
#include "harem_host_kernels.h"

#include <algorithm>
#include <cmath>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("tiled sampler probe mismatch"); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t count) {
    std::ifstream stream(path, std::ios::binary | std::ios::ate);
    check(stream.good() && stream.tellg() == static_cast<std::streamoff>(count * sizeof(T)));
    std::vector<T> data(count); stream.seekg(0);
    check(static_cast<bool>(stream.read(reinterpret_cast<char*>(data.data()), count * sizeof(T)))); return data;
}
template<class T> void write(const std::filesystem::path& path, const std::vector<T>& values) {
    check(!std::filesystem::exists(path)); std::ofstream stream(path, std::ios::binary);
    stream.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(T)); stream.close(); check(stream.good());
}
struct Backend final : HaremBackend {
    std::filesystem::path root;
    const HaremTiledSamplingRequest& request;
    const std::vector<uint8_t>& amod;
    std::vector<int16_t> condition;
    size_t calls = 0, faultAt = SIZE_MAX;
    const void* conditionPointer = nullptr;
    void* bridgeA = nullptr; void* bridgeB = nullptr;
    Backend(std::filesystem::path directory, const HaremTiledSamplingRequest& r, const std::vector<uint8_t>& a)
        : root(std::move(directory)), request(r), amod(a), condition(read<int16_t>(root / "condition.i16", 256 * 1024)) {}
    void execute(size_t graph, const std::vector<NeuronInputBytes>& inputs, NeuronOutputBytes output) override {
        check(graph == calls % 4 && inputs.size() == (graph == 3 ? 70 : 68));
        const size_t tile = (calls / 4) % request.plan.tiles.size();
        const size_t step = request.firstStep + calls / (4 * request.plan.tiles.size());
        check(step < request.steps && inputs[1].size == condition.size() * 2 && !std::memcmp(inputs[1].data, condition.data(), inputs[1].size));
        if (calls == 0) conditionPointer = inputs[1].data;
        check(conditionPointer == inputs[1].data && inputs[2].size == 512);
        const auto* auxiliary = static_cast<const int16_t*>(inputs[2].data);
        check(std::all_of(auxiliary, auxiliary + 256, [](int16_t value) { return value == 0; }));
        for (size_t index = 3; index < inputs.size() - 2; ++index) {
            const size_t offset = 20 + (step * 254 + graph * 63 + index - 3) * 4096;
            check(inputs[index].size == 4096 && offset + 4096 <= amod.size() && !std::memcmp(inputs[index].data, amod.data() + offset, 4096));
        }
        for (size_t plane = 0; plane < 2; ++plane) {
            auto wanted = read<int16_t>(root / ("rope-" + std::to_string(tile) + (plane == 0 ? "-cos.i16" : "-sin.i16")), 4032 * 128);
            const auto& actual = inputs[inputs.size() - 2 + plane];
            check(actual.size == wanted.size() * 2);
            const auto* data = static_cast<const int16_t*>(actual.data);
            for (size_t i = 0; i < wanted.size(); ++i) check(std::abs(static_cast<int>(data[i]) - wanted[i]) <= 1);
        }
        const auto tag = std::to_string(step) + "-" + std::to_string(tile);
        if (graph == 0) {
            auto patch = read<int16_t>(root / ("patch-" + tag + ".i16"), 4032 * 68);
            check(inputs[0].size == patch.size() * 2 && !std::memcmp(inputs[0].data, patch.data(), inputs[0].size));
        } else {
            check(inputs[0].data == (graph == 2 ? bridgeB : bridgeA));
            const auto* data = static_cast<const uint8_t*>(inputs[0].data);
            check(inputs[0].size == 4032 * 2048 * 2 && data[0] == graph + 9 && data[inputs[0].size - 1] == graph + 9);
        }
        check(inputs[0].data != output.data && output.size == 4032 * (graph == 3 ? 64u : 2048u) * 2);
        if (graph == 0) bridgeA = output.data;
        if (graph == 1) bridgeB = output.data;
        if (graph == 2) check(output.data == bridgeA);
        ++calls;
        if (calls == faultAt) throw std::runtime_error("synthetic tiled graph failure");
        if (graph == 3) {
            auto prediction = read<int16_t>(root / ("prediction-" + tag + ".i16"), 4032 * 64);
            std::memcpy(output.data, prediction.data(), output.size);
        } else std::memset(output.data, static_cast<int>(graph + 10), output.size);
    }
};
template<class F> void rejects(F action, size_t& count) {
    try { action(); } catch (const std::runtime_error&) { ++count; return; }
    throw std::runtime_error("bad tiled sample accepted");
}
}  // namespace

int main(int argc, char** argv) {
    try {
        check(argc == 3);
        const std::filesystem::path root(argv[1]);
        const auto config = read<uint32_t>(root / "grid.u32", 6);
        const auto scales = read<float>(root / "scales.f32", 5);
        HaremTiledSamplingRequest request{bestHaremTiles(config[0], config[1]), config[2], config[3], scales[0], scales[1], scales[2], scales[3], scales[4]};
        auto raw = read<uint8_t>(argv[2], 20 + request.steps * 1040384); HaremModulations amod(raw);
        auto base = read<float>(root / "base.f32", 16 * config[4] * config[5]);
        auto noise = read<float>(root / "noise.f32", 16 * request.plan.height * request.plan.width);
        auto context = read<float>(root / "context.f32", 256 * 1024);
        const auto initial = prepareHaremRefinement(config[4], config[5], base, request.plan, noise, haremSigmas(request.steps)[request.firstStep]);
        write(root / "prepared.f32", initial);
        std::atomic_bool cancel{false}; Backend backend(root, request, raw);
        size_t events = 0;
        auto result = refineHaremTiledFlow(request, config[4], config[5], base, noise, context, amod, backend, cancel,
            [&](size_t done, size_t total) { check(done == events++ && total == (request.steps - request.firstStep) * request.plan.tiles.size() * 4); });
        check(result.completed && result.completedSteps == request.steps - request.firstStep && events == backend.calls + 1);
        write(root / "sampled.f32", result.modelLatent);
        size_t rejected = 0, cancelled = 0;
        if (request.plan.tiles.size() == 1) {
            for (size_t mode = 0; mode < 12; ++mode) {
                auto bad = request; auto badInitial = initial; auto badContext = context;
                if (mode == 0) bad.firstStep = 0;
                if (mode == 1) bad.firstStep = request.steps;
                if (mode == 2) bad.steps = 9;
                if (mode == 3) bad.steps = request.steps == 6 ? 8 : 6;
                if (mode == 4) bad.patchScale = 0;
                if (mode == 5) bad.contextScale = std::numeric_limits<float>::quiet_NaN();
                if (mode == 6) bad.velocityScale = -1;
                if (mode == 7) bad.cosineScale = 0;
                if (mode == 8) bad.plan.tiles[0].top = 2;
                if (mode == 9) badInitial.pop_back();
                if (mode == 10) badInitial[0] = std::numeric_limits<float>::infinity();
                if (mode == 11) badContext.pop_back();
                Backend unused(root, request, raw);
                rejects([&] { sampleHaremTiledFlow(bad, badInitial, badContext, amod, unused, cancel); }, rejected);
                check(unused.calls == 0);
            }
            for (float sigma : {0.f, -1.f, 1.1f, std::numeric_limits<float>::quiet_NaN()})
                rejects([&] { prepareHaremRefinement(config[4], config[5], base, request.plan, noise, sigma); }, rejected);
            auto invalidNoise = noise; invalidNoise[0] = std::numeric_limits<float>::quiet_NaN();
            rejects([&] { prepareHaremRefinement(config[4], config[5], base, request.plan, invalidNoise, .5f); }, rejected);
            for (size_t boundary = 0; boundary <= backend.calls; ++boundary) {
                Backend test(root, request, raw); cancel.store(false);
                auto stopped = sampleHaremTiledFlow(request, initial, context, amod, test, cancel,
                    [&](size_t done, size_t) { if (done == boundary) cancel.store(true); });
                check(!stopped.completed && stopped.modelLatent.empty()); ++cancelled;
            }
            cancel.store(false);
            for (size_t failure : {1u, 4u, 8u}) {
                Backend test(root, request, raw); test.faultAt = failure;
                rejects([&] { sampleHaremTiledFlow(request, initial, context, amod, test, cancel); }, rejected);
            }
            for (size_t boundary : {0u, 4u, 8u}) {
                Backend test(root, request, raw);
                rejects([&] { sampleHaremTiledFlow(request, initial, context, amod, test, cancel,
                    [&](size_t done, size_t) { if (done == boundary) throw std::runtime_error("synthetic observer failure"); }); }, rejected);
            }
        }
        std::cout << "{\"graphs\":" << backend.calls << ",\"events\":" << events << ",\"rejected\":" << rejected
                  << ",\"cancelled_without_latent\":" << cancelled << ",\"synthetic_backend\":true,\"device_executed\":false}\n";
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
