import assert from 'node:assert/strict';
import vm from 'node:vm';

let input = '';
for await (const chunk of process.stdin) input += chunk;
const {script, renewedScript} = JSON.parse(input);

// 只模拟 DOM 几何、事件和帧时钟；选择与滚动逻辑直接执行生产 generator 的输出。
function page({nested = false, child = false} = {}) {
    const frames = new Map(), timers = new Map(), observers = [];
    let id = 0, now = 0;
    class Element {
        constructor(tag) {
            this.tagName = tag.toUpperCase(); this.nodeType = 1; this.style = {}; this.attrs = {};
            this.children = []; this.listeners = {}; this.scrollTop = 0;
            this.scrollHeight = 4000; this.clientHeight = 400;
        }
        get parentElement() { return this.parentNode; }
        get isConnected() { return this === root || Boolean(this.parentNode?.isConnected); }
        appendChild(node) { this.children.push(node); node.parentNode = this; return node; }
        removeChild(node) { this.children.splice(this.children.indexOf(node), 1); node.parentNode = null; }
        setAttribute(key, value) { this.attrs[key] = value; }
        closest(selector) {
            if (selector.includes('data-operit-selection-ui') && this.attrs['data-operit-selection-ui']) return this;
            if (selector.includes('input') && this.tagName === 'INPUT') return this;
            return this.parentNode?.closest(selector) ?? null;
        }
        addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }
        removeEventListener(type, fn) { this.listeners[type] = (this.listeners[type] ?? []).filter(item => item !== fn); }
        scrollBy({top, behavior}) { assert.equal(behavior, 'instant'); this.scrollTop += top; }
        get firstChild() { return this.children[0]; }
        get lastChild() { return this.children.at(-1); }
        getBoundingClientRect() { return {left: 0, right: 320, top: nested ? 60 : 0, bottom: nested ? 340 : 400}; }
    }
    const root = new Element('html'), body = root.appendChild(new Element('body'));
    const container = nested ? body.appendChild(new Element('section')) : body;
    if (nested) container.clientHeight = 280;
    const text = {nodeType: 3, textContent: 'alpha beta gamma delta '.repeat(500), parentElement: container,
        get isConnected() { return container.isConnected && !this.detached; }};
    const scroll = () => root.scrollTop + (nested ? container.scrollTop : 0);
    class Range {
        constructor() { this.startContainer = text; this.endContainer = text; this.startOffset = 0; this.endOffset = 0; }
        setStart(node, offset) { this.startContainer = node; this.startOffset = offset; }
        setEnd(node, offset) { this.endContainer = node; this.endOffset = offset; }
        collapse() { this.endContainer = this.startContainer; this.endOffset = this.startOffset; }
        cloneRange() { return Object.assign(new Range(), this); }
        selectNodeContents(node) { this.setStart(text, 0); this.setEnd(text, text.textContent.length); }
        compareBoundaryPoints(_, other) { return Math.sign(this.startOffset - other.startOffset); }
        toString() { return text.textContent.slice(this.startOffset, this.endOffset); }
        getClientRects() {
            const rects = [];
            for (let start = this.startOffset; start < this.endOffset;) {
                const line = Math.floor(start / 40), end = Math.min(this.endOffset, (line + 1) * 40);
                const top = (nested ? 60 : 0) + line * 20 - scroll();
                rects.push({left: (start % 40) * 8, right: ((end - 1) % 40 + 1) * 8,
                    top, bottom: top + 18, width: (end - start) * 8, height: 18});
                start = end;
            }
            return rects;
        }
        getBoundingClientRect() { return this.getClientRects()[0] ?? {width: 0, height: 0}; }
    }
    Range.START_TO_START = 0;
    const document = {documentElement: root, body, scrollingElement: root, hidden: false, focused: true, listeners: {},
        hasFocus() { return this.focused; },
        createElement: tag => new Element(tag), createRange: () => new Range(),
        elementFromPoint: () => container,
        caretRangeFromPoint(x, y) {
            const range = new Range();
            const line = Math.max(0, Math.floor((y - (nested ? 60 : 0) + scroll()) / 20));
            range.setStart(text, Math.min(text.textContent.length, line * 40 + Math.floor(Math.max(0, x) / 8)));
            range.collapse(); return range;
        },
        addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); },
        removeEventListener(type, fn) { this.listeners[type] = (this.listeners[type] ?? []).filter(item => item !== fn); },
    };
    const actions = [], hidden = [];
    const sandbox = {document, Node: {TEXT_NODE: 3}, Range,
        getComputedStyle: element => ({overflowY: nested && element === container ? 'auto' : 'visible'}),
        requestAnimationFrame: fn => { const key = ++id; frames.set(key, fn); return key; },
        cancelAnimationFrame: key => frames.delete(key),
        setTimeout: fn => { const key = ++id; timers.set(key, fn); return key; }, clearTimeout: key => timers.delete(key),
        MutationObserver: class {
            constructor(fn) { this.fn = fn; observers.push(this); }
            observe() { this.active = true; } disconnect() { this.active = false; }
        },
        OperitTextSelectionBridge: {
            showActions: (...args) => actions.push(args), hideActions: token => hidden.push(token),
            performHapticFeedback: token => assert.equal(token, 'fixture-document'), setEditableLongPressTarget() {},
            setSelectionActive() {},
        }, innerWidth: 320, innerHeight: 400, listeners: {},
        scrollBy({top, behavior}) { assert.equal(behavior, 'instant'); root.scrollTop = Math.max(0, Math.min(3600, root.scrollTop + top)); },
        addEventListener(type, fn) { (this.listeners[type] ??= []).push(fn); }, getSelection: () => ({removeAllRanges() {}}),
        removeEventListener(type, fn) { this.listeners[type] = (this.listeners[type] ?? []).filter(item => item !== fn); },
    };
    // DOM scrollTop clamps at boundaries, including nested container end.
    let nestedScroll = 0;
    Object.defineProperty(container, 'scrollTop', nested ? {get: () => nestedScroll,
        set: v => { nestedScroll = Math.max(0, Math.min(1000, v)); }} : {value: 0, writable: true});
    sandbox.window = sandbox; sandbox.top = child ? {} : sandbox;
    const context = vm.createContext(sandbox);
    vm.runInContext(script, context);
    const fire = (type, x = 20, y = 160, options = {}, target = document) => {
        const touch = {clientX: x, clientY: y, identifier: 7};
        const event = {target: container, touches: type === 'touchend' ? [] : [touch], changedTouches: [touch],
            preventDefault() {}, stopPropagation() {}, ...options};
        for (const fn of target.listeners[type] ?? []) fn(event);
    };
    const tick = (count = 1) => {
        for (let i = 0; i < count; i++) {
            now += 16; const batch = [...frames.values()]; frames.clear(); batch.forEach(fn => fn(now));
        }
    };
    const longPress = () => { fire('touchstart'); const batch = [...timers.values()]; timers.clear(); batch.forEach(fn => fn()); };
    const handles = () => root.children.flatMap(n => n.attrs['data-operit-selection-ui'] ? n.children : [])
        .filter(n => n.style.pointerEvents === 'auto');
    return {sandbox, document, root, container, text, actions, hidden, frames, timers, fire, tick, longPress, handles, observers,
        helper: sandbox.__operitTextSelection, run: value => vm.runInContext(value, context)};
}

