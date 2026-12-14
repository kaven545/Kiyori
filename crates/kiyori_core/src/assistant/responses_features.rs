//! Responses capability 编译后的 wire 接线；official/astra 只能由既有 profile resolver 传入。
use super::model_request::CompiledModelRequest;
use super::responses_request::RequestCompileError;
use serde_json::{Value, json};

/// 旧宿主的 feature-only 入口复用同一规则；只接收已经编译的明确事实，不补模型能力。
pub fn apply_json(source: &str) -> Result<String, RequestCompileError> {
    use super::model_request::ReasoningEffort as E;
    use RequestCompileError as Error;
    if source.len() > 16 * 1024 * 1024 {
        return Err(Error::Limit);
    }
    let mut value: Value = serde_json::from_str(source).map_err(|_| Error::InvalidField)?;
    let flag = |key| {
        value
            .get(key)
            .and_then(Value::as_bool)
            .ok_or(Error::InvalidField)
    };
    let effort = match value.get("reasoningEffort") {
        Some(Value::Null) => None,
        Some(Value::String(effort)) => Some(match effort.as_str() {
            "none" => E::None,
            "low" => E::Low,
            "medium" => E::Medium,
            "high" => E::High,
            "xhigh" => E::XHigh,
            "max" => E::Max,
            _ => return Err(Error::InvalidField),
        }),
        _ => return Err(Error::InvalidField),
    };
    let store = match value.get("store") {
        Some(Value::Null) => None,
        Some(Value::Bool(store)) => Some(*store),
        _ => return Err(Error::InvalidField),
    };
    let compiled = CompiledModelRequest {
        reasoning_effort: effort,
        reasoning_summary_enabled: flag("reasoningSummaryEnabled")?,
        encrypted_reasoning_enabled: flag("encryptedReasoningEnabled")?,
        background: flag("background")?,
        store,
        // 本入口不处理工具/缓存分组，也不创建这些领域的配置默认值。
        prompt_cache_namespace: None,
        strict_tool_schemas: false,
        tool_search_enabled: false,
    };
    let stream = flag("stream")?;
    let official = flag("official")?;
    let family = value
        .get("modelFamily")
        .and_then(Value::as_str)
        .ok_or(Error::InvalidField)?;
    let constrained = super::model_profile::is_gpt6_constrained_family(family);
    let request = value.get_mut("request").ok_or(Error::InvalidField)?;
    apply(request, &compiled, stream, constrained, official)?;
    let result = request.to_string();
    if result.len() > 16 * 1024 * 1024 {
        return Err(Error::Limit);
    }
    Ok(result)
}

pub fn apply(
    request: &mut Value,
    compiled: &CompiledModelRequest,
    stream: bool,
    astra: bool,
    official: bool,
) -> Result<(), RequestCompileError> {
    let object = request
        .as_object_mut()
        .ok_or(RequestCompileError::InvalidField)?;
    if astra {
        for key in ["temperature", "top_p", "top_logprobs", "logprobs"] {
            object.remove(key);
        }
        if let Some(include) = object.get_mut("include").filter(|value| !value.is_null()) {
            let include = include
                .as_array_mut()
                .ok_or(RequestCompileError::InvalidField)?;
            include.retain(|value| value.as_str() != Some("message.output_text.logprobs"));
        }
        if official {
            object.remove("prompt_cache_retention");
            let options = object
                .entry("prompt_cache_options")
                .or_insert_with(|| json!({}));
            if options.is_null() {
                *options = json!({});
            }
            let options = options
                .as_object_mut()
                .ok_or(RequestCompileError::InvalidField)?;
            options.insert("ttl".into(), json!("30m"));
        }
    }
    if let Some(effort) = compiled.reasoning_effort {
        let reasoning = object.entry("reasoning").or_insert_with(|| json!({}));
        if reasoning.is_null() {
            *reasoning = json!({});
        }
        let reasoning = reasoning
            .as_object_mut()
            .ok_or(RequestCompileError::InvalidField)?;
        reasoning.insert("effort".into(), json!(effort.wire_value()));
        if compiled.reasoning_summary_enabled && !reasoning.contains_key("summary") {
            reasoning.insert("summary".into(), json!("auto"));
        }
        if compiled.encrypted_reasoning_enabled {
            let include = object.entry("include").or_insert_with(|| json!([]));
            if include.is_null() {
                *include = json!([]);
            }
            let include = include
                .as_array_mut()
                .ok_or(RequestCompileError::InvalidField)?;
            if !include
                .iter()
                .any(|value| value.as_str() == Some("reasoning.encrypted_content"))
            {
                include.push(json!("reasoning.encrypted_content"));
            }
        }
    }
    if stream && compiled.background {
        let store = compiled.store.ok_or(RequestCompileError::InvalidField)?;
        object.insert("background".into(), json!(true));
        object.insert("store".into(), json!(store));
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::assistant::model_request::ReasoningEffort;

    fn compiled() -> CompiledModelRequest {
        CompiledModelRequest {
            reasoning_effort: Some(ReasoningEffort::Max),
            reasoning_summary_enabled: true,
            encrypted_reasoning_enabled: true,
            background: true,
            store: Some(false),
            prompt_cache_namespace: None,
            strict_tool_schemas: true,
            tool_search_enabled: true,
        }
    }

    #[test]
    fn astra_wire_replaces_unsupported_sampling_and_preserves_user_fields() {
        let mut request = json!({"temperature":1,"top_p":0.9,"logprobs":true,"top_logprobs":2,
            "include":["message.output_text.logprobs","web_search_call.action.sources"],
            "reasoning":{"effort":"low","summary":"detailed"},
            "prompt_cache_retention":"24h","prompt_cache_options":{"mode":"explicit"},"custom":"kept"});
        apply(&mut request, &compiled(), true, true, true).unwrap();
        assert_eq!(
            request,
            json!({"include":["web_search_call.action.sources","reasoning.encrypted_content"],
            "reasoning":{"effort":"max","summary":"detailed"},
            "prompt_cache_options":{"mode":"explicit","ttl":"30m"},"custom":"kept","background":true,"store":false})
        );
        let once = request.clone();
        apply(&mut request, &compiled(), true, true, true).unwrap();
        assert_eq!(request, once);
    }

    #[test]
    fn compatible_and_nonstream_requests_do_not_acquire_official_execution_or_cache() {
        let mut compiled = compiled();
        compiled.background = false;
        compiled.store = None;
        compiled.encrypted_reasoning_enabled = false;
        let mut request = json!({"prompt_cache_retention":"24h","include":["unrelated"]});
        apply(&mut request, &compiled, true, true, false).unwrap();
        assert_eq!(
            request,
            json!({"prompt_cache_retention":"24h","include":["unrelated"],"reasoning":{"effort":"max","summary":"auto"}})
        );
        let mut request = json!({});
        apply(&mut request, &self::compiled(), false, false, true).unwrap();
        assert!(request.get("background").is_none() && request.get("store").is_none());
    }

    #[test]
    fn malformed_reasoning_include_or_store_is_visible_before_network_submission() {
        for source in [json!({"reasoning":"invalid"}), json!({"include":"invalid"})] {
            assert_eq!(
                apply(&mut source.clone(), &compiled(), true, false, true),
                Err(RequestCompileError::InvalidField)
            );
        }
        let mut c = compiled();
        c.store = None;
        assert_eq!(
            apply(&mut json!({}), &c, true, false, true),
            Err(RequestCompileError::InvalidField)
        );
    }
}
