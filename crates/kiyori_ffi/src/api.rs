use flutter_rust_bridge::frb;

#[frb(init)]
pub fn initialize_bridge() {
    flutter_rust_bridge::setup_default_user_utils();
}

pub struct CoreBuildIdentity {
    pub product: String,
    pub target_os: String,
    pub target_arch: String,
    pub protocol_version: u32,
}

// 只执行短小的内存读取与协议检查；后续 IO/引擎 API 必须使用异步边界。
#[frb(sync)]
pub fn inspect_core(client_protocol_version: u32) -> anyhow::Result<CoreBuildIdentity> {
    kiyori_core::verify_protocol(client_protocol_version)?;
    let identity = kiyori_core::build_identity();
    Ok(CoreBuildIdentity {
        product: identity.product.to_owned(),
        target_os: identity.target_os.to_owned(),
        target_arch: identity.target_arch.to_owned(),
        protocol_version: identity.protocol_version,
    })
}

/// 只编译历史与 wire 参数；FRB 工作线程执行，不提交 HTTP、不读取配置或持久化。
pub fn compile_responses_request(
    client_protocol_version: u32,
    chat_request_json: String,
    plain_reasoning_replay: bool,
) -> anyhow::Result<String> {
    kiyori_core::verify_protocol(client_protocol_version)?;
    Ok(kiyori_core::assistant::responses_request::compile_request(
        &chat_request_json,
        plain_reasoning_replay,
    )?)
}

/// 只推进工具调用状态机；宿主仍负责权限 UI、原账本事务和真实工具副作用。
///
/// The JSON boundary mirrors the Android JNI contract so Flutter can use the
/// same identity/CAS rules without introducing a second execution owner.
pub fn coordinate_tool_invocation(
    client_protocol_version: u32,
    snapshot_json: String,
) -> anyhow::Result<String> {
    kiyori_core::verify_protocol(client_protocol_version)?;
    Ok(kiyori_core::assistant::tool_invocation::coordinate_json(
        &snapshot_json,
    )?)
}

/// 工作线程规划 UTF-16 分块；返回偏移 JSON，不创建文档、文件授权或数据库。
pub fn plan_memory_document(client_protocol_version: u32, text: String) -> anyhow::Result<String> {
    kiyori_core::verify_protocol(client_protocol_version)?;
    kiyori_core::memory::plan_document_json(&text).map_err(|code| anyhow::anyhow!(code))
}

/// 输入仅为宿主已限定范围的数字快照；图关系不授予跨空间读取能力。
pub fn project_memory_graph(
    client_protocol_version: u32,
    snapshot_json: String,
) -> anyhow::Result<String> {
    kiyori_core::verify_protocol(client_protocol_version)?;
    kiyori_core::memory::graph_projection_json(&snapshot_json).map_err(|code| anyhow::anyhow!(code))
}

pub enum ModelProviderContract {
    OpenAi,
    Compatible,
}

/// API key、HTTP client 和数据库不跨此纯编译边界；protocol 固定为 Responses。
pub struct ResponsesRequestConfiguration {
    pub provider_contract: ModelProviderContract,
    pub deepseek_identity: bool,
    pub model: String,
    pub endpoint: String,
    pub enable_thinking: bool,
    pub thinking_quality_level: u8,
    pub stream: bool,
    pub tool_call_enabled: bool,
}

pub struct ModelRequestCapabilities {
    pub profile_id: String,
    pub model_family: String,
    pub official_endpoint: bool,
    pub plain_reasoning_replay: bool,
    pub quality_mapping: Vec<String>,
    pub supports_disabled_thinking: bool,
    pub auto_summary: bool,
    pub encrypted_reasoning: bool,
    pub background_sequence_resume: bool,
    pub prompt_cache_namespace: Option<String>,
    pub strict_tool_schemas: bool,
    pub tool_search: bool,
}
pub struct ModelRequestCompilation {
    pub request_json: String,
    pub capabilities: ModelRequestCapabilities,
    pub deferred_function_count: u32,
    pub tool_search_added: bool,
}

