// States over new starts of the engine: saved in one, loaded in the next, and played on.
const { open, play } = require("./lab.js");
const online = process.env.ONLINE;
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=" + (online || "/questpad/t.qst"), "t.qst");
  await g.p.addInitScript(() => { window.__questpadSettle = +(localStorage.labSettle ?? 40); });
  await g.p.addInitScript(() => document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "state") labApp(m); }));
  const begin = async scramble => { await g.p.evaluate(x => { localStorage.labSettle = x; }, scramble ? 0 : 40); await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again(); if (online) await g.say({ t: "quest", name: "" }); };
  let last = null; await g.p.exposeFunction("labApp", x => { last = x; });
  if (process.env.FIRST) await g.p.evaluate(() => document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "state") labApp(m); }));
  const op = async (op, slot) => { const t = Date.now(); last = null; await g.say({ t: "pause", on: true }); await g.p.waitForTimeout(300); await g.say({ t: "state", op, slot });
    const wait = async ms => { const e = Date.now() + ms; while (!last && Date.now() < e) await g.p.waitForTimeout(50); return last || { error: "HUNG" }; };
    let r = await wait(40000), starts = 0;
    while (r.op === "again") { starts++; last = null; await g.p.waitForNavigation({ waitUntil: "domcontentloaded" }).catch(() => {}); await g.again(); if (online) await g.say({ t: "quest", name: "" }); r = await wait(90000); }
    console.log("LAB", op, slot, r.error || "ok", Date.now() - t + " ms, new starts for it " + starts); if (r.error === "HUNG") throw new Error("hung");
    await g.say({ t: "pause", on: false }); await g.p.waitForTimeout(900); return r; };
  await g.p.evaluate(() => 0);
  const watch = () => g.p.evaluate(() => { if (window.__watched) return; window.__watched = 1; let first = 0, said = 0, turn = 0; const f = performance.now; const c = new MessageChannel(); c.port1.onmessage = () => { turn++; requestIdleCallback(() => c.port2.postMessage(0)); }; c.port2.postMessage(0); let mine = -1;
    performance.now = () => { const t = f(); if (mine !== turn) { mine = turn; first = t; } else if (t - first > 4000 && said < 3) { said++; first = t; const u = new Uint32Array(wasmMemory.buffer), w = (p, n) => [...u.slice(p >> 2, (p >> 2) + n)].join(" ");
      console.log("LAB stuck " + new Error().stack.replace(/https:\S*?\/(zplayer\.\w+)/g, "$1").replace(/:wasm-function\S*/g, "").replace(/@zplayer\S*/g, "").replace(/\n/g, " < ").slice(0, 700));
      const m = +(stackSave()); console.log("LAB stuck main stack " + w(m, 60));
      for (const [p, x] of Object.entries(PThread.pthreads)) { const hi = u[+p + 48 >> 2]; let lo = hi - 8192; const own = u[x.questpadRuns[1] + 48 >> 2]; console.log("LAB stuck T " + p + " state " + u[own + 24 >> 2] + " mutex " + u[own + 16 >> 2] + ": " + w(own, 10) + " | top " + w(hi - 480, 120)); } } return t; }; });
  const loud = async () => { await g.p.evaluate(() => { window.__pcm = []; if (!window.__pcmOn) { window.__pcmOn = 1; document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "pcm") __pcm.push(m.data); }); } }); await g.say({ t: "listen", on: true }); await g.p.waitForTimeout(2500); await g.say({ t: "listen", on: false });
    return g.p.evaluate(() => { let n = 0, q = 0; for (const d of __pcm) { const x = new Int16Array(Uint8Array.from(atob(d), c => c.charCodeAt(0)).buffer); for (const v of x) { q += v * v; n++; } } return "chunks " + __pcm.length + ", " + (n ? (20 * Math.log10(Math.sqrt(q / n) / 32768 + 1e-9)).toFixed(1) + " dB" : "no sound") + ", " + Module.SDL2.audioContext.state; }); };
  const look = () => g.p.evaluate(() => { const c = document.getElementById("canvas"), o = document.createElement("canvas"); return { threads: Object.entries(PThread.pthreads).map(([p, w]) => p + ":" + (w.questpadRuns || [])[1]).join(" "), clock: _emscripten_get_now(), sounds: Module.SDL2?.audioContext?.state, rew: [Asyncify.currData && HEAP32[Asyncify.currData + 8 >> 2], Asyncify.callstackFuncToId.size, [...Asyncify.callstackFuncToId.keys()].map(f => f.name).join("/")], held: 0, streams: FS.streams.map((f, i) => f && i > 3 ? i + f.path : 0).filter(Boolean).join() }; });
  if (!process.env.FIRST) await begin(); await play(g); if (online) { await g.shot("a"); for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); await g.p.waitForTimeout(4000); await g.shot("b"); }
  console.log("LAB sound at first", await loud()); console.log("LAB first", JSON.stringify(await look()));
  await op("save", 1); await g.shot("saved");
  await g.key("ArrowRight", 1200); await g.shot("moved"); await op("save", 2);
  await op("load", 1); await g.shot("same-start");
  for (let n = 0; n < 5; n++) {
    await begin(n > 0 && n < 4); await g.p.waitForTimeout(n === 1 ? 6000 : 20000); if (n === 2) await play(g); await g.shot("new-start");
    await watch(); await op("load", 1); await g.shot("loaded"); console.log("LAB", n, JSON.stringify(await look()));
    await g.key("ArrowRight", 900); await g.shot("walks"); await g.p.waitForTimeout(4000); await op("load", 2); await g.shot("loaded-2");
    await g.p.mouse.move(300 + n, 200); await g.key("ArrowDown", 700); await g.shot("walks-2"); await op("save", 3); await op("load", 3); for (let q = 0; q < 12; q++) { await g.key(["ArrowLeft", "ArrowUp", "ArrowRight"][q % 3], 250); await op("load", 1 + q % 3); if (q % 4 === 3) { const c = () => g.p.locator('#canvas').screenshot({ type: 'png' }).then(b => b.toString('base64')); const a = await c(); await g.p.waitForTimeout(1300); if (a === await c()) throw new Error('stands still'); } } await g.key("ArrowLeft", 500); await g.shot("after-eight"); console.log("LAB sound", await loud()); if (0) console.log("x", await g.p.evaluate(() => new Promise(r => { let n = 0, e = 0; const c = Module.SDL2.audioContext, a = c.createScriptProcessor(1024, 2, 2); c.resume(); setTimeout(() => r(c.state + " callbacks " + (window.__cb || 0)), 1500); })));
    console.log("LAB  ", n, JSON.stringify(await look()));
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
