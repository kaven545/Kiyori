//! 请求失败与恢复决策。只解释宿主已确认事实，不执行网络，不持有第二份账本。
use std::fmt;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SubmissionAction {
    RetryExplicitRejection,
    Fail,
    SubmissionUnknown,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ResumeAction {
    RetrySameResponse,
    Fail,
    Expire,
}

/// 只有显式 429 拒绝支持 POST 策略重试；超时、冲突与服务端错误可能已创建响应。
pub fn classify_submission(status: u16) -> SubmissionAction {
    match status {
        429 => SubmissionAction::RetryExplicitRejection,
        408 | 409 | 500..=599 => SubmissionAction::SubmissionUnknown,
        _ => SubmissionAction::Fail,
    }
}

/// 已知响应只重试同一 GET；404/410 不能替换成新 POST。
pub fn classify_resume(status: u16) -> ResumeAction {
    match status {
        404 | 410 => ResumeAction::Expire,
        408 | 409 | 429 | 500..=599 => ResumeAction::RetrySameResponse,
        _ => ResumeAction::Fail,
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ResumeError {
    MissingResponseIdentity,
    UncommittedSequence,
    IdentityLimit,
}

impl fmt::Display for ResumeError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        out.write_str(match self {
            Self::MissingResponseIdentity => "RESPONSES_RESUME_MISSING_IDENTITY",
            Self::UncommittedSequence => "RESPONSES_RESUME_UNCOMMITTED_SEQUENCE",
            Self::IdentityLimit => "RESPONSES_RESUME_IDENTITY_LIMIT",
        })
    }
}
impl std::error::Error for ResumeError {}

/// HTTP 2xx 只证明取消请求被受理；只有匹配 response 的 cancelled 回执确认远端收束。
pub fn cancellation_confirmed(response_id: &str, receipt: &str) -> Result<bool, ResumeError> {
    if response_id.trim().is_empty() || response_id.len() > 4096 || receipt.len() > 1024 * 1024 {
        return Err(ResumeError::MissingResponseIdentity);
    }
    let value: serde_json::Value =
        serde_json::from_str(receipt).map_err(|_| ResumeError::MissingResponseIdentity)?;
    if value.get("id").and_then(serde_json::Value::as_str) != Some(response_id) {
        return Err(ResumeError::MissingResponseIdentity);
    }
    match value.get("status").and_then(serde_json::Value::as_str) {
        Some("cancelled") => Ok(true),
        Some("queued" | "in_progress" | "cancelling" | "completed" | "failed" | "incomplete") => {
            Ok(false)
        }
        _ => Err(ResumeError::MissingResponseIdentity),
    }
}

/// 来源必须是宿主唯一账本的已提交事件。DTO 校验不能代替宿主事务/权限校验。
pub struct ResumeCursor<'a> {
    pub response_id: &'a str,
    pub starting_after: u64,
}

impl<'a> ResumeCursor<'a> {
    pub fn from_committed(response_id: &'a str, starting_after: u64) -> Result<Self, ResumeError> {
        if response_id.trim().is_empty() {
            return Err(ResumeError::MissingResponseIdentity);
        }
        if response_id.len() > 4096 {
            return Err(ResumeError::IdentityLimit);
        }
        // 已提交 0 是合法首事件；未提交状态由 Option/-1 表示，不与真实 0 混淆。
        if starting_after > i64::MAX as u64 {
            return Err(ResumeError::UncommittedSequence);
        }
        Ok(Self {
            response_id,
            starting_after,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cancellation_requires_authoritative_terminal_receipt_for_the_same_response() {
        for status in [
            "queued",
            "in_progress",
            "cancelling",
            "completed",
            "failed",
            "incomplete",
        ] {
            assert!(
                !cancellation_confirmed(
                    "r",
                    &serde_json::json!({"id":"r","status":status}).to_string()
                )
                .unwrap()
            );
        }
        assert!(cancellation_confirmed("r", r#"{"id":"r","status":"cancelled"}"#).unwrap());
        for receipt in [
            "",
            "{}",
            r#"{"id":"other","status":"cancelled"}"#,
            r#"{"id":"r","status":"unknown"}"#,
        ] {
            assert!(cancellation_confirmed("r", receipt).is_err());
        }
    }

    #[test]
    fn shared_kotlin_http_fixtures_preserve_unknown_rejection_and_expiration() {
        let fixtures: serde_json::Value = serde_json::from_str(include_str!(
            "../../../../tools/cross_platform/test/responses_request_parity.json"
        ))
        .unwrap();
        for case in fixtures["http_status_cases"].as_array().unwrap() {
            let status = case["status"].as_u64().unwrap() as u16;
            assert_eq!(
                format!("{:?}", classify_submission(status)),
                case["submission"].as_str().unwrap()
            );
            assert_eq!(
                format!("{:?}", classify_resume(status)),
                case["resume"].as_str().unwrap()
            );
        }
    }

    #[test]
    fn only_valid_committed_cursor_can_request_same_response() {
        for id in ["", " \n\t"] {
            assert!(matches!(
                ResumeCursor::from_committed(id, 1),
                Err(ResumeError::MissingResponseIdentity)
            ));
        }
        for sequence in [i64::MAX as u64 + 1, u64::MAX] {
            assert!(matches!(
                ResumeCursor::from_committed("response-a", sequence),
                Err(ResumeError::UncommittedSequence)
            ));
        }
        let identity = "响应 /?%#😀";
        assert_eq!(
            ResumeCursor::from_committed(identity, 0)
                .unwrap()
                .starting_after,
            0
        );
        let cursor = ResumeCursor::from_committed(identity, i64::MAX as u64).unwrap();
        assert_eq!(cursor.response_id, identity);
        assert_eq!(cursor.starting_after, i64::MAX as u64);
        assert!(matches!(
            ResumeCursor::from_committed(&"x".repeat(4097), 1),
            Err(ResumeError::IdentityLimit)
        ));
    }
}
