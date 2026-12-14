use super::*;

#[test]
fn shared_kotlin_request_fixtures_preserve_history_and_wire_parameters() {
    let fixtures: Value = serde_json::from_str(include_str!(
        "../../../../../tools/android/test/responses_request_parity.json"
    ))
    .unwrap();
    for case in fixtures["cases"].as_array().unwrap() {
        let name = case["name"].as_str().unwrap();
        let result = compile_request(
            &case["source"].to_string(),
            case["plain"].as_bool().unwrap(),
        );
        if let Some(error) = case["error"].as_str() {
            assert_eq!(result.unwrap_err().to_string(), error, "{name}");
        } else {
            let actual: Value =
                serde_json::from_str(&result.unwrap_or_else(|error| panic!("{name}: {error}")))
                    .unwrap();
            assert_eq!(actual, case["expected"], "{name}");
        }
    }
}

#[test]
fn unchanged_metadata_scan_borrows_the_original_history() {
    let mut source = "中文🙂".repeat(100_000) + "<meta provider='other'>keep</meta>  ";
    let original = source.as_ptr();
    let stripped = strip_metadata(&source);
    assert_eq!(stripped, source);
    assert!(std::ptr::eq(stripped.as_ptr(), original));
    strip_metadata_in_place(&mut source);
    assert!(std::ptr::eq(source.as_ptr(), original));
    let message = input_message("user", Value::String(source));
    assert!(std::ptr::eq(
        message["content"].as_str().unwrap().as_ptr(),
        original
    ));
    let mut mixed = "中<meta provider='openai:responses_reasoning'>a</meta>🙂  ".to_owned();
    strip_metadata_in_place(&mut mixed);
    assert_eq!(mixed, "中🙂");
}

#[test]
fn reasoning_expansion_stops_at_the_item_budget_before_decoding_the_next_tag() {
    let encoded =
        STANDARD_PAD_INDIFFERENT.encode(br#"{"reasoning_id":"rs_1","encrypted_content":"opaque"}"#);
    let tag = format!(r#"<meta provider="openai:responses_reasoning">{encoded}</meta>"#);
    let mut input = vec![Value::Null; MAX_ITEMS - 1];
    let message = json!({"content":format!("{tag}{tag}")});
    assert_eq!(
        append_reasoning_metadata(&message, &mut input),
        Err(RequestCompileError::Limit)
    );
    assert_eq!(input.len(), MAX_ITEMS);
    assert_eq!(input.last().unwrap()["id"], "rs_1");
    let invalid = json!({"content":r#"<meta provider="openai:responses_reasoning">!</meta>"#});
    assert_eq!(
        append_reasoning_metadata(&invalid, &mut input),
        Err(RequestCompileError::Limit)
    );
    input.clear();
    assert_eq!(
        append_reasoning_metadata(&invalid, &mut input),
        Err(RequestCompileError::InvalidReasoningMetadata)
    );
    let content = tag.repeat(MAX_ITEMS) + invalid["content"].as_str().unwrap();
    let source = json!({"messages":[{"role":"assistant","content":content}]}).to_string();
    assert!(source.len() < MAX_REQUEST_BYTES);
    assert_eq!(
        compile_request(&source, false),
        Err(RequestCompileError::Limit)
    );
}

#[test]
fn extension_text_never_replays_reasoning_metadata_as_visible_content() {
    let encoded =
        STANDARD_PAD_INDIFFERENT.encode(br#"{"reasoning_id":"rs_1","encrypted_content":"opaque"}"#);
    let tag = format!(r#"<meta provider="openai:responses_reasoning">{encoded}</meta>"#);
    let other = "<meta provider='other'>保留</meta>";
    for plain in [false, true] {
        for kind in ["text", "input_text", "output_text", "extension", ""] {
            let source = json!({"messages":[{"role":"assistant","content":[
                {"type":kind, "text":format!("答案{tag}{other}")}
            ]}]});
            let wire = compile_request(&source.to_string(), plain).unwrap();
            assert!(!wire.contains(&encoded), "kind={kind} plain={plain}");
            let request: Value = serde_json::from_str(&wire).unwrap();
            let items = request["input"].as_array().unwrap();
            assert_eq!(items.len(), if plain { 1 } else { 2 });
            if !plain {
                assert_eq!(items[0]["type"], "reasoning");
                assert_eq!(items[0]["encrypted_content"], "opaque");
            }
            assert_eq!(
                items.last().unwrap()["content"],
                json!([{"type":"input_text", "text":format!("答案{other}")}])
            );
        }
    }
}

#[test]
fn numeric_identity_is_exact_and_resource_limits_fail_before_submission() {
    assert_eq!(
        canonical_json(&json!({"\u{e000}":1,"\u{10000}":2})),
        "{\"\u{10000}\":2,\"\u{e000}\":1}"
    );
    let source = json!({"messages":[{"role":"assistant","tool_calls":[
        {"id":"a","function":{"name":"read","arguments":"{\"n\":9007199254740992}"}},
        {"id":"a","function":{"name":"read","arguments":"{\"n\":9007199254740993}"}}
    ]}]});
    assert_eq!(
        compile_request(&source.to_string(), false),
        Err(RequestCompileError::ToolIdentityConflict)
    );
    let arguments = " ".repeat(MAX_ARGUMENT_BYTES + 1);
    let source = json!({"messages":[{"role":"assistant","tool_calls":[{"id":"a","function":{"name":"read","arguments":arguments}}]}]});
    assert_eq!(
        compile_request(&source.to_string(), false),
        Err(RequestCompileError::Limit)
    );
    assert_eq!(
        compile_request(&" ".repeat(MAX_REQUEST_BYTES + 1), false),
        Err(RequestCompileError::Limit)
    );
    let source = json!({"messages":vec![json!({"role":"user","content":"x"});MAX_ITEMS+1]});
    assert_eq!(
        compile_request(&source.to_string(), false),
        Err(RequestCompileError::Limit)
    );
}

#[test]
fn plain_reasoning_replay_keeps_active_turn_and_strips_completed_prior_turns() {
    let source = json!({
        "messages": [
            {"role": "user", "content": "turn 1"},
            {"role": "assistant", "content": "<think>old thought</think>turn 1 answer"},
            {"role": "user", "content": "turn 2"},
            {
                "role": "assistant",
                "content": "<think>active tool thought</think>calling tool",
                "tool_calls": [
                    {"id": "call_1", "type": "function", "function": {"name": "read", "arguments": "{}"}}
                ]
            },
            {"role": "tool", "tool_call_id": "call_1", "content": "ok"}
        ]
    });
    let compiled: Value =
        serde_json::from_str(&compile_request(&source.to_string(), true).unwrap()).unwrap();
    let input = compiled["input"].as_array().unwrap();
    assert_eq!(input[0]["role"], "user");
    assert_eq!(input[1]["role"], "assistant");
    assert_eq!(input[1]["content"], "turn 1 answer");
    assert_eq!(input[2]["role"], "user");
    assert_eq!(input[3]["type"], "reasoning");
    assert_eq!(input[3]["content"][0]["text"], "active tool thought");
    assert_eq!(input[4]["role"], "assistant");
    assert_eq!(input[4]["content"], "calling tool");
    assert_eq!(input[5]["type"], "function_call");
    assert_eq!(input[6]["type"], "function_call_output");
}
