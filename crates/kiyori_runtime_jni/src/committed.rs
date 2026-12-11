//! Room 唯一 writer 的提交回执门控。句柄是单调编号，不向 JVM 暴露 Rust 指针。
use jni::JNIEnv;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jlong, jstring};
use kiyori_core::assistant::committed_responses::{
    CommitError, CommittedResponsesStream, EventCommitIdentity,
};
use kiyori_core::assistant::responses::{ResponseProtocolError, ResponseUpdate};
use kiyori_core::assistant::responses_tools::ToolProtocolError;
use serde_json::{Value, json};
use std::collections::HashMap;
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

type Session = Arc<Mutex<Option<CommittedResponsesStream>>>;
static SESSIONS: OnceLock<Mutex<HashMap<i64, Session>>> = OnceLock::new();
static NEXT_ID: AtomicI64 = AtomicI64::new(1);

fn sessions() -> &'static Mutex<HashMap<i64, Session>> {
    SESSIONS.get_or_init(|| Mutex::new(HashMap::new()))
}

fn open(execution: String) -> Result<i64, String> {
    let stream = CommittedResponsesStream::new(execution).map_err(|error| error.to_string())?;
    let mut sessions = sessions()
        .lock()
        .map_err(|_| "RESPONSES_JNI_REGISTRY_POISONED")?;
    if sessions.len() >= 128 {
        return Err("RESPONSES_JNI_SESSION_LIMIT".into());
    }
    let id = NEXT_ID
        .try_update(Ordering::Relaxed, Ordering::Relaxed, |id| id.checked_add(1))
        .map_err(|_| "RESPONSES_JNI_HANDLE_LIMIT")?;
    sessions.insert(id, Arc::new(Mutex::new(Some(stream))));
    Ok(id)
}

fn close(id: i64) -> Result<(), String> {
    let session = sessions()
        .lock()
        .map_err(|_| "RESPONSES_JNI_REGISTRY_POISONED")?
        .remove(&id);
    if let Some(session) = session {
        // 等待在途同步动作结束，再释放投影；close 返回后旧编号永远不能取得新会话。
        session
            .lock()
            .map_err(|_| "RESPONSES_JNI_SESSION_POISONED")?
            .take();
    }
    Ok(())
}

fn identity(value: &Value) -> Result<EventCommitIdentity, String> {
    let text = |key| {
        value
            .get(key)
            .and_then(Value::as_str)
            .map(str::to_owned)
            .ok_or_else(|| "RESPONSES_JNI_INVALID_RECEIPT".to_owned())
    };
    Ok(EventCommitIdentity {
        local_execution_id: text("localExecutionId")?,
        response_id: text("responseId")?,
        sequence_number: value["sequenceNumber"]
            .as_u64()
            .ok_or("RESPONSES_JNI_INVALID_RECEIPT")?,
        event_type: text("eventType")?,
        payload_sha256: text("payloadSha256")?,
    })
}

fn identity_json(identity: EventCommitIdentity) -> Value {
    json!({
        "localExecutionId": identity.local_execution_id,
        "responseId": identity.response_id,
        "sequenceNumber": identity.sequence_number,
        "eventType": identity.event_type,
        "payloadSha256": identity.payload_sha256,
    })
}

fn update_json(update: ResponseUpdate) -> Value {
    json!({
        "responseId": update.response_id,
        "sequenceNumber": update.sequence_number,
        "textDelta": update.text_delta,
        "reasoningDelta": update.reasoning_delta,
        "reasoningObserved": update.reasoning_observed,
        "reasoningItems": update.reasoning_items_json,
        "completedTools": update.completed_tools.map(|tools| tools.into_iter().map(|tool| json!({
            "id": tool.call_id,
            "type": "function",
            "function": {"name": tool.name, "arguments": tool.arguments},
        })).collect::<Vec<_>>()),
    })
}

