//! 缓存路由键只分组稳定前缀；真实命中来自供应商 usage，不改变持久化或恢复身份。
use super::responses_request::RequestCompileError;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::fmt::Write;

/// Kiyori v2 路由格式：UTF-16 键序、标准 JSON 字符串、有限 binary64 位模式。
/// 数值只用于分组；此格式不参与实际前缀命中或持久化/工具身份。
fn write_canonical(out: &mut String, value: &Value) -> Result<(), RequestCompileError> {
    match value {
        Value::Object(object) => {
            let mut keys: Vec<_> = object.keys().collect();
            keys.sort_by(|a, b| a.encode_utf16().cmp(b.encode_utf16()));
            out.push('{');
            for (index, key) in keys.into_iter().enumerate() {
                if index > 0 {
                    out.push_str(", ");
                }
                let encoded =
                    serde_json::to_string(key).map_err(|_| RequestCompileError::InvalidField)?;
                out.push_str(&encoded);
                out.push(':');
                write_canonical(out, &object[key])?;
            }
            out.push('}');
        }
        Value::Array(values) => {
            out.push('[');
            for (index, item) in values.iter().enumerate() {
                if index > 0 {
                    out.push_str(", ");
                }
                write_canonical(out, item)?;
            }
            out.push(']');
        }
        Value::Number(number) => {
            let number = number
                .as_f64()
                .filter(|number| number.is_finite())
                .ok_or(RequestCompileError::InvalidField)?;
            let number = if number == 0.0 { 0.0 } else { number };
            let _ = write!(out, "n:{:016x}", number.to_bits());
        }
        _ => {
            let encoded =
                serde_json::to_string(value).map_err(|_| RequestCompileError::InvalidField)?;
            out.push_str(&encoded);
        }
    }
    Ok(())
}

fn contains_object_key(value: &Value, target_key: &str) -> bool {
    match value {
        Value::Object(map) => {
            map.contains_key(target_key)
                || map
                    .values()
                    .any(|child| contains_object_key(child, target_key))
        }
        Value::Array(items) => items
            .iter()
            .any(|item| contains_object_key(item, target_key)),
        _ => false,
    }
}

pub fn key(
    messages: &[Value],
    tools: Option<&Value>,
    namespace: &str,
    model: &str,
    tool_call: bool,
) -> Result<Option<String>, RequestCompileError> {
    key_from_anchors(
        &message_anchors(messages)?,
        tools,
        namespace,
        model,
        tool_call,
    )
}

/// 保留“存在历史”与稳定前缀两个不同事实：纯 user 历史仍沿用既有空 anchor 分组。
pub(super) struct MessageAnchors {
    has_messages: bool,
    canonical: String,
}

pub(super) fn message_anchors(messages: &[Value]) -> Result<MessageAnchors, RequestCompileError> {
    let mut anchors = MessageAnchors {
        has_messages: !messages.is_empty(),
        canonical: String::new(),
    };
    for message in messages {
        let role = message.get("role").and_then(Value::as_str).unwrap_or("");
        if !matches!(role, "system" | "developer") {
            break;
        }
        let _ = write!(anchors.canonical, "|anchor={role}:");
        write_canonical(
            &mut anchors.canonical,
            message.get("content").unwrap_or(&Value::Null),
        )?;
    }
    Ok(anchors)
}

pub(super) fn key_from_anchors(
    anchors: &MessageAnchors,
    tools: Option<&Value>,
    namespace: &str,
    model: &str,
    tool_call: bool,
) -> Result<Option<String>, RequestCompileError> {
    if namespace.trim().is_empty() || namespace.len() > 4096 || model.len() > 4096 {
        return Err(RequestCompileError::InvalidField);
    }
    if !anchors.has_messages && tools.is_none() {
        return Ok(None);
    }
    let mut digest_input =
        format!("kiyori:prompt-cache:v2|{namespace}|model={model}|toolCall={tool_call}");
    if let Some(tools) = tools {
        digest_input.push_str("|tools=");
        write_canonical(&mut digest_input, tools)?;
    }
    digest_input.push_str(&anchors.canonical);
    let digest = Sha256::digest(digest_input.as_bytes());
    let hex = digest
        .iter()
        .map(|byte| format!("{byte:02x}"))
        .collect::<String>();
    Ok(Some(format!("kiyori_resp_{}", &hex[..48])))
}

/// 原官方 Responses 模式中只标记稳定 developer 前缀的最后 input_text。
pub fn mark_stable_prefix(request: &mut Value, enabled: bool) -> Result<(), RequestCompileError> {
    if !enabled {
        return Ok(());
    }
    if request
        .get("prompt_cache_options")
        .and_then(Value::as_object)
        .is_some_and(|options| options.contains_key("mode"))
    {
        return Ok(());
    }
    let Some(input) = request.get_mut("input").and_then(Value::as_array_mut) else {
        return Ok(());
    };
    if input
        .iter()
        .any(|item| contains_object_key(item, "prompt_cache_breakpoint"))
    {
        return Ok(());
    }
    let count = input
        .iter()
        .take_while(|item| item.get("role").and_then(Value::as_str) == Some("developer"))
        .count();
    if count == 0 {
        return Ok(());
    }
    let message = &mut input[count - 1];
    let Some(content) = message.get_mut("content") else {
        return Ok(());
    };
    if let Value::String(text) = content {
        if text.trim().is_empty() {
            return Ok(());
        }
        *content = json!([{"type":"input_text","text":text}]);
    }
    let Some(last) = content.as_array_mut().and_then(|parts| parts.last_mut()) else {
        return Ok(());
    };
    if last.get("type").and_then(Value::as_str) == Some("input_text") {
        last["prompt_cache_breakpoint"] = json!({"mode":"explicit"});
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn stable_key_ignores_dynamic_turns_but_separates_system_tools_and_namespace() {
        let initial = vec![
            json!({"role":"system","content":"stable"}),
            json!({"role":"user","content":"first"}),
        ];
        let mut followup = initial.clone();
        followup.push(json!({"role":"tool","content":"done"}));
        let first = key(&initial, None, "v1", "model", false).unwrap();
        assert_eq!(first, key(&followup, None, "v1", "model", false).unwrap());
        assert!(first.unwrap().starts_with("kiyori_resp_"));
        assert_ne!(
            key(&initial, None, "v1", "model", false).unwrap(),
            key(&initial, Some(&json!([])), "v1", "model", false).unwrap()
        );
        assert_eq!(key(&[], None, "v1", "model", false).unwrap(), None);
        assert_ne!(
            key(&initial, None, "v1", "model", false).unwrap(),
            key(&initial, None, "v2", "model", false).unwrap()
        );
    }
    #[test]
    fn breakpoint_never_overrides_explicit_mode_or_dynamic_content() {
        let mut request = json!({"input":[{"role":"developer","content":"stable"},{"role":"user","content":"dynamic"}]});
        mark_stable_prefix(&mut request, true).unwrap();
        assert_eq!(
            request["input"][0]["content"][0]["prompt_cache_breakpoint"],
            json!({"mode":"explicit"})
        );
        assert_eq!(request["input"][1]["content"], "dynamic");
        let once = request.clone();
        mark_stable_prefix(&mut request, true).unwrap();
        assert_eq!(request, once);
        let mut request = json!({"prompt_cache_options":{"mode":"implicit"},"input":[{"role":"developer","content":"stable"}]});
        let before = request.clone();
        mark_stable_prefix(&mut request, true).unwrap();
        assert_eq!(request, before);
    }
}
