//! 唯一 writer 的可重建消息快照。规则属于共享核心，快照本身不证明事务或授予工具执行权。
use super::responses::{ResponseProtocolError as Error, missing_suffix, snapshot_indices};
use super::responses_tools::arguments_update;
use serde_json::{Value, json};
use std::collections::BTreeMap;
use std::io;
use std::sync::Arc;

struct CountingWriter(usize);

impl io::Write for CountingWriter {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        self.0 = self.0.saturating_add(buf.len());
        Ok(buf.len())
    }
    fn flush(&mut self) -> io::Result<()> {
        Ok(())
    }
}

pub(super) fn serialized_json_len(value: &Value) -> Result<usize, Error> {
    let mut counter = CountingWriter(0);
    serde_json::to_writer(&mut counter, value).map_err(|_| Error::InvalidField)?;
    Ok(counter.0)
}

const MAX_ITEMS: usize = 1024;
const MAX_BYTES: usize = 16 * 1024 * 1024;

struct OutputItem {
    value: Value,
    bytes: usize,
}

#[derive(Clone)]
pub struct ExecutionProjection {
    response_id: Option<String>,
    sequence: Option<u64>,
    status: &'static str,
    terminal_event: Option<String>,
    // 未变化的 item 共享只读数据；单个 delta 只复制它所属的 item，不复制整段输出。
    items: BTreeMap<u32, Arc<OutputItem>>,
    item_bytes: usize,
    usage: Option<Arc<Value>>,
    usage_updated: bool,
    error_code: Option<String>,
    error_message: Option<String>,
}

impl Default for ExecutionProjection {
    fn default() -> Self {
        Self {
            response_id: None,
            sequence: None,
            status: "SUBMITTING",
            terminal_event: None,
            items: BTreeMap::new(),
            item_bytes: 0,
            usage: None,
            usage_updated: false,
            error_code: None,
            error_message: None,
        }
    }
}

