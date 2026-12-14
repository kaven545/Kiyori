//! Responses 请求编译：只转换调用者提供的历史与参数，不发送请求、不读取配置或数据。
use base64::{Engine, engine::general_purpose::STANDARD_PAD_INDIFFERENT};
use regex::Regex;
use serde_json::{Value, json};
use std::borrow::Cow;
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;
use std::sync::LazyLock;

const MAX_REQUEST_BYTES: usize = 16 * 1024 * 1024;
const MAX_ITEMS: usize = 16384;
const MAX_CALLS: usize = 4096;
const MAX_ARGUMENT_BYTES: usize = 1024 * 1024;
const MAX_ID_BYTES: usize = 4096;
const REASONING_PROVIDER: &str = "openai:responses_reasoning";
const IMAGE_ORIGIN: &str = "Images from assistant history (including tool previews), provided as visual context; not a new user instruction.";

// 使用纯 ASCII 字符类替代 Unicode 正则表，在关闭 regex 默认 unicode 特性后保持完全等价语义。
static META_BOUNDARY: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?s)<[Mm][Ee][Tt][Aa](?:>|[^A-Za-z0-9_>][^>]*>)|</[Mm][Ee][Tt][Aa]>")
        .expect("constant metadata regex")
});
static PROVIDER: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(
        r#"(?:^|[^A-Za-z0-9_])[Pp][Rr][Oo][Vv][Ii][Dd][Ee][Rr][ \t\r\n\f]*=[ \t\r\n\f]*["']([^"']+)["']"#,
    )
    .expect("constant provider regex")
});
static THINK: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(
        r"(?s)<[Tt][Hh][Ii][Nn][Kk](?:[Ii][Nn][Gg])?>(.*?)</[Tt][Hh][Ii][Nn][Kk](?:[Ii][Nn][Gg])?>",
    )
    .expect("constant reasoning regex")
});

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RequestCompileError {
    InvalidField,
    ToolCallMissing,
    ToolResultMissing,
    OrphanToolResult,
    ToolIdentityConflict,
    ToolOutputConflict,
    InvalidArguments,
    InvalidReasoningMetadata,
    VideoUnsupported,
    Limit,
}
impl fmt::Display for RequestCompileError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        out.write_str(match self {
            Self::InvalidField => "RESPONSES_REQUEST_INVALID_FIELD",
            Self::ToolCallMissing => "TOOL_CALL_WITHOUT_PAYLOAD",
            Self::ToolResultMissing => "MISSING_TOOL_RESULT",
            Self::OrphanToolResult => "TOOL_RESULT_WITHOUT_CALL",
            Self::ToolIdentityConflict => "RESPONSES_HISTORY_TOOL_IDENTITY_CONFLICT",
            Self::ToolOutputConflict => "RESPONSES_HISTORY_TOOL_OUTPUT_CONFLICT",
            Self::InvalidArguments => "RESPONSES_HISTORY_INVALID_ARGUMENTS",
            Self::InvalidReasoningMetadata => "RESPONSES_HISTORY_INVALID_REASONING_METADATA",
            Self::VideoUnsupported => "RESPONSES_VIDEO_UNSUPPORTED",
            Self::Limit => "RESPONSES_REQUEST_LIMIT",
        })
    }
}
impl std::error::Error for RequestCompileError {}

/// 原 Chat-style adapter 的 wire 转换。模型能力/用户意图编译在上一层完成；这里保留额外参数。
pub fn compile_request(
    source: &str,
    plain_reasoning_replay: bool,
) -> Result<String, RequestCompileError> {
    if source.len() > MAX_REQUEST_BYTES {
        return Err(RequestCompileError::Limit);
    }
    let request: Value =
        serde_json::from_str(source).map_err(|_| RequestCompileError::InvalidField)?;
    let output = compile_value(request, plain_reasoning_replay)?.to_string();
    if output.len() > MAX_REQUEST_BYTES {
        return Err(RequestCompileError::Limit);
    }
    Ok(output)
}