fn action(id: i64, operation: i32, payload: &str) -> Result<String, String> {
    let session = sessions()
        .lock()
        .map_err(|_| "RESPONSES_JNI_REGISTRY_POISONED")?
        .get(&id)
        .cloned()
        .ok_or("RESPONSES_JNI_SESSION_CLOSED")?;
    let mut guard = session
        .lock()
        .map_err(|_| "RESPONSES_JNI_SESSION_POISONED")?;
    let stream = guard.as_mut().ok_or("RESPONSES_JNI_SESSION_CLOSED")?;
    let result = match operation {
        0 => (|| {
            let identity = stream.prepare(payload).map_err(|error| error.to_string())?;
            let mut value = identity_json(identity);
            value["messageState"] = stream
                .pending_projection()
                .map_err(|error| error.to_string())?
                .snapshot();
            Ok(value)
        })(),
        1 => {
            (|| {
                let receipt: Value =
                    serde_json::from_str(payload).map_err(|_| "RESPONSES_JNI_INVALID_RECEIPT")?;
                let duplicate = receipt["duplicate"]
                    .as_bool()
                    .ok_or("RESPONSES_JNI_INVALID_RECEIPT")?;
                let receipt = identity(&receipt)?;
                let mut result = match stream.confirm(&receipt, duplicate) {
                    Ok(update) => {
                        json!({"update": update.map(update_json), "generationFailed": false})
                    }
                    // 失败终态已由 writer 提交；交给原宿主保留供应商错误详情与用量，不生成工具。
                    Err(CommitError::Protocol(ResponseProtocolError::Tools(
                        ToolProtocolError::GenerationFailed,
                    ))) => json!({"update": null, "generationFailed": true}),
                    Err(error) => return Err(error.to_string()),
                };
                // 只在确认后发布共享核心计算的累计计数，重复回执不能触发第二次回调。
                if !duplicate && let Some(usage) = stream.committed_projection().usage_update() {
                    result["usage"] = usage;
                }
                Ok(result)
            })()
        }
        2 => stream
            .finish()
            .map(|()| json!({}))
            .map_err(|error| error.to_string()),
        3 | 5 => (|| {
            let value: Value =
                serde_json::from_str(payload).map_err(|_| "RESPONSES_JNI_INVALID_RECEIPT")?;
            let payload = value["payloadJson"]
                .as_str()
                .ok_or("RESPONSES_JNI_INVALID_RECEIPT")?;
            let receipt = identity(&value["receipt"])?;
            stream
                .replay_committed(payload, &receipt)
                .map_err(|error| error.to_string())?;
            // 3 保留原 ABI；5 逐条验回执，整段历史只由最后一次 4 取快照。
            // 避免长流恢复时为每个前缀跨 JNI 复制、解析一次全部历史正文。
            if operation == 5 {
                Ok(json!({}))
            } else {
                Ok(json!({"messageState": stream.committed_projection().snapshot()}))
            }
        })(),
        4 => Ok(json!({"messageState": stream.committed_projection().snapshot()})),
        _ => Err("RESPONSES_JNI_INVALID_OPERATION".into()),
    };
    if result.is_err() {
        stream.abandon();
    }
    result.map(|value| value.to_string())
}

fn jni_call<T: Default>(
    env: &mut JNIEnv,
    action: impl FnOnce(&mut JNIEnv) -> Result<T, String>,
) -> T {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| action(env)));
    match result {
        Ok(Ok(value)) => value,
        result => {
            if !env.exception_check().unwrap_or(true) {
                let message = match result {
                    Ok(Err(error)) => error,
                    Err(_) => "RESPONSES_JNI_PANIC".into(),
                    Ok(Ok(_)) => unreachable!(),
                };
                let _ = env.throw_new("java/lang/IllegalStateException", message);
            }
            T::default()
        }
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_openCommittedStream(
    mut env: JNIEnv,
    _class: JClass,
    execution: JString,
) -> jlong {
    jni_call(&mut env, |env| {
        let execution = super::read_string(env, &execution, 4096)?;
        open(execution)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_committedStreamAction(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    operation: jint,
    payload: JString,
) -> jstring {
    super::run_json(&mut env, payload, |payload| {
        action(handle, operation, payload)
    })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_kiyori_platform_ai_KiyoriResponsesCore_closeCommittedStream(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    jni_call(&mut env, |_| close(handle));
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn replay_ack_has_constant_size_and_the_same_validation_as_snapshot_replay() {
        let legacy = open("restore".into()).unwrap();
        let compact = open("restore".into()).unwrap();
        let mut source = CommittedResponsesStream::new("restore".into()).unwrap();
        for seq in 0..=128 {
            let payload = if seq == 0 {
                json!({"type":"response.created","response":{"id":"r"},"sequence_number":0})
            } else {
                json!({"type":"response.output_text.delta","sequence_number":seq,
                    "item_id":"m","output_index":0,"content_index":0,"delta":"中😀".repeat(16)})
            }
            .to_string();
            let receipt = source.prepare(&payload).unwrap();
            source.confirm(&receipt, false).unwrap();
            let input = json!({"payloadJson":payload,"receipt":identity_json(receipt)}).to_string();
            let snapshot = action(legacy, 3, &input).unwrap();
            assert_eq!(action(compact, 5, &input).unwrap(), "{}");
            if seq == 128 {
                assert_eq!(action(compact, 4, "").unwrap(), snapshot);
                for (handle, opcode) in [(legacy, 3), (compact, 5)] {
                    assert_eq!(
                        action(handle, opcode, &input).unwrap_err(),
                        "RESPONSES_COMMIT_IDENTITY_CONFLICT"
                    );
                    assert_eq!(action(handle, 4, "").unwrap(), snapshot);
                }
            }
        }
        close(legacy).unwrap();
        close(compact).unwrap();
    }

    #[test]
    fn closed_handles_never_alias_and_no_projection_precedes_real_receipt() {
        let id = open("execution".into()).unwrap();
        let created = r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#;
        let candidate: Value = serde_json::from_str(&action(id, 0, created).unwrap()).unwrap();
        assert!(candidate.get("textDelta").is_none());
        let mut receipt = candidate;
        receipt["duplicate"] = json!(false);
        assert!(
            action(id, 1, &receipt.to_string())
                .unwrap()
                .contains("\"update\":{")
        );
        close(id).unwrap();
        close(id).unwrap();
        let next = open("next".into()).unwrap();
        assert_ne!(id, next);
        assert!(action(id, 0, created).is_err());
        close(next).unwrap();
    }
}
