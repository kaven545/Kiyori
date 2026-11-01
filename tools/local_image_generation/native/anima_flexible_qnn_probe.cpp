#include "anima_flexible_qnn.hpp"
#include <chrono>
#include <fstream>
#include <iostream>
#include <nlohmann/json.hpp>

using namespace kiyori::anima_qnn::flexible;
using Json = nlohmann::json;

static size_t elements(const std::vector<size_t> &shape) {
  size_t count = 1;
  if (shape.empty() || shape.size() > 8) throw std::runtime_error("invalid shape");
  for (auto dimension : shape) {
    if (!dimension || dimension > 65536 || count > 64 * 1024 * 1024 / dimension)
      throw std::runtime_error("invalid shape size");
    count *= dimension;
  }
  return count;
}

int main(int argc, char **argv) {
  if (argc != 6) return 2;
  try {
    std::ifstream source(argv[4]);
    Json specification; source >> specification;
    Inputs inputs; Outputs outputs;
    std::map<std::string, std::vector<float>> input_storage, output_storage;
    for (const auto &row : specification.at("inputs")) {
      const auto name = row.at("name").get<std::string>();
      const auto shape = row.at("shape").get<std::vector<size_t>>();
      auto &data = input_storage[name]; data.resize(elements(shape));
      std::ifstream stream(row.at("file").get<std::string>(), std::ios::binary);
      if (!stream.read(reinterpret_cast<char *>(data.data()), data.size() * 4) ||
          stream.peek() != std::ifstream::traits_type::eof()) throw std::runtime_error("input bytes mismatch");
      if (!inputs.emplace(name, Input{data.data(), shape}).second) throw std::runtime_error("duplicate input");
    }
    for (const auto &row : specification.at("outputs")) {
      const auto name = row.at("name").get<std::string>();
      const auto shape = row.at("shape").get<std::vector<size_t>>();
      if (name.empty() || name.find_first_not_of("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_") != std::string::npos)
        throw std::runtime_error("invalid output name");
      auto &data = output_storage[name]; data.resize(elements(shape));
      if (!outputs.emplace(name, Output{data.data(), shape}).second) throw std::runtime_error("duplicate output");
    }
    auto runtime = QnnRuntime::create(argv[1]);
    auto graph = QnnGraph::open(runtime, argv[2], argv[3]);
    for (int repeat = 0; repeat < 3; ++repeat) {
      const auto started = std::chrono::steady_clock::now();
      graph->execute(inputs, outputs);
      const auto duration = std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now() - started).count();
      std::cout << "iteration " << repeat << " graph_us " << duration << '\n';
    }
    graph.reset(); runtime->close();
    for (const auto &[name, values] : output_storage) {
      std::ofstream stream(std::string(argv[5]) + "/" + name + ".raw", std::ios::binary | std::ios::trunc);
      stream.write(reinterpret_cast<const char *>(values.data()), values.size() * 4);
      stream.close();
      if (!stream) throw std::runtime_error("output write failed");
    }
    std::cout << "complete\n";
    return 0;
  } catch (const std::exception &error) {
    std::cerr << error.what() << '\n';
    return 1;
  }
}
