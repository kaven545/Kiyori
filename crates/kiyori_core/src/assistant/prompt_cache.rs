//! 缓存路由键只分组稳定前缀；真实命中来自供应商 usage，不改变持久化或恢复身份。
use super::responses_request::RequestCompileError;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::fmt::Write as _;
use std::io::{self, Write};

// 工具 schema 在历史编译后才确定。按 v2 顺序直接送入 SHA-256，避免再拼接一份完整前缀。
struct DigestWriter(Sha256);

impl Write for DigestWriter {
    fn write(&mut self, bytes: &[u8]) -> io::Result<usize> {
        self.0.update(bytes);
        Ok(bytes.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

/// Kiyori v2 路由格式：UTF-16 键序、标准 JSON 字符串、有限 binary64 位模式。
/// 数值只用于分组；此格式不参与实际前缀命中或持久化/工具身份。
fn write_canonical(out: &mut impl Write, value: &Value) -> io::Result<()> {
    match value {
        Value::Object(object) => {
            let mut keys: Vec<_> = object.keys().collect();
            keys.sort_by(|a, b| a.encode_utf16().cmp(b.encode_utf16()));
            out.write_all(b"{")?;
            for (index, key) in keys.into_iter().enumerate() {
                if index > 0 {
                    out.write_all(b", ")?;
                }
                serde_json::to_writer(&mut *out, key)?;
                out.write_all(b":")?;
                write_canonical(out, &object[key])?;
            }
            out.write_all(b"}")?;
        }
        Value::Array(values) => {
            out.write_all(b"[")?;
            for (index, item) in values.iter().enumerate() {
                if index > 0 {
                    out.write_all(b", ")?;
                }
                write_canonical(out, item)?;
            }
            out.write_all(b"]")?;
        }
        Value::Number(number) => {
            let number = number
                .as_f64()
                .filter(|number| number.is_finite())
                .ok_or(io::ErrorKind::InvalidData)?;
            let number = if number == 0.0 { 0.0 } else { number };
            write!(out, "n:{:016x}", number.to_bits())?;
        }
        _ => serde_json::to_writer(out, value)?,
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
    key_with_session(messages, tools, namespace, model, tool_call, None)
}

pub fn key_with_session(
    messages: &[Value],
    tools: Option<&Value>,
    namespace: &str,
    model: &str,
    tool_call: bool,
    session_key: Option<&str>,
) -> Result<Option<String>, RequestCompileError> {
    key_from_anchors(
        &message_anchors(messages)?,
        tools,
        namespace,
        model,
        tool_call,
        session_key,
    )
}

/// 保留“存在历史”与稳定前缀两个不同事实：纯 user 历史仍沿用既有空 anchor 分组。
pub(super) struct MessageAnchors {
    has_messages: bool,
    canonical: Vec<u8>,
}

pub(super) fn message_anchors(messages: &[Value]) -> Result<MessageAnchors, RequestCompileError> {
    let mut anchors = MessageAnchors {
        has_messages: !messages.is_empty(),
        canonical: Vec::new(),
    };
    for message in messages {
        let role = message.get("role").and_then(Value::as_str).unwrap_or("");
        if !matches!(role, "system" | "developer") {
            break;
        }
        write!(anchors.canonical, "|anchor={role}:")
            .map_err(|_| RequestCompileError::InvalidField)?;
        write_canonical(
            &mut anchors.canonical,
            message.get("content").unwrap_or(&Value::Null),
        )
        .map_err(|_| RequestCompileError::InvalidField)?;
    }
    Ok(anchors)
}

pub(super) fn key_from_anchors(
    anchors: &MessageAnchors,
    tools: Option<&Value>,
    namespace: &str,
    model: &str,
    tool_call: bool,
    session_key: Option<&str>,
) -> Result<Option<String>, RequestCompileError> {
    if namespace.trim().is_empty() || namespace.len() > 4096 || model.len() > 4096 {
        return Err(RequestCompileError::InvalidField);
    }
    let session = session_key.map(str::trim).filter(|value| !value.is_empty());
    if session.is_some_and(|value| value.len() > 1024) {
        return Err(RequestCompileError::InvalidField);
    }
    if !anchors.has_messages && tools.is_none() {
        return Ok(None);
    }
    let mut writer = DigestWriter(Sha256::new());
    write!(
        writer,
        "kiyori:prompt-cache:v2|{namespace}|model={model}|toolCall={tool_call}"
    )
    .map_err(|_| RequestCompileError::InvalidField)?;
    if let Some(session) = session {
        // Codex 风格会话亲和：仅在调用方显式提供 chat/session 标识时区分会话分片，
        // 避免并发长会话互相驱逐 KV 缓存；缺省时保持既有 v2 哈希不变。
        write!(writer, "|session={session}").map_err(|_| RequestCompileError::InvalidField)?;
    }
    if let Some(tools) = tools {
        writer.0.update(b"|tools=");
        write_canonical(&mut writer, tools).map_err(|_| RequestCompileError::InvalidField)?;
    }
    writer.0.update(&anchors.canonical);
    let digest = writer.0.finalize();
    let mut key = String::with_capacity(60);
    key.push_str("kiyori_resp_");
    for byte in &digest[..24] {
        write!(key, "{byte:02x}").map_err(|_| RequestCompileError::InvalidField)?;
    }
    Ok(Some(key))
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
    fn large_schema_and_anchor_preserve_v2_bytes_and_ignore_dynamic_history() {
        let messages = [
            json!({"role":"system","content":"x".repeat(1_048_576)}),
            json!({"role":"user","content":"y".repeat(1_048_576)}),
        ];
        let tools = Value::Array((0..256).map(|i| json!({
            "name":format!("echo{i}"), "type":"function", "description":"a".repeat(4096),
            "parameters":{"😀":true,"\u{e000}":[1.25,-0.0,"a\n\"b",null]}
        })).collect());
        // 原 v2 实现的固定结果，涵盖 UTF-16 键序、负零、转义及大前缀。
        let expected = "kiyori_resp_75ae035005cf745af3c1041b6eaac79ea8a5838f531508fe";
        for history in [&messages[..], &messages[..1]] {
            assert_eq!(
                key(history, Some(&tools), "ns", "model", true)
                    .unwrap()
                    .as_deref(),
                Some(expected)
            );
        }
        let overflow: Value = serde_json::from_str("[1e999]").unwrap();
        assert_eq!(
            key(&[], Some(&overflow), "ns", "model", true),
            Err(RequestCompileError::InvalidField)
        );
    }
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

    #[test]
    fn optional_session_key_partitions_cache_routing_without_altering_legacy_v2() {
        let messages = vec![
            json!({"role":"system","content":"stable"}),
            json!({"role":"user","content":"hi"}),
        ];
        let legacy = key(&messages, None, "ns", "gpt-6.2-astra", true).unwrap();
        let none_session =
            key_with_session(&messages, None, "ns", "gpt-6.2-astra", true, None).unwrap();
        let blank_session =
            key_with_session(&messages, None, "ns", "gpt-6.2-astra", true, Some("  ")).unwrap();
        assert_eq!(legacy, none_session);
        assert_eq!(legacy, blank_session);
        let chat_a =
            key_with_session(&messages, None, "ns", "gpt-6.2-astra", true, Some("chat-a")).unwrap();
        let chat_b =
            key_with_session(&messages, None, "ns", "gpt-6.2-astra", true, Some("chat-b")).unwrap();
        assert_ne!(legacy, chat_a);
        assert_ne!(chat_a, chat_b);
    }
}
