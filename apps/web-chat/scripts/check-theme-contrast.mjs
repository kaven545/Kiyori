import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import ts from 'typescript';

// Execute the actual theme adapter using the existing TypeScript toolchain.
// No DOM, server, generated source file or extra testing dependency is needed.
const base = new URL('../src/ui/features/chat/util/', import.meta.url);
const moduleUrl = (source) => 'data:text/javascript;base64,' + Buffer.from(
  ts.transpileModule(source, { compilerOptions: { module: ts.ModuleKind.ESNext } }).outputText
).toString('base64');
const paletteUrl = moduleUrl(await readFile(new URL('iconPalette.ts', base), 'utf8'));
const source = (await readFile(new URL('chatTheme.ts', base), 'utf8'))
  .replace("'./iconPalette'", JSON.stringify(paletteUrl));
const { buildChatThemeStyle } = await import(moduleUrl(source));

function luminance(hex) {
  const rgb = hex.replace('#', '').match(/../g).map((v) => parseInt(v, 16) / 255)
    .map((v) => v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4);
  return rgb[0] * 0.2126 + rgb[1] * 0.7152 + rgb[2] * 0.0722;
}
function contrast(a, b) {
  const x = luminance(a), y = luminance(b);
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}
function theme(mode, primary) {
  return {
    theme_mode: mode, primary_color: primary,
    palette: { primary_color: primary, secondary_color: '#536d79',
      background_color: mode === 'light' ? '#ffffff' : '#121212',
      surface_color: mode === 'light' ? '#ffffff' : '#121212',
      on_surface_color: mode === 'light' ? '#202124' : '#e8eaed',
      on_surface_variant_color: mode === 'light' ? '#5f6368' : '#bdc1c6' },
    background: {}, header: {}, input: {}, font: {}, bubble: {}, avatars: {}
  };
}

let checked = 0;
for (const mode of ['light', 'dark']) {
  const style = buildChatThemeStyle(theme(mode, mode === 'light' ? '#256db0' : '#90caf9'));
  for (const role of ['primary', 'queued', 'danger']) {
    const resolve = (value) => value.startsWith('var(') ? style[value.slice(4, -1)] : value;
    const fg = resolve(style[`--chat-action-${role}-fg`]);
    const bg = resolve(style[`--chat-action-${role}-bg`]);
    assert.ok(contrast(fg, bg) >= 4.5, `${mode} ${role}: ${contrast(fg, bg)}`);
    checked++;
  }
  for (const status of ['info', 'success', 'warning', 'error']) {
    const ratio = contrast(style[`--kiyori-status-${status}`], style['--chat-surface-color']);
    assert.ok(ratio >= 4.5, `${mode} ${status}: ${ratio}`);
    checked++;
  }
  assert.equal(style['--chat-scrim'], 'rgba(0, 0, 0, 0.32)');
  assert.equal(style['--chat-dialog-scrim'], 'rgba(0, 0, 0, 0.32)');
  const customized = theme(mode, '#256db0');
  customized.bubble = { user_bubble_color: '#765432', user_text_color: '#fedcba' };
  const customStyle = buildChatThemeStyle(customized);
  assert.equal(customStyle['--chat-user-bubble'], '#765432');
  assert.equal(customStyle['--chat-user-text'], '#fedcba');
}
// Regression: the previous brightness threshold chose pale text on these tones.
for (const primary of ['#2196f3', '#e06e7f', '#90caf9', '#256db0', '#ffffff', '#121212']) {
  const style = buildChatThemeStyle(theme('light', primary));
  assert.ok(contrast(style['--chat-on-primary'], primary) >= 4.5, primary);
  checked++;
}
console.log(`Theme contrast: ${checked} pairs passed; dark scrims and custom bubble colors preserved.`);