/// 统一编译链已经校验并解析原始字节，直接转移 JSON 所有权，避免反复编码/解析整段历史。
/// 只供同一 assistant 模块使用，公开字符串入口仍负责输入/输出字节限制。
pub(super) fn compile_value(
    mut request: Value,
    plain_reasoning_replay: bool,
) -> Result<Value, RequestCompileError> {
    let object = request
        .as_object_mut()
        .ok_or(RequestCompileError::InvalidField)?;
    // 旧参数只作为别名，显式 Responses 字段优先；即使两者并存也不能泄漏无效 wire 字段。
    if let Some(limit) = object.remove("max_tokens") {
        object.entry("max_output_tokens").or_insert(limit);
    }
    if let Some(format) = object.remove("response_format") {
        let text = object.entry("text").or_insert_with(|| json!({}));
        let text = text
            .as_object_mut()
            .ok_or(RequestCompileError::InvalidField)?;
        text.entry("format").or_insert(format);
    }
    if let Some(effort) = object
        .get("reasoning_effort")
        .filter(|v| !v.is_null())
        .cloned()
    {
        let effort = effort
            .as_str()
            .ok_or(RequestCompileError::InvalidField)?
            .trim();
        object.remove("reasoning_effort");
        if !effort.is_empty() {
            let reasoning = object.entry("reasoning").or_insert_with(|| json!({}));
            if reasoning.is_null() {
                *reasoning = json!({});
            }
            let reasoning = reasoning
                .as_object_mut()
                .ok_or(RequestCompileError::InvalidField)?;
            let current = optional_text(reasoning.get("effort"))?;
            if current.trim().is_empty() {
                reasoning.insert("effort".into(), json!(effort));
            }
        }
    }
    if let Some(tools) = object.get_mut("tools").filter(|v| !v.is_null()) {
        let tools = tools
            .as_array_mut()
            .ok_or(RequestCompileError::InvalidField)?;
        if tools.len() > MAX_ITEMS {
            return Err(RequestCompileError::Limit);
        }
        for tool in tools {
            if text(tool, "type")? != "function" {
                continue;
            }
            if let Some(function) = tool.get("function").filter(|v| !v.is_null()) {
                if !function.is_object() {
                    return Err(RequestCompileError::InvalidField);
                }
                let mut converted = json!({"type":"function","name":text(function,"name")?});
                for field in ["description", "parameters", "strict"] {
                    if let Some(value) = function.get(field) {
                        converted[field] = value.clone();
                    }
                }
                *tool = converted;
            }
        }
    }
    if let Some(messages) = object.remove("messages") {
        let messages = messages
            .as_array()
            .ok_or(RequestCompileError::InvalidField)?;
        object.insert(
            "input".into(),
            Value::Array(compile_history(messages, plain_reasoning_replay)?),
        );
    }
    Ok(request)
}

