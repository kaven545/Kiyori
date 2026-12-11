//! 唯一账本的提交确认边界。解析器只持有可重建投影，不存储事件或宣称事务成功。
use super::execution_projection::ExecutionProjection;
use super::responses::{ResponseProtocolError, ResponseUpdate, ResponsesStream};
use super::responses_tools::{ToolProtocolError, response_identity};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::fmt;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct EventCommitIdentity {
    pub local_execution_id: String,
    pub response_id: String,
    pub sequence_number: u64,
    pub event_type: String,
    /// 对宿主提交的原始 JSON 字节计算；确认不能用语义相等的另一个 payload 冒充。
    pub payload_sha256: String,
}

#[derive(Debug, PartialEq, Eq)]
pub enum CommitError {
    Protocol(ResponseProtocolError),
    Pending,
    MissingPending,
    IdentityConflict,
    Closed,
    InvalidEvent,
    InvalidExecution,
}
impl fmt::Display for CommitError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Protocol(error) => error.fmt(out),
            Self::Pending => out.write_str("RESPONSES_COMMIT_PENDING"),
            Self::MissingPending => out.write_str("RESPONSES_COMMIT_MISSING_PENDING"),
            Self::IdentityConflict => out.write_str("RESPONSES_COMMIT_IDENTITY_CONFLICT"),
            Self::Closed => out.write_str("RESPONSES_COMMIT_CLOSED"),
            Self::InvalidEvent => out.write_str("RESPONSES_COMMIT_INVALID_EVENT"),
            Self::InvalidExecution => out.write_str("RESPONSES_COMMIT_INVALID_EXECUTION"),
        }
    }
}
impl std::error::Error for CommitError {}

struct PendingEvent {
    identity: EventCommitIdentity,
    update: Option<Result<ResponseUpdate, ResponseProtocolError>>,
    projection: ExecutionProjection,
}

