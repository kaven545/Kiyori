//! 工具调用协调规则。唯一账本由宿主持有；本模块不缓存行、不运行 handler、不授予系统权限。
//! transition 的结果是事务内候选，只有宿主 CAS 提交成功后才能发布 decision。
use super::sha256_hex;
use serde_json::{Value, json};
use std::fmt;

const MAX_ARGUMENTS: usize = 1024 * 1024;
const MAX_RESULT: usize = 8 * 1024 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ToolInvocationIdentity {
    pub provider: String,
    pub response_id: String,
    pub call_id: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AuthorizationContext {
    pub operation_id: String,
    pub resource_identity: String,
    pub generation: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ToolInvocationState {
    Pending,
    Approved,
    Running,
    Cancelling,
    Completed,
    Failed,
    Denied,
    Cancelled,
    Unknown,
}

impl ToolInvocationState {
    pub fn wire(self) -> &'static str {
        match self {
            Self::Pending => "PENDING",
            Self::Approved => "APPROVED",
            Self::Running => "RUNNING",
            Self::Cancelling => "CANCELLING",
            Self::Completed => "COMPLETED",
            Self::Failed => "FAILED",
            Self::Denied => "DENIED",
            Self::Cancelled => "CANCELLED",
            Self::Unknown => "UNKNOWN",
        }
    }
    fn parse(value: &str) -> Result<Self, ToolInvocationError> {
        Ok(match value {
            "PENDING" => Self::Pending,
            "APPROVED" => Self::Approved,
            "RUNNING" => Self::Running,
            "CANCELLING" => Self::Cancelling,
            "COMPLETED" => Self::Completed,
            "FAILED" => Self::Failed,
            "DENIED" => Self::Denied,
            "CANCELLED" => Self::Cancelled,
            "UNKNOWN" => Self::Unknown,
            _ => return Err(ToolInvocationError::InvalidSnapshot),
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ToolInvocationRequest {
    pub identity: ToolInvocationIdentity,
    pub local_execution_id: String,
    pub tool_name: String,
    pub canonical_arguments: String,
    pub argument_digest: String,
    pub authorization: AuthorizationContext,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ToolInvocationReceipt {
    pub request: ToolInvocationRequest,
    pub state: ToolInvocationState,
    pub execution_attempt: u64,
    pub result_json: Option<String>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ToolInvocationCommand {
    Inspect,
    Approve,
    Deny,
    Claim,
    RequestCancel,
    ConfirmCancelled,
    Complete,
    Fail,
    MarkUnknown,
    Recover,
    RenewAuthorization,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ToolInvocationDecision {
    AwaitAuthorization,
    Authorized,
    Execute,
    AlreadyRunning,
    Cancelling,
    Reuse,
    Failed,
    Denied,
    Cancelled,
    Unknown,
}
impl ToolInvocationDecision {
    pub fn wire(self) -> &'static str {
        match self {
            Self::AwaitAuthorization => "await_authorization",
            Self::Authorized => "authorized",
            Self::Execute => "execute",
            Self::AlreadyRunning => "already_running",
            Self::Cancelling => "cancelling",
            Self::Reuse => "reuse",
            Self::Failed => "failed",
            Self::Denied => "denied",
            Self::Cancelled => "cancelled",
            Self::Unknown => "unknown",
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ToolInvocationError {
    InvalidRequest,
    InvalidSnapshot,
    IdentityConflict,
    StaleAuthorization,
    InvalidTransition,
}
impl fmt::Display for ToolInvocationError {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        out.write_str(match self {
            Self::InvalidRequest => "TOOL_INVOCATION_INVALID_REQUEST",
            Self::InvalidSnapshot => "TOOL_INVOCATION_INVALID_SNAPSHOT",
            Self::IdentityConflict => "TOOL_INVOCATION_IDENTITY_CONFLICT",
            Self::StaleAuthorization => "TOOL_INVOCATION_STALE_AUTHORIZATION",
            Self::InvalidTransition => "TOOL_INVOCATION_INVALID_TRANSITION",
        })
    }
}
impl std::error::Error for ToolInvocationError {}

fn identity_text(value: &str) -> Result<(), ToolInvocationError> {
    if value.trim().is_empty() || value.len() > 4096 || value.contains('\0') {
        Err(ToolInvocationError::InvalidRequest)
    } else {
        Ok(())
    }
}

/// 与持久身份有关的 canonical 保留数值原文，不经 binary64 丢失整数精度。
/// UTF-16 键序兼容原 Kotlin 排序；数组顺序、字符串和数字类型不混淆。
pub fn canonical_arguments(source: &str) -> Result<String, ToolInvocationError> {
    if source.len() > MAX_ARGUMENTS {
        return Err(ToolInvocationError::InvalidRequest);
    }
    let value: Value =
        serde_json::from_str(source).map_err(|_| ToolInvocationError::InvalidRequest)?;
    if !value.is_object() {
        return Err(ToolInvocationError::InvalidRequest);
    }
    fn canonical(value: &Value, output: &mut Vec<u8>) -> Result<(), ToolInvocationError> {
        match value {
            Value::Object(object) => {
                let mut keys: Vec<_> = object.keys().collect();
                keys.sort_by(|a, b| a.encode_utf16().cmp(b.encode_utf16()));
                output.push(b'{');
                for (index, key) in keys.into_iter().enumerate() {
                    if index > 0 {
                        output.push(b',');
                    }
                    serde_json::to_writer(&mut *output, key)
                        .map_err(|_| ToolInvocationError::InvalidRequest)?;
                    output.push(b':');
                    canonical(&object[key], output)?;
                }
                output.push(b'}');
            }
            Value::Array(values) => {
                output.push(b'[');
                for (index, value) in values.iter().enumerate() {
                    if index > 0 {
                        output.push(b',');
                    }
                    canonical(value, output)?;
                }
                output.push(b']');
            }
            _ => serde_json::to_writer(&mut *output, value)
                .map_err(|_| ToolInvocationError::InvalidRequest)?,
        }
        Ok(())
    }
    // 直接写入同一缓冲；嵌套数组/对象不再逐层生成完整子树字符串和 join 临时列表。
    // 字符串转义及精确数字仍交给原 serializer，持久化摘要必须与既有规则逐字节一致。
    let mut output = Vec::with_capacity(source.len());
    canonical(&value, &mut output)?;
    String::from_utf8(output).map_err(|_| ToolInvocationError::InvalidRequest)
}

impl ToolInvocationRequest {
    pub fn new(
        identity: ToolInvocationIdentity,
        local_execution_id: String,
        tool_name: String,
        arguments: &str,
        resource_identity: String,
        generation: String,
    ) -> Result<Self, ToolInvocationError> {
        for value in [
            &identity.provider,
            &identity.response_id,
            &identity.call_id,
            &local_execution_id,
            &tool_name,
            &resource_identity,
            &generation,
        ] {
            identity_text(value)?;
        }
        let canonical_arguments = canonical_arguments(arguments)?;
        let operation_id = format!(
            "tool_{}",
            sha256_hex(
                &json!([
                    identity.provider,
                    identity.response_id,
                    identity.call_id,
                    local_execution_id
                ])
                .to_string()
            )
        );
        Ok(Self {
            identity,
            local_execution_id,
            tool_name,
            argument_digest: sha256_hex(&canonical_arguments),
            canonical_arguments,
            authorization: AuthorizationContext {
                operation_id,
                resource_identity,
                generation,
            },
        })
    }

    pub fn validate_same(&self, other: &Self) -> Result<(), ToolInvocationError> {
        if self.identity != other.identity
            || self.local_execution_id != other.local_execution_id
            || self.tool_name != other.tool_name
            || self.canonical_arguments != other.canonical_arguments
            || self.argument_digest != other.argument_digest
            || self.authorization.operation_id != other.authorization.operation_id
            || self.authorization.resource_identity != other.authorization.resource_identity
        {
            return Err(ToolInvocationError::IdentityConflict);
        }
        Ok(())
    }
}

impl ToolInvocationReceipt {
    pub fn pending(request: ToolInvocationRequest) -> Self {
        Self {
            request,
            state: ToolInvocationState::Pending,
            execution_attempt: 0,
            result_json: None,
            error: None,
        }
    }

    pub fn decision(&self) -> ToolInvocationDecision {
        match self.state {
            ToolInvocationState::Pending => ToolInvocationDecision::AwaitAuthorization,
            ToolInvocationState::Approved => ToolInvocationDecision::Authorized,
            ToolInvocationState::Running => ToolInvocationDecision::AlreadyRunning,
            ToolInvocationState::Cancelling => ToolInvocationDecision::Cancelling,
            ToolInvocationState::Completed => ToolInvocationDecision::Reuse,
            ToolInvocationState::Failed => ToolInvocationDecision::Failed,
            ToolInvocationState::Denied => ToolInvocationDecision::Denied,
            ToolInvocationState::Cancelled => ToolInvocationDecision::Cancelled,
            ToolInvocationState::Unknown => ToolInvocationDecision::Unknown,
        }
    }

    /// 宿主在原账本事务中读取 snapshot、调用本规则、CAS 写回；无权威回执不得公开候选。
    /// owner 回执必须绑定领取时的 attempt；旧 callback 不能完成另一代操作。
    pub fn transition(
        &self,
        command: ToolInvocationCommand,
        context: &AuthorizationContext,
        attempt: u64,
        payload: Option<&str>,
    ) -> Result<(Self, ToolInvocationDecision), ToolInvocationError> {
        if &self.request.authorization != context {
            return Err(ToolInvocationError::StaleAuthorization);
        }
        if self.execution_attempt != attempt {
            if command == ToolInvocationCommand::Claim && attempt < self.execution_attempt {
                return Ok((self.clone(), self.decision()));
            }
            return Err(ToolInvocationError::StaleAuthorization);
        }
        let mut next = self.clone();
        use ToolInvocationCommand as C;
        use ToolInvocationState as S;
        match (command, self.state) {
            (C::Inspect, _) => {}
            (C::Approve, S::Pending) => next.state = S::Approved,
            // 同一代际再次校验权限时，领取前的拒绝必须撤销旧批准。已领取的执行另走取消协议。
            (C::Deny, S::Pending | S::Approved) => {
                next.state = S::Denied;
                next.error = Some("TOOL_AUTHORIZATION_DENIED".into());
            }
            (C::Approve | C::Deny, _) => {} // 已提交终态不能被迟到的授权结果覆盖。
            (C::Claim, S::Approved) => {
                next.state = S::Running;
                next.execution_attempt = attempt
                    .checked_add(1)
                    .filter(|n| *n <= i64::MAX as u64)
                    .ok_or(ToolInvocationError::InvalidSnapshot)?;
                return Ok((next, ToolInvocationDecision::Execute));
            }
            (C::Claim, _) => {}
            (C::RequestCancel, S::Pending | S::Approved | S::Running) => next.state = S::Cancelling,
            (C::RequestCancel, _) => {}
            (C::ConfirmCancelled, S::Cancelling) => next.state = S::Cancelled,
            (C::ConfirmCancelled, S::Cancelled) => {}
            (C::Complete, S::Completed) => {
                if self.result_json.as_deref() != payload {
                    return Err(ToolInvocationError::IdentityConflict);
                }
            }
            (C::Fail, S::Failed) => {
                if self.error.as_deref() != payload {
                    return Err(ToolInvocationError::IdentityConflict);
                }
            }
            // Pending/Approved 也可进入 Cancelling，重启后还可成为 Unknown。
            // attempt 0 从未交给执行者，不能凭状态名称制造可复用结果或执行失败。
            (C::Complete | C::Fail, S::Running | S::Cancelling | S::Unknown) if attempt == 0 => {
                return Err(ToolInvocationError::InvalidTransition);
            }
            (C::Complete, S::Running | S::Cancelling | S::Unknown) => {
                let result = payload
                    .filter(|p| !p.trim().is_empty() && p.len() <= MAX_RESULT)
                    .ok_or(ToolInvocationError::InvalidRequest)?;
                serde_json::from_str::<Value>(result)
                    .map_err(|_| ToolInvocationError::InvalidRequest)?;
                next.result_json = Some(result.to_owned());
                next.error = None;
                next.state = S::Completed;
            }
            (C::Fail, S::Running | S::Cancelling | S::Unknown) => {
                let error = payload
                    .filter(|p| !p.trim().is_empty() && p.len() <= MAX_RESULT)
                    .ok_or(ToolInvocationError::InvalidRequest)?;
                next.error = Some(error.to_owned());
                next.state = S::Failed;
            }
            (C::MarkUnknown, S::Running | S::Cancelling | S::Unknown) => {
                next.state = S::Unknown;
                let reason = payload.unwrap_or("TOOL_EXECUTION_RESULT_UNKNOWN");
                if !matches!(
                    reason,
                    "TOOL_EXECUTION_RESULT_UNKNOWN"
                        | "TOOL_RESULT_COMMIT_UNKNOWN"
                        | "TOOL_CANCEL_UNCONFIRMED"
                ) {
                    return Err(ToolInvocationError::InvalidRequest);
                }
                next.error = Some(reason.into());
            }
            // 重启只丢弃未使用的批准；进程失联不能证明副作用取消，也绝不自动重跑。
            (C::Recover, S::Running | S::Cancelling) => {
                next.state = S::Unknown;
                next.error = Some("TOOL_OWNER_RESTARTED".into());
            }
            (C::Recover, S::Approved) => next.state = S::Pending,
            (C::Recover, _) => {}
            (C::RenewAuthorization, S::Pending | S::Approved) => {
                let generation = payload.ok_or(ToolInvocationError::InvalidRequest)?;
                identity_text(generation)?;
                if generation == context.generation {
                    return Err(ToolInvocationError::StaleAuthorization);
                }
                next.request.authorization.generation = generation.to_owned();
                next.state = S::Pending;
            }
            _ => return Err(ToolInvocationError::InvalidTransition),
        }
        let decision = next.decision();
        Ok((next, decision))
    }
}

fn text(value: &Value, key: &str) -> Result<String, ToolInvocationError> {
    value
        .get(key)
        .and_then(Value::as_str)
        .map(str::to_owned)
        .ok_or(ToolInvocationError::InvalidRequest)
}

/// 严格 JSON 适配，跨语言只传 DTO；不使用任意 JSON 作为状态或执行指令。
pub fn request_from_json(value: &Value) -> Result<ToolInvocationRequest, ToolInvocationError> {
    ToolInvocationRequest::new(
        ToolInvocationIdentity {
            provider: text(value, "provider")?,
            response_id: text(value, "responseId")?,
            call_id: text(value, "callId")?,
        },
        text(value, "localExecutionId")?,
        text(value, "toolName")?,
        &text(value, "argumentsJson")?,
        text(value, "resourceIdentity")?,
        text(value, "generation")?,
    )
}
pub fn receipt_to_json(row: &ToolInvocationReceipt, decision: ToolInvocationDecision) -> Value {
    let r = &row.request;
    json!({"provider":r.identity.provider,"responseId":r.identity.response_id,"callId":r.identity.call_id,
        "localExecutionId":r.local_execution_id,"toolName":r.tool_name,"argumentsJson":r.canonical_arguments,
        "argumentsSha256":r.argument_digest,"operationId":r.authorization.operation_id,"resourceIdentity":r.authorization.resource_identity,
        "generation":r.authorization.generation,"status":row.state.wire(),"attempt":row.execution_attempt,
        "resultJson":row.result_json,"error":row.error,"decision":decision.wire()})
}
pub fn receipt_from_json(value: &Value) -> Result<ToolInvocationReceipt, ToolInvocationError> {
    let request = request_from_json(value)?;
    // 旧账本可保存非 canonical 的原字节，先核对其摘要，再转为相同 canonical 规则。
    if text(value, "argumentsSha256")? != sha256_hex(&text(value, "argumentsJson")?)
        || text(value, "operationId")? != request.authorization.operation_id
    {
        return Err(ToolInvocationError::InvalidSnapshot);
    }
    let state = ToolInvocationState::parse(&text(value, "status")?)?;
    let attempt = value
        .get("attempt")
        .and_then(Value::as_u64)
        .filter(|n| *n <= i64::MAX as u64)
        .ok_or(ToolInvocationError::InvalidSnapshot)?;
    let optional = |key| match value.get(key) {
        None | Some(Value::Null) => Ok(None),
        Some(Value::String(s)) if s.len() <= MAX_RESULT => Ok(Some(s.clone())),
        _ => Err(ToolInvocationError::InvalidSnapshot),
    };
    let result_json = optional("resultJson")?;
    let error = optional("error")?;
    if state == ToolInvocationState::Completed
        && result_json
            .as_ref()
            .is_none_or(|s| serde_json::from_str::<Value>(s).is_err())
    {
        return Err(ToolInvocationError::InvalidSnapshot);
    }
    Ok(ToolInvocationReceipt {
        request,
        state,
        execution_attempt: attempt,
        result_json,
        error,
    })
}

pub fn coordinate_json(source: &str) -> Result<String, ToolInvocationError> {
    if source.len() > 16 * 1024 * 1024 {
        return Err(ToolInvocationError::InvalidRequest);
    }
    let input: Value =
        serde_json::from_str(source).map_err(|_| ToolInvocationError::InvalidRequest)?;
    let action = text(&input, "action")?;
    if action == "register" {
        let request = request_from_json(&input["request"])?;
        if input.get("snapshot").is_some_and(|s| !s.is_null()) {
            let row = receipt_from_json(&input["snapshot"])?;
            row.request.validate_same(&request)?;
            return Ok(receipt_to_json(&row, row.decision()).to_string());
        }
        let row = ToolInvocationReceipt::pending(request);
        return Ok(receipt_to_json(&row, row.decision()).to_string());
    }
    let row = receipt_from_json(&input["snapshot"])?;
    let context = AuthorizationContext {
        operation_id: text(&input, "operationId")?,
        resource_identity: text(&input, "resourceIdentity")?,
        generation: text(&input, "generation")?,
    };
    let command = match action.as_str() {
        "inspect" => ToolInvocationCommand::Inspect,
        "approve" => ToolInvocationCommand::Approve,
        "deny" => ToolInvocationCommand::Deny,
        "claim" => ToolInvocationCommand::Claim,
        "request_cancel" => ToolInvocationCommand::RequestCancel,
        "confirm_cancelled" => ToolInvocationCommand::ConfirmCancelled,
        "complete" => ToolInvocationCommand::Complete,
        "fail" => ToolInvocationCommand::Fail,
        "unknown" => ToolInvocationCommand::MarkUnknown,
        "recover" => ToolInvocationCommand::Recover,
        "renew_authorization" => ToolInvocationCommand::RenewAuthorization,
        _ => return Err(ToolInvocationError::InvalidRequest),
    };
    let attempt = input
        .get("attempt")
        .and_then(Value::as_u64)
        .ok_or(ToolInvocationError::InvalidRequest)?;
    let payload = match input.get("payload") {
        None | Some(Value::Null) => None,
        Some(Value::String(p)) => Some(p.as_str()),
        _ => return Err(ToolInvocationError::InvalidRequest),
    };
    let (next, decision) = row.transition(command, &context, attempt, payload)?;
    Ok(receipt_to_json(&next, decision).to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    fn pending() -> ToolInvocationReceipt {
        ToolInvocationReceipt::pending(
            ToolInvocationRequest::new(
                ToolInvocationIdentity {
                    provider: "p".into(),
                    response_id: "r".into(),
                    call_id: "c".into(),
                },
                "exec".into(),
                "calculate".into(),
                r#"{"b":7,"a":6}"#,
                "session".into(),
                "generation-1".into(),
            )
            .unwrap(),
        )
    }
    fn step(
        row: &ToolInvocationReceipt,
        cmd: ToolInvocationCommand,
        payload: Option<&str>,
    ) -> ToolInvocationReceipt {
        row.transition(
            cmd,
            &row.request.authorization,
            row.execution_attempt,
            payload,
        )
        .unwrap()
        .0
    }
    #[test]
    fn persisted_digests_match_independent_utf8_vectors() {
        let request = pending().request;
        assert_eq!(
            request.argument_digest,
            "16acbb4f036d709d2c86ef0ce11ebd1917d0619c1d7db10c9da370d2739ddec9"
        );
        assert_eq!(
            request.authorization.operation_id,
            "tool_eef27aaa8227ae01af275e458ad450816d3e2a91a0c325643e8f434953cf2baa"
        );
        assert_eq!(
            sha256_hex("中😀\0\n"),
            "0f5211ac5400539b63d50e13bbc2e6a04e37e6fc22ddc3858d1acbd5d372343c"
        );
    }

    #[test]
    fn canonical_identity_preserves_precision_types_and_key_order() {
        assert_eq!(
            canonical_arguments(r#"{"b":[{"z":9007199254740993,"a":"6"}],"a":6}"#).unwrap(),
            r#"{"a":6,"b":[{"a":"6","z":9007199254740993}]}"#
        );
        for bad in ["[]", "null", "{", "{\"x\":NaN}"] {
            assert!(canonical_arguments(bad).is_err());
        }
        assert!(
            canonical_arguments(&format!("{{\"x\":\"{}\"}}", "a".repeat(MAX_ARGUMENTS))).is_err()
        );
    }
    #[test]
    fn nested_canonical_bytes_preserve_utf16_key_order_escaping_and_number_spelling() {
        let source = r#"{ "z":{}, "a":[{"\ue000":1.2300e+2,"😀":9007199254740993,"\u0000":"line\n\t\"\\","":null},true,false,[]] }"#;
        let expected = r#"{"a":[{"":null,"\u0000":"line\n\t\"\\","😀":9007199254740993,"":1.2300e+2},true,false,[]],"z":{}}"#;
        let canonical = canonical_arguments(source).unwrap();
        assert_eq!(canonical, expected);
        assert_eq!(canonical_arguments(&canonical).unwrap(), expected);
        let mut request = pending().request;
        request.canonical_arguments = canonical;
        request.argument_digest = sha256_hex(expected);
        let row = ToolInvocationReceipt::pending(request);
        let restored = receipt_from_json(&receipt_to_json(&row, row.decision())).unwrap();
        assert_eq!(restored, row);
    }

    #[test]
    fn deny_does_not_grant_execution_and_approval_cannot_override_it() {
        let denied = step(&pending(), ToolInvocationCommand::Deny, None);
        assert_eq!(denied.decision(), ToolInvocationDecision::Denied);
        assert_eq!(
            step(&denied, ToolInvocationCommand::Approve, None).state,
            ToolInvocationState::Denied
        );
        assert_eq!(
            step(&denied, ToolInvocationCommand::Claim, None).execution_attempt,
            0
        );
    }
    #[test]
    fn only_approved_claim_candidate_executes_and_committed_result_reuses() {
        let row = pending();
        assert_eq!(
            step(&row, ToolInvocationCommand::Claim, None).state,
            ToolInvocationState::Pending
        );
        let approved = step(&row, ToolInvocationCommand::Approve, None);
        let (running, decision) = approved
            .transition(
                ToolInvocationCommand::Claim,
                &approved.request.authorization,
                0,
                None,
            )
            .unwrap();
        assert_eq!(decision, ToolInvocationDecision::Execute);
        assert_eq!(running.execution_attempt, 1);
        assert_eq!(
            step(&running, ToolInvocationCommand::Claim, None).decision(),
            ToolInvocationDecision::AlreadyRunning
        );
        let completed = step(
            &running,
            ToolInvocationCommand::Complete,
            Some("{\"result\":42}"),
        );
        assert_eq!(
            step(&completed, ToolInvocationCommand::Claim, None).decision(),
            ToolInvocationDecision::Reuse
        );
        assert_eq!(completed.result_json.as_deref(), Some("{\"result\":42}"));
    }
    #[test]
    fn identity_conflicts_and_stale_generation_resource_or_attempt_are_rejected() {
        let row = pending();
        let mut other = row.request.clone();
        other.canonical_arguments = "{\"a\":5}".into();
        assert_eq!(
            row.request.validate_same(&other),
            Err(ToolInvocationError::IdentityConflict)
        );
        for index in 0..3 {
            let mut context = row.request.authorization.clone();
            match index {
                0 => context.generation = "new".into(),
                1 => context.resource_identity = "another".into(),
                _ => context.operation_id = "other".into(),
            }
            assert_eq!(
                row.transition(ToolInvocationCommand::Approve, &context, 0, None)
                    .unwrap_err(),
                ToolInvocationError::StaleAuthorization
            );
        }
        assert!(
            row.transition(
                ToolInvocationCommand::Approve,
                &row.request.authorization,
                1,
                None
            )
            .is_err()
        );
    }
    #[test]
    fn cancellation_occupies_claim_until_owner_receipt_and_unknown_never_retries() {
        let running = step(
            &step(&pending(), ToolInvocationCommand::Approve, None),
            ToolInvocationCommand::Claim,
            None,
        );
        let cancelling = step(&running, ToolInvocationCommand::RequestCancel, None);
        assert_eq!(
            step(&cancelling, ToolInvocationCommand::Claim, None).decision(),
            ToolInvocationDecision::Cancelling
        );
        assert_eq!(
            step(&cancelling, ToolInvocationCommand::ConfirmCancelled, None).state,
            ToolInvocationState::Cancelled
        );
        let unknown = step(&cancelling, ToolInvocationCommand::MarkUnknown, None);
        assert_eq!(step(&unknown, ToolInvocationCommand::Claim, None), unknown);
        assert_eq!(
            unknown.request.authorization.operation_id,
            running.request.authorization.operation_id
        );
        assert!(
            unknown
                .transition(
                    ToolInvocationCommand::ConfirmCancelled,
                    &unknown.request.authorization,
                    1,
                    None
                )
                .is_err()
        );
        assert_eq!(
            step(&unknown, ToolInvocationCommand::Complete, Some("42")).state,
            ToolInvocationState::Completed
        );
    }
    #[test]
    fn restart_restores_same_identity_without_reclaiming_or_replaying_completed() {
        let running = step(
            &step(&pending(), ToolInvocationCommand::Approve, None),
            ToolInvocationCommand::Claim,
            None,
        );
        let restored = receipt_from_json(&receipt_to_json(&running, running.decision())).unwrap();
        let recovered = step(&restored, ToolInvocationCommand::Recover, None);
        assert_eq!(recovered.state, ToolInvocationState::Unknown);
        assert_eq!(
            step(&recovered, ToolInvocationCommand::Claim, None).state,
            ToolInvocationState::Unknown
        );
        let completed = step(&running, ToolInvocationCommand::Complete, Some("42"));
        assert_eq!(
            step(&completed, ToolInvocationCommand::Recover, None),
            completed
        );
        let approved = step(&pending(), ToolInvocationCommand::Approve, None);
        assert_eq!(
            step(&approved, ToolInvocationCommand::Recover, None).state,
            ToolInvocationState::Pending
        );
    }
    #[test]
    fn denial_before_claim_revokes_approval_but_cannot_rewrite_a_claim() {
        use ToolInvocationCommand as C;
        let approved = step(&pending(), C::Approve, None);
        let denied = step(&approved, C::Deny, None);
        assert_eq!(denied.decision(), ToolInvocationDecision::Denied);
        assert_eq!(step(&denied, C::Approve, None), denied);
        assert_eq!(step(&denied, C::Claim, None), denied);
        let running = step(&approved, C::Claim, None);
        assert_eq!(step(&running, C::Deny, None), running);
        let completed = step(&running, C::Complete, Some("42"));
        assert_eq!(step(&completed, C::Deny, None), completed);
    }

    #[test]
    fn unclaimed_cancellation_never_acquires_an_owner_result_after_restart() {
        use ToolInvocationCommand as C;
        for initial in [pending(), step(&pending(), C::Approve, None)] {
            let cancelling = step(&initial, C::RequestCancel, None);
            let cancelled = step(&cancelling, C::ConfirmCancelled, None);
            assert_eq!(cancelled.decision(), ToolInvocationDecision::Cancelled);
            for row in [
                step(&cancelling, C::Recover, None),
                step(&cancelling, C::MarkUnknown, None),
                cancelling,
            ] {
                let wire = receipt_to_json(&row, row.decision());
                let restored = receipt_from_json(&wire).unwrap();
                assert_eq!(restored.execution_attempt, 0);
                assert_eq!(step(&restored, C::Claim, None), restored);
                for command in [C::Complete, C::Fail] {
                    assert_eq!(
                        restored.transition(
                            command,
                            &restored.request.authorization,
                            0,
                            Some("42")
                        ),
                        Err(ToolInvocationError::InvalidTransition)
                    );
                }
            }
        }
    }

    #[test]
    fn terminal_receipts_require_running_attempt_and_failure_is_not_success() {
        for command in [
            ToolInvocationCommand::Complete,
            ToolInvocationCommand::Fail,
            ToolInvocationCommand::ConfirmCancelled,
        ] {
            assert!(
                pending()
                    .transition(command, &pending().request.authorization, 0, Some("42"))
                    .is_err()
            );
        }
        let running = step(
            &step(&pending(), ToolInvocationCommand::Approve, None),
            ToolInvocationCommand::Claim,
            None,
        );
        let failed = step(
            &running,
            ToolInvocationCommand::Fail,
            Some("HANDLER_FAILED"),
        );
        assert_eq!(failed.decision(), ToolInvocationDecision::Failed);
        assert!(failed.result_json.is_none());
        assert!(
            failed
                .transition(
                    ToolInvocationCommand::Complete,
                    &failed.request.authorization,
                    1,
                    Some("42")
                )
                .is_err()
        );
    }
    #[test]
    fn repeated_owner_receipts_reuse_only_the_exact_committed_result() {
        let running = step(
            &step(&pending(), ToolInvocationCommand::Approve, None),
            ToolInvocationCommand::Claim,
            None,
        );
        let completed = step(&running, ToolInvocationCommand::Complete, Some("42"));
        assert_eq!(
            step(&completed, ToolInvocationCommand::Complete, Some("42")),
            completed
        );
        assert_eq!(
            completed
                .transition(
                    ToolInvocationCommand::Complete,
                    &completed.request.authorization,
                    1,
                    Some("43")
                )
                .unwrap_err(),
            ToolInvocationError::IdentityConflict
        );
        let failed = step(
            &running,
            ToolInvocationCommand::Fail,
            Some("HANDLER_FAILED"),
        );
        assert_eq!(
            step(&failed, ToolInvocationCommand::Fail, Some("HANDLER_FAILED")),
            failed
        );
    }

    #[test]
    fn json_adapter_rejects_corrupt_snapshot_and_unknown_commands() {
        let row = pending();
        let mut snapshot = receipt_to_json(&row, row.decision());
        snapshot["argumentsSha256"] = json!("bad");
        assert!(receipt_from_json(&snapshot).is_err());
        assert!(coordinate_json(&json!({"action":"execute_from_model_text","snapshot":receipt_to_json(&row,row.decision())}).to_string()).is_err());
    }
}
