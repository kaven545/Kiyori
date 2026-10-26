#include "harem_sampler.h"

#include <algorithm>
#include <cstring>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <string>

namespace {
using namespace kiyori::anima;
void check(bool value) { if (!value) throw std::runtime_error("Harem sampler probe failed"); }
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t count) {
    std::ifstream file(path, std::ios::binary);
    std::vector<T> result(count);
    file.read(reinterpret_cast<char*>(result.data()), count * sizeof(T));
    check(file.good() && file.peek() == std::char_traits<char>::eof());
    return result;
}
struct Fixture {
    HaremSamplingRequest request;
    std::vector<float> noise, context;
    std::vector<int16_t> cosine, sine, condition, prediction;
    std::vector<std::vector<int16_t>> patches;
    std::vector<uint8_t> amod;
};
class Synthetic final : public HaremBackend {
public:
    Synthetic(const Fixture& fixture, std::atomic_bool& cancel) : f(fixture), cancel_(cancel) {}
    size_t calls = 0, cancelAt = 0, failAt = 0;
    void execute(size_t graph, const std::vector<NeuronInputBytes>& inputs, NeuronOutputBytes output) override {
        const size_t step = calls / 4;
        check(graph == calls % 4 && inputs.size() == (graph == 3 ? 70 : 68));
        check(inputs[0].size == 4032 * (graph == 0 ? 68u : 2048u) * 2);
        check(inputs[1].size == f.condition.size() * 2 && !std::memcmp(inputs[1].data, f.condition.data(), inputs[1].size));
        check(inputs[2].size == 512);
        const auto* auxiliary = static_cast<const int16_t*>(inputs[2].data);
        check(std::all_of(auxiliary, auxiliary + 256, [](int16_t value) { return value == 0; }));
        for (size_t index = 3; index < inputs.size() - 2; ++index) {
            const size_t offset = 20 + (step * 254 + graph * 63 + index - 3) * 4096;
            check(inputs[index].size == 4096 && offset + 4096 <= f.amod.size());
            check(!std::memcmp(inputs[index].data, f.amod.data() + offset, 4096));
        }
        check(inputs[inputs.size() - 2].data == f.cosine.data() && inputs.back().data == f.sine.data());
        check(inputs.back().size == 4032 * 128 * 2 && inputs[inputs.size() - 2].size == inputs.back().size);
        if (graph == 0) {
            check(!std::memcmp(inputs[0].data, f.patches.at(step).data(), inputs[0].size));
            if (step == 0) condition_ = inputs[1].data;
            else check(condition_ == inputs[1].data);
        } else {
            check(inputs[0].data == (graph == 2 ? bridgeB_ : bridgeA_));
            const auto* value = static_cast<const int16_t*>(inputs[0].data);
            check(value[0] == static_cast<int16_t>(10 + step * 4 + graph - 1));
            check(value[4032 * 2048 - 1] == -value[0]);
        }
        check(inputs[0].data != output.data && output.size == 4032 * (graph == 3 ? 64u : 2048u) * 2);
        ++calls;
        if (calls == failAt) throw std::runtime_error("synthetic graph failure");
        auto* target = static_cast<int16_t*>(output.data);
        if (graph == 3) std::copy(f.prediction.begin(), f.prediction.end(), target);
        else {
            if (!step && graph == 0) bridgeA_ = output.data;
            if (!step && graph == 1) bridgeB_ = output.data;
            check(output.data == (graph == 1 ? bridgeB_ : bridgeA_));
            target[0] = static_cast<int16_t>(10 + step * 4 + graph);
            target[4032 * 2048 - 1] = -target[0];
        }
        if (calls == cancelAt) cancel_.store(true);
    }
private:
    const Fixture& f;
    std::atomic_bool& cancel_;
    const void* bridgeA_ = nullptr;
    const void* bridgeB_ = nullptr;
    const void* condition_ = nullptr;
};
HaremSamplingResult sample(const Fixture& f, const HaremModulations& amod, Synthetic& backend,
                            const std::atomic_bool& cancel, const HaremProgress& progress = {}) {
    return sampleHarem(f.request, f.noise, f.context, amod, f.cosine, f.sine, backend, cancel, progress);
}
}  // namespace

