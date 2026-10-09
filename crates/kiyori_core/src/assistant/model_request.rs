//! 模型请求意图编译。能力来源由现有配置 owner 提供，不在这里猜测模型或升级兼容端点。
use std::fmt;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ReasoningEffort {
    None,
    Low,
    Medium,
    High,
    XHigh,
    Max,
}

impl ReasoningEffort {
    pub fn wire_value(self) -> &'static str {
        match self {
            Self::None => "none",
            Self::Low => "low",
            Self::Medium => "medium",
            Self::High => "high",
            Self::XHigh => "xhigh",
            Self::Max => "max",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ReasoningWireFormat {
    None,
    ChatCompletions,
    Responses,
}

/// 只携带编译需要的既有 profile 事实；不存储、不发现端点、不包含凭据。
pub struct ModelRequestProfile {
    pub reasoning_wire_format: ReasoningWireFormat,
    pub supported_efforts: Vec<ReasoningEffort>,
    pub quality_mapping: Vec<ReasoningEffort>,
    pub supports_disabled_thinking: bool,
    pub auto_summary: bool,
    pub encrypted_reasoning: bool,
    pub background_sequence_resume: bool,
    pub prompt_cache_namespace: Option<String>,
    pub strict_tool_schemas: bool,
    pub tool_search: bool,
}

pub struct UserExecutionIntent {
    pub enable_thinking: bool,
    pub thinking_quality_level: u8,
}

#[derive(Debug, PartialEq, Eq)]
pub struct CompiledModelRequest {
    pub reasoning_effort: Option<ReasoningEffort>,
    pub reasoning_summary_enabled: bool,
    pub encrypted_reasoning_enabled: bool,
    pub background: bool,
    pub store: Option<bool>,
    pub prompt_cache_namespace: Option<String>,
    pub strict_tool_schemas: bool,
    pub tool_search_enabled: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ModelRequestError {
    InvalidProfile,
    InvalidQuality,
    ThinkingRequired,
}
impl fmt::Display for ModelRequestError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        out.write_str(match self {
            Self::InvalidProfile => "MODEL_REQUEST_INVALID_PROFILE",
            Self::InvalidQuality => "MODEL_REQUEST_INVALID_QUALITY",
            Self::ThinkingRequired => "MODEL_REQUEST_THINKING_REQUIRED",
        })
    }
}
impl std::error::Error for ModelRequestError {}

pub fn compile(
    profile: &ModelRequestProfile,
    intent: &UserExecutionIntent,
) -> Result<CompiledModelRequest, ModelRequestError> {
    if !(1..=5).contains(&intent.thinking_quality_level) {
        return Err(ModelRequestError::InvalidQuality);
    }
    if (profile.reasoning_wire_format == ReasoningWireFormat::None
        && !profile.supported_efforts.is_empty())
        || (!profile.supported_efforts.is_empty() && profile.quality_mapping.len() != 5)
        || profile
            .quality_mapping
            .iter()
            .any(|effort| !profile.supported_efforts.contains(effort))
        || ((profile.auto_summary || profile.encrypted_reasoning)
            && profile.reasoning_wire_format != ReasoningWireFormat::Responses)
        || profile
            .prompt_cache_namespace
            .as_ref()
            .is_some_and(|namespace| namespace.trim().is_empty())
    {
        return Err(ModelRequestError::InvalidProfile);
    }
    let reasoning_effort = if profile.reasoning_wire_format == ReasoningWireFormat::None
        || profile.supported_efforts.is_empty()
    {
        None
    } else if !intent.enable_thinking {
        if !profile.supports_disabled_thinking {
            return Err(ModelRequestError::ThinkingRequired);
        }
        Some(ReasoningEffort::None)
    } else {
        Some(profile.quality_mapping[usize::from(intent.thinking_quality_level) - 1])
    };
    Ok(CompiledModelRequest {
        reasoning_effort,
        reasoning_summary_enabled: intent.enable_thinking
            && reasoning_effort.is_some()
            && profile.auto_summary,
        encrypted_reasoning_enabled: intent.enable_thinking
            && reasoning_effort.is_some_and(|value| value != ReasoningEffort::None)
            && profile.encrypted_reasoning,
        background: profile.background_sequence_resume,
        store: profile.background_sequence_resume.then_some(false),
        prompt_cache_namespace: profile.prompt_cache_namespace.clone(),
        strict_tool_schemas: profile.strict_tool_schemas,
        tool_search_enabled: profile.tool_search,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    fn profile() -> ModelRequestProfile {
        ModelRequestProfile {
            reasoning_wire_format: ReasoningWireFormat::Responses,
            supported_efforts: vec![
                ReasoningEffort::Low,
                ReasoningEffort::Medium,
                ReasoningEffort::High,
                ReasoningEffort::XHigh,
                ReasoningEffort::Max,
            ],
            quality_mapping: vec![
                ReasoningEffort::Low,
                ReasoningEffort::Medium,
                ReasoningEffort::High,
                ReasoningEffort::XHigh,
                ReasoningEffort::Max,
            ],
            supports_disabled_thinking: false,
            auto_summary: true,
            encrypted_reasoning: true,
            background_sequence_resume: true,
            prompt_cache_namespace: Some("kiyori-test".into()),
            strict_tool_schemas: true,
            tool_search: true,
        }
    }

    #[test]
    fn shared_kotlin_intent_matrix_preserves_quality_and_disabled_thinking_contract() {
        let fixtures: serde_json::Value = serde_json::from_str(include_str!(
            "../../../../tools/cross_platform/test/responses_request_parity.json"
        ))
        .unwrap();
        let parse = |value: &str| match value {
            "none" => ReasoningEffort::None,
            "low" => ReasoningEffort::Low,
            "medium" => ReasoningEffort::Medium,
            "high" => ReasoningEffort::High,
            "xhigh" => ReasoningEffort::XHigh,
            "max" => ReasoningEffort::Max,
            _ => panic!("fixture effort"),
        };
        for case in fixtures["model_intent_cases"].as_array().unwrap() {
            let mut p = profile();
            p.quality_mapping = case["mapping"]
                .as_array()
                .unwrap()
                .iter()
                .map(|value| parse(value.as_str().unwrap()))
                .collect();
            p.supported_efforts = p.quality_mapping.clone();
            p.supports_disabled_thinking = case["disabled_allowed"].as_bool().unwrap();
            let result = compile(
                &p,
                &UserExecutionIntent {
                    enable_thinking: case["enabled"].as_bool().unwrap(),
                    thinking_quality_level: case["quality"].as_u64().unwrap() as u8,
                },
            );
            if case["error"].as_bool().unwrap() {
                assert_eq!(result, Err(ModelRequestError::ThinkingRequired));
            } else {
                let result = result.unwrap();
                assert_eq!(
                    result.reasoning_effort.map(ReasoningEffort::wire_value),
                    case["effort"].as_str()
                );
                assert_eq!(
                    result.reasoning_summary_enabled,
                    case["summary"].as_bool().unwrap()
                );
                assert_eq!(
                    result.encrypted_reasoning_enabled,
                    case["encrypted"].as_bool().unwrap()
                );
            }
        }
        assert_eq!(fixtures["model_intent_cases"].as_array().unwrap().len(), 60);
    }

    #[test]
    fn explicit_intent_preserves_every_level_and_disallowed_disable_is_visible() {
        let p = profile();
        for (index, wire) in ["low", "medium", "high", "xhigh", "max"].iter().enumerate() {
            let result = compile(
                &p,
                &UserExecutionIntent {
                    enable_thinking: true,
                    thinking_quality_level: index as u8 + 1,
                },
            )
            .unwrap();
            assert_eq!(result.reasoning_effort.unwrap().wire_value(), *wire);
            assert!(result.reasoning_summary_enabled && result.encrypted_reasoning_enabled);
            assert!(result.background && result.tool_search_enabled && result.strict_tool_schemas);
            assert_eq!(result.store, Some(false));
        }
        assert_eq!(
            compile(
                &p,
                &UserExecutionIntent {
                    enable_thinking: false,
                    thinking_quality_level: 3
                }
            ),
            Err(ModelRequestError::ThinkingRequired)
        );
    }

    #[test]
    fn disabled_thinking_never_replays_encrypted_content_and_no_capability_is_invented() {
        let mut p = profile();
        p.supports_disabled_thinking = true;
        p.background_sequence_resume = false;
        p.prompt_cache_namespace = None;
        p.tool_search = false;
        let result = compile(
            &p,
            &UserExecutionIntent {
                enable_thinking: false,
                thinking_quality_level: 5,
            },
        )
        .unwrap();
        assert_eq!(result.reasoning_effort, Some(ReasoningEffort::None));
        assert!(
            !result.reasoning_summary_enabled
                && !result.encrypted_reasoning_enabled
                && !result.background
                && !result.tool_search_enabled
        );
        assert_eq!(result.store, None);
        assert_eq!(result.prompt_cache_namespace, None);
        p.supported_efforts.clear();
        p.quality_mapping.clear();
        let result = compile(
            &p,
            &UserExecutionIntent {
                enable_thinking: true,
                thinking_quality_level: 1,
            },
        )
        .unwrap();
        assert_eq!(result.reasoning_effort, None);
        assert!(!result.reasoning_summary_enabled && !result.encrypted_reasoning_enabled);
    }

    #[test]
    fn invalid_quality_mapping_and_wire_capabilities_do_not_get_silent_defaults() {
        for quality in [0, 6, 255] {
            assert_eq!(
                compile(
                    &profile(),
                    &UserExecutionIntent {
                        enable_thinking: true,
                        thinking_quality_level: quality
                    }
                ),
                Err(ModelRequestError::InvalidQuality)
            );
        }
        let intent = UserExecutionIntent {
            enable_thinking: true,
            thinking_quality_level: 3,
        };
        let mut p = profile();
        p.quality_mapping.pop();
        assert_eq!(compile(&p, &intent), Err(ModelRequestError::InvalidProfile));
        let mut p = profile();
        p.reasoning_wire_format = ReasoningWireFormat::ChatCompletions;
        assert_eq!(compile(&p, &intent), Err(ModelRequestError::InvalidProfile));
        let mut p = profile();
        p.prompt_cache_namespace = Some(" ".into());
        assert_eq!(compile(&p, &intent), Err(ModelRequestError::InvalidProfile));
    }
}