impl ExecutionProjection {
    /// envelope/顺序由同一提交会话验证；这里只编译待写投影，不改变当前已提交快照。
    pub(super) fn advance(
        &self,
        event: &Value,
        response_id: &str,
        sequence: u64,
        usage: Option<Arc<Value>>,
    ) -> Result<Self, Error> {
        let mut next = self.clone();
        next.usage = usage;
        next.usage_updated = event["response"]["usage"].is_object();
        next.response_id = Some(response_id.to_owned());
        next.sequence = Some(sequence);
        let kind = text(event, "type")?;
        let response = event.get("response").filter(|value| !value.is_null());
        if let Some(response) = response {
            if !response.is_object() {
                return Err(Error::InvalidField);
            }
            if let Some(output) = response.get("output").filter(|value| !value.is_null()) {
                let output = output.as_array().ok_or(Error::InvalidField)?;
                // 只索引上一份不可变投影，避免对快照的每一项线性扫描整段历史。
                let mut known = BTreeMap::new();
                let mut calls = BTreeMap::new();
                for (&index, item) in &self.items {
                    if let Some(id) = item.value.get("id").and_then(Value::as_str)
                        && known.insert(id, index).is_some()
                    {
                        return Err(Error::IdentityConflict);
                    }
                    if item.value["type"] == "function_call"
                        && let Some(id) = item
                            .value
                            .get("call_id")
                            .and_then(Value::as_str)
                            .filter(|id| !id.is_empty())
                        && calls.insert(id, index).is_some()
                    {
                        return Err(Error::IdentityConflict);
                    }
                }
                let indices = snapshot_indices(
                    output,
                    |id| known.get(id).copied(),
                    |id| calls.get(id).copied(),
                )?;
                for (index, item) in indices.into_iter().zip(output) {
                    next.merge_item(index, item)?;
                }
            }
        }
        match kind {
            "response.output_item.added" | "response.output_item.done" => {
                next.merge_item(index(event, "output_index")?, &event["item"])?;
            }
            "response.function_call_arguments.delta" | "response.function_call_arguments.done" => {
                let output = index(event, "output_index")?;
                let mut item = next.item(output, "function_call", event)?;
                for (wire, field) in [("item_id", "id"), ("call_id", "call_id"), ("name", "name")] {
                    bind_field(&mut item, field, event.get(wire))?;
                }
                let existing = item.get("arguments").and_then(Value::as_str).unwrap_or("");
                let incoming = text(
                    event,
                    if kind.ends_with(".done") {
                        "arguments"
                    } else {
                        "delta"
                    },
                )?;
                item["arguments"] = if kind.ends_with(".done") {
                    argument_snapshot(existing, incoming)?
                } else {
                    Value::String(merge_text(existing, incoming, false)?)
                };
                next.put_item(output, item)?;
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
                let summary = kind.contains("summary");
                let reasoning = kind.contains("reasoning");
                let refusal = kind.contains("refusal");
                let part = index(
                    event,
                    if summary {
                        "summary_index"
                    } else {
                        "content_index"
                    },
                )?;
                let mut item = next.item(
                    output,
                    if reasoning { "reasoning" } else { "message" },
                    event,
                )?;
                let incoming = text(
                    event,
                    if kind.ends_with(".done") {
                        if refusal { "refusal" } else { "text" }
                    } else {
                        "delta"
                    },
                )?;
                let part_type = if summary {
                    "summary_text"
                } else if reasoning {
                    "reasoning_text"
                } else if refusal {
                    "refusal"
                } else {
                    "output_text"
                };
                let field = if refusal { "refusal" } else { "text" };
                let parts =
                    parts_mut(&mut item, if summary { "summary" } else { "content" }, part)?;
                let content = &mut parts[part as usize];
                if content.is_null() {
                    *content = json!({"type":part_type,field:""});
                }
                let actual_type = text(content, "type")?;
                if actual_type != part_type
                    && !(actual_type == "text" && part_type == "output_text")
                {
                    return Err(Error::IdentityConflict);
                }
                let existing = text(content, field)?;
                content[field] = json!(merge_text(existing, incoming, kind.ends_with(".done"))?);
                next.put_item(output, item)?;
            }
            "response.content_part.added"
            | "response.content_part.done"
            | "response.reasoning_summary_part.added"
            | "response.reasoning_summary_part.done" => {
                let summary = kind.contains("summary");
                let incoming = event
                    .get("part")
                    .filter(|part| part.is_object())
                    .ok_or(Error::InvalidField)?;
                let reasoning = summary || text(incoming, "type")? == "reasoning_text";
                let output = index(event, "output_index")?;
                let part = index(
                    event,
                    if summary {
                        "summary_index"
                    } else {
                        "content_index"
                    },
                )?;
                let mut item = next.item(
                    output,
                    if reasoning { "reasoning" } else { "message" },
                    event,
                )?;
                let parts =
                    parts_mut(&mut item, if summary { "summary" } else { "content" }, part)?;
                parts[part as usize] = merge_part(&parts[part as usize], incoming)?;
                next.put_item(output, item)?;
            }
            _ => {}
        }
        match kind {
            "response.created" => {
                next.status = if response
                    .and_then(|r| r.get("status"))
                    .and_then(Value::as_str)
                    == Some("queued")
                {
                    "QUEUED"
                } else {
                    "IN_PROGRESS"
                }
            }
            "response.queued" => next.status = "QUEUED",
            "response.in_progress" => next.status = "IN_PROGRESS",
            "response.completed" => next.status = "COMPLETED",
            "response.failed" | "response.error" | "error" => next.status = "FAILED",
            "response.incomplete" => next.status = "INCOMPLETE",
            "response.cancelled" => next.status = "CANCELLED",
            _ => {}
        }
        if next.is_terminal() {
            next.terminal_event = Some(kind.to_owned());
            if kind != "response.completed" {
                next.capture_error(event);
            }
        }
        Ok(next)
    }

    fn is_terminal(&self) -> bool {
        matches!(
            self.status,
            "COMPLETED" | "FAILED" | "INCOMPLETE" | "CANCELLED" | "EXPIRED"
        )
    }

    /// 无新观测的普通 delta 不重复投影。终态也交付恢复期间已经确认的累计用量。
    /// None 表示没有更新，显式 JSON null 表示当前计数不足以继续采用旧投影。
    pub fn usage_update(&self) -> Option<Value> {
        if !self.usage_updated && !self.is_terminal() {
            return None;
        }
        let usage = self.usage.as_deref()?;
        if usage.as_object()?.is_empty() {
            return None;
        }
        Some(super::usage::parse_usage(usage).map_or(Value::Null, |counts| counts.snapshot()))
    }

