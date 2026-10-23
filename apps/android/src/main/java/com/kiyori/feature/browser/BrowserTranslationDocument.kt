package com.kiyori.feature.browser

import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

internal suspend fun WebView.translationEvaluate(script: String): String = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { raw -> if (continuation.isActive) continuation.resume(raw ?: "null") }
}

/** 当前文档独占监听和缓存；不用原生 bridge，也不覆盖 WebView 的触摸监听。 */
internal fun browserTranslationObserveScript(token: String): String = """
(() => {
  const key = '__kiyoriPageTranslationV1', token = ${JSONObject.quote(token)};
  if (window[key]) return window[key].token === token;
  const state = {token, nodes: new Map(), index: new WeakMap(), admitted: new WeakMap(), next: 0,
    usedNodes: 0, usedChars: 0, enabled: true, dirty: true, scroll: 0, touch: null};
  window[key] = state;
  state.write = (item, text) => { item.expected = text; item.node.data = text; };
  state.observer = new MutationObserver(records => {
    if (records.some(record => {
      const item = state.index.get(record.target);
      // 自己写入的原文/译文不触发新请求，站点变更才标记待扫描。
      return record.type !== 'characterData' || !item || record.target.data !== item.expected;
    })) state.dirty = true;
  });
  state.observer.observe(document.documentElement, {subtree: true, childList: true, characterData: true,
    attributes: true, attributeFilter: ['class', 'style', 'hidden', 'aria-hidden', 'translate', 'contenteditable']});
  state.touchStart = event => { const p = event.touches[0]; state.touch = p ? {x: p.clientX, y: p.clientY} : null; };
  state.touchMove = event => {
    const p = event.touches[0], start = state.touch;
    if (p && start && Math.abs(p.clientY - start.y) >= 12 && Math.abs(p.clientY - start.y) > Math.abs(p.clientX - start.x)) {
      state.scroll++; state.touch = {x: p.clientX, y: p.clientY}; state.dirty = true;
    }
  };
  state.wheel = event => { if (Math.abs(event.deltaY) > Math.abs(event.deltaX)) { state.scroll++; state.dirty = true; } };
  state.scrollEvent = () => { state.dirty = true; };
  window.addEventListener('touchstart', state.touchStart, {passive: true, capture: true});
  window.addEventListener('touchmove', state.touchMove, {passive: true, capture: true});
  window.addEventListener('wheel', state.wheel, {passive: true, capture: true});
  window.addEventListener('scroll', state.scrollEvent, {passive: true, capture: true});
  state.dispose = () => {
    state.observer.disconnect();
    window.removeEventListener('touchstart', state.touchStart, true);
    window.removeEventListener('touchmove', state.touchMove, true);
    window.removeEventListener('wheel', state.wheel, true);
    window.removeEventListener('scroll', state.scrollEvent, true);
    // 轮播/虚拟列表可能持有已脱离的节点，关闭后再插回；它们也必须恢复原文。
    for (const item of state.nodes.values()) if (item.node.data === item.expected) item.node.data = item.original;
    state.nodes.clear(); delete window[key];
  };
  return true;
})()
""".trimIndent()

internal fun browserTranslationPollScript(token: String): String = """
(() => {
  const state = window.__kiyoriPageTranslationV1;
  if (!state || state.token !== ${JSONObject.quote(token)}) return {valid: false};
  const dirty = state.dirty; state.dirty = false;
  return {valid: true, dirty, scroll: state.scroll};
})()
""".trimIndent()

internal fun browserTranslationSetEnabledScript(token: String, enabled: Boolean): String = """
(() => {
  const state = window.__kiyoriPageTranslationV1;
  if (!state || state.token !== ${JSONObject.quote(token)}) return false;
  state.enabled = $enabled;
  for (const [id, item] of state.nodes) {
    if (!item.node.isConnected || item.node.data !== item.expected) {
      if (!item.node.isConnected && item.node.data === item.expected) state.write(item, item.original);
      state.nodes.delete(id); state.index.delete(item.node); continue;
    }
    state.write(item, state.enabled && item.translated !== null ? item.translated : item.original);
  }
  if (state.enabled) state.dirty = true;
  return true;
})()
""".trimIndent()

