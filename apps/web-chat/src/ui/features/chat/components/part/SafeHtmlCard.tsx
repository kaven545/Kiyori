import { createElement, useMemo, type ReactNode } from 'react';

const PASSIVE_TAGS = new Set([
  'div', 'span', 'p', 'blockquote', 'pre', 'code', 'kbd', 'samp',
  'strong', 'b', 'em', 'i', 'u', 's', 'del', 'ins', 'small', 'mark', 'sub', 'sup',
  'h1', 'h2', 'h3', 'h4', 'h5', 'h6', 'ul', 'ol', 'li', 'dl', 'dt', 'dd',
  'table', 'caption', 'thead', 'tbody', 'tfoot', 'tr', 'th', 'td'
]);
const RESOURCE_TAGS = new Set(['img', 'picture', 'source', 'audio', 'video', 'track', 'link']);
const ENTITIES = new Map([
  ['amp', '&'], ['lt', '<'], ['gt', '>'], ['quot', '"'], ['apos', "'"], ['nbsp', '\u00a0']
]);
const MAX_CARD_LENGTH = 256 * 1024;
const MAX_ELEMENTS = 4096;
const MAX_DEPTH = 32;

type Frame = { tag: string; key: number; href?: string; children: ReactNode[] };

function decodeText(raw: string) {
  return raw.replace(/&(#x[0-9a-f]+|#[0-9]+|[a-z]+);/gi, (match, name: string) => {
    if (!name.startsWith('#')) return ENTITIES.get(name) ?? match;
    const hex = name[1].toLowerCase() === 'x';
    const value = Number.parseInt(name.slice(hex ? 2 : 1), hex ? 16 : 10);
    return value > 0 && value <= 0x10ffff && !(value >= 0xd800 && value <= 0xdfff)
      ? String.fromCodePoint(value)
      : '\ufffd';
  });
}

function safeHref(raw: string) {
  const value = decodeText(raw);
  if (!/^https?:\/\/[^/?#]/i.test(value) || /[\s\u0000-\u001f\u007f-\u009f\\]/.test(value)) {
    return null;
  }
  try {
    const url = new URL(value);
    if (!url.hostname || url.username || url.password) return null;
    return url.protocol === 'https:' || url.protocol === 'http:' ? url.href : null;
  } catch {
    return null;
  }
}

function rejected(reason: string) {
  return <div className="structured-html-card" role="note">未展示 HTML 卡片，{reason}。</div>;
}

// 只识别这一小组显式配对的标签。原文不交给浏览器解析，连暂存阶段也不能加载资源。
// 整张卡片通过后才交给 React。文本仅解码一次，永远不会再次作为标记读取。
export function renderSafeCard(content: string): ReactNode {
  if (typeof content !== 'string') return rejected('内容格式不正确');
  if (content.length > MAX_CARD_LENGTH) return rejected('内容过长');
  const root: Frame = { tag: '', key: -1, children: [] };
  const stack = [root];
  let elements = 0;
  let cursor = 0;
  while (cursor < content.length) {
    const current = stack[stack.length - 1];
    // 常见比较式属于文本。跳过连续的比较符，一次交给 React 编码。
    let start = content.indexOf('<', cursor);
    while (start >= 0 && /[\s0-9=]/.test(content[start + 1] ?? '')) {
      start = content.indexOf('<', start + 1);
    }
    if (start === -1) {
      current.children.push(decodeText(content.slice(cursor)));
      break;
    }
    if (start > cursor) current.children.push(decodeText(content.slice(cursor, start)));
    const end = content.indexOf('>', start + 1);
    if (end < 0) return rejected('标签不完整');
    cursor = end + 1;

    const token = content.slice(start + 1, end);
    const match = /^(\/?)([a-z][a-z0-9]*)(?=\s|\/|$)/i.exec(token);
    if (!match) return rejected('包含不支持的标记');
    const tag = match[2].toLowerCase();
    const attributes = token.slice(match[0].length).trim();
    if (match[1]) {
      if (current.tag !== tag || attributes) return rejected('标签没有正确配对');
      stack.pop();
      const node = current.href
        ? <a href={current.href} key={current.key} rel="noopener noreferrer" target="_blank">{current.children}</a>
        : createElement(current.tag, { key: current.key }, current.children);
      stack[stack.length - 1].children.push(node);
      continue;
    }

    if (++elements > MAX_ELEMENTS || stack.length > MAX_DEPTH) return rejected('内容结构过于复杂');
    if (tag === 'br' || tag === 'hr') {
      if (attributes && attributes !== '/') return rejected('包含不支持的属性');
      current.children.push(createElement(tag, { key: start }));
      continue;
    }
    // 消息块没有受信资源标识。即便是同源 URL 也不据此自动取图或加载媒体。
    if (RESOURCE_TAGS.has(tag)) return rejected('不支持自动加载资源');
    if (tag === 'a') {
      if (stack.some((frame) => frame.tag === 'a')) return rejected('链接不能嵌套');
      const link = /^href\s*=\s*(?:"([^"]*)"|'([^']*)')$/i.exec(attributes);
      if (!link) return rejected('链接仅支持带引号的 href 属性');
      const href = safeHref(link[1] ?? link[2]);
      if (!href) return rejected('仅支持不含凭据的完整 HTTP 或 HTTPS 链接');
      stack.push({ tag, key: start, href, children: [] });
    } else {
      if (!PASSIVE_TAGS.has(tag)) return rejected('包含不支持的元素');
      if (attributes) return rejected('包含不支持的属性');
      stack.push({ tag, key: start, children: [] });
    }
  }
  if (stack.length !== 1) return rejected('标签没有正确配对');
  return <div className="structured-html-card">{root.children}</div>;
}

export function SafeHtmlCard({ content, attributes }: {
  content: string;
  attributes?: Record<string, string>;
}) {
  const hasAttributes = attributes != null && Object.keys(attributes).length > 0;
  return useMemo(
    () => hasAttributes ? rejected('卡片外层不支持属性') : renderSafeCard(content),
    [content, hasAttributes]
  );
}