    /// 只给宿主事务构造 message_provider_states；快照不包含授权或成功执行的声明。
    pub fn snapshot(&self) -> Value {
        json!({
            "remoteResponseId": self.response_id,
            "lastAppliedSequence": self.sequence.map_or(-1, |value| value as i64),
            "status": self.status, "isTerminal": self.is_terminal(),
            "terminalEventType": self.terminal_event,
            "outputItems": self.items.values().map(|item| &item.value).collect::<Vec<_>>(),
            "usage": self.usage.as_deref(), "lastErrorCode": self.error_code, "lastErrorMessage": self.error_message,
        })
    }

    fn item(&self, output: u32, kind: &str, event: &Value) -> Result<Value, Error> {
        let mut item = self
            .items
            .get(&output)
            .map(|item| item.value.clone())
            .unwrap_or_else(|| json!({"type":kind}));
        if text(&item, "type")? != kind {
            return Err(Error::IdentityConflict);
        }
        bind_field(&mut item, "id", event.get("item_id"))?;
        Ok(item)
    }

    fn put_item(&mut self, output: u32, item: Value) -> Result<(), Error> {
        if !self.items.contains_key(&output) && self.items.len() >= MAX_ITEMS {
            return Err(Error::Limit);
        }
        let old_size = self.items.get(&output).map_or(0, |item| item.bytes);
        // 零分配统计序列化字节长度，避免每个流式 delta 将整条累积消息序列化为临时 String。
        let new_size = serialized_json_len(&item)?;
        let bytes = self.item_bytes - old_size + new_size;
        if bytes > MAX_BYTES {
            return Err(Error::Limit);
        }
        self.item_bytes = bytes;
        self.items.insert(
            output,
            Arc::new(OutputItem {
                value: item,
                bytes: new_size,
            }),
        );
        Ok(())
    }

    fn merge_item(&mut self, output: u32, incoming: &Value) -> Result<(), Error> {
        if !incoming.is_object() {
            return Err(Error::InvalidField);
        }
        let Some(existing) = self.items.get(&output) else {
            return self.put_item(output, incoming.clone());
        };
        let existing = &existing.value;
        let mut merged = incoming.clone();
        for field in ["type", "id", "call_id", "name"] {
            bind_field(&mut merged, field, existing.get(field))?;
        }
        // item/response 快照可以只包含已知前缀；不能抹掉已经确认并落盘的后续 delta。
        if let Some(previous) = existing.get("arguments").filter(|value| !value.is_null()) {
            let previous = previous.as_str().ok_or(Error::InvalidField)?;
            merged["arguments"] = match merged.get("arguments").filter(|value| !value.is_null()) {
                None => Value::String(previous.to_owned()),
                Some(value) => {
                    let incoming = value.as_str().ok_or(Error::InvalidField)?;
                    if existing.get("type").and_then(Value::as_str) == Some("function_call") {
                        argument_snapshot(previous, incoming)?
                    } else {
                        Value::String(merge_text(previous, incoming, true)?)
                    }
                }
            };
        }
        for field in ["content", "summary"] {
            if let Some(previous) = existing.get(field).filter(|value| !value.is_null()) {
                let previous = previous.as_array().ok_or(Error::InvalidField)?;
                let mut parts = match merged.get(field).filter(|value| !value.is_null()) {
                    None => Vec::new(),
                    Some(value) => value.as_array().ok_or(Error::InvalidField)?.clone(),
                };
                if previous.len().max(parts.len()) > MAX_ITEMS {
                    return Err(Error::Limit);
                }
                for (index, old) in previous.iter().enumerate() {
                    if index >= parts.len() {
                        parts.push(old.clone());
                    } else if !old.is_null() {
                        parts[index] = merge_part(old, &parts[index])?;
                    }
                }
                merged[field] = json!(parts);
            }
        }
        // encrypted reasoning 等未被快照重复提供的真实 metadata 仍需用于历史回放。
        let merged_map = merged.as_object_mut().ok_or(Error::InvalidField)?;
        for (key, value) in existing.as_object().ok_or(Error::InvalidField)? {
            merged_map.entry(key).or_insert_with(|| value.clone());
        }
        self.put_item(output, merged)
    }

