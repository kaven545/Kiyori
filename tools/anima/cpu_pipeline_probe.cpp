#include "generation_pipeline.h"
#include "mnn_vae_decoder.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
template<class T> std::vector<T> read(const char* path, size_t maximum) {
    std::ifstream stream(path, std::ios::binary | std::ios::ate);
    const auto bytes = stream.tellg();
    if (!stream.good() || bytes <= 0 || static_cast<size_t>(bytes) % sizeof(T) || static_cast<size_t>(bytes) > maximum * sizeof(T))
        throw std::runtime_error("invalid probe input extent");
    stream.seekg(0);
    std::vector<T> values(static_cast<size_t>(bytes) / sizeof(T));
    if (!stream.read(reinterpret_cast<char*>(values.data()), bytes)) throw std::runtime_error("probe input truncated");
    return values;
}
void write(const char* path, const std::vector<float>& values) {
    if (std::filesystem::exists(path)) throw std::runtime_error("probe output exists");
    std::ofstream stream(path, std::ios::binary);
    stream.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(float));
    stream.close();
    if (!stream.good()) throw std::runtime_error("probe output failed");
}
}

int main(int argc, char** argv) {
    try {
        if (argc < 6) throw std::runtime_error("usage: cpu_pipeline_probe MODE ROOT OUTPUT CANCEL_PHASE INPUTS...");
        const std::string mode(argv[1]);
        const auto phase = std::stoi(argv[4]);
        if (phase < 0 || phase > 4) throw std::runtime_error("invalid cancellation phase");
        std::atomic_bool cancel{phase == 4};
        kiyori::anima::PackageAssets assets(argv[2]);
        if (mode == "condition" && argc == 8) {
            kiyori::anima::GenerationRequest request;
            request.qwenIds = read<uint32_t>(argv[5], 512);
            request.t5Ids = read<uint32_t>(argv[6], 512);
            request.t5Weights = read<float>(argv[7], 512);
            request.noise.resize(16 * 64 * 64, 0);
            request.threads = 8;
            const auto result = kiyori::anima::encodeCondition(assets, request, cancel,
                [&](kiyori::anima::GenerationPhase current, size_t done, size_t total) {
                    std::cout << "{\"phase\":" << static_cast<int>(current) << ",\"done\":" << done << ",\"total\":" << total << "}\n" << std::flush;
                    if (phase > 0 && static_cast<int>(current) == phase && done >= 1) cancel.store(true);
                });
            if (!result) return 2;
            write(argv[3], *result);
        } else if (mode == "vae" && argc == 6) {
            const auto latent = read<float>(argv[5], 16 * 64 * 64);
            const auto result = kiyori::anima::decodeVae(assets.vaeFile(), latent, 8, cancel);
            if (!result) return 2;
            write(argv[3], result->raw);
        } else throw std::runtime_error("invalid probe mode/arguments");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
