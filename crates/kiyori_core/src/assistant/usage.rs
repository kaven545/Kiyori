//! 原 Kotlin Responses 用量投影的纯协议迁移；未知、无效和真实零值保持可区分。
use serde_json::{Value, json};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum CacheMetricState {
    NotReported,
    Reported,
    Invalid,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UsageCounts {
    pub total_input_tokens: u32,
    pub actual_input_tokens: u32,
    pub cached_input_tokens: u32,
    pub cache_write_tokens: u32,
    pub output_tokens: u32,
    pub reasoning_tokens: u32,
    pub cache_metric_state: CacheMetricState,
    pub output_tokens_reported: bool,
    pub reasoning_tokens_reported: bool,
    pub cache_write_tokens_reported: bool,
}

impl UsageCounts {
    /// 固定 wire 名称，JNI 不依赖 Rust enum ordinal，也不重新计算任何计数。
    pub fn snapshot(&self) -> Value {
        json!({
            "totalInputTokens": self.total_input_tokens,
            "actualInputTokens": self.actual_input_tokens,
            "cachedInputTokens": self.cached_input_tokens,
            "cacheWriteTokens": self.cache_write_tokens,
            "outputTokens": self.output_tokens,
            "reasoningTokens": self.reasoning_tokens,
            "cacheMetricState": match self.cache_metric_state {
                CacheMetricState::NotReported => "NOT_REPORTED",
                CacheMetricState::Reported => "REPORTED",
                CacheMetricState::Invalid => "INVALID",
            },
            "outputTokensReported": self.output_tokens_reported,
            "reasoningTokensReported": self.reasoning_tokens_reported,
            "cacheWriteTokensReported": self.cache_write_tokens_reported,
        })
    }
}

pub fn project_usage_json(source: &str) -> Result<String, &'static str> {
    let source: Value = serde_json::from_str(source).map_err(|_| "MODEL_USAGE_INVALID_JSON")?;
    Ok(json!({"usage": parse_usage(&source).map(|usage| usage.snapshot())}).to_string())
}

const COUNTS: &[&str] = &[
    "prompt_tokens",
    "input_tokens",
    "completion_tokens",
    "output_tokens",
    "prompt_cache_hit_tokens",
    "prompt_cache_miss_tokens",
    "cached_tokens",
];
const DETAILS: &[&str] = &[
    "prompt_tokens_details",
    "input_tokens_details",
    "completion_tokens_details",
    "output_tokens_details",
];

/// 单个请求的累计快照合并；不是求和，也不创建持久化事实或跨请求状态。
/// 非空坏值必须覆盖旧快照，否则旧命中数会冒充新上报；缺失/null 则不撤销已有上报。
/// 仅保留协议计数字段，剥离 attribution / sub2api_cache_creation_simulation 等供应商扩展元数据，
/// 避免单帧数 KB 扩展树在流式观测与 JNI 往返中膨胀。
pub fn merge_usage(previous: &Value, update: &Value) -> Value {
    merge_fields(previous, update)
}

/// writer 与 HTTP 观测共用同一有界字段合并规则。
pub(super) fn merge_response_usage(previous: &Value, update: &Value) -> Value {
    merge_fields(previous, update)
}

fn latest<'a>(previous: &'a Value, update: &'a Value, key: &str) -> Option<&'a Value> {
    update
        .get(key)
        .filter(|v| !v.is_null())
        .or_else(|| previous.get(key).filter(|v| !v.is_null()))
}

fn merge_fields(previous: &Value, update: &Value) -> Value {
    let mut merged = serde_json::Map::new();
    for &key in COUNTS {
        if let Some(value) = latest(previous, update, key) {
            merged.insert(key.into(), value.clone());
        }
    }
    for &key in DETAILS {
        let Some(incoming) = latest(previous, update, key) else {
            continue;
        };
        if incoming.is_object() {
            let mut details = serde_json::Map::new();
            for metric in [
                "cached_tokens",
                "cache_write_tokens",
                "cache_write_tokens_details",
                "reasoning_tokens",
                "thinking_tokens",
            ] {
                if let Some(value) = latest(&previous[key], incoming, metric) {
                    details.insert(metric.into(), value.clone());
                }
            }
            merged.insert(key.into(), Value::Object(details));
        } else {
            merged.insert(key.into(), incoming.clone());
        }
    }
    Value::Object(merged)
}

