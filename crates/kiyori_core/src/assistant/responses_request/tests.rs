use super::*;

#[test]
fn shared_kotlin_request_fixtures_preserve_history_and_wire_parameters() {
    let fixtures: Value = serde_json::from_str(include_str!(
        "../../../../../tools/cross_platform/test/responses_request_parity.json"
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
