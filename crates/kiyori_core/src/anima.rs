//! Anima 文本算法。模型安装/文件/生命周期属于 Android owner；此处不读取文件或联网。

use serde_json::{Value, json};
use tokenizers::Tokenizer;

const MAX_PROMPT_BYTES: usize = 16 * 1024;
const MAX_TOKENS: usize = 512;

pub struct AnimaTokens {
    pub qwen_ids: Vec<u32>,
    pub t5_ids: Vec<u32>,
    pub t5_weights: Vec<f32>,
}

pub struct AnimaTokenizer {
    qwen: Tokenizer,
    t5: Tokenizer,
}

impl AnimaTokenizer {
    pub fn from_json(qwen: &str, t5: &str) -> Result<Self, &'static str> {
        validate_json(qwen, 16 * 1024 * 1024, "BPE", 151643)?;
        validate_json(t5, 8 * 1024 * 1024, "Unigram", 32100)?;
        Ok(Self {
            qwen: Tokenizer::from_bytes(qwen.as_bytes())
                .map_err(|_| "ANIMA_QWEN_TOKENIZER_INVALID")?,
            t5: Tokenizer::from_bytes(t5.as_bytes()).map_err(|_| "ANIMA_T5_TOKENIZER_INVALID")?,
        })
    }

    pub fn encode(&self, prompt: &str) -> Result<AnimaTokens, &'static str> {
        if prompt.len() > MAX_PROMPT_BYTES || prompt.trim().is_empty() || prompt.contains('\0') {
            return Err("ANIMA_PROMPT_INVALID");
        }
        // 与锁定 ComfyUI 的 escape_important/token_weights 顺序一致；显式权重在嵌套中
        // 替换当前值，而非再相乘。该非直观规则由成对 tokenizer 夹具验证。
        let escaped = prompt.replace("\\)", "\0\u{1}").replace("\\(", "\0\u{2}");
        let segments = weighted_segments(&escaped, 1.0, 0)?;
        let mut result = AnimaTokens {
            qwen_ids: vec![],
            t5_ids: vec![],
            t5_weights: vec![],
        };
        for (segment, weight) in segments {
            let segment = segment.replace("\0\u{1}", ")").replace("\0\u{2}", "(");
            if segment.is_empty() {
                continue;
            }
            // 上游即使没有 embedding 目录，也在空白后的 embedding: 前独立分词。
            // 合并整段会改变 Qwen 的前导空格 token，不能当作普通等价拼接。
            for section in tokenizer_sections(&segment) {
                let qwen = self
                    .qwen
                    .encode(section, false)
                    .map_err(|_| "ANIMA_QWEN_ENCODE_FAILED")?;
                let t5 = self
                    .t5
                    .encode(section, false)
                    .map_err(|_| "ANIMA_T5_ENCODE_FAILED")?;
                result.qwen_ids.extend_from_slice(qwen.get_ids());
                result.t5_ids.extend_from_slice(t5.get_ids());
                result
                    .t5_weights
                    .extend(std::iter::repeat_n(weight as f32, t5.len()));
            }
            if result.qwen_ids.len() > MAX_TOKENS || result.t5_ids.len() >= MAX_TOKENS {
                return Err("ANIMA_PROMPT_TOKEN_LIMIT");
            }
        }
        result.t5_ids.push(1); // T5 每段不追加 EOS，合并后只追加一次，权重恒为 1。
        result.t5_weights.push(1.0);
        if result.qwen_ids.is_empty() {
            return Err("ANIMA_PROMPT_EMPTY_TOKENS");
        }
        if result
            .qwen_ids
            .iter()
            .any(|id| *id >= 151936 || *id == 151643)
            || result.t5_ids.iter().any(|id| *id >= 32128)
        {
            return Err("ANIMA_UNSUPPORTED_TOKEN_ID");
        }
        Ok(result)
    }
}

fn tokenizer_sections(text: &str) -> Vec<&str> {
    let mut sections = Vec::new();
    let mut start = 0;
    for (index, _) in text.match_indices("embedding:") {
        if text[..index]
            .chars()
            .next_back()
            .is_some_and(|value| value.is_whitespace() || matches!(value, '\u{1c}'..='\u{1f}'))
        {
            if start < index {
                sections.push(&text[start..index]);
            }
            start = index;
        }
    }
    if start < text.len() {
        sections.push(&text[start..]);
    }
    sections
}

