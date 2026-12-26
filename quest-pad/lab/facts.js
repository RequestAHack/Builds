const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst"); await play(g);
  const r = await g.p.evaluate(async () => { const u = new Uint32Array(wasmMemory.buffer), out = [], w = (p, n) => [...u.slice(p >> 2, (p >> 2) + n)].join(" ");
    const T = Object.entries(PThread.pthreads).map(([p, x]) => [+p, ...x.questpadRuns]);
    for (const [p, f, a] of T) { out.push("T " + p + " fn " + f + " arg " + a + ": " + w(a, 16)); const seen = new Set([a]); for (let i = 0; i < 16; i++) { const q = u[(a >> 2) + i]; if (q > 29000000 && q < 80000000 && q % 4 === 0 && !seen.has(q) && q !== p) { seen.add(q); out.push("   +" + i * 4 + " -> " + q + ": " + w(q, 28)); } } }
    // which threads wake by themselves while the game stands still?
    questpadLab.pause(true); const zz = ms => { const e = _emscripten_get_now() + ms; return new Promise(r => { const c = new MessageChannel(); c.port1.onmessage = () => _emscripten_get_now() > e ? r() : c.port2.postMessage(0); c.port2.postMessage(0); }); };
    await zz(500); const hi = p => u[p + 48 >> 2], snap = p => u.slice((hi(p) - 32768) >> 2, hi(p) >> 2), n = {};
    let last = T.map(t => snap(t[0])); for (let i = 0; i < 100; i++) { await zz(10); T.forEach((t, k) => { const s = snap(t[0]); if (s.some((x, j) => x !== last[k][j])) n[t[0]] = (n[t[0]] || 0) + 1; last[k] = s; }); }
    out.push("moved while paused, of 100 looks: " + JSON.stringify(n)); return out; });
  for (const l of r) console.log("LAB", l);
  const names = await g.p.evaluate(() => { const o = []; const t = wasmTable; for (const i of new Set(window.__fns || [])) o.push(i); return o; });
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
