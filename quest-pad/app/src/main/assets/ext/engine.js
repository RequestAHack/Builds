// The cheat engine: a worker over the game's shared memory. The search, its
// passes and the cheats' rules follow hakuX Cheats' native/core/search.c and
// usercheats.c (GPL-3.0-or-later), after RetroArch's.
"use strict";
const BITS = [1, 2, 4, 8, 16, 32, 32], F32 = 6;
const LIST_MAX = 2000000; // fewer matches than this are kept as a list
const WORDS = 22, REPEAT_MAX = 65536;
let memory = null, s = null, cheats = [], timer = 0;

const scratch = new DataView(new ArrayBuffer(4));
const asFloat = v => { scratch.setUint32(0, v >>> 0); return scratch.getFloat32(0); };
const ofFloat = f => { scratch.setFloat32(0, f); return scratch.getUint32(0); };
const swap16 = v => (v >>> 8) | ((v & 0xff) << 8);
const swap32 = v => ((v >>> 24) | ((v >>> 8) & 0xff00) | ((v & 0xff00) << 8) | (v << 24)) >>> 0;
const near = (a, b) => Math.abs(a - b) <= 0.001 + Math.abs(b) * 1e-5;

/** Reads unit u (an item's number) from memory seen as items of its size. */
function reader(buffer, item, be) {
  const bits = BITS[item];
  if (bits < 8) {
    const b = new Uint8Array(buffer), per = 8 / bits, max = (1 << bits) - 1;
    return u => (b[Math.floor(u / per)] >> (u % per * bits)) & max;
  }
  if (bits === 8) { const b = new Uint8Array(buffer); return u => b[u]; }
  if (bits === 16) {
    const b = new Uint16Array(buffer, 0, buffer.byteLength >> 1);
    return be ? u => swap16(b[u]) : u => b[u];
  }
  const b = new Uint32Array(buffer, 0, Math.floor(buffer.byteLength / 4));
  return be ? u => swap32(b[u]) : u => b[u];
}

/** Whether a value stays (cur: now, prev: at the last pass). */
function keeper(item, op, v) {
  if (item === F32) {
    const x = asFloat(v);
    const f = [(c, p) => near(c, x), (c, p) => c < p, (c, p) => c <= p, (c, p) => c > p, (c, p) => c >= p,
      (c, p) => c === p, (c, p) => c !== p, (c, p) => near(c, p + x), (c, p) => near(c, p - x)][op];
    return (cur, prev) => {
      const c = asFloat(cur), p = asFloat(prev);
      return Number.isFinite(c) && Number.isFinite(p) && f(c, p);
    };
  }
  const bits = BITS[item], max = bits === 32 ? 0xffffffff : 2 ** bits - 1;
  v = v >>> 0;
  return [(c, p) => c === v, (c, p) => c < p, (c, p) => c <= p, (c, p) => c > p, (c, p) => c >= p,
    (c, p) => c === p, (c, p) => c !== p, (c, p) => c === ((p + v) & max) >>> 0, (c, p) => c === ((p - v) & max) >>> 0][op];
}

function copyOfMemory(size) {
  const out = new Uint8Array(size);
  out.set(new Uint8Array(memory.buffer, 0, size));
  return out.buffer;
}

function searchStart(item, be) {
  s = null;
  const size = memory.buffer.byteLength;
  s = { item, be, size, units: size * 8 / BITS[item], prev: copyOfMemory(size), map: null, list: null, was: null, count: 0 };
  s.count = s.units; // every item, until the first pass
}

