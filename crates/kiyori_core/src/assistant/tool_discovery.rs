//! 工具发现 wire 编译。enabled 必须来自既有模型能力编译，不能由工具数量推断端点能力。
use super::responses_request::RequestCompileError;
use serde_json::{Value, json};

const EAGER_NAMES: &[&str] = &[
    "read_file",
    "read_file_part",
    "list_files",
    "grep_code",
    "file_exists",
    "calculate",
    "use_package",
    "package_proxy",
];

pub struct ToolDiscoveryCompilation {
    pub tools: Vec<Value>,
    pub deferred_function_count: usize,
    pub tool_search_added: bool,
}

pub fn compile(
    source: &[Value],
    enabled: bool,
) -> Result<ToolDiscoveryCompilation, RequestCompileError> {
    if source.len() > 16384 {
        return Err(RequestCompileError::Limit);
    }
    if source.iter().any(|tool| !tool.is_object()) {
        return Err(RequestCompileError::InvalidField);
    }
    let mut tools = source.to_vec();
    let mut candidates = Vec::new();
    let mut has_search = false;
    if enabled {
        for (index, tool) in tools.iter().enumerate() {
            match tool.get("type").and_then(Value::as_str) {
                Some("tool_search") => has_search = true,
                Some("function") => {
                    let name = tool
                        .get("name")
                        .and_then(Value::as_str)
                        .unwrap_or("")
                        .trim();
                    if !name.is_empty() && !EAGER_NAMES.contains(&name) {
                        candidates.push(index);
                    }
                }
                _ => {}
            }
        }
    }
    let deferred_function_count = if candidates.len() >= 8 {
        candidates.len()
    } else {
        0
    };
    let tool_search_added = deferred_function_count > 0 && !has_search;
    if deferred_function_count > 0 {
        for index in candidates {
            tools[index]["defer_loading"] = json!(true);
        }
        if tool_search_added {
            tools.push(json!({"type":"tool_search"}));
        }
    }
    Ok(ToolDiscoveryCompilation {
        tools,
        deferred_function_count,
        tool_search_added,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn shared_kotlin_discovery_fixtures_preserve_threshold_eager_tools_and_source() {
        let fixtures: Value = serde_json::from_str(include_str!(
            "../../../../tools/cross_platform/test/responses_request_parity.json"
        ))
        .unwrap();
        for case in fixtures["tool_discovery_cases"].as_array().unwrap() {
            let source = case["source"].as_array().unwrap();
            let original = source.clone();
            let result = compile(source, case["enabled"].as_bool().unwrap()).unwrap();
            assert_eq!(
                result.tools,
                case["expected"].as_array().unwrap().to_vec(),
                "{}",
                case["name"]
            );
            assert_eq!(
                result.deferred_function_count,
                case["deferred_count"].as_u64().unwrap() as usize
            );
            assert_eq!(
                result.tool_search_added,
                case["search_added"].as_bool().unwrap()
            );
            assert_eq!(source, &original);
        }
    }
}
