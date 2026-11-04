#include "anima_native_tiles.hpp"
#include <iostream>
#include <string>

using namespace kiyori::anima_qnn;

template<class F> void rejects(F action, const char* expected) {
    try { action(); } catch (const std::exception& e) {
        if (std::string(e.what()) == expected) return;
        throw;
    }
    throw std::runtime_error("expected rejection");
}

int main() {
    const float valid[] = {0.f, -65504.f, 100000.f};
    const float nan[] = {std::numeric_limits<float>::quiet_NaN()};
    const float inf[] = {std::numeric_limits<float>::infinity()};
    require(nativeFinite(valid, 3) && !nativeFinite(nullptr, 3) && !nativeFinite(valid, 0) &&
        !nativeFinite(nan, 1) && !nativeFinite(inf, 1), "finite boundary accepted bad values or rejected FP32 residual");
    const std::uint32_t landscape[] = {1, 16, 135, 240};
    const std::uint32_t portrait[] = {1, 16, 240, 135};
    const std::uint32_t nhwc[] = {1, 135, 240, 16};
    require(nativeTensorShape(4, landscape, {1, 16, 135, 240}), "exact tensor dimensions rejected");
    require(!nativeTensorShape(4, portrait, {1, 16, 135, 240}) &&
        !nativeTensorShape(4, nhwc, {1, 16, 135, 240}) &&
        !nativeTensorShape(3, landscape, {1, 16, 135, 240}) &&
        !nativeTensorShape(4, nullptr, {1, 16, 135, 240}), "same-area/layout/rank/null tensor shape accepted");
    size_t cases = 0;
    const std::uint32_t original[] = {1, 16, 1, 128, 128};
    const std::uint32_t video[] = {1, 16, 2, 128, 128};
    const std::uint32_t wrongAxis[] = {1, 1, 16, 128, 128};
    const std::uint32_t originalPortrait[] = {1, 16, 1, 240, 135};
    require(nativeAnimaLatentShape(5, original, 128, 128, true), "original QNN single-frame DiT rejected");
    require(nativeAnimaLatentShape(4, landscape, 135, 240, false), "global NCHW DiT rejected");
    require(!nativeAnimaLatentShape(5, original, 128, 128, false) &&
        !nativeAnimaLatentShape(4, landscape, 135, 240, true) &&
        !nativeAnimaLatentShape(5, video, 128, 128, true) &&
        !nativeAnimaLatentShape(5, wrongAxis, 128, 128, true) &&
        !nativeAnimaLatentShape(5, originalPortrait, 135, 240, true) &&
        !nativeAnimaLatentShape(4, nhwc, 135, 240, false) &&
        !nativeAnimaLatentShape(5, nullptr, 128, 128, true), "wrong latent layout/frame/profile accepted");
    for (const auto [w, h] : std::vector<std::pair<size_t, size_t>>{
        {1024, 1024}, {1920, 1080}, {2048, 2048}, {2560, 1440}, {1152, 2048}}) {
        const auto plan = nativeCanvas(w, h);
        const size_t width = w / 8, height = h / 8, plane = width * height;
        std::vector<float> latent(16 * plane);
        for (size_t c = 0; c < 16; ++c) for (size_t y = 0; y < height; ++y) for (size_t x = 0; x < width; ++x)
            latent[c * plane + y * width + x] = static_cast<float>(c) * .07f + static_cast<float>(y) * .003f - static_cast<float>(x) * .002f;
        const auto before = latent;
        auto pixels = nativeDecode(plan, latent.data(), latent.size(),
            [&](const std::vector<float>& input, float, std::vector<float>& output) {
                for (size_t c = 0; c < 3; ++c) for (size_t y = 0; y < 1024; ++y) for (size_t x = 0; x < 1024; ++x)
                    output[c * 1024 * 1024 + y * 1024 + x] = input[c * 128 * 128 + (y / 8) * 128 + x / 8];
            });
        require(latent == before && pixels.size() == 3 * w * h, "input changed or actual output dimensions differ");
        for (size_t c = 0; c < 3; ++c) for (size_t y = 0; y < h; ++y) for (size_t x = 0; x < w; ++x)
            require(std::abs(pixels[c * w * h + y * w + x] - latent[c * plane + (y / 8) * width + x / 8]) < 2e-6f,
                "decoder crop/resize/channel/seam mismatch");
        ++cases;
    }
    for (const auto [w, h] : std::vector<std::pair<size_t, size_t>>{{1000, 1024}, {1920, 1081}, {4096, 4096}, {8192, 1024}})
        rejects([&] { nativeCanvas(w, h); }, "ANIMA_NATIVE_CANVAS_INVALID");
    const auto plan = nativeCanvas(1920, 1080);
    std::vector<float> latent(16 * (1920 / 8) * (1080 / 8), .1f);
    auto fill = [](const std::vector<float>&, float, std::vector<float>& output) { std::fill(output.begin(), output.end(), .1f); };
    rejects([&] { nativeDecode(plan, latent.data(), latent.size() - 1, fill); }, "ANIMA_NATIVE_BOUNDARY_INVALID");
    rejects([&] { nativeDecode(plan, latent.data(), latent.size(),
        [](const auto&, float, auto& out) { out.resize(1); }); }, "ANIMA_NATIVE_TILE_SIZE_INVALID");
    rejects([&] { nativeDecode(plan, latent.data(), latent.size(),
        [](const auto&, float, auto&) {}); }, "ANIMA_NATIVE_NONFINITE_OUTPUT");
    latent.back() = std::numeric_limits<float>::infinity();
    rejects([&] { nativeDecode(plan, latent.data(), latent.size(), fill); }, "ANIMA_NATIVE_NONFINITE_INPUT");
    latent.back() = .1f;
    size_t checks = 0, executed = 0;
    rejects([&] { nativeDecode(plan, latent.data(), latent.size(),
        [&](const auto& in, float t, auto& out) { ++executed; fill(in, t, out); },
        [&] { if (++checks == 3) throw std::runtime_error("cancelled"); }); }, "cancelled");
    require(executed == 1, "cancellation must stop before the next tile");
    std::cout << "Native full-canvas decode oracles passed: " << cases << " canvases; shape/bounds/finite/cancellation passed\n";
}
