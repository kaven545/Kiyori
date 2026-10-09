//! 统一 Responses 请求编译链；只转换调用者提供的参数和历史，不持有 HTTP、凭据或数据。
use super::{
    model_profile::{self, ModelProtocol, ProviderIdentity, ResolvedModelProfile},
    model_request::{self, UserExecutionIntent},
    prompt_cache, responses_features, responses_request, tool_discovery,
};
use serde_json::{Value, json};
use std::fmt;

pub struct RequestConfiguration {
    pub provider: ProviderIdentity,
    pub provider_identity: ProviderIdentity,
    pub model: String,
    pub endpoint: String,
    pub enable_thinking: bool,
    pub thinking_quality_level: u8,
    pub stream: bool,
    pub tool_call_enabled: bool,
}
pub struct CompiledResponsesRequest {
    pub request_json: String,
    pub profile: ResolvedModelProfile,
    pub deferred_function_count: usize,
    pub tool_search_added: bool,
}
#[derive(Debug)]
pub enum CompileError {
    Request(responses_request::RequestCompileError),
    Model(model_request::ModelRequestError),
}
impl fmt::Display for CompileError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Request(error) => error.fmt(out),
            Self::Model(error) => error.fmt(out),
        }
    }
}
impl std::error::Error for CompileError {}
impl From<responses_request::RequestCompileError> for CompileError {
    fn from(error: responses_request::RequestCompileError) -> Self {
        Self::Request(error)
    }
}
impl From<model_request::ModelRequestError> for CompileError {
    fn from(error: model_request::ModelRequestError) -> Self {
        Self::Model(error)
    }
}