/// prepare 只返回待写事件身份；确认唯一 writer 已提交后才能取正文/用量/工具候选。
/// 写入失败、取消或结果未知时必须 abandon，再从该 writer 的已提交事件重建。
pub struct CommittedResponsesStream {
    local_execution_id: String,
    stream: ResponsesStream,
    pending: Option<PendingEvent>,
    committed: Option<EventCommitIdentity>,
    projection: ExecutionProjection,
    closed: bool,
}
impl CommittedResponsesStream {
    pub fn new(local_execution_id: String) -> Result<Self, CommitError> {
        if local_execution_id.trim().is_empty() || local_execution_id.len() > 4096 {
            return Err(CommitError::InvalidExecution);
        }
        Ok(Self {
            local_execution_id,
            stream: ResponsesStream::default(),
            pending: None,
            committed: None,
            projection: ExecutionProjection::default(),
            closed: false,
        })
    }
    pub fn prepare(&mut self, payload: &str) -> Result<EventCommitIdentity, CommitError> {
        if self.closed {
            return Err(CommitError::Closed);
        }
        if self.pending.is_some() {
            return Err(CommitError::Pending);
        }
        // [DONE] 不是 durable provider 事件，不允许用它推进事务游标。
        if payload == "[DONE]" || payload.len() > 4 * 1024 * 1024 {
            self.abandon();
            return Err(CommitError::InvalidEvent);
        }
        let parsed: Value = match serde_json::from_str(payload) {
            Ok(value) => value,
            Err(_) => {
                self.abandon();
                return Err(CommitError::InvalidEvent);
            }
        };
        let event_type = match parsed.get("type").and_then(Value::as_str) {
            Some(value) if !value.trim().is_empty() && value.len() <= 4096 => value.to_owned(),
            _ => {
                self.abandon();
                return Err(CommitError::InvalidEvent);
            }
        };
        let sequence = parsed
            .get("sequence_number")
            .and_then(Value::as_u64)
            .filter(|sequence| *sequence <= i64::MAX as u64);
        let Some(sequence) = sequence else {
            self.abandon();
            return Err(CommitError::InvalidEvent);
        };
        if let Some(cursor) = self
            .committed
            .as_ref()
            .filter(|cursor| sequence <= cursor.sequence_number)
        {
            // 重复只能交给唯一 writer 核对其已存原字节；本核心没有第二份历史账本。
            let expected_response_id = cursor.response_id.clone();
            let response_id = match response_identity(&parsed) {
                Ok("") => expected_response_id.clone(),
                Ok(value) => value.to_owned(),
                Err(error) => {
                    self.abandon();
                    return Err(if error == ToolProtocolError::IdentityConflict {
                        CommitError::IdentityConflict
                    } else {
                        CommitError::InvalidEvent
                    });
                }
            };
            if response_id != expected_response_id {
                self.abandon();
                return Err(CommitError::IdentityConflict);
            }
            let identity = self.identity(response_id, sequence, event_type, payload);
            self.pending = Some(PendingEvent {
                identity: identity.clone(),
                update: None,
                projection: self.projection.clone(),
            });
            return Ok(identity);
        }
        let (response_id, sequence_number, update) = match self.stream.observe_value(&parsed) {
            Ok(Some(update)) => (
                update.response_id.clone(),
                update.sequence_number,
                Ok(update),
            ),
            Ok(None) => {
                self.abandon();
                return Err(CommitError::InvalidEvent);
            }
            Err(error @ ResponseProtocolError::Tools(ToolProtocolError::GenerationFailed))
                if matches!(
                    event_type.as_str(),
                    "response.failed"
                        | "response.error"
                        | "response.incomplete"
                        | "response.cancelled"
                        | "error"
                ) =>
            {
                // 失败终态也必须先落唯一账本；其身份/序号已由同一 decoder 校验。
                // confirm 后才向调用者抛出失败，且始终没有工具/成功候选。
                let response_id = match response_identity(&parsed) {
                    Ok("") => self
                        .committed
                        .as_ref()
                        .map(|identity| identity.response_id.clone()),
                    Ok(value) => Some(value.to_owned()),
                    Err(_) => {
                        self.abandon();
                        return Err(CommitError::InvalidEvent);
                    }
                };
                let Some(response_id) = response_id else {
                    self.abandon();
                    return Err(CommitError::InvalidEvent);
                };
                let Some(sequence) = parsed.get("sequence_number").and_then(Value::as_u64) else {
                    self.abandon();
                    return Err(CommitError::InvalidEvent);
                };
                (response_id, sequence, Err(error))
            }
            Err(error) => {
                self.abandon();
                return Err(CommitError::Protocol(error));
            }
        };
        let identity = self.identity(response_id, sequence_number, event_type, payload);
        let projection = match self.projection.advance(
            &parsed,
            &identity.response_id,
            identity.sequence_number,
            self.stream.usage_snapshot(),
        ) {
            Ok(value) => value,
            Err(error) => {
                self.abandon();
                return Err(CommitError::Protocol(error));
            }
        };
        self.pending = Some(PendingEvent {
            identity: identity.clone(),
            update: Some(update),
            projection,
        });
        Ok(identity)
    }

    fn identity(
        &self,
        response_id: String,
        sequence_number: u64,
        event_type: String,
        payload: &str,
    ) -> EventCommitIdentity {
        EventCommitIdentity {
            local_execution_id: self.local_execution_id.clone(),
            response_id,
            sequence_number,
            event_type,
            payload_sha256: Sha256::digest(payload.as_bytes())
                .iter()
                .map(|byte| format!("{byte:02x}"))
                .collect(),
        }
    }

    /// 参数必须取自唯一 writer 的成功结果，不能把 prepare 返回值直接当提交证明。
    /// 无匹配确认时终止当前投影，禁止继续使用已经推进的候选解析状态。
    pub fn confirm(
        &mut self,
        receipt: &EventCommitIdentity,
        duplicate: bool,
    ) -> Result<Option<ResponseUpdate>, CommitError> {
        if self.closed {
            return Err(CommitError::Closed);
        }
        let Some(pending) = self.pending.take() else {
            return Err(CommitError::MissingPending);
        };
        if &pending.identity != receipt || (pending.update.is_none() && !duplicate) {
            self.abandon();
            return Err(CommitError::IdentityConflict);
        }
        if pending.update.is_some() {
            self.committed = Some(pending.identity);
            self.projection = pending.projection;
        }
        match pending.update {
            None => Ok(None),
            Some(Ok(update)) => Ok(if duplicate { None } else { Some(update) }),
            Some(Err(error)) => {
                self.abandon();
                Err(CommitError::Protocol(error))
            }
        }
    }

