//! 自有模型协议与工具协调规则；持久化、权限界面和真实副作用仍由宿主唯一 owner 持有。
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