function searchRun(op, value) {
  const now = reader(memory.buffer, s.item, s.be), keep = keeper(s.item, op, value);
  if (s.list) {
    let n = 0;
    for (let i = 0; i < s.list.length; i++) {
      const u = s.list[i], c = now(u);
      if (keep(c, s.was[i])) { s.list[n] = u; s.was[n++] = c; }
    }
    s.list = s.list.slice(0, n);
    s.was = s.was.slice(0, n);
    s.count = n;
    return;
  }
  const before = reader(s.prev, s.item, s.be), old = s.map;
  let list = new Float64Array(LIST_MAX), was = new Uint32Array(LIST_MAX), map = null, n = 0;
  const units = s.units;
  const add = (u, c) => {
    if (n < LIST_MAX) { list[n] = u; was[n] = c; }
    else {
      if (!map) {
        map = new Uint8Array(Math.ceil(units / 8));
        for (let i = 0; i < LIST_MAX; i++) map[Math.floor(list[i] / 8)] |= 1 << (list[i] % 8);
      }
      map[Math.floor(u / 8)] |= 1 << (u % 8);
    }
    n++;
  };
  if (!old) {
    for (let u = 0; u < units; u++) {
      const c = now(u);
      if (keep(c, before(u))) add(u, c);
    }
  } else {
    for (let b = 0; b < old.length; b++) {
      if (!old[b]) continue;
      for (let k = 0; k < 8; k++) {
        if (!(old[b] >> k & 1)) continue;
        const u = b * 8 + k, c = now(u);
        if (keep(c, before(u))) add(u, c);
      }
    }
  }
  s.count = n;
  if (map) {
    s.map = map;
    list = was = null;
    new Uint8Array(s.prev).set(new Uint8Array(memory.buffer, 0, s.size));
  } else {
    s.list = list.slice(0, n);
    s.was = was.slice(0, n);
    s.map = s.prev = null;
  }
}

/** The first matches: number, address, mask, before, now of each. */
function searchPage(max) {
  const out = [];
  if (!s) return out;
  const now = reader(memory.buffer, s.item, s.be), bits = BITS[s.item];
  const put = (u, before) => {
    const per = 8 / bits;
    out.push(u, bits < 8 ? Math.floor(u / per) : u * bits / 8,
      bits < 8 ? ((1 << bits) - 1) << (u % per * bits) : 0xff, before, now(u));
  };
  if (s.list) {
    for (let i = 0; i < s.list.length && out.length < max * 5; i++) put(s.list[i], s.was[i]);
    return out;
  }
  const before = reader(s.prev, s.item, s.be);
  for (let u = 0; u < s.units && out.length < max * 5; u++) {
    if (!s.map || s.map[Math.floor(u / 8)] >> (u % 8) & 1) put(u, before(u));
  }
  return out;
}

function searchDelete(u) {
  if (!s || !s.list) return;
  const i = s.list.indexOf(u);
  if (i < 0) return;
  s.list = s.list.filter((_, k) => k !== i);
  s.was = s.was.filter((_, k) => k !== i);
  s.count--;
}

const state = () => ({
  size: memory ? memory.buffer.byteLength : 0,
  search: s ? [1, s.item, s.be ? 1 : 0, s.count] : [0, 0, 0, 0],
  page: searchPage(100),
});

// ------------------------------------------------------------------ cheats
function load(b, c, at, mask) {
  const bits = BITS[c.item], n = bits < 8 ? 1 : bits / 8;
  if (at < 0 || at + n > b.length) return null;
  if (bits < 8) return mask ? (b[at] & mask) >>> (31 - Math.clz32(mask & -mask)) : 0;
  let v = 0;
  for (let i = 0; i < n; i++) v += b[at + i] * 2 ** (8 * (c.be ? n - 1 - i : i));
  return v;
}

function store(b, c, at, mask, v) {
  const bits = BITS[c.item], n = bits < 8 ? 1 : bits / 8;
  if (at < 0 || at + n > b.length) return;
  if (bits < 8) {
    if (mask) b[at] = (b[at] & ~mask) | ((v << (31 - Math.clz32(mask & -mask))) & mask);
    return;
  }
  for (let i = 0; i < n; i++) b[at + i] = v >>> (8 * (c.be ? n - 1 - i : i));
}

function sum(c, a, b, minus) {
  if (c.item === F32) return ofFloat(minus ? asFloat(a) - asFloat(b) : asFloat(a) + asFloat(b));
  const bits = BITS[c.item];
  return ((minus ? a - b : a + b) & (bits === 32 ? 0xffffffff : 2 ** bits - 1)) >>> 0;
}