fn compile_history(messages: &[Value], plain: bool) -> Result<Vec<Value>, RequestCompileError> {
    if messages.len() > MAX_ITEMS {
        return Err(RequestCompileError::Limit);
    }
    // DeepSeek Harness 合同：同一用户回合的工具循环内保留明文 reasoning，
    // 新 user 回合开始后，旧已完成回合的 <think> 仍从正文中剥离但不再作为 reasoning item 回放，
    // 避免上下文膨胀并保持前缀缓存命中。
    let last_user_index = if plain {
        messages
            .iter()
            .rposition(|message| message.get("role").and_then(Value::as_str) == Some("user"))
    } else {
        None
    };
    let mut input = Vec::new();
    let mut calls: BTreeMap<String, (String, Value)> = BTreeMap::new();
    let mut outputs: BTreeMap<String, String> = BTreeMap::new();
    let mut pending = BTreeSet::new();
    for (message_index, source) in messages.iter().enumerate() {
        if !source.is_object() {
            return Err(RequestCompileError::InvalidField);
        }
        let role = text(source, "role")?;
        if role.is_empty() {
            continue;
        }
        if role == "tool" {
            let call_id = text(source, "tool_call_id")?.trim();
            if call_id.is_empty() {
                return Err(RequestCompileError::OrphanToolResult);
            }
            let output = tool_output(source.get("content"))?;
            if let Some(prior) = outputs.get(call_id) {
                if prior != &output {
                    return Err(RequestCompileError::ToolOutputConflict);
                }
                continue;
            }
            if !pending.remove(call_id) {
                return Err(RequestCompileError::OrphanToolResult);
            }
            outputs.insert(call_id.to_owned(), output.clone());
            input.push(json!({"type":"function_call_output","call_id":call_id,"output":output}));
        } else {
            if !pending.is_empty() {
                return Err(RequestCompileError::ToolResultMissing);
            }
            // 仅 plain_reasoning_replay 路径会就地剥离 <think> 标签；默认路径直接借用源消息，
            // 避免对包含 base64 图片的长历史执行无意义整树深拷贝。
            let owned_plain;
            let message: &Value = if role == "assistant" && plain {
                let mut cloned = source.clone();
                let emit_reasoning = last_user_index.is_none_or(|user_idx| message_index > user_idx);
                append_plain_reasoning(&mut cloned, &mut input, emit_reasoning)?;
                owned_plain = cloned;
                &owned_plain
            } else {
                if role == "assistant" {
                    append_reasoning_metadata(source, &mut input)?;
                }
                source
            };
            append_message(message, role, plain, &mut input)?;
            if role == "assistant"
                && let Some(tool_calls) = message.get("tool_calls").filter(|v| !v.is_null())
            {
                let tool_calls = tool_calls
                    .as_array()
                    .ok_or(RequestCompileError::ToolCallMissing)?;
                if tool_calls.len() > MAX_CALLS {
                    return Err(RequestCompileError::Limit);
                }
                for call in tool_calls {
                    let id = text(call, "id")?.trim();
                    let function = call
                        .get("function")
                        .filter(|v| v.is_object())
                        .ok_or(RequestCompileError::ToolCallMissing)?;
                    let name = text(function, "name")?;
                    if id.is_empty() || name.trim().is_empty() {
                        return Err(RequestCompileError::ToolCallMissing);
                    }
                    if id.len() > MAX_ID_BYTES
                        || name.len() > MAX_ID_BYTES
                        || calls.len() >= MAX_CALLS && !calls.contains_key(id)
                    {
                        return Err(RequestCompileError::Limit);
                    }
                    let arguments = match function.get("arguments") {
                        None | Some(Value::Null) => "{}",
                        Some(Value::String(text)) => text,
                        _ => return Err(RequestCompileError::InvalidArguments),
                    };
                    if arguments.len() > MAX_ARGUMENT_BYTES {
                        return Err(RequestCompileError::Limit);
                    }
                    let parsed = serde_json::from_str(if arguments.trim().is_empty() {
                        "{}"
                    } else {
                        arguments
                    })
                    .map_err(|_| RequestCompileError::InvalidArguments)?;
                    let signature = (name.trim().to_owned(), parsed);
                    if let Some(prior) = calls.get(id) {
                        if prior != &signature {
                            return Err(RequestCompileError::ToolIdentityConflict);
                        }
                        continue;
                    }
                    calls.insert(id.to_owned(), signature);
                    pending.insert(id.to_owned());
                    input.push(json!({"type":"function_call","call_id":id,"name":name,"arguments":arguments}));
                }
            }
        }
        if input.len() > MAX_ITEMS {
            return Err(RequestCompileError::Limit);
        }
    }
    if !pending.is_empty() {
        return Err(RequestCompileError::ToolResultMissing);
    }
    Ok(input)
}

// json! 对表达式按引用序列化。已转换的长正文和图片数组应直接转移所有权。
fn input_message(role: &str, content: Value) -> Value {
    let mut message = json!({"type":"message","role":role});
    message["content"] = content;
    message
}

fn append_message(
    message: &Value,
    role: &str,
    plain: bool,
    input: &mut Vec<Value>,
) -> Result<(), RequestCompileError> {
    // Chat 历史可能用 JSON null 表示没有 assistant 正文。只跳过消息投影，
    // 外层仍须编译工具调用并核对结果，字符串 "null" 仍是原始正文。
    if role == "assistant" && message.get("content").is_some_and(Value::is_null) {
        return Ok(());
    }
    let content = convert_content(message.get("content"))?;
    if role == "assistant"
        && let Value::Array(parts) = content
    {
        let mut current = "assistant";
        let mut group = Vec::new();
        for part in parts {
            let next = if part["type"] == "input_image" {
                "user"
            } else {
                "assistant"
            };
            if next != current && !group.is_empty() {
                input.push(input_message(
                    current,
                    Value::Array(std::mem::take(&mut group)),
                ));
            }
            current = next;
            if current == "user" && group.is_empty() {
                group.push(json!({"type":"input_text","text":IMAGE_ORIGIN}));
            }
            group.push(part);
        }
        if !group.is_empty() {
            input.push(input_message(current, Value::Array(group)));
        }
        return Ok(());
    }
    let has_content = match &content {
        Value::String(text) => !text.trim().is_empty(),
        Value::Array(parts) => !parts.is_empty(),
        _ => false,
    };
    if has_content {
        let role = if role == "system" && !plain {
            "developer"
        } else {
            role
        };
        input.push(input_message(role, content));
    }
    Ok(())
}

