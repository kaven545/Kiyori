//! 统一 Responses 请求编译链；只转换调用者提供的参数和历史，不持有 HTTP、凭据或数据。
use super::{
    chatgpt_plan::{self, AccessProfile},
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
    pub session_cache_key: Option<String>,
    pub disable_encrypted_reasoning: bool,
    pub access_profile: AccessProfile,
}

impl RequestConfiguration {
    /// JNI 的配置只接受明确合同和用户意图；缺字段/错类型不得补默认值或提升端点权限。
    pub fn from_json(source: &str) -> Result<Self, responses_request::RequestCompileError> {
        use responses_request::RequestCompileError as E;
        if source.len() > 64 * 1024 {
            return Err(E::Limit);
        }
        let value: Value = serde_json::from_str(source).map_err(|_| E::InvalidField)?;
        let text = |key| {
            value
                .get(key)
                .and_then(Value::as_str)
                .map(str::to_owned)
                .ok_or(E::InvalidField)
        };
        let flag = |key| {
            value
                .get(key)
                .and_then(Value::as_bool)
                .ok_or(E::InvalidField)
        };
        let session_cache_key = match value.get("sessionCacheKey") {
            None | Some(Value::Null) => None,
            Some(Value::String(text)) => {
                let trimmed = text.trim();
                if trimmed.len() > 1024 {
                    return Err(E::InvalidField);
                }
                (!trimmed.is_empty()).then(|| trimmed.to_owned())
            }
            _ => return Err(E::InvalidField),
        };
        let disable_encrypted_reasoning = match value.get("disableEncryptedReasoning") {
            None | Some(Value::Null) => false,
            Some(Value::Bool(disabled)) => *disabled,
            _ => return Err(E::InvalidField),
        };
        let access_profile = AccessProfile::from_json_field(value.get("accessProfile"))?;
        let provider = match value.get("providerContract").and_then(Value::as_str) {
            Some("openai") => ProviderIdentity::OpenAi,
            Some("compatible") => ProviderIdentity::OpenAiCompatible,
            _ => return Err(E::InvalidField),
        };
        Ok(Self {
            provider,
            provider_identity: if flag("deepseekIdentity")? {
                ProviderIdentity::DeepSeek
            } else {
                provider
            },
            model: text("model")?,
            endpoint: text("endpoint")?,
            enable_thinking: flag("enableThinking")?,
            thinking_quality_level: value
                .get("thinkingQualityLevel")
                .and_then(Value::as_u64)
                .and_then(|level| u8::try_from(level).ok())
                .ok_or(E::InvalidField)?,
            stream: flag("stream")?,
            tool_call_enabled: flag("toolCallEnabled")?,
            session_cache_key,
            disable_encrypted_reasoning,
            access_profile,
        })
    }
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
    let mut profile = model_profile::resolve(
        ModelProtocol::Responses,
        config.provider,
        config.provider_identity,
        &config.model,
        &config.endpoint,
    );
    if config.access_profile == AccessProfile::ChatGptPlan {
        chatgpt_plan::validate_target_eligibility(config.provider, &profile, config.stream)?;
        chatgpt_plan::restrict_profile(&mut profile);
    }
    if config.disable_encrypted_reasoning {
        profile.profile.encrypted_reasoning = false;
    }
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
    if (!config.enable_thinking || config.disable_encrypted_reasoning)
        && let Some(messages) = source.get_mut("messages").and_then(Value::as_array_mut)
    {
        for message in messages {
            match message.get_mut("content") {
                Some(Value::String(content)) => responses_request::strip_metadata_in_place(content),
                Some(Value::Array(parts)) => {
                    for part in parts {
                        if let Some(Value::String(content)) = part.get_mut("text") {
                            responses_request::strip_metadata_in_place(content);
                        }
                    }
                }
                _ => {}
            }
        }
    }
    // 缓存只需要开头连续的 system/developer anchors；不克隆包含图片与工具输出的整段历史。
    let cache_messages =
        if compiled.prompt_cache_namespace.is_some() && source.get("prompt_cache_key").is_none() {
            Some(prompt_cache::message_anchors(
                source
                    .get("messages")
                    .and_then(Value::as_array)
                    .map(Vec::as_slice)
                    .unwrap_or_default(),
            )?)
        } else {
            None
        };
    // 同一 Value 依次接管历史、工具、feature 和 prefix；不跨语言往返中间 JSON。
    let mut request = responses_request::compile_value(source, profile.plain_reasoning_replay)?;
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
    if let Some(namespace) = compiled.prompt_cache_namespace.as_ref()
        && request.get("prompt_cache_key").is_none()
        && let Some(anchors) = cache_messages.as_ref()
    {
        // 原 owner 从实际 Chat 历史取得 anchor，不能从转换后的角色推导不同摘要。
        if let Some(key) = prompt_cache::key_from_anchors(
            anchors,
            request.get("tools").filter(|tools| !tools.is_null()),
            namespace,
            &config.model,
            config.tool_call_enabled,
            config.session_cache_key.as_deref(),
        )? {
            request["prompt_cache_key"] = json!(key);
        }
    }
    responses_features::apply(
        &mut request,
        &compiled,
        config.stream,
        profile.constrained_sampling,
        profile.official,
    )?;
    prompt_cache::mark_stable_prefix(
        &mut request,
        profile.official
            && (profile.model_family == "gpt-5.6" || profile.constrained_sampling),
    )?;
    if config.enable_thinking
        && request.get("max_output_tokens").is_none()
        && request.get("max_completion_tokens").is_none()
        && let Some(limit) = model_profile::deepseek_output_limit(&config.model)
    {
        request["max_output_tokens"] = json!(limit);
    }
    if config.access_profile == AccessProfile::ChatGptPlan {
        chatgpt_plan::enforce_wire_contract(&mut request)?;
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

    #[test]
    fn host_configuration_is_strict_and_cannot_grant_official_authority() {
        let valid = json!({"providerContract":"compatible", "deepseekIdentity":false,
            "model":"gpt-6.1-sol", "endpoint":"https://api.openai.com/v1/responses",
            "enableThinking":true, "thinkingQualityLevel":5, "stream":true, "toolCallEnabled":false});
        for key in [
            "providerContract",
            "deepseekIdentity",
            "model",
            "endpoint",
            "enableThinking",
            "thinkingQualityLevel",
            "stream",
            "toolCallEnabled",
        ] {
            let mut missing = valid.clone();
            missing.as_object_mut().unwrap().remove(key);
            assert!(
                RequestConfiguration::from_json(&missing.to_string()).is_err(),
                "{key}"
            );
            let mut null = valid.clone();
            null[key] = Value::Null;
            assert!(
                RequestConfiguration::from_json(&null.to_string()).is_err(),
                "{key}"
            );
        }
        for quality in [json!(-1), json!(1.5), json!(256), json!("5"), json!(true)] {
            let mut invalid = valid.clone();
            invalid["thinkingQualityLevel"] = quality;
            assert!(RequestConfiguration::from_json(&invalid.to_string()).is_err());
        }
        let config = RequestConfiguration::from_json(&valid.to_string()).unwrap();
        let compiled = compile(r#"{"messages":[],"temperature":1}"#, config).unwrap();
        assert!(!compiled.profile.official);
        let wire: Value = serde_json::from_str(&compiled.request_json).unwrap();
        assert_eq!(wire["reasoning"]["effort"], "max");
        assert_eq!(wire["include"], json!(["reasoning.encrypted_content"]));
        for key in ["temperature", "background", "store", "prompt_cache_options"] {
            assert!(wire.get(key).is_none(), "{key}");
        }
        let mut opt_out = valid.clone();
        opt_out["disableEncryptedReasoning"] = json!(true);
        let opted = compile(
            r#"{"messages":[],"temperature":1}"#,
            RequestConfiguration::from_json(&opt_out.to_string()).unwrap(),
        )
        .unwrap();
        let opted_wire: Value = serde_json::from_str(&opted.request_json).unwrap();
        assert!(opted_wire.get("include").is_none());
        assert!(RequestConfiguration::from_json(&" ".repeat(64 * 1024 + 1)).is_err());
    }

    fn fixtures() -> Value {
        serde_json::from_str(include_str!(
            "../../../../tools/android/test/responses_compiler_parity.json"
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
            let actual = result.to_json();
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
                    session_cache_key: None,
                    disable_encrypted_reasoning: false,
                    access_profile: AccessProfile::Standard,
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
            session_cache_key: None,
            disable_encrypted_reasoning: false,
            access_profile: AccessProfile::Standard,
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

    #[test]
    fn consuming_history_keeps_user_only_cache_group_and_ignores_large_dynamic_content() {
        let config = || RequestConfiguration {
            provider: ProviderIdentity::OpenAi,
            provider_identity: ProviderIdentity::OpenAi,
            model: "gpt-6.1-sol".into(),
            endpoint: "https://api.openai.com/v1/responses".into(),
            enable_thinking: true,
            thinking_quality_level: 5,
            stream: true,
            tool_call_enabled: false,
            session_cache_key: None,
            disable_encrypted_reasoning: false,
            access_profile: AccessProfile::Standard,
        };
        let source = json!({"messages":[{"role":"user","content":"dynamic"}]});
        let first: Value =
            serde_json::from_str(&compile(&source.to_string(), config()).unwrap().request_json)
                .unwrap();
        assert!(
            first["prompt_cache_key"]
                .as_str()
                .is_some_and(|key| key.starts_with("kiyori_resp_"))
        );
        let large = json!({"messages":[{"role":"user","content":"x".repeat(1024 * 1024)}]});
        let next: Value =
            serde_json::from_str(&compile(&large.to_string(), config()).unwrap().request_json)
                .unwrap();
        assert_eq!(first["prompt_cache_key"], next["prompt_cache_key"]);
        assert_eq!(
            next["input"][0]["content"].as_str().unwrap().len(),
            1024 * 1024
        );
        let empty: Value = serde_json::from_str(
            &compile(r#"{"messages":[]}"#, config())
                .unwrap()
                .request_json,
        )
        .unwrap();
        assert!(empty.get("prompt_cache_key").is_none());
    }

    #[test]
    fn chatgpt_plan_profile_enforces_official_endpoint_store_false_and_strips_disallowed_fields() {
        let plan_cfg = |endpoint: &str, provider: ProviderIdentity, stream: bool| RequestConfiguration {
            provider,
            provider_identity: provider,
            model: "gpt-5.6".into(),
            endpoint: endpoint.into(),
            enable_thinking: true,
            thinking_quality_level: 3,
            stream,
            tool_call_enabled: false,
            session_cache_key: Some("chat-1".into()),
            disable_encrypted_reasoning: false,
            access_profile: AccessProfile::ChatGptPlan,
        };
        let source = json!({
            "temperature": 0.8,
            "top_p": 0.9,
            "max_output_tokens": 2048,
            "metadata": {"trace": "no"},
            "messages": [
                {"role": "system", "content": "Answer concisely."},
                {"role": "user", "content": "7 + 5"}
            ]
        })
        .to_string();
        // Compatible or non-official endpoints must be rejected for ChatGPT Plan.
        assert!(compile(&source, plan_cfg("https://relay.example.com/v1/responses", ProviderIdentity::OpenAi, true)).is_err());
        assert!(compile(&source, plan_cfg("https://api.openai.com/v1/responses", ProviderIdentity::OpenAiCompatible, true)).is_err());
        assert!(compile(&source, plan_cfg("https://api.openai.com/v1/responses", ProviderIdentity::OpenAi, false)).is_err());

        let compiled = compile(
            &source,
            plan_cfg("https://api.openai.com/v1/responses", ProviderIdentity::OpenAi, true),
        )
        .unwrap();
        let wire: Value = serde_json::from_str(&compiled.request_json).unwrap();
        assert_eq!(wire["stream"], json!(true));
        assert_eq!(wire["store"], json!(false));
        assert!(!compiled.tool_search_added);
        for forbidden in ["background", "temperature", "top_p", "max_output_tokens", "metadata", "prompt_cache_options"] {
            assert!(wire.get(forbidden).is_none(), "forbidden field present: {forbidden}");
        }
    }
}
