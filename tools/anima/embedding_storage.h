#pragma once

#include <cmath>
#include <cstdint>
#include <cstring>
#include <stdexcept>

namespace kiyori::anima {
// 两种存储同为 16 位，禁止通过文件长度或运行结果猜测类型。
enum class EmbeddingStorage { BF16, FP16 };

inline void validateEmbeddingStorage(EmbeddingStorage storage) {
    if (storage != EmbeddingStorage::BF16 && storage != EmbeddingStorage::FP16)
        throw std::runtime_error("unsupported embedding storage");
}

inline float embeddingValue(const unsigned char* littleEndian, EmbeddingStorage storage) {
    validateEmbeddingStorage(storage);
    const uint32_t word = static_cast<uint32_t>(littleEndian[0]) |
        (static_cast<uint32_t>(littleEndian[1]) << 8);
    uint32_t bits;
    if (storage == EmbeddingStorage::BF16) {
        bits = word << 16;
    } else {
        const uint32_t sign = (word & 0x8000U) << 16;
        uint32_t fraction = word & 0x3ffU;
        const uint32_t exponent = (word >> 10) & 31U;
        if (exponent == 31U) throw std::runtime_error("non-finite embedding value");
        if (exponent != 0) {
            bits = sign | ((exponent + 112U) << 23) | (fraction << 13);
        } else if (fraction == 0) {
            bits = sign;
        } else {
            // FP16 次正规数必须正规化到 FP32，保留符号与精确有效位。
            int normalizedExponent = -14;
            while ((fraction & 0x400U) == 0) { fraction <<= 1; --normalizedExponent; }
            bits = sign | (static_cast<uint32_t>(normalizedExponent + 127) << 23) |
                ((fraction & 0x3ffU) << 13);
        }
    }
    float value;
    std::memcpy(&value, &bits, sizeof(value));
    if (!std::isfinite(value)) throw std::runtime_error("non-finite embedding value");
    return value;
}
}  // namespace kiyori::anima
