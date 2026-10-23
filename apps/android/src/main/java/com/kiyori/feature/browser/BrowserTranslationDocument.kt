package com.kiyori.feature.browser

import android.webkit.WebView
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume

internal suspend fun WebView.translationEvaluate(script: String): String = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) { raw -> if (continuation.isActive) continuation.resume(raw ?: "null") }
}

internal fun browserTranslationCaptureScript(token: String): String = """
(() => {
  const key = '__kiyoriPageTranslationV1';
  let state = window[key];
  if (!state) state = window[key] = {nodes: new Map(), next: 0};
  state.token = ${JSONObject.quote(token)};
  // 站点改写已翻译节点后，旧原文失效；下次主动操作应把站点的新文字当作新候选。
  for (const [id, item] of state.nodes) if (!item.node.isConnected || item.translated === null || item.node.data !== item.translated) state.nodes.delete(id);
  const known = new Set(Array.from(state.nodes.values(), item => item.node));
  const walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT);
  const texts = []; let chars = 0, more = false, skipped = 0;
  while (walker.nextNode()) {
    const node = walker.currentNode, parent = node.parentElement;
    if (!parent || !node.data.trim() || known.has(node)) continue;
    if (parent.closest('script,style,noscript,template,code,pre,form,textarea,input,select,option,button,svg,math,[contenteditable]:not([contenteditable="false"]),[translate="no"],.notranslate,[aria-hidden="true"],[hidden]')) continue;
    const style = getComputedStyle(parent);
    // 图标字体的私有区字符/零宽分隔符不是语言正文；送给模型常得到空译文，拖垮整批。
    if (style.display === 'none' || style.visibility === 'hidden' || !parent.getClientRects().length || !/\p{L}/u.test(node.data)) continue;
    if (node.data.length > 12000) { skipped++; continue; }
    if (texts.length >= 800 || chars + node.data.length > 60000) { more = true; break; }
    const id = String(++state.next);
    state.nodes.set(id, {node, original: node.data, translated: null});
    texts.push({id, text: node.data.replace(/\s+/g, ' ').trim()}); chars += node.data.length;
  }
  return {texts, more, skipped};
})()
""".trimIndent()

internal fun browserTranslationDiscardPendingScript(token: String): String = """
(() => {
  const state = window.__kiyoriPageTranslationV1;
  if (!state || state.token !== ${JSONObject.quote(token)}) return false;
  for (const [id, item] of state.nodes) if (item.translated === null) state.nodes.delete(id);
  return true;
})()
""".trimIndent()

internal fun browserTranslationApplyScript(token: String, values: List<Pair<String, String>>, discardUnapplied: Boolean = true): String {
    val array = JSONArray(values.map { (id, text) -> JSONObject().put("id", id).put("text", text) })
    return """
    (() => {
      const state = window.__kiyoriPageTranslationV1;
      if (!state || state.token !== ${JSONObject.quote(token)}) return -1;
      let applied = 0;
      for (const value of $array) {
        const item = state.nodes.get(value.id);
        // 站点在请求期间自行更新的文本不能被旧翻译覆盖。
        if (item && item.node.isConnected && item.node.data === item.original) {
          item.node.data = value.text; item.translated = value.text; applied++;
        }
      }
      // 没有应用的候选允许下一次显式翻译重新提取。
      if ($discardUnapplied) for (const [id, item] of state.nodes) if (item.translated === null) state.nodes.delete(id);
      return applied;
    })()
    """.trimIndent()
}

internal fun browserTranslationRestoreScript(token: String): String = """
(() => {
  const state = window.__kiyoriPageTranslationV1;
  if (!state || state.token !== ${JSONObject.quote(token)}) return false;
  for (const item of state.nodes.values()) {
    if (item.node.isConnected && item.translated !== null && item.node.data === item.translated) item.node.data = item.original;
  }
  state.nodes.clear(); delete window.__kiyoriPageTranslationV1;
  return true;
})()
""".trimIndent()
