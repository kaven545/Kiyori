package com.kiyori.feature.chat.components.visual

import java.util.Base64

/** State is untrusted text. Base64 keeps it outside the HTML parser even if it contains a closing script tag. */
internal fun widgetBootstrap(savedState: String): String {
    val encoded = Base64.getEncoder().encodeToString(savedState.toByteArray())
    return """
        <script>
        (() => {
          'use strict';
          const send = message => window.VisualEvents.postMessage(message);
          let state = null;
          try {
            state = JSON.parse(new TextDecoder().decode(Uint8Array.from(atob('$encoded'), c => c.charCodeAt(0))));
          } catch { send('error'); }
          window.openai = Object.freeze({
            get widgetState() { return state; },
            async setWidgetState(value) {
              const json = JSON.stringify(value);
              if (!json || json.length > 16384) throw new RangeError('Invalid widget state');
              const copy = JSON.parse(json);
              send('s:' + json);
              state = copy;
            }
          });
          window.addEventListener('error', () => send('error'));
          window.addEventListener('unhandledrejection', () => send('error'));
          document.addEventListener('DOMContentLoaded', () => {
            let previous = 0, pending = false;
            function measure() {
              if (pending) return;
              pending = true;
              requestAnimationFrame(() => {
                pending = false;
                const height = Math.ceil(document.body.getBoundingClientRect().height);
                if (height !== previous && height > 0) {
                  previous = height;
                  send('h:' + height);
                }
              });
            }
            new ResizeObserver(measure).observe(document.body);
            measure();
            window.addEventListener('kiyori:measure', () => {
              previous = 0;
              measure();
            });
            const owner = tab => tab.closest('[role=tablist]');
            const members = group => Array.from(group.querySelectorAll('[role=tab]'))
              .filter(item => owner(item) === group);
            const enabled = item => !item.disabled && !item.hidden &&
              item.getAttribute('aria-disabled') !== 'true' &&
              !item.closest('[hidden],[inert],[aria-hidden=true]');
            document.addEventListener('click', event => {
              if (event.defaultPrevented) return;
              const tab = event.target?.closest?.('[role=tab]');
              const group = tab && owner(tab);
              if (!group || !enabled(tab)) return;
              for (const item of members(group)) {
                const selected = item === tab;
                item.setAttribute('aria-selected', String(selected));
                item.tabIndex = selected ? 0 : -1;
                item.classList.toggle('active', selected);
                const id = item.getAttribute('aria-controls');
                const panel = id && document.getElementById(id);
                if (panel) panel.hidden = !selected;
              }
            });
            document.addEventListener('keydown', event => {
              if (event.defaultPrevented || event.isComposing || event.altKey || event.ctrlKey ||
                  event.metaKey || event.shiftKey || event.target?.isContentEditable ||
                  event.target?.closest?.('input,textarea,select')) return;
              const current = event.target?.closest?.('[role=tab]');
              const group = current && owner(current);
              if (!group) return;
              const vertical = group.getAttribute?.('aria-orientation') === 'vertical';
              const forward = vertical ? 'ArrowDown' : 'ArrowRight';
              const back = vertical ? 'ArrowUp' : 'ArrowLeft';
              if (![forward,back,'Home','End'].includes(event.key)) return;
              const tabs = members(group).filter(enabled);
              const index = tabs.indexOf(current);
              if (index < 0) return;
              event.preventDefault();
              const next = event.key === 'Home' ? 0 : event.key === 'End' ? tabs.length - 1 :
                (index + (event.key === forward ? 1 : -1) + tabs.length) % tabs.length;
              if (next === index) return;
              tabs[next].focus();
              tabs[next].click();
            });
          });
        })();
        </script>
    """.trimIndent()
}
