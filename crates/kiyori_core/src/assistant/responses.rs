//! 一条 Responses 流的统一解析 owner。只投影协议事实，不拥有网络、授权或执行账本。
use super::execution_projection::serialized_json_len;
use super::responses_tools::{
    ResponsesToolStream, ToolCall, ToolProtocolError, is_unsequenced_out_of_band_event,
};
use super::usage::{UsageCounts, merge_response_usage, parse_usage};
use serde_json::Value;
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;
use std::sync::Arc;

const MAX_EVENT_BYTES: usize = 4 * 1024 * 1024;
const MAX_TEXT_BYTES: usize = 4 * 1024 * 1024;
const MAX_PARTS: usize = 1024;
const MAX_ID_BYTES: usize = 4096;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ResponseProtocolError {
    Tools(ToolProtocolError),
    InvalidField,
    IdentityConflict,
    TextConflict,
    Limit,
    Closed,
}
impl fmt::Display for ResponseProtocolError {
    fn fmt(&self, output: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Tools(error) => error.fmt(output),
            Self::InvalidField => output.write_str("RESPONSES_INVALID_FIELD"),
            Self::IdentityConflict => output.write_str("RESPONSES_OUTPUT_IDENTITY_CONFLICT"),
            Self::TextConflict => output.write_str("RESPONSES_TEXT_CONFLICT"),
            Self::Limit => output.write_str("RESPONSES_OUTPUT_LIMIT"),
            Self::Closed => output.write_str("RESPONSES_DECODER_CLOSED"),
        }
    }
}
impl std::error::Error for ResponseProtocolError {}
impl From<ToolProtocolError> for ResponseProtocolError {
    fn from(error: ToolProtocolError) -> Self {
        Self::Tools(error)
    }
}

#[derive(Debug, Default)]
pub struct ResponseUpdate {
    pub response_id: String,
    pub sequence_number: u64,
    pub text_delta: String,
    pub reasoning_delta: String,
    pub reasoning_observed: bool,
    /// 原始 reasoning item 用于后续显式重放；encrypted_content 不转成明文思考。
    pub reasoning_items_json: Vec<String>,
    pub usage: Option<UsageCounts>,
    pub completed_tools: Option<Vec<ToolCall>>,
}

#[derive(Default)]
pub struct ResponsesStream {
    tools: ResponsesToolStream,
    projection: TextProjection,
    usage: Option<Arc<Value>>,
    failed: bool,
    completed: bool,
    finished: bool,
}
impl ResponsesStream {
    pub fn observe(&mut self, data: &str) -> Result<Option<ResponseUpdate>, ResponseProtocolError> {
        if self.failed || self.finished {
            return Err(ResponseProtocolError::Closed);
        }
        let result = self.observe_inner(data);
        self.complete_observation(result)
    }

    /// 仅供已校验原始事件体积的提交层复用，避免同一事件再次解析/分配完整 JSON 树。
    /// 与公开字符串入口共用错误收尾，解析器不能在错误后继续产出候选。
    pub(super) fn observe_value(
        &mut self,
        event: &Value,
    ) -> Result<Option<ResponseUpdate>, ResponseProtocolError> {
        if self.failed || self.finished {
            return Err(ResponseProtocolError::Closed);
        }
        let result = self.observe_value_inner(event);
        self.complete_observation(result)
    }

