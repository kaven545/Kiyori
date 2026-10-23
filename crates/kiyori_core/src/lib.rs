//! Kiyori 共享核心。基础探针不持有或接管现有产品数据。

pub const BRIDGE_PROTOCOL_VERSION: u32 = 1;

pub mod assistant;
#[cfg(feature = "anima-tokenizer")]
pub mod anima;
pub mod memory;
pub mod transport;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BuildIdentity {
    pub product: &'static str,
    pub target_os: &'static str,
    pub target_arch: &'static str,
    pub protocol_version: u32,
}

pub fn build_identity() -> BuildIdentity {
    BuildIdentity {
        product: "Kiyori",
        target_os: std::env::consts::OS,
        target_arch: std::env::consts::ARCH,
        protocol_version: BRIDGE_PROTOCOL_VERSION,
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ProtocolMismatch {
    pub expected: u32,
    pub actual: u32,
}

impl std::fmt::Display for ProtocolMismatch {
    fn fmt(&self, formatter: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(
            formatter,
            "bridge protocol mismatch: expected {}, received {}",
            self.expected, self.actual
        )
    }
}

impl std::error::Error for ProtocolMismatch {}

pub fn verify_protocol(client_version: u32) -> Result<(), ProtocolMismatch> {
    // 绑定不一致时拒绝继续；不能用成功探针掩盖两侧协议已经漂移。
    if client_version != BRIDGE_PROTOCOL_VERSION {
        return Err(ProtocolMismatch {
            expected: BRIDGE_PROTOCOL_VERSION,
            actual: client_version,
        });
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mismatched_client_cannot_use_the_protocol() {
        assert_eq!(
            verify_protocol(BRIDGE_PROTOCOL_VERSION + 1),
            Err(ProtocolMismatch {
                expected: BRIDGE_PROTOCOL_VERSION,
                actual: BRIDGE_PROTOCOL_VERSION + 1
            })
        );
    }

    #[test]
    fn matching_client_can_observe_the_compiled_target() {
        assert!(verify_protocol(BRIDGE_PROTOCOL_VERSION).is_ok());
        let identity = build_identity();
        assert_eq!(identity.target_os, std::env::consts::OS);
        assert_eq!(identity.target_arch, std::env::consts::ARCH);
    }
}
