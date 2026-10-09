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
    pub profile: ModelRequestProfile,
}

static URL: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^([A-Za-z][A-Za-z0-9+.-]*)://([^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$")
        .expect("URL structure")
});
static DEEPSEEK: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^deepseek-(?:v4(?:\.1)?-)?(?:flash|pro)(?:-\d{4}(?:-\d{2}-\d{2})?)?$")
        .expect("DeepSeek model")
});
static ASTRA: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"^gpt-6-astra(?:-\d{4}-\d{2}-\d{2})?$").expect("Astra model"));
static NON_REASONING: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^gpt-(?:4(?:\.1|o)?|3\.5)(?:-|$).*$").expect("non reasoning model")
});
static FOUR_LEVEL: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"^gpt-5\.[45](?:-\d{4}-\d{2}-\d{2})?$").expect("four level model")
});

/// 沿用原端点补全规则；# 是显式关闭自动补全标记，不改变 protocol/host。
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
    let path = parsed[3].strip_suffix('/').unwrap_or(&parsed[3]);
    let base = trimmed.strip_suffix('/').unwrap_or(trimmed);
    let suffix = match protocol {
        ModelProtocol::Responses => "responses",
        ModelProtocol::ChatCompletions => "chat/completions",
    };
    if path.is_empty() {
        format!("{base}/v1/{suffix}")
    } else if path.to_ascii_lowercase().ends_with("/v1") {
        format!("{base}/{suffix}")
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
    let deepseek = responses
        && (provider_identity == ProviderIdentity::DeepSeek
            || matches!(short, "deepseek-chat" | "deepseek-reasoner")
            || DEEPSEEK.is_match(short));
    let astra = ASTRA.is_match(&normalized);
    let five = (normalized.starts_with("gpt-5.6") || astra) && !deepseek;
    let four = FOUR_LEVEL.is_match(&normalized);
    let family = if five {
        if astra { "gpt-6-astra" } else { "gpt-5.6" }
    } else if normalized.is_empty() {
        if deepseek {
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
    let mapping = if deepseek {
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
    let cache = responses && !deepseek && (five || official);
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
        profile_id: if deepseek {
            "deepseek-responses-at-most-once-v2".into()
        } else if five {
            format!("{contract}-{family}-{tier}-v2")
        } else {
            format!("{contract}-passthrough-v2")
        },
        model_family: family.into(),
        official,
        plain_reasoning_replay: deepseek,
        profile: ModelRequestProfile {
            reasoning_wire_format: if responses {
                ReasoningWireFormat::Responses
            } else {
                ReasoningWireFormat::ChatCompletions
            },
            supported_efforts: mapping.clone(),
            quality_mapping: mapping,
            supports_disabled_thinking: !astra || deepseek,
            auto_summary: responses && !deepseek && (five || four),
            encrypted_reasoning: responses && official && five,
            background_sequence_resume: responses && official && five,
            prompt_cache_namespace: namespace,
            strict_tool_schemas: official && five,
            tool_search: responses && official && five,
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;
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
}
