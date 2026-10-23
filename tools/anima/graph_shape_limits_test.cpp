#include "graph_shape_limits.h"

#include <iostream>
#include <limits>

int main() {
    using namespace kiyori::anima;
    try {
        for (const auto& dimensions : std::vector<std::vector<uint32_t>>{
                {}, {1}, {3 * 1024 * 2048}, {1, 2048, 2048}, {1, 16, 1024, 1024}, {67108864}, {8192, 8192}}) {
            if (!checkedGraphElements(dimensions)) throw std::runtime_error("valid graph tensor rejected");
        }
        size_t rejected = 0;
        for (const auto& dimensions : std::vector<std::vector<uint32_t>>{
                {0}, {1, 0}, {67108865}, {8192, 8193}, {1000000, 1000000},
                {65536, 65536, 65536, 65536}, {std::numeric_limits<uint32_t>::max()}, {1, 1, 1, 1, 1}}) {
            try { checkedGraphElements(dimensions); }
            catch (const std::runtime_error&) { ++rejected; }
        }
        if (rejected != 8) throw std::runtime_error("invalid graph dimensions accepted");
        std::cout << "{\"valid_cases\":7,\"invalid_cases_rejected\":8}\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