/// 一个入口连接 profile/意图/历史/工具发现/缓存/feature；FRB 工作线程执行。
pub fn compile_model_responses_request(
    client_protocol_version: u32,
    chat_request_json: String,
    configuration: ResponsesRequestConfiguration,
) -> anyhow::Result<ModelRequestCompilation> {
    use kiyori_core::assistant::{
        model_profile::ProviderIdentity,
        request_compiler::{self, RequestConfiguration},
    };
    kiyori_core::verify_protocol(client_protocol_version)?;
    let provider = match configuration.provider_contract {
        ModelProviderContract::OpenAi => ProviderIdentity::OpenAi,
        ModelProviderContract::Compatible => ProviderIdentity::OpenAiCompatible,
    };
    let result = request_compiler::compile(
        &chat_request_json,
        RequestConfiguration {
            provider,
            provider_identity: if configuration.deepseek_identity {
                ProviderIdentity::DeepSeek
            } else {
                provider
            },
            model: configuration.model,
            endpoint: configuration.endpoint,
            enable_thinking: configuration.enable_thinking,
            thinking_quality_level: configuration.thinking_quality_level,
            stream: configuration.stream,
            tool_call_enabled: configuration.tool_call_enabled,
        },
    )?;
    let profile = result.profile;
    Ok(ModelRequestCompilation {
        request_json: result.request_json,
        deferred_function_count: result.deferred_function_count as u32,
        tool_search_added: result.tool_search_added,
        capabilities: ModelRequestCapabilities {
            profile_id: profile.profile_id,
            model_family: profile.model_family,
            official_endpoint: profile.official,
            plain_reasoning_replay: profile.plain_reasoning_replay,
            quality_mapping: profile
                .profile
                .quality_mapping
                .iter()
                .map(|effort| effort.wire_value().to_owned())
                .collect(),
            supports_disabled_thinking: profile.profile.supports_disabled_thinking,
            auto_summary: profile.profile.auto_summary,
            encrypted_reasoning: profile.profile.encrypted_reasoning,
            background_sequence_resume: profile.profile.background_sequence_resume,
            prompt_cache_namespace: profile.profile.prompt_cache_namespace,
            strict_tool_schemas: profile.profile.strict_tool_schemas,
            tool_search: profile.profile.tool_search,
        },
    })
}

/// 一条流一个不透明解析引用，不授予网络、重试或模型执行权限。
#[frb(opaque)]
pub struct ModelEventStreamDecoder {
    decoder: kiyori_core::transport::sse::SseDecoder,
}

pub struct ModelStreamEvent {
    pub event_type: String,
    pub data: String,
    pub last_event_id: String,
}

pub struct ModelStreamBatch {
    pub events: Vec<ModelStreamEvent>,
    pub suggested_retry_millis: Option<u64>,
}

/// Responses 工具组解析引用；complete 候选仍需宿主批准和真实副作用账本。
#[frb(opaque)]
pub struct ResponsesToolStreamDecoder {
    stream: kiyori_core::assistant::responses_tools::ResponsesToolStream,
}

pub struct ModelToolCall {
    pub output_index: u32,
    pub call_id: String,
    pub name: String,
    pub arguments: String,
}

/// 统一 Responses 协议投影；不接管宿主网络、数据或真实工具执行。
#[frb(opaque)]
pub struct ResponsesStreamDecoder {
    stream: kiyori_core::assistant::responses::ResponsesStream,
}

/// 带持久化确认边界的投影，不持有账本或 HTTP。宿主必须传真实 writer 结果。
#[frb(opaque)]
pub struct CommittedResponsesDecoder {
    stream: kiyori_core::assistant::committed_responses::CommittedResponsesStream,
}

pub struct ProviderEventCommitIdentity {
    pub local_execution_id: String,
    pub response_id: String,
    pub sequence_number: u64,
    pub event_type: String,
    pub payload_sha256: String,
}

