use serde_json::Value;
use std::collections::{BTreeMap, BTreeSet};
use std::fmt;

const MAX_TOOLS: usize = 128;
const MAX_ARGUMENT_BYTES: usize = 1024 * 1024;
const MAX_GROUP_BYTES: usize = 4 * 1024 * 1024;
const MAX_ID_BYTES: usize = 4096;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ToolCall {
    pub output_index: u32,
    pub call_id: String,
    pub name: String,
    /// 原始参数文本保留；不把重新序列化后的 JSON 作为用户原始内容。
    pub arguments: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ToolProtocolError {
    InvalidField,
    IdentityConflict,
    ArgumentsConflict,
    InvalidArguments,
    MissingTerminalTool,
    DuplicateTerminalTool,
    TerminalMissing,
    GenerationFailed,
    EventSequence,
    Limit,
    Closed,
}
impl fmt::Display for ToolProtocolError {
    fn fmt(&self, output: &mut fmt::Formatter<'_>) -> fmt::Result {
        output.write_str(match self {
            Self::InvalidField => "RESPONSES_TOOL_INVALID_FIELD",
            Self::IdentityConflict => "RESPONSES_TOOL_IDENTITY_CONFLICT",
            Self::ArgumentsConflict => "RESPONSES_TOOL_ARGUMENTS_CONFLICT",
            Self::InvalidArguments => "RESPONSES_TOOL_INVALID_ARGUMENTS",
            Self::MissingTerminalTool => "RESPONSES_TOOL_TERMINAL_OMISSION",
            Self::DuplicateTerminalTool => "RESPONSES_TOOL_TERMINAL_DUPLICATE",
            Self::TerminalMissing => "RESPONSES_TOOL_TERMINAL_MISSING",
            Self::GenerationFailed => "RESPONSES_GENERATION_FAILED",
            Self::EventSequence => "RESPONSES_EVENT_SEQUENCE_INVALID",
            Self::Limit => "RESPONSES_TOOL_LIMIT",
            Self::Closed => "RESPONSES_TOOL_GROUP_CLOSED",
        })
    }
}

/// Codex/代理后端在流中可能夹带不带 sequence_number 的遥测事件（如 codex.rate_limits、
/// codex.response.metadata、responsesapi.websocket_timing）。这些带外事件不改变主序列与工具状态。
pub(super) fn is_unsequenced_out_of_band_event(event: &Value) -> bool {
    let Some(kind) = event.get("type").and_then(Value::as_str) else {
        return false;
    };
    (kind.starts_with("codex.") || kind.starts_with("responsesapi."))
        && event.get("sequence_number").is_none()
}

/// 消费实际 Responses SSE data，只有明确 completed 文档产生可执行组候选。
/// 这不是模型/账本 owner：正文/思考由后续统一 provider decoder 投影。
/// 默认值保持空工具组、未绑定 response、未完成且未失败，首条序号仍由 observe 选择 0/1。
#[derive(Default)]
pub struct ResponsesToolStream {
    group: ResponsesToolGroup,
    response_id: String,
    completed: bool,
    failed: bool,
    next_sequence: Option<u64>,
}
impl ResponsesToolStream {
    pub fn observe(&mut self, data: &str) -> Result<Option<Vec<ToolCall>>, ToolProtocolError> {
        if self.failed {
            return Err(ToolProtocolError::Closed);
        }
        if data == "[DONE]" {
            return if self.completed {
                Ok(None)
            } else {
                self.fail(ToolProtocolError::TerminalMissing)
            };
        }
        if self.completed {
            return self.fail(ToolProtocolError::Closed);
        }
        if data.len() > MAX_GROUP_BYTES {
            return self.fail(ToolProtocolError::Limit);
        }
        let event: Value = match serde_json::from_str(data) {
            Ok(event) => event,
            Err(_) => return self.fail(ToolProtocolError::InvalidField),
        };
        self.observe_value(&event)
    }
    pub(super) fn response_id(&self) -> &str {
        &self.response_id
    }
    pub(super) fn call_index(&self, call_id: &str) -> Option<u32> {
        self.group.by_call.get(call_id).copied()
    }
    pub(super) fn observe_value(
        &mut self,
        event: &Value,
    ) -> Result<Option<Vec<ToolCall>>, ToolProtocolError> {
        if self.failed || self.completed {
            return self.fail(ToolProtocolError::Closed);
        }
        let result = self.observe_inner(event);
        if result.is_err() {
            self.failed = true;
            self.group.discard();
        }
        result
    }
    fn fail<T>(&mut self, error: ToolProtocolError) -> Result<T, ToolProtocolError> {
        self.failed = true;
        self.group.discard();
        Err(error)
    }
    fn observe_inner(&mut self, event: &Value) -> Result<Option<Vec<ToolCall>>, ToolProtocolError> {
        let kind = field(event, "type")?;
        if is_unsequenced_out_of_band_event(event) {
            return Ok(None);
        }
        let sequence = event
            .get("sequence_number")
            .and_then(Value::as_u64)
            .filter(|sequence| *sequence <= i64::MAX as u64)
            .ok_or(ToolProtocolError::EventSequence)?;
        if self
            .next_sequence
            .map_or(sequence > 1, |next| sequence != next)
        {
            return Err(ToolProtocolError::EventSequence);
        }
        self.next_sequence = Some(sequence + 1);
        let response_id = response_identity(event)?;
        if !response_id.is_empty() && self.response_id != response_id {
            if !self.response_id.is_empty() {
                return Err(ToolProtocolError::IdentityConflict);
            }
            self.response_id = response_id.to_owned();
        }
        if self.response_id.is_empty() {
            return Err(ToolProtocolError::InvalidField);
        }
        let index = || {
            event
                .get("output_index")
                .and_then(Value::as_u64)
                .filter(|index| *index <= i32::MAX as u64)
                .map(|index| index as u32)
                .ok_or(ToolProtocolError::InvalidField)
        };
        match kind {
            "response.output_item.added" | "response.output_item.done" => {
                let item = event.get("item").ok_or(ToolProtocolError::InvalidField)?;
                if field(item, "type")? == "function_call" {
                    self.group.item(index()?, item)?;
                }
            }
            "response.function_call_arguments.delta" | "response.function_call_arguments.done" => {
                self.group
                    .arguments(index()?, event, kind.ends_with(".done"))?;
            }
            "response.queued" => {
                self.group.preview(&event["response"]["output"])?;
            }
            "response.created" | "response.in_progress" | "response.completed" => {
                let response = event
                    .get("response")
                    .ok_or(ToolProtocolError::InvalidField)?;
                let identity = field(response, "id")?.trim();
                if identity.trim().is_empty() || identity.len() > MAX_ID_BYTES {
                    return Err(ToolProtocolError::InvalidField);
                }
                if self.response_id != identity {
                    return Err(ToolProtocolError::IdentityConflict);
                }
                if kind == "response.completed" {
                    if field(response, "status")? != "completed" {
                        return Err(ToolProtocolError::GenerationFailed);
                    }
                    let output = match response.get("output") {
                        None | Some(Value::Null) => None,
                        Some(value) => Some(value),
                    };
                    let tools = self.group.complete(output)?;
                    self.completed = true;
                    return Ok(Some(tools));
                }
                self.group.preview(&response["output"])?;
            }
            "response.failed"
            | "response.error"
            | "response.incomplete"
            | "response.cancelled"
            | "error" => {
                return Err(ToolProtocolError::GenerationFailed);
            }
            // 非工具字段由完整 provider decoder 另验，不能用这里的 None 当成整条响应有效。
            value if !value.is_empty() => {}
            _ => return Err(ToolProtocolError::InvalidField),
        }
        Ok(None)
    }
    pub fn finish(&mut self) -> Result<(), ToolProtocolError> {
        if self.failed {
            return Err(ToolProtocolError::Closed);
        }
        if !self.completed {
            return self.fail(ToolProtocolError::TerminalMissing);
        }
        Ok(())
    }
}
impl std::error::Error for ToolProtocolError {}

/// 两处身份都是协议事实，不能让一个有效字段遮住另一个矛盾/损坏字段。
/// 新事件与重复事件共用校验；空字段仍允许沿用同一流已绑定的身份。
pub(super) fn response_identity(event: &Value) -> Result<&str, ToolProtocolError> {
    let nested = match event.get("response") {
        Some(response @ Value::Object(_)) => field(response, "id")?,
        None | Some(Value::Null) => "",
        _ => return Err(ToolProtocolError::InvalidField),
    };
    let nested = nested.trim();
    let direct = field(event, "response_id")?.trim();
    if nested.len() > MAX_ID_BYTES || direct.len() > MAX_ID_BYTES {
        return Err(ToolProtocolError::Limit);
    }
    if !nested.is_empty() && !direct.is_empty() && nested != direct {
        return Err(ToolProtocolError::IdentityConflict);
    }
    if !nested.is_empty() {
        Ok(nested)
    } else {
        Ok(direct)
    }
}

#[derive(Default)]
struct Call {
    item_id: String,
    call_id: String,
    name: String,
    deltas: String,
    snapshot: String,
}

impl Call {
    fn bytes(&self) -> usize {
        self.item_id.len()
            + self.call_id.len()
            + self.name.len()
            + self.deltas.len()
            + self.snapshot.len()
    }
}

enum Observation {
    Preview,
    Item,
    Arguments { snapshot: bool },
}

/// 一条 Responses 的解析状态；仅 completed 后校验完全部调用才能发布组，不执行工具。
#[derive(Default)]
pub struct ResponsesToolGroup {
    calls: BTreeMap<u32, Call>,
    bytes: usize,
    by_item: BTreeMap<String, u32>,
    by_call: BTreeMap<String, u32>,
    closed: bool,
}
impl ResponsesToolGroup {
    /// 非终态整份 output 只保留工具身份和位置。即使携带完整参数，也不能仅依靠
    /// 这份预览在缺失后续工具观测的情况下生成可执行调用。
    fn preview(&mut self, output: &Value) -> Result<(), ToolProtocolError> {
        if let Some(items) = output.as_array() {
            self.merge_output(items, true)?;
        }
        Ok(())
    }

    pub fn item(&mut self, index: u32, item: &Value) -> Result<(), ToolProtocolError> {
        self.update(index, item, Observation::Item)
    }
    pub fn arguments(
        &mut self,
        index: u32,
        event: &Value,
        snapshot: bool,
    ) -> Result<(), ToolProtocolError> {
        self.update(index, event, Observation::Arguments { snapshot })
    }
    fn update(
        &mut self,
        index: u32,
        value: &Value,
        observation: Observation,
    ) -> Result<(), ToolProtocolError> {
        if self.closed {
            return Err(ToolProtocolError::Closed);
        }
        let result = self.update_inner(index, value, observation);
        if result.is_err() {
            self.closed = true;
        }
        result
    }
    fn update_inner(
        &mut self,
        index: u32,
        value: &Value,
        observation: Observation,
    ) -> Result<(), ToolProtocolError> {
        if !value.is_object() || index > i32::MAX as u32 {
            return Err(ToolProtocolError::InvalidField);
        }
        if !self.calls.contains_key(&index) && self.calls.len() >= MAX_TOOLS {
            return Err(ToolProtocolError::Limit);
        }
        let (id_field, text, snapshot) = match observation {
            Observation::Preview => ("id", "", true),
            Observation::Item => ("id", field(value, "arguments")?, true),
            Observation::Arguments { snapshot } => (
                "item_id",
                field(value, if snapshot { "arguments" } else { "delta" })?,
                snapshot,
            ),
        };
        let item_id = field(value, id_field)?;
        let call_id = field(value, "call_id")?;
        let name = field(value, "name")?;
        for identity in [item_id, call_id, name] {
            if identity.len() > MAX_ID_BYTES {
                return Err(ToolProtocolError::Limit);
            }
        }
        let call = self.calls.entry(index).or_default();
        let previous_bytes = call.bytes();
        bind(&mut call.item_id, item_id, index, &mut self.by_item)?;
        bind(&mut call.call_id, call_id, index, &mut self.by_call)?;
        if !name.is_empty() && call.name != name {
            if !call.name.is_empty() {
                return Err(ToolProtocolError::IdentityConflict);
            }
            call.name = name.to_owned();
        }
        if text.len() > MAX_ARGUMENT_BYTES {
            return Err(ToolProtocolError::Limit);
        }
        if snapshot {
            if let Some(update) = arguments_update(&call.snapshot, text)? {
                call.snapshot = update.to_owned();
            }
        } else {
            // delta 重复字符合法，不能用 startsWith/包含猜测去重。
            if call.deltas.len() + text.len() > MAX_ARGUMENT_BYTES {
                return Err(ToolProtocolError::Limit);
            }
            call.deltas.push_str(text);
        }
        // 只有当前调用可变。分片与快照各自占用预算，不能只计最终参数，
        // 也不必为单条 delta 重扫整组。任何失败均关闭组，不允许复用半更新状态。
        self.bytes = self.bytes - previous_bytes + call.bytes();
        if self.bytes > MAX_GROUP_BYTES {
            return Err(ToolProtocolError::Limit);
        }
        Ok(())
    }

    /// 调用者必须先验 Responses completed 终态；缺终态输出传 None 时沿用原已观测组。
    pub fn complete(&mut self, output: Option<&Value>) -> Result<Vec<ToolCall>, ToolProtocolError> {
        if self.closed {
            return Err(ToolProtocolError::Closed);
        }
        let result = self.complete_inner(output);
        // 成功或失败均关闭组，不能在冲突后换快照重新发布可执行调用。
        self.closed = true;
        result
    }
    fn merge_output(&mut self, items: &[Value], preview: bool) -> Result<(), ToolProtocolError> {
        let mut seen = BTreeSet::new();
        for (ordinal, item) in items.iter().enumerate() {
            if field(item, "type")? != "function_call" {
                continue;
            }
            let call_id = field(item, "call_id")?;
            let item_id = field(item, "id")?;
            let index = self
                .by_call
                .get(call_id)
                .or_else(|| self.by_item.get(item_id))
                .copied()
                .unwrap_or(u32::try_from(ordinal).map_err(|_| ToolProtocolError::Limit)?);
            if !seen.insert(index) {
                return Err(if preview {
                    ToolProtocolError::IdentityConflict
                } else {
                    ToolProtocolError::DuplicateTerminalTool
                });
            }
            self.update_inner(
                index,
                item,
                if preview {
                    Observation::Preview
                } else {
                    Observation::Item
                },
            )?;
        }
        if !preview && seen.len() != self.calls.len() {
            return Err(ToolProtocolError::MissingTerminalTool);
        }
        Ok(())
    }
    fn complete_inner(
        &mut self,
        output: Option<&Value>,
    ) -> Result<Vec<ToolCall>, ToolProtocolError> {
        if let Some(output) = output {
            let items = output.as_array().ok_or(ToolProtocolError::InvalidField)?;
            self.merge_output(items, false)?;
        }
        let mut group = Vec::new();
        for (&index, call) in &self.calls {
            if call.call_id.trim().is_empty() || call.name.trim().is_empty() {
                return Err(ToolProtocolError::InvalidField);
            }
            let arguments = arguments_update(&call.deltas, &call.snapshot)?.unwrap_or_else(|| {
                if call.deltas.is_empty() {
                    &call.snapshot
                } else {
                    &call.deltas
                }
            });
            let parsed: Value =
                serde_json::from_str(arguments).map_err(|_| ToolProtocolError::InvalidArguments)?;
            if !parsed.is_object() {
                return Err(ToolProtocolError::InvalidArguments);
            }
            group.push(ToolCall {
                output_index: index,
                call_id: call.call_id.clone(),
                name: call.name.clone(),
                arguments: arguments.to_owned(),
            });
        }
        Ok(group)
    }

    /// failed/incomplete/cancelled 或上层协议失败只撤销解析组，不能发布工具。
    pub fn discard(&mut self) {
        self.closed = true;
        self.calls.clear();
        self.bytes = 0;
        self.by_item.clear();
        self.by_call.clear();
    }
}
fn field<'a>(value: &'a Value, key: &str) -> Result<&'a str, ToolProtocolError> {
    if !value.is_object() {
        return Err(ToolProtocolError::InvalidField);
    }
    match value.get(key) {
        None | Some(Value::Null) => Ok(""),
        Some(Value::String(text)) => Ok(text),
        _ => Err(ToolProtocolError::InvalidField),
    }
}
fn bind(
    current: &mut String,
    new: &str,
    index: u32,
    owners: &mut BTreeMap<String, u32>,
) -> Result<(), ToolProtocolError> {
    if new.is_empty() || current == new {
        return Ok(());
    }
    if !current.is_empty() || owners.contains_key(new) {
        return Err(ToolProtocolError::IdentityConflict);
    }
    *current = new.to_owned();
    owners.insert(new.to_owned(), index);
    Ok(())
}
pub(super) fn arguments_update<'a>(
    previous: &str,
    snapshot: &'a str,
) -> Result<Option<&'a str>, ToolProtocolError> {
    if snapshot.trim().is_empty() || snapshot == previous {
        return Ok(None);
    }
    if previous.trim().is_empty() || snapshot.starts_with(previous) {
        return Ok(Some(snapshot));
    }
    let before = serde_json::from_str::<Value>(previous);
    let after = serde_json::from_str::<Value>(snapshot);
    if let (Ok(before), Ok(after)) = (before, after)
        && before == after
    {
        return Ok(None);
    }
    Err(ToolProtocolError::ArgumentsConflict)
}

#[cfg(test)]
mod tests;
