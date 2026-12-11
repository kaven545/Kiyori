use super::*;

#[test]
fn response_identity_aliases_must_agree_even_on_nonterminal_events() {
    for (nested, kind) in [true, false].into_iter().flat_map(|nested| {
        [
            "response.in_progress",
            "response.failed",
            "response.completed",
        ]
        .map(|kind| (nested, kind))
    }) {
        let mut stream = ResponsesToolStream::default();
        stream
            .observe(r#"{"type":"response.created","sequence_number":0,"response":{"id":"r"}}"#)
            .unwrap();
        let event = if nested {
            r#"{"type":"response.in_progress","sequence_number":1,"response":{"id":"r"},"response_id":"other"}"#
        } else {
            r#"{"type":"response.in_progress","sequence_number":1,"response":{"id":"other"},"response_id":"r"}"#
        };
        assert_eq!(
            stream.observe(&event.replace("response.in_progress", kind)),
            Err(ToolProtocolError::IdentityConflict)
        );
        assert_eq!(stream.finish(), Err(ToolProtocolError::Closed));
    }
}

#[test]
fn identity_alias_validation_rejects_bad_fields_and_preserves_optional_values() {
    for bad in [
        json!({"response":{"id":"r"},"response_id":false}),
        json!({"response":{"id":false},"response_id":"r"}),
        json!({"response":false,"response_id":"r"}),
    ] {
        assert_eq!(
            response_identity(&bad),
            Err(ToolProtocolError::InvalidField)
        );
    }
    assert_eq!(
        response_identity(
            &json!({"response":{"id":"r"},"response_id":"x".repeat(MAX_ID_BYTES + 1)})
        ),
        Err(ToolProtocolError::Limit)
    );
    for valid in [
        json!({"response":{"id":" r "},"response_id":"r"}),
        json!({"response":{"id":"r"},"response_id":null}),
        json!({"response":null,"response_id":"r"}),
        json!({"response_id":"r"}),
    ] {
        assert_eq!(response_identity(&valid), Ok("r"));
    }
    assert_eq!(response_identity(&json!({})), Ok(""));
}
use serde_json::json;

fn item(id: &str, call_id: &str, name: &str, arguments: &str) -> Value {
    json!({"type":"function_call", "id":id, "call_id":call_id, "name":name, "arguments":arguments})
}

#[test]
fn interleaved_deltas_terminal_filtered_order_and_original_json_are_preserved() {
    let mut group = ResponsesToolGroup::default();
    group.item(4, &item("i4", "c4", "second", "")).unwrap();
    group.item(1, &item("i1", "c1", "first", "")).unwrap();
    for (index, id, delta) in [
        (4, "i4", "{\"text\":\""),
        (1, "i1", "{\"n\":"),
        (4, "i4", "中中"),
        (1, "i1", "1}"),
        (4, "i4", "\"}"),
    ] {
        group
            .arguments(index, &json!({"item_id":id, "delta":delta}), false)
            .unwrap();
    }
    let calls = group
        .complete(Some(&json!([
            item("i4", "c4", "second", "{\"text\":\"中中\"}"),
            item("i1", "c1", "first", "{ \"n\" : 1 }"),
        ])))
        .unwrap();
    assert_eq!(
        calls
            .iter()
            .map(|call| call.output_index)
            .collect::<Vec<_>>(),
        [1, 4]
    );
    assert_eq!(calls[0].arguments, "{\"n\":1}");
    assert_eq!(calls[1].arguments, "{\"text\":\"中中\"}");
    assert_eq!(group.complete(None), Err(ToolProtocolError::Closed));
}

#[test]
fn partial_arguments_can_only_be_extended_to_complete_object() {
    let mut group = ResponsesToolGroup::default();
    group.item(0, &item("i", "c", "echo", "")).unwrap();
    group
        .arguments(0, &json!({"delta":"{\"text\":"}), false)
        .unwrap();
    let calls = group
        .complete(Some(&json!([item("i", "c", "echo", "{\"text\":\"ok\"}")])))
        .unwrap();
    assert_eq!(calls[0].arguments, "{\"text\":\"ok\"}");
}

#[test]
fn wrong_identity_name_or_field_poison_the_entire_group() {
    for wrong in [
        item("other", "c", "echo", "{}"),
        item("i", "other", "echo", "{}"),
        item("i", "c", "changed", "{}"),
        json!({"id":false}),
    ] {
        let mut group = ResponsesToolGroup::default();
        group.item(0, &item("i", "c", "echo", "{}")).unwrap();
        assert!(group.item(0, &wrong).is_err());
        assert_eq!(group.complete(None), Err(ToolProtocolError::Closed));
    }
    let mut group = ResponsesToolGroup::default();
    group.item(0, &item("i", "c", "echo", "{}")).unwrap();
    assert_eq!(
        group.item(1, &item("different", "c", "echo", "{}")),
        Err(ToolProtocolError::IdentityConflict)
    );
}

#[test]
fn omitted_or_duplicate_terminal_tools_do_not_publish_any_calls() {
    let mut group = ResponsesToolGroup::default();
    group.item(0, &item("i", "c", "echo", "{}")).unwrap();
    assert_eq!(
        group.complete(Some(&json!([]))),
        Err(ToolProtocolError::MissingTerminalTool)
    );
    let mut group = ResponsesToolGroup::default();
    group.item(0, &item("i", "c", "echo", "{}")).unwrap();
    assert_eq!(
        group.complete(Some(&json!([
            item("i", "c", "echo", "{}"),
            item("i", "c", "echo", "{}")
        ]))),
        Err(ToolProtocolError::DuplicateTerminalTool)
    );
}

#[test]
fn complete_json_object_is_required_not_empty_default_or_trailing_document() {
    for bad in ["", "[]", "null", "1", "{} {}", "{broken}", "{\"a\":"] {
        let mut group = ResponsesToolGroup::default();
        group.item(0, &item("i", "c", "echo", bad)).unwrap();
        assert_eq!(
            group.complete(None),
            Err(ToolProtocolError::InvalidArguments)
        );
    }
}

#[test]
fn semantic_equal_reordering_accepted_but_changed_values_and_prefix_reversal_rejected() {
    let mut group = ResponsesToolGroup::default();
    group
        .item(0, &item("i", "c", "echo", "{\"a\":1,\"b\":2}"))
        .unwrap();
    assert!(
        group
            .item(0, &item("i", "c", "echo", "{ \"b\":2, \"a\":1 }"))
            .is_ok()
    );
    assert!(
        group
            .item(0, &item("i", "c", "echo", "{\"a\":2,\"b\":2}"))
            .is_err()
    );
    let mut group = ResponsesToolGroup::default();
    group.item(0, &item("i", "c", "echo", "{\"a\":1}")).unwrap();
    assert!(group.item(0, &item("i", "c", "echo", "{\"a\":")).is_err());
}

#[test]
fn preview_never_supplies_executable_arguments_or_masks_omitted_tools() {
    let tool = item("f", "c", "echo", "{}");
    for output in [None, Some(json!([]))] {
        let mut stream = ResponsesToolStream::default();
        let preview = json!({"type":"response.created","sequence_number":0,"response":{"id":"r","output":[tool]}});
        assert!(stream.observe(&preview.to_string()).unwrap().is_none());
        let terminal = json!({"type":"response.completed","sequence_number":1,"response":{"id":"r","status":"completed","output":output}});
        assert!(matches!(
            stream.observe(&terminal.to_string()),
            Err(ToolProtocolError::MissingTerminalTool | ToolProtocolError::InvalidArguments)
        ));
        assert_eq!(stream.finish(), Err(ToolProtocolError::Closed));
    }
}

#[test]
fn preview_preserves_identity_when_terminal_list_is_filtered_and_reordered() {
    let first = item("f1", "c1", "echo", "{}");
    let second = item("f2", "c2", "other", "{}");
    let mut stream = ResponsesToolStream::default();
    let preview = json!({"type":"response.in_progress","sequence_number":1,"response":{"id":"r","output":[{"type":"message"},first,second]}});
    stream.observe(&preview.to_string()).unwrap();
    let terminal = json!({"type":"response.completed","sequence_number":2,"response":{"id":"r","status":"completed","output":[second,first]}});
    let calls = stream.observe(&terminal.to_string()).unwrap().unwrap();
    assert_eq!(
        calls
            .iter()
            .map(|call| (call.output_index, call.call_id.as_str()))
            .collect::<Vec<_>>(),
        [(1, "c1"), (2, "c2")]
    );
}

#[test]
fn terminal_only_tools_keep_unfiltered_output_position() {
    let mut group = ResponsesToolGroup::default();
    let calls = group
        .complete(Some(&json!([
            {"type":"reasoning"}, {"type":"message"}, item("i", "c", "echo", "{}")
        ])))
        .unwrap();
    assert_eq!(calls[0].output_index, 2);
}

#[test]
fn failed_or_cancelled_groups_discard_without_executable_calls() {
    let mut group = ResponsesToolGroup::default();
    group.item(0, &item("i", "c", "echo", "{}")).unwrap();
    group.discard();
    assert_eq!(group.complete(None), Err(ToolProtocolError::Closed));
    assert_eq!(
        group.item(0, &item("i", "c", "echo", "{}")),
        Err(ToolProtocolError::Closed)
    );
}

#[test]
fn bounded_group_and_arguments_do_not_accept_more_input_after_limit() {
    let mut group = ResponsesToolGroup::default();
    for index in 0..MAX_TOOLS as u32 {
        group
            .item(
                index,
                &item(&format!("i{index}"), &format!("c{index}"), "echo", "{}"),
            )
            .unwrap();
    }
    assert_eq!(
        group.item(MAX_TOOLS as u32, &item("next", "next", "echo", "{}")),
        Err(ToolProtocolError::Limit)
    );
    let mut group = ResponsesToolGroup::default();
    assert_eq!(
        group.arguments(
            0,
            &json!({"delta":"x".repeat(MAX_ARGUMENT_BYTES + 1)}),
            false
        ),
        Err(ToolProtocolError::Limit)
    );
    assert_eq!(group.complete(None), Err(ToolProtocolError::Closed));
}

#[test]
fn large_exact_json_numbers_do_not_collapse_to_equal_float() {
    let mut group = ResponsesToolGroup::default();
    group
        .item(
            0,
            &item("i", "c", "echo", "{\"n\":10000000000000000000000000000001}"),
        )
        .unwrap();
    assert_eq!(
        group.item(
            0,
            &item("i", "c", "echo", "{\"n\":10000000000000000000000000000002}")
        ),
        Err(ToolProtocolError::ArgumentsConflict)
    );
}

#[test]
fn actual_response_stream_only_completed_releases_group() {
    let mut stream = ResponsesToolStream::default();
    assert_eq!(
        stream.observe(r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#),
        Ok(None)
    );
    assert_eq!(
        stream.observe(
            &json!({"type":"response.output_item.added", "sequence_number":2, "output_index":0,
        "item":item("i", "c", "echo", "")})
            .to_string()
        ),
        Ok(None)
    );
    assert_eq!(stream.observe(r#"{"type":"response.function_call_arguments.delta","sequence_number":3,"output_index":0,"item_id":"i","delta":"{}"}"#), Ok(None));
    let calls = stream
        .observe(
            &json!({"type":"response.completed", "sequence_number":4, "response":{"id":"r", "status":"completed",
        "output":[item("i", "c", "echo", "{}")]}})
            .to_string(),
        )
        .unwrap()
        .unwrap();
    assert_eq!(calls.len(), 1);
    assert_eq!(stream.observe("[DONE]"), Ok(None));
    assert_eq!(stream.finish(), Ok(()));
    assert_eq!(
        stream.observe(r#"{"type":"response.completed"}"#),
        Err(ToolProtocolError::Closed)
    );
    assert_eq!(stream.finish(), Err(ToolProtocolError::Closed));
}

#[test]
fn eof_done_failure_or_wrong_response_identity_cannot_release_tools() {
    for terminal in [
        r#"{"type":"response.failed","sequence_number":2}"#,
        r#"{"type":"response.incomplete","sequence_number":2}"#,
        r#"{"type":"response.completed","sequence_number":2,"response":{"id":"r","status":"failed"}}"#,
        r#"{"type":"response.completed","sequence_number":2,"response":{"id":"other","status":"completed"}}"#,
        "[DONE]",
    ] {
        let mut stream = ResponsesToolStream::default();
        stream
            .observe(r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#)
            .unwrap();
        assert!(stream.observe(terminal).is_err());
        assert!(stream.finish().is_err());
    }
    let mut stream = ResponsesToolStream::default();
    assert_eq!(stream.finish(), Err(ToolProtocolError::TerminalMissing));
}

#[test]
fn event_gaps_replays_and_wrong_response_id_never_duplicate_argument_deltas() {
    for wrong in [
        json!({"type":"response.output_item.added", "sequence_number":1}),
        json!({"type":"response.output_item.added", "sequence_number":3}),
        json!({"type":"response.output_item.added", "sequence_number":"1"}),
        json!({"type":"response.output_item.added"}),
        json!({"type":"response.output_item.added", "sequence_number":2,"response_id":"other"}),
    ] {
        let mut stream = ResponsesToolStream::default();
        stream
            .observe(r#"{"type":"response.created","sequence_number":1,"response":{"id":"r"}}"#)
            .unwrap();
        assert!(stream.observe(&wrong.to_string()).is_err());
        assert_eq!(stream.finish(), Err(ToolProtocolError::Closed));
    }
}