impl CommittedResponsesDecoder {
    #[frb(sync)]
    pub fn new(client_protocol_version: u32, local_execution_id: String) -> anyhow::Result<Self> {
        kiyori_core::verify_protocol(client_protocol_version)?;
        Ok(Self {
            stream: kiyori_core::assistant::committed_responses::CommittedResponsesStream::new(
                local_execution_id,
            )?,
        })
    }
    pub fn prepare(&mut self, payload_json: String) -> anyhow::Result<ProviderEventCommitIdentity> {
        Ok(provider_event_identity(self.stream.prepare(&payload_json)?))
    }
    pub fn confirm(
        &mut self,
        receipt: ProviderEventCommitIdentity,
        duplicate: bool,
    ) -> anyhow::Result<Option<ModelResponseUpdate>> {
        Ok(self
            .stream
            .confirm(&core_event_identity(receipt), duplicate)?
            .map(model_response_update))
    }
    pub fn replay_committed(
        &mut self,
        payload_json: String,
        receipt: ProviderEventCommitIdentity,
    ) -> anyhow::Result<()> {
        Ok(self
            .stream
            .replay_committed(&payload_json, &core_event_identity(receipt))?)
    }
    pub fn committed_cursor(&self) -> Option<ProviderEventCommitIdentity> {
        self.stream
            .committed_cursor()
            .cloned()
            .map(provider_event_identity)
    }
    /// 未提交候选仅用于宿主 writer；不可向 UI/工具发布或当作持久化成功证明。
    pub fn pending_message_state(&self) -> anyhow::Result<String> {
        Ok(self.stream.pending_projection()?.snapshot().to_string())
    }
    pub fn committed_message_state(&self) -> String {
        self.stream.committed_projection().snapshot().to_string()
    }
    pub fn abandon(&mut self) {
        self.stream.abandon();
    }
    pub fn finish(&mut self) -> anyhow::Result<()> {
        Ok(self.stream.finish()?)
    }
}

fn provider_event_identity(
    value: kiyori_core::assistant::committed_responses::EventCommitIdentity,
) -> ProviderEventCommitIdentity {
    ProviderEventCommitIdentity {
        local_execution_id: value.local_execution_id,
        response_id: value.response_id,
        sequence_number: value.sequence_number,
        event_type: value.event_type,
        payload_sha256: value.payload_sha256,
    }
}
fn core_event_identity(
    value: ProviderEventCommitIdentity,
) -> kiyori_core::assistant::committed_responses::EventCommitIdentity {
    kiyori_core::assistant::committed_responses::EventCommitIdentity {
        local_execution_id: value.local_execution_id,
        response_id: value.response_id,
        sequence_number: value.sequence_number,
        event_type: value.event_type,
        payload_sha256: value.payload_sha256,
    }
}

pub enum ModelCacheMetricState {
    NotReported,
    Reported,
    Invalid,
}

pub struct ModelUsageCounts {
    pub total_input_tokens: u32,
    pub actual_input_tokens: u32,
    pub cached_input_tokens: u32,
    pub cache_write_tokens: u32,
    pub output_tokens: u32,
    pub reasoning_tokens: u32,
    pub cache_metric_state: ModelCacheMetricState,
    pub output_tokens_reported: bool,
    pub reasoning_tokens_reported: bool,
    pub cache_write_tokens_reported: bool,
}

pub struct ModelResponseUpdate {
    pub response_id: String,
    pub sequence_number: u64,
    pub text_delta: String,
    pub reasoning_delta: String,
    pub reasoning_observed: bool,
    pub reasoning_items_json: Vec<String>,
    pub usage: Option<ModelUsageCounts>,
    pub completed_tools: Option<Vec<ModelToolCall>>,
}

impl ResponsesStreamDecoder {
    #[frb(sync)]
    pub fn new(client_protocol_version: u32) -> anyhow::Result<Self> {
        kiyori_core::verify_protocol(client_protocol_version)?;
        Ok(Self {
            stream: Default::default(),
        })
    }

    pub fn observe(&mut self, data: String) -> anyhow::Result<Option<ModelResponseUpdate>> {
        Ok(self.stream.observe(&data)?.map(model_response_update))
    }
    pub fn finish(&mut self) -> anyhow::Result<()> {
        Ok(self.stream.finish()?)
    }
}

