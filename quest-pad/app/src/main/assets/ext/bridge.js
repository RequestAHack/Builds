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
  let paused = false, held = [], stoodAt = 0, stood = 0, pauses = 0;
  const nativeTimeout = window.setTimeout.bind(window);
  const realNow = performance.now.bind(performance);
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
  const plainInterval = window.setInterval.bind(window);
  window.setInterval = (f, ...rest) => plainInterval(typeof f === "function" ? (...a) => { if (!paused) f(...a); } : f, ...rest);
  // The sound is made on this thread too, by the game's own code. Paused, it is
  // silence, whether or not the phone has got round to stopping its speaker.
  const making = Object.getOwnPropertyDescriptor(ScriptProcessorNode.prototype, "onaudioprocess");
  Object.defineProperty(ScriptProcessorNode.prototype, "onaudioprocess", {
    configurable: true,
    enumerable: true,
    get() { return this.questpadMakes || null; },
    set(f) {
      this.questpadMakes = f;
      making.set.call(this, f && function (e) { 
        if (paused) return;
        const at = realNow();
        f.call(this, e);
        if (testSound) testSound(e);
        if (listening) heard(e, at);
      });
    },
  });
  const sounds = [];
  let testSound = null; // the virtual phone's test puts a beep in here
  for (const name of ["AudioContext", "webkitAudioContext"]) {
    if (!window[name]) continue;
    window[name] = class extends window[name] {
      constructor(...a) { super(...a); sounds.push(this); }
    };
  }
  /** Always answered with the time from which it holds: the recording's clock goes by that. */
  function pause(on) {
    goOn = null;
    if (!on && goingIn) { goOn = () => pause(false); return; } // a state is half in: the game goes on once it is there
    const at = realNow();
    if (on !== paused) stand(on);
    tell({ t: "paused", on, at, sent: realNow() });
  }
  let goingIn = false, goOn = null;
  /** The time by the game: it stands still with it. */
  const gameTime = () => (paused ? stoodAt : realNow()) - stood;
  function stand(on) {
    paused = on;
    if (on) { stoodAt = realNow(); pauses++; }
    else {
      fresh = null;
      if (gate) openGate(); // one being taken is given up: the game may wait for the engine's threads right away
    }
    if (!on) stood += realNow() - stoodAt;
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
  const SLOTS = 8, SLEEPING = 0, PARKED = 1, DATA = 2, STACK = 3, NEW_DATA = 4, NEW_STACK = 5, RUNS = 6; // one worker's
  const gate = window.crossOriginIsolated ? new Int32Array(new SharedArrayBuffer(4 * SLOTS * 65 + 8)) : null; // 0: shut
  // The engine's clock, for all its threads: a loaded state goes on at the time it was saved at.
  const shift = gate ? new Float64Array(gate.buffer, 4 * SLOTS * 65, 1) : new Float64Array(1);
  performance.now = () => realNow() + shift[0];
  const clock = () => performance.timeOrigin + performance.now();
  const workers = [], SETTLE_MS = window.__questpadSettle ?? 40;
  let started = 0, places = 0;
  const ends = []; // places at the gate that are free again
  if (gate) {
    const Plain = window.Worker, prefix = "(" + function () {
      let gate, at, sleeps = false; // sleeps: on this side's timers, where it is stopped below
      self.addEventListener("message", e => {
        if (gate && e.data && e.data.start_routine) Atomics.store(gate, at + 6, 1);
        if (!e.data || !e.data.questpadGate) return;
        gate = e.data.questpadGate; at = e.data.at;
        const shift = new Float64Array(gate.buffer, e.data.clock, 1), now = performance.now.bind(performance);
        performance.now = () => {
          while (!sleeps && Atomics.load(gate, 0)) Atomics.wait(gate, 0, 1, 1000); // some wake by themselves, and look at the clock then
          return now() + shift[0];
        };
        e.stopImmediatePropagation();
      });
      const start = self.setTimeout.bind(self);
      self.setTimeout = (f, ...rest) => {
        if (typeof f !== "function" || !gate) return start(f, ...rest);
        sleeps = true;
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
        this.questpadAt = ends.pop() || ++places * SLOTS;
        this.postMessage({ questpadGate: gate, at: this.questpadAt, clock: 4 * SLOTS * 65 });
      }
      postMessage(m, ...rest) {
        if (m && m.start_routine) Atomics.store(gate, this.questpadAt + RUNS, 0);
        super.postMessage(m, ...rest);
        if (!m || !m.start_routine) return;
        this.questpadRuns = [m.start_routine, m.arg];
        // The engine starts its threads one upon the other, and they race for memory: then no two starts
        // of it lay it out alike, and a state kept from one wouldn't fit the next. So each gets settled first.
        if (started++ >= 8 || !SETTLE_MS) return;
        for (const t = realNow() + 1500; !Atomics.load(gate, this.questpadAt + RUNS) && realNow() < t;);
        for (const t = realNow() + SETTLE_MS; realNow() < t;);
      }
    };
  }
  const sleep = ms => new Promise(r => nativeTimeout(r, ms));
  const openGate = () => {
    Atomics.store(gate, 0, 0);
    Atomics.notify(gate, 0);
  };
  /** The threads: [record, end of its stack, where its sleep is kept, stack pointer, what it runs, with what, whether a loaded state began it], the third and fourth 0 for those that wait. */
  async function shutGate() {
    // Never while the game runs: its thread would wait for the held ones, and could never let them go again.
    if (!paused) throw new Error("The game went on. Try again.");
    Atomics.store(gate, 0, 1);
    for (let i = 0; i < 200 && workers.some(w => gate[w.questpadAt + SLEEPING] && !gate[w.questpadAt + PARKED]); i++) await sleep(5);
    await sleep(settled() ? 15 : 60); // the others have got to where they wait
    const u32 = new Uint32Array(Module.wasmMemory.buffer);
    return Object.entries(PThread.pthreads).map(([ptr, w]) => {
      const at = w.questpadAt, parked = gate[at + PARKED];
      return [+ptr, u32[(+ptr + 48) >> 2], parked ? gate[at + DATA] : 0, parked ? gate[at + STACK] : 0, ...(w.questpadRuns || [0, 0]), w.questpadAnew ? 1 : 0];
    }).sort((a, b) => a[0] - b[0]);
  }
  /** It has stood for a while already, as with a menu open. */
  const settled = () => paused && realNow() - stoodAt > 250;
  /** Paused, and the game itself asleep between two steps. */
  async function still() {
    for (let i = 0; i < 120; i++) {
      if (paused && held.length && Asyncify.state === 0 && Asyncify.currData) {
        if (!settled()) await sleep(40); // what the last sound woke has gone back to waiting
        return;
      }
      await sleep(25);
    }
    throw new Error("The game is busy. Try again in a moment. [" + [paused, held.length, Asyncify.state, !!Asyncify.currData, sounds.map(s => s.state).join("/")] + "]");
  }
  async function takeState() {
    const t0 = realNow();
    await still();
    const of = pauses, threads = await shutGate(), t1 = realNow();
    try {
      if (!paused || pauses !== of) throw new Error("The game went on. Try again.");
      const s = copyState(threads);
      console.log("questpad: state taken, " + (realNow() - t0 | 0) + " ms, " + (t1 - t0 | 0) + " of them waiting, " + s.took + ", " + (s.data.length / 1e6 | 0) + " MB");
      return s;
    } finally { openGate(); }
  }
  function copyState(threads) {
    const t0 = realNow(), mem = new Uint8Array(Module.wasmMemory.buffer), words = new Int32Array(mem.buffer), pages = [];
    for (let p = 0; p < mem.length / PAGE; p++) {
      for (let i = p * PAGE / 4, e = i + PAGE / 4; i < e; i++) if (words[i] !== 0) { pages.push(p); break; }
    }
    const pics = readPictures(), t1 = realNow();
    const data = new Uint8Array(new SharedArrayBuffer(pages.length * PAGE + pics.size)); // shared: others pack it while the game goes on
    // once more what has changed meanwhile, till nothing does: then no thread was in the middle of something
    const words32 = new Int32Array(mem.buffer), copy32 = new Int32Array(data.buffer, 0, pages.length * PAGE >> 2), N = PAGE >> 2;
    const take = (p, i) => data.set(mem.subarray(p * PAGE, (p + 1) * PAGE), i * PAGE);
    pages.forEach(take);
    for (let round = 0; round < 8; round++) {
      let moved = 0;
      pages.forEach((p, i) => {
        for (let a = p * N, b = i * N, e = a + N; a < e; a++, b++) if (words32[a] !== copy32[b]) { moved++; take(p, i); return; }
      });
      if (!moved) break;
      if (round === 7) console.log("questpad: state: " + moved + " pages kept changing");
    }
    let at = pages.length * PAGE;
    for (const b of pics.parts) { data.set(b, at); at += b.length; }
    return { head: {
      crew, size: mem.length, sp: stackSave(), sleep: Asyncify.currData, threads, pages, pics: pics.head, now: clock(),
      speakers: speakers.map(x => x.args), events: eventsNow(), eventData: eventDataNow(), files: filesNow(), canvas: [GLctx.canvas.width, GLctx.canvas.height],
    }, data, vers: pics.vers, took: (t1 - t0 | 0) + " the pictures (" + pics.read + " of " + pics.parts.length + " read), " + (realNow() - t1 | 0) + " the memory" };
  }
  /** Names the threads that run now, till others take their place. */
  const newCrew = () => Date.now() + "-" + Math.random();
  let crew = newCrew();
  /** True: the threads stayed. */
  async function putState(state) {
    const { head, data } = state, t0 = realNow();
    let alike;
    await still();
    const old = JSEvents.eventHandlers;
    if (old.length !== head.events.length || old.some((h, i) => h.eventTypeString !== head.events[i][0] || h.callbackfunc !== head.events[i][1])) throw new Error("start");
    await readyWorkers(head.threads.length);
    const have = await shutGate();
    try {
      // The very threads that the state was taken with go on from where they wait, over the state's memory.
      // Any others hold on to addresses that needn't be there: they are ended, and the state's begin anew.
      alike = head.crew === crew && have.length === head.threads.length && have.every((h, i) => {
        const t = head.threads[i];
        return [0, 1, 4, 5].every(k => h[k] === t[k]) && !h[2] === !t[2];
      });
      const stay = alike ? have : [];
      if (!alike) {
        for (const [ptr] of have) endThread(ptr);
        await sleep(50); // one told to end may still run for a moment
      }
      writeState(head, data, stay);
      for (const [ptr, , sleeping, stack] of alike ? head.threads : []) {
        if (!sleeping) continue;
        const at = PThread.pthreads[ptr].questpadAt;
        gate[at + NEW_DATA] = sleeping;
        gate[at + NEW_STACK] = stack;
      }
      const t1 = realNow(), sent = writePictures(head.pics, data.subarray(head.pages.length * PAGE), head.canvas, state);
      console.log("questpad: state goes in, " + (t1 - t0 | 0) + " ms the memory, " + (realNow() - t1 | 0) + " the pictures (" + sent + " of " + head.pics.tex.length + " sent)");
      sameEvents(head.events, head.eventData);
      sameSpeakers(head.speakers);
      sameFiles(head.files);
      shift[0] += head.now - clock();
      if (!alike) {
        const gone = nobodyWaits(head);
        console.log("questpad: state: " + gone + " waiting lists emptied");
        for (const t of head.threads) beginThread(t);
        crew = newCrew();
      }
      console.log("questpad: state put back, " + (alike ? "the threads stayed" : "the threads begin anew, " + JSON.stringify([have, head.threads].map(l => l.map(t => [t[0], t[5], t[6]].join("/"))))));
    } finally { openGate(); }
    // Those begun anew get going while the game still stands: it must not wait for one that isn't there yet.
    if (alike) return true;
    const anew = Object.values(PThread.pthreads).filter(w => w.questpadAnew);
    for (let i = 0; i < 300 && anew.some(w => !Atomics.load(gate, w.questpadAt + RUNS)); i++) await sleep(20);
    await atRest(anew);
    return false;
  }
  /** Waits till they have got to where they wait: on a timer, or with nothing going on in their stacks any more. */
  async function atRest(threads) {
    const look = () => {
      const u32 = new Uint32Array(Module.wasmMemory.buffer);
      return Object.entries(PThread.pthreads).filter(([, w]) => threads.includes(w)).map(([ptr, w]) => {
        if (Atomics.load(gate, w.questpadAt + SLEEPING)) return "asleep";
        let sum = 0;
        for (let high = u32[+ptr + 48 >> 2] >> 2, i = high - 2048; i < high; i++) sum = Math.imul(sum, 31) + u32[i] | 0;
        return sum;
      }).join();
    };
    for (let i = 0, same = 0, was = ""; i < 12 && same < 4; i++) {
      await sleep(25);
      const now = look();
      same = now === was ? same + 1 : 0;
      was = now;
    }
  }
  /** Threads to come need workers that are there: a new one gets ready only while the game lets the page breathe. */
  async function readyWorkers(n) {
    const ready = [];
    while (PThread.unusedWorkers.length + ready.length < n) {
      const all = PThread.unusedWorkers.length;
      const w = PThread.allocateUnusedWorker() || PThread.unusedWorkers[all];
      PThread.unusedWorkers.splice(PThread.unusedWorkers.indexOf(w), 1);
      ready.push(w);
    }
    if (!ready.length) return;
    await Promise.race([Promise.all(ready.map(w => PThread.loadWasmModuleToWorker(w))), sleep(15000).then(() => { throw new Error("The phone is busy. Try again in a moment."); })]);
    for (const w of ready) if (!PThread.unusedWorkers.includes(w)) PThread.unusedWorkers.push(w);
  }
  /**
   * The state's threads were waiting as it was taken, each on the stack it had, and what they waited on
   * (musl's pthread_cond_t) lists them. Begun anew they aren't there: whoever came next would wait behind them.
   */
  function nobodyWaits(head) {
    const u32 = new Uint32Array(Module.wasmMemory.buffer), W = PAGE >> 2, stacks = head.threads.map(([ptr, high]) => [high - u32[ptr + 52 >> 2], high]);
    const waiter = p => p % 4 === 0 && stacks.some(([a, b]) => p >= a && p < b) && u32[p + 12 >> 2] === 2 && u32[p + 8 >> 2] <= 2; // { before, after, state, barrier: 2, ... }
    const low = Math.min(...stacks.map(x => x[0]));
    let n = 0;
    for (const p of head.pages) for (let i = p * W, e = Math.min(i + W, u32.length - 12); i < e; i++) {
      const first = u32[i + 1], last = u32[i + 5];
      if (first < low || last < low || !waiter(first) || !waiter(last) || u32[first >> 2] !== 0 || u32[last + 4 >> 2] !== 0) continue;
      u32[i + 1] = u32[i + 5] = 0;
      u32[i + 8] = 0; // the list's own lock
      n++;
    }
    return n;
  }
  /** A thread of the state's, from its beginning on. */
  function beginThread([ptr, , , , run, arg]) {
    const u32 = new Uint32Array(Module.wasmMemory.buffer), at = p => u32[p >> 2];
    if (at(arg + 12)) return; // it had come to its end already (SDL_Thread's state)
    // Allegro's own record of it says that it runs; so it would end at once, taking itself for stopped.
    const own = at(arg + 48); // ALLEGRO_THREAD: ..., itself, mutex, cond, state (1: to start, 2: started)
    if (at(own + 12) === own && at(own + 24) === 2) u32[own + 24 >> 2] = 1;
    spawnThread({ pthread_ptr: ptr, startRoutine: run, arg, transferList: [] });
    PThread.pthreads[ptr].questpadAnew = true;
  }
  function endThread(ptr) {
    const w = PThread.pthreads[ptr];
    w.terminate();
    delete PThread.pthreads[ptr];
    if (PThread.runningWorkers) PThread.runningWorkers = PThread.runningWorkers.filter(x => x !== w);
    workers.splice(workers.indexOf(w), 1);
    gate.fill(0, w.questpadAt, w.questpadAt + SLOTS);
    ends.push(w.questpadAt);
  }
  // What the page passes on to the engine goes to addresses in its memory, which now and then are others
  // in another start: then what is sent to the one of this start goes to the one of the state's.
  const moved = new Map();
  let plainCall = null;
  const toWhom = (f, to) => moved.get(f + "," + to) ?? to;
  const eventsNow = () => JSEvents.eventHandlers.map(h => [h.eventTypeString, h.callbackfunc, toWhom(h.callbackfunc, h.userData)]);
  const eventDataNow = () => Object.fromEntries(Object.entries(JSEvents).filter(([k, v]) => /Event$/.test(k) && typeof v === "number"));
  function sameEvents(want, data) {
    Object.assign(JSEvents, data);
    moved.clear();
    JSEvents.eventHandlers.forEach((h, i) => { if (h.userData !== want[i][2]) moved.set(h.callbackfunc + "," + h.userData, want[i][2]); });
    if (moved.size && !plainCall) {
      plainCall = window.dynCall_iiii;
      window.dynCall_iiii = (f, a, b, c) => plainCall(f, a, b, toWhom(f, c));
    } else if (!moved.size && plainCall) {
      window.dynCall_iiii = plainCall;
      plainCall = null;
    }
    if (moved.size) console.log("questpad: state: " + moved.size + " events redirected");
  }
  /** The files the engine reads as it goes (its streams of music); the first four are its own console and log. */
  const filesNow = () => FS.streams.flatMap((f, fd) => f && fd > 3 && f.path ? [[fd, f.path, f.flags, f.position]] : []);
  function sameFiles(want) {
    for (const f of [...FS.streams]) if (f && f.fd > 3 && !want.some(w => w[0] === f.fd && w[1] === f.path)) FS.close(f);
    for (const [fd, path, flags, position] of want) {
      let f = FS.streams[fd];
      if (!f) {
        try { f = FS.open(path, flags); } catch (e) { console.warn("questpad: state: " + path + " isn't there"); continue; }
        if (f.fd !== fd) {
          const own = f;
          f = FS.dupStream(own, fd);
          FS.close(own);
        }
      }
      f.position = position;
    }
  }
  // Its sound outputs: each is a node that asks an address in the engine's memory for sound.
  const speakers = []; // { args, node }
  let openSpeaker, readySpeakers;
  function watchSpeakers() {
    for (const k in ASM_CONSTS) {
      const f = ASM_CONSTS[k], text = String(f);
      if (/new AudioContext/.test(text) && /SDL2\.audio\s*=\s*\{\}/.test(text)) readySpeakers = f;
      if (!/createScriptProcessor/.test(text) || /microphone/i.test(text)) continue;
      openSpeaker = ASM_CONSTS[k] = (...args) => {
        const r = f(...args);
        if (args[0] !== undefined && Module.SDL2.audio?.scriptProcessorNode) {
          const node = Module.SDL2.audio.scriptProcessorNode, me = { args, node }, off = node.disconnect;
          if (speakers.some(x => x.node === node)) return r;
          speakers.push(me);
          // Till the phone lets the page be heard, a timer asks the engine for its sound instead. The engine's
          // own is lost once a second output opens, and then fails with the output locked: each gets one here.
          const own = Module.SDL2.audio, ctx = Module.SDL2.audioContext, silent = ctx.createBuffer(args[0], args[1], ctx.sampleRate);
          if (own.silenceTimer !== undefined) clearInterval(own.silenceTimer);
          own.silenceTimer = undefined;
          const quiet = plainInterval(() => {
            if (paused || ctx.state !== "suspended") return;
            Module.SDL2.audio.currentOutputBuffer = silent;
            dynCall("vi", args[2], [args[3]]);
          }, args[1] / ctx.sampleRate * 1000);
          node.disconnect = function (...a) {
            clearInterval(quiet);
            const i = speakers.indexOf(me);
            if (i >= 0) speakers.splice(i, 1);
            return off.apply(this, a);
          };
        }
        return r;
      };
    }
    console.log("questpad: speakers watched " + !!openSpeaker + " " + !!readySpeakers);
  }
  function sameSpeakers(want) {
    const left = want.map(String);
    for (const x of [...speakers]) {
      const i = left.indexOf(String(x.args));
      if (i >= 0) { left[i] = null; continue; }
      x.node.onaudioprocess = null;
      x.node.disconnect();
    }
    want.forEach((args, i) => {
      if (left[i] === null) return;
      readySpeakers(0);
      openSpeaker(...args);
    });
  }
  // The pictures it keeps in the graphics chip, by the numbers it knows them by.
  // Asking the chip for one takes a while and there are hundreds, most of which never change: each
  // has a number for what is in it, 0 once that may have changed, and a copy of it here.
  const sizes = new WeakMap(), P = window.WebGLRenderingContext?.prototype;
  const known = new WeakMap(), looksOf = new WeakMap(), drawnBy = new WeakMap(); // texture: { ver, bytes }, its settings; framebuffer: its texture
  let contents = 0, target = null, ownWork = false; // target: what is drawn into right now
  const changed = t => { const k = t && !ownWork && known.get(t); if (k) k.ver = 0; };
  if (P) {
    const wrap = (name, f) => { const plain = P[name]; if (plain) P[name] = function (...a) { f.call(this, a); return plain.apply(this, a); }; };
    const bound = gl => gl.getParameter(gl.TEXTURE_BINDING_2D);
    wrap("texImage2D", function (a) {
      if (a[0] !== this.TEXTURE_2D) return;
      const t = bound(this);
      if (t && a[1] === 0 && a.length > 6) sizes.set(t, [a[3], a[4], a[2], a[6], a[7]]);
      changed(t);
    });
    for (const n of ["texSubImage2D", "copyTexImage2D", "copyTexSubImage2D", "compressedTexImage2D", "compressedTexSubImage2D", "generateMipmap"]) wrap(n, function () { changed(bound(this)); });
    for (const n of ["texParameteri", "texParameterf"]) wrap(n, function () { const t = bound(this); if (t) looksOf.delete(t); });
    wrap("bindFramebuffer", function (a) { target = a[1] && drawnBy.get(a[1]) || null; changed(target); });
    wrap("framebufferTexture2D", function (a) {
      const f = this.getParameter(this.FRAMEBUFFER_BINDING);
      if (!f || a[1] !== this.COLOR_ATTACHMENT0) return;
      drawnBy.set(f, a[3]);
      target = a[3];
      changed(target);
    });
  }
  const SWITCHES = ["BLEND", "SCISSOR_TEST", "DEPTH_TEST", "CULL_FACE", "STENCIL_TEST"];
  const LOOKS = ["TEXTURE_MIN_FILTER", "TEXTURE_MAG_FILTER", "TEXTURE_WRAP_S", "TEXTURE_WRAP_T"];
  function readPictures() {
    ownWork = true;
    try { return readThem(); } finally { ownWork = false; changed(target); }
  }
  function readThem() {
    const gl = GLctx, was = gl.getParameter(gl.FRAMEBUFFER_BINDING), tex = gl.getParameter(gl.TEXTURE_BINDING_2D), pack = gl.getParameter(gl.PACK_ALIGNMENT);
    const head = {
      counter: GL.counter, tex: [], fbo: [], bound: [GL.textures.indexOf(tex), was ? GL.framebuffers.indexOf(was) : 0, GL.programs.indexOf(gl.getParameter(gl.CURRENT_PROGRAM))],
      view: [...gl.getParameter(gl.VIEWPORT)], cut: [...gl.getParameter(gl.SCISSOR_BOX)], on: SWITCHES.map(k => gl.isEnabled(gl[k])),
      mix: ["BLEND_SRC_RGB", "BLEND_DST_RGB", "BLEND_SRC_ALPHA", "BLEND_DST_ALPHA"].map(k => gl.getParameter(gl[k])),
      mixBy: ["BLEND_EQUATION_RGB", "BLEND_EQUATION_ALPHA"].map(k => gl.getParameter(gl[k])),
    };
    const have = GL.textures.flatMap((t, id) => t && sizes.has(t) ? [[id, t, sizes.get(t)]] : []);
    const f = gl.createFramebuffer(), parts = [], vers = {};
    let size = 0, read = 0;
    GL.framebuffers.forEach((b, id) => {
      if (!b) return;
      if (drawnBy.has(b)) { const t = drawnBy.get(b); head.fbo.push([id, t ? GL.textures.indexOf(t) : 0]); return; }
      gl.bindFramebuffer(gl.FRAMEBUFFER, b);
      const what = k => gl.getFramebufferAttachmentParameter(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl[k]);
      head.fbo.push([id, what("FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE") === gl.TEXTURE ? GL.textures.indexOf(what("FRAMEBUFFER_ATTACHMENT_OBJECT_NAME")) : 0]);
    });
    gl.pixelStorei(gl.PACK_ALIGNMENT, 4);
    gl.bindFramebuffer(gl.FRAMEBUFFER, f);
    for (const [id, t, z] of have) {
      const n = z[0] * z[1] * 4;
      let k = known.get(t), looks = looksOf.get(t);
      if (!k || !k.ver || k.bytes.length !== n || !looks) gl.bindTexture(gl.TEXTURE_2D, t);
      if (!looks) looksOf.set(t, looks = LOOKS.map(k => gl.getTexParameter(gl.TEXTURE_2D, gl[k])));
      if (!k || !k.ver || k.bytes.length !== n) {
        const bytes = k && k.bytes.length === n ? k.bytes : new Uint8Array(n);
        gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t, 0);
        if (n) gl.readPixels(0, 0, z[0], z[1], gl.RGBA, gl.UNSIGNED_BYTE, bytes);
        known.set(t, k = { ver: ++contents, bytes });
        read++;
      }
      head.tex.push([id, ...z, ...looks]);
      parts.push(k.bytes);
      vers[id] = k.ver;
      size += n;
    }
    gl.deleteFramebuffer(f);
    gl.pixelStorei(gl.PACK_ALIGNMENT, pack);
    gl.bindFramebuffer(gl.FRAMEBUFFER, was);
    gl.bindTexture(gl.TEXTURE_2D, tex);
    return { head, parts, vers, size, read };
  }
  /** Only those that differ from what the chip has. */
  function writePictures(...a) {
    ownWork = true;
    try { return writeThem(...a); } finally { ownWork = false; changed(target); }
  }
  function writeThem(head, data, canvas, state) {
    const vers = state.vers ||= {};
    let sent = 0;
    const gl = GLctx, ways = [gl.UNPACK_ALIGNMENT, gl.UNPACK_FLIP_Y_WEBGL, gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL], had = ways.map(k => gl.getParameter(k));
    [4, false, false].forEach((v, i) => gl.pixelStorei(ways[i], v));
    const own = (list, id, make) => {
      while (list.length < id) list.push(null);
      if (!list[id]) { list[id] = gl[make](); list[id].name = id; }
      return list[id];
    };
    const kept = new Set(head.tex.map(t => t[0])), frames = new Set(head.fbo.map(f => f[0]));
    GL.framebuffers.forEach((f, id) => { if (f && !frames.has(id)) { gl.deleteFramebuffer(f); GL.framebuffers[id] = null; } });
    GL.textures.forEach((t, id) => { if (t && !kept.has(id)) { gl.deleteTexture(t); GL.textures[id] = null; } });
    let at = 0;
    for (const [id, w, h, inside, format, type, ...looks] of head.tex) {
      const t = own(GL.textures, id, "createTexture"), k = known.get(t), had = looksOf.get(t), n = w * h * 4;
      const same = k && k.ver && k.ver === vers[id] && k.bytes.length === n, sameLooks = had && had.every((v, i) => v === looks[i]);
      if (!same || !sameLooks) gl.bindTexture(gl.TEXTURE_2D, t);
      if (!same) {
        const bytes = data.slice(at, at + n);
        gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, w, h, 0, gl.RGBA, gl.UNSIGNED_BYTE, bytes);
        known.set(t, { ver: vers[id] ||= ++contents, bytes });
        sent++;
      }
      if (!sameLooks) {
        LOOKS.forEach((k, i) => gl.texParameteri(gl.TEXTURE_2D, gl[k], looks[i]));
        looksOf.set(t, looks);
      }
      at += n;
    }
    for (const [id, t] of head.fbo) {
      gl.bindFramebuffer(gl.FRAMEBUFFER, own(GL.framebuffers, id, "createFramebuffer"));
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, t ? GL.textures[t] : null, 0);
    }
    GL.counter = head.counter;
    const c = gl.canvas;
    if (canvas && (c.width !== canvas[0] || c.height !== canvas[1])) {
      [c.width, c.height] = canvas;
      nativeTimeout(() => window.dispatchEvent(new Event("resize")), 500);
    }
    had.forEach((v, i) => gl.pixelStorei(ways[i], v));
    gl.bindTexture(gl.TEXTURE_2D, GL.textures[head.bound[0]] || null);
    gl.bindFramebuffer(gl.FRAMEBUFFER, GL.framebuffers[head.bound[1]] || null);
    if (GL.programs[head.bound[2]]) gl.useProgram(GL.programs[head.bound[2]]);
    gl.viewport(...head.view);
    gl.scissor(...head.cut);
    SWITCHES.forEach((k, i) => gl[head.on[i] ? "enable" : "disable"](gl[k]));
    gl.blendFuncSeparate(...head.mix);
    gl.blendEquationSeparate(...head.mixBy);
    return sent;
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
  // Kept in the app's own storage, by quest and slot, with the engine they fit.
  let store, engineId = "", questName = "";
  const states = () => store ||= new Promise((yes, no) => {
    const q = indexedDB.open("questpad-states", 1);
    q.onupgradeneeded = () => q.result.createObjectStore("states");
    q.onsuccess = () => yes(q.result);
    q.onerror = () => no(new Error("The phone's storage can't be used."));
  });
  const inStates = async (mode, job) => {
    const t = (await states()).transaction("states", mode), q = job(t.objectStore("states"));
    return new Promise((yes, no) => {
      t.oncomplete = () => yes(q.result);
      t.onerror = t.onabort = () => no(new Error(/quota/i.test(String(t.error)) ? "The phone is out of space." : "The phone's storage can't be used."));
    });
  };
  // Others press them small and unpack them, several at once, while the game goes on.
  const PARTS = 4, hands = [], jobs = new Map();
  let jobNo = 0;
  const HAND = "(" + function () {
    self.onmessage = async ({ data: { id, buf, from, to, blob } }) => {
      try {
        if (blob) {
          const way = blob.stream().pipeThrough(new DecompressionStream("gzip")).getReader(), out = new Uint8Array(buf);
          for (let r; !(r = await way.read()).done; from += r.value.length) out.set(r.value, from);
          self.postMessage({ id, error: from === to ? "" : "This state is damaged." });
        } else {
          const press = new CompressionStream("gzip"), all = new Response(press.readable).blob(), way = press.writable.getWriter();
          for (; from < to; from += 1 << 20) await way.write(new Uint8Array(buf, from, Math.min(1 << 20, to - from)).slice());
          await way.close();
          self.postMessage({ id, blob: await all });
        }
      } catch (e) { self.postMessage({ id, error: String(e) }); }
    };
  } + ")();";
  function hand(n, job) {
    if (!hands[n]) {
      hands[n] = new Worker(URL.createObjectURL(new Blob([HAND], { type: "text/javascript" })));
      hands[n].onmessage = ({ data: m }) => { const [yes, no] = jobs.get(m.id); jobs.delete(m.id); m.error ? no(new Error(m.error)) : yes(m.blob); };
    }
    return new Promise((yes, no) => { jobs.set(++jobNo, [yes, no]); hands[n].postMessage({ id: jobNo, ...job }); });
  }
  /** Those at hand: slot: { state, at, used, kept (in the phone's storage too) }. The last ones used, and any not kept yet. */
  const near = new Map(), NEAR = 2;
  let fresh = null; // { of, state }: taken as the menu opened, for whichever slot gets chosen
  let line = Promise.resolve(), keeping = Promise.resolve(), waiting = 0;
  const inLine = f => line = line.then(f, f);
  function hold(slot, x) {
    near.set(slot, x);
    x.used = realNow();
    letGo();
  }
  function letGo() {
    const old = [...near].filter(([, x]) => x.kept).sort((a, b) => b[1].used - a[1].used).slice(NEAR);
    for (const [slot] of old) near.delete(slot);
  }
  async function keep(slot, x) {
    if (near.get(slot) !== x) return; // another took its place meanwhile
    const t0 = realNow(), { head, data } = x.state, cuts = Array.from({ length: PARTS + 1 }, (_, i) => Math.floor(data.length * i / PARTS));
    try {
      const packs = await Promise.all(cuts.slice(1).map((to, i) => hand(i, { buf: data.buffer, from: cuts[i], to })));
      await inStates("readwrite", o => o.put({ head, packs, cuts, engine: engineId, at: x.at }, [questName, slot]));
      console.log("questpad: state kept, " + (packs.reduce((n, b) => n + b.size, 0) / 1e6).toFixed(1) + " MB, " + (realNow() - t0 | 0) + " ms behind the game");
      x.kept = true;
      letGo();
      tell({ t: "kept", slot });
    } catch (e) {
      console.warn("questpad: state not kept: " + e);
      if (near.get(slot) === x) near.delete(slot);
      tell({ t: "state", op: "save", slot, error: String(e.message || e) });
      await sayStates().catch(() => {});
    }
  }
  async function fetchState(slot) {
    if (near.has(slot)) return near.get(slot);
    const t0 = realNow(), st = await inStates("readonly", o => o.get([questName, slot]));
    if (!st) throw new Error("There is nothing in this slot.");
    if (st.engine !== engineId) throw new Error("The game engine was updated since, and old states don't fit it. Use the game's own save.");
    const size = st.head.pages.length * PAGE + st.head.pics.tex.reduce((n, t) => n + t[1] * t[2] * 4, 0);
    const data = new Uint8Array(new SharedArrayBuffer(size)), packs = st.packs || [st.pack], cuts = st.cuts || [0, size];
    await Promise.all(packs.map((blob, i) => hand(i, { buf: data.buffer, from: cuts[i], to: cuts[i + 1], blob })));
    const x = { state: { head: st.head, data }, at: st.at, kept: true };
    hold(slot, x);
    console.log("questpad: state " + slot + " at hand, " + (realNow() - t0 | 0) + " ms");
    return x;
  }
  let listed = [];
  async function sayStates() {
    const all = [];
    for (let slot = 1; slot <= 5; slot++) {
      const x = near.get(slot), st = x ? { at: x.at, engine: engineId } : await inStates("readonly", o => o.get([questName, slot]));
      if (st) all.push({ slot, at: st.at, fits: st.engine === engineId });
    }
    tell({ t: "states", all: listed = all });
  }
  /** A menu has opened: do now what its tap would have to wait for. */
  async function getReady(save) {
    try {
      if (save) {
        if (waiting || fresh && fresh.of === pauses) return;
        const state = await takeState();
        if (paused) fresh = { of: pauses, state };
      } else {
        for (const { slot } of listed.filter(x => x.fits).sort((a, b) => b.at - a.at).slice(0, NEAR)) {
          if (waiting) return;
          const { state } = await fetchState(slot);
          if (state.head.crew !== crew) await readyWorkers(state.head.threads.length);
        }
      }
    } catch (e) { console.log("questpad: not ready ahead: " + e); }
  }
  async function stateOp(m) {
    if (m.op === "ready") return inLine(() => getReady(m.save));
    const t0 = realNow();
    waiting++;
    return inLine(async () => {
      waiting--;
      try {
        if (m.op === "save") {
          const state = paused && fresh && fresh.of === pauses ? fresh.state : await takeState(), x = { state, at: Date.now(), kept: false };
          hold(m.slot, x);
          keeping = keeping.then(() => keep(m.slot, x));
        } else {
          const x = await fetchState(m.slot);
          x.used = realNow();
          fresh = null;
          // With threads begun anew it is taken once more, on the spot: next time these can stay.
          goingIn = true;
          try {
            if (!paused) throw new Error("The game went on. Try again.");
            if (!await putState(x.state)) x.state = await takeState();
          } finally {
            goingIn = false;
            if (goOn) nativeTimeout(() => goOn && goOn(), 0);
          }
        }
        console.log("questpad: state " + m.op + " " + m.slot + " took " + (realNow() - t0 | 0) + " ms");
        tell({ t: "state", op: m.op, slot: m.slot });
      } catch (e) {
        console.warn("questpad: state " + m.op + ": " + e);
        tell({ t: "state", op: m.op, slot: m.slot, error: /^Error: start/.test(String(e)) ? "The engine started a little differently this time. Close the quest, open it again and try once more." : String(e.message || e) });
      }
      await sayStates().catch(() => {});
    });
  }

  // ---- for a recording: the game's sound as the game makes it, and the picture's place
  let listening = false;
  // The engine has two outputs, its own sounds and its music's, which only the speaker brings
  // together: here each has a line, and what every line in use has is added up.
  const lines = new Map(); // node: { l, r, n (frames waiting), seen (the game's time) }
  /** One buffer of an output, made from "at" on: nothing is made while the game is paused, so nothing of a pause is in it. */
  function heard(e, at) {
    const b = e.outputBuffer, now = gameTime(), rate = b.sampleRate;
    let me = lines.get(e.target);
    if (!me) {
      lines.set(e.target, me = { l: new Float32Array(rate | 0), r: new Float32Array(rate | 0), n: 0, seen: now });
      console.log("questpad: listening to output " + lines.size + ", " + rate + " Hz, " + b.length + " frames");
    }
    if (me.n + b.length > me.l.length) me.n = 0;
    at -= me.n * 1000 / rate;
    me.l.set(b.getChannelData(0), me.n);
    me.r.set(b.getChannelData(b.numberOfChannels > 1 ? 1 : 0), me.n);
    me.n += b.length;
    me.seen = now;
    let k = me.n;
    for (const [node, o] of lines) {
      if (now - o.seen > 300) lines.delete(node); // it has ended
      else k = Math.min(k, o.n);
    }
    if (!k) return;
    const pcm = new Int16Array(k * 2);
    for (let i = 0; i < k; i++) {
      let l = 0, r = 0;
      for (const o of lines.values()) { l += o.l[i]; r += o.r[i]; }
      pcm[i * 2] = Math.max(-1, Math.min(1, l)) * 32767;
      pcm[i * 2 + 1] = Math.max(-1, Math.min(1, r)) * 32767;
    }
    for (const o of lines.values()) {
      o.l.copyWithin(0, k, o.n);
      o.r.copyWithin(0, k, o.n);
      o.n -= k;
    }
    const bytes = new Uint8Array(pcm.buffer);
    let t = "";
    for (let i = 0; i < bytes.length; i += 4096) t += String.fromCharCode.apply(null, bytes.subarray(i, i + 4096));
    tell({ t: "pcm", rate, at, sent: realNow(), data: btoa(t) });
  }
  let rectSaid = "";
  function sendRect() {
    const r = document.getElementById("canvas")?.getBoundingClientRect(), d = devicePixelRatio;
    if (!r) return;
    const m = { t: "rect", x: r.left * d, y: r.top * d, w: r.width * d, h: r.height * d }, now = JSON.stringify(m);
    if (now !== rectSaid && r.width && r.height) tell(m);
    rectSaid = now;
  }
  plainInterval(sendRect, 1000);
  window.addEventListener("resize", () => nativeTimeout(sendRect, 400));

  // ---- does the quest let you walk diagonally? Its file says (rule 81, "LTTPWALK").
  function diagonals(file) {
    const seeds = [0x4C358938, 0x91B2A2D1, 0x4A7C1B87, 0xF93941E6, 0xFD095E94];
    const P = [0x62E9, 0x7D14, 0x1A82, 0x02BB, 0xE09C], Q = [0x3619, 0xA26B, 0xF03C, 0x7B12, 0x4E8F];
    const key = [108, 111, 110, 103, 116, 97, 110], s16 = v => v << 16 >> 16;
    if (String.fromCharCode(...file.subarray(0, 24)) !== "Zelda Classic Quest File") return null;
    const coded = file.subarray(28, 28 + 60000);
    for (let m = 0; m < 5; m++) {
      let seed = (file[24] << 24 | file[25] << 16 | file[26] << 8 | file[27]) ^ seeds[m] | 0, r = 0;
      const b = new Uint8Array(coded.length);
      for (let i = 0; i < coded.length; i++) {
        let c = coded[i];
        if (i & 1) c = c - r & 255;
        else {
          let bx = s16(seed >> 8), cx = s16((seed & 255) << 8);
          const al = seed >> 31 & 1 ? 1 : 0, d = bx < 0 ? 1 : 0;
          bx = s16(bx << 1 | (al ? -1 : 0)); cx = s16(cx << 1 | (d ? -1 : 0));
          cx = s16(cx + (seed & 0xffff)); bx = s16(bx + (seed >> 16) + (al ? -1 : 0));
          cx = s16(cx + P[m]); bx = s16(bx + Q[m] + (d ? -1 : 0));
          seed = (bx << 16) + cx | 0; r = bx & 255; c ^= r;
        }
        b[i] = c ^ key[i % 7];
      }
      const out = new Uint8Array(200000); let n = 4078;
      for (let p = 4; p < b.length - 20 && n < out.length - 200;) {
        const fl = b[p++];
        for (let k = 0; k < 8 && p < b.length - 2; k++) {
          if (fl >> k & 1) { out[n++] = b[p++]; continue; }
          const at = b[p] | (b[p + 1] & 0xf0) << 4, len = (b[p + 1] & 15) + 3, back = (n - at & 4095) || 4096;
          p += 2;
          for (let j = 0; j < len; j++, n++) out[n] = out[n - back];
        }
      }
      const text = i => String.fromCharCode(out[i], out[i + 1], out[i + 2], out[i + 3]);
      let head = 4078;
      while (head < 4300 && text(head) !== "HDR ") head++;
      if (head === 4300) continue;
      for (let i = head; i < n - 60; i++) {
        if (text(i) !== "RULE") continue;
        const version = out[i + 4] | out[i + 5] << 8, size = out[i + 8] | out[i + 9] << 8 | out[i + 10] << 16;
        if (version > 200 || size < 10 || size > 400) continue;
        const bit = q => out[i + 12 + (version > 16 ? 4 : 0) + (q >> 3)] >> (q & 7) & 1;
        return !!(bit(81) || size >= 100 && (bit(200) || bit(406)));
      }
    }
    return null;
  }
  function sayWays(bytes) {
    let d = null;
    try { d = diagonals(bytes); } catch (e) { console.warn("questpad: rules: " + e); }
    console.log("questpad: diagonal walking " + d);
    if (d !== null) tell({ t: "ways", ways: d ? 8 : 4 });
  }
  // ---- downloaded quests: the app has their files, and the site's entry for each as it was then.
  const SITE_FILES = "https://data.zquestclassic.com/", asked = new Map();
  let asks = 0;
  /** The bytes, or null: the app hasn't got it. */
  const appFile = path => quest.then(() => new Promise(done => {
    const id = ++asks, end = v => { asked.delete(id); done(v); }, one = { parts: [], end };
    asked.set(id, one);
    one.late = nativeTimeout(() => { console.warn("questpad: no answer for " + path); end(null); }, 10000);
    tell({ t: "file", id, path });
  }));
  function appGives(m) {
    const one = asked.get(m.id);
    if (!one) return;
    clearTimeout(one.late);
    if (m.data !== undefined) { one.parts.push(Uint8Array.from(atob(m.data), c => c.charCodeAt(0))); return; }
    one.end(m.found ? new Blob(one.parts) : null);
  }
  async function fromDownload(path, online) {
    if (path === "manifest.json") {
      const b = await appFile("kept"), own = b ? JSON.parse(await b.text()) : {};
      if (!Object.keys(own).length) return null;
      let all = {};
      try { const r = await online(); if (r.ok) all = await r.json(); } catch { console.log("questpad: only the downloaded quests"); }
      return new Response(JSON.stringify({ ...all, ...own }), { headers: { "Content-Type": "application/json" } });
    }
    if (!path.startsWith("quests/")) return null;
    path = path.replace(/\.qst\.gz$/, ".qst");
    const b = await appFile(path);
    if (!b) return null;
    console.log("questpad: from the download, " + path + ", " + b.size);
    return new Response(b, { headers: { "Content-Type": "application/octet-stream", "Content-Length": b.size } });
  }
  const plainFetch = window.fetch;
  window.fetch = async function (...a) {
    let u = String(a[0]?.url || a[0]);
    try { u = decodeURI(u); } catch { /* a % of its own */ }
    const kept = u.startsWith(SITE_FILES) ? await fromDownload(u.slice(SITE_FILES.length), () => plainFetch.apply(this, a)) : null;
    const r = kept || await plainFetch.apply(this, a);
    if (/\.qst(\?|$)/i.test(u) && r.ok) r.clone().arrayBuffer().then(b => sayWays(new Uint8Array(b))).catch(() => {});
    return r;
  };
  if (window.__questpadTest) Object.assign(window, { questpadLab: { known, sizes, own: f => { ownWork = true; try { return f(); } finally { ownWork = false; } }, near, takeState, putState, pause: on => pause(on), stateOp, diagonals, listen: on => { listening = on; }, sounds: () => sounds } });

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
    tell({ t: "offline" });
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
    engineId = id || localStorage.getItem("questpad-engine") || "";
    if (id) localStorage.setItem("questpad-engine", id);
    questName = (await quest)?.name || questOf(way.get("open") || "") || "web";
    navigator.storage?.persist?.().catch(() => {});
    sayStates().catch(e => console.warn("questpad: states: " + e));
    setTimeout(() => keepForOffline().catch(e => console.warn("questpad: " + e)), 15000);
  }
  const KEYS = {
    KeyZ: ["z", 90], KeyX: ["x", 88], KeyQ: ["q", 81], KeyW: ["w", 87], KeyA: ["a", 65], KeyS: ["s", 83],
    KeyD: ["d", 68], KeyC: ["c", 67], Enter: ["Enter", 13], Space: [" ", 32], Escape: ["Escape", 27],
    Backquote: ["`", 192], ArrowLeft: ["ArrowLeft", 37], ArrowUp: ["ArrowUp", 38],
    ArrowRight: ["ArrowRight", 39], ArrowDown: ["ArrowDown", 40], F6: ["F6", 117],
  };
  function press(code, down) {
    const [key, keyCode] = KEYS[code];
    document.dispatchEvent(new KeyboardEvent(down ? "keydown" : "keyup", { bubbles: true, cancelable: true, code, key, keyCode, which: keyCode }));
  }

  // Select and Up in the inventory, in whichever order: to the screen with Continue and Save, in every quest.
  // The engine's key for that is F6; it asks whether to end the game, and gets its Yes.
  const INVENTORY = 1869016, SHUT = -224; // how far the inventory is out: -224 while shut, then up to 0
  const held2 = new Set(), quiet = new Set(); // what the player holds; what the game isn't told of until let go
  let wasShut = false, guess = false, ending = false;
  /** 2: open. 1: it may be, by the START presses: another build of the engine keeps it elsewhere. 0: no. */
  function inventory() {
    const v = new Int32Array(Module.wasmMemory.buffer)[INVENTORY >> 2];
    if (v === SHUT) wasShut = true;
    return wasShut ? (v > SHUT && v <= 0 ? 2 : 0) : guess ? 1 : 0;
  }
  // Hero.subscr_speed: how many times 3 pixels the inventory slides each frame. Quests may choose 1 to 85; from 59 on it is one frame.
  const SLIDES = 18143512, AT_ONCE = 60;
  let slides = 1; // the quest's own
  let instant = true; // what the player wants
  function setSlides(instant) {
    if (!window.Module?.wasmMemory) return;
    inventory();
    const w = new Int32Array(Module.wasmMemory.buffer), v = w[SLIDES >> 2];
    if (!wasShut || !(v >= 1 && v <= 85)) return; // another build of the engine, or no game yet
    if (v !== AT_ONCE) slides = v;
    w[SLIDES >> 2] = instant ? AT_ONCE : slides;
  }
  function playerKey(code, down) {
    if (down) setSlides(instant);
    if (down) tapped = onB = -1;
    if (down) held2.add(code); else held2.delete(code);
    if (!down && quiet.delete(code) || down && (quiet.has(code) || ending)) return;
    const open = inventory();
    if (down && code === "Enter") guess = !guess;
    press(code, down);
    if (!down || !open || !(code === "Space" || code === "ArrowUp") || !held2.has("Space") || !held2.has("ArrowUp")) return;
    ending = true;
    for (const c of held2) { press(c, false); quiet.add(c); } // Up would go on to No
    const steps = [[100, "F6", true], [120, "F6", false]];
    if (open === 2) steps.push([500, "Enter", true], [100, "Enter", false]);
    steps.push([100]);
    const step = () => {
      const [ms, c, d] = steps.shift();
      nativeTimeout(() => { if (c) press(c, d); if (steps.length) step(); else { ending = false; guess = false; } }, ms);
    };
    step();
    console.log("questpad: Select and Up in the inventory");
  }
  // The mouse, for the quests that use it: a finger moves it (x, y: to there, or that share of the picture to the left and up of it; dx, dy: that much further).
  const mouse = { x: 0.5, y: 0.5 }; // where on the game's picture, 0 to 1
  function moveMouse(m) {
    const c = window.Module?.canvas || document.querySelector("canvas");
    const r = c?.getBoundingClientRect();
    if (!r?.width || !r.height) return;
    const dpr = window.devicePixelRatio || 1, was = { ...mouse }, on = v => Math.min(0.999, Math.max(0, v));
    if ("x" in m) {
      mouse.x = on((m.x / dpr - r.left) / r.width - (m.left || 0));
      mouse.y = on((m.y / dpr - r.top) / r.height - (m.up || 0));
    } else {
      // Dragged: never off the room, where a tile of 16 drawn from the pointer on would be out of sight and the
      // finger wouldn't know where to fetch it. The room is 256 by 168 at (32, 64) of the picture's 320 by 240.
      mouse.x = Math.min(272 / 320, Math.max(32 / 320, mouse.x + m.dx / dpr / r.width));
      mouse.y = Math.min(216 / 240, Math.max(64 / 240, mouse.y + m.dy / dpr / r.height));
    }
    const to = {
      bubbles: true, cancelable: true, composed: true, view: window, button: 0,
      ...mouseAt(r), buttons: button ? 1 : 0,
      movementX: (mouse.x - was.x) * r.width, movementY: (mouse.y - was.y) * r.height,
    };
    c.dispatchEvent(new PointerEvent("pointermove", { ...to, button: -1, pointerId: 1, pointerType: "mouse", isPrimary: true }));
    c.dispatchEvent(new MouseEvent("mousemove", to));
  }
  const mouseAt = r => ({ clientX: r.left + mouse.x * r.width, clientY: r.top + mouse.y * r.height });
  // The left button. The engine looks once for each picture of the game's: a tap is held long enough to be seen,
  // and two are far enough apart.
  let button = false, buttonAt = 0;
  const wanted = [];
  function mouseButton(down) {
    if (down && window.Module?.wasmMemory && inventory() === 2) return; // there a touch picks an item
    if ((wanted.length ? wanted[wanted.length - 1] : button) === down) return;
    wanted.push(down);
    if (wanted.length === 1) nextButton();
  }
  function nextButton() {
    const c = window.Module?.canvas || document.querySelector("canvas"), early = buttonAt + 60 - performance.now();
    if (!c) return void (wanted.length = 0);
    if (early > 0) return void nativeTimeout(nextButton, early);
    button = wanted[0];
    buttonAt = performance.now();
    const to = { bubbles: true, cancelable: true, composed: true, view: window, button: 0, buttons: button ? 1 : 0, detail: 1, ...mouseAt(c.getBoundingClientRect()) };
    c.dispatchEvent(new PointerEvent(button ? "pointerdown" : "pointerup", { ...to, pointerId: 1, pointerType: "mouse", isPrimary: true }));
    c.dispatchEvent(new MouseEvent(button ? "mousedown" : "mouseup", to));
    wanted.shift();
    if (wanted.length) nextButton();
  }
  // The inventory by touch: the cursor goes to the item under the finger; what a button then does with it is the
  // quest's own affair. The engine's records (ZCSubscreen, SubscrPage, SubscrWidget) are the same in every quest.
  // Touched once more, the item goes on B, as if that had been pressed.
  let tapped = -1; // the item the last touch chose, till a button is pressed
  let onB = -1; // the one a touch put on B
  // game->bwpn: the item on B, as its place and the page. Pressing B on that one again could take it off.
  const isOnB = (pos, page) => new Uint16Array(Module.wasmMemory.buffer)[new Uint32Array(Module.wasmMemory.buffer)[2760548 >> 2] + 6906 >> 1] === (pos << 8 | page);
  let shown = 0; // where it keeps which inventory is the one in use
  function pageOf(p) {
    const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), ok = q => q > 4096 && q % 4 === 0 && q < b.byteLength - 256;
    if (!ok(p)) return null;
    const pages = w[p >> 2], n = (w[p + 4 >> 2] - pages) / 36;
    if (!ok(pages) || !(n >= 1 && n < 256) || n % 1 || u[p + 12] >= n || u[p + 13] > 3) return null;
    const page = pages + 36 * u[p + 12], from = w[page + 4 >> 2], many = (w[page + 8 >> 2] - from) / 4;
    if (!ok(from) || !(many >= 1 && many < 2000) || many % 1) return null;
    const items = Array.from(w.subarray(from >> 2, (from >> 2) + many));
    return items.every(ok) ? { cursor: page, items, kind: u[p + 13] } : null;
  }
  function shownPage() {
    const w = new Uint32Array(Module.wasmMemory.buffer), look = a => { const x = pageOf(w[a >> 2]); return x?.kind === 0 && pageOf(w[a + 4 >> 2])?.kind === 1 ? x : null; };
    const x = shown && look(shown);
    if (x) return x;
    // among the engine's own variables, below the stack: the inventory, and next to it the bar that is always there
    for (let a = 1024, end = stackSave(); a < end; a += 4) {
      const y = w[a >> 2] > 4096 && look(a);
      if (y) { shown = a; return y; }
    }
    return null;
  }
  function pick(m) {
    if (!window.Module?.wasmMemory || paused || !inventory()) return;
    const r = Module.canvas.getBoundingClientRect(), dpr = window.devicePixelRatio || 1, page = r.width && r.height && shownPage();
    if (!page) return;
    // the inventory is 256 wide and stands in the middle of the picture's 320 by 240
    const x = (m.x / dpr - r.left) / r.width * 320 - 32, y = (m.y / dpr - r.top) / r.height * 240 - 8;
    const b = Module.wasmMemory.buffer, u = new Uint8Array(b), i16 = new Int16Array(b), i32 = new Int32Array(b), w = new Uint32Array(b), seen = new Set(), at = u[page.cursor];
    let near = [], best = 13;
    for (const q of page.items) {
      const pos = i32[q + 152 >> 2];
      if (!(i32[q + 20 >> 2] & 1) || seen.has(pos) || pos < 0 || pos > 254) continue; // can't be chosen; the engine takes the first of a number
      seen.add(pos);
      if (!(u[q + 4] & 2)) continue; // not there while the inventory is out
      const far = Math.max(Math.abs(i16[q + 6 >> 1] + 8 - x), Math.abs(i16[q + 8 >> 1] + 8 - y));
      if (far < best) { best = far; near = []; }
      if (far === best && far < 13) near.push(pos);
    }
    if (!near.length) return;
    if (at === tapped && near.includes(at) && at !== onB) {
      onB = at;
      if (!isOnB(at, u[w[shown >> 2] + 12])) {
        press("KeyX", true);
        nativeTimeout(() => press("KeyX", false), 90);
      }
      console.log("questpad: item " + at + " on B");
      return;
    }
    const to = near[(near.indexOf(at) + 1) % near.length]; // two in one place: once the one is on B, the next touch gets the other
    if (to !== at) onB = -1;
    u[page.cursor] = tapped = to;
    console.log("questpad: item " + at + " to " + to + " of " + seen.size);
  }
  document.addEventListener("questpad", e => {
    const m = JSON.parse(e.detail);
    if (m.t === "touch") {
      ownTouch();
    } else if (m.t === "slides") {
      setSlides(instant = m.instant);
    } else if (m.t === "pick") {
      pick(m);
    } else if (m.t === "mouse") {
      if (!window.Module?.wasmMemory || inventory() !== 2) moveMouse(m);
    } else if (m.t === "button") {
      mouseButton(m.down);
    } else if (m.t === "pause") {
      pause(m.on);
    } else if (m.t === "key") {
      wakeSound();
      playerKey(m.code, m.down);
    } else if (m.t === "cheat") {
      // Below the stack is what stays in its place on every start: the engine's own variables.
      if (worker) worker.postMessage({ ...m, quest: questName + "|" + engineId, fixed: stackSave() - (1 << 20) });
      else tell({ t: "cheat", id: m.id, error: "The game hasn't started yet." });
    } else if (m.t === "state") {
      stateOp(m);
    } else if (m.t === "begin") { // from the menu: another save of this quest, or a new one
      const of = way.get("open") || "", site = /^[a-z]/.test(questOf(of)) ? "quests/" + questOf(of) : questOf(of);
      if (site) location.replace(location.pathname + (m.how === "new" ? "?open=" + encodeURIComponent(site) + "&new=1" : "?open=" + encodeURIComponent(site) + "&list=1"));
    } else if (m.t === "listen") {
      listening = m.on;
      lines.clear();
    } else if (m.t === "test") {
      new Function("page", m.code)({ gameTime, sound: f => { testSound = f; } });
    } else if (m.t === "file") {
      appGives(m);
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
  // ---- the game's own saves: the engine shows all quests' in one list. Here each quest has its
  // own: the others' files wait in a folder beside it, and come back when their quest is opened.
  // The address says how: "open" is the engine's own word (it goes on from the quest's one save, or begins
  // a new one); with "new" its saves are kept out of sight, so a new one is begun; with "list" the engine
  // isn't told of the quest, and shows them all.
  const way = new URLSearchParams(location.search);
  window.zcTestBeforeMain = () => { // the site waits for this right before it starts the engine
    const a = Module.arguments, drop = (w, n) => { const i = a.indexOf(w); if (i >= 0) a.splice(i, n); };
    drop("-new", 2); // the site passes on what it doesn't know
    drop("-list", 2);
    if (way.has("list")) drop("-web-open", 2);
  };
  /** The engine's own setting "Click to Freeze" is off: a click is the quest's, and doesn't stop the game for the engine's menu. */
  function noFreeze() {
    try {
      const f = "/local/zc.cfg", key = /^\s*clicktofreeze\s*=.*$/im;
      let t = "";
      try { t = FS.readFile(f, { encoding: "utf8" }); } catch { /* the first start */ }
      if (/^\s*clicktofreeze\s*=\s*0\s*$/im.test(t)) return;
      t = key.test(t) ? t.replace(key, "clicktofreeze = 0") : /^\[zeldadx\]\s*$/im.test(t) ? t.replace(/^\[zeldadx\]\s*$/im, "[zeldadx]\nclicktofreeze = 0") : t + "\n[zeldadx]\nclicktofreeze = 0\n";
      FS.writeFile(f, t);
      console.log("questpad: clicks don't stop the game");
    } catch (e) { console.log("questpad: the engine's settings", String(e)); }
  }
  const SAVES = "/local/saves", WAITING = "/local/questpad-saves";
  const questOf = path => (/\/questpad\/.+\.qst/i.exec(path) || [])[0] // a file of the player's
    || (/(?:^|\/)([a-z][a-z0-9]*\/[0-9]+)(?:\/|$)/.exec(path) || [])[1] // one of the site's: "purezc/618"
    || (/[^\0]+\.qst/i.exec(path) || [""])[0];
  // As in saves.js: a save file, unpacked, and where the quest's path stands in it. Before it is the part that
  // grows with every room seen, so a long game has it far from the start.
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
  /** Where the quest's path stands: its length, in two bytes, is before it. */
  function pathIn(d) {
    for (let e = 4; e <= d.length; e++) {
      if (d[e - 4] !== 46 || (d[e - 3] | 32) !== 113 || (d[e - 2] | 32) !== 115 || (d[e - 1] | 32) !== 116) continue;
      for (let s = e - 5; s >= 2 && e - s < 2048 && d[s] >= 32; s--) if ((d[s - 2] | d[s - 1] << 8) === e - s) return { from: s, to: e, path: new TextDecoder().decode(d.subarray(s, e)) };
      if ((d[e - 6] | d[e - 5] << 8) === 4) return { from: e - 4, to: e, path: ".qst" };
    }
    return null;
  }
  const looked = new Map(); // a save looked into already, by its place, until it is written anew
  /** The quest that a save is of. */
  function questOfSave(at) {
    const s = FS.stat(at), when = +s.mtime + " " + s.size, had = looked.get(at);
    if (had?.when === when) return had.of;
    const d = unpack(FS.readFile(at)), path = d && pathIn(d), of = path ? questOf(path.path) : "";
    if (!of) console.warn("questpad: whose save is " + at + "? " + (d ? d.length : "not packed"));
    looked.set(at, { when, of });
    return of;
  }
  async function ownSaves(mine) {
    const there = d => { try { return FS.isDir(FS.stat(d).mode); } catch { return false; } };
    /** A folder's saves, as the engine's own list orders them. */
    const names = d => {
      const all = FS.readdir(d).filter(n => /\.sav$/i.test(n)).sort();
      let order = [];
      try { order = FS.readFile(d + "/order.txt", { encoding: "utf8" }).split(/\r?\n/).filter(n => all.includes(n)); } catch { /* none yet */ }
      return [...new Set([...order, ...all])];
    };
    const list = (d, l) => FS.writeFile(d + "/order.txt", l.map(n => n + "\n").join(""));
    if (!there(SAVES)) FS.mkdirTree(SAVES);
    const here = names(SAVES), stay = [], away = new Map();
    if (here.length && !localStorage.getItem("questpad-saves-kept")) { // once: as they were before
      await inStates("readwrite", o => o.put({ at: Date.now(), files: here.map(n => [n, FS.readFile(SAVES + "/" + n)]) }, ["saves", "before"]));
      localStorage.setItem("questpad-saves-kept", "1");
    }
    for (const n of here) {
      const of = mine ? questOfSave(SAVES + "/" + n) : "";
      if (!of || of === mine && !way.has("new")) stay.push(n); // one that can't be told stays in sight, with every quest
      else away.set(of, [...(away.get(of) || []), n]);
    }
    const move = (from, to, l) => {
      const had = there(to) ? names(to) : (FS.mkdirTree(to), []);
      for (const n of l) {
        let as = n;
        for (let i = 2; had.includes(as); i++) as = n.replace(/\.sav$/i, "-" + i + ".sav");
        FS.writeFile(to + "/" + as, FS.readFile(from + "/" + n));
        FS.unlink(from + "/" + n);
        had.push(as);
      }
      return had;
    };
    for (const [of, l] of away) list(WAITING + "/" + encodeURIComponent(of), move(SAVES, WAITING + "/" + encodeURIComponent(of), l));
    let back = 0, all = stay;
    list(SAVES, all);
    for (const f of there(WAITING) ? FS.readdir(WAITING).filter(n => n[0] !== ".") : []) {
      if (mine && (decodeURIComponent(f) !== mine || way.has("new"))) continue;
      const l = names(WAITING + "/" + f);
      if (!l.length) continue;
      back += l.length;
      list(SAVES, all = move(WAITING + "/" + f, SAVES, l));
      list(WAITING + "/" + f, []);
    }
    if (away.size || back) await new Promise((yes, no) => FS.syncfs(false, e => e ? no(e) : yes()));
    if (mine) {
      const own = () => (way.has("new") && there(WAITING + "/" + encodeURIComponent(mine)) ? names(WAITING + "/" + encodeURIComponent(mine)).length : 0)
        + names(SAVES).filter(n => questOfSave(SAVES + "/" + n) === mine).length;
      let said = -1;
      const say = () => { const n = own(); if (n !== said) tell({ t: "saves", count: said = n }); };
      say();
      plainInterval(() => { try { say(); } catch { /* one is being written */ } }, 5000);
      // With several the engine would begin a new one. The app asks for the list when it knows of them;
      // it doesn't the first time after an update, and by now the engine has been told: start over.
      if (said > 1 && way.has("open") && !way.has("new") && !way.has("list")) {
        location.replace(location.href + "&list=1");
        await new Promise(() => {});
      }
    }
    console.log("questpad: saves of " + (mine || "all quests") + ": " + all.length + ", put aside " + (here.length - stay.length) + ", brought back " + back);
  }
  // The page mounts its saves before it opens a quest: add the file right then.
  let zc;
  Object.defineProperty(window, "ZC", {
    configurable: true,
    get: () => zc,
    set(v) {
      const mount = v.configureMount;
      v.configureMount = async function (...a) {
        const r = await mount.apply(this, a);
        noFreeze();
        const q = await quest;
        if (q) {
          FS.mkdirTree("/questpad");
          FS.writeFile("/questpad/" + q.name, q.bytes);
          console.log("questpad: wrote " + q.name + " " + q.bytes.length);
          sayWays(q.bytes);
        }
        try { await ownSaves(q ? "/questpad/" + q.name : questOf(way.get("open") || "")); } catch (e) { console.warn("questpad: saves: " + e); }
        watchSpeakers();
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
