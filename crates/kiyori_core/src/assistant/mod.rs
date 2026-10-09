//! 自有模型协议核心；纯协议解析不拥有授权、副作用身份或持久化状态。
pub mod committed_responses;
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
pub mod usage;
