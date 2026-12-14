//! 既有模型目录的纯 profile resolver。只判断能力，不完成请求、联网或持有配置。
use super::model_request::{ModelRequestProfile, ReasoningEffort as E, ReasoningWireFormat};
use regex::Regex;
use std::sync::LazyLock;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ModelProtocol {
    ChatCompletions,
    Responses,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ProviderIdentity {
    OpenAi,
    OpenAiCompatible,
    DeepSeek,
    Other,
}

pub struct ResolvedModelProfile {
    pub profile_id: String,
    pub model_family: String,
    pub official: bool,
    pub plain_reasoning_replay: bool,
    pub constrained_sampling: bool,
    pub profile: ModelRequestProfile,
}

impl ResolvedModelProfile {
    pub fn to_json(&self) -> serde_json::Value {
        serde_json::json!({
            "profile_id": self.profile_id, "model_family": self.model_family,
            "official": self.official, "plain": self.plain_reasoning_replay,
            "constrained": self.constrained_sampling,
            "mapping": self.profile.quality_mapping.iter().map(|effort| effort.wire_value()).collect::<Vec<_>>(),
            "disabled": self.profile.supports_disabled_thinking, "summary": self.profile.auto_summary,
            "replay": self.profile.encrypted_reasoning, "background": self.profile.background_sequence_resume,
            "namespace": self.profile.prompt_cache_namespace, "strict": self.profile.strict_tool_schemas,
            "search": self.profile.tool_search,
        })
    }
}

/// 宿主只提供配置事实；Android profile/UI/路由和统一编译器共用同一个 resolver。
pub fn resolve_responses_json(source: &str) -> Result<String, &'static str> {
    use serde_json::Value;
    if source.len() > 64 * 1024 {
        return Err("MODEL_REQUEST_INVALID_PROFILE");
    }
    let value: Value = serde_json::from_str(source).map_err(|_| "MODEL_REQUEST_INVALID_PROFILE")?;
    let text = |key| {
        value
            .get(key)
            .and_then(Value::as_str)
            .ok_or("MODEL_REQUEST_INVALID_PROFILE")
    };
    let protocol = match value.get("protocol") {
        None | Some(Value::Null) => ModelProtocol::Responses,
        Some(Value::String(protocol)) => match protocol.as_str() {
            "responses" => ModelProtocol::Responses,
            "chat" => ModelProtocol::ChatCompletions,
            _ => return Err("MODEL_REQUEST_INVALID_PROFILE"),
        },
        _ => return Err("MODEL_REQUEST_INVALID_PROFILE"),
    };
    let provider = match text("providerContract")? {
        "openai" => ProviderIdentity::OpenAi,
        "compatible" => ProviderIdentity::OpenAiCompatible,
        _ => return Err("MODEL_REQUEST_INVALID_PROFILE"),
    };
    let deepseek = value
        .get("deepseekIdentity")
        .and_then(Value::as_bool)
        .ok_or("MODEL_REQUEST_INVALID_PROFILE")?;
    let model = text("model")?;
    let endpoint = text("endpoint")?;
    if model.len() > 4096 || endpoint.len() > 16384 {
        return Err("MODEL_REQUEST_INVALID_PROFILE");
    }
    Ok(resolve(
        protocol,
        provider,
        if deepseek {
            ProviderIdentity::DeepSeek
        } else {
            provider
        },
        model,
        endpoint,
    )
    .to_json()
    .to_string())
}