int main(int argc, char** argv) {
    try {
        check(argc == 3);
        const std::filesystem::path directory(argv[1]), amodPath(argv[2]);
        const auto grid = read<uint32_t>(directory / "grid.u32", 2);
        const auto scales = read<float>(directory / "scales.f32", 5);
        const auto header = read<uint32_t>(directory / "steps.u32", 1);
        const size_t h = grid[0], w = grid[1], steps = header[0], total = steps * 4;
        check(HaremModulations::supports(steps));
        check(h <= 168 && w <= 168 && h * w == 16128);
        Fixture f;
        f.request = {h, w, steps, scales[0], scales[1], scales[2]};
        f.noise = read<float>(directory / "latent.f32", 16 * h * w);
        f.context = read<float>(directory / "context.f32", 256 * 1024);
        f.condition = read<int16_t>(directory / "condition.i16", 256 * 1024);
        f.prediction = read<int16_t>(directory / "prediction.i16", 4032 * 64);
        f.cosine = read<int16_t>(directory / "cosine.i16", 4032 * 128);
        f.sine = read<int16_t>(directory / "sine.i16", 4032 * 128);
        f.amod = read<uint8_t>(amodPath, 20 + steps * 254 * 4096);
        for (size_t step = 0; step < steps; ++step)
            f.patches.push_back(read<int16_t>(directory / ("patch-" + std::to_string(step) + ".i16"), 4032 * 68));
        const HaremModulations modulations(f.amod);
        std::atomic_bool cancel{false};
        size_t progressEvents = 0;
        Synthetic backend(f, cancel);
        auto result = sample(f, modulations, backend, cancel, [&](size_t done, size_t all) {
            check(done == progressEvents++ && all == total);
        });
        check(result.completed && result.completedSteps == steps && result.modelLatent.size() == f.noise.size());
        check(backend.calls == total && progressEvents == total + 1);
        const auto outputPath = directory / "sampled.f32";
        check(!std::filesystem::exists(outputPath));
        std::ofstream output(outputPath, std::ios::binary);
        output.write(reinterpret_cast<const char*>(result.modelLatent.data()), result.modelLatent.size() * 4);
        output.close();
        check(output.good());
        size_t cancelled = 0, rejected = 0;
        auto noPublication = [&](const HaremSamplingResult& value) { check(!value.completed && value.modelLatent.empty()); ++cancelled; };
        cancel.store(true);
        Synthetic before(f, cancel);
        noPublication(sample(f, modulations, before, cancel));
        check(before.calls == 0);
        std::vector<size_t> boundaries{0, total};
        if (h == 112 && w == 144) {
            boundaries.clear();
            for (size_t index = 0; index <= total; ++index) boundaries.push_back(index);
        }
        for (size_t boundary : boundaries) {
            cancel.store(false);
            Synthetic stopped(f, cancel);
            auto value = sample(f, modulations, stopped, cancel, [&](size_t done, size_t) {
                if (done == boundary) cancel.store(true);
            });
            noPublication(value);
            check(stopped.calls == boundary && value.completedSteps == (boundary ? (boundary - 1) / 4 : 0));
        }
        const std::vector<size_t> during = h == 112 && w == 144 ? std::vector<size_t>{1, 2, 3, total} : std::vector<size_t>{1, total};
        for (size_t boundary : during) {
            cancel.store(false);
            Synthetic stopped(f, cancel);
            stopped.cancelAt = boundary;
            auto value = sample(f, modulations, stopped, cancel);
            noPublication(value);
            check(stopped.calls == boundary && value.completedSteps == (boundary - 1) / 4);
        }
        auto rejects = [&](auto operation) {
            try { operation(); } catch (const std::runtime_error&) { ++rejected; return; }
            throw std::runtime_error("invalid sampler operation accepted");
        };
        for (size_t boundary : {size_t(1), size_t(2), size_t(3), size_t(4), total}) {
            cancel.store(false);
            Synthetic failed(f, cancel);
            failed.failAt = boundary;
            rejects([&] { sample(f, modulations, failed, cancel); });
            check(failed.calls == boundary);
        }
        cancel.store(false);
        Synthetic observerFailure(f, cancel);
        rejects([&] { sample(f, modulations, observerFailure, cancel, [&](size_t done, size_t) {
            if (done == 2) throw std::runtime_error("synthetic observer failure");
        }); });
        check(observerFailure.calls == 2);
        for (size_t kind = 0; kind < 12; ++kind) {
            auto bad = f.request;
            auto noise = f.noise, context = f.context;
            auto cosine = f.cosine;
            if (kind == 0) bad.height = 128;
            if (kind == 1) bad.steps = 9;
            if (kind == 2) bad.steps = steps == 8 ? 12 : 8;
            if (kind == 3) noise.pop_back();
            if (kind == 4) context.pop_back();
            if (kind == 5) cosine.pop_back();
            if (kind == 6) bad.patchScale = 0;
            if (kind == 7) bad.contextScale = 0;
            if (kind == 8) bad.velocityScale = 0;
            if (kind == 9) noise.back() = std::numeric_limits<float>::quiet_NaN();
            if (kind == 10) context.back() = std::numeric_limits<float>::infinity();
            if (kind == 11) bad.velocityScale = std::numeric_limits<float>::infinity();
            Synthetic failed(f, cancel);
            rejects([&] { sampleHarem(bad, noise, context, modulations, cosine, f.sine, failed, cancel); });
            check(failed.calls == 0);
        }
        std::ofstream report(directory / "sampler-report.json");
        report << "{\"completed_graphs\":" << total << ",\"progress_events\":" << progressEvents
               << ",\"cancelled_without_latent\":" << cancelled << ",\"failures_rejected\":" << rejected
               << ",\"synthetic_backend\":true,\"device_executed\":false}\n";
        report.close();
        check(report.good());
        return 0;
    } catch (const std::exception& error) { std::cerr << error.what() << '\n'; return 1; }
}