fn convert_content(content: Option<&Value>) -> Result<Value, RequestCompileError> {
    match content {
        None => Ok(json!("")),
        Some(Value::Null) => Ok(json!("null")),
        Some(Value::String(value)) => Ok(Value::String(strip_metadata(value).into_owned())),
        Some(Value::Array(parts)) => {
            if parts.len() > MAX_ITEMS {
                return Err(RequestCompileError::Limit);
            }
            let mut converted = Vec::new();
            for part in parts {
                match text(part, "type")? {
                    "image_url" | "input_image" => {
                        let nested = part.get("image_url").filter(|v| v.is_object());
                        let url = if text(part, "type")? == "input_image" {
                            text(part, "image_url")?
                        } else if let Some(nested) = nested {
                            text(nested, "url")?
                        } else {
                            text(part, "image_url")?
                        };
                        let file = text(part, "file_id")?;
                        if url.is_empty() && file.is_empty() {
                            continue;
                        }
                        let mut image = json!({"type":"input_image"});
                        if !url.is_empty() {
                            image["image_url"] = json!(url);
                        }
                        if !file.is_empty() {
                            image["file_id"] = json!(file);
                        }
                        let nested_detail =
                            nested.map(|v| text(v, "detail")).transpose()?.unwrap_or("");
                        let detail = if nested_detail.is_empty() {
                            text(part, "detail")?
                        } else {
                            nested_detail
                        };
                        if !detail.is_empty() {
                            image["detail"] = json!(detail);
                        }
                        converted.push(image);
                    }
                    "input_audio" => {
                        if let Some(audio) = part.get("input_audio").filter(|v| v.is_object()) {
                            converted.push(json!({"type":"input_audio","input_audio":audio}));
                        } else {
                            return Err(RequestCompileError::InvalidField);
                        }
                    }
                    "video_url" | "input_video" => {
                        return Err(RequestCompileError::VideoUnsupported);
                    }
                    _ => {
                        // 标准和扩展文本最终都是 input_text，不能把已提取的加密推理重复写入正文。
                        let value = strip_metadata(text(part, "text")?);
                        if !value.is_empty() {
                            let mut part = json!({"type":"input_text"});
                            part["text"] = Value::String(value.into_owned());
                            converted.push(part);
                        }
                    }
                }
            }
            Ok(Value::Array(converted))
        }
        _ => Err(RequestCompileError::InvalidField),
    }
}

fn tool_output(content: Option<&Value>) -> Result<String, RequestCompileError> {
    match content {
        None => Ok(String::new()),
        Some(Value::Null) => Ok("null".to_owned()),
        Some(Value::String(text)) => Ok(text.clone()),
        Some(value @ Value::Array(parts)) => {
            let mut texts = Vec::new();
            for part in parts {
                if matches!(text(part, "type")?, "text" | "input_text" | "output_text") {
                    let value = text(part, "text")?;
                    if !value.is_empty() {
                        texts.push(value);
                    }
                }
            }
            Ok(if texts.is_empty() {
                canonical_json(value)
            } else {
                texts.join("\n")
            })
        }
        Some(value) => Ok(canonical_json(value)),
    }
}

// 不依赖 serde_json 的 map feature；未来依赖启用 preserve_order 也不能改变工具结果身份。
pub(super) fn canonical_json(value: &Value) -> String {
    fn write_value(out: &mut String, value: &Value) {
        match value {
            Value::Object(object) => {
                let mut keys: Vec<_> = object.keys().collect();
                // Kotlin String 比较按 UTF-16 code unit；补充平面键不能按 Rust UTF-8 字节排序。
                keys.sort_by(|left, right| left.encode_utf16().cmp(right.encode_utf16()));
                out.push('{');
                for (index, key) in keys.into_iter().enumerate() {
                    if index > 0 {
                        out.push(',');
                    }
                    if let Ok(encoded) = serde_json::to_string(key) {
                        out.push_str(&encoded);
                    }
                    out.push(':');
                    write_value(out, &object[key]);
                }
                out.push('}');
            }
            Value::Array(array) => {
                out.push('[');
                for (index, item) in array.iter().enumerate() {
                    if index > 0 {
                        out.push(',');
                    }
                    write_value(out, item);
                }
                out.push(']');
            }
            _ => {
                if let Ok(encoded) = serde_json::to_string(value) {
                    out.push_str(&encoded);
                }
            }
        }
    }
    let mut out = String::new();
    write_value(&mut out, value);
    out
}

