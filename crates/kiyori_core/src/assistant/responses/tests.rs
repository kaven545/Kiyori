use super::*;
use serde_json::json;

fn start() -> ResponsesStream {
    let mut stream = ResponsesStream::default();
    stream.observe(&json!({"type":"response.created","sequence_number":1,"response":{"id":"r","status":"in_progress"}}).to_string()).unwrap();
    stream
}
fn text(sequence: u64, kind: &str, value: &str) -> Value {
    let mut event = json!({"type":kind,"sequence_number":sequence,"output_index":0,"content_index":0,"item_id":"m"});
    event[if kind.ends_with(".delta") {
        "delta"
    } else {
        "text"
    }] = json!(value);
    event
}
fn completed(sequence: u64, output: Value) -> Value {
    json!({"type":"response.completed","sequence_number":sequence,"response":{"id":"r","status":"completed","output":output}})
}

#[test]
fn terminal_usage_merges_known_metrics_without_summing_or_reviving_bad_totals() {
    for input in [Value::Null, json!(0), json!("bad")] {
        let mut stream = start();
        for (sequence, usage) in [
            (
                2,
                json!({"input_tokens":100, "output_tokens":2,"output_tokens_details":{"reasoning_tokens":1}}),
            ),
            (
                3,
                json!({"input_tokens_details":{"cached_tokens":0},"output_tokens":4}),
            ),
        ] {
            let event = json!({"type":"response.in_progress","sequence_number":sequence,"response":{"id":"r","usage":usage}});
            assert!(
                stream
                    .observe(&event.to_string())
                    .unwrap()
                    .unwrap()
                    .usage
                    .is_none()
            );
        }
        let mut terminal = completed(4, json!([]));
        terminal["response"]["usage"] = json!({"input_tokens":input,"output_tokens_details":null});
        let update = stream.observe(&terminal.to_string()).unwrap().unwrap();
        if input.is_string() {
            assert!(update.usage.is_none());
            assert!(!update.reasoning_observed);
        } else {
            let usage = update.usage.unwrap();
            assert_eq!(
                usage.total_input_tokens,
                if input.is_null() { 100 } else { 0 }
            );
            assert_eq!(usage.output_tokens, 4);
            assert_eq!(usage.reasoning_tokens, 1);
            assert!(update.reasoning_observed);
        }
    }
}

#[test]
fn split_usage_cannot_accumulate_more_than_an_event() {
    let mut stream = start();
    let large = "x".repeat(MAX_EVENT_BYTES / 2);
    for (sequence, key) in [(2, "input_tokens"), (3, "output_tokens")] {
        let event = json!({"type":"response.in_progress","sequence_number":sequence,"response":{"id":"r","usage":{key:large}}});
        let wire = event.to_string();
        assert!(wire.len() < MAX_EVENT_BYTES);
        if sequence == 2 {
            stream.observe(&wire).unwrap();
        } else {
            assert_eq!(
                stream.observe(&wire).unwrap_err(),
                ResponseProtocolError::Limit
            );
            assert_eq!(
                stream.observe(&wire).unwrap_err(),
                ResponseProtocolError::Closed
            );
        }
    }
}

#[test]
fn refusal_deltas_done_and_terminal_are_visible_once_and_never_reasoning() {
    let mut stream = start();
    let mut visible = String::new();
    for (sequence, kind, field, value) in [
        (2, "response.refusal.delta", "delta", "不能"),
        (3, "response.refusal.delta", "delta", "不能"),
        (4, "response.refusal.done", "refusal", "不能不能执行"),
    ] {
        let mut event = json!({"type":kind,"sequence_number":sequence,"output_index":0,"content_index":0,"item_id":"m"});
        event[field] = json!(value);
        let update = stream.observe(&event.to_string()).unwrap().unwrap();
        visible.push_str(&update.text_delta);
        assert!(!update.reasoning_observed);
        assert!(update.reasoning_delta.is_empty());
        assert!(update.completed_tools.is_none());
    }
    let terminal = completed(
        5,
        json!([{"type":"message","id":"m","content":[{"type":"refusal","refusal":"不能不能执行"}]}]),
    );
    let update = stream.observe(&terminal.to_string()).unwrap().unwrap();
    visible.push_str(&update.text_delta);
    assert_eq!(visible, "不能不能执行");
    assert_eq!(update.completed_tools, Some(vec![]));
    stream.finish().unwrap();
}

