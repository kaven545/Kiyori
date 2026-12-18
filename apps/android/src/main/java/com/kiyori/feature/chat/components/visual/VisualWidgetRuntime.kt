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
              state = JSON.parse(json);
              send('s:' + json);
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
            function select(tab) {
              const group = tab.closest('[role=tablist]');
              if (!group || tab.disabled || tab.getAttribute('aria-disabled') === 'true') return;
              for (const item of group.querySelectorAll('[role=tab]')) {
                const selected = item === tab;
                item.setAttribute('aria-selected', String(selected));
                item.classList.toggle('active', selected);
                const panel = document.getElementById(item.getAttribute('aria-controls'));
                if (panel) panel.hidden = !selected;
              }
            }
            document.addEventListener('click', event => {
              const tab = event.target.closest('[role=tab]');
              if (tab) select(tab);
            });
            document.addEventListener('keydown', event => {
              const group = event.target.closest('[role=tablist]');
              if (!group || !['ArrowLeft','ArrowRight','Home','End'].includes(event.key)) return;
              const tabs = Array.from(group.querySelectorAll('[role=tab]:not(:disabled):not([aria-disabled=true])'));
              if (!tabs.length) return;
              event.preventDefault();
              const next = event.key === 'Home' ? 0 : event.key === 'End' ? tabs.length - 1 :
                (tabs.indexOf(event.target) + (event.key === 'ArrowRight' ? 1 : -1) + tabs.length) % tabs.length;
              tabs[next].focus();
              select(tabs[next]);
            });
          });
        })();
        </script>
    """.trimIndent()
}