const p = page();
assert.equal(p.observers[0].active, undefined, 'unselected pages do not observe DOM changes');
p.longPress();
assert.equal(p.observers[0].active, true);
assert.ok(p.helper.getText().length > 0);
const initial = p.helper.getText().length;
p.fire('touchmove', 150, 200); p.tick(2);
assert.equal(p.frames.size, 0, 'stationary finger in center must not keep rendering');
p.fire('touchmove', 150, 398); p.tick(60);
assert.ok(p.root.scrollTop > 500, 'stationary finger must continuously scroll downward');
assert.ok(p.helper.getText().length > initial + 800, 'selection must include text beyond the initial viewport');
assert.ok(p.handles().length === 2);
const lower = p.root.scrollTop;
p.fire('touchmove', 150, 1); p.tick(30);
assert.ok(p.root.scrollTop < lower, 'direction reverses without lifting finger');
p.fire('touchend'); p.tick(3);
assert.equal(p.frames.size, 0);
assert.equal(p.actions.at(-1)[4], 'fixture-document');
assert.ok(p.actions.at(-1)[1] >= 0, 'menu anchors visible selection');
const afterRelease = p.root.scrollTop; p.tick(50); assert.equal(p.root.scrollTop, afterRelease);

// 拖柄同样持续滚动，取消、多指和后台必须终止循环。
p.helper.selectAtPoint(20, 160);
const end = p.handles()[1];
p.fire('touchstart', 20, 170, {}, end); p.fire('touchmove', 160, 399); p.tick(10);
p.fire('touchcancel'); p.tick(2); assert.equal(p.frames.size, 0);
p.longPress(); p.fire('touchmove', 160, 399); p.tick(2);
p.fire('touchmove', 160, 399, {touches: [{identifier: 7}, {identifier: 8}]}); p.tick(2);
assert.equal(p.frames.size, 0);
p.longPress(); p.fire('touchmove', 160, 399); p.tick(2);
p.document.hidden = true; p.fire('visibilitychange'); p.tick(2); assert.equal(p.frames.size, 0);
p.document.hidden = false;
p.document.focused = false;
p.fire('blur', 0, 0, {}, p.sandbox);
const beforeFocus = p.actions.length;
p.fire('scroll'); p.tick(); assert.equal(p.actions.length, beforeFocus);
p.document.focused = true;
p.fire('focus', 0, 0, {}, p.sandbox); p.tick(); assert.ok(p.actions.length > beforeFocus);