/// 宿主持有返回的 snapshot，下次调用显式传入；没有第二份隐藏的 Rust 累计器。
pub fn observe_usage_json(previous: &str, update: &str) -> Result<String, &'static str> {
    let previous: Value = serde_json::from_str(previous).map_err(|_| "MODEL_USAGE_INVALID_JSON")?;
    let update: Value = serde_json::from_str(update).map_err(|_| "MODEL_USAGE_INVALID_JSON")?;
    if !previous.is_object() || !update.is_object() {
        return Err("MODEL_USAGE_INVALID_SNAPSHOT");
    }
    let snapshot = merge_usage(&previous, &update);
    Ok(json!({
        "snapshot": snapshot.to_string(),
        "usage": parse_usage(&snapshot).map(|usage| usage.snapshot()),
    })
    .to_string())
}

fn present(value: &Value, key: &str) -> bool {
    value.get(key).is_some_and(|value| !value.is_null())
}

fn malformed_details(value: &Value, key: &str) -> bool {
    present(value, key) && !value[key].is_object()
}

/// 与 ProviderUsageNumbers 的 BigDecimal.intValueExact 一致：接受整值小数和指数，
/// 绝不经过 f64，避免大整数、极小分数或科学计数法舍入成有效 token 数。
fn count(value: &Value, key: &str) -> Option<u32> {
    let value = value.get(key)?;
    let text = match value {
        Value::String(text) => text.clone(),
        Value::Number(number) => number.to_string(),
        _ => return None,
    };
    exact_count(&text)
}

fn exact_count(text: &str) -> Option<u32> {
    let mut text = text;
    let negative = text.starts_with('-');
    if text.starts_with(['+', '-']) {
        text = &text[1..];
    }
    let mut exponent_parts = text.split(['e', 'E']);
    let mantissa = exponent_parts.next()?;
    let exponent = match exponent_parts.next() {
        Some(text) => text.parse::<i32>().ok()?,
        None => 0,
    };
    if exponent_parts.next().is_some() {
        return None;
    }
    let mut digits = String::new();
    let mut fractional = None;
    for byte in mantissa.bytes() {
        match byte {
            b'.' if fractional.is_none() => fractional = Some(0_i32),
            b'0'..=b'9' => {
                digits.push(byte as char);
                if let Some(fractional) = &mut fractional {
                    *fractional = fractional.checked_add(1)?;
                }
            }
            _ => return None,
        }
    }
    if digits.is_empty() {
        return None;
    }
    let scale = fractional.unwrap_or(0).checked_sub(exponent)?;
    let digits = digits.trim_start_matches('0');
    if digits.is_empty() {
        return Some(0);
    }
    if negative {
        return None;
    }
    let (digits, zeros) = if scale > 0 {
        let scale = scale as usize;
        if scale >= digits.len() || !digits[digits.len() - scale..].bytes().all(|b| b == b'0') {
            return None;
        }
        (&digits[..digits.len() - scale], 0)
    } else {
        (digits, -(scale as i64))
    };
    if digits.len() as i64 + zeros > 10 {
        return None;
    }
    let value: u64 = digits.parse().ok()?;
    let value = value.checked_mul(10_u64.pow(zeros as u32))?;
    (value <= i32::MAX as u64).then_some(value as u32)
}

fn sum_cache_write_details(details: &Value) -> Option<u32> {
    let bucket = details.get("cache_write_tokens_details")?;
    let object = bucket.as_object()?;
    let mut total: u64 = 0;
    let mut found = false;
    for (key, _) in object {
        if !key.ends_with("_tokens") {
            continue;
        }
        let value = count(bucket, key)?;
        total = total.checked_add(u64::from(value))?;
        found = true;
    }
    (found && total <= i32::MAX as u64).then_some(total as u32)
}