fn model_response_update(
    update: kiyori_core::assistant::responses::ResponseUpdate,
) -> ModelResponseUpdate {
    use kiyori_core::assistant::usage::CacheMetricState;
    ModelResponseUpdate {
        response_id: update.response_id,
        sequence_number: update.sequence_number,
        text_delta: update.text_delta,
        reasoning_delta: update.reasoning_delta,
        reasoning_observed: update.reasoning_observed,
        reasoning_items_json: update.reasoning_items_json,
        completed_tools: update
            .completed_tools
            .map(|calls| calls.into_iter().map(model_tool_call).collect()),
        usage: update.usage.map(|usage| ModelUsageCounts {
            total_input_tokens: usage.total_input_tokens,
            actual_input_tokens: usage.actual_input_tokens,
            cached_input_tokens: usage.cached_input_tokens,
            cache_write_tokens: usage.cache_write_tokens,
            output_tokens: usage.output_tokens,
            reasoning_tokens: usage.reasoning_tokens,
            cache_metric_state: match usage.cache_metric_state {
                CacheMetricState::NotReported => ModelCacheMetricState::NotReported,
                CacheMetricState::Reported => ModelCacheMetricState::Reported,
                CacheMetricState::Invalid => ModelCacheMetricState::Invalid,
            },
            output_tokens_reported: usage.output_tokens_reported,
            reasoning_tokens_reported: usage.reasoning_tokens_reported,
            cache_write_tokens_reported: usage.cache_write_tokens_reported,
        }),
    }
}

fn model_tool_call(call: kiyori_core::assistant::responses_tools::ToolCall) -> ModelToolCall {
    ModelToolCall {
        output_index: call.output_index,
        call_id: call.call_id,
        name: call.name,
        arguments: call.arguments,
    }
}

impl ResponsesToolStreamDecoder {
    #[frb(sync)]
    pub fn new(client_protocol_version: u32) -> anyhow::Result<Self> {
        kiyori_core::verify_protocol(client_protocol_version)?;
        Ok(Self {
            stream: Default::default(),
        })
    }
    pub fn observe(&mut self, data: String) -> anyhow::Result<Option<Vec<ModelToolCall>>> {
        Ok(self
            .stream
            .observe(&data)?
            .map(|calls| calls.into_iter().map(model_tool_call).collect()))
    }
    pub fn finish(&mut self) -> anyhow::Result<()> {
        Ok(self.stream.finish()?)
    }
}

impl ModelEventStreamDecoder {
    #[frb(sync)]
    pub fn new(client_protocol_version: u32) -> anyhow::Result<Self> {
        kiyori_core::verify_protocol(client_protocol_version)?;
        Ok(Self {
            decoder: kiyori_core::transport::sse::SseDecoder::new(),
        })
    }

    // 有界批次在 FRB worker 执行；调用方串行 await，不能和 finish 并发重新排序。
    pub fn feed(&mut self, bytes: Vec<u8>) -> anyhow::Result<ModelStreamBatch> {
        if self.decoder.is_closed() {
            anyhow::bail!("SSE_DECODER_CLOSED");
        }
        if bytes.len() > 65536 {
            let _ = self.decoder.finish();
            anyhow::bail!("SSE_INPUT_BATCH_LIMIT");
        }
        let mut events = Vec::new();
        for byte in bytes {
            if let Some(event) = self.decoder.push(byte)? {
                if events.len() >= 1024 {
                    let _ = self.decoder.finish();
                    anyhow::bail!("SSE_OUTPUT_BATCH_LIMIT");
                }
                events.push(ModelStreamEvent {
                    event_type: event.event_type,
                    data: event.data,
                    last_event_id: event.last_event_id,
                });
            }
        }
        Ok(ModelStreamBatch {
            events,
            suggested_retry_millis: self.decoder.retry_millis(),
        })
    }

    /// true 仅表示传输帧边界；false 表示 EOF 未闭合事件，均不表示模型生成成功。
    pub fn finish(&mut self) -> anyhow::Result<bool> {
        Ok(self.decoder.finish()? == kiyori_core::transport::sse::SseEnd::AtBoundary)
    }
}

#[cfg(test)]
mod model_stream_tests {
    use super::*;

