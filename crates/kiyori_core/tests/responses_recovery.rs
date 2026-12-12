//! 离线组合生产分帧器和提交会话。夹具只模拟 writer 的原始事件与回执，不模拟 Android Room。
use kiyori_core::assistant::committed_responses::{
    CommitError, CommittedResponsesStream, EventCommitIdentity,
};
use kiyori_core::assistant::responses::ResponseUpdate;
use kiyori_core::transport::sse::{SseDecoder, SseEnd, SseError};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};

fn session() -> CommittedResponsesStream {
    CommittedResponsesStream::new("exec".into()).unwrap()
}

// 由实际写入的内容独立计算回执，不能把 prepare 候选直接当作事务成功。
fn stored(raw: &str) -> EventCommitIdentity {
    let parsed: Value = serde_json::from_str(raw).unwrap();
    EventCommitIdentity {
        local_execution_id: "exec".into(),
        response_id: "r".into(),
        sequence_number: parsed["sequence_number"].as_u64().unwrap(),
        event_type: parsed["type"].as_str().unwrap().to_owned(),
        payload_sha256: Sha256::digest(raw.as_bytes())
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect(),
    }
}

fn append(stream: &mut CommittedResponsesStream, raw: &str) -> ResponseUpdate {
    let before = stream.committed_cursor().cloned();
    let proposal = stream.prepare(raw).unwrap();
    assert_eq!(stream.committed_cursor(), before.as_ref());
    let receipt = stored(raw);
    assert_eq!(proposal, receipt);
    stream.confirm(&receipt, false).unwrap().unwrap()
}

