#include "harem_host_kernels.h"
#include "flow_host_kernels.h"

#include <algorithm>
#include <array>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <string>

namespace {
using namespace kiyori::anima;
size_t rejected = 0;
void check(bool value) {
    if (!value) throw std::runtime_error("Harem host probe check failed");
}
template<class F> void rejects(F operation) {
    try { operation(); } catch (const std::runtime_error&) { ++rejected; return; }
    throw std::runtime_error("invalid Harem host call accepted");
}
template<class T> std::vector<T> read(const std::filesystem::path& path, size_t count) {
    std::ifstream stream(path, std::ios::binary);
    std::vector<T> result(count);
    stream.read(reinterpret_cast<char*>(result.data()), count * sizeof(T));
    check(stream.good() && stream.peek() == std::char_traits<char>::eof());
    return result;
}
template<class T> void write(const std::filesystem::path& path, const std::vector<T>& values) {
    check(!std::filesystem::exists(path));
    std::ofstream stream(path, std::ios::binary);
    stream.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(T));
    stream.close();
    check(stream.good());
}
void tests() {
    const size_t h = 112, w = 144, count = 16 * h * w;
    std::vector<float> latent(count, .25f), velocity(count, -.125f), output;
    std::vector<int16_t> integers(4032 * 64, 1), quantized;
    std::vector<uint8_t> rgb;
    for (size_t steps : {6u, 8u, 10u, 12u}) {
        const auto sigmas = haremSigmas(steps);
        check(sigmas.size() == steps + 1 && sigmas.front() == 1 && sigmas.back() == 0);
        for (size_t index = 0; index < steps; ++index) check(sigmas[index] > sigmas[index + 1]);
    }
    check(haremSigmas(12)[1] != flowSigmas(12)[1]);
    for (size_t steps : {0u, 9u, 1000u}) rejects([&] { haremSigmas(steps); });
    rejects([&] { haremSigmas(std::numeric_limits<size_t>::max()); });
    for (const auto& grid : std::array<std::array<size_t, 2>, 7>{{{0, 144}, {112, 143}, {128, 126},
             {128, 128}, {64, 64}, {512, 512}, {std::numeric_limits<size_t>::max(), 144}}}) {
        rejects([&] { flowLatentElements(grid[0], grid[1], FlowGridContract::Harem1MP); });
        rejects([&] { haremPatchInput(grid[0], grid[1], latent, 1, quantized); });
    }
    rejects([&] { flowLatentElements(h, w, FlowGridContract::Legacy); });
    rejects([&] { flowLatentElements(h, w, static_cast<FlowGridContract>(123)); });
    rejects([&] { eulerFlowStep(h, w, latent, velocity, 1, 0, output); });
    rejects([&] { modelToVaeLatent(h, w, latent, output); });
    for (float scale : {0.f, -1.f, std::numeric_limits<float>::infinity(),
             std::numeric_limits<float>::quiet_NaN(), std::numeric_limits<float>::denorm_min(),
             std::numeric_limits<float>::max()}) {
        rejects([&] { haremPatchInput(h, w, latent, scale, quantized); });
        rejects([&] { haremVelocity(h, w, integers, scale, output); });
        rejects([&] { haremVaeInput(h, w, latent, scale, quantized); });
    }
    std::vector<float> context(256 * 1024, 0);
    for (float scale : {0.f, -1.f, std::numeric_limits<float>::quiet_NaN()}) {
        rejects([&] { haremContextInput(context, scale, quantized); });
        std::vector<int16_t> decoded(h * w * 64 * 3, 0);
        rejects([&] { haremVaeRgb(h, w, decoded, scale, rgb); });
    }
    const float examples[] = {-.5f, .5f, -1.5f, 1.5f, -32768.5f, 32767.5f,
                              std::numeric_limits<float>::lowest(), std::numeric_limits<float>::max()};
    std::copy(std::begin(examples), std::end(examples), context.begin());
    haremContextInput(context, 1, quantized);
    check(std::equal(quantized.begin(), quantized.begin() + 8,
                     std::vector<int16_t>{-1, 1, -2, 2, -32768, 32767, -32768, 32767}.begin()));
    quantized.assign(3, 123);
    latent.back() = std::numeric_limits<float>::quiet_NaN();
    rejects([&] { haremPatchInput(h, w, latent, 1, quantized); });
    check(quantized == std::vector<int16_t>(3, 123));
    rejects([&] { haremVaeInput(h, w, latent, 1, quantized); });
    check(quantized == std::vector<int16_t>(3, 123));
    context.back() = std::numeric_limits<float>::infinity();
    rejects([&] { haremContextInput(context, 1, quantized); });
    check(quantized == std::vector<int16_t>(3, 123));
    latent.back() = .25f;
    rejects([&] { eulerFlowStep(h, w, latent, velocity, 1, 0, latent, FlowGridContract::Harem1MP); });
    rejects([&] { eulerFlowStep(h, w, latent, velocity, 1, 0, velocity, FlowGridContract::Harem1MP); });
    rejects([&] { modelToVaeLatent(h, w, latent, latent, FlowGridContract::Harem1MP); });
    latent.pop_back();
    rejects([&] { haremPatchInput(h, w, latent, 1, quantized); });
    rejects([&] { haremVaeInput(h, w, latent, 1, quantized); });
    integers.pop_back();
    rejects([&] { haremVelocity(h, w, integers, 1, output); });
    context.pop_back();
    rejects([&] { haremContextInput(context, 1, quantized); });
    rejects([&] { haremVaeRgb(h, w, integers, 1, rgb); });
    std::vector<int16_t> decoded(h * w * 64 * 3, 0);
    std::copy_n(std::vector<int16_t>{-32768, -1, 0, 1, 32767}.begin(), 5, decoded.begin());
    haremVaeRgb(h, w, decoded, 1, rgb);
    check(std::equal(rgb.begin(), rgb.begin() + 5, std::vector<uint8_t>{0, 0, 128, 255, 255}.begin()));
    quantized.assign(1000, 11);
    haremAuxiliaryInput(quantized);
    check(quantized == std::vector<int16_t>(256, 0));
    std::cout << "{\"status\":\"harem_host_tests_passed\",\"rejected\":" << rejected << "}\n";
}
void fixture(const std::filesystem::path& directory) {
    const auto grid = read<uint32_t>(directory / "grid.u32", 2);
    const size_t h = grid[0], w = grid[1];
    const size_t count = flowLatentElements(h, w, FlowGridContract::Harem1MP);
    const auto scales = read<float>(directory / "scales.f32", 5);
    const auto latent = read<float>(directory / "latent.f32", count);
    const auto context = read<float>(directory / "context.f32", 256 * 1024);
    const auto prediction = read<int16_t>(directory / "prediction.i16", 4032 * 64);
    const auto decoded = read<int16_t>(directory / "decoded.i16", h * w * 64 * 3);
    std::vector<int16_t> integers;
    haremPatchInput(h, w, latent, scales[0], integers);
    write(directory / "patch.i16", integers);
    haremContextInput(context, scales[1], integers);
    write(directory / "condition.i16", integers);
    haremAuxiliaryInput(integers);
    write(directory / "auxiliary.i16", integers);
    std::vector<float> velocity;
    haremVelocity(h, w, prediction, scales[2], velocity);
    write(directory / "velocity.f32", velocity);
    haremVaeInput(h, w, latent, scales[3], integers);
    write(directory / "vae.i16", integers);
    std::vector<uint8_t> rgb;
    haremVaeRgb(h, w, decoded, scales[4], rgb);
    write(directory / "rgb.u8", rgb);
    for (size_t steps : {6u, 8u, 10u, 12u}) {
        const auto sigmas = haremSigmas(steps);
        const auto suffix = std::to_string(steps) + ".f32";
        write(directory / ("sigmas" + suffix), sigmas);
        auto current = latent;
        std::vector<float> next;
        for (size_t index = 0; index < steps; ++index) {
            eulerFlowStep(h, w, current, velocity, sigmas[index], sigmas[index + 1], next,
                          FlowGridContract::Harem1MP);
            current.swap(next);
        }
        write(directory / ("euler" + suffix), current);
    }
    std::cout << "{\"status\":\"harem_host_fixture_written\",\"height\":" << h
              << ",\"width\":" << w << ",\"device_executed\":false}\n";
}
}  // namespace

int main(int argc, char** argv) {
    try {
        const uint16_t endian = 1;
        check(*reinterpret_cast<const uint8_t*>(&endian) == 1);
        if (argc == 1) tests();
        else if (argc == 2) fixture(argv[1]);
        else throw std::runtime_error("expected zero args or fixture directory");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
