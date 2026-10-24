#include "embedding_storage.h"

#include <fstream>
#include <iostream>
#include <limits>

using kiyori::anima::EmbeddingStorage;

namespace {
void require(bool value, const char* message) {
    if (!value) throw std::runtime_error(message);
}
}

int main(int argc, char** argv) {
    try {
        require(argc == 2 && std::numeric_limits<float>::is_iec559 && sizeof(float) == 4,
                "requires report path and IEEE FP32 host");
        size_t finite = 0, rejected = 0;
        for (const auto storage : {EmbeddingStorage::BF16, EmbeddingStorage::FP16}) {
            const int fractionBits = storage == EmbeddingStorage::BF16 ? 7 : 10;
            const int exponentBits = storage == EmbeddingStorage::BF16 ? 8 : 5;
            const int bias = storage == EmbeddingStorage::BF16 ? 127 : 15;
            const uint32_t maxExponent = (1U << exponentBits) - 1;
            for (uint32_t word = 0; word <= 65535; ++word) {
                const unsigned char raw[]{static_cast<unsigned char>(word), static_cast<unsigned char>(word >> 8)};
                const uint32_t exponent = (word >> fractionBits) & maxExponent;
                const uint32_t fraction = word & ((1U << fractionBits) - 1);
                if (exponent == maxExponent) {
                    bool failed = false;
                    try { (void)kiyori::anima::embeddingValue(raw, storage); }
                    catch (const std::runtime_error&) { failed = true; }
                    require(failed, "non-finite embedding accepted");
                    ++rejected;
                } else {
                    // 独立算术参考：不用待测实现的位移正规化算法。
                    const double significand = exponent ? 1.0 + std::ldexp(fraction, -fractionBits) :
                        std::ldexp(fraction, -fractionBits);
                    const float expected = std::copysign(static_cast<float>(std::ldexp(significand,
                        (exponent ? static_cast<int>(exponent) : 1) - bias)), word & 0x8000U ? -1.0F : 1.0F);
                    const float actual = kiyori::anima::embeddingValue(raw, storage);
                    require(actual == expected && std::signbit(actual) == std::signbit(expected), "embedding decode mismatch");
                    ++finite;
                }
            }
        }
        const unsigned char zero[]{0, 0};
        bool invalid = false;
        try { (void)kiyori::anima::embeddingValue(zero, static_cast<EmbeddingStorage>(2)); }
        catch (const std::runtime_error&) { invalid = true; }
        require(invalid && finite == 128768 && rejected == 2304, "embedding test coverage mismatch");
        std::ofstream report(argv[1]);
        report << "{\"finite_words\":" << finite << ",\"nonfinite_words_rejected\":" << rejected
               << ",\"unknown_storage_rejected\":true,\"device_executed\":false}\n";
        report.close();
        require(report.good(), "embedding report write failed");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