    #[test]
    fn committed_bridge_binds_execution_and_only_confirms_writer_receipts() {
        assert!(CommittedResponsesDecoder::new(2, "exec".into()).is_err());
        assert!(CommittedResponsesDecoder::new(1, " ".into()).is_err());
        let mut decoder = CommittedResponsesDecoder::new(1, "exec".into()).unwrap();
        let created = r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#;
        let identity = decoder.prepare(created.into()).unwrap();
        assert!(decoder.committed_cursor().is_none());
        assert_eq!(identity.local_execution_id, "exec");
        assert_eq!(identity.payload_sha256.len(), 64);
        assert!(decoder.confirm(identity, false).unwrap().is_some());
        let identity = decoder.prepare(created.into()).unwrap();
        assert!(decoder.confirm(identity, true).unwrap().is_none());
        let mut next = decoder
            .prepare(
                r#"{"type":"response.in_progress","sequence_number":2,"response":{"id":"r"}}"#
                    .into(),
            )
            .unwrap();
        next.local_execution_id = "other".into();
        assert!(decoder.confirm(next, false).is_err());
        assert_eq!(decoder.committed_cursor().unwrap().sequence_number, 1);
        assert!(decoder.prepare(created.into()).is_err());
    }

    #[test]
    fn unified_compiler_bridge_preserves_provider_contract_and_rejects_configuration_conflicts() {
        let config = || ResponsesRequestConfiguration {
            provider_contract: ModelProviderContract::Compatible,
            deepseek_identity: false,
            model: "gpt-6-astra".into(),
            endpoint: "https://api.openai.com/v1/responses".into(),
            enable_thinking: true,
            thinking_quality_level: 5,
            stream: true,
            tool_call_enabled: false,
        };
        assert!(compile_model_responses_request(2, "{}".into(), config()).is_err());
        let result = compile_model_responses_request(
            1,
            r#"{"messages":[{"role":"system","content":"stable"}]}"#.into(),
            config(),
        )
        .unwrap();
        assert!(!result.capabilities.official_endpoint);
        assert!(!result.capabilities.background_sequence_resume);
        assert!(!result.capabilities.encrypted_reasoning);
        assert!(!result.capabilities.tool_search);
        let wire: serde_json::Value = serde_json::from_str(&result.request_json).unwrap();
        assert_eq!(wire["reasoning"]["effort"], "max");
        assert!(wire.get("background").is_none());
        assert!(wire.get("prompt_cache_options").is_none());
        assert!(
            wire["prompt_cache_key"]
                .as_str()
                .unwrap()
                .starts_with("kiyori_resp_")
        );
        for source in [
            r#"{"model":"gpt-4.1","messages":[]}"#,
            r#"{"stream":false,"messages":[]}"#,
        ] {
            assert!(compile_model_responses_request(1, source.into(), config()).is_err());
        }
        let mut disabled = config();
        disabled.enable_thinking = false;
        assert!(
            compile_model_responses_request(1, r#"{"messages":[]}"#.into(), disabled)
                .err()
                .unwrap()
                .to_string()
                .contains("MODEL_REQUEST_THINKING_REQUIRED")
        );
    }

    #[test]
    fn request_compiler_bridge_checks_protocol_and_refuses_unclosed_history() {
        assert!(compile_responses_request(2, "{}".into(), false).is_err());
        let wire = compile_responses_request(
            1,
            r#"{"messages":[{"role":"system","content":"rules"}],"max_tokens":32}"#.into(),
            false,
        )
        .unwrap();
        assert_eq!(
            wire,
            r#"{"input":[{"content":"rules","role":"developer","type":"message"}],"max_output_tokens":32}"#
        );
        let error = compile_responses_request(1,
            r#"{"messages":[{"role":"assistant","tool_calls":[{"id":"a","function":{"name":"read","arguments":"{}"}}]}]}"#.into(), false).unwrap_err();
        assert_eq!(error.to_string(), "MISSING_TOOL_RESULT");
    }

    #[test]
    fn tool_coordination_bridge_keeps_protocol_and_registration_rules() {
        assert!(coordinate_tool_invocation(2, "{}".into()).is_err());
        assert!(coordinate_tool_invocation(1, "not-json".into()).is_err());
        let request = serde_json::json!({
            "provider": "openai",
            "responseId": "response-1",
            "callId": "call-1",
            "localExecutionId": "execution-1",
            "toolName": "read_file",
            "argumentsJson": "{\"path\":\"README.md\"}",
            "resourceIdentity": "workspace",
            "generation": "generation-1"
        });
        let registered = coordinate_tool_invocation(
            1,
            serde_json::json!({"action":"register","request":request}).to_string(),
        )
        .unwrap();
        let receipt: serde_json::Value = serde_json::from_str(&registered).unwrap();
        assert_eq!(receipt["status"], "PENDING");
        assert_eq!(receipt["decision"], "await_authorization");
        assert_eq!(receipt["toolName"], "read_file");
    }

    #[test]
    fn unified_response_ffi_preserves_text_usage_and_rejects_missing_terminal() {
        assert!(ResponsesStreamDecoder::new(2).is_err());
        let mut decoder = ResponsesStreamDecoder::new(1).unwrap();
        decoder
            .observe(
                r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#.into(),
            )
            .unwrap();
        let update = decoder.observe(r#"{"type":"response.output_text.delta","sequence_number":2,"output_index":0,"content_index":0,"item_id":"m","delta":"中文😀"}"#.into()).unwrap().unwrap();
        assert_eq!(update.text_delta, "中文😀");
        assert_eq!(update.response_id, "r");
        assert!(update.completed_tools.is_none());
        let update = decoder.observe(r#"{"type":"response.completed","sequence_number":3,"response":{"id":"r","status":"completed","output":[{"type":"message","id":"m","content":[{"type":"output_text","text":"中文😀！"}]}],"usage":{"input_tokens":10,"output_tokens":4,"input_tokens_details":{"cached_tokens":3,"cache_write_tokens":2},"output_tokens_details":{"reasoning_tokens":1}}}}"#.into()).unwrap().unwrap();
        assert_eq!(update.text_delta, "！");
        let usage = update.usage.unwrap();
        assert_eq!(usage.actual_input_tokens, 5);
        assert_eq!(usage.cached_input_tokens, 3);
        assert_eq!(usage.reasoning_tokens, 1);
        assert!(matches!(
            usage.cache_metric_state,
            ModelCacheMetricState::Reported
        ));
        assert!(update.completed_tools.unwrap().is_empty());
        decoder.finish().unwrap();
        assert!(decoder.observe("[DONE]".into()).is_err());
        assert!(ResponsesStreamDecoder::new(1).unwrap().finish().is_err());
    }

    #[test]
    fn split_utf8_and_identity_cross_batches_without_implicit_terminal_success() {
        let mut decoder = ModelEventStreamDecoder::new(1).unwrap();
        assert!(
            decoder
                .feed(b"id: r1\nevent: delta\ndata: \xe4\xb8".to_vec())
                .unwrap()
                .events
                .is_empty()
        );
        let batch = decoder.feed(b"\xad\n\nretry: 10\n\n".to_vec()).unwrap();
        assert_eq!(batch.events.len(), 1);
        assert_eq!(batch.events[0].data, "中");
        assert_eq!(batch.events[0].event_type, "delta");
        assert_eq!(batch.events[0].last_event_id, "r1");
        assert_eq!(batch.suggested_retry_millis, Some(10));
        assert!(decoder.finish().unwrap());
        assert!(decoder.feed(Vec::new()).is_err());
        assert!(decoder.feed(b"data: late\n\n".to_vec()).is_err());
    }

    #[test]
    fn input_output_limits_poison_parser_and_protocol_mismatch_is_rejected() {
        assert!(ModelEventStreamDecoder::new(2).is_err());
        let mut decoder = ModelEventStreamDecoder::new(1).unwrap();
        assert!(decoder.feed(vec![b'x'; 65537]).is_err());
        assert!(decoder.finish().is_err());
        let mut decoder = ModelEventStreamDecoder::new(1).unwrap();
        assert!(decoder.feed(b"data\n\n".repeat(1025)).is_err());
        assert!(decoder.finish().is_err());
        let mut decoder = ModelEventStreamDecoder::new(1).unwrap();
        decoder.feed(b"data: unclosed\n".to_vec()).unwrap();
        assert!(!decoder.finish().unwrap());
    }

    #[test]
    fn responses_tools_ffi_uses_actual_sequence_and_candidate_is_not_execution() {
        assert!(ResponsesToolStreamDecoder::new(2).is_err());
        let mut decoder = ResponsesToolStreamDecoder::new(1).unwrap();
        assert!(
            decoder
                .observe(
                    r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#
                        .into()
                )
                .unwrap()
                .is_none()
        );
        let calls = decoder.observe(r#"{"type":"response.completed","sequence_number":2,"response":{"id":"r","status":"completed","output":[{"type":"function_call","id":"i","call_id":"c","name":"echo","arguments":"{}"}]}}"#.into()).unwrap().unwrap();
        assert_eq!(calls.len(), 1);
        assert_eq!(calls[0].call_id, "c");
        assert_eq!(calls[0].arguments, "{}");
        decoder.finish().unwrap();
        let mut missing = ResponsesToolStreamDecoder::new(1).unwrap();
        assert!(missing.finish().is_err());
    }
}

/// 已授权的本机路径搜索；Android Linux guest 路径由原 owner 先映射。
/// 这个 DTO 不授予文件访问权限，也不持久化第二份工作区。
pub struct CodeSearchRequest {
    pub path: String,
    pub patterns: Vec<String>,
    pub file_pattern: String,
    pub case_insensitive: bool,
    pub literal: bool,
    pub context_lines: u32,
    pub max_results: u32,
}

pub struct CodeSearchResult {
    pub files_searched: u64,
    pub blocks: Vec<CodeSearchBlock>,
}

pub struct CodeSearchBlock {
    pub file_path: String,
    pub first_match_line: u64,
    pub line_content: String,
    pub match_context: String,
    pub match_count: u64,
}

/// 不透明句柄只表示一次搜索的取消信号；不是文件权限或工作区句柄。
#[frb(opaque)]
pub struct CodeSearchCancellation {
    control: kiyori_search::SearchCancellation,
}

impl CodeSearchCancellation {
    #[frb(sync)]
    pub fn new() -> Self {
        Self {
            control: kiyori_search::SearchCancellation::default(),
        }
    }

    // 使用共享引用与原子标志，不能等待搜索持有的共享读锁升级为写锁。
    #[frb(sync)]
    pub fn cancel(&self) {
        self.control.cancel();
    }
}

// FRB 的工作线程执行 IO，不能标 sync 后阻塞 Flutter 主 isolate。
pub fn search_code(
    client_protocol_version: u32,
    request: CodeSearchRequest,
) -> anyhow::Result<CodeSearchResult> {
    execute_code_search(
        client_protocol_version,
        request,
        &kiyori_search::SearchCancellation::default(),
    )
}

pub fn search_code_cancellable(
    client_protocol_version: u32,
    request: CodeSearchRequest,
    cancellation: &CodeSearchCancellation,
) -> anyhow::Result<CodeSearchResult> {
    execute_code_search(client_protocol_version, request, &cancellation.control)
}

fn execute_code_search(
    client_protocol_version: u32,
    request: CodeSearchRequest,
    cancellation: &kiyori_search::SearchCancellation,
) -> anyhow::Result<CodeSearchResult> {
    kiyori_core::verify_protocol(client_protocol_version)?;
    if request.path.trim().is_empty() {
        anyhow::bail!("path is required");
    }
    let response = kiyori_search::search_with_cancellation(
        &kiyori_search::SearchRequest {
            path: request.path.into(),
            patterns: request.patterns,
            file_pattern: request.file_pattern,
            case_insensitive: request.case_insensitive,
            literal: request.literal,
            context_lines: request.context_lines as usize,
            max_results: request.max_results as usize,
        },
        cancellation,
    )
    .map_err(anyhow::Error::msg)?;
    Ok(CodeSearchResult {
        files_searched: response.files_searched as u64,
        blocks: response
            .blocks
            .into_iter()
            .map(|block| CodeSearchBlock {
                file_path: block.file_path,
                first_match_line: block.first_match_line as u64,
                line_content: block.line_content,
                match_context: block.match_context,
                match_count: block.match_count as u64,
            })
            .collect(),
    })
}
