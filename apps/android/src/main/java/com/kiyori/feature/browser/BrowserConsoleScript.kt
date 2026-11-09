package com.kiyori.feature.browser

import org.json.JSONObject

internal enum class BrowserConsoleMode(val label: String) { EXPRESSION("表达式"), SCRIPT("脚本") }

internal const val BROWSER_CONSOLE_SOURCE_LIMIT = 32_000
internal const val BROWSER_CONSOLE_TEXT_LIMIT = 12_000

/** 直接编译用户选择的语法，不使用 eval/Function，不因表达式报错再次执行有副作用的代码。 */
internal fun browserConsoleStartScript(key: String, source: String, mode: BrowserConsoleMode): String {
    require(source.isNotBlank() && source.length <= BROWSER_CONSOLE_SOURCE_LIMIT)
    val body = if (mode == BrowserConsoleMode.EXPRESSION) "return (\n${source.trim().trimEnd(';')}\n);" else source
    return """
        (() => {
          const key = ${JSONObject.quote(key)};
          const state = {active: true, done: false};
          Object.defineProperty(window, key, {value: state, configurable: true});
          // 有界快照只读取数据属性；不调用 getter、toJSON 或用户对象的自定义格式化函数。
          function format(value) {
            let remaining = $BROWSER_CONSOLE_TEXT_LIMIT, truncated = false;
            const seen = new WeakSet();
            const text = part => {
              if (part.length > remaining) truncated = true;
              const result = part.slice(0, remaining); remaining -= result.length; return result;
            };
            function visit(item, depth) {
              if (!remaining) { truncated = true; return ''; }
              if (item === undefined) return text('undefined');
              if (item === null) return text('null');
              if (typeof item === 'string') return text(JSON.stringify(item.slice(0, remaining + 1)));
              if (typeof item === 'bigint') return text(String(item) + 'n');
              if (typeof item === 'symbol') return text(String(item));
              if (typeof item === 'function') return text('[Function]');
              if (typeof item !== 'object') return text(String(item));
              if (typeof Node !== 'undefined' && item instanceof Node) {
                return text('<' + item.nodeName.toLowerCase() + (item.id ? ' id=' + JSON.stringify(item.id) : '') + '>');
              }
              if (item instanceof Date) return text(Number.isNaN(Date.prototype.getTime.call(item)) ? 'Invalid Date' : Date.prototype.toISOString.call(item));
              if (item instanceof Error) {
                const stack = Object.getOwnPropertyDescriptor(item, 'stack');
                const message = Object.getOwnPropertyDescriptor(item, 'message');
                return text(stack && typeof stack.value === 'string' ? stack.value :
                  message && typeof message.value === 'string' ? message.value : '[Error]');
              }
              if (seen.has(item)) return text('[Circular]');
              if (depth >= 3) return text('[Object]');
              seen.add(item);
              if (item instanceof Map || item instanceof Set) {
                const map = item instanceof Map;
                const iterator = map ? Map.prototype.entries.call(item) : Set.prototype.values.call(item);
                const parts = [text(map ? 'Map {' : 'Set {')];
                let count = 0;
                for (const entry of iterator) {
                  if (count >= 50 || remaining <= 0) { truncated = true; parts.push(text(' …')); break; }
                  if (count++) parts.push(text(', '));
                  parts.push(map ? visit(entry[0], depth + 1) + text(' => ') + visit(entry[1], depth + 1) : visit(entry, depth + 1));
                }
                parts.push(text('}')); seen.delete(item); return parts.join('');
              }
              const array = Array.isArray(item);
              const parts = [text(array ? '[' : '{')];
              let count = 0;
              // for-in 可及早停止；只保留 own 属性，避免为巨大对象先分配完整键数组。
              for (const name in item) {
                if (!Object.prototype.hasOwnProperty.call(item, name)) continue;
                if (count >= 50 || remaining <= 0) { truncated = true; parts.push(text(' …')); break; }
                if (count++) parts.push(text(', '));
                if (!array) parts.push(text(JSON.stringify(name) + ': '));
                const descriptor = Object.getOwnPropertyDescriptor(item, name);
                parts.push(descriptor && 'value' in descriptor ? visit(descriptor.value, depth + 1) : text('[Getter]'));
              }
              parts.push(text(array ? ']' : '}'));
              seen.delete(item);
              return parts.join('');
            }
            const result = visit(value, 0);
            return result + (truncated ? '\n… 输出已截断' : '');
          }
          function errorText(error) {
            try { return String(error && (error.stack || error.message) || error).slice(0, $BROWSER_CONSOLE_TEXT_LIMIT); }
            catch (_) { return '无法读取异常对象'; }
          }
          (async () => {
            try {
              const value = await (async () => {
                $body
              })();
              if (!state.active) return;
              state.result = {ok: true, type: value === null ? 'null' : Array.isArray(value) ? 'array' : typeof value, text: format(value)};
            } catch (error) {
              if (!state.active) return;
              state.result = {ok: false, type: 'error', text: errorText(error)};
            }
            state.done = true;
          })();
          return true;
        })()
    """.trimIndent()
}

internal fun browserConsolePollScript(key: String): String = """
    (() => {
      const state = window[${JSONObject.quote(key)}];
      if (!state || !state.active) return {status: 'missing'};
      return state.done ? {status: 'done', ...state.result} : {status: 'pending'};
    })()
""".trimIndent()

internal fun browserConsoleReleaseScript(key: String): String = """
    (() => {
      const key = ${JSONObject.quote(key)}, state = window[key];
      if (state) { state.active = false; delete window[key]; }
    })()
""".trimIndent()