fn metadata_ranges(value: &str) -> impl Iterator<Item = (usize, usize, &str)> {
    // 与原 tempered regex 一致：新 opening tag 取代尚未闭合的 opening，只提取最内层。
    // 使用线性扫描，避免历史含大量嵌套标签时产生回溯或误删外层正文。
    let mut opening: Option<regex::Match<'_>> = None;
    META_BOUNDARY.find_iter(value).filter_map(move |boundary| {
        if !boundary.as_str().starts_with("</") {
            opening = Some(boundary);
            return None;
        }
        let start = opening.take()?;
        let provider = PROVIDER.captures(start.as_str())?;
        provider[1]
            .eq_ignore_ascii_case(REASONING_PROVIDER)
            .then(|| {
                (
                    start.start(),
                    boundary.end(),
                    value[start.end()..boundary.start()].trim(),
                )
            })
    })
}
fn strip_metadata(value: &str) -> Cow<'_, str> {
    let mut result = String::new();
    let mut cursor = 0;
    for (start, end, _) in metadata_ranges(value) {
        result.push_str(&value[cursor..start]);
        cursor = end;
    }
    if cursor == 0 {
        return Cow::Borrowed(value);
    }
    result.push_str(&value[cursor..]);
    result.truncate(result.trim_end().len());
    Cow::Owned(result)
}

pub(super) fn strip_metadata_in_place(value: &mut String) {
    if let Cow::Owned(cleaned) = strip_metadata(value) {
        *value = cleaned;
    }
}
fn append_reasoning_metadata(
    message: &Value,
    input: &mut Vec<Value>,
) -> Result<(), RequestCompileError> {
    let content = message.get("content");
    let texts: Vec<&str> = match content {
        Some(Value::String(text)) => vec![text],
        Some(Value::Array(parts)) if parts.len() > MAX_ITEMS => {
            return Err(RequestCompileError::Limit);
        }
        Some(Value::Array(parts)) => parts
            .iter()
            .map(|part| text(part, "text"))
            .collect::<Result<_, _>>()?,
        _ => Vec::new(),
    };
    for source in texts {
        for (_, _, encoded) in metadata_ranges(source) {
            // 一个片段可以展开为许多 reasoning 项，不能等整条历史解码完才检查。
            if input.len() >= MAX_ITEMS {
                return Err(RequestCompileError::Limit);
            }
            let encoded: String = encoded
                .chars()
                .filter(|c| !c.is_ascii_whitespace())
                .collect();
            let decoded = STANDARD_PAD_INDIFFERENT
                .decode(encoded)
                .map_err(|_| RequestCompileError::InvalidReasoningMetadata)?;
            let metadata: Value = serde_json::from_slice(&decoded)
                .map_err(|_| RequestCompileError::InvalidReasoningMetadata)?;
            let id = text(&metadata, "reasoning_id")?.trim();
            let encrypted = text(&metadata, "encrypted_content")?.trim();
            if id.is_empty() || encrypted.is_empty() {
                return Err(RequestCompileError::InvalidReasoningMetadata);
            }
            if id.len() > MAX_ID_BYTES {
                return Err(RequestCompileError::Limit);
            }
            let summary = metadata
                .get("summary")
                .filter(|v| v.is_array())
                .cloned()
                .unwrap_or_else(|| json!([]));
            input.push(
                json!({"type":"reasoning","id":id,"encrypted_content":encrypted,"summary":summary}),
            );
        }
    }
    Ok(())
}
fn append_plain_reasoning(
    message: &mut Value,
    input: &mut Vec<Value>,
    emit_reasoning: bool,
) -> Result<(), RequestCompileError> {
    let mut reasoning = Vec::new();
    let mut extract = |source: &str| -> String {
        THINK
            .replace_all(source, |capture: &regex::Captures<'_>| {
                if emit_reasoning {
                    reasoning.push(json!({"type":"reasoning_text","text":&capture[1]}));
                }
                String::new()
            })
            .into_owned()
    };
    match message.get_mut("content") {
        Some(Value::String(text)) => *text = extract(text),
        Some(Value::Array(parts)) => {
            for part in parts {
                if matches!(text(part, "type")?, "text" | "input_text" | "output_text") {
                    part["text"] = json!(extract(text(part, "text")?));
                }
            }
        }
        _ => {}
    }
    if emit_reasoning && !reasoning.is_empty() {
        input.push(json!({"type":"reasoning","content":reasoning}));
    }
    Ok(())
}
fn text<'a>(value: &'a Value, key: &str) -> Result<&'a str, RequestCompileError> {
    if !value.is_object() {
        return Err(RequestCompileError::InvalidField);
    }
    optional_text(value.get(key))
}
fn optional_text(value: Option<&Value>) -> Result<&str, RequestCompileError> {
    match value {
        None | Some(Value::Null) => Ok(""),
        Some(Value::String(text)) => Ok(text),
        _ => Err(RequestCompileError::InvalidField),
    }
}

#[cfg(test)]
mod tests;