pub fn compile(
    source: &str,
    config: RequestConfiguration,
) -> Result<CompiledResponsesRequest, CompileError> {
    if !matches!(
        config.provider,
        ProviderIdentity::OpenAi | ProviderIdentity::OpenAiCompatible
    ) || config.model.len() > 4096
        || config.endpoint.len() > 16384
    {
        return Err(responses_request::RequestCompileError::InvalidField.into());
    }
    let profile = model_profile::resolve(
        ModelProtocol::Responses,
        config.provider,
        config.provider_identity,
        &config.model,
        &config.endpoint,
    );
    let compiled = model_request::compile(
        &profile.profile,
        &UserExecutionIntent {
            enable_thinking: config.enable_thinking,
            thinking_quality_level: config.thinking_quality_level,
        },
    )?;
    if source.len() > 16 * 1024 * 1024 {
        return Err(responses_request::RequestCompileError::Limit.into());
    }
    let mut source: Value = serde_json::from_str(source)
        .map_err(|_| responses_request::RequestCompileError::InvalidField)?;
    if source
        .get("model")
        .is_some_and(|model| model.as_str() != Some(config.model.as_str()))
        || source
            .get("stream")
            .is_some_and(|stream| stream.as_bool() != Some(config.stream))
    {
        return Err(responses_request::RequestCompileError::InvalidField.into());
    }
    if !config.enable_thinking {
        if let Some(messages) = source.get_mut("messages").and_then(Value::as_array_mut) {
            for message in messages {
                match message.get_mut("content") {
                    Some(Value::String(content)) => {
                        *content = responses_request::strip_metadata(content)?
                    }
                    Some(Value::Array(parts)) => {
                        for part in parts {
                            if let Some(Value::String(content)) = part.get_mut("text") {
                                *content = responses_request::strip_metadata(content)?;
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
    }
    // 顺序与原 super.createRequestBodyInternal → customize → features → prefix → limit 一致。
    let wire =
        responses_request::compile_request(&source.to_string(), profile.plain_reasoning_replay)?;
    let mut request: Value = serde_json::from_str(&wire)
        .map_err(|_| responses_request::RequestCompileError::InvalidField)?;
    let mut deferred = 0;
    let mut added = false;
    if let Some(tools) = request.get_mut("tools").filter(|tools| !tools.is_null()) {
        let tools_array = tools
            .as_array()
            .ok_or(responses_request::RequestCompileError::InvalidField)?;
        let discovery = tool_discovery::compile(tools_array, compiled.tool_search_enabled)?;
        deferred = discovery.deferred_function_count;
        added = discovery.tool_search_added;
        *tools = Value::Array(discovery.tools);
    }
    if let Some(namespace) = compiled.prompt_cache_namespace.as_ref() {
        if request.get("prompt_cache_key").is_none() {
            // 原 owner 从实际 Chat 历史取得 anchor，不能从转换后的角色推导不同摘要。
            let messages = source
                .get("messages")
                .and_then(Value::as_array)
                .cloned()
                .unwrap_or_default();
            if let Some(key) = prompt_cache::key(
                &messages,
                request.get("tools").filter(|tools| !tools.is_null()),
                namespace,
                &config.model,
                config.tool_call_enabled,
            )? {
                request["prompt_cache_key"] = json!(key);
            }
        }
    }
    responses_features::apply(
        &mut request,
        &compiled,
        config.stream,
        profile.model_family == "gpt-6-astra",
        profile.official,
    )?;
    prompt_cache::mark_stable_prefix(
        &mut request,
        profile.official && matches!(profile.model_family.as_str(), "gpt-5.6" | "gpt-6-astra"),
    )?;
    if config.enable_thinking
        && request.get("max_output_tokens").is_none()
        && request.get("max_completion_tokens").is_none()
    {
        if let Some(limit) = model_profile::deepseek_output_limit(&config.model) {
            request["max_output_tokens"] = json!(limit);
        }
    }
    let request_json = request.to_string();
    if request_json.len() > 16 * 1024 * 1024 {
        return Err(responses_request::RequestCompileError::Limit.into());
    }
    Ok(CompiledResponsesRequest {
        request_json,
        profile,
        deferred_function_count: deferred,
        tool_search_added: added,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixtures() -> Value {
        serde_json::from_str(include_str!(
            "../../../../tools/cross_platform/test/responses_compiler_parity.json"
        ))
        .unwrap()
    }
    fn identity(generic: bool) -> ProviderIdentity {
        if generic {
            ProviderIdentity::OpenAiCompatible
        } else {
            ProviderIdentity::OpenAi
        }
    }
    #[test]
    fn original_kotlin_profile_fixtures_preserve_endpoint_and_model_capabilities() {
        for case in fixtures()["profile_cases"].as_array().unwrap() {
            let provider = identity(case["generic"].as_bool().unwrap());
            let result = model_profile::resolve(
                ModelProtocol::Responses,
                provider,
                if case["deepseek"].as_bool().unwrap() {
                    ProviderIdentity::DeepSeek
                } else {
                    provider
                },
                case["model"].as_str().unwrap(),
                case["endpoint"].as_str().unwrap(),
            );
            let actual = json!({"profile_id":result.profile_id,"model_family":result.model_family,
                "mapping":result.profile.quality_mapping.iter().map(|effort|effort.wire_value()).collect::<Vec<_>>(),
                "official":result.official,"plain":result.plain_reasoning_replay,"disabled":result.profile.supports_disabled_thinking,
                "summary":result.profile.auto_summary,"replay":result.profile.encrypted_reasoning,
                "background":result.profile.background_sequence_resume,"namespace":result.profile.prompt_cache_namespace,
                "strict":result.profile.strict_tool_schemas,"search":result.profile.tool_search});
            assert_eq!(actual, case["expected"], "{}", case["name"]);
        }
    }
    #[test]
    fn original_kotlin_cache_digest_fixtures_use_kiyori_prefix_and_exact_anchor() {
        for case in fixtures()["cache_key_cases"].as_array().unwrap() {
            let result = prompt_cache::key(
                case["messages"].as_array().unwrap(),
                case.get("tools").filter(|value| !value.is_null()),
                case["namespace"].as_str().unwrap(),
                case["model"].as_str().unwrap(),
                case["enabled"].as_bool().unwrap(),
            )
            .unwrap();
            assert_eq!(json!(result), case["expected"], "{}", case["name"]);
        }
    }
    #[test]
    fn original_kotlin_pipeline_fixtures_preserve_compilation_order_and_wire() {
        for case in fixtures()["pipeline_cases"].as_array().unwrap() {
            let provider = identity(case["generic"].as_bool().unwrap());
            let result = compile(
                &case["source"].to_string(),
                RequestConfiguration {
                    provider,
                    provider_identity: if case["deepseek"].as_bool().unwrap() {
                        ProviderIdentity::DeepSeek
                    } else {
                        provider
                    },
                    model: case["model"].as_str().unwrap().into(),
                    endpoint: case["endpoint"].as_str().unwrap().into(),
                    enable_thinking: case["thinking"].as_bool().unwrap(),
                    thinking_quality_level: case["quality"].as_u64().unwrap() as u8,
                    stream: case["stream"].as_bool().unwrap(),
                    tool_call_enabled: case["tools_enabled"].as_bool().unwrap(),
                },
            );
            if let Some(error) = case["error"].as_str() {
                assert_eq!(result.err().unwrap().to_string(), error, "{}", case["name"]);
            } else {
                let result = result.unwrap();
                if let Some(deferred) = case["deferred_count"].as_u64() {
                    assert_eq!(
                        result.deferred_function_count, deferred as usize,
                        "{}",
                        case["name"]
                    );
                    assert_eq!(
                        result.tool_search_added,
                        case["search_added"].as_bool().unwrap(),
                        "{}",
                        case["name"]
                    );
                }
                assert_eq!(
                    serde_json::from_str::<Value>(&result.request_json).unwrap(),
                    case["expected"],
                    "{}",
                    case["name"]
                );
            }
        }
    }

    #[test]
    fn configuration_conflicts_and_bad_intent_are_rejected_before_submission() {
        let config = || RequestConfiguration {
            provider: ProviderIdentity::OpenAi,
            provider_identity: ProviderIdentity::OpenAi,
            model: "gpt-5.6".into(),
            endpoint: "https://api.openai.com/v1/responses".into(),
            enable_thinking: true,
            thinking_quality_level: 3,
            stream: true,
            tool_call_enabled: true,
        };
        for source in [
            r#"{"model":"gpt-4.1","messages":[]}"#,
            r#"{"stream":false,"messages":[]}"#,
            r#"{"stream":"true","messages":[]}"#,
            r#"{"model":null,"messages":[]}"#,
            r#"{"tools":[null],"messages":[]}"#,
        ] {
            assert_eq!(
                compile(source, config()).err().unwrap().to_string(),
                "RESPONSES_REQUEST_INVALID_FIELD"
            );
        }
        for quality in [0, 6, 255] {
            let mut config = config();
            config.thinking_quality_level = quality;
            assert_eq!(
                compile(r#"{"messages":[]}"#, config)
                    .err()
                    .unwrap()
                    .to_string(),
                "MODEL_REQUEST_INVALID_QUALITY"
            );
        }
        let absent = compile(
            r#"{"messages":[{"role":"system","content":"stable"}]}"#,
            config(),
        )
        .unwrap();
        let null = compile(
            r#"{"messages":[{"role":"system","content":"stable"}],"tools":null}"#,
            config(),
        )
        .unwrap();
        let absent: Value = serde_json::from_str(&absent.request_json).unwrap();
        let null: Value = serde_json::from_str(&null.request_json).unwrap();
        assert_eq!(absent["prompt_cache_key"], null["prompt_cache_key"]);
    }
}