fn validate_json(
    source: &str,
    maximum: usize,
    kind: &str,
    vocabulary: usize,
) -> Result<(), &'static str> {
    if source.len() > maximum {
        return Err("ANIMA_TOKENIZER_SIZE_LIMIT");
    }
    let value: Value = serde_json::from_str(source).map_err(|_| "ANIMA_TOKENIZER_JSON_INVALID")?;
    let model = &value["model"];
    let count = match &model["vocab"] {
        Value::Object(vocab) => vocab.len(),
        Value::Array(vocab) => vocab.len(),
        _ => 0,
    };
    // 禁止模型内置 padding/truncation 改变边界；超长输入由本层显式拒绝。
    if model["type"] != kind
        || count != vocabulary
        || !value["padding"].is_null()
        || !value["truncation"].is_null()
    {
        return Err("ANIMA_TOKENIZER_CONTRACT_MISMATCH");
    }
    Ok(())
}

fn weighted_segments(
    text: &str,
    current: f64,
    depth: usize,
) -> Result<Vec<(String, f64)>, &'static str> {
    if depth > 32 {
        return Err("ANIMA_PROMPT_NESTING_LIMIT");
    }
    let mut level = 0i32;
    let mut current_item = String::new();
    let mut pieces = Vec::new();
    for character in text.chars() {
        match character {
            '(' => {
                if level == 0 {
                    if !current_item.is_empty() {
                        pieces.push(std::mem::take(&mut current_item));
                    }
                    current_item.push('(');
                } else {
                    current_item.push(character);
                }
                level += 1;
                if level > 32 {
                    return Err("ANIMA_PROMPT_NESTING_LIMIT");
                }
            }
            ')' => {
                level -= 1;
                current_item.push(character);
                if level == 0 {
                    pieces.push(std::mem::take(&mut current_item));
                }
            }
            _ => current_item.push(character),
        }
    }
    if !current_item.is_empty() {
        pieces.push(current_item);
    }
    let mut output = Vec::new();
    for piece in pieces {
        if piece.len() >= 2 && piece.starts_with('(') && piece.ends_with(')') {
            let mut inside = piece[1..piece.len() - 1].to_owned();
            let mut weight = current * 1.1;
            if let Some(index) = inside.rfind(':').filter(|index| *index > 0) {
                if let Ok(explicit) = inside[index + 1..].trim().parse::<f64>() {
                    weight = explicit;
                    inside.truncate(index);
                }
            }
            if !weight.is_finite() || !(weight as f32).is_finite() {
                return Err("ANIMA_PROMPT_WEIGHT_INVALID");
            }
            output.extend(weighted_segments(&inside, weight, depth + 1)?);
        } else {
            output.push((piece, current));
        }
    }
    Ok(output)
}

pub fn tokens_json(tokens: &AnimaTokens) -> String {
    json!({"qwenIds":tokens.qwen_ids,"t5Ids":tokens.t5_ids,"t5Weights":tokens.t5_weights})
        .to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn nested_weights_match_upstream_replacement_rule() {
        assert_eq!(
            weighted_segments("a ((b:2):3) c", 1.0, 0).unwrap(),
            vec![("a ".into(), 1.0), ("b".into(), 2.0), (" c".into(), 1.0)]
        );
        assert_eq!(
            weighted_segments("((a))", 1.0, 0).unwrap(),
            vec![("a".into(), 1.1 * 1.1)]
        );
    }

    #[test]
    fn malformed_weight_and_deep_recursion_are_rejected() {
        assert!(weighted_segments("(a:NaN)", 1.0, 0).is_err());
        assert!(weighted_segments("(a:1e300)", 1.0, 0).is_err());
        let deep = format!("{}a{}", "(".repeat(33), ")".repeat(33));
        assert!(weighted_segments(&deep, 1.0, 0).is_err());
        assert_eq!(
            weighted_segments("(a:bad)", 1.0, 0).unwrap(),
            vec![("a:bad".into(), 1.1)]
        );
    }

    #[test]
    fn unbalanced_parentheses_preserve_upstream_text() {
        assert_eq!(
            weighted_segments("a (b", 1.0, 0).unwrap(),
            vec![("a ".into(), 1.0), ("(b".into(), 1.0)]
        );
        assert_eq!(
            weighted_segments("a)b", 1.0, 0).unwrap(),
            vec![("a)b".into(), 1.0)]
        );
    }

    #[test]
    fn tokenizer_shape_and_size_contract_precede_loading() {
        assert!(AnimaTokenizer::from_json("{}", "{}").is_err());
        assert_eq!(
            validate_json(&" ".repeat(32), 16, "BPE", 1),
            Err("ANIMA_TOKENIZER_SIZE_LIMIT")
        );
    }

    #[test]
    fn embedding_marker_keeps_upstream_segment_boundary() {
        assert_eq!(
            tokenizer_sections("foo embedding:style"),
            vec!["foo ", "embedding:style"]
        );
        assert_eq!(
            tokenizer_sections("embedding:style"),
            vec!["embedding:style"]
        );
        assert_eq!(
            tokenizer_sections("x\u{1c}embedding:y"),
            vec!["x\u{1c}", "embedding:y"]
        );
    }
}