    fn capture_error(&mut self, event: &Value) {
        let response = event.get("response");
        let error = event
            .get("error")
            .filter(|value| value.is_object())
            .or_else(|| {
                response
                    .and_then(|value| value.get("error"))
                    .filter(|value| value.is_object())
            })
            .or_else(|| {
                response
                    .and_then(|value| value.get("incomplete_details"))
                    .filter(|value| value.is_object())
            });
        let status = response.and_then(|value| value.get("status"));
        self.error_code =
            nonempty(error.and_then(|value| value.get("code"))).or_else(|| nonempty(status));
        self.error_message = nonempty(error.and_then(|value| value.get("message")))
            .or_else(|| nonempty(error.and_then(|value| value.get("reason"))))
            .or_else(|| nonempty(status));
    }
}

fn nonempty(value: Option<&Value>) -> Option<String> {
    let value = value.filter(|value| !value.is_null())?;
    let text = value
        .as_str()
        .map(str::to_owned)
        .unwrap_or_else(|| value.to_string());
    let text = text.trim();
    (!text.is_empty()).then(|| text.to_owned())
}
fn text<'a>(value: &'a Value, field: &str) -> Result<&'a str, Error> {
    value
        .get(field)
        .and_then(Value::as_str)
        .ok_or(Error::InvalidField)
}
fn index(value: &Value, field: &str) -> Result<u32, Error> {
    value
        .get(field)
        .and_then(Value::as_u64)
        .filter(|value| *value <= i32::MAX as u64)
        .map(|value| value as u32)
        .ok_or(Error::InvalidField)
}
fn bind_field(target: &mut Value, field: &str, incoming: Option<&Value>) -> Result<(), Error> {
    let Some(incoming) = incoming.filter(|value| !value.is_null()) else {
        return Ok(());
    };
    let value = incoming
        .as_str()
        .filter(|value| !value.trim().is_empty())
        .ok_or(Error::InvalidField)?;
    if let Some(previous) = target.get(field).filter(|value| !value.is_null())
        && previous.as_str() != Some(value)
    {
        return Err(Error::IdentityConflict);
    }
    target[field] = json!(value);
    Ok(())
}
// 与工具组共用精确 JSON 比较。等价快照沿用已收集原文，不能把普通正文也按 JSON 合并。
fn argument_snapshot(previous: &str, incoming: &str) -> Result<Value, Error> {
    Ok(Value::String(
        arguments_update(previous, incoming)?
            .unwrap_or(previous)
            .to_owned(),
    ))
}