#[test]
fn refusal_part_item_and_terminal_snapshots_preserve_missing_suffix_only() {
    let part = json!({"type":"refusal","refusal":"无法执行"});
    let item = json!({"type":"message","id":"m","content":[part.clone()]});
    for snapshot in [
        json!({"type":"response.content_part.done","sequence_number":2,"output_index":0,"content_index":0,"item_id":"m","part":part}),
        json!({"type":"response.output_item.done","sequence_number":2,"output_index":0,"item":item.clone()}),
        completed(2, json!([item.clone()])),
    ] {
        let mut stream = start();
        let update = stream.observe(&snapshot.to_string()).unwrap().unwrap();
        assert_eq!(update.text_delta, "无法执行");
        assert!(update.reasoning_delta.is_empty());
        if snapshot["type"] != "response.completed" {
            let terminal = stream
                .observe(&completed(3, json!([item.clone()])).to_string())
                .unwrap()
                .unwrap();
            assert!(terminal.text_delta.is_empty());
            stream.finish().unwrap();
        }
    }
}

#[test]
fn refusal_cannot_change_content_identity_or_replace_confirmed_prefix() {
    for first_type in ["response.refusal.delta", "response.output_text.delta"] {
        let mut stream = start();
        let first = text(2, first_type, "kept");
        stream.observe(&first.to_string()).unwrap();
        let other = if first_type == "response.refusal.delta" {
            "response.output_text.delta"
        } else {
            "response.refusal.delta"
        };
        assert_eq!(
            stream
                .observe(&text(3, other, "changed").to_string())
                .unwrap_err(),
            ResponseProtocolError::IdentityConflict
        );
        assert_eq!(stream.finish().unwrap_err(), ResponseProtocolError::Closed);
    }
    let mut stream = start();
    stream
        .observe(&text(2, "response.refusal.delta", "kept").to_string())
        .unwrap();
    assert_eq!(stream.observe(&completed(3,json!([{"type":"message","id":"m","content":[{"type":"refusal","refusal":"different"}]}])).to_string()).unwrap_err(),ResponseProtocolError::TextConflict);
}

#[test]
fn parsed_commit_path_matches_public_projection_for_text_reasoning_usage_and_tools() {
    let mut wire = ResponsesStream::default();
    let mut parsed = ResponsesStream::default();
    let reasoning = json!({"type":"reasoning","id":"thought","encrypted_content":"opaque","summary":[{"type":"summary_text","text":"分析"}]});
    let tool =
        json!({"type":"function_call","id":"f","call_id":"call","name":"echo","arguments":"{}"});
    let events = [
        json!({"type":"response.created","sequence_number":0,"response":{"id":"r","status":"in_progress"}}),
        json!({"type":"response.output_item.added","sequence_number":1,"output_index":0,"item":{"type":"reasoning","id":"thought","encrypted_content":"opaque","summary":[]}}),
        json!({"type":"response.reasoning_summary_text.delta","sequence_number":2,"output_index":0,"item_id":"thought","summary_index":0,"delta":"分析"}),
        json!({"type":"response.output_text.delta","sequence_number":3,"output_index":1,"item_id":"m","content_index":0,"delta":"中😀"}),
        json!({"type":"response.output_item.added","sequence_number":4,"output_index":2,"item":{"type":"function_call","id":"f","call_id":"call","name":"echo","arguments":""}}),
        json!({"type":"response.function_call_arguments.delta","sequence_number":5,"output_index":2,"item_id":"f","delta":"{}"}),
        json!({"type":"response.completed","sequence_number":6,"response":{"id":"r","status":"completed","output":[reasoning,{"type":"message","id":"m","content":[{"type":"output_text","text":"中😀"}]},tool],"usage":{"input_tokens":20,"input_tokens_details":{"cached_tokens":4},"output_tokens":6,"output_tokens_details":{"reasoning_tokens":2}}}}),
    ];
    for event in events {
        let left = wire.observe(&event.to_string()).unwrap().unwrap();
        let right = parsed.observe_value(&event).unwrap().unwrap();
        assert_eq!(
            (
                left.response_id,
                left.sequence_number,
                left.text_delta,
                left.reasoning_delta,
                left.reasoning_observed,
                left.reasoning_items_json,
                left.usage,
                left.completed_tools
            ),
            (
                right.response_id,
                right.sequence_number,
                right.text_delta,
                right.reasoning_delta,
                right.reasoning_observed,
                right.reasoning_items_json,
                right.usage,
                right.completed_tools
            ),
        );
    }
    wire.finish().unwrap();
    parsed.finish().unwrap();
    assert_eq!(
        parsed.observe_value(&json!({})).unwrap_err(),
        ResponseProtocolError::Closed
    );
}

