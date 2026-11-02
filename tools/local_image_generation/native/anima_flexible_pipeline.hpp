#pragma once

#include "PipelineAnima.hpp"
#include "anima_flexible_request.hpp"
#include "anima_flexible_qnn.hpp"
#include "anima_flexible_text.hpp"
#include "anima_flexible_vae.hpp"
#include "anima_flexible_hmx.hpp"
#include "anima_flexible_cache.hpp"
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <nlohmann/json.hpp>

// 沿用唯一Pipeline的采样、Wan仿射、RGB/PNG与进度；本类只提供新profile的实际阶段。
// 必须经显式CLI/profile选择，不能在旧固定图失败后切入。
class PipelineAnimaFlexible final : public PipelineAnima {
  using Runtime = kiyori::anima_qnn::flexible::QnnRuntime;
  using Dit = kiyori::anima_qnn::flexible::Dit;
  using Vae = kiyori::anima_qnn::flexible::Vae;
  using Text = kiyori::anima_qnn::flexible::Text;
  using Canvas = kiyori::anima_qnn::flexible::Canvas;
  using Hmx = kiyori::anima_qnn::flexible::HmxAttention;
  using Tokens = kiyori::anima_qnn::flexible::TextTokens;

 public:
  PipelineAnimaFlexible(TextEncoder &encoder, const std::string &model, std::string libraries,
                        std::string client, std::string accepted_kernel)
      : PipelineAnima(encoder, model, "", "", "", "", "", true), libraries_(std::move(libraries)),
        client_(std::move(client)), accepted_kernel_(std::move(accepted_kernel)) {}

  bool initialize() override {
    const auto path = std::filesystem::path(model_dir_) / "anima-flexible.json";
    if (!std::filesystem::is_regular_file(path) || std::filesystem::file_size(path) > 1024 * 1024)
      throw std::runtime_error("ANIMA_FLEXIBLE_MANIFEST_INVALID");
    std::ifstream stream(path); nlohmann::json value; stream >> value;
    if (value.at("schema") != 1 || value.at("profile") != "kiyori.anima.flexible.v1" ||
        value.at("soc") != "SM8850" || value.at("htp_arch") != "v81" ||
        value.at("sdk_version") != "2.51.0.260929" || value.at("graphs").size() != 172 ||
        value.at("components").size() != 176 || value.at("text").at("embedding_dtype") != "BF16" ||
        value.at("attention").at("abi") != "kiyori.hmx.attention.v1" ||
        value.at("attention").at("dsp_sha256") != accepted_kernel_ ||
        !value.at("attention").at("noncausal").get<bool>() ||
        !value.at("attention").at("global_keys").get<bool>())
      throw std::runtime_error("ANIMA_FLEXIBLE_MANIFEST_INVALID");
    return true;
  }
  bool supportsImg2Img() const override { return false; }
  bool isAnimaFlexible() const override { return true; }

  GenerationResult generate(GenerationRequest &request, const ProgressCallback &progress) override {
    Canvas canvas(request.width, request.height);
    if (!request.anima_flexible || request.anima_native_global || request.img2img || request.has_mask ||
        request.aspect_pad_inpaint || request.ultrafix || request.use_opencl || request.show_diffusion_process ||
        request.scheduler_type != "euler" || request.steps < 1 || request.steps > 50 ||
        !std::isfinite(request.cfg) || request.cfg < 1 || request.cfg > 30 || active_ || runtime_)
      throw std::runtime_error("ANIMA_FLEXIBLE_REQUEST_INVALID");
    request.flexible_positive.validate(false);
    if (request.cfg != 1.f) request.flexible_negative.validate(request.negative_prompt.empty());
    active_ = &request;
    active_component_ = 0;
    kiyori::anima_qnn::flexible::metrics.reset();
    try {
      runtime_ = Runtime::create(libraries_);
      auto result = PipelineAnima::generate(request, progress);
      // base的ScopeExit已释放阶段缓存；显式关闭失败必须先于HTTP complete发布。
      check();
      if (hmx_) hmx_->close();
      runtime_->close();
      kiyori::anima_qnn::flexible::metrics.flush(0);
      cleanup();
      return result;
    } catch (...) {
      cleanup();
      // 失败也发布已完成工作；否则首步故障会丢失全部加载/执行/注意力证据。
      kiyori::anima_qnn::flexible::metrics.flush(active_component_);
      throw;
    }
  }

