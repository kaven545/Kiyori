# DeepSeek V4.1 / GPT-6.x 与兼容中转站协议适配准则

## 核心事实与决策

1. **统一模型能力真相源（Rust `model_profile.rs`）**：
   - `ModelCapabilityResolver` 的 Chat Completions 与 Responses 均通过 JNI `KiyoriResponsesCore.resolveModelProfile` 从单一 Rust 规则解析，避免 Kotlin/Rust 重复正则漂移。
   - GPT-6 全系列（`gpt-6`, `gpt-6-astra`, `gpt-6-sol`, `gpt-6.1-sol`, `gpt-6.1-terra`, `gpt-6.2-astra`, `gpt-6.2-sol`, `gpt-6.3-astra`, `gpt-6.3-sol` 及日期快照）统一受 `constrained_sampling` 约束：禁止 `effort=none`，提交前剥离 `temperature`/`top_p`/`logprobs`/`top_logprobs`。
   - 能力标志正交拆分：兼容 Responses 端点默认开启 `include: ["reasoning.encrypted_content"]`（支持在模型设置中通过 `disableEncryptedReasoningReplay` 显式关闭）、会话亲和 `prompt_cache_key` 和可空可选参数 Strict Tool Schema；而 `background`、`store`、`prompt_cache_options`/`prompt_cache_breakpoint`、`tool_search` 严格仅限 `https://api.openai.com/v1/responses` 官方端点，防止中转返回 HTTP 400。

2. **DeepSeek Harness 规范对齐**：
   - Chat（`DeepseekProvider`）与 Responses（`responses_request.rs`）均按活跃用户回合（最后一条 `user` 之后）作用域回放 `reasoning_content` / 明文 `reasoning`，已完成旧回合剥离 `<think>` 但不回放旧思考，避免上下文膨胀并保持高前缀缓存命中率。
   - DeepSeek Chat 统一经 `DeepSeekModelContract.applyThinkingOutputLimit` 补齐 `393216` 输出上限；DeepSeek Anthropic 解析 `output_tokens_details.thinking_tokens`。

3. **Codex 与中转站流式稳定性**：
   - 不带 `sequence_number` 的带外事件（`codex.*`、`responsesapi.*`）在 Rust 解码器与 Kotlin 流处理中安全忽略，不覆盖 `lastResponsesSequenceNumber` 且不触发序列错误。
   - 静态/动态提示词分层：`<conversation_plan_state>` 在 `ConversationService` 尾部注入，不再写入首条 `system[0]`，避免计划更新击穿前缀缓存。
   - usage 合并仅保留协议标准字段，剥离中转附带的大体积 `attribution` / `sub2api_cache_creation_simulation`，并支持 `cache_write_tokens_details` 与 `thinking_tokens`。
   - 读取空闲超时按思考强度动态调整（`180s` / `240s` / `360s`）；显式 HTTP 429 重试遵守 `Retry-After`；`testConnection` 尊重 `supportsDisabledThinking` 且始终使用流式探测。

## 适用时机

后续新增 GPT-6.x / DeepSeek 变体、调试中转站 Responses/Chat 兼容性、优化提示词缓存命中率或调整思考强度 UI 时，始终以此契约和单一 Rust 能力源为准。
