//! 自有模型协议与工具协调规则；持久化、权限界面和真实副作用仍由宿主唯一 owner 持有。
pub mod chatgpt_plan;
pub mod committed_responses;
pub mod execution_projection;
pub mod model_profile;
pub mod model_request;
pub mod prompt_cache;
pub mod request_compiler;
pub mod responses;
pub mod responses_execution;
pub mod responses_features;
pub mod responses_request;
pub mod responses_tools;
pub mod tool_discovery;
pub mod tool_invocation;
pub mod usage;

/// 与 Room 的 UTF-8、小写十六进制摘要保持一致。每个事件只申请一份最终字符串。
fn sha256_hex(value: &str) -> String {
    use sha2::{Digest, Sha256};

    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut output = String::with_capacity(64);
    for byte in Sha256::digest(value.as_bytes()) {
        output.push(HEX[(byte >> 4) as usize] as char);
        output.push(HEX[(byte & 15) as usize] as char);
    }
    output
}
