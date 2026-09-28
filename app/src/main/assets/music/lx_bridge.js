// LX request ABI adapter. No file, account, Java reflection or AI tool bindings.
(() => {
  delete globalThis.NativeInterface;
  const handlers = {}, callbacks = new Map(), timers = new Map();
  let sequence = 0, requests = [], initialized = null, result = null, failure = null;
  globalThis.console = Object.freeze({log(){}, info(){}, warn(){}, error(){}, debug(){}});
  globalThis.setTimeout = (fn, ms = 0, ...args) => {
    if (timers.size >= 64) throw Error('Timer limit');
    const id = ++sequence; timers.set(id, {at: Date.now() + Math.max(0, Number(ms)), fn: () => fn(...args)}); return id;
  };
  globalThis.clearTimeout = id => timers.delete(id);
  const EVENT_NAMES = Object.freeze({request: 'request', inited: 'inited', updateAlert: 'updateAlert'});
  globalThis.lx = Object.freeze({version: '2.0.0', env: 'mobile', EVENT_NAMES,
    on(name, fn) { if (name !== EVENT_NAMES.request || typeof fn !== 'function') throw Error('Unsupported LX event'); handlers[name] = fn; },
    send(name, value) { if (name === EVENT_NAMES.inited) initialized = value; return Promise.resolve(); },
    request(url, options, callback) {
      if (typeof options === 'function') { callback = options; options = {}; }
      if (callbacks.size >= 8 || ++sequence > 128) throw Error('Request limit');
      const id = sequence; callbacks.set(id, callback); requests.push({id, url, options: options || {}});
      return () => { callbacks.delete(id); requests = requests.filter(r => r.id !== id); };
    }
  });
  globalThis.__musicAction = payload => {
    if (!initialized?.status || !handlers.request) throw Error('Source not initialized');
    Promise.resolve().then(() => handlers.request(payload)).then(value => { result = {value}; }, () => { failure = '音源解析失败，请检查音质、曲目权限和音源状态'; });
  };
  globalThis.__musicReply = (id, response, error) => {
    const callback = callbacks.get(id); callbacks.delete(id);
    if (callback) callback(error ? Error(error) : null, response, response?.body);
  };
  globalThis.__musicPoll = () => {
    const now = Date.now();
    for (const [id, task] of timers) if (task.at <= now) { timers.delete(id); task.fn(); }
    const pending = requests; requests = [];
    return JSON.stringify({initialized, result, failure, requests: pending});
  };
})();
