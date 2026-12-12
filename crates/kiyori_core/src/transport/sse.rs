//! WHATWG SSE framing。模型协议采用严格 UTF-8，损坏输入明确失败，不以替换字符改写参数。
use std::fmt;

pub const MAX_BUFFER_BYTES: usize = 1024 * 1024;
const MAX_ID_BYTES: usize = 4096;
const MAX_REUSABLE_LINE_BYTES: usize = 16 * 1024;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SseEvent {
    pub event_type: String,
    pub data: String,
    pub last_event_id: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SseError {
    InvalidUtf8,
    BufferLimit,
    IdentityLimit,
    Closed,
}
impl fmt::Display for SseError {
    fn fmt(&self, formatter: &mut fmt::Formatter<'_>) -> fmt::Result {
        // 不记录原始字段、模型内容或凭据，调用者记录稳定错误与执行身份。
        formatter.write_str(match self {
            Self::InvalidUtf8 => "SSE_INVALID_UTF8",
            Self::BufferLimit => "SSE_BUFFER_LIMIT",
            Self::IdentityLimit => "SSE_IDENTITY_LIMIT",
            Self::Closed => "SSE_DECODER_CLOSED",
        })
    }
}
impl std::error::Error for SseError {}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SseEnd {
    AtBoundary,
    /// EOF 不派发未闭合事件，调用者必须据 provider 终态决定失败/unknown。
    IncompleteEvent,
}

/// 单个网络流一个 decoder，逐字节产出帧，避免整块输出列表或整段回复累积。
pub struct SseDecoder {
    line: Vec<u8>,
    data: String,
    event_type: String,
    last_event_id: String,
    retry_millis: Option<u64>,
    after_cr: bool,
    first_line: bool,
    pending_block: bool,
    closed: bool,
}
impl Default for SseDecoder {
    fn default() -> Self {
        Self::new()
    }
}
impl SseDecoder {
    pub fn new() -> Self {
        Self {
            line: Vec::new(),
            data: String::new(),
            event_type: String::new(),
            last_event_id: String::new(),
            retry_millis: None,
            after_cr: false,
            first_line: true,
            pending_block: false,
            closed: false,
        }
    }

    /// retry 只是服务器建议的事实，不授权重发模型 POST 或自动恢复。
    pub fn retry_millis(&self) -> Option<u64> {
        self.retry_millis
    }

    pub fn is_closed(&self) -> bool {
        self.closed
    }

    pub fn push(&mut self, byte: u8) -> Result<Option<SseEvent>, SseError> {
        if self.closed {
            return Err(SseError::Closed);
        }
        let result = self.push_inner(byte);
        if result.is_err() {
            self.close();
        }
        result
    }

    fn push_inner(&mut self, byte: u8) -> Result<Option<SseEvent>, SseError> {
        if self.after_cr {
            self.after_cr = false;
            if byte == b'\n' {
                return Ok(None);
            }
        }
        if byte == b'\r' || byte == b'\n' {
            self.after_cr = byte == b'\r';
            return self.end_line();
        }
        if self.buffered_bytes() >= MAX_BUFFER_BYTES {
            return Err(SseError::BufferLimit);
        }
        self.line.push(byte);
        Ok(None)
    }

    fn line_text(bytes: &[u8], first_line: bool) -> Result<&str, SseError> {
        let line = std::str::from_utf8(bytes).map_err(|_| SseError::InvalidUtf8)?;
        // EOF 与换行符采用相同的 BOM 规则，不能跳过损坏的 UTF-8。
        Ok(if first_line {
            line.strip_prefix('\u{feff}').unwrap_or(line)
        } else {
            line
        })
    }

    fn end_line(&mut self) -> Result<Option<SseEvent>, SseError> {
        // 先移出再解析，行内容转入 data 时不能被预算重复计算。
        let mut bytes = std::mem::take(&mut self.line);
        let line = Self::line_text(&bytes, self.first_line)?;
        self.first_line = false;
        let result = self.process_line(line);
        if bytes.capacity() <= MAX_REUSABLE_LINE_BYTES {
            bytes.clear();
            self.line = bytes;
        }
        result
    }

    fn process_line(&mut self, line: &str) -> Result<Option<SseEvent>, SseError> {
        if line.is_empty() {
            self.pending_block = false;
            if self.data.is_empty() {
                self.event_type = String::new();
                return Ok(None);
            }
            // 每个 data 字段都追加 LF；空 data 字段也派发空事件。
            self.data.pop();
            let event_type = if self.event_type.is_empty() {
                "message".to_owned()
            } else {
                std::mem::take(&mut self.event_type)
            };
            return Ok(Some(SseEvent {
                event_type,
                data: std::mem::take(&mut self.data),
                last_event_id: self.last_event_id.clone(),
            }));
        }
        if line.starts_with(':') {
            return Ok(None);
        }
        let (field, value) = line.split_once(':').unwrap_or((line, ""));
        let value = value.strip_prefix(' ').unwrap_or(value);
        match field {
            "data" => {
                self.pending_block = true;
                if self.buffered_bytes() + value.len() + 1 > MAX_BUFFER_BYTES {
                    return Err(SseError::BufferLimit);
                }
                self.data.reserve(value.len() + 1);
                self.data.push_str(value);
                self.data.push('\n');
            }
            "event" => {
                self.pending_block = true;
                self.event_type = value.to_owned();
            }
            "id" if !value.contains('\0') => {
                self.pending_block = true;
                if value.len() > MAX_ID_BYTES {
                    return Err(SseError::IdentityLimit);
                }
                self.last_event_id.clear();
                self.last_event_id.push_str(value);
            }
            "retry" if !value.is_empty() && value.bytes().all(|byte| byte.is_ascii_digit()) => {
                // 超过本机计时范围不使用建议，不能 wrap 到零变为忙循环。
                if let Ok(millis) = value.parse() {
                    self.retry_millis = Some(millis);
                }
            }
            _ => {}
        }
        Ok(None)
    }

    fn buffered_bytes(&self) -> usize {
        self.line.len() + self.data.len() + self.event_type.len() + self.last_event_id.len()
    }
    fn close(&mut self) {
        // 关闭后永不重用，立即归还大帧缓冲，只保留可查询的重试建议。
        *self = Self {
            retry_millis: self.retry_millis,
            closed: true,
            ..Self::new()
        };
    }
    pub fn finish(&mut self) -> Result<SseEnd, SseError> {
        if self.closed {
            return Err(SseError::Closed);
        }
        // 不执行 end_line：EOF 不能伪造终止空行，也不能投影成完整工具参数。
        let end = Self::line_text(&self.line, self.first_line).map(|tail| {
            if self.pending_block
                || !self.data.is_empty()
                || (!tail.is_empty() && !tail.starts_with(':'))
            {
                SseEnd::IncompleteEvent
            } else {
                SseEnd::AtBoundary
            }
        });
        self.close();
        end
    }
}

#[cfg(test)]
mod tests;
