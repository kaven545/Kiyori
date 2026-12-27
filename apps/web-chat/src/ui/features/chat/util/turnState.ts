import type { WebChatMessage, WebChatStreamEvent, WebUploadedAttachment } from './chatTypes';

function record(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function nonBlank(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0;
}

// 终态会清除排队消息。仅验证数组本身会把无法展示的坏附件当成有效回执。
function validAttachment(value: unknown): boolean {
  return record(value) && nonBlank(value.id) &&
    typeof value.file_name === 'string' && typeof value.mime_type === 'string' &&
    (value.file_size == null || (typeof value.file_size === 'number' &&
      Number.isSafeInteger(value.file_size) && value.file_size >= 0)) &&
    (value.content == null || typeof value.content === 'string') &&
    (value.asset_url == null || typeof value.asset_url === 'string');
}

function message(value: unknown, sender: 'assistant' | 'user'): value is WebChatMessage {
  return record(value) && nonBlank(value.id) && value.sender === sender &&
    typeof value.content_raw === 'string' && Number.isFinite(value.timestamp) &&
    Array.isArray(value.attachments) && value.attachments.every(validAttachment);
}

// 只有与当前 POST 绑定的完整事件才可改变受理和终态，不能用其他会话的帧清理草稿。
export function decodeEvent(name: string, raw: unknown, expectedChatId: string): WebChatStreamEvent {
  if (!record(raw) || raw.chat_id !== expectedChatId || raw.event !== name) {
    throw new Error('聊天事件与当前请求不匹配');
  }
  const chat_id = expectedChatId;
  switch (name) {
    case 'start':
      return { event: name, chat_id };
    case 'user_message':
      if (message(raw.message, 'user')) return { event: name, chat_id, message: raw.message };
      break;
    case 'assistant_delta':
      if (typeof raw.delta === 'string' && raw.delta.length > 0 &&
          (raw.message == null || message(raw.message, 'assistant'))) {
        return { event: name, chat_id, delta: raw.delta, message: raw.message };
      }
      break;
    case 'assistant_done':
      if (message(raw.message, 'assistant')) return { event: name, chat_id, message: raw.message };
      break;
    case 'error':
      if (nonBlank(raw.error)) return { event: name, chat_id, error: raw.error };
      break;
  }
  throw new Error('聊天事件缺少必填内容或格式无效');
}

export function decodeUpload(raw: unknown): WebUploadedAttachment {
  if (!record(raw) || !nonBlank(raw.attachment_id) || !nonBlank(raw.file_name) ||
      !nonBlank(raw.mime_type) || typeof raw.file_size !== 'number' ||
      !Number.isSafeInteger(raw.file_size) || raw.file_size < 0 ||
      (raw.expires_at != null && (typeof raw.expires_at !== 'number' ||
        !Number.isSafeInteger(raw.expires_at) || raw.expires_at < 0))) {
    throw new Error('附件上传结果不完整，请重试或移除附件');
  }
  return {
    attachment_id: raw.attachment_id, file_name: raw.file_name, mime_type: raw.mime_type,
    file_size: raw.file_size, expires_at: raw.expires_at ?? null
  };
}

export type SendOutcome = 'accepted' | 'rejected' | 'unknown' | 'aborted';

export interface SendAttempt {
  dispatched: boolean;
  accepted: boolean;
  outcome?: SendOutcome;
}

// 受理在 start 写出前已经可能发生。普通 error、取消、EOF 和传输异常都不能证明未提交。
export function settleSend(attempt: SendAttempt, signal: 'done' | 'rejection' | 'stop' | 'failure'): SendOutcome {
  if (attempt.outcome) return attempt.outcome;
  if (signal === 'done') {
    attempt.outcome = 'accepted';
  } else if (!attempt.dispatched) {
    attempt.outcome = signal === 'stop' ? 'aborted' : 'rejected';
  } else if (signal === 'rejection' && !attempt.accepted) {
    attempt.outcome = 'rejected';
  } else {
    attempt.outcome = 'unknown';
  }
  return attempt.outcome;
}
