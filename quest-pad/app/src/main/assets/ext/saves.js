// The game's saves and the save states as files, for a backup: a page of the site's own address, where the
// phone keeps them, stopped before anything of the site runs. The app asks, one thing at a time.
"use strict";
window.stop();
const script = document.createElement("script");
script.textContent = "(" + function () {
  const SAVES = "/local/saves", WAITING = "/local/questpad-saves", SLOTS = 5; // as in bridge.js
  // ---- a save file: packed the way Allegro does it (LZSS, a ring of 4096 bytes that starts at 4078)
  function unpack(file) {
    if (String.fromCharCode(...file.subarray(0, 4)) !== "slh!") return null;
    let out = new Uint8Array(1 << 20), n = 4078;
    const room = k => { if (n + k > out.length) { const more = new Uint8Array(out.length * 2); more.set(out); out = more; } };
    for (let p = 4; p < file.length;) {
      const fl = file[p++];
      for (let k = 0; k < 8 && p < file.length; k++) {
        room(18);
        if (fl >> k & 1) { out[n++] = file[p++]; continue; }
        if (p + 1 >= file.length) { p = file.length; break; }
        const at = file[p] | (file[p + 1] & 0xf0) << 4, len = (file[p + 1] & 15) + 3, back = (n - at & 4095) || 4096;
        p += 2;
        for (let j = 0; j < len; j++, n++) out[n] = out[n - back];
      }
    }
    return out.slice(4078, n);
  }
  /** Every byte as it is: the engine reads it the same, and packs it when it next saves. */
  function pack(data) {
    const out = new Uint8Array(4 + data.length + Math.ceil(data.length / 8));
    out.set([115, 108, 104, 33]);
    for (let i = 0, n = 4; i < data.length; i += 8) { out[n++] = 255; out.set(data.subarray(i, i + 8), n); n += Math.min(8, data.length - i); }
    return out;
  }
  /** Where the quest's path stands: its length, in two bytes, is before it. */
  function pathIn(d) {
    for (let e = 4; e <= d.length; e++) {
      if (d[e - 4] !== 46 || (d[e - 3] | 32) !== 113 || (d[e - 2] | 32) !== 115 || (d[e - 1] | 32) !== 116) continue;
      for (let s = e - 5; s >= 2 && e - s < 2048 && d[s] >= 32; s--) if ((d[s - 2] | d[s - 1] << 8) === e - s) return { from: s, to: e, path: new TextDecoder().decode(d.subarray(s, e)) };
      if ((d[e - 6] | d[e - 5] << 8) === 4) return { from: e - 4, to: e, path: ".qst" };
    }
    return null;
  }
  const questOf = path => (/\/questpad\/.+\.qst/i.exec(path) || [])[0] || (/(?:^|\/)([a-z][a-z0-9]*\/[0-9]+)(?:\/|$)/.exec(path) || [])[1] || (/[^\0]+\.qst/i.exec(path) || [""])[0];
  const questOfSave = file => { const d = unpack(file), at = d && pathIn(d); return at ? questOf(at.path) : ""; };

  // ---- what the engine's file system keeps, as Emscripten's IDBFS writes it
  const request = q => new Promise((yes, no) => { q.onsuccess = () => yes(q.result); q.onerror = () => no(q.error); });
  const ended = t => new Promise((yes, no) => { t.oncomplete = yes; t.onerror = t.onabort = () => no(new Error(/quota/i.test(String(t.error)) ? "The phone is out of space." : "The phone's storage can't be used: " + t.error)); });
  const files = (async () => {
    const q = indexedDB.open("/local", 21);
    q.onupgradeneeded = () => { const s = q.result.objectStoreNames.contains("FILE_DATA") ? q.transaction.objectStore("FILE_DATA") : q.result.createObjectStore("FILE_DATA"); if (!s.indexNames.contains("timestamp")) s.createIndex("timestamp", "timestamp", { unique: false }); };
    try { return await request(q); } catch (e) { if (e.name !== "VersionError") throw e; return request(indexedDB.open("/local")); }
  })();
  const states = (() => { const q = indexedDB.open("questpad-states", 1); q.onupgradeneeded = () => q.result.createObjectStore("states"); return request(q); })();
  files.catch(() => {}); states.catch(() => {});
  /** All saves: { path, name, of (the quest), bytes }. */
  async function allSaves() {
    const s = (await files).transaction("FILE_DATA").objectStore("FILE_DATA"), out = [];
    for (const path of await request(s.getAllKeys(IDBKeyRange.bound("/local/", "/local0")))) {
      const m = /^\/local\/(?:saves|questpad-saves\/([^/]+))\/([^/]+\.sav)$/i.exec(path);
      if (!m) continue;
      const f = await request((await files).transaction("FILE_DATA").objectStore("FILE_DATA").get(path));
      if (f?.contents) { const bytes = new Uint8Array(f.contents); out.push({ path, name: m[2], bytes, of: m[1] ? decodeURIComponent(m[1]) : questOfSave(bytes) }); }
    }
    return out;
  }
  const same = (a, b) => a.length === b.length && a.every((v, i) => v === b[i]);
  /** Beside those of its quest, whose place it finds when that is opened. One already here isn't put a second time. */
  async function addSave(of, name, bytes) {
    const here = await allSaves(), mine = here.filter(s => s.of === of);
    if (mine.some(s => same(s.bytes, bytes))) { count.same++; return; }
    const dir = of ? WAITING + "/" + encodeURIComponent(of) : SAVES, taken = new Set(here.map(s => s.path));
    name = name.replace(/[\/\\\0]/g, "_");
    let as = name;
    for (let i = 2; taken.has(dir + "/" + as); i++) as = name.replace(/\.sav$/i, "-" + i + ".sav");
    const t = (await files).transaction("FILE_DATA", "readwrite"), s = t.objectStore("FILE_DATA"), now = new Date();
    for (const d of new Set([of ? WAITING : SAVES, dir])) if (!await request(s.get(d))) s.put({ timestamp: now, mode: 0o40777 }, d);
    s.put({ timestamp: now, mode: 0o100666, contents: bytes }, dir + "/" + as);
    await ended(t);
    count.saves++;
    touched.add(of);
  }

  // ---- a save state: what isn't plain JSON is written out, the big packed parts are files of their own
  const b64 = u => { let t = ""; for (let i = 0; i < u.length; i += 4096) t += String.fromCharCode.apply(null, u.subarray(i, i + 4096)); return btoa(t); };
  const un64 = t => Uint8Array.from(atob(t), c => c.charCodeAt(0));
  function out(v) {
    if (v === undefined) return { $: "undefined" };
    if (typeof v === "bigint") return { $: "bigint", v: String(v) };
    if (typeof v === "number") return Number.isFinite(v) && !Object.is(v, -0) ? v : { $: "number", v: Object.is(v, -0) ? "-0" : String(v) };
    if (v === null || typeof v !== "object") return v;
    if (Array.isArray(v)) return v.map(out);
    if (ArrayBuffer.isView(v)) return { $: v.constructor.name, v: b64(new Uint8Array(v.buffer, v.byteOffset, v.byteLength).slice()) };
    if (v instanceof ArrayBuffer) return { $: "ArrayBuffer", v: b64(new Uint8Array(v)) };
    if (v instanceof Map) return { $: "Map", v: [...v].map(out) };
    if (v instanceof Set) return { $: "Set", v: [...v].map(out) };
    if (v instanceof Date) return { $: "Date", v: +v };
    const o = Object.entries(v).map(([k, x]) => [k, out(x)]);
    return "$" in v ? { $: "Object", v: o } : Object.fromEntries(o);
  }
  const VIEWS = "Int8Array Uint8Array Uint8ClampedArray Int16Array Uint16Array Int32Array Uint32Array Float32Array Float64Array BigInt64Array BigUint64Array".split(" ");
  function back(v) {
    if (v === null || typeof v !== "object") return v;
    if (Array.isArray(v)) return v.map(back);
    if (!("$" in v)) return Object.fromEntries(Object.entries(v).map(([k, x]) => [k, back(x)]));
    if (VIEWS.includes(v.$)) return new window[v.$](un64(v.v).buffer);
    switch (v.$) {
      case "undefined": return undefined;
      case "bigint": return BigInt(v.v);
      case "number": return Number(v.v);
      case "ArrayBuffer": return un64(v.v).buffer;
      case "Map": return new Map(back(v.v));
      case "Set": return new Set(back(v.v));
      case "Date": return new Date(v.v);
      case "Object": return Object.fromEntries(back(v.v));
    }
    throw new Error("This backup is damaged.");
  }
  async function addState(head, packs) {
    const [of, slot] = head.key, db = await states, st = { ...back(head.state), packs };
    const has = async n => request(db.transaction("states").objectStore("states").get([of, n]));
    let to = 0;
    for (const n of [slot, ...Array.from({ length: SLOTS }, (_, i) => i + 1)]) {
      const old = await has(n);
      if (old?.at === st.at) { count.same++; return; }
      if (!old && !to) to = n;
    }
    if (!to) { count.full++; return; }
    const t = db.transaction("states", "readwrite");
    t.objectStore("states").put(st, [of, to]);
    await ended(t);
    count.states++;
  }

  // ---- what the app asks
  const count = { saves: 0, states: 0, same: 0, full: 0 }, touched = new Set(), items = [];
  let coming = [], state = null, found = null;
  const DO = {
    async list() {
      items.length = 0;
      const n = { saves: 0, states: 0 }, db = await states;
      for (const s of await allSaves()) { items.push({ name: "saves/" + (encodeURIComponent(s.of) || "_") + "/" + s.name, blob: new Blob([s.bytes]) }); n.saves++; }
      for (const key of await request(db.transaction("states").objectStore("states").getAllKeys())) {
        if (key[0] === "saves" || typeof key[1] !== "number") continue; // the saves as they were before 1.7
        const { packs, pack: one, ...rest } = await request(db.transaction("states").objectStore("states").get(key)), all = packs || [one], dir = "states/" + n.states++ + "/";
        items.push({ name: dir + "state.json", blob: new Blob([JSON.stringify({ key, packs: all.length, state: out(rest) })]) });
        all.forEach((blob, i) => items.push({ name: dir + i + ".gz", blob }));
      }
      return { ...n, items: items.map(i => ({ name: i.name, size: i.blob.size })) };
    },
    async read({ i, from, size }) {
      return { data: b64(new Uint8Array(await items[i].blob.slice(from, from + size).arrayBuffer())) };
    },
    async write({ name, data, end }) {
      coming.push(un64(data));
      if (!end) return {};
      const blob = new Blob(coming);
      coming = [];
      const s = /^saves\/([^/]+)\/([^/]+\.sav)$/i.exec(name), t = /^states\/(\d+)\/(state\.json|\d+\.gz)$/.exec(name);
      if (name === "import") found = { bytes: new Uint8Array(await blob.arrayBuffer()) };
      else if (s) await addSave(s[1] === "_" ? "" : decodeURIComponent(s[1]), s[2], new Uint8Array(await blob.arrayBuffer()));
      else if (t && t[2] === "state.json") {
        const head = JSON.parse(await blob.text());
        if (!Array.isArray(head.key) || typeof head.key[0] !== "string" || !(head.key[1] >= 1 && head.key[1] <= SLOTS)) throw new Error("This backup is damaged.");
        state = { no: t[1], head, packs: [] };
      } else if (t && state?.no === t[1]) {
        state.packs.push(blob);
        if (state.packs.length === state.head.packs) { const { head, packs } = state; state = null; await addState(head, packs); }
      }
      return {};
    },
    /** A .sav from somewhere else: whose is it? */
    async look() {
      found.data = unpack(found.bytes);
      const d = found.data;
      if (!d) return { why: "old" };
      if (String.fromCharCode(...d.subarray(0, 4)) !== "SVGM") return { why: "other" };
      if ((d[12] | d[13] << 8) !== 1) return { why: "several" };
      found.at = pathIn(d);
      return found.at ? { path: found.at.path, of: questOf(found.at.path) } : { why: "other" };
    },
    /** path: the quest it goes to; none: the one it names. */
    async put({ name, path }) {
      let { bytes, data, at } = found;
      if (path && path !== at.path) {
        const p = new TextEncoder().encode(path), d = new Uint8Array(data.length - (at.to - at.from) + p.length);
        d.set(data.subarray(0, at.from));
        d.set(p, at.from);
        d.set(data.subarray(at.to), at.from + p.length);
        d[at.from - 2] = p.length & 255;
        d[at.from - 1] = p.length >> 8;
        bytes = pack(d);
      }
      await addSave(questOf(path || at.path), name, bytes);
      return {};
    },
    async finish() {
      const all = await allSaves();
      return { ...count, now: [...touched].map(of => ({ of, n: all.filter(s => s.of === of).length })) };
    },
  };
  if (window.__questpadSaves) Object.assign(window.__questpadSaves, { unpack, pack, pathIn, questOf, out, back });
  const tell = m => document.dispatchEvent(new CustomEvent("questpad-app", { detail: JSON.stringify(m) }));
  document.addEventListener("questpad", async e => {
    const m = JSON.parse(e.detail);
    if (!DO[m.op]) return;
    try { tell({ no: m.no, ...await DO[m.op](m) }); } catch (x) { console.warn("questpad: " + m.op + ": " + x); tell({ no: m.no, error: String(x.message || x) }); }
  });
} + ")();";
document.documentElement.append(script);
script.remove();
const port = browser.runtime.connectNative("questpad");
port.onMessage.addListener(m => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify(m) })));
document.addEventListener("questpad-app", e => port.postMessage(JSON.parse(e.detail)));
