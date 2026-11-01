#include "anima_flexible_qnn.hpp"
#include "anima_flexible_hmx.hpp"
#include "anima_flexible_vae.hpp"
#include "anima_flexible_text.hpp"
#include <chrono>
#include <fstream>
#include <iostream>
#include <nlohmann/json.hpp>

using namespace kiyori::anima_qnn::flexible;
using Json = nlohmann::json;

static std::vector<float> read(const std::string &path, size_t count) {
  std::vector<float> data(count);
  std::ifstream stream(path, std::ios::binary);
  if (!stream.read(reinterpret_cast<char *>(data.data()), data.size() * 4) ||
      stream.peek() != std::ifstream::traits_type::eof()) throw std::runtime_error("input bytes mismatch");
  return data;
}

int main(int argc, char **argv) {
  if (argc != 5) {
    std::cerr << "usage: probe runtime-library-directory model-directory specification.json output.raw\n";
    return 2;
  }
  try {
    Json spec; std::ifstream stream(argv[3]); stream >> spec;
    const auto mode = spec.at("mode").get<std::string>();
    auto runtime = QnnRuntime::create(argv[1]);
    // 文本图使用各自的有掩码注意力，不建立与文本无关的DSP RPC owner。
    auto hmx = mode == "text" ? nullptr : HmxAttention::open(std::string(argv[1]) + "/libkiyori_attention_client.so");
    OpenGraph open = [&](const std::string &name) -> std::unique_ptr<Graph> {
      if (name.find_first_not_of("abcdefghijklmnopqrstuvwxyz0123456789_-") != std::string::npos)
        throw std::runtime_error("invalid logical graph name");
      std::string graph;
      if (name.rfind("text-", 0) == 0) {
        const bool qwen = name.rfind("text-qwen-", 0) == 0;
        graph = std::string("anima_text_") + (qwen ? "qwen" : "adapter");
        if (name.size() >= 6 && name.substr(name.size() - 6) == "-final") graph += "_final";
      }
      else if (name.rfind("aux-", 0) == 0) graph = "anima_aux_" + name.substr(name.find_last_of('-') + 1);
      else if (name.rfind("vae-", 0) == 0) graph = "anima_vae_local";
      else graph = "anima_token_" + name.substr(name.find_last_of('-') + 1);
      return QnnGraph::open(runtime, std::string(argv[2]) + "/" + name + ".bin", graph);
    };
    Attention attention = [&](const float *q, const float *k, const float *v, size_t nq, size_t nk,
                              size_t heads, size_t dimension, float *out) {
      hmx->execute(q, k, v, nq, nk, heads, dimension, out);
    };
    Checkpoint check = [&] { runtime->healthy(); };
    const auto started = std::chrono::steady_clock::now();
    std::vector<float> output;
    if (mode == "text") {
      kiyori::anima_qnn::NativeMappedContext qwen(std::string(argv[2]) + "/token_emb.bin");
      kiyori::anima_qnn::NativeMappedContext adapter(std::string(argv[2]) + "/adapter_emb.bin");
      if (!qwen.data() || !adapter.data() || qwen.size() != 151936ULL * 1024 * 2 ||
          adapter.size() != 32128ULL * 1024 * 2) throw std::runtime_error("BF16 embedding mapping failed");
      Text engine(open, check, {reinterpret_cast<const uint16_t *>(qwen.data()), 151936, qwen.size() / 2},
                  {reinterpret_cast<const uint16_t *>(adapter.data()), 32128, adapter.size() / 2});
      output = engine.encode(spec.at("qwen_ids").get<std::vector<uint32_t>>(),
                             spec.at("target_ids").get<std::vector<uint32_t>>(),
                             spec.at("target_weights").get<std::vector<float>>());
    } else if (mode == "dit") {
      Canvas canvas(spec.at("width").get<size_t>(), spec.at("height").get<size_t>());
      auto input = read(spec.at("latent").get<std::string>(), 16 * canvas.latent_h * canvas.latent_w);
      auto context = read(spec.at("context").get<std::string>(), 512 * 1024);
      Dit engine(open, attention, check);
      engine.prepareText(context.data(), context.size());
      output.resize(input.size());
      engine.predict(canvas, input.data(), input.size(), spec.at("timestamp").get<float>(), output.data());
    } else if (mode == "vae") {
      Canvas canvas(spec.at("width").get<size_t>(), spec.at("height").get<size_t>());
      auto input = read(spec.at("latent").get<std::string>(), 16 * canvas.latent_h * canvas.latent_w);
      Vae engine(open, attention, check);
      output.resize(3 * canvas.width * canvas.height);
      engine.decode(canvas, input.data(), input.size(), output.data());
    } else throw std::runtime_error("invalid explicit pipeline mode");
    check(); if (hmx) hmx->close(); runtime->close();
    std::ofstream file(argv[4], std::ios::binary | std::ios::trunc);
    file.write(reinterpret_cast<const char *>(output.data()), output.size() * 4);
    file.close();
    if (!file) throw std::runtime_error("output write failed");
    std::cout << "pipeline_us " << std::chrono::duration_cast<std::chrono::microseconds>(
        std::chrono::steady_clock::now() - started).count() << "\ncomplete\n";
    return 0;
  } catch (const std::exception &error) {
    std::cerr << error.what() << '\n';
    return 1;
  }
}