 protected:
  bool previewSupported() const override { return false; }
  void encodeText(const ProcessedPromptPair &, bool negative, bool positive, Conditioning &condition) override {
    active_component_ = 1;
    if (!active_ || !runtime_) throw std::runtime_error("ANIMA_FLEXIBLE_REQUEST_INACTIVE");
    kiyori::anima_qnn::NativeMappedContext qwen(model_dir_ + "/token_emb.bin"), adapter(model_dir_ + "/adapter_emb.bin");
    if (!qwen.data() || !adapter.data() || qwen.size() != 151936ULL * 1024 * 2 || adapter.size() != 32128ULL * 1024 * 2)
      throw std::runtime_error("ANIMA_FLEXIBLE_TEXT_EMBEDDING_INVALID");
    Text text(graphs(), [this] { check(); }, {reinterpret_cast<const uint16_t *>(qwen.data()), 151936, qwen.size() / 2},
              {reinterpret_cast<const uint16_t *>(adapter.data()), 32128, adapter.size() / 2});
    auto encode = [&](const Tokens &tokens, float *destination) {
      auto result = text.encode(tokens.qwen, tokens.target, tokens.weights);
      std::copy(result.begin(), result.end(), destination);
    };
    if (negative) encode(active_->flexible_negative, condition.negHidden());
    if (positive) encode(active_->flexible_positive, condition.posHidden());
    kiyori::anima_qnn::flexible::metrics.flush(1);
  }
  void beginDenoise(const GenerationRequest &request) override {
    active_component_ = 2;
    const char *mode = std::getenv("KIYORI_ANIMA_GRAPH_CACHE");
    const std::string policy = mode ? mode : "off";
    if (policy != "off" && policy != "aux" && policy != "denoise" && policy != "bounded" && policy != "adaptive")
      throw std::runtime_error("ANIMA_FLEXIBLE_CACHE_POLICY_INVALID");
    if (policy != "off") {
      const bool adaptive = policy == "adaptive";
      const bool bounded = policy == "bounded" || adaptive;
      const uint64_t budget = adaptive ? 4ULL << 30 : bounded ? kiyori::anima_qnn::flexible::phaseCacheBudget(availableMemory()) :
          policy == "aux" ? 384ULL << 20 : 4ULL << 30;
      if (bounded && availableMemory() < (2ULL << 30))
        throw std::runtime_error("ANIMA_FLEXIBLE_CACHE_MEMORY_LOW");
      kiyori::anima_qnn::nativeDiagnostic(kiyori::anima_qnn::NativeOperation::FlexibleCacheBudget, 1, 0, 0, budget);
      cache_ = std::make_unique<kiyori::anima_qnn::flexible::PhaseGraphCache>(uncachedGraphs(),
          [this](const std::string &name) { return std::filesystem::file_size(model_dir_ + "/" + name + ".bin"); },
          [this](uint64_t bytes) {
            check();
            // 文件预算无法约束vendor/DSP内部副本；每次新增前还保留至少1GiB系统可用内存。
            return availableMemory() >= (1ULL << 30) + bytes * 2;
          }, [](uint64_t bytes) { kiyori::anima_qnn::flexible::metrics.bytes[4] += bytes; },
          budget, policy != "aux", bounded, adaptive);
    }
    hmx_ = Hmx::open(client_);
    auto workspace = std::make_shared<kiyori::anima_qnn::flexible::DitWorkspace>();
    positive_ = std::make_unique<Dit>(graphs(), attention(), [this] { check(); }, workspace);
    // 条件指针来自base本轮Conditioning，runUnetStep首次使用时准备；不能跨请求缓存。
    if (request.cfg != 1.f) negative_ = std::make_unique<Dit>(graphs(), attention(), [this] { check(); }, workspace);
    text_prepared_ = false;
  }
  void runUnetStep(const GenerationRequest &request, const float *latents, float timestamp, bool skip_negative,
                   Conditioning &condition, float *output) override {
    Canvas canvas(request.width, request.height);
    const size_t count = 16 * canvas.latent_h * canvas.latent_w;
    if (cache_) cache_->beginStep();
    if (!positive_ || (!skip_negative && !negative_)) throw std::runtime_error("ANIMA_FLEXIBLE_DENOISE_INACTIVE");
    if (!text_prepared_) {
      positive_->prepareText(condition.posHidden(), 512 * 1024);
      if (!skip_negative) negative_->prepareText(condition.negHidden(), 512 * 1024);
      text_prepared_ = true;
    }
    if (!skip_negative) negative_->predict(canvas, latents, count, timestamp, output);
    positive_->predict(canvas, latents + count, count, timestamp, output + count);
    if (cache_) kiyori::anima_qnn::nativeDiagnostic(kiyori::anima_qnn::NativeOperation::FlexibleCacheResident,
        1, 0, 0, cache_->bytes());
    kiyori::anima_qnn::flexible::metrics.flush(2);
  }
  void endDenoise() override { releaseTransientModels(); kiyori::anima_qnn::flexible::metrics.flush(2); }
  void vaeDecode(const GenerationRequest &request, const float *latents, float *pixels) override {
    active_component_ = 4;
    Canvas canvas(request.width, request.height);
    Vae vae(graphs(), attention(), [this] { check(); });
    vae.decode(canvas, latents, 16 * canvas.latent_h * canvas.latent_w, pixels);
    kiyori::anima_qnn::flexible::metrics.flush(4);
  }
  void releaseTransientModels() override {
    positive_.reset(); negative_.reset(); cache_.reset(); text_prepared_ = false;
  }

