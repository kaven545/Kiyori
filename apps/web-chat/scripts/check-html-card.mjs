import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import { createServer } from 'vite';

// 使用当前项目的 TSX 转换与真实组件。中间件模式不监听端口，不读取账号或聊天记录。
const vite = await createServer({
  root: fileURLToPath(new URL('../', import.meta.url)),
  server: { middlewareMode: true, hmr: false, watch: null },
  optimizeDeps: { noDiscovery: true, include: [] },
  appType: 'custom'
});
const base = '/src/ui/features/chat/components/style/';
const card = (content, fields = {}) => ({
  kind: 'xml', tag_name: 'html', closed: true, content, xml: '<html>' + content + '</html>', ...fields
});

function checkLayout(Component, theme, layout) {
  function render(blocks, content = 'original', streaming = false) {
    const message = {
      id: 'sample:assistant:41', sender: 'assistant', timestamp: 41, attachments: [],
      content_raw: content, content_blocks: blocks, streaming
    };
    const before = structuredClone(message);
    const markup = renderToStaticMarkup(createElement(Component, { message, theme }));
    assert.match(markup, layout);
    assert.deepEqual(message, before);
    return markup;
  }

  const safeLink = '<a href="https://docs.invalid/path?a=1&amp;b=2">文档</a>';
  const safe = render([
    { kind: 'text', content: '**保留 Markdown**' },
    card('<p><strong>标题</strong><br/>甲 &amp; 乙</p><code>&lt;b&gt;&#x3c;</code>' + safeLink),
    card("<ul><li><a href='http://docs.invalid/'>列表</a></li></ul>")
  ]);
  assert.match(safe, /<strong>保留 Markdown<\/strong>/);
  assert.match(safe, /<strong>标题<\/strong><br\s*\/?>甲 &amp; 乙/);
  assert.match(safe, /<code>&lt;b&gt;&lt;<\/code>/);
  assert.match(safe, /href="https:\/\/docs\.invalid\/path\?a=1&amp;b=2"/);
  assert.match(safe, /href="http:\/\/docs\.invalid\/"/);
  assert.equal(safe.match(/rel="noopener noreferrer"/g)?.length, 2);
  assert.equal(safe.match(/target="_blank"/g)?.length, 2);
  assert.doesNotMatch(safe, /未展示/);
  const comparison = render([card('<p>1 < 2, a<3, x<=4, &amp; &copy;</p>')]);
  assert.match(comparison, /<p>1 &lt; 2, a&lt;3, x&lt;=4, &amp; &amp;copy;<\/p>/);
  assert.match(render(null, '普通文本与 **强调**'), /普通文本与 <strong>强调<\/strong>/);
  const partial = render([card(safeLink, { closed: false })], 'partial', true);
  assert.doesNotMatch(partial, /structured-html-card|<a\b/);

  function assertDenied(markup, reason) {
    assert.match(markup, /role="note"/);
    assert.ok(markup.includes('未展示 HTML 卡片，' + reason));
    assert.doesNotMatch(markup, /<(?:a|img|iframe|script|style|link|form|input|video|audio)\b|\s(?:src|href|onclick)=/i);
  }
  for (const [body, reason] of [
    ['<script></script>', '包含不支持的元素'],
    ['<iframe></iframe>', '包含不支持的元素'],
    ['<form></form>', '包含不支持的元素'],
    ['<svg></svg>', '包含不支持的元素'],
    ['<img src="/sample.png">', '不支持自动加载资源'],
    ['<video src="https://media.invalid/movie"></video>', '不支持自动加载资源'],
    ['<b style="color:red">文本</b>', '包含不支持的属性'],
    ['<br onclick="">', '包含不支持的属性'],
    ['<a href="https://docs.invalid" target="_self">链接</a>', '链接仅支持'],
    ['<a href="https://docs.invalid" href="https://other.invalid">链接</a>', '链接仅支持'],
    ['<a href="https://docs.invalid">' + safeLink + '</a>', '链接不能嵌套'],
    ['<b><em>未闭合</b>', '标签没有正确配对'],
    ['<span>'.repeat(33), '内容结构过于复杂'],
    ['<br>'.repeat(4097), '内容结构过于复杂'],
    ['a'.repeat(256 * 1024 + 1), '内容过长']
  ]) {
    // 先出现的合法链接不能在其余内容被拒后留下可导航的部分卡片。
    assertDenied(render([card(safeLink + body)]), reason);
  }
  for (const href of [
    'file:///sample', 'data:,sample', '//docs.invalid', '/docs', 'unknown:sample',
    'https://name@docs.invalid/', 'https://docs.invalid:bad/', 'https://docs.invalid/&#10;'
  ]) {
    assertDenied(render([card('<a href="' + href + '">链接</a>')]), '仅支持不含凭据');
  }
  assertDenied(render([card(safeLink, { attrs: { id: 'sample' } })]), '卡片外层不支持属性');
  assertDenied(render([card('<metric label="Mood" value="平静" />', {
    attrs: { class: 'status-card', color: '#FF2D55' }
  })]), '卡片外层不支持属性');
  const group = { kind: 'group', group_type: 'tools_only', children: [card('<script></script>')] };
  assertDenied(render([group], 'grouped', true), '包含不支持的元素');
}

try {
  const { AiMessageComposable } = await vite.ssrLoadModule(base + 'cursor/AiMessageComposable.tsx');
  const { BubbleAiMessageComposable } = await vite.ssrLoadModule(base + 'bubble/BubbleAiMessageComposable.tsx');
  checkLayout(AiMessageComposable, null, /cursor-ai-message/);
  checkLayout(BubbleAiMessageComposable, null, /bubble-message-composable ai is-compact/);
  checkLayout(BubbleAiMessageComposable, {
    bubble: { wide_layout: true, show_avatar: false, assistant_image: { enabled: false } },
    display: {}
  }, /bubble-message-composable ai is-wide/);
} finally {
  await vite.close();
}