pub fn parse_usage(usage: &Value) -> Option<UsageCounts> {
    if !usage.is_object() {
        return None;
    }
    let hit = count(usage, "prompt_cache_hit_tokens");
    let miss = count(usage, "prompt_cache_miss_tokens");
    let input = if present(usage, "prompt_tokens") {
        "prompt_tokens"
    } else {
        "input_tokens"
    };
    let output = if present(usage, "completion_tokens") {
        "completion_tokens"
    } else {
        "output_tokens"
    };
    let total = if present(usage, input) {
        count(usage, input)?
    } else {
        let sum = hit?.checked_add(miss?)?;
        if sum > i32::MAX as u32 {
            return None;
        }
        sum
    };
    let output_tokens = if present(usage, output) {
        count(usage, output)?
    } else {
        0
    };
    // 与 Kotlin 协议适配器一致：按输入总数选择对应 details，避免另一套空桶遮挡缓存。
    let (primary_details, secondary_details) = if input == "input_tokens" {
        ("input_tokens_details", "prompt_tokens_details")
    } else {
        ("prompt_tokens_details", "input_tokens_details")
    };
    let details = usage
        .get(primary_details)
        .filter(|v| v.is_object())
        .or_else(|| usage.get(secondary_details).filter(|v| v.is_object()))
        .unwrap_or(&Value::Null);
    let alternate_details = usage.get(secondary_details).unwrap_or(&Value::Null);
    let read_details = if present(details, "cached_tokens") {
        details
    } else {
        alternate_details
    };
    let write_details = if present(details, "cache_write_tokens")
        || present(details, "cache_write_tokens_details")
    {
        details
    } else {
        alternate_details
    };
    let cached = if present(usage, "prompt_cache_hit_tokens") {
        hit
    } else if present(read_details, "cached_tokens") {
        count(read_details, "cached_tokens")
    } else if present(usage, "cached_tokens") {
        count(usage, "cached_tokens")
    } else {
        Some(0)
    };
    let has_cache = present(usage, "prompt_cache_hit_tokens")
        || present(usage, "cached_tokens")
        || present(read_details, "cached_tokens");
    let has_direct_write = present(write_details, "cache_write_tokens");
    let has_detailed_write = !has_direct_write
        && present(write_details, "cache_write_tokens_details")
        && write_details["cache_write_tokens_details"]
            .as_object()
            .is_some_and(|obj| obj.keys().any(|k| k.ends_with("_tokens")));
    let has_write = has_direct_write || has_detailed_write;
    let write = if has_direct_write {
        count(write_details, "cache_write_tokens")
    } else if has_detailed_write {
        sum_cache_write_details(write_details)
    } else {
        Some(0)
    };
    let bounded_cached = cached.unwrap_or(0).min(total);
    let bounded_write = write.unwrap_or(0).min(total - bounded_cached);
    let cache_metric_state = if malformed_details(usage, "input_tokens_details")
        || malformed_details(usage, "prompt_tokens_details")
        || (present(usage, "prompt_cache_miss_tokens")
            && hit.zip(miss).map(|(h, m)| h as u64 + m as u64) != Some(total as u64))
        || cached.is_none()
        || cached.is_some_and(|v| v > total)
        || write.is_none()
        || cached
            .zip(write)
            .is_none_or(|(h, w)| h as u64 + w as u64 > total as u64)
    {
        CacheMetricState::Invalid
    } else if !has_cache {
        CacheMetricState::NotReported
    } else {
        CacheMetricState::Reported
    };
    let (primary_output, alternate_output) = if output == "output_tokens" {
        ("output_tokens_details", "completion_tokens_details")
    } else {
        ("completion_tokens_details", "output_tokens_details")
    };
    let primary_output = usage.get(primary_output).unwrap_or(&Value::Null);
    let output_details = if present(primary_output, "reasoning_tokens")
        || present(primary_output, "thinking_tokens")
    {
        primary_output
    } else {
        usage.get(alternate_output).unwrap_or(&Value::Null)
    };
    let reasoning_raw = if present(output_details, "reasoning_tokens") {
        count(output_details, "reasoning_tokens")
    } else if present(output_details, "thinking_tokens") {
        count(output_details, "thinking_tokens")
    } else {
        None
    };
    let reasoning = reasoning_raw.filter(|v| {
        *v <= output_tokens
            && !malformed_details(usage, "output_tokens_details")
            && !malformed_details(usage, "completion_tokens_details")
    });
    Some(UsageCounts {
        total_input_tokens: total,
        actual_input_tokens: total - bounded_cached - bounded_write,
        cached_input_tokens: bounded_cached,
        cache_write_tokens: bounded_write,
        output_tokens,
        reasoning_tokens: reasoning.unwrap_or(0),
        cache_metric_state,
        output_tokens_reported: present(usage, output),
        reasoning_tokens_reported: reasoning.is_some(),
        cache_write_tokens_reported: has_write && cache_metric_state != CacheMetricState::Invalid,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn shared_usage_fixtures_match_standalone_and_cumulative_projections() {
        let fixture: Value = serde_json::from_str(include_str!(
            "../../../../tools/android/test/usage_parity.json"
        ))
        .unwrap();
        for case in fixture["cases"].as_array().unwrap() {
            let projected: Value =
                serde_json::from_str(&project_usage_json(&case["usage"].to_string()).unwrap())
                    .unwrap();
            assert_eq!(projected["usage"], case["expected"], "{}", case["name"]);
        }
        for sequence in fixture["sequences"].as_array().unwrap() {
            let mut snapshot = "{}".to_owned();
            let mut writer = Value::Null;
            for (index, update) in sequence["updates"].as_array().unwrap().iter().enumerate() {
                let result: Value = serde_json::from_str(
                    &observe_usage_json(&snapshot, &update.to_string()).unwrap(),
                )
                .unwrap();
                assert_eq!(
                    result["usage"], sequence["expected"][index],
                    "{} step {index}",
                    sequence["name"]
                );
                snapshot = result["snapshot"].as_str().unwrap().to_owned();
                writer = merge_response_usage(&writer, update);
                assert_eq!(
                    parse_usage(&writer),
                    parse_usage(&serde_json::from_str(&snapshot).unwrap())
                );
            }
        }
    }

    #[test]
    fn cumulative_observation_is_pure_bounded_to_protocol_fields_and_rejects_bad_snapshots() {
        let previous = json!({"input_tokens":100,"input_tokens_details":{"cached_tokens":80}});
        let original = previous.clone();
        let update = json!({"input_tokens_details":{"cached_tokens":null,"ignored":"private"},"unknown":"private"});
        assert_eq!(merge_usage(&previous, &update), original);
        assert_eq!(previous, original);
        for (previous, update, code) in [
            ("[]", "{}", "MODEL_USAGE_INVALID_SNAPSHOT"),
            ("{}", "null", "MODEL_USAGE_INVALID_SNAPSHOT"),
            ("{", "{}", "MODEL_USAGE_INVALID_JSON"),
        ] {
            assert_eq!(observe_usage_json(previous, update).unwrap_err(), code);
        }
        assert_eq!(
            project_usage_json("{secret").unwrap_err(),
            "MODEL_USAGE_INVALID_JSON"
        );
    }

    #[test]
    fn empty_primary_details_does_not_hide_reported_read_and_write() {
        let usage = parse_usage(&json!({"input_tokens":100,"input_tokens_details":{},
            "prompt_tokens_details":{"cached_tokens":60,"cache_write_tokens":20},"output_tokens":5})).unwrap();
        assert_eq!(usage.cached_input_tokens, 60);
        assert_eq!(usage.cache_write_tokens, 20);
        assert_eq!(usage.actual_input_tokens, 20);
        assert_eq!(usage.cache_metric_state, CacheMetricState::Reported);
        let write_only = parse_usage(&json!({"input_tokens":100,
            "input_tokens_details":{"cache_write_tokens":20},"output_tokens":5}))
        .unwrap();
        assert_eq!(write_only.cache_metric_state, CacheMetricState::NotReported);
    }

    #[test]
    fn exact_decimal_never_rounds_fraction_or_overflow_into_tokens() {
        for (text, expected) in [
            ("0", Some(0)),
            ("-0.0", Some(0)),
            ("+1.20e1", Some(12)),
            (".5e1", Some(5)),
            ("2147483647.000", Some(2147483647)),
            ("1e-900", None),
            ("1.0000000000000000000001", None),
            ("2147483648", None),
            ("1e2147483647", None),
            ("-1", None),
            (" 1", None),
            ("1e", None),
            (".", None),
            ("1.2.3", None),
        ] {
            assert_eq!(exact_count(text), expected, "{text}");
        }
    }

    #[test]
    fn no_usage_is_not_a_reported_zero_and_invalid_totals_are_rejected() {
        for usage in [
            Value::Null,
            json!({}),
            json!({"input_tokens":false}),
            json!({"input_tokens":1,"output_tokens":"1.1"}),
            json!({"input_tokens":"2147483648"}),
        ] {
            assert_eq!(parse_usage(&usage), None);
        }
        let usage = parse_usage(&json!({"input_tokens":0})).unwrap();
        assert_eq!(usage.cache_metric_state, CacheMetricState::NotReported);
        assert!(!usage.output_tokens_reported);
        assert_eq!(usage.output_tokens, 0);
    }

    #[test]
    fn responses_details_are_not_hidden_by_empty_chat_details() {
        let usage = parse_usage(&json!({"input_tokens":9122,"output_tokens":5,
            "prompt_tokens_details":{},"input_tokens_details":{"cached_tokens":8960}}))
        .unwrap();
        assert_eq!(usage.cached_input_tokens, 8960);
        assert_eq!(usage.actual_input_tokens, 162);
        assert_eq!(usage.cache_metric_state, CacheMetricState::Reported);
    }

    #[test]
    fn cache_write_is_disjoint_and_reasoning_is_a_subset_of_output() {
        let usage = parse_usage(&json!({"input_tokens":100,"output_tokens":20,"input_tokens_details":{"cached_tokens":30,"cache_write_tokens":10},"output_tokens_details":{"reasoning_tokens":12}})).unwrap();
        assert_eq!(
            (
                usage.actual_input_tokens,
                usage.cached_input_tokens,
                usage.cache_write_tokens
            ),
            (60, 30, 10)
        );
        assert_eq!(usage.cache_metric_state, CacheMetricState::Reported);
        assert!(usage.cache_write_tokens_reported && usage.reasoning_tokens_reported);
        assert_eq!(usage.reasoning_tokens, 12);
    }

    #[test]
    fn malformed_cache_retains_invalid_state_and_cannot_claim_a_hit() {
        for cache in [
            json!(false),
            json!(-1),
            json!(101),
            json!("0.0000000000000001"),
        ] {
            let usage = parse_usage(&json!({"input_tokens":100,"output_tokens":4,"cached_tokens":cache,"output_tokens_details":{"reasoning_tokens":5}})).unwrap();
            assert_eq!(usage.cache_metric_state, CacheMetricState::Invalid);
            assert!(!usage.reasoning_tokens_reported);
            assert_eq!(usage.reasoning_tokens, 0);
        }
    }

    #[test]
    fn provider_aliases_priority_derived_input_and_metric_contradiction_match_host() {
        let usage = parse_usage(&json!({"prompt_cache_hit_tokens":20,"prompt_cache_miss_tokens":80,"completion_tokens":2})).unwrap();
        assert_eq!(usage.total_input_tokens, 100);
        assert_eq!(usage.actual_input_tokens, 80);
        let usage = parse_usage(&json!({"prompt_tokens":90,"input_tokens":100,"prompt_cache_hit_tokens":20,"prompt_cache_miss_tokens":80})).unwrap();
        assert_eq!(usage.total_input_tokens, 90);
        assert_eq!(usage.cache_metric_state, CacheMetricState::Invalid);
        assert_eq!(
            parse_usage(
                &json!({"prompt_cache_hit_tokens":2147483647,"prompt_cache_miss_tokens":1})
            ),
            None
        );
    }

    #[test]
    fn vendor_metadata_blobs_are_stripped_and_detailed_write_and_thinking_tokens_are_parsed() {
        let noisy = json!({
            "input_tokens": 1000,
            "input_tokens_details": {
                "cached_tokens": 600,
                "cache_write_tokens_details": {"ttl_30m_tokens": 120, "ttl_12h_tokens": 80}
            },
            "output_tokens": 90,
            "output_tokens_details": {"thinking_tokens": 55},
            "attribution": {"items": vec!["huge"; 256]},
            "sub2api_cache_creation_simulation": {"simulated": true}
        });
        let merged = merge_usage(&json!({}), &noisy);
        assert!(merged.get("attribution").is_none());
        assert!(merged.get("sub2api_cache_creation_simulation").is_none());
        let parsed = parse_usage(&merged).unwrap();
        assert_eq!(parsed.total_input_tokens, 1000);
        assert_eq!(parsed.cached_input_tokens, 600);
        assert_eq!(parsed.cache_write_tokens, 200);
        assert_eq!(parsed.actual_input_tokens, 200);
        assert_eq!(parsed.reasoning_tokens, 55);
        assert!(parsed.cache_write_tokens_reported);
        assert!(parsed.reasoning_tokens_reported);
        assert_eq!(parsed.cache_metric_state, CacheMetricState::Reported);
    }
}