#[test]
fn parsed_commit_path_matches_protocol_errors_and_closes_after_failure() {
    let cases = [
        text(4, "response.output_text.delta", "gap"),
        json!({"type":"response.output_text.delta","sequence_number":3,"output_index":0,"content_index":0,"item_id":"other","delta":"conflict"}),
        json!({"type":"response.output_text.delta","sequence_number":3,"output_index":0,"content_index":0,"item_id":"m","delta":42}),
        json!({"type":"response.failed","sequence_number":3,"response":{"id":"r","status":"failed"}}),
    ];
    for event in cases {
        let mut wire = start();
        let mut parsed = start();
        let first = text(2, "response.output_text.delta", "kept");
        wire.observe(&first.to_string()).unwrap();
        parsed.observe_value(&first).unwrap();
        assert_eq!(
            wire.observe(&event.to_string()).unwrap_err(),
            parsed.observe_value(&event).unwrap_err()
        );
        assert_eq!(
            wire.observe(&text(3, "response.output_text.delta", "unsafe").to_string())
                .unwrap_err(),
            ResponseProtocolError::Closed
        );
        assert_eq!(
            parsed
                .observe_value(&text(3, "response.output_text.delta", "unsafe"))
                .unwrap_err(),
            ResponseProtocolError::Closed
        );
    }
}

#[test]
fn real_delta_without_response_id_repeated_text_and_done_do_not_duplicate() {
    let mut stream = start();
    for (seq, delta) in [(2, "哈"), (3, "哈")] {
        let update = stream
            .observe(&text(seq, "response.output_text.delta", delta).to_string())
            .unwrap()
            .unwrap();
        assert_eq!(update.response_id, "r");
        assert_eq!(update.text_delta, delta);
        assert_eq!(update.sequence_number, seq);
    }
    let update = stream
        .observe(&text(4, "response.output_text.done", "哈哈！").to_string())
        .unwrap()
        .unwrap();
    assert_eq!(update.text_delta, "！");
    let update = stream.observe(&completed(5,json!([{"type":"message","id":"m","content":[{"type":"output_text","text":"哈哈！"}]}])).to_string()).unwrap().unwrap();
    assert!(update.text_delta.is_empty());
    assert_eq!(update.completed_tools, Some(vec![]));
    stream.observe("[DONE]").unwrap();
    stream.finish().unwrap();
    assert_eq!(
        stream.observe("[DONE]").unwrap_err(),
        ResponseProtocolError::Closed
    );
}

#[test]
fn terminal_only_and_per_part_completion_preserve_plain_and_summary_separators() {
    let mut stream = start();
    let output = json!([
        {"type":"reasoning","id":"rs","summary":[{"type":"summary_text","text":"一"},{"type":"summary_text","text":"二"}],"encrypted_content":"opaque"},
        {"type":"message","id":"m","content":[{"type":"output_text","text":"正文"},{"type":"output_text","text":"续"}]}
    ]);
    let mut event = completed(2, output);
    event["response"]["usage"] =
        json!({"input_tokens":3,"output_tokens":2,"output_tokens_details":{"reasoning_tokens":1}});
    let update = stream.observe(&event.to_string()).unwrap().unwrap();
    assert_eq!(update.text_delta, "正文续");
    assert_eq!(update.reasoning_delta, "一\n\n二");
    assert!(update.reasoning_observed);
    assert_eq!(update.reasoning_items_json.len(), 1);
    assert!(!update.reasoning_delta.contains("opaque"));
    assert_eq!(update.usage.unwrap().reasoning_tokens, 1);
    stream.finish().unwrap();
}

