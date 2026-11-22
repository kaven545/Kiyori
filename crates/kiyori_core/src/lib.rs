//! Kiyori Android 的协议与无状态算法核心；不持有宿主数据和权限。

#[cfg(feature = "anima-tokenizer")]
pub mod anima;
pub mod assistant;
pub mod memory;
pub mod transport;
