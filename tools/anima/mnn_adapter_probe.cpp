#include "mnn_adapter.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>

namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}
template <class T> std::vector<T> read(const char* path, size_t maximum) {
    std::ifstream stream(path, std::ios::binary | std::ios::ate);
    const auto bytes = stream.tellg();
    require(stream.good() && bytes > 0 && static_cast<size_t>(bytes) <= maximum * sizeof(T) &&
                bytes % sizeof(T) == 0, "adapter probe input size mismatch");
    std::vector<T> values(static_cast<size_t>(bytes) / sizeof(T));
    stream.seekg(0);
    require(static_cast<bool>(stream.read(reinterpret_cast<char*>(values.data()), bytes)), "adapter probe input truncated");
    return values;
}
void write(const char* path, const std::vector<float>& values) {
    std::ofstream stream(path, std::ios::binary);
    stream.write(reinterpret_cast<const char*>(values.data()), values.size() * sizeof(float));
    stream.close();
    require(stream.good(), "adapter probe output write failed");
}
int integer(const char* text) {
    size_t consumed = 0;
    const long value = std::stol(text, &consumed);
    require(consumed == std::string(text).size() && value >= -1 && value <= 8, "invalid adapter probe integer");
    return static_cast<int>(value);
}
}

int main(int argc, char** argv) {
    try {
        require(argc == 10 || argc == 13, "usage: mnn_adapter_probe ROOT SOURCE_F32 IDS_U32 WEIGHTS_F32 OUTPUT_F32 CONTEXT_F32 REPORT THREADS CANCEL_AFTER_GRAPH [bf16|fp16 EMBEDDING 256|512]");
        const int threads = integer(argv[8]), stop = integer(argv[9]);
        require(threads >= 1 && threads <= 8 && stop <= 7, "invalid adapter probe configuration");
        for (int index = 5; index <= 7; ++index)
            require(!std::filesystem::exists(argv[index]), "adapter probe output exists");
        const auto source = read<float>(argv[2], 512 * 1024);
        const auto ids = read<uint32_t>(argv[3], 512);
        const auto weights = read<float>(argv[4], 512);
        const std::filesystem::path root(argv[1]);
        kiyori::anima::AdapterModelFiles files;
        files.embedding = (root / "embedding.bf16").string();
        if (argc == 13) {
            const std::string storage(argv[10]), context(argv[12]);
            require(storage == "bf16" || storage == "fp16", "unsupported embedding storage");
            require(context == "256" || context == "512", "unsupported adapter context length");
            files.embeddingStorage = storage == "fp16" ? kiyori::anima::EmbeddingStorage::FP16 : kiyori::anima::EmbeddingStorage::BF16;
            files.embedding = argv[11];
            files.contextTokens = context == "256" ? 256 : 512;
        }
        files.finalProjection = (root / "adapter-final.mnn").string();
        for (size_t index = 0; index < 6; ++index)
            files.layers[index] = (root / ("adapter-layer-0" + std::to_string(index) + ".mnn")).string();
        std::atomic_bool cancel{stop == 0};
        auto result = kiyori::anima::encodeAdapter(files, source, ids, weights, threads, cancel, [&](size_t completed) {
            std::cout << "{\"graphs_completed\":" << completed << "}\n" << std::flush;
            if (stop > 0 && completed >= static_cast<size_t>(stop)) cancel.store(true);
        });
        if (!result) {
            std::cerr << "adapter encoding cancelled\n";
            return 2;
        }
        write(argv[5], result->output);
        write(argv[6], result->context);
        std::ofstream report(argv[7]);
        report << "{\"status\":\"adapter_mnn_cpu_executed\",\"graphs\":7,\"requested_backend\":0,\"source_tokens\":"
               << source.size() / 1024 << ",\"target_tokens\":" << ids.size() << ",\"context_tokens\":" << files.contextTokens
               << ",\"embedding_storage\":\"" << (files.embeddingStorage == kiyori::anima::EmbeddingStorage::FP16 ? "fp16" : "bf16") << "\",\"threads\":" << threads
               << ",\"load_seconds\":" << result->loadSeconds << ",\"forward_seconds\":" << result->forwardSeconds
               << ",\"maximum_session_estimated_memory_MB\":" << result->maximumEstimatedMemoryMB
               << ",\"actual_cpu_backends\":[";
        for (size_t index = 0; index < result->actualCpuBackends.size(); ++index) {
            if (index) report << ',';
            report << result->actualCpuBackends[index];
        }
        report << "],\"device_executed\":false}\n";
        report.close();
        require(report.good(), "adapter probe report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
