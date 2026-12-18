import type { KeyboardEvent } from 'react';
import { ApiError } from '../util/chatApi';
import type {
  ContextStatsSnapshot,
  WebChatMessage,
  WebChatSummary,
  WebInputSettingsState
} from '../util/chatTypes';

const CONTEXT_WINDOW_MAX = 16_000;

export function normalizeError(error: unknown): string {
  if (error instanceof Error && error.message.trim().length > 0) {
    return error.message;
  }
  return '发生未知错误';
}

export function buildVisibleChats(chats: WebChatSummary[], search: string): WebChatSummary[] {
  const query = search.trim().toLowerCase();
  if (!query) {
    return chats;
  }

  return chats.filter((chat) => {
    const title = chat.title.toLowerCase();
    const group = (chat.group ?? '').toLowerCase();
    return title.includes(query) || group.includes(query);
  });
}

/**
 * WEB-13：区分“服务端实测已用上下文”与“本次草稿估算”，已有实测用量时不再 O(N) 重扫全部消息，
 * 且百分比允许如实达到 100%+（不再封顶 99%），并与发送前超限确认共用同一口径。
 */
export function buildContextStats(
  messages: WebChatMessage[],
  messageInput: string,
  inputSettings?: WebInputSettingsState | null,
  pendingAttachmentCount = 0
): ContextStatsSnapshot {
  const hasServerWindow = typeof inputSettings?.current_window_tokens === 'number';
  const usedContextValue = hasServerWindow
    ? Math.max(0, inputSettings.current_window_tokens)
    : messages.reduce((sum, message) => sum + message.content_raw.length, 0);
  const draftEstimatedValue = messageInput.trim().length;
  const currentValue = usedContextValue + draftEstimatedValue;
  const maxValue =
    typeof inputSettings?.max_window_tokens === 'number' && inputSettings.max_window_tokens > 0
      ? inputSettings.max_window_tokens
      : CONTEXT_WINDOW_MAX;
  const rawPercent = maxValue > 0 ? Math.round((currentValue / maxValue) * 100) : 0;
  const percent = Math.max(0, rawPercent);

  return {
    currentValue,
    usedContextValue,
    draftEstimatedValue,
    maxValue,
    percent,
    hasUnmeasuredAttachments: pendingAttachmentCount > 0,
    isOverLimit: maxValue > 0 && currentValue > maxValue
  };
}

/**
 * WEB-11：统一键盘提交判断，拦截 IME 组合输入选词（isComposing / keyCode 229）与长按重复触发（repeat）。
 */
export function isSubmitEnterKeyEvent(event: KeyboardEvent<HTMLTextAreaElement>): boolean {
  if (event.key !== 'Enter' || event.shiftKey || event.repeat) {
    return false;
  }
  if (event.nativeEvent.isComposing || event.keyCode === 229) {
    return false;
  }
  return true;
}

export function handleUnauthorizedError(error: unknown, clearToken: () => void): boolean {
  if (error instanceof ApiError && error.status === 401) {
    clearToken();
    return true;
  }
  return false;
}