function order(c, a, b) {
  if (c.item === F32) { a = asFloat(a); b = asFloat(b); }
  return a < b ? -1 : a > b ? 1 : 0;
}

function follow(b, c) {
  let at = c.at;
  for (const off of c.offsets) {
    if (at + 4 > b.length) return -1;
    const p = (b[at] | b[at + 1] << 8 | b[at + 2] << 16 | b[at + 3] << 24) >>> 0;
    if (!p) return -1;
    at = p + off;
  }
  return at;
}

function runCheats() {
  const b = new Uint8Array(memory.buffer);
  let run = true;
  for (const c of cheats) {
    let at = follow(b, c), mask = c.mask, v = c.value;
    let cur = at < 0 ? null : load(b, c, at, mask);
    if (!run) { run = true; continue; }
    if (cur === null) { run = c.type < 4; continue; }
    const o = order(c, c.value, cur);
    if (c.type === 4) run = o === 0;
    else if (c.type === 5) run = o !== 0;
    else if (c.type === 6) run = o < 0;
    else if (c.type === 7) run = o > 0;
    else if (c.type >= 1) {
      const bits = BITS[c.item];
      for (let k = 0; k < Math.min(c.repeat || 1, REPEAT_MAX); k++) {
        if (k) {
          if (bits >= 8) at += c.addAt * bits / 8;
          else if (mask) {
            const per = 8 / bits, to = (31 - Math.clz32(mask & -mask)) / bits + c.addAt;
            at += Math.floor(to / per);
            mask = ((1 << bits) - 1) << (to % per * bits);
          }
          v = sum(c, v, c.addValue, false);
        }
        if (c.type === 1) store(b, c, at, mask, v);
        else if ((cur = load(b, c, at, mask)) !== null) store(b, c, at, mask, sum(c, cur, v, c.type === 3));
      }
    }
  }
}

function setCheats(w) {
  cheats = [];
  for (let i = 0; i + WORDS <= w.length; i += WORDS) {
    const u = k => w[i + k] >>> 0;
    cheats.push({ item: u(0), type: u(1), be: u(2) !== 0, mask: u(3) & 0xff, at: u(4), value: u(5), repeat: u(6),
      addAt: w[i + 7] | 0, addValue: u(8), offsets: Array.from({ length: Math.min(u(16), 5) }, (_, k) => w[i + 17 + k] | 0) });
  }
  if (timer) clearInterval(timer);
  // Off, a cheat keeps its place but does nothing: nothing on, nothing to run.
  timer = cheats.some(c => c.type) ? setInterval(runCheats, 16) : 0;
}

function handle(m) {
  if (m.op === "memory") { memory = m.memory; return {}; }
  if (!memory) return { error: "The game hasn't started yet.", size: 0, search: [0, 0, 0, 0], page: [] };
  switch (m.op) {
    case "start": searchStart(m.item, m.be); return state();
    case "run": if (s) searchRun(m.how, m.value); return state();
    case "delete": searchDelete(m.unit); return state();
    case "state": return state();
    case "peek": {
      const b = new Uint8Array(memory.buffer), out = [];
      for (let i = 0; i < m.length; i++) out.push(m.at + i < b.length ? b[m.at + i] : -1);
      return { at: m.at, bytes: out };
    }
    case "poke": {
      const b = new Uint8Array(memory.buffer);
      if (m.at + m.bytes.length <= b.length) m.bytes.forEach((v, i) => { b[m.at + i] = v; });
      return {};
    }
    case "cheats": setCheats(m.words); return {};
  }
  return { error: "unknown" };
}

if (typeof self !== "undefined" && typeof module === "undefined") {
  self.onmessage = e => {
    let r;
    try {
      r = handle(e.data);
    } catch (x) {
      s = null;
      r = { error: x instanceof RangeError ? "Not enough free memory for a search." : String(x), size: 0, search: [0, 0, 0, 0], page: [] };
    }
    self.postMessage({ id: e.data.id, ...r });
  };
} else if (typeof module !== "undefined") {
  module.exports = { handle, runCheats };
}
