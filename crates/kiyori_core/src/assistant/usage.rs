//! 原 Kotlin Responses 用量投影的纯协议迁移；未知、无效和真实零值保持可区分。
use serde_json::Value;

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

fn present(value: &Value, key: &str) -> bool {
    value.get(key).is_some_and(|value| !value.is_null())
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
    let write_details = if present(details, "cache_write_tokens") {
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
    let has_write = present(write_details, "cache_write_tokens");
    let write = if has_write {
        count(write_details, "cache_write_tokens")
    } else {
        Some(0)
    };
    let bounded_cached = cached.unwrap_or(0).min(total);
    let bounded_write = write.unwrap_or(0).min(total - bounded_cached);
    let cache_metric_state = if (present(usage, "prompt_cache_miss_tokens")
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
    let output_details = if present(primary_output, "reasoning_tokens") {
        primary_output
    } else {
        usage.get(alternate_output).unwrap_or(&Value::Null)
    };
    let reasoning = count(output_details, "reasoning_tokens").filter(|v| *v <= output_tokens);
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
}