    /// 恢复只读重放宿主确认已提交的原始事件；旧片段不向 UI 或工具队列再次发布。
    pub fn replay_committed(
        &mut self,
        payload: &str,
        receipt: &EventCommitIdentity,
    ) -> Result<(), CommitError> {
        let ordered = self
            .committed
            .as_ref()
            .map_or(receipt.sequence_number <= 1, |cursor| {
                receipt.sequence_number == cursor.sequence_number + 1
            });
        if !ordered {
            self.abandon();
            return Err(CommitError::IdentityConflict);
        }
        let candidate = self.prepare(payload)?;
        if &candidate != receipt {
            self.abandon();
            return Err(CommitError::IdentityConflict);
        }
        match self.confirm(receipt, true) {
            // 失败终态本身是已提交事实；恢复它不再次发布失败/工具，也不否认历史事务成功。
            Ok(_)
            | Err(CommitError::Protocol(ResponseProtocolError::Tools(
                ToolProtocolError::GenerationFailed,
            ))) => Ok(()),
            Err(error) => Err(error),
        }
    }

    pub fn committed_cursor(&self) -> Option<&EventCommitIdentity> {
        self.committed.as_ref()
    }

    /// 此候选仅用于唯一 writer 构造事务内容，不能作为已提交或可执行的证明。
    pub fn pending_projection(&self) -> Result<&ExecutionProjection, CommitError> {
        self.pending
            .as_ref()
            .map(|pending| &pending.projection)
            .ok_or(CommitError::MissingPending)
    }

    pub fn committed_projection(&self) -> &ExecutionProjection {
        &self.projection
    }

    pub fn abandon(&mut self) {
        self.pending = None;
        self.stream = ResponsesStream::default();
        self.closed = true;
    }