static URL: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^([A-Za-z][A-Za-z0-9+.-]*)://([^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$")
        .expect("URL structure")
});
static DEEPSEEK: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^deepseek-(?:v4(?:\.1)?-)?(?:flash|pro)(?:-[0-9]{4}(?:-[0-9]{2}-[0-9]{2})?)?$")
        .expect("DeepSeek model")
});
static GPT6_CONSTRAINED: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^gpt-6(?:\.[123])?(?:-(?:astra|sol|terra))?(?:-[0-9]{4}-[0-9]{2}-[0-9]{2})?$")
        .expect("GPT-6 constrained model")
});
static DATE_SUFFIX: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"-[0-9]{4}-[0-9]{2}-[0-9]{2}$").expect("date suffix")
});
static NON_REASONING: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^gpt-(?:4(?:\.1|o)?|3\.5)(?:-|$).*$").expect("non reasoning model")
});
static FOUR_LEVEL: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^gpt-5\.[45](?:-[0-9]{4}-[0-9]{2}-[0-9]{2})?$").expect("four level model")
});

pub fn is_gpt6_constrained_family(family: &str) -> bool {
    GPT6_CONSTRAINED.is_match(family.trim().to_ascii_lowercase().as_str())
}

/// 沿用原端点补全规则；# 是显式关闭自动补全标记，不改变 protocol/host。
/// 只在 path 上追加后缀，query 与 fragment 原样保留在其后，避免把 `?api-version=...`
/// 或 `#fragment` 拼进路径；与 Android `EndpointCompleter` 使用同一规则。
pub fn complete_endpoint(endpoint: &str, protocol: ModelProtocol) -> String {
    let trimmed = endpoint.trim();
    if let Some(value) = trimmed.strip_suffix('#') {
        return value.to_owned();
    }
    let Some(parsed) = URL.captures(trimmed) else {
        return endpoint.to_owned();
    };
    if !matches!(parsed[1].to_ascii_lowercase().as_str(), "https" | "http") {
        return endpoint.to_owned();
    }
    let scheme = &parsed[1];
    let authority = &parsed[2];
    let path = parsed[3].strip_suffix('/').unwrap_or(&parsed[3]);
    let query = parsed.get(4).map_or("", |value| value.as_str());
    let fragment = parsed.get(5).map_or("", |value| value.as_str());
    let suffix = match protocol {
        ModelProtocol::Responses => "responses",
        ModelProtocol::ChatCompletions => "chat/completions",
    };
    if path.is_empty() {
        format!("{scheme}://{authority}/v1/{suffix}{query}{fragment}")
    } else if path.to_ascii_lowercase().ends_with("/v1") {
        format!("{scheme}://{authority}{path}/{suffix}{query}{fragment}")
    } else {
        endpoint.to_owned()
    }
}

/// 与原 URI 契约核对原 authority 和 path，不能借 URL 库的 dot-segment/host 规范化授予能力。
pub fn official_endpoint(endpoint: &str, protocol: ModelProtocol) -> bool {
    let completed = complete_endpoint(endpoint, protocol);
    let Some(parsed) = URL.captures(&completed) else {
        return false;
    };
    if !parsed[1].eq_ignore_ascii_case("https")
        || parsed.get(4).is_some()
        || parsed.get(5).is_some()
    {
        return false;
    }
    let authority = &parsed[2];
    let (host, port) = authority
        .split_once(':')
        .map_or((authority, None), |(host, port)| (host, Some(port)));
    if !host.eq_ignore_ascii_case("api.openai.com")
        || port.is_some_and(|port| {
            !port.is_empty()
                && (!port.bytes().all(|byte| byte.is_ascii_digit())
                    || port.parse::<u16>().ok() != Some(443))
        })
    {
        return false;
    }
    let Some(path) = decode_uri_path(&parsed[3]) else {
        return false;
    };
    let path = path.strip_suffix('/').unwrap_or(&path);
    let expected = match protocol {
        ModelProtocol::Responses => "/v1/responses",
        ModelProtocol::ChatCompletions => "/v1/chat/completions",
    };
    path.eq_ignore_ascii_case(expected)
}