#[test]
fn summary_delta_done_part_done_item_done_completed_only_emit_missing_suffix() {
    let mut stream = start();
    let delta = json!({"type":"response.reasoning_summary_text.delta","sequence_number":2,"output_index":0,"summary_index":0,"item_id":"rs","delta":"思"});
    assert_eq!(
        stream
            .observe(&delta.to_string())
            .unwrap()
            .unwrap()
            .reasoning_delta,
        "思"
    );
    let done = json!({"type":"response.reasoning_summary_text.done","sequence_number":3,"output_index":0,"summary_index":0,"item_id":"rs","text":"思考"});
    assert_eq!(
        stream
            .observe(&done.to_string())
            .unwrap()
            .unwrap()
            .reasoning_delta,
        "考"
    );
    let part = json!({"type":"response.reasoning_summary_part.done","sequence_number":4,"output_index":0,"summary_index":0,"item_id":"rs","part":{"type":"summary_text","text":"思考"}});
    assert!(
        stream
            .observe(&part.to_string())
            .unwrap()
            .unwrap()
            .reasoning_delta
            .is_empty()
    );
    let item =
        json!({"type":"reasoning","id":"rs","summary":[{"type":"summary_text","text":"思考"}]});
    let event = json!({"type":"response.output_item.done","sequence_number":5,"output_index":0,"item":item});
    assert!(
        stream
            .observe(&event.to_string())
            .unwrap()
            .unwrap()
            .reasoning_delta
            .is_empty()
    );
    assert!(
        stream
            .observe(&completed(6, json!([item])).to_string())
            .unwrap()
            .unwrap()
            .reasoning_delta
            .is_empty()
    );
    stream.finish().unwrap();
}

#[test]
fn text_divergence_or_item_identity_collision_poison_whole_candidate() {
    for bad in [
        text(3, "response.output_text.done", "changed"),
        json!({"type":"response.output_text.delta","sequence_number":3,"output_index":1,"content_index":0,"item_id":"m","delta":"a"}),
    ] {
        let mut stream = start();
        stream
            .observe(&text(2, "response.output_text.delta", "original").to_string())
            .unwrap();
        assert!(stream.observe(&bad.to_string()).is_err());
        assert_eq!(
            stream
                .observe(&completed(4, json!([])).to_string())
                .unwrap_err(),
            ResponseProtocolError::Closed
        );
        assert_eq!(stream.finish().unwrap_err(), ResponseProtocolError::Closed);
    }
}

#[test]
fn errors_sequence_gaps_truncation_and_failed_terminal_never_offer_tools() {
    for event in [
        json!({"type":"error","sequence_number":2,"message":"failed"}),
        json!({"type":"response.failed","sequence_number":2,"response":{"id":"r","status":"failed"}}),
        text(3, "response.output_text.delta", "gap"),
    ] {
        let mut stream = start();
        assert!(stream.observe(&event.to_string()).is_err());
        assert!(stream.finish().is_err());
    }
    assert!(start().finish().is_err());
    assert!(start().observe("[DONE]").is_err());
    let mut stream = start();
    stream
        .observe(&completed(2, json!([])).to_string())
        .unwrap();
    assert!(stream.observe("{broken}").is_err());
    assert!(stream.finish().is_err());
}

#[test]
fn stream_and_terminal_tools_share_the_same_sequence_and_text_owner() {
    let mut stream = start();
    let tool =
        json!({"type":"function_call","id":"f","call_id":"c","name":"echo","arguments":"{}"});
    let added = json!({"type":"response.output_item.added","sequence_number":2,"output_index":0,"item":tool});
    stream.observe(&added.to_string()).unwrap();
    let event = completed(
        3,
        json!([tool,{"type":"message","id":"m","content":[{"type":"output_text","text":"ok"}]}]),
    );
    let update = stream.observe(&event.to_string()).unwrap().unwrap();
    assert_eq!(update.text_delta, "ok");
    assert_eq!(update.completed_tools.unwrap()[0].call_id, "c");
    stream.finish().unwrap();
}

#[test]
fn duplicate_terminal_ids_cannot_collapse_two_items_into_one_visible_delta() {
    let message = json!({"type":"message","id":"m","content":[{"type":"output_text","text":"x"}]});
    let mut stream = start();
    let terminal = completed(2, json!([message, message]));
    assert_eq!(
        stream.observe(&terminal.to_string()).unwrap_err(),
        ResponseProtocolError::IdentityConflict
    );
    assert_eq!(stream.finish(), Err(ResponseProtocolError::Closed));
}

#[test]
fn empty_part_still_binds_refusal_or_message_identity() {
    for (first, next) in [("refusal", "output_text"), ("output_text", "refusal")] {
        let mut stream = start();
        let empty = text(2, &format!("response.{first}.delta"), "");
        stream.observe(&empty.to_string()).unwrap();
        let changed = text(3, &format!("response.{next}.delta"), "x");
        assert_eq!(
            stream.observe(&changed.to_string()).unwrap_err(),
            ResponseProtocolError::IdentityConflict
        );
    }
}