    fn complete_observation(
        &mut self,
        result: Result<Option<ResponseUpdate>, ResponseProtocolError>,
    ) -> Result<Option<ResponseUpdate>, ResponseProtocolError> {
        if result.is_err() {
            // 已交付的可见片段不能撤回；后续任何候选都必须拒绝。
            self.failed = true;
            self.projection = TextProjection::default();
        }
        result
    }
    fn observe_inner(
        &mut self,
        data: &str,
    ) -> Result<Option<ResponseUpdate>, ResponseProtocolError> {
        if data == "[DONE]" {
            self.tools.observe(data)?;
            return Ok(None);
        }
        if self.completed {
            return Err(ResponseProtocolError::Closed);
        }
        if data.len() > MAX_EVENT_BYTES {
            return Err(ResponseProtocolError::Limit);
        }
        let event: Value =
            serde_json::from_str(data).map_err(|_| ResponseProtocolError::InvalidField)?;
        self.observe_value_inner(&event)
    }
    fn observe_value_inner(
        &mut self,
        event: &Value,
    ) -> Result<Option<ResponseUpdate>, ResponseProtocolError> {
        if self.completed {
            return Err(ResponseProtocolError::Closed);
        }
        if is_unsequenced_out_of_band_event(event) {
            return Ok(None);
        }
        // JSON 只解析一次，身份、顺序、终态和工具组仍由同一个既有核心收束。
        let calls = self.tools.observe_value(event);
        // 失败终态也要把已校验身份的 usage 交给 writer，不能等到传播失败后再读取。
        if matches!(calls, Ok(_) | Err(ToolProtocolError::GenerationFailed))
            && let Some(usage) = event
                .get("response")
                .and_then(|v| v.get("usage"))
                .filter(|v| !v.is_null())
        {
            if !usage.is_object() {
                return Err(ResponseProtocolError::InvalidField);
            }
            let merged = merge_response_usage(self.usage.as_deref().unwrap_or(&Value::Null), usage);
            if serialized_json_len(&merged)? > MAX_EVENT_BYTES {
                return Err(ResponseProtocolError::Limit);
            }
            self.usage = Some(Arc::new(merged));
        }
        let calls = calls?;
        let mut update = self.projection.observe(event, &self.tools)?;
        update.response_id = self.tools.response_id().to_owned();
        update.sequence_number = event["sequence_number"]
            .as_u64()
            .ok_or(ResponseProtocolError::InvalidField)?;
        self.completed = calls.is_some();
        if self.completed {
            update.usage = self.usage.as_deref().and_then(parse_usage);
            update.reasoning_observed |= update
                .usage
                .as_ref()
                .is_some_and(|usage| usage.reasoning_tokens > 0);
        }
        update.completed_tools = calls;
        Ok(Some(update))
    }
    pub(super) fn usage_snapshot(&self) -> Option<Arc<Value>> {
        self.usage.clone()
    }
    pub fn finish(&mut self) -> Result<(), ResponseProtocolError> {
        if self.failed || self.finished {
            return Err(ResponseProtocolError::Closed);
        }
        self.finished = true;
        self.tools.finish()?;
        Ok(())
    }
}

