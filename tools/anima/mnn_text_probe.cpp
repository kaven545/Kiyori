#include "mnn_text_encoder.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>

namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
int integer(const char* input) {
    size_t used = 0;
    const long value = std::stol(input, &used);
    require(used == std::string(input).size() && value >= -1 && value <= 28, "invalid Qwen probe integer");
    return static_cast<int>(value);
}
}

int main(int argc, char** argv) {
    try {
        require(argc == 7 || argc == 9, "usage: mnn_text_probe ROOT IDS_U32 OUTPUT_F32 REPORT THREADS CANCEL_AFTER_LAYER [bf16|fp16 EMBEDDING]");
        const int threads = integer(argv[5]), cancelAfter = integer(argv[6]);
        require(threads >= 1 && threads <= 8, "invalid Qwen CPU threads");
        require(!std::filesystem::exists(argv[3]) && !std::filesystem::exists(argv[4]), "Qwen probe output already exists");
        std::ifstream input(argv[2], std::ios::binary | std::ios::ate);
        const auto bytes = input.tellg();
        require(input.good() && bytes >= 4 && bytes <= 512 * 4 && bytes % 4 == 0, "Qwen ID file size mismatch");
        input.seekg(0);
        std::vector<uint32_t> ids(static_cast<size_t>(bytes) / 4);
        for (auto& id : ids) {
            unsigned char raw[4];
            require(static_cast<bool>(input.read(reinterpret_cast<char*>(raw), 4)), "Qwen ID file truncated");
            id = static_cast<uint32_t>(raw[0]) | (static_cast<uint32_t>(raw[1]) << 8) |
                 (static_cast<uint32_t>(raw[2]) << 16) | (static_cast<uint32_t>(raw[3]) << 24);
        }
        const std::filesystem::path root(argv[1]);
        kiyori::anima::QwenModelFiles files;
        files.embedding = (root / "embedding.bf16").string();
        if (argc == 9) {
            const std::string storage(argv[7]);
            require(storage == "bf16" || storage == "fp16", "unsupported embedding storage");
            files.embeddingStorage = storage == "fp16" ? kiyori::anima::EmbeddingStorage::FP16 : kiyori::anima::EmbeddingStorage::BF16;
            files.embedding = argv[8];
        }
        files.finalNorm = (root / "final-norm.f32").string();
        for (size_t index = 0; index < 28; ++index)
            files.layers[index] = (root / ("qwen-layer-" + std::string(index < 10 ? "0" : "") +
                std::to_string(index) + ".mnn")).string();
        std::atomic_bool cancel{cancelAfter == 0};
        auto result = kiyori::anima::encodeQwen(files, ids, threads, cancel, [&](size_t layers) {
            std::cout << "{\"layers_completed\":" << layers << "}\n" << std::flush;
            if (cancelAfter > 0 && layers >= static_cast<size_t>(cancelAfter)) cancel.store(true);
        });
        if (!result) {
            std::cerr << "Qwen encoding cancelled\n";
            return 2;
        }
        std::ofstream output(argv[3], std::ios::binary);
        output.write(reinterpret_cast<const char*>(result->hidden.data()), result->hidden.size() * sizeof(float));
        output.close();
        require(output.good(), "Qwen output write failed");
        std::ofstream report(argv[4]);
        report << "{\"status\":\"qwen_mnn_cpu_executed\",\"requested_backend\":0,\"tokens\":" << result->tokens
               << ",\"embedding_storage\":\"" << (files.embeddingStorage == kiyori::anima::EmbeddingStorage::FP16 ? "fp16" : "bf16")
               << "\",\"threads\":" << threads << ",\"layers\":28,\"load_seconds\":" << result->loadSeconds
               << ",\"forward_seconds\":" << result->forwardSeconds
               << ",\"maximum_session_estimated_memory_MB\":" << result->maximumEstimatedMemoryMB
               << ",\"actual_cpu_backends\":[";
        for (size_t index = 0; index < result->actualCpuBackends.size(); ++index) {
            if (index) report << ',';
            report << result->actualCpuBackends[index];
        }
        report << "],\"device_executed\":false}\n";
        report.close();
        require(report.good(), "Qwen report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
