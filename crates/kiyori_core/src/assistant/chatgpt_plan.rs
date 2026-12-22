//! ChatGPT 套餐 Responses 预览合同约束：只允许 OpenAI 官方端点、强制 stream=true 与 store=false，
//! 并剥离所有禁止字段，防止普通 API 默认参数污染套餐通道。
use super::{
    model_profile::{ProviderIdentity, ResolvedModelProfile},
    responses_request::RequestCompileError,
};
use serde_json::{Value, json};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum AccessProfile {
    #[default]
    Standard,
    ChatGptPlan,
}

impl AccessProfile {
    pub fn from_json_field(raw: Option<&Value>) -> Result<Self, RequestCompileError> {
        match raw {
            None | Some(Value::Null) => Ok(Self::Standard),
            Some(Value::String(text)) => match text.trim() {
                "standard" => Ok(Self::Standard),
                "chatgpt_plan" => Ok(Self::ChatGptPlan),
                _ => Err(RequestCompileError::InvalidField),
            },
            _ => Err(RequestCompileError::InvalidField),
        }
    }
}

const FORBIDDEN_TOP_LEVEL_FIELDS: &[&str] = &[
    "previous_response_id",
    "background",
    "conversation",
    "max_output_tokens",
    "max_completion_tokens",
    "max_tool_calls",
    "metadata",
    "moderation",
    "multi_agent",
    "prompt",
    "prompt_cache_retention",
    "prompt_cache_options",
    "safety_identifier",
    "temperature",
    "top_logprobs",
    "logprobs",
    "top_p",
    "truncation",
    "user",
    "programmatic_tool_calling",
];

const FORBIDDEN_TOOL_TYPES: &[&str] = &[
    "tool_search",
    "mcp",
    "computer_use_preview",
    "image_generation",
    "file_search",
    "code_interpreter",
];

pub fn validate_target_eligibility(
    provider: ProviderIdentity,
    resolved: &ResolvedModelProfile,
    stream: bool,
) -> Result<(), RequestCompileError> {
    if provider != ProviderIdentity::OpenAi || !resolved.official || !stream {
        return Err(RequestCompileError::InvalidField);
    }
    Ok(())
}

/// Applies ChatGPT Plan capability restrictions to a resolved profile prior to feature compilation.
pub fn restrict_profile(resolved: &mut ResolvedModelProfile) {
    resolved.profile.background_sequence_resume = false;
    resolved.profile.tool_search = false;
    resolved.profile.prompt_cache_namespace = None;
}

/// Final serialization gate for `AccessProfile::ChatGptPlan`: enforces `stream=true`, `store=false`,
/// strips all disallowed preview fields, validates `input` array & rejects `role=system` items,
/// and blocks disallowed hosted/search tool types.
pub fn enforce_wire_contract(request: &mut Value) -> Result<(), RequestCompileError> {
    let object = request
        .as_object_mut()
        .ok_or(RequestCompileError::InvalidField)?;

    for key in FORBIDDEN_TOP_LEVEL_FIELDS {
        object.remove(*key);
    }

    object.insert("stream".into(), json!(true));
    object.insert("store".into(), json!(false));

    let input = object
        .get_mut("input")
        .and_then(Value::as_array_mut)
        .ok_or(RequestCompileError::InvalidField)?;

    let mut extracted_system_instructions = Vec::new();
    input.retain(|item| {
        let is_system_msg = item
            .get("role")
            .and_then(Value::as_str)
            .is_some_and(|role| role.eq_ignore_ascii_case("system"));
        if is_system_msg {
            if let Some(text) = extract_item_text(item)
                && !text.trim().is_empty()
            {
                extracted_system_instructions.push(text);
            }
            false
        } else {
            true
        }
    });

    if !extracted_system_instructions.is_empty() {
        let joined = extracted_system_instructions.join("\n\n");
        let existing = object
            .get("instructions")
            .and_then(Value::as_str)
            .map(str::to_owned);
        match existing {
            Some(ref text) if !text.trim().is_empty() => {
                let merged = format!("{text}\n\n{joined}");
                object.insert("instructions".into(), json!(merged));
            }
            _ => {
                object.insert("instructions".into(), json!(joined));
            }
        }
    }

    if let Some(tools) = object.get("tools").filter(|v| !v.is_null()) {
        validate_tools_array_recursive(tools, 0)?;
    }
    if let Some(extra_tools) = object.get("additional_tools").filter(|v| !v.is_null()) {
        validate_tools_array_recursive(extra_tools, 0)?;
    }

    Ok(())
}