internal fun browserTranslationCaptureScript(token: String): String = """
(() => {
  if (!(${browserTranslationObserveScript(token)})) return {valid: false, texts: []};
  const state = window.__kiyoriPageTranslationV1;
  if (!state.enabled) return {valid: true, texts: []};
  for (const [id, item] of state.nodes) if (!item.node.isConnected || item.node.data !== item.expected) {
    if (!item.node.isConnected && item.node.data === item.expected) state.write(item, item.original);
    state.nodes.delete(id); state.index.delete(item.node);
  }
  const known = new Set(Array.from(state.nodes.values(), item => item.node));
  const walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT);
  const texts = []; let more = false, skipped = 0;
  while (walker.nextNode()) {
    const node = walker.currentNode, parent = node.parentElement;
    if (!parent || !node.data.trim() || known.has(node)) continue;
    if (parent.closest('script,style,noscript,template,code,pre,form,textarea,input,select,option,button,svg,math,[contenteditable]:not([contenteditable="false"]),[translate="no"],.notranslate,[aria-hidden="true"],[hidden]')) continue;
    const style = getComputedStyle(parent);
    // 图标字体的私有区字符/零宽分隔符不是语言正文；送给模型常得到空译文，拖垮整批。
    if (style.display === 'none' || style.visibility === 'hidden' || !parent.getClientRects().length || !/\p{L}/u.test(node.data)) continue;
    if (node.data.length > 12000) { skipped++; continue; }
    // 按一次打开累计预算；取消后重捕相同节点不重复计数，动态页面不能无限触发外发。
    if (state.admitted.get(node) !== node.data) {
      if (state.usedNodes >= 800 || state.usedChars + node.data.length > 60000) { more = true; break; }
      state.usedNodes++; state.usedChars += node.data.length; state.admitted.set(node, node.data);
    }
    const id = String(++state.next), item = {node, original: node.data, expected: node.data, translated: null};
    state.nodes.set(id, item); state.index.set(node, item);
    texts.push({id, text: node.data.replace(/\s+/g, ' ').trim()});
  }
  return {valid: true, texts, more, skipped};
})()
""".trimIndent()

internal fun browserTranslationDiscardPendingScript(token: String): String = """
(() => {
  const state = window.__kiyoriPageTranslationV1;
  if (!state || state.token !== ${JSONObject.quote(token)}) return false;
  for (const [id, item] of state.nodes) if (item.translated === null) { state.nodes.delete(id); state.index.delete(item.node); }
  return true;
})()
""".trimIndent()

internal fun browserTranslationApplyScript(token: String, values: List<Pair<String, String>>, discardUnapplied: Boolean = true): String {
    val array = JSONArray(values.map { (id, text) -> JSONObject().put("id", id).put("text", text) })
    return """
    (() => {
      const state = window.__kiyoriPageTranslationV1;
      if (!state || state.token !== ${JSONObject.quote(token)} || !state.enabled) return -1;
      let applied = 0;
      for (const value of $array) {
        const item = state.nodes.get(value.id);
        // 站点在请求期间自行更新的文本不能被旧翻译覆盖。
        if (item && item.node.isConnected && item.node.data === item.original) {
          item.translated = value.text; state.write(item, value.text); applied++;
        }
      }
      // 没有应用的候选允许下一次显式翻译重新提取。
      if ($discardUnapplied) for (const [id, item] of state.nodes) if (item.translated === null) { state.nodes.delete(id); state.index.delete(item.node); }
      return applied;
    })()
    """.trimIndent()
}

internal fun browserTranslationRestoreScript(token: String): String = """
(() => {
  const state = window.__kiyoriPageTranslationV1;
  if (!state || state.token !== ${JSONObject.quote(token)}) return false;
  state.dispose();
  return true;
})()
""".trimIndent()
