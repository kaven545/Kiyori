export type CopyOutcome = 'copied' | 'insecure_context' | 'denied';

export interface CopyResult {
  outcome: CopyOutcome;
  message: string;
}

/**
 * Safely copies text via the Clipboard API with explicit capability detection and
 * structured user feedback. Never throws synchronously on LAN HTTP non-secure contexts
 * and never silently swallows permission rejections.
 */
export async function copyToClipboardSafely(text: string): Promise<CopyResult> {
  if (typeof window === 'undefined' || typeof navigator === 'undefined') {
    return {
      outcome: 'insecure_context',
      message: '当前环境不支持自动复制，请手动选择文本复制'
    };
  }

  const clipboard = navigator.clipboard;
  if (!window.isSecureContext || !clipboard || typeof clipboard.writeText !== 'function') {
    return {
      outcome: 'insecure_context',
      message: '局域网 HTTP 非安全上下文禁止自动写入剪贴板，请手动选中复制或改用本机/HTTPS 访问'
    };
  }

  try {
    await clipboard.writeText(text);
    return {
      outcome: 'copied',
      message: '已复制'
    };
  } catch (error: unknown) {
    const reason = error instanceof Error ? error.name : 'ClipboardError';
    console.warn(`[WebChat] Clipboard write failed: ${reason}`);
    return {
      outcome: 'denied',
      message: '剪贴板权限被拒绝，请允许权限或手动选中复制'
    };
  }
}
