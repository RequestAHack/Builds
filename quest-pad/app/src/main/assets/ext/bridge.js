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
  // ---- save states: all of the engine's memory, taken and put back while the game stands still
  const PAGE = 65536;
  /** Where the engine's own threads keep their stacks: a running thread's isn't to be touched. */
  const threadBlocks = () => Object.keys(PThread.pthreads).map(Number).sort((a, b) => a - b).map(at => {
    const high = new Uint32Array(Module.wasmMemory.buffer)[(at + 48) >> 2];
    return [at, high];
  });
  /** Paused, and the game's main thread asleep between two steps. */
  async function still() {
    for (let i = 0; i < 60; i++) {
      if (paused && held.length && Asyncify.state === 0 && Asyncify.currData) return;
      await new Promise(r => nativeTimeout(r, 25));
    }
    throw new Error("The game is busy. Try again in a moment.");
  }
  async function takeState() {
    await still();
    const mem = new Uint8Array(Module.wasmMemory.buffer), words = new Float64Array(mem.buffer, 0, mem.length >> 3), pages = [];
    for (let p = 0; p < mem.length / PAGE; p++) {
      for (let i = p * PAGE / 8, e = i + PAGE / 8; i < e; i++) if (words[i] !== 0) { pages.push(p); break; }
    }
    const data = new Uint8Array(pages.length * PAGE);
    pages.forEach((p, i) => data.set(mem.subarray(p * PAGE, (p + 1) * PAGE), i * PAGE));
    return { head: { size: mem.length, sp: stackSave(), sleep: Asyncify.currData, threads: threadBlocks(), textures: GL.textures.length, pages }, data };
  }
  async function putState({ head, data }) {
    await still();
    const have = threadBlocks();
    if (String(have) !== String(head.threads)) throw new Error("threads " + have + " / " + head.threads);
    if (Module.wasmMemory.buffer.byteLength < head.size) Module.wasmMemory.grow((head.size - Module.wasmMemory.buffer.byteLength) / PAGE);
    const mem = new Uint8Array(Module.wasmMemory.buffer), where = new Map(head.pages.map((p, i) => [p, i]));
    // in stretches between the threads' own blocks
    let from = 0;
    for (const [low, high] of [...have, [mem.length, mem.length]]) {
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
  window.questpadLab = { takeState, putState, threadBlocks, pause: on => pause(on) };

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
