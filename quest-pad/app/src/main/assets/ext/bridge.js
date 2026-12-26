// Runs beside ZQuest Classic's own page. Passes the pad's buttons to it as key
// presses, and hands it the quest file chosen in the app.
const css = document.createElement("style");
css.textContent = `
  .touch-inputs { display: none !important; }
  html.pad-plain header { display: none !important; }
  html, body { background: #000 !important; overscroll-behavior: none; }`;
document.documentElement.append(css);

const script = document.createElement("script");
script.textContent = "(" + function () {
  const root = document.documentElement;
  let give;
  const quest = new Promise(r => give = r); // {name, bytes}, or null: none chosen
  const chunks = [];
  const tell = m => document.dispatchEvent(new CustomEvent("questpad-app", { detail: JSON.stringify(m) }));
  // The game runs on this page's timers and frames: held back, it stands still.
  let paused = false, held = [];
  const nativeTimeout = window.setTimeout.bind(window);
  const later = (start, stop, startName, stopName) => {
    window[startName] = (f, ...rest) => {
      if (typeof f !== "function") return start(f, ...rest);
      const id = start((...a) => paused ? held.push({ id, stopName, go: () => f(...a) }) : f(...a), ...rest);
      return id;
    };
    window[stopName] = id => {
      held = held.filter(h => h.id !== id || h.stopName !== stopName);
      stop(id);
    };
  };
  later(window.setTimeout.bind(window), window.clearTimeout.bind(window), "setTimeout", "clearTimeout");
  later(window.requestAnimationFrame.bind(window), window.cancelAnimationFrame.bind(window), "requestAnimationFrame", "cancelAnimationFrame");
  const sounds = [];
  for (const name of ["AudioContext", "webkitAudioContext"]) {
    if (!window[name]) continue;
    window[name] = class extends window[name] {
      constructor(...a) { super(...a); sounds.push(this); }
    };
  }
  function pause(on) {
    if (on === paused) return;
    paused = on;
    for (const s of sounds) (on ? s.suspend() : s.resume()).catch(() => {});
    if (on) return;
    const go = held;
    held = [];
    for (const h of go) {
      try { h.go(); } catch (e) { reportError(e); }
    }
  }
  // ---- save states: all of the engine's memory, taken and put back while everything stands still
  const PAGE = 65536;
  // The engine's timer threads sleep the way the game does, on their page's timers: there they
  // are stopped while the gate is shut, each telling where its sleep is kept. The other
  // threads only wait to be woken, which nobody does while the game stands still.
  const SLOTS = 8, SLEEPING = 0, PARKED = 1, DATA = 2, STACK = 3, NEW_DATA = 4, NEW_STACK = 5; // one worker's
  const gate = window.crossOriginIsolated ? new Int32Array(new SharedArrayBuffer(4 * SLOTS * 65)) : null; // 0: shut
  const workers = [];
  if (gate) {
    const Plain = window.Worker, prefix = "(" + function () {
      let gate, at;
      self.addEventListener("message", e => {
        if (!e.data || !e.data.questpadGate) return;
        gate = e.data.questpadGate; at = e.data.at;
        e.stopImmediatePropagation();
      });
      const start = self.setTimeout.bind(self);
      self.setTimeout = (f, ...rest) => {
        if (typeof f !== "function" || !gate) return start(f, ...rest);
        Atomics.add(gate, at, 1);
        return start((...a) => {
          if (Atomics.load(gate, 0)) {
            Atomics.store(gate, at + 2, Asyncify.currData || 0);
            Atomics.store(gate, at + 3, stackSave());
            Atomics.store(gate, at + 1, 1);
            while (Atomics.load(gate, 0)) Atomics.wait(gate, 0, 1, 1000);
            const data = Atomics.exchange(gate, at + 4, 0), stack = Atomics.exchange(gate, at + 5, 0);
            if (data) { Asyncify.currData = data; stackRestore(stack); }
            Atomics.store(gate, at + 1, 0);
          }
          Atomics.sub(gate, at, 1);
          f(...a);
        }, ...rest);
      };
    } + ")();";
    window.Worker = class extends Plain {
      constructor(url, opts) {
        if (!opts || !/^em-pthread/.test(opts.name || "")) return new Plain(url, opts);
        super(URL.createObjectURL(new Blob([prefix + "importScripts(" + JSON.stringify(new URL(url, location.href).href) + ");"], { type: "text/javascript" })), opts);
        workers.push(this);
        this.questpadAt = workers.length * SLOTS;
        this.postMessage({ questpadGate: gate, at: this.questpadAt });
      }
      postMessage(m, ...rest) {
        if (m && m.cmd === "run") console.log("questpad LAB thread " + m.pthread_ptr + " started by " + new Error().stack.split("\n").map(l => l.split("@")[0]).filter(l => /wasm/.test(l)).slice(0, 12).join(" < "));
        return super.postMessage(m, ...rest);
      }
    };
  }
  const sleep = ms => new Promise(r => nativeTimeout(r, ms));
  const openGate = () => {
    Atomics.store(gate, 0, 0);
    Atomics.notify(gate, 0);
  };
  /** The threads: [record, end of its stack, where its sleep is kept, stack pointer], the last two 0 for those that wait. */
  async function shutGate() {
    Atomics.store(gate, 0, 1);
    for (let i = 0; i < 200 && workers.some(w => gate[w.questpadAt + SLEEPING] && !gate[w.questpadAt + PARKED]); i++) await sleep(5);
    const u32 = new Uint32Array(Module.wasmMemory.buffer);
    return Object.entries(PThread.pthreads).map(([ptr, w]) => {
      const at = w.questpadAt, parked = gate[at + PARKED];
      return [+ptr, u32[(+ptr + 48) >> 2], parked ? gate[at + DATA] : 0, parked ? gate[at + STACK] : 0];
    }).sort((a, b) => a[0] - b[0]);
  }
  /** Paused, and the game itself asleep between two steps. */
  async function still() {
    for (let i = 0; i < 60; i++) {
      if (paused && held.length && sounds.every(s => s.state !== "running") && Asyncify.state === 0 && Asyncify.currData) return;
      await sleep(25);
    }
    throw new Error("The game is busy. Try again in a moment.");
  }
  async function takeState() {
    await still();
    const threads = await shutGate();
    try { return copyState(threads); } finally { openGate(); }
  }
  function copyState(threads) {
    const mem = new Uint8Array(Module.wasmMemory.buffer), words = new Float64Array(mem.buffer, 0, mem.length >> 3), pages = [];
    const last = new BigUint64Array(mem.buffer, 0, mem.length >> 3);
    for (let p = 0; p < mem.length / PAGE; p++) {
      for (let i = p * PAGE / 8, e = i + PAGE / 8; i < e; i++) if (words[i] !== 0 || last[i] !== 0n) { pages.push(p); break; }
    }
    const data = new Uint8Array(pages.length * PAGE);
    pages.forEach((p, i) => data.set(mem.subarray(p * PAGE, (p + 1) * PAGE), i * PAGE));
    return { head: { size: mem.length, sp: stackSave(), sleep: Asyncify.currData, threads, textures: GL.textures.length, pages }, data };
  }
  async function putState({ head, data }) {
    await still();
    const have = await shutGate(), kind = t => t.map(x => [x[0], x[1], !!x[2]]).join();
    try {
      if (kind(have) !== kind(head.threads)) throw new Error("threads " + kind(have) + " / " + kind(head.threads));
      writeState(head, data, have);
      for (const [ptr, , sleeping, stack] of head.threads) {
        if (!sleeping) continue;
        const at = PThread.pthreads[ptr].questpadAt;
        gate[at + NEW_DATA] = sleeping;
        gate[at + NEW_STACK] = stack;
      }
    } finally { openGate(); }
  }
  function writeState(head, data, have) {
    if (Module.wasmMemory.buffer.byteLength < head.size) Module.wasmMemory.grow((head.size - Module.wasmMemory.buffer.byteLength) / PAGE);
    const mem = new Uint8Array(Module.wasmMemory.buffer), where = new Map(head.pages.map((p, i) => [p, i]));
    // a waiting thread's own record and stack stay as they are, in use
    let from = 0;
    for (const [low, high] of [...have.filter(t => !t[2]), [mem.length, mem.length]]) {
      for (let at = from; at < low;) {
        const p = Math.floor(at / PAGE), end = Math.min(low, (p + 1) * PAGE), i = where.get(p);
        if (i === undefined) mem.fill(0, at, end);
        else mem.set(data.subarray(i * PAGE + at - p * PAGE, i * PAGE + end - p * PAGE), at);
        at = end;
      }
      from = high;
    }
    stackRestore(head.sp);
    Asyncify.currData = head.sleep;
  }
  window.questpadLab = { takeState, putState, pause: on => pause(on) };

  /** Sound may start only once the player has done something: the pad's buttons count. */
  let soundSaid = "";
  function wakeSound() {
    for (const s of sounds) if (s.state === "suspended" && !paused) s.resume().catch(() => {});
    const now = sounds.map(s => s.state).join();
    if (now !== soundSaid) console.log("questpad: sound " + (soundSaid = now));
  }
  /** The app's one touch, for the sound: the game doesn't get to see it. */
  function ownTouch() {
    const names = ["touchstart", "touchend", "pointerdown", "pointerup", "mousemove", "mousedown", "mouseup", "click"];
    const eat = e => { if (e.isTrusted) e.stopImmediatePropagation(); };
    for (const n of names) window.addEventListener(n, eat, true);
    setTimeout(() => {
      for (const n of names) window.removeEventListener(n, eat, true);
      wakeSound();
      setTimeout(wakeSound, 1000);
    }, 1500);
  }
  let worker = null, workerCode;
  const code = new Promise(r => workerCode = r);
  /**
   * The site's service worker keeps what passes through it for playing offline.
   * On the first visit it starts too late to see the engine: ask for that again.
   */
  async function keepForOffline() {
    const sw = navigator.serviceWorker;
    if (!sw) return;
    await sw.ready;
    if (!sw.controller) await new Promise(r => sw.addEventListener("controllerchange", r, { once: true }));
    navigator.storage?.persist?.().catch(() => {});
    const urls = [location.href, ...performance.getEntriesByType("resource").map(e => e.name)];
    let had = 0, got = 0;
    for (const u of new Set(urls)) {
      if (!/^https:\/\/(web|data)\.zquestclassic\.com\//.test(u) || /\.data$|\/sw\.js$/.test(u)) continue;
      if (await caches.match(u, { ignoreSearch: true })) { had++; continue; }
      try { await (await fetch(u)).arrayBuffer(); got++; } catch (e) { console.log("questpad: not kept " + u); }
    }
    console.log("questpad: ready for offline, had " + had + ", got " + got);
  }
  /** The cheat engine beside the game, over its memory. */
  async function startWorker() {
    const w = new Worker(URL.createObjectURL(new Blob([await code], { type: "text/javascript" })));
    w.onerror = e => console.error("questpad: cheat engine: " + e.message);
    w.onmessage = e => tell({ t: "cheat", ...e.data });
    w.postMessage({ op: "memory", memory: Module.wasmMemory });
    worker = w;
    console.log("questpad: worker, memory " + Module.wasmMemory.buffer.byteLength);
    let id = "";
    try {
      const wasm = document.querySelector('link[rel=preload][href$=".wasm"]');
      if (wasm) {
        const h = (await fetch(wasm.href, { method: "HEAD" })).headers;
        id = h.get("etag") || h.get("last-modified") || h.get("content-length") || id;
      }
    } catch (e) { console.log("questpad: offline"); }
    tell({ t: "engine", id });
    setTimeout(() => keepForOffline().catch(e => console.warn("questpad: " + e)), 15000);
  }
  const KEYS = {
    KeyZ: ["z", 90], KeyX: ["x", 88], KeyQ: ["q", 81], KeyW: ["w", 87], KeyA: ["a", 65], KeyS: ["s", 83],
    KeyD: ["d", 68], KeyC: ["c", 67], Enter: ["Enter", 13], Space: [" ", 32], Escape: ["Escape", 27],
    Backquote: ["`", 192], ArrowLeft: ["ArrowLeft", 37], ArrowUp: ["ArrowUp", 38],
    ArrowRight: ["ArrowRight", 39], ArrowDown: ["ArrowDown", 40],
  };
  document.addEventListener("questpad", e => {
    const m = JSON.parse(e.detail);
    if (m.t === "touch") {
      ownTouch();
    } else if (m.t === "pause") {
      pause(m.on);
    } else if (m.t === "key") {
      wakeSound();
      const [key, keyCode] = KEYS[m.code];
      document.dispatchEvent(new KeyboardEvent(m.down ? "keydown" : "keyup",
        { bubbles: true, cancelable: true, code: m.code, key, keyCode, which: keyCode }));
    } else if (m.t === "cheat") {
      if (worker) worker.postMessage(m);
      else tell({ t: "cheat", id: m.id, error: "The game hasn't started yet." });
    } else if (m.t === "worker") {
      workerCode(m.code);
    } else if (m.t === "chunk") {
      chunks.push(Uint8Array.from(atob(m.data), c => c.charCodeAt(0)));
    } else if (m.t === "quest") {
      if (!m.name) return give(null);
      const bytes = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0));
      let at = 0;
      for (const c of chunks) { bytes.set(c, at); at += c.length; }
      chunks.length = 0;
      give({ name: m.name, bytes });
    } else if (m.t === "bar") {
      root.classList.toggle("pad-plain", !m.show);
      window.dispatchEvent(new Event("resize"));
    }
  });
  // The page mounts its saves before it opens a quest: add the file right then.
  let zc;
  Object.defineProperty(window, "ZC", {
    configurable: true,
    get: () => zc,
    set(v) {
      const mount = v.configureMount;
      v.configureMount = async function (...a) {
        const r = await mount.apply(this, a);
        const q = await quest;
        if (q) {
          FS.mkdirTree("/questpad");
          FS.writeFile("/questpad/" + q.name, q.bytes);
          console.log("questpad: wrote " + q.name + " " + q.bytes.length);
        }
        startWorker().catch(e => console.error("questpad: " + e));
        return r;
      };
      zc = v;
    },
  });
  console.log("questpad: isolated " + window.crossOriginIsolated);
} + ")();";
document.documentElement.append(script);
script.remove();

const port = browser.runtime.connectNative("questpad");
port.onMessage.addListener(m => {
  document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify(m) }));
});
document.addEventListener("questpad-app", e => port.postMessage(JSON.parse(e.detail)));
fetch(browser.runtime.getURL("engine.js")).then(r => r.text()).then(code => {
  document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "worker", code }) }));
});
