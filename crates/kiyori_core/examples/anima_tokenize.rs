//! 本地对照 CLI；文件读取留在调用层，共享核心仅接受已读取的 JSON。

use kiyori_core::anima::{AnimaTokenizer, tokens_json};
use serde_json::{Value, json};
use std::fs::{File, OpenOptions};
use std::io::{Read, Write};
use std::path::Path;

fn read(path: &Path, maximum: u64) -> Result<String, Box<dyn std::error::Error>> {
    let mut result = String::new();
    File::open(path)?
        .take(maximum + 1)
        .read_to_string(&mut result)?;
    if result.len() as u64 > maximum {
        return Err("tokenizer probe input size limit".into());
    }
    Ok(result)
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<_> = std::env::args_os().collect();
    if args.len() != 5 {
        return Err("usage: anima_tokenize QWEN_JSON T5_JSON PROMPTS_JSON OUTPUT_JSON".into());
    }
    if Path::new(&args[4]).exists() {
        return Err("tokenizer probe output exists".into());
    }
    let qwen = read(Path::new(&args[1]), 16 * 1024 * 1024)?;
    let t5 = read(Path::new(&args[2]), 8 * 1024 * 1024)?;
    let prompts: Vec<String> = serde_json::from_str(&read(Path::new(&args[3]), 1024 * 1024)?)?;
    if prompts.is_empty() || prompts.len() > 128 {
        return Err("requires 1..128 prompts".into());
    }
    let tokenizer = AnimaTokenizer::from_json(&qwen, &t5)?;
    let records: Vec<Value> = prompts.iter().enumerate().map(|(index, prompt)| match tokenizer.encode(prompt) {
        Ok(tokens) => json!({"index":index,"tokens":serde_json::from_str::<Value>(&tokens_json(&tokens)).unwrap()}),
        Err(error) => json!({"index":index,"error":error}),
    }).collect();
    let report =
        json!({"status":"anima_tokenizer_executed","records":records,"device_executed":false});
    let mut output = OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(&args[4])?;
    writeln!(output, "{}", serde_json::to_string_pretty(&report)?)?;
    Ok(())
}