type PartKey = (u32, u8, u32);
#[derive(Default)]
struct TextProjection {
    parts: BTreeMap<PartKey, String>,
    items: BTreeMap<u32, (String, String)>,
    by_id: BTreeMap<String, u32>,
    text: String,
    reasoning: String,
    reasoning_metadata: BTreeMap<u32, String>,
}
impl TextProjection {
    fn observe(
        &mut self,
        event: &Value,
        tools: &ResponsesToolStream,
    ) -> Result<ResponseUpdate, ResponseProtocolError> {
        let mut update = ResponseUpdate::default();
        let kind = string(event, "type")?;
        match kind {
            "response.function_call_arguments.delta" | "response.function_call_arguments.done" => {
                // 中转可能省略 output_item.added，参数事件也必须参与跨类型身份校验。
                if let Some(id) = event
                    .get("item_id")
                    .and_then(Value::as_str)
                    .filter(|id| !id.is_empty())
                {
                    self.bind(index(event, "output_index")?, id, "function_call")?;
                }
            }
            "response.created" | "response.in_progress" | "response.queued" => {
                // 只登记已知身份，不从非终态快照提前发布正文或工具。
                if let Some(output) = event["response"]["output"].as_array() {
                    let indices = snapshot_indices(
                        output,
                        |id| self.by_id.get(id).copied(),
                        |id| tools.call_index(id),
                    )?;
                    for (position, item) in indices.into_iter().zip(output) {
                        if let (Some(id), Some(kind)) = (item["id"].as_str(), item["type"].as_str())
                        {
                            self.bind(position, id, kind)?;
                        }
                    }
                }
            }
            "response.output_text.delta"
            | "response.output_text.done"
            | "response.refusal.delta"
            | "response.refusal.done"
            | "response.reasoning_summary_text.delta"
            | "response.reasoning_summary_text.done"
            | "response.reasoning_text.delta"
            | "response.reasoning_text.done" => {
                let output = index(event, "output_index")?;
                let reasoning = kind.contains("reasoning");
                let summary = kind.contains("summary");
                let refusal = kind.starts_with("response.refusal.");
                let domain = if refusal {
                    3
                } else if summary {
                    1
                } else if reasoning {
                    2
                } else {
                    0
                };
                let part = index(
                    event,
                    if summary {
                        "summary_index"
                    } else {
                        "content_index"
                    },
                )?;
                self.bind(
                    output,
                    string(event, "item_id")?,
                    if reasoning { "reasoning" } else { "message" },
                )?;
                let snapshot = kind.ends_with(".done");
                let text = string(
                    event,
                    if snapshot {
                        if refusal { "refusal" } else { "text" }
                    } else {
                        "delta"
                    },
                )?;
                self.part((output, domain, part), text, snapshot, &mut update)?;
                update.reasoning_observed = reasoning;
            }
            "response.content_part.added"
            | "response.content_part.done"
            | "response.reasoning_summary_part.added"
            | "response.reasoning_summary_part.done" => {
                let output = index(event, "output_index")?;
                let summary = kind.contains("summary");
                let part = index(
                    event,
                    if summary {
                        "summary_index"
                    } else {
                        "content_index"
                    },
                )?;
                let content = event
                    .get("part")
                    .ok_or(ResponseProtocolError::InvalidField)?;
                let content_type = string(content, "type")?;
                let domain = match content_type {
                    "summary_text" if summary => Some(1),
                    "reasoning_text" => Some(2),
                    "output_text" | "text" if !summary => Some(0),
                    "refusal" if !summary => Some(3),
                    _ => None,
                };
                if let Some(domain) = domain {
                    self.bind(
                        output,
                        string(event, "item_id")?,
                        if matches!(domain, 0 | 3) {
                            "message"
                        } else {
                            "reasoning"
                        },
                    )?;
                    self.part(
                        (output, domain, part),
                        string(content, if domain == 3 { "refusal" } else { "text" })?,
                        true,
                        &mut update,
                    )?;
                    update.reasoning_observed = matches!(domain, 1 | 2);
                }
            }
            "response.output_item.added" | "response.output_item.done" => {
                let output = index(event, "output_index")?;
                self.item(
                    output,
                    event
                        .get("item")
                        .ok_or(ResponseProtocolError::InvalidField)?,
                    &mut update,
                )?;
            }
            "response.completed" => {
                let response = &event["response"];
                let output = response.get("output");
                if let Some(output) = output.filter(|v| !v.is_null()) {
                    let output = output
                        .as_array()
                        .ok_or(ResponseProtocolError::InvalidField)?;
                    let indices = snapshot_indices(
                        output,
                        |id| self.by_id.get(id).copied(),
                        |id| tools.call_index(id),
                    )?;
                    let (text, reasoning) = terminal_text(output)?;
                    // part 验证还不足以确认整条文本：终态分段重排或在中间插入
                    // 内容时，不能把新增尾部拼到另一段后面。
                    if !text.is_empty() {
                        missing_suffix(&self.text, &text)?;
                    }
                    if !reasoning.is_empty() {
                        missing_suffix(&self.reasoning, &reasoning)?;
                    }
                    for (output_index, item) in indices.into_iter().zip(output) {
                        self.item(output_index, item, &mut update)?;
                    }
                }
            }
            _ => {}
        }
        Ok(update)
    }
    fn bind(&mut self, output: u32, id: &str, kind: &str) -> Result<(), ResponseProtocolError> {
        if id.trim().is_empty() {
            return Err(ResponseProtocolError::InvalidField);
        }
        if id.len() > MAX_ID_BYTES || kind.len() > MAX_ID_BYTES {
            return Err(ResponseProtocolError::Limit);
        }
        if let Some((old_id, old_kind)) = self.items.get(&output) {
            return if old_id == id && old_kind == kind {
                Ok(())
            } else {
                Err(ResponseProtocolError::IdentityConflict)
            };
        }
        if self.items.len() >= MAX_PARTS {
            return Err(ResponseProtocolError::Limit);
        }
        if self.by_id.contains_key(id) {
            return Err(ResponseProtocolError::IdentityConflict);
        }
        self.items.insert(output, (id.to_owned(), kind.to_owned()));
        self.by_id.insert(id.to_owned(), output);
        Ok(())
    }
    fn part(
        &mut self,
        key: PartKey,
        text: &str,
        snapshot: bool,
        update: &mut ResponseUpdate,
    ) -> Result<(), ResponseProtocolError> {
        if text.len() > MAX_TEXT_BYTES {
            return Err(ResponseProtocolError::Limit);
        }
        // 拒答与普通正文共用可见通道，但同一个 content part 不能在两种类型间改身份。
        if matches!(key.1, 0 | 3) && self.parts.contains_key(&(key.0, 3 - key.1, key.2)) {
            return Err(ResponseProtocolError::IdentityConflict);
        }
        if self.parts.len() >= MAX_PARTS && !self.parts.contains_key(&key) {
            return Err(ResponseProtocolError::Limit);
        }
        let previous = self.parts.entry(key).or_default();
        if text.is_empty() {
            return Ok(());
        }
        let suffix = if snapshot {
            missing_suffix(previous, text)?
        } else {
            text
        };
        if suffix.is_empty() {
            return Ok(());
        }
        let reasoning = matches!(key.1, 1 | 2);
        let emitted = if reasoning {
            &mut self.reasoning
        } else {
            &mut self.text
        };
        let separator = if reasoning && previous.is_empty() && !emitted.is_empty() {
            "\n\n"
        } else {
            ""
        };
        if emitted.len() + separator.len() + suffix.len() > MAX_TEXT_BYTES {
            return Err(ResponseProtocolError::Limit);
        }
        let delta = if reasoning {
            &mut update.reasoning_delta
        } else {
            &mut update.text_delta
        };
        delta.push_str(separator);
        delta.push_str(suffix);
        emitted.push_str(separator);
        emitted.push_str(suffix);
        previous.push_str(suffix);
        Ok(())
    }
    fn item(
        &mut self,
        output: u32,
        item: &Value,
        update: &mut ResponseUpdate,
    ) -> Result<(), ResponseProtocolError> {
        let kind = string(item, "type")?;
        self.bind(output, string(item, "id")?, kind)?;
        let domains: &[(&str, u8)] = match kind {
            "message" => &[("content", 0)],
            "reasoning" => {
                update.reasoning_observed = true;
                &[("summary", 1), ("content", 2)]
            }
            _ => &[],
        };
        for &(field, default_domain) in domains {
            let Some(parts) = item.get(field).filter(|v| !v.is_null()) else {
                continue;
            };
            let parts = parts
                .as_array()
                .ok_or(ResponseProtocolError::InvalidField)?;
            if parts.len() > MAX_PARTS {
                return Err(ResponseProtocolError::Limit);
            }
            for (index, part) in parts.iter().enumerate() {
                let part_type = string(part, "type")?;
                let domain = match part_type {
                    "output_text" | "text" if default_domain == 0 => Some(0),
                    "refusal" if default_domain == 0 => Some(3),
                    "summary_text" if default_domain == 1 => Some(1),
                    "reasoning_text" => Some(2),
                    _ => None,
                };
                if let Some(domain) = domain {
                    self.part(
                        (output, domain, index as u32),
                        string(part, if domain == 3 { "refusal" } else { "text" })?,
                        true,
                        update,
                    )?;
                }
            }
        }
        let encrypted = match item.get("encrypted_content") {
            None | Some(Value::Null) => "",
            Some(Value::String(text)) => text,
            _ => return Err(ResponseProtocolError::InvalidField),
        };
        if kind == "reasoning" && !encrypted.is_empty() {
            let encoded = item.to_string();
            let prior = self.reasoning_metadata.get(&output);
            if prior != Some(&encoded) {
                let size: usize = self
                    .reasoning_metadata
                    .iter()
                    .filter(|(index, _)| **index != output)
                    .map(|(_, value)| value.len())
                    .sum();
                if size + encoded.len() > MAX_TEXT_BYTES {
                    return Err(ResponseProtocolError::Limit);
                }
                self.reasoning_metadata.insert(output, encoded.clone());
                update.reasoning_items_json.push(encoded);
            }
        }
        Ok(())
    }
}

