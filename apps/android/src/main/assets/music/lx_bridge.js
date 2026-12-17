// LX Music 2.0.0 request ABI adapter. No file, account, Java reflection or AI tool bindings.
(() => {
  const nativeCall =
    globalThis.NativeInterface && typeof globalThis.NativeInterface.__call === 'function'
      ? globalThis.NativeInterface.__call.bind(globalThis.NativeInterface)
      : null;
  delete globalThis.NativeInterface;

  const handlers = {};
  const callbacks = new Map();
  const timers = new Map();
  let sequence = 0;
  let requests = [];
  let initialized = null;
  let result = null;
  let failure = null;
  let scriptMeta = Object.freeze({
    name: '',
    description: '',
    version: '',
    author: '',
    homepage: '',
    rawScript: '',
  });

  const noop = () => {};
  globalThis.console = Object.freeze({ log: noop, info: noop, warn: noop, error: noop, debug: noop });

  globalThis.setTimeout = (fn, ms = 0, ...args) => {
    if (typeof fn !== 'function') throw TypeError('callback required a function');
    if (timers.size >= 64) throw Error('Timer limit');
    const id = ++sequence;
    timers.set(id, { at: Date.now() + Math.max(0, Number(ms) || 0), fn: () => fn(...args) });
    return id;
  };
  globalThis.clearTimeout = id => {
    timers.delete(id);
  };

  // --- UTF-8 / Base64 / Hex / MD5 helpers (pure JS fallback + isolated native crypto bridge) ---
  const B64_CHARS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  const B64_REV = new Int16Array(128).fill(-1);
  for (let i = 0; i < B64_CHARS.length; i++) B64_REV[B64_CHARS.charCodeAt(i)] = i;

  function stringToUtf8(str) {
    const out = [];
    for (let i = 0; i < str.length; i++) {
      let c = str.charCodeAt(i);
      if (c >= 0xd800 && c <= 0xdbff && i + 1 < str.length) {
        const next = str.charCodeAt(i + 1);
        if (next >= 0xdc00 && next <= 0xdfff) {
          c = 0x10000 + ((c - 0xd800) << 10) + (next - 0xdc00);
          i++;
        }
      }
      if (c < 0x80) out.push(c);
      else if (c < 0x800) out.push(0xc0 | (c >> 6), 0x80 | (c & 0x3f));
      else if (c < 0x10000) out.push(0xe0 | (c >> 12), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
      else out.push(0xf0 | (c >> 18), 0x80 | ((c >> 12) & 0x3f), 0x80 | ((c >> 6) & 0x3f), 0x80 | (c & 0x3f));
    }
    return new Uint8Array(out);
  }

  function utf8ToString(bytes) {
    let out = '';
    for (let i = 0; i < bytes.length; ) {
      const b0 = bytes[i++];
      if (b0 < 0x80) {
        out += String.fromCharCode(b0);
      } else if ((b0 & 0xe0) === 0xc0 && i < bytes.length) {
        out += String.fromCharCode(((b0 & 0x1f) << 6) | (bytes[i++] & 0x3f));
      } else if ((b0 & 0xf0) === 0xe0 && i + 1 < bytes.length) {
        out += String.fromCharCode(((b0 & 0x0f) << 12) | ((bytes[i++] & 0x3f) << 6) | (bytes[i++] & 0x3f));
      } else if ((b0 & 0xf8) === 0xf0 && i + 2 < bytes.length) {
        const cp = ((b0 & 0x07) << 18) | ((bytes[i++] & 0x3f) << 12) | ((bytes[i++] & 0x3f) << 6) | (bytes[i++] & 0x3f);
        const v = cp - 0x10000;
        out += String.fromCharCode(0xd800 + (v >> 10), 0xdc00 + (v & 0x3ff));
      }
    }
    return out;
  }

  function bytesToBase64(bytes) {
    let out = '';
    for (let i = 0; i < bytes.length; i += 3) {
      const a = bytes[i];
      const b = i + 1 < bytes.length ? bytes[i + 1] : 0;
      const c = i + 2 < bytes.length ? bytes[i + 2] : 0;
      const t = (a << 16) | (b << 8) | c;
      out += B64_CHARS[(t >> 18) & 63];
      out += B64_CHARS[(t >> 12) & 63];
      out += i + 1 < bytes.length ? B64_CHARS[(t >> 6) & 63] : '=';
      out += i + 2 < bytes.length ? B64_CHARS[t & 63] : '=';
    }
    return out;
  }

  function base64ToBytes(b64) {
    const clean = String(b64).replace(/[\r\n\s]+/g, '');
    const out = [];
    for (let i = 0; i < clean.length; i += 4) {
      const c0 = B64_REV[clean.charCodeAt(i) & 127];
      const c1 = B64_REV[clean.charCodeAt(i + 1) & 127];
      const p2 = clean[i + 2] === '=' || i + 2 >= clean.length;
      const p3 = clean[i + 3] === '=' || i + 3 >= clean.length;
      const c2 = p2 ? 0 : B64_REV[clean.charCodeAt(i + 2) & 127];
      const c3 = p3 ? 0 : B64_REV[clean.charCodeAt(i + 3) & 127];
      if (c0 < 0 || c1 < 0 || (!p2 && c2 < 0) || (!p3 && c3 < 0)) throw Error('Invalid base64');
      const t = (c0 << 18) | (c1 << 12) | (c2 << 6) | c3;
      out.push((t >> 16) & 255);
      if (!p2) out.push((t >> 8) & 255);
      if (!p3) out.push(t & 255);
    }
    return new Uint8Array(out);
  }

  function hexToBytes(hex) {
    const s = String(hex).trim();
    if (s.length % 2 !== 0) throw Error('Invalid hex');
    const out = new Uint8Array(s.length / 2);
    for (let i = 0; i < out.length; i++) out[i] = parseInt(s.slice(i * 2, i * 2 + 2), 16) & 255;
    return out;
  }

  function bytesToHex(bytes) {
    let out = '';
    for (let i = 0; i < bytes.length; i++) out += (bytes[i] & 255).toString(16).padStart(2, '0');
    return out;
  }

  function toBytes(input, encoding) {
    if (typeof input === 'string') {
      const enc = String(encoding || 'utf8').toLowerCase();
      if (enc === 'base64') return base64ToBytes(input);
      if (enc === 'hex') return hexToBytes(input);
      if (enc === 'binary' || enc === 'latin1') {
        const out = new Uint8Array(input.length);
        for (let i = 0; i < input.length; i++) out[i] = input.charCodeAt(i) & 255;
        return out;
      }
      return stringToUtf8(input);
    }
    if (input instanceof Uint8Array) return new Uint8Array(input);
    if (ArrayBuffer.isView(input)) return new Uint8Array(input.buffer, input.byteOffset, input.byteLength);
    if (input instanceof ArrayBuffer) return new Uint8Array(input);
    if (Array.isArray(input)) return new Uint8Array(input);
    throw TypeError('Unsupported buffer input');
  }

  function md5Pure(str) {
    const data = stringToUtf8(str);
    const bitLen = data.length * 8;
    const paddedLen = (((data.length + 8) >> 6) + 1) << 6;
    const buf = new Uint8Array(paddedLen);
    buf.set(data);
    buf[data.length] = 0x80;
    const dv = new DataView(buf.buffer);
    dv.setUint32(paddedLen - 8, bitLen >>> 0, true);
    dv.setUint32(paddedLen - 4, Math.floor(bitLen / 0x100000000) >>> 0, true);
    const S = [
      7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
      5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
      4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
      6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
    ];
    const K = new Uint32Array(64);
    for (let i = 0; i < 64; i++) K[i] = Math.floor(Math.abs(Math.sin(i + 1)) * 0x100000000) >>> 0;
    let a0 = 0x67452301, b0 = 0xefcdab89, c0 = 0x98badcfe, d0 = 0x10325476;
    const M = new Uint32Array(16);
    for (let off = 0; off < paddedLen; off += 64) {
      for (let j = 0; j < 16; j++) M[j] = dv.getUint32(off + j * 4, true);
      let A = a0, B = b0, C = c0, D = d0;
      for (let i = 0; i < 64; i++) {
        let F, g;
        if (i < 16) { F = (B & C) | (~B & D); g = i; }
        else if (i < 32) { F = (D & B) | (~D & C); g = (5 * i + 1) & 15; }
        else if (i < 48) { F = B ^ C ^ D; g = (3 * i + 5) & 15; }
        else { F = C ^ (B | ~D); g = (7 * i) & 15; }
        const sum = (F + A + K[i] + M[g]) >>> 0;
        A = D; D = C; C = B;
        B = (B + ((sum << S[i]) | (sum >>> (32 - S[i])))) >>> 0;
      }
      a0 = (a0 + A) >>> 0; b0 = (b0 + B) >>> 0; c0 = (c0 + C) >>> 0; d0 = (d0 + D) >>> 0;
    }
    const out = new Uint8Array(16);
    const outView = new DataView(out.buffer);
    outView.setUint32(0, a0, true); outView.setUint32(4, b0, true);
    outView.setUint32(8, c0, true); outView.setUint32(12, d0, true);
    return bytesToHex(out);
  }

  function invokeCrypto(method, payload) {
    if (!nativeCall) throw Error(`Crypto primitive unavailable: ${method}`);
    return nativeCall(method, JSON.stringify(payload));
  }

  const utils = {
    buffer: {
      from(input, encoding) {
        return toBytes(input, encoding);
      },
      bufToString(buf, format = 'utf8') {
        const bytes = toBytes(buf);
        const fmt = String(format || 'utf8').toLowerCase();
        if (fmt === 'hex') return bytesToHex(bytes);
        if (fmt === 'base64') return bytesToBase64(bytes);
        if (fmt === 'binary' || fmt === 'latin1') {
          let out = '';
          for (let i = 0; i < bytes.length; i++) out += String.fromCharCode(bytes[i]);
          return out;
        }
        return utf8ToString(bytes);
      },
    },
    crypto: {
      md5(str) {
        if (typeof str !== 'string') throw TypeError('param required a string');
        if (nativeCall) {
          const res = invokeCrypto('md5', { text: str });
          if (typeof res === 'string' && res.length === 32) return res;
        }
        return md5Pure(str);
      },
      randomBytes(size) {
        const n = Math.floor(Number(size));
        if (!Number.isFinite(n) || n < 0 || n > 65536) throw RangeError('Invalid randomBytes size');
        if (n === 0) return new Uint8Array(0);
        if (nativeCall) {
          const b64 = invokeCrypto('randomBytes', { size: n });
          if (typeof b64 === 'string' && b64.length > 0) return base64ToBytes(b64);
        }
        const out = new Uint8Array(n);
        for (let i = 0; i < n; i++) out[i] = Math.floor(Math.random() * 256);
        return out;
      },
      aesEncrypt(buffer, mode, key, iv) {
        const dataB64 = bytesToBase64(toBytes(buffer));
        const keyB64 = bytesToBase64(toBytes(key));
        const ivB64 = iv != null && iv !== '' ? bytesToBase64(toBytes(iv)) : '';
        const cipherB64 = invokeCrypto('aesEncrypt', { dataB64, keyB64, ivB64, mode: String(mode || '') });
        return base64ToBytes(cipherB64);
      },
      rsaEncrypt(buffer, key) {
        if (typeof key !== 'string') throw TypeError('Invalid RSA key');
        const dataB64 = bytesToBase64(toBytes(buffer));
        const cipherB64 = invokeCrypto('rsaEncrypt', { dataB64, keyPem: key });
        return base64ToBytes(cipherB64);
      },
    },
    zlib: {
      inflate(buf) {
        try {
          const outB64 = invokeCrypto('zlibInflate', { dataB64: bytesToBase64(toBytes(buf)) });
          return Promise.resolve(base64ToBytes(outB64));
        } catch (err) {
          return Promise.reject(err);
        }
      },
      deflate(data) {
        try {
          const outB64 = invokeCrypto('zlibDeflate', { dataB64: bytesToBase64(toBytes(data)) });
          return Promise.resolve(base64ToBytes(outB64));
        } catch (err) {
          return Promise.reject(err);
        }
      },
    },
  };

  function classifySafeError(err) {
    const raw = err && typeof err.message === 'string' ? err.message : '';
    if (!raw || /https?:\/\/|key=|token|cookie|secret|credential|authst|bearer/i.test(raw)) {
      return '音源解析失败，请检查音质、曲目权限和音源状态';
    }
    if (/403|权限不足|Key\s*失效|过期|未购买|未激活|无权|授权/i.test(raw)) {
      return '音源鉴权未通过或 Key 已失效，请检查音源授权状态';
    }
    if (/429|过速|频繁|限流|rate/i.test(raw)) {
      return '音源请求过于频繁，请稍后重试';
    }
    if (/完整播放权限|版权|VIP|试听/i.test(raw)) {
      return '音源暂无该曲目的完整播放权限，可尝试切换其他平台或音质';
    }
    if (/初始化/.test(raw)) {
      return '音源初始化握手失败，请检查网络代理或更新音源脚本';
    }
    if (/不支持的音源|不支持.*音质|音质/.test(raw)) {
      return '当前音源不支持此平台或所选音质，请在设置中调整';
    }
    return '音源解析失败，请检查音质、曲目权限和音源状态';
  }

  const EVENT_NAMES = Object.freeze({
    request: 'request',
    inited: 'inited',
    updateAlert: 'updateAlert',
  });

  function createLxObject() {
    const obj = {
      version: '2.0.0',
      env: 'mobile',
      EVENT_NAMES,
      utils,
      get currentScriptInfo() {
        return scriptMeta;
      },
      on(name, fn) {
        if (name !== EVENT_NAMES.request || typeof fn !== 'function') {
          throw Error('Unsupported LX event');
        }
        handlers[name] = fn;
        return Promise.resolve();
      },
      send(name, value) {
        if (name === EVENT_NAMES.inited) {
          initialized = value;
          return Promise.resolve();
        }
        if (name === EVENT_NAMES.updateAlert) {
          return Promise.resolve();
        }
        return Promise.reject(Error('Unsupported LX event'));
      },
      request(url, options, callback) {
        if (typeof options === 'function') {
          callback = options;
          options = {};
        }
        if (typeof callback !== 'function') throw TypeError('callback required a function');
        if (callbacks.size >= 8) throw Error('Request limit');
        const id = ++sequence;
        const opts = options || {};
        callbacks.set(id, { cb: callback, binary: opts.binary === true });
        requests.push({ id, url, options: opts });
        return () => {
          callbacks.delete(id);
          requests = requests.filter(r => r.id !== id);
        };
      },
    };
    const deepFreeze = target => {
      if (!target || typeof target !== 'object') return;
      Object.freeze(target);
      for (const k of Object.keys(target)) {
        const desc = Object.getOwnPropertyDescriptor(target, k);
        if (desc && 'value' in desc) deepFreeze(desc.value);
      }
    };
    deepFreeze(obj);
    return obj;
  }

  globalThis.lx = createLxObject();

  globalThis.__musicConfigure = meta => {
    if (meta && typeof meta === 'object') {
      scriptMeta = Object.freeze({
        name: String(meta.name || ''),
        description: String(meta.description || ''),
        version: String(meta.version || ''),
        author: String(meta.author || ''),
        homepage: String(meta.homepage || ''),
        rawScript: String(meta.rawScript || ''),
      });
    }
  };

  globalThis.__musicLockdown = () => {
    try {
      const origToString = Function.prototype.toString;
      Function.prototype.toString = function () {
        const desc = Object.getOwnPropertyDescriptor(this, 'name');
        return desc && desc.configurable
          ? origToString.apply(this)
          : `function ${this.name || ''}() { [native code] }`;
      };
      globalThis.eval = function () {
        throw Error('eval is not available');
      };
      const blockedFn = new Proxy(Function.prototype.constructor, {
        apply() {
          throw Error('Dynamic code execution is not allowed.');
        },
        construct() {
          throw Error('Dynamic code execution is not allowed.');
        },
      });
      Object.defineProperty(Function.prototype, 'constructor', {
        value: blockedFn,
        writable: false,
        configurable: false,
        enumerable: false,
      });
      globalThis.Function = blockedFn;
    } catch (_) {}
  };

  globalThis.__musicAction = payload => {
    if (!initialized?.status || !handlers.request) throw Error('Source not initialized');
    result = null;
    failure = null;
    Promise.resolve()
      .then(() => handlers.request.call(globalThis.lx, payload))
      .then(
        value => {
          if (value && typeof value === 'object' && typeof value.url === 'string') {
            result = { value: value.url };
          } else {
            result = { value };
          }
        },
        err => {
          failure = classifySafeError(err);
        }
      );
  };

  globalThis.__musicReply = (id, response, error) => {
    const entry = callbacks.get(id);
    callbacks.delete(id);
    if (!entry) return;
    if (error) {
      entry.cb(Error(error), null, null);
      return;
    }
    let resp = response;
    if (entry.binary && resp && typeof resp.bodyBase64 === 'string') {
      const bin = base64ToBytes(resp.bodyBase64);
      resp = { statusCode: resp.statusCode, headers: resp.headers, body: bin };
    }
    entry.cb(null, resp, resp ? resp.body : undefined);
  };

  globalThis.__musicPoll = () => {
    const now = Date.now();
    for (const [id, task] of timers) {
      if (task.at <= now) {
        timers.delete(id);
        task.fn();
      }
    }
    const pending = requests;
    requests = [];
    return JSON.stringify({ initialized, result, failure, requests: pending });
  };
})();