    pub fn finish(&mut self) -> Result<(), CommitError> {
        if self.closed {
            return Err(CommitError::Closed);
        }
        if self.pending.is_some() {
            return Err(CommitError::Pending);
        }
        self.closed = true;
        self.stream.finish().map_err(CommitError::Protocol)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn duplicate_events_cannot_hide_conflicting_or_malformed_identity_aliases() {
        for remote in [serde_json::json!("other"), serde_json::json!(42)] {
            let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
            let created =
                r#"{"type":"response.created","sequence_number":0,"response":{"id":"r"}}"#;
            let receipt = stream.prepare(created).unwrap();
            stream.confirm(&receipt, false).unwrap();
            let mut corrupt: Value = serde_json::from_str(created).unwrap();
            corrupt["response_id"] = remote;
            assert!(stream.prepare(&corrupt.to_string()).is_err());
            assert_eq!(stream.committed_cursor(), Some(&receipt));
            assert_eq!(
                stream.pending_projection().err(),
                Some(CommitError::MissingPending)
            );
            assert_eq!(stream.prepare(created), Err(CommitError::Closed));
        }
    }
    #[test]
    fn zero_and_legacy_origins_replay_the_exact_committed_cursor_without_renumbering() {
        for origin in [0, 1] {
            let created = serde_json::json!({"type":"response.created","sequence_number":origin,"response":{"id":"r"}}).to_string();
            let mut original = CommittedResponsesStream::new("exec".into()).unwrap();
            let receipt = original.prepare(&created).unwrap();
            assert_eq!(receipt.sequence_number, origin);
            original.confirm(&receipt, false).unwrap();
            assert_eq!(original.committed_cursor().unwrap().sequence_number, origin);
            let mut restored = CommittedResponsesStream::new("exec".into()).unwrap();
            restored.replay_committed(&created, &receipt).unwrap();
            let terminal = serde_json::json!({"type":"response.completed","sequence_number":origin+1,"response":{"id":"r","status":"completed","output":[]}}).to_string();
            let receipt = restored.prepare(&terminal).unwrap();
            assert!(
                restored
                    .confirm(&receipt, false)
                    .unwrap()
                    .unwrap()
                    .completed_tools
                    .is_some()
            );
            restored.finish().unwrap();
        }
        let mut gap = CommittedResponsesStream::new("exec".into()).unwrap();
        assert!(
            gap.prepare(r#"{"type":"response.created","sequence_number":2,"response":{"id":"r"}}"#)
                .is_err()
        );
    }
    fn created() -> &'static str {
        r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#
    }
    fn delta() -> &'static str {
        r#"{"type":"response.output_text.delta","sequence_number":2,"response_id":"r","item_id":"m","output_index":0,"content_index":0,"delta":"中😀"}"#
    }
    fn completed() -> &'static str {
        r#"{"type":"response.completed","sequence_number":3,"response":{"id":"r","status":"completed","output":[{"type":"message","id":"m","content":[{"type":"output_text","text":"中😀"}]}]}}"#
    }

    #[test]
    fn candidate_has_no_projection_until_writer_confirms_exact_event() {
        let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
        let first = stream.prepare(created()).unwrap();
        assert!(stream.committed_cursor().is_none());
        assert_eq!(stream.prepare(delta()).unwrap_err(), CommitError::Pending);
        assert_eq!(stream.finish().unwrap_err(), CommitError::Pending);
        stream.confirm(&first, false).unwrap();
        let second = stream.prepare(delta()).unwrap();
        assert_eq!(stream.committed_cursor().unwrap().sequence_number, 1);
        assert_eq!(
            stream.confirm(&second, false).unwrap().unwrap().text_delta,
            "中😀"
        );
        assert_eq!(stream.committed_cursor().unwrap().sequence_number, 2);
        assert!(matches!(
            stream.confirm(&second, false),
            Err(CommitError::MissingPending)
        ));
        let terminal = stream.prepare(completed()).unwrap();
        assert!(
            stream
                .confirm(&terminal, false)
                .unwrap()
                .unwrap()
                .completed_tools
                .is_some()
        );
        stream.finish().unwrap();
    }

    #[test]
    fn duplicate_writer_receipt_never_reemits_or_moves_cursor_back_and_execution_identity_is_bound()
    {
        assert!(CommittedResponsesStream::new(" \n".into()).is_err());
        let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
        let first = stream.prepare(created()).unwrap();
        stream.confirm(&first, false).unwrap();
        let second = stream.prepare(delta()).unwrap();
        assert!(stream.confirm(&second, true).unwrap().is_none());
        let duplicate = stream.prepare(created()).unwrap();
        assert!(stream.confirm(&duplicate, true).unwrap().is_none());
        assert_eq!(stream.committed_cursor().unwrap().sequence_number, 2);
        let mut wrong_execution = stream.prepare(completed()).unwrap();
        wrong_execution.local_execution_id = "other-execution".into();
        assert!(matches!(
            stream.confirm(&wrong_execution, false),
            Err(CommitError::IdentityConflict)
        ));
        let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
        let first = stream.prepare(created()).unwrap();
        stream.confirm(&first, false).unwrap();
        let old = stream.prepare(created()).unwrap();
        assert!(matches!(
            stream.confirm(&old, false),
            Err(CommitError::IdentityConflict)
        ));
    }

    #[test]
    fn write_failure_unknown_or_wrong_receipt_cannot_publish_or_advance_cursor() {
        for field in 0..4 {
            let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
            let receipt = stream.prepare(created()).unwrap();
            stream.confirm(&receipt, false).unwrap();
            let mut receipt = stream.prepare(delta()).unwrap();
            match field {
                0 => receipt.response_id = "other".into(),
                1 => receipt.sequence_number = 3,
                2 => receipt.event_type = "response.completed".into(),
                _ => receipt.payload_sha256 = "other".into(),
            }
            assert!(matches!(
                stream.confirm(&receipt, false),
                Err(CommitError::IdentityConflict)
            ));
            assert_eq!(stream.committed_cursor().unwrap().sequence_number, 1);
            assert_eq!(stream.prepare(delta()).unwrap_err(), CommitError::Closed);
        }
        let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
        stream.prepare(created()).unwrap();
        stream.abandon();
        assert!(stream.committed_cursor().is_none());
        assert!(matches!(
            stream.confirm(
                &EventCommitIdentity {
                    local_execution_id: "exec".into(),
                    response_id: "r".into(),
                    sequence_number: 1,
                    event_type: "response.created".into(),
                    payload_sha256: "unknown".into()
                },
                false
            ),
            Err(CommitError::Closed)
        ));
    }

    #[test]
    fn replay_committed_history_restores_projection_without_reemitting_old_text() {
        let mut original = CommittedResponsesStream::new("exec".into()).unwrap();
        let first = original.prepare(created()).unwrap();
        original.confirm(&first, false).unwrap();
        let second = original.prepare(delta()).unwrap();
        original.confirm(&second, false).unwrap();
        let mut restored = CommittedResponsesStream::new("exec".into()).unwrap();
        restored.replay_committed(created(), &first).unwrap();
        restored.replay_committed(delta(), &second).unwrap();
        let terminal = restored.prepare(completed()).unwrap();
        let update = restored.confirm(&terminal, false).unwrap().unwrap();
        assert_eq!(update.text_delta, "");
        assert_eq!(update.completed_tools, Some(vec![]));
        restored.finish().unwrap();
        let mut corrupt = CommittedResponsesStream::new("exec".into()).unwrap();
        assert!(matches!(
            corrupt.replay_committed(&format!("{} ", created()), &first),
            Err(CommitError::IdentityConflict)
        ));
        let mut reordered = CommittedResponsesStream::new("exec".into()).unwrap();
        assert!(matches!(
            reordered.replay_committed(delta(), &second),
            Err(CommitError::IdentityConflict)
        ));
        let mut repeated = CommittedResponsesStream::new("exec".into()).unwrap();
        repeated.replay_committed(created(), &first).unwrap();
        assert!(matches!(
            repeated.replay_committed(created(), &first),
            Err(CommitError::IdentityConflict)
        ));
    }

    #[test]
    fn generation_failure_is_persistable_and_only_reported_after_commit_without_tools() {
        for kind in [
            "response.failed",
            "response.incomplete",
            "response.cancelled",
            "response.error",
            "error",
        ] {
            let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
            let first = stream.prepare(created()).unwrap();
            stream.confirm(&first, false).unwrap();
            let payload = serde_json::json!({"type":kind,"sequence_number":2,"response_id":"r",
                "error":{"code":"failed","message":"fixture"}})
            .to_string();
            let terminal = stream.prepare(&payload).unwrap();
            assert_eq!(stream.committed_cursor().unwrap().sequence_number, 1);
            assert!(matches!(
                stream.confirm(&terminal, false),
                Err(CommitError::Protocol(ResponseProtocolError::Tools(
                    ToolProtocolError::GenerationFailed
                )))
            ));
            assert_eq!(stream.committed_cursor().unwrap().sequence_number, 2);
            assert_eq!(
                stream.prepare(completed()).unwrap_err(),
                CommitError::Closed
            );
        }
        // 错误类型本身不能豁免响应身份或序号校验。
        for payload in [
            r#"{"type":"response.failed","sequence_number":3,"response_id":"r"}"#,
            r#"{"type":"response.failed","sequence_number":2,"response_id":"other"}"#,
        ] {
            let mut stream = CommittedResponsesStream::new("exec".into()).unwrap();
            let first = stream.prepare(created()).unwrap();
            stream.confirm(&first, false).unwrap();
            assert!(stream.prepare(payload).is_err());
            assert_eq!(stream.committed_cursor().unwrap().sequence_number, 1);
        }
    }
}