#[test]
fn in_progress_snapshot_reserves_identity_without_early_emission() {
    let mut stream = start();
    let partial = json!({"type":"response.in_progress","sequence_number":2,"response":{"id":"r","output":[{"id":"m","type":"message","content":[{"type":"output_text","text":"wait"}]}]}});
    let update = stream.observe(&partial.to_string()).unwrap().unwrap();
    assert!(update.text_delta.is_empty());
    assert!(update.completed_tools.is_none());
    let mut wrong = text(3, "response.output_text.delta", "wait");
    wrong["output_index"] = json!(1);
    assert_eq!(
        stream.observe(&wrong.to_string()).unwrap_err(),
        ResponseProtocolError::IdentityConflict
    );
}

#[test]
fn terminal_list_position_does_not_rebind_an_observed_item_identity() {
    let mut stream = start();
    let tool =
        json!({"type":"function_call","id":"f","call_id":"c","name":"echo","arguments":"{}"});
    stream.observe(&json!({"type":"response.output_item.added","sequence_number":2,"output_index":3,"item":tool}).to_string()).unwrap();
    let update = stream
        .observe(&completed(3, json!([tool])).to_string())
        .unwrap()
        .unwrap();
    assert_eq!(update.completed_tools.unwrap()[0].output_index, 3);
    stream.finish().unwrap();
}

#[test]
fn terminal_part_reordering_and_middle_insertion_cannot_corrupt_published_text() {
    for contents in [
        json!([{"type":"output_text","text":"AX"},{"type":"output_text","text":"B"}]),
        json!([{"type":"output_text","text":"B"},{"type":"output_text","text":"A"}]),
    ] {
        let mut stream = start();
        let first = text(2, "response.output_text.delta", "A");
        stream.observe(&first.to_string()).unwrap();
        let mut second = text(3, "response.output_text.delta", "B");
        second["content_index"] = json!(1);
        stream.observe(&second.to_string()).unwrap();
        let event = completed(4, json!([{"type":"message","id":"m","content":contents}]));
        assert_eq!(
            stream.observe(&event.to_string()).unwrap_err(),
            ResponseProtocolError::TextConflict
        );
        assert!(stream.finish().is_err());
    }
}

#[test]
fn reported_reasoning_usage_can_observe_reasoning_without_visible_summary() {
    let mut stream = start();
    let mut event = completed(2, json!([]));
    event["response"]["usage"] =
        json!({"input_tokens":1,"output_tokens":2,"output_tokens_details":{"reasoning_tokens":1}});
    let update = stream.observe(&event.to_string()).unwrap().unwrap();
    assert!(update.reasoning_observed);
    assert!(update.reasoning_delta.is_empty());
}

#[test]
fn malformed_fields_large_output_and_replayed_sequence_fail_observably() {
    let mut stream = start();
    let mut event = text(2, "response.output_text.delta", "ok");
    event["delta"] = Value::Null;
    assert_eq!(
        stream.observe(&event.to_string()).unwrap_err(),
        ResponseProtocolError::InvalidField
    );
    let mut stream = start();
    assert_eq!(
        stream
            .observe(
                &text(
                    2,
                    "response.output_text.delta",
                    &"x".repeat(MAX_EVENT_BYTES)
                )
                .to_string()
            )
            .unwrap_err(),
        ResponseProtocolError::Limit
    );
    let mut stream = start();
    let event = text(2, "response.output_text.delta", "a").to_string();
    stream.observe(&event).unwrap();
    assert!(stream.observe(&event).is_err());
}

#[test]
fn codex_unsequenced_out_of_band_events_do_not_break_sequence_or_tools() {
    let mut stream = start();
    for oob in [
        json!({"type": "codex.rate_limits", "rate_limits": {"primary": {"used_percent": 12}}}),
        json!({"type": "codex.response.metadata", "turn_state": "abc"}),
        json!({"type": "responsesapi.websocket_timing", "duration_ms": 42}),
    ] {
        assert!(stream.observe(&oob.to_string()).unwrap().is_none());
    }
    let delta = stream
        .observe(&text(2, "response.output_text.delta", "hello").to_string())
        .unwrap()
        .unwrap();
    assert_eq!(delta.text_delta, "hello");
    let metadata = json!({"type": "response.metadata", "sequence_number": 3, "response_id": "r"});
    assert!(stream.observe(&metadata.to_string()).unwrap().is_some());
    let terminal = completed(
        4,
        json!([{"type":"message","id":"m","phase":"final_answer","content":[{"type":"output_text","text":"hello"}]}]),
    );
    let done = stream.observe(&terminal.to_string()).unwrap().unwrap();
    assert_eq!(done.completed_tools, Some(vec![]));
    stream.finish().unwrap();
}