fn string<'a>(value: &'a Value, key: &str) -> Result<&'a str, ResponseProtocolError> {
    value
        .get(key)
        .and_then(Value::as_str)
        .ok_or(ResponseProtocolError::InvalidField)
}
/// 先对整份快照定位，再更新投影。过滤后的列表位置不能覆盖稀疏下标，
/// 同一 ID 或同一目标位置在一份快照中也不能被消费两次。
pub(super) fn snapshot_indices(
    output: &[Value],
    lookup: impl Fn(&str) -> Option<u32>,
    lookup_call: impl Fn(&str) -> Option<u32>,
) -> Result<Vec<u32>, ResponseProtocolError> {
    if output.len() > MAX_PARTS {
        return Err(ResponseProtocolError::Limit);
    }
    let mut ids = BTreeSet::new();
    let mut calls = BTreeSet::new();
    let mut positions = BTreeSet::new();
    let mut indices = Vec::with_capacity(output.len());
    for (ordinal, item) in output.iter().enumerate() {
        let id = item.get("id").and_then(Value::as_str);
        let from_item = id.and_then(&lookup);
        let from_call = if item["type"] == "function_call" {
            let call_id = item
                .get("call_id")
                .and_then(Value::as_str)
                .filter(|id| !id.is_empty());
            if call_id.is_some_and(|id| !calls.insert(id)) {
                return Err(ResponseProtocolError::IdentityConflict);
            }
            call_id.and_then(&lookup_call)
        } else {
            None
        };
        if let (Some(a), Some(b)) = (from_item, from_call)
            && a != b
        {
            return Err(ResponseProtocolError::IdentityConflict);
        }
        let position = from_item.or(from_call).unwrap_or(ordinal as u32);
        if id.is_some_and(|id| !ids.insert(id)) || !positions.insert(position) {
            return Err(ResponseProtocolError::IdentityConflict);
        }
        indices.push(position);
    }
    Ok(indices)
}