 private:
  static uint64_t availableMemory() {
    std::ifstream memory("/proc/meminfo"); std::string line;
    while (std::getline(memory, line)) {
      unsigned long long kb = 0;
      if (std::sscanf(line.c_str(), "MemAvailable: %llu kB", &kb) == 1) return kb * 1024;
    }
    throw std::runtime_error("ANIMA_FLEXIBLE_CACHE_MEMORY_LOW");
  }
  void check() const {
    if (!active_ || !runtime_) throw std::runtime_error("ANIMA_FLEXIBLE_REQUEST_INACTIVE");
    runtime_->healthy();
  }
  kiyori::anima_qnn::flexible::OpenGraph graphs() {
    return [this](const std::string &name) {
      return cache_ ? cache_->open(name) : uncachedGraphs()(name);
    };
  }
  kiyori::anima_qnn::flexible::OpenGraph uncachedGraphs() {
    return [this](const std::string &name) -> std::unique_ptr<kiyori::anima_qnn::flexible::Graph> {
      check();
      if (name.empty() || name.find_first_not_of("abcdefghijklmnopqrstuvwxyz0123456789_-") != std::string::npos)
        throw std::runtime_error("ANIMA_FLEXIBLE_GRAPH_NAME_INVALID");
      std::string graph;
      if (name.rfind("text-", 0) == 0) {
        graph = name.rfind("text-qwen-", 0) == 0 ? "anima_text_qwen" : "anima_text_adapter";
        if (name.size() >= 6 && name.substr(name.size() - 6) == "-final") graph += "_final";
      } else if (name.rfind("aux-", 0) == 0) graph = "anima_aux_" + name.substr(name.find_last_of('-') + 1);
      else if (name.rfind("vae-", 0) == 0) graph = "anima_vae_local";
      else graph = "anima_token_" + name.substr(name.find_last_of('-') + 1);
      return kiyori::anima_qnn::flexible::QnnGraph::open(runtime_, model_dir_ + "/" + name + ".bin", graph);
    };
  }
  kiyori::anima_qnn::flexible::Attention attention() {
    return [this](const float *q, const float *k, const float *v, size_t queries, size_t keys,
                  size_t heads, size_t dimension, float *output) {
      check();
      if (!hmx_) throw std::runtime_error("ANIMA_FLEXIBLE_ATTENTION_INACTIVE");
      hmx_->execute(q, k, v, queries, keys, heads, dimension, output);
    };
  }
  void cleanup() noexcept {
    releaseTransientModels(); hmx_.reset(); runtime_.reset(); active_ = nullptr;
  }
  std::string libraries_, client_, accepted_kernel_;
  const GenerationRequest *active_ = nullptr;
  int active_component_ = 0;
  std::shared_ptr<Runtime> runtime_;
  std::unique_ptr<Hmx> hmx_;
  std::unique_ptr<Dit> positive_, negative_;
  std::unique_ptr<kiyori::anima_qnn::flexible::PhaseGraphCache> cache_;
  bool text_prepared_ = false;
};