fn validate_tools_array_recursive(value: &Value, depth: usize) -> Result<(), RequestCompileError> {
    if depth > 6 {
        return Err(RequestCompileError::InvalidField);
    }
    let tools_arr = value
        .as_array()
        .ok_or(RequestCompileError::InvalidField)?;
    for tool in tools_arr {
        let obj = tool
            .as_object()
            .ok_or(RequestCompileError::InvalidField)?;
        let tool_type = obj
            .get("type")
            .and_then(Value::as_str)
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .ok_or(RequestCompileError::InvalidField)?;
        if FORBIDDEN_TOOL_TYPES.contains(&tool_type) {
            return Err(RequestCompileError::InvalidField);
        }
        if let Some(nested) = obj.get("tools").filter(|v| !v.is_null()) {
            validate_tools_array_recursive(nested, depth + 1)?;
        }
        if let Some(nested_extra) = obj.get("additional_tools").filter(|v| !v.is_null()) {
            validate_tools_array_recursive(nested_extra, depth + 1)?;
        }
    }
    Ok(())
}

fn extract_item_text(item: &Value) -> Option<String> {
    match item.get("content") {
        Some(Value::String(text)) => Some(text.clone()),
        Some(Value::Array(parts)) => {
            let texts: Vec<&str> = parts
                .iter()
                .filter_map(|p| p.get("text").and_then(Value::as_str))
                .collect();
            (!texts.is_empty()).then(|| texts.join("\n"))
        }
        _ => None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_standard_plan_and_rejects_unknown_profile() {
        assert_eq!(AccessProfile::from_json_field(None).unwrap(), AccessProfile::Standard);
        assert_eq!(
            AccessProfile::from_json_field(Some(&json!("standard"))).unwrap(),
            AccessProfile::Standard
        );
        assert_eq!(
            AccessProfile::from_json_field(Some(&json!("chatgpt_plan"))).unwrap(),
            AccessProfile::ChatGptPlan
        );
        assert!(AccessProfile::from_json_field(Some(&json!("enterprise_unknown"))).is_err());
    }

    #[test]
    fn strips_forbidden_fields_sets_store_false_and_hoists_system_messages() {
        let mut req = json!({
            "model": "gpt-5.2",
            "stream": true,
            "background": true,
            "temperature": 0.7,
            "top_p": 0.9,
            "max_output_tokens": 1024,
            "previous_response_id": "resp_123",
            "metadata": {"k": "v"},
            "user": "u_1",
            "input": [
                {"type": "message", "role": "system", "content": [{"type": "input_text", "text": "Be concise."}]},
                {"type": "message", "role": "user", "content": [{"type": "input_text", "text": "7 + 5?"}]}
            ]
        });
        enforce_wire_contract(&mut req).unwrap();
        assert_eq!(req["stream"], json!(true));
        assert_eq!(req["store"], json!(false));
        assert_eq!(req["instructions"], json!("Be concise."));
        for forbidden in ["background", "temperature", "top_p", "max_output_tokens", "previous_response_id", "metadata", "user"] {
            assert!(req.get(forbidden).is_none(), "forbidden key leaked: {forbidden}");
        }
        assert_eq!(req["input"].as_array().unwrap().len(), 1);
    }

    #[test]
    fn rejects_forbidden_hosted_and_tool_search_tools() {
        let mut req = json!({
            "model": "gpt-5.2",
            "input": [{"role": "user", "content": [{"type": "input_text", "text": "hi"}]}],
            "tools": [{"type": "tool_search"}]
        });
        assert!(enforce_wire_contract(&mut req).is_err());
    }
}