fn terminal_text(items: &[Value]) -> Result<(String, String), ResponseProtocolError> {
    let mut text = String::new();
    let mut reasoning = String::new();
    for item in items {
        let kind = string(item, "type")?;
        let fields: &[&str] = match kind {
            "message" => &["content"],
            "reasoning" => &["summary", "content"],
            _ => &[],
        };
        for &field in fields {
            let Some(parts) = item.get(field).filter(|v| !v.is_null()) else {
                continue;
            };
            let parts = parts
                .as_array()
                .ok_or(ResponseProtocolError::InvalidField)?;
            if parts.len() > MAX_PARTS {
                return Err(ResponseProtocolError::Limit);
            }
            for part in parts {
                let part_type = string(part, "type")?;
                let projected = match (kind, part_type) {
                    ("message", "output_text" | "text") => &mut text,
                    ("message", "refusal") => &mut text,
                    ("reasoning", "summary_text" | "reasoning_text") => &mut reasoning,
                    _ => continue,
                };
                let content = string(
                    part,
                    if part_type == "refusal" {
                        "refusal"
                    } else {
                        "text"
                    },
                )?;
                if content.is_empty() {
                    continue;
                }
                let separator = if kind == "reasoning" && !projected.is_empty() {
                    "\n\n"
                } else {
                    ""
                };
                if projected.len() + separator.len() + content.len() > MAX_TEXT_BYTES {
                    return Err(ResponseProtocolError::Limit);
                }
                projected.push_str(separator);
                projected.push_str(content);
            }
        }
    }
    Ok((text, reasoning))
}
fn index(value: &Value, key: &str) -> Result<u32, ResponseProtocolError> {
    value
        .get(key)
        .and_then(Value::as_u64)
        .filter(|v| *v <= i32::MAX as u64)
        .map(|v| v as u32)
        .ok_or(ResponseProtocolError::InvalidField)
}
pub(super) fn missing_suffix<'a>(
    previous: &str,
    snapshot: &'a str,
) -> Result<&'a str, ResponseProtocolError> {
    if let Some(suffix) = snapshot.strip_prefix(previous) {
        Ok(suffix)
    } else if previous.starts_with(snapshot) {
        Ok("")
    } else {
        Err(ResponseProtocolError::TextConflict)
    }
}

#[cfg(test)]
mod tests;