const n = page({nested: true}); n.longPress(); n.fire('touchmove', 160, 338); n.tick(20);
assert.ok(n.container.scrollTop > 50, 'inner scroll container must advance');
assert.equal(n.root.scrollTop, 0, 'outer page must wait for inner boundary');
n.fire('touchmove', 160, 399); n.tick(160);
assert.ok(n.root.scrollTop > 0, 'outer scroll takes over when inner scroll is exhausted');
n.fire('touchend'); n.tick(3); assert.equal(n.frames.size, 0);

const all = page(); all.helper.selectAll();
const overlay = all.root.children.find(n => n.attrs['data-operit-selection-ui']);
assert.ok(overlay.children.length < 30, 'select all only paints visible lines');
all.text.detached = true;
all.observers[0].fn([{target: all.container}]); all.tick();
assert.equal(all.helper.getText(), ''); assert.equal(overlay.children.length, 0);

const editable = page(); const inputElement = {tagName: 'INPUT', type: 'text', closest() { return this; }};
editable.document.elementFromPoint = () => inputElement;
editable.longPress(); assert.equal(editable.helper.getText(), ''); assert.equal(editable.actions.length, 0);
const child = page({child: true}); assert.equal(child.helper, undefined);
const closed = page(); closed.longPress(); closed.fire('touchmove', 160, 399); closed.tick();
closed.fire('pagehide', 0, 0, {}, closed.sandbox); closed.tick(2);
assert.equal(closed.frames.size, 0); assert.equal(closed.observers[0].active, false);
assert.equal(closed.helper.getText(), '');
const restored = page(); restored.longPress(); restored.fire('touchmove', 160, 399); restored.tick();
restored.run(script); assert.equal(restored.document.listeners.touchstart.length, 1);
restored.run(renewedScript);
assert.equal(restored.frames.size, 0, 'reinjection must release old animation frames');
assert.equal(restored.document.listeners.touchstart.length, 1, 'new document token must replace old listeners');
assert.equal(restored.observers[0].active, false);
assert.equal(restored.root.children.filter(node => node.attrs['data-operit-selection-ui']).length, 0,
    'replacing document token must remove the old overlay root');
assert.equal(restored.sandbox.__operitTextSelection.documentToken, 'fixture-next');
console.log('text selection lifecycle passed: continuous edges, reversal, handles, cancellation, nested scroll, visible-only rendering, native editable, stale DOM and page lifecycle');