fn transcript() -> Vec<String> {
    [
        json!({"type":"response.created","response":{"id":"r"}}),
        json!({"type":"response.output_text.delta","item_id":"m","output_index":0,
            "content_index":0,"delta":"中😀"}),
        json!({"type":"response.output_item.added","output_index":1,
            "item":{"id":"f","type":"function_call","call_id":"c","name":"echo","arguments":""}}),
        json!({"type":"response.function_call_arguments.delta","output_index":1,
            "item_id":"f","delta":r#"{"value":"中"#}),
        json!({"type":"response.function_call_arguments.delta","output_index":1,
            "item_id":"f","delta":"文\"}"}),
        json!({"type":"response.completed","response":{"id":"r","status":"completed",
            "output":[{"type":"message","id":"m","content":[{"type":"output_text","text":"中😀"}]},
            {"type":"function_call","id":"f","call_id":"c","name":"echo","arguments":r#"{"value":"中文"}"#}]}}),
    ].into_iter().enumerate().map(|(n, mut event)| {
        event["sequence_number"] = json!(n);
        event.to_string()
    }).collect()
}

#[test]
fn every_byte_cut_preserves_only_closed_frames_and_never_releases_partial_tools() {
    let events = transcript();
    let mut wire = String::from("\u{feff}:keepalive\r\n\r\n");
    let mut boundaries = vec![];
    for raw in &events {
        // 将 JSON 拆为多行 data，writer 摘要必须覆盖分帧器实际交付的换行。
        wire.push_str("event: message\r\ndata: {\r\ndata: ");
        wire.push_str(&raw[1..]);
        wire.push_str("\r\n\n");
        boundaries.push(wire.len());
    }
    let expected: Vec<_> = events
        .iter()
        .map(|raw| raw.replacen('{', "{\n", 1))
        .collect();
    for cut in 0..=wire.len() {
        let mut decoder = SseDecoder::new();
        let mut live = session();
        let mut count = 0;
        let mut emitted = String::new();
        let mut tools = Vec::new();
        for &byte in &wire.as_bytes()[..cut] {
            let Some(frame) = decoder.push(byte).unwrap() else {
                continue;
            };
            assert_eq!(frame.data, expected[count]);
            let update = append(&mut live, &frame.data);
            emitted.push_str(&update.text_delta);
            tools.extend(update.completed_tools.unwrap_or_default());
            count += 1;
        }
        assert_eq!(count, boundaries.partition_point(|end| *end <= cut));
        assert_eq!(emitted, if count >= 2 { "中😀" } else { "" });
        let end = decoder.finish();
        if !wire.is_char_boundary(cut) {
            assert_eq!(end, Err(SseError::InvalidUtf8));
        } else {
            assert!(end.is_ok());
        }
        if cut == wire.len() {
            assert_eq!(end, Ok(SseEnd::AtBoundary));
            live.finish().unwrap();
            assert_eq!(tools.len(), 1);
            assert_eq!(tools[0].arguments, r#"{"value":"中文"}"#);
        } else {
            assert!(tools.is_empty());
            assert!(live.finish().is_err());
        }
    }
}

#[test]
fn lost_acknowledgement_at_each_event_restores_only_writer_history() {
    let events = transcript();
    for lost in 0..events.len() {
        for committed in [false, true] {
            let mut original = session();
            for raw in &events[..lost] {
                append(&mut original, raw);
            }
            let before = original.committed_projection().snapshot();
            original.prepare(&events[lost]).unwrap();
            original.abandon();
            assert_eq!(original.committed_projection().snapshot(), before);
            assert!(matches!(
                original.confirm(&stored(&events[lost]), false),
                Err(CommitError::Closed)
            ));

            let cursor = lost + usize::from(committed);
            let mut restored = session();
            for raw in &events[..cursor] {
                restored.replay_committed(raw, &stored(raw)).unwrap();
            }
            let mut tool_count = 0;
            let mut emitted = String::new();
            for raw in &events[cursor..] {
                let update = append(&mut restored, raw);
                emitted.push_str(&update.text_delta);
                tool_count += update.completed_tools.unwrap_or_default().len();
            }
            restored.finish().unwrap();
            assert_eq!(tool_count, usize::from(cursor < events.len()));
            assert_eq!(emitted, if cursor <= 1 { "中😀" } else { "" });
            assert_eq!(
                restored.committed_projection().snapshot()["status"],
                "COMPLETED"
            );
        }
    }
}

#[test]
fn long_stream_with_duplicate_deliveries_and_midpoint_recovery_is_exact() {
    const N: u64 = 4096;
    let mut live = session();
    let mut restored = session();
    let mut visible = String::new();
    for seq in 0..=N {
        let raw = if seq == 0 {
            json!({"type":"response.created","sequence_number":0,"response":{"id":"r"}})
        } else {
            json!({"type":"response.output_text.delta","sequence_number":seq,
                "item_id":"m","output_index":0,"content_index":0,"delta":"中😀"})
        }
        .to_string();
        let update = append(&mut live, &raw);
        visible.push_str(&update.text_delta);
        if seq % 31 == 0 {
            live.prepare(&raw).unwrap();
            assert!(live.confirm(&stored(&raw), true).unwrap().is_none());
        }
        if seq <= N / 2 {
            restored.replay_committed(&raw, &stored(&raw)).unwrap();
            if seq == N / 2 {
                assert_eq!(
                    live.committed_projection().snapshot(),
                    restored.committed_projection().snapshot()
                );
                std::mem::swap(&mut live, &mut restored);
                restored.abandon();
            }
        }
    }
    let expected = "中😀".repeat(N as usize);
    assert_eq!(visible, expected);
    let terminal = json!({"type":"response.completed","sequence_number":N+1,
        "response":{"id":"r","status":"completed","output":[{"id":"m","type":"message",
        "content":[{"type":"output_text","text":expected}]}]}})
    .to_string();
    let update = append(&mut live, &terminal);
    assert!(update.text_delta.is_empty());
    assert_eq!(update.completed_tools, Some(vec![]));
    live.finish().unwrap();
    assert_eq!(
        live.committed_projection().snapshot()["outputItems"][0]["content"][0]["text"],
        expected
    );
}