fn merge_text(previous: &str, incoming: &str, snapshot: bool) -> Result<String, Error> {
    let suffix = if snapshot {
        missing_suffix(previous, incoming)?
    } else {
        incoming
    };
    if previous.len().saturating_add(suffix.len()) > 4 * 1024 * 1024 {
        return Err(Error::Limit);
    }
    Ok(format!("{previous}{suffix}"))
}
fn parts_mut<'a>(
    item: &'a mut Value,
    field: &str,
    index: u32,
) -> Result<&'a mut Vec<Value>, Error> {
    if index as usize >= MAX_ITEMS {
        return Err(Error::Limit);
    }
    let array = item
        .as_object_mut()
        .ok_or(Error::InvalidField)?
        .entry(field)
        .or_insert_with(|| json!([]));
    // 原协议 decoder 将可选 null 数组视为尚未提供；首个 delta 不能因此被错误拒绝。
    if array.is_null() {
        *array = json!([]);
    }
    let array = array.as_array_mut().ok_or(Error::InvalidField)?;
    array.resize(array.len().max(index as usize + 1), Value::Null);
    Ok(array)
}
fn merge_part(previous: &Value, incoming: &Value) -> Result<Value, Error> {
    if previous.is_null() {
        return Ok(incoming.clone());
    }
    if incoming.is_null() {
        return Ok(previous.clone());
    }
    let mut merged = incoming.clone();
    bind_field(&mut merged, "type", previous.get("type"))?;
    for field in ["text", "refusal"] {
        if let Some(previous) = previous.get(field) {
            let previous = previous.as_str().ok_or(Error::InvalidField)?;
            merged[field] = json!(match incoming.get(field) {
                None => previous.to_owned(),
                Some(value) =>
                    merge_text(previous, value.as_str().ok_or(Error::InvalidField)?, true)?,
            });
        }
    }
    for (key, value) in previous.as_object().ok_or(Error::InvalidField)? {
        merged
            .as_object_mut()
            .ok_or(Error::InvalidField)?
            .entry(key)
            .or_insert_with(|| value.clone());
    }
    Ok(merged)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::assistant::committed_responses::{CommitError, CommittedResponsesStream};

    fn event(sequence: u64, kind: &str, extra: Value) -> String {
        let mut value = json!({"type":kind,"sequence_number":sequence,"response_id":"r"});
        value
            .as_object_mut()
            .unwrap()
            .extend(extra.as_object().unwrap().clone());
        value.to_string()
    }
    fn created() -> String {
        event(
            0,
            "response.created",
            json!({"response":{"id":"r","status":"queued"}}),
        )
    }
    fn delta(sequence: u64, text: &str) -> String {
        event(
            sequence,
            "response.output_text.delta",
            json!({"item_id":"m","output_index":0,"content_index":0,"delta":text}),
        )
    }
    fn commit(stream: &mut CommittedResponsesStream, raw: &str) {
        let receipt = stream.prepare(raw).unwrap();
        stream.confirm(&receipt, false).unwrap();
    }

    #[test]
    fn durable_candidate_waits_for_receipt_and_abandon_keeps_committed_text() {
        let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
        commit(&mut stream, &created());
        let receipt = stream.prepare(&delta(1, "中😀")).unwrap();
        assert_eq!(
            stream.pending_projection().unwrap().snapshot()["outputItems"][0]["content"][0]["text"],
            "中😀"
        );
        assert_eq!(
            stream.committed_projection().snapshot()["outputItems"],
            json!([])
        );
        stream.confirm(&receipt, false).unwrap();
        let before = stream.committed_projection().snapshot();
        stream.prepare(&delta(2, "uncommitted")).unwrap();
        stream.abandon();
        assert_eq!(stream.committed_projection().snapshot(), before);
        assert_eq!(
            stream.prepare(&delta(2, "retry")).unwrap_err(),
            CommitError::Closed
        );
    }

    #[test]
    fn replay_restores_middle_deltas_without_republishing_and_continues_same_response() {
        let history = [created(), delta(1, "ha"), delta(2, "ha")];
        let mut source = CommittedResponsesStream::new("execution".into()).unwrap();
        let mut restored = CommittedResponsesStream::new("execution".into()).unwrap();
        for raw in history {
            let receipt = source.prepare(&raw).unwrap();
            source.confirm(&receipt, false).unwrap();
            restored.replay_committed(&raw, &receipt).unwrap();
        }
        assert_eq!(
            source.committed_projection().snapshot(),
            restored.committed_projection().snapshot()
        );
        assert_eq!(
            restored.committed_projection().snapshot()["outputItems"][0]["content"][0]["text"],
            "haha"
        );
        let receipt = restored.prepare(&delta(3, "next")).unwrap();
        assert_eq!(
            restored
                .confirm(&receipt, false)
                .unwrap()
                .unwrap()
                .text_delta,
            "next"
        );
    }

    #[test]
    fn failure_terminal_is_durable_and_readonly_restore_does_not_deny_commit() {
        let mut source = CommittedResponsesStream::new("execution".into()).unwrap();
        let mut restored = CommittedResponsesStream::new("execution".into()).unwrap();
        let first = source.prepare(&created()).unwrap();
        source.confirm(&first, false).unwrap();
        restored.replay_committed(&created(), &first).unwrap();
        let failed = event(
            1,
            "response.incomplete",
            json!({"response":{"id":"r","status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},"usage":{"output_tokens":12}}}),
        );
        let receipt = source.prepare(&failed).unwrap();
        assert!(source.confirm(&receipt, false).is_err());
        restored.replay_committed(&failed, &receipt).unwrap();
        let snapshot = restored.committed_projection().snapshot();
        assert_eq!(snapshot, source.committed_projection().snapshot());
        assert_eq!(snapshot["status"], "INCOMPLETE");
        assert_eq!(snapshot["lastErrorMessage"], "max_output_tokens");
        assert_eq!(snapshot["usage"]["output_tokens"], 12);
        assert_eq!(
            restored.prepare(&delta(2, "unsafe")).unwrap_err(),
            CommitError::Closed
        );
    }

    #[test]
    fn sparse_parts_snapshots_metadata_and_refusals_remain_exact() {
        let base = ExecutionProjection::default();
        let item = json!({"type":"response.output_item.added","output_index":2,"item":{"type":"reasoning","id":"thought","encrypted_content":"opaque","summary":[]}});
        let state = base.advance(&item, "r", 0, None).unwrap();
        let summary = json!({"type":"response.reasoning_summary_text.delta","output_index":2,"item_id":"thought","summary_index":1,"delta":"分析"});
        let state = state.advance(&summary, "r", 1, None).unwrap();
        let summary_done = json!({"type":"response.reasoning_summary_text.done","output_index":2,"item_id":"thought","summary_index":1,"text":"分析完成"});
        let state = state.advance(&summary_done, "r", 2, None).unwrap();
        let shortened = json!({"type":"response.output_item.done","output_index":2,"item":{"type":"reasoning","id":"thought","summary":[null,{"type":"summary_text","text":"分析"}]}});
        let state = state.advance(&shortened, "r", 3, None).unwrap();
        assert_eq!(
            state.snapshot()["outputItems"][0]["encrypted_content"],
            "opaque"
        );
        assert_eq!(
            state.snapshot()["outputItems"][0]["summary"][1]["text"],
            "分析完成"
        );
        let refusal = json!({"type":"response.refusal.delta","output_index":5,"item_id":"m","content_index":0,"delta":"拒绝"});
        let next = state.advance(&refusal, "r", 4, None).unwrap();
        assert_eq!(
            next.snapshot()["outputItems"][1]["content"][0]["refusal"],
            "拒绝"
        );
        assert!(Arc::ptr_eq(
            state.items.get(&2).unwrap(),
            next.items.get(&2).unwrap()
        ));
        assert_eq!(
            next.item_bytes,
            next.items.values().map(|item| item.bytes).sum::<usize>()
        );
        assert_eq!(base.snapshot()["outputItems"], json!([]));
    }

    #[test]
    fn conflicting_snapshots_and_part_limits_do_not_modify_committed_projection() {
        let event = json!({"type":"response.output_text.delta","output_index":0,"item_id":"m","content_index":0,"delta":"abc"});
        let state = ExecutionProjection::default()
            .advance(&event, "r", 0, None)
            .unwrap();
        let mut conflict = event.clone();
        conflict["type"] = json!("response.output_text.done");
        conflict["text"] = json!("different");
        assert!(matches!(
            state.advance(&conflict, "r", 1, None),
            Err(Error::TextConflict)
        ));
        conflict["type"] = json!("response.output_text.delta");
        conflict["content_index"] = json!(MAX_ITEMS);
        assert!(matches!(
            state.advance(&conflict, "r", 1, None),
            Err(Error::Limit)
        ));
        assert_eq!(state.snapshot()["lastAppliedSequence"], 0);
        assert_eq!(
            state.snapshot()["outputItems"][0]["content"][0]["text"],
            "abc"
        );
    }

    #[test]
    fn duplicate_message_in_one_snapshot_cannot_enter_the_writer_or_release_tools() {
        let message =
            json!({"type":"message","id":"m","content":[{"type":"output_text","text":"one"}]});
        let tool =
            json!({"type":"function_call","id":"f","call_id":"c","name":"echo","arguments":"{}"});
        for (kind, status) in [
            ("response.completed", "completed"),
            ("response.in_progress", "in_progress"),
            ("response.failed", "failed"),
        ] {
            let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
            commit(&mut stream, &created());
            let raw = event(
                1,
                kind,
                json!({"response":{"id":"r","status":status,"output":[message,tool,message]}}),
            );
            assert_eq!(
                stream.prepare(&raw),
                Err(CommitError::Protocol(Error::IdentityConflict))
            );
            assert!(stream.pending_projection().is_err());
            assert_eq!(
                stream.committed_projection().snapshot()["lastAppliedSequence"],
                0
            );
            assert_eq!(stream.prepare(&raw), Err(CommitError::Closed));
        }
    }

    #[test]
    fn argument_only_tool_cannot_borrow_a_message_item_id_at_another_index() {
        let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
        commit(&mut stream, &created());
        commit(&mut stream, &delta(1, "safe"));
        let raw = event(
            2,
            "response.function_call_arguments.done",
            json!({"output_index":3,"item_id":"m","call_id":"c","name":"echo","arguments":"{}"}),
        );
        assert_eq!(
            stream.prepare(&raw),
            Err(CommitError::Protocol(Error::IdentityConflict))
        );
        assert!(stream.pending_projection().is_err());
        assert_eq!(
            stream.committed_projection().snapshot()["lastAppliedSequence"],
            1
        );
    }

    #[test]
    fn filtered_terminal_links_by_call_id_before_item_id_arrives() {
        let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
        commit(&mut stream, &created());
        commit(&mut stream, &delta(1, "visible"));
        let args = event(
            2,
            "response.function_call_arguments.done",
            json!({"output_index":7,"call_id":"c","name":"echo","arguments":"{}"}),
        );
        commit(&mut stream, &args);
        let raw = event(
            3,
            "response.completed",
            json!({"response":{"id":"r","status":"completed","output":[{"type":"function_call","id":"late","call_id":"c","name":"echo","arguments":"{}"}]}}),
        );
        let receipt = stream.prepare(&raw).unwrap();
        let update = stream.confirm(&receipt, false).unwrap().unwrap();
        assert_eq!(update.completed_tools.unwrap()[0].output_index, 7);
        let state = stream.committed_projection();
        assert_eq!(state.items.len(), 2);
        assert_eq!(state.items[&7].value["id"], "late");
        assert_eq!(state.items[&0].value["id"], "m");
    }

    #[test]
    fn filtered_terminal_tool_keeps_position_from_in_progress_snapshot() {
        let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
        commit(&mut stream, &created());
        let tool =
            json!({"type":"function_call","id":"f","call_id":"c","name":"echo","arguments":"{}"});
        let before = event(
            1,
            "response.in_progress",
            json!({"response":{"id":"r","output":[{"type":"message","id":"m","content":[]},tool]}}),
        );
        commit(&mut stream, &before);
        let raw = event(
            2,
            "response.completed",
            json!({"response":{"id":"r","status":"completed","output":[tool]}}),
        );
        let receipt = stream.prepare(&raw).unwrap();
        let update = stream.confirm(&receipt, false).unwrap().unwrap();
        assert_eq!(update.completed_tools.unwrap()[0].output_index, 1);
        assert_eq!(stream.committed_projection().items[&1].value["id"], "f");
    }

    #[test]
    fn full_snapshot_reordering_preserves_slots_and_rejects_target_collisions() {
        let output: Vec<_> = (0..MAX_ITEMS)
            .map(|id| json!({"id":format!("m{id}"),"type":"message","content":[]}))
            .collect();
        let start = json!({"type":"response.in_progress","response":{"output":output}});
        let state = ExecutionProjection::default()
            .advance(&start, "r", 0, None)
            .unwrap();
        let reversed: Vec<_> = output.iter().rev().collect();
        let terminal = json!({"type":"response.completed","response":{"output":reversed}});
        let end = state.advance(&terminal, "r", 1, None).unwrap();
        assert_eq!(end.snapshot()["outputItems"], json!(output));
        let conflict = json!({"type":"response.completed","response":{"output":[output[1],{"type":"message","id":"new","content":[]}]}});
        assert!(matches!(
            state.advance(&conflict, "r", 1, None),
            Err(Error::IdentityConflict)
        ));
    }

    #[test]
    fn filtered_terminal_output_uses_existing_identity_instead_of_array_offset() {
        let event = json!({"type":"response.output_text.delta","output_index":7,"item_id":"m","content_index":0,"delta":"abc"});
        let state = ExecutionProjection::default()
            .advance(&event, "r", 0, None)
            .unwrap();
        let terminal = json!({"type":"response.completed","response":{"id":"r","output":[{"type":"message","id":"m","content":[{"type":"output_text","text":"abc"}]}]}});
        let state = state.advance(&terminal, "r", 1, None).unwrap();
        assert_eq!(state.items.len(), 1);
        assert!(state.items.contains_key(&7));
        assert_eq!(state.snapshot()["status"], "COMPLETED");
    }

    #[test]
    fn equivalent_tool_snapshots_keep_original_arguments_through_commit_and_replay() {
        let original = r#"{"z":9007199254740993,"a":"中😀"}"#;
        let reordered = r#"{ "a":"中😀", "z":9007199254740993 }"#;
        let item = |args: &str| json!({"type":"function_call","id":"f","call_id":"c","name":"echo","arguments":args});
        let mut live = CommittedResponsesStream::new("execution".into()).unwrap();
        let mut replay = CommittedResponsesStream::new("execution".into()).unwrap();
        for raw in [
            created(),
            event(
                1,
                "response.output_item.added",
                json!({"output_index":4,"item":item("")}),
            ),
            event(
                2,
                "response.function_call_arguments.delta",
                json!({"output_index":4,"item_id":"f","delta":original}),
            ),
            event(
                3,
                "response.function_call_arguments.done",
                json!({"output_index":4,"item_id":"f","arguments":reordered}),
            ),
            event(
                4,
                "response.output_item.done",
                json!({"output_index":4,"item":item(reordered)}),
            ),
            event(
                5,
                "response.completed",
                json!({"response":{"id":"r","status":"completed","output":[item(reordered)]}}),
            ),
        ] {
            let receipt = live.prepare(&raw).unwrap();
            if receipt.sequence_number >= 2 {
                assert_eq!(
                    live.pending_projection().unwrap().snapshot()["outputItems"][0]["arguments"],
                    original
                );
            }
            let update = live.confirm(&receipt, false).unwrap().unwrap();
            if receipt.sequence_number == 5 {
                let tools = update.completed_tools.unwrap();
                assert_eq!(tools.len(), 1);
                assert_eq!(tools[0].arguments, original);
                assert_eq!(tools[0].output_index, 4);
            } else {
                assert!(update.completed_tools.is_none());
            }
            replay.replay_committed(&raw, &receipt).unwrap();
            assert_eq!(
                live.committed_projection().snapshot(),
                replay.committed_projection().snapshot()
            );
        }
        live.finish().unwrap();
        replay.finish().unwrap();
    }

    #[test]
    fn conflicting_tool_snapshot_never_advances_the_writer() {
        for changed in [
            r#"{"n":9007199254740992}"#,
            r#"{"n":"9007199254740993"}"#,
            "{bad",
        ] {
            let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
            commit(&mut stream, &created());
            commit(
                &mut stream,
                &event(
                    1,
                    "response.function_call_arguments.delta",
                    json!({"output_index":0,"item_id":"f","delta":r#"{"n":9007199254740993}"#}),
                ),
            );
            let before = stream.committed_projection().snapshot();
            let done = event(
                2,
                "response.function_call_arguments.done",
                json!({"output_index":0,"item_id":"f","arguments":changed}),
            );
            assert!(matches!(
                stream.prepare(&done),
                Err(CommitError::Protocol(_))
            ));
            assert_eq!(stream.committed_projection().snapshot(), before);
            assert!(stream.pending_projection().is_err());
            assert_eq!(stream.prepare(&done), Err(CommitError::Closed));
        }
    }

    #[test]
    fn optional_null_arrays_and_arguments_follow_the_existing_decoder_contract() {
        let mut stream = CommittedResponsesStream::new("execution".into()).unwrap();
        commit(&mut stream, &created());
        commit(
            &mut stream,
            &event(
                1,
                "response.output_item.added",
                json!({"output_index":0,"item":{"type":"message","id":"m","content":null}}),
            ),
        );
        commit(&mut stream, &delta(2, "text"));
        commit(
            &mut stream,
            &event(
                3,
                "response.output_item.done",
                json!({"output_index":0,"item":{"type":"message","id":"m","content":null}}),
            ),
        );
        assert_eq!(
            stream.committed_projection().snapshot()["outputItems"][0]["content"][0]["text"],
            "text"
        );
        commit(
            &mut stream,
            &event(
                4,
                "response.output_item.added",
                json!({"output_index":1,"item":{"type":"function_call","id":"f","call_id":"call","name":"echo","arguments":null}}),
            ),
        );
        commit(
            &mut stream,
            &event(
                5,
                "response.output_item.done",
                json!({"output_index":1,"item":{"type":"function_call","id":"f","call_id":"call","name":"echo","arguments":"{}"}}),
            ),
        );
        assert_eq!(
            stream.committed_projection().snapshot()["outputItems"][1]["arguments"],
            "{}"
        );
        commit(
            &mut stream,
            &event(
                6,
                "response.output_item.done",
                json!({"output_index":1,"item":{"type":"function_call","id":"f","call_id":"call","name":"echo","arguments":null}}),
            ),
        );
        assert_eq!(
            stream.committed_projection().snapshot()["outputItems"][1]["arguments"],
            "{}"
        );
    }
}