fn decode_uri_path(path: &str) -> Option<String> {
    if path.chars().any(|c| {
        c.is_whitespace()
            || c.is_control()
            || matches!(
                c,
                '\\' | '[' | ']' | '<' | '>' | '"' | '{' | '}' | '|' | '^' | '`'
            )
    }) {
        return None;
    }
    let bytes = path.as_bytes();
    let mut decoded = Vec::with_capacity(bytes.len());
    let mut index = 0;
    while index < bytes.len() {
        if bytes[index] == b'%' {
            let high = char::from(*bytes.get(index + 1)?).to_digit(16)?;
            let low = char::from(*bytes.get(index + 2)?).to_digit(16)?;
            decoded.push((high * 16 + low) as u8);
            index += 3;
        } else {
            decoded.push(bytes[index]);
            index += 1;
        }
    }
    String::from_utf8(decoded).ok()
}

pub fn deepseek_output_limit(model: &str) -> Option<u32> {
    let model = model.trim().to_lowercase();
    DEEPSEEK
        .is_match(model.rsplit('/').next().unwrap_or(&model))
        .then_some(393216)
}

pub fn resolve(
    protocol: ModelProtocol,
    identity: ProviderIdentity,
    provider_identity: ProviderIdentity,
    model: &str,
    endpoint: &str,
) -> ResolvedModelProfile {
    let normalized = model.trim().to_lowercase();
    let short = normalized.rsplit('/').next().unwrap_or(&normalized);
    let responses = protocol == ModelProtocol::Responses;
    let official = identity == ProviderIdentity::OpenAi && official_endpoint(endpoint, protocol);
    let is_deepseek = provider_identity == ProviderIdentity::DeepSeek
        || matches!(short, "deepseek-chat" | "deepseek-reasoner")
        || DEEPSEEK.is_match(short);
    let deepseek_responses = responses && is_deepseek;
    let gpt6 = GPT6_CONSTRAINED.is_match(&normalized) && !is_deepseek;
    let five = (normalized.starts_with("gpt-5.6") || gpt6) && !is_deepseek;
    let four = FOUR_LEVEL.is_match(&normalized) && !is_deepseek;
    let family_owned: String;
    let family: &str = if five {
        if gpt6 {
            family_owned = DATE_SUFFIX.replace(&normalized, "").into_owned();
            &family_owned
        } else {
            "gpt-5.6"
        }
    } else if normalized.is_empty() {
        if is_deepseek {
            "deepseek"
        } else {
            "openai-compatible"
        }
    } else {
        &normalized
    };
    let tier = match normalized.as_str() {
        "gpt-5.6-sol" => "sol",
        "gpt-5.6-terra" => "terra",
        "gpt-5.6-luna" => "luna",
        _ => "family",
    };
    let contract = if official {
        "openai-official"
    } else if matches!(
        identity,
        ProviderIdentity::OpenAi | ProviderIdentity::OpenAiCompatible
    ) {
        "openai-compatible"
    } else {
        "provider"
    };
    let mapping = if is_deepseek {
        vec![E::Low, E::High, E::Max, E::Max, E::Max]
    } else if five {
        vec![E::Low, E::Medium, E::High, E::XHigh, E::Max]
    } else if NON_REASONING.is_match(&normalized) {
        vec![]
    } else if four {
        vec![E::Low, E::Medium, E::High, E::XHigh, E::XHigh]
    } else {
        vec![E::Low, E::Low, E::Medium, E::High, E::High]
    };
    let cache = responses && !is_deepseek && (five || official);
    let namespace = cache.then(|| {
        if five {
            format!(
                "kiyori:{}:{family}:{tier}:v1",
                if official {
                    "openai"
                } else {
                    "openai-compatible"
                }
            )
        } else {
            "kiyori:openai:responses:v1".to_owned()
        }
    });
    ResolvedModelProfile {
        profile_id: if deepseek_responses {
            "deepseek-responses-at-most-once-v2".into()
        } else if is_deepseek {
            "deepseek-chat-v2".into()
        } else if five {
            format!("{contract}-{family}-{tier}-v2")
        } else {
            format!("{contract}-passthrough-v2")
        },
        model_family: family.into(),
        official,
        plain_reasoning_replay: deepseek_responses,
        constrained_sampling: gpt6,
        profile: ModelRequestProfile {
            reasoning_wire_format: if responses {
                ReasoningWireFormat::Responses
            } else {
                ReasoningWireFormat::ChatCompletions
            },
            supported_efforts: mapping.clone(),
            quality_mapping: mapping,
            supports_disabled_thinking: !gpt6 || is_deepseek,
            auto_summary: responses && !is_deepseek && (five || four),
            // 兼容 Responses 中转（Pipio / Sekiro / AI-Pixel 等）实测均支持 encrypted_content
            // 多轮思维链续接；background/store/breakpoint/tool_search 仍严格限定官方端点。
            encrypted_reasoning: responses && !is_deepseek && five,
            background_sequence_resume: responses && official && five,
            prompt_cache_namespace: namespace,
            strict_tool_schemas: (responses && !is_deepseek && five) || (official && five),
            tool_search: responses && official && five,
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn responses_json_boundary_preserves_golden_profiles_and_rejects_defaults() {
        use serde_json::{Value, json};
        let fixtures: Value = serde_json::from_str(include_str!(
            "../../../../tools/android/test/responses_compiler_parity.json"
        ))
        .unwrap();
        for case in fixtures["profile_cases"].as_array().unwrap() {
            let input = json!({"providerContract": if case["generic"].as_bool().unwrap() {"compatible"} else {"openai"},
                "deepseekIdentity":case["deepseek"],"model":case["model"],"endpoint":case["endpoint"]});
            let result: Value =
                serde_json::from_str(&resolve_responses_json(&input.to_string()).unwrap()).unwrap();
            assert_eq!(result, case["expected"], "{}", case["name"]);
            for key in ["providerContract", "deepseekIdentity", "model", "endpoint"] {
                let mut missing = input.clone();
                missing.as_object_mut().unwrap().remove(key);
                assert!(
                    resolve_responses_json(&missing.to_string()).is_err(),
                    "{key}"
                );
                let mut wrong = input.clone();
                wrong[key] = json!(42);
                assert!(resolve_responses_json(&wrong.to_string()).is_err(), "{key}");
            }
        }
        assert!(resolve_responses_json(&" ".repeat(65537)).is_err());
    }

    #[test]
    fn official_authority_cannot_be_granted_by_normalization_or_compatible_identity() {
        for endpoint in [
            "https://api.openai.com",
            "HTTPS://API.OPENAI.COM:0443/v1/responses/",
            "https://api.openai.com/v1/%72esponses",
            "https://api.openai.com/v1/responses#",
        ] {
            assert!(
                official_endpoint(endpoint, ModelProtocol::Responses),
                "{endpoint}"
            );
        }
        for endpoint in [
            "http://api.openai.com/v1/responses",
            "https://api.openai.com:444/v1/responses",
            "https://user@api.openai.com/v1/responses",
            "https://api.openai.com.evil/v1/responses",
            "https://api.openai.com./v1/responses",
            "https://api.openai.com/x/../v1/responses",
            "https://api.openai.com/v1/responses?",
            "https://api.openai.com/v1/responses#fragment",
            "https://%61pi.openai.com/v1/responses",
            " https://api.openai.com/v1/responses ",
        ] {
            assert!(
                !official_endpoint(endpoint, ModelProtocol::Responses),
                "{endpoint}"
            );
        }
        assert!(
            !resolve(
                ModelProtocol::Responses,
                ProviderIdentity::OpenAiCompatible,
                ProviderIdentity::OpenAiCompatible,
                "gpt-6-astra",
                "https://api.openai.com"
            )
            .official
        );
    }

    #[test]
    fn gpt6_latest_family_and_chat_protocol_resolve_with_orthogonal_capabilities() {
        for model in [
            "gpt-6",
            "gpt-6-sol",
            "gpt-6.1-terra",
            "gpt-6.2-astra",
            "gpt-6.2-sol",
            "gpt-6.3-astra",
            "gpt-6.3-astra-2026-12-01",
        ] {
            let compatible = resolve(
                ModelProtocol::Responses,
                ProviderIdentity::OpenAiCompatible,
                ProviderIdentity::OpenAiCompatible,
                model,
                "https://pipio.io/v1/responses",
            );
            assert!(compatible.constrained_sampling, "{model}");
            assert!(!compatible.profile.supports_disabled_thinking, "{model}");
            assert!(compatible.profile.auto_summary, "{model}");
            assert!(compatible.profile.encrypted_reasoning, "{model}");
            assert!(compatible.profile.strict_tool_schemas, "{model}");
            assert!(!compatible.profile.background_sequence_resume, "{model}");
            assert!(!compatible.profile.tool_search, "{model}");
            assert_eq!(compatible.profile.quality_mapping.len(), 5, "{model}");
        }
        let unverified = resolve(
            ModelProtocol::Responses,
            ProviderIdentity::OpenAiCompatible,
            ProviderIdentity::OpenAiCompatible,
            "gpt-6-astra-unverified",
            "https://pipio.io/v1/responses",
        );
        assert!(!unverified.constrained_sampling);
        assert!(unverified.profile.supports_disabled_thinking);
        assert_eq!(
            resolve_responses_json(
                &serde_json::json!({
                    "protocol": "chat",
                    "providerContract": "compatible",
                    "deepseekIdentity": false,
                    "model": "deepseek-v4.1-flash-1017",
                    "endpoint": "https://sekirocloud.shop/v1/chat/completions"
                })
                .to_string()
            )
            .map(|raw| serde_json::from_str::<serde_json::Value>(&raw).unwrap()["profile_id"]
                .as_str()
                .unwrap()
                .to_owned())
            .unwrap(),
            "deepseek-chat-v2"
        );
    }

    #[test]
    fn endpoint_completion_preserves_query_fragment_and_trailing_slashes() {
        let cases = [
            (
                "https://api.example.com?v=1",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/v1/chat/completions?v=1",
            ),
            (
                "https://api.example.com/?v=1",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/v1/chat/completions?v=1",
            ),
            (
                "https://api.example.com/custom/v1?api-version=2024-02-01",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/custom/v1/chat/completions?api-version=2024-02-01",
            ),
            (
                "https://api.example.com/custom/v1/?api-version=2024-02-01",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/custom/v1/chat/completions?api-version=2024-02-01",
            ),
            (
                "https://api.example.com/v1?api-version=2024-02-01",
                ModelProtocol::Responses,
                "https://api.example.com/v1/responses?api-version=2024-02-01",
            ),
            (
                "https://api.example.com/?api-version=2024-02-01#section",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/v1/chat/completions?api-version=2024-02-01#section",
            ),
            (
                "https://api.example.com/v1#section",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/v1/chat/completions#section",
            ),
            (
                "https://api.example.com/v1#",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/v1",
            ),
            (
                "https://resource.openai.azure.com/openai/deployments/demo/chat/completions?api-version=2024-02-01",
                ModelProtocol::ChatCompletions,
                "https://resource.openai.azure.com/openai/deployments/demo/chat/completions?api-version=2024-02-01",
            ),
            (
                "https://api.example.com/custom/chat?api-version=2024-02-01#frag",
                ModelProtocol::ChatCompletions,
                "https://api.example.com/custom/chat?api-version=2024-02-01#frag",
            ),
            ("file:///v1", ModelProtocol::ChatCompletions, "file:///v1"),
        ];
        for (endpoint, protocol, expected) in cases {
            assert_eq!(
                complete_endpoint(endpoint, protocol),
                expected,
                "{endpoint}"
            );
        }
    }
}
