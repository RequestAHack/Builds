// Where two starts of the engine first part ways in memory, up to its seventh thread.
const { open } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  for (let n = 0; n < 4; n++) {
    if (n) { await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again(); }
    for (let i = 0; i < 160; i++) { await g.p.waitForTimeout(100); if (await g.p.evaluate(() => { try { return Object.keys(PThread.pthreads).length >= 7; } catch { return false; } }).catch(() => 0)) break; }
    await g.p.waitForTimeout(n ? 3000 : 3000);
    const r = await g.p.evaluate(async n => {
      const m = new Uint8Array(wasmMemory.buffer), t = Object.keys(PThread.pthreads).map(Number), from = 41772304, to = t[6] + 512, now = m.slice(from, to);
      const c = await caches.open("lab"), out = { t, runs: window.questpadRuns };
      const hex = (a, i) => { const s = Math.max(0, i - 160) & ~7; let o = ""; for (let k = s; k < s + 480; k += 32) { const b = [...a.subarray(k, k + 32)]; o += "\n" + (from + k) + " " + new Uint32Array(a.slice(k, k + 32).buffer).join(" ") + "  " + b.map(x => x > 31 && x < 127 ? String.fromCharCode(x) : ".").join(""); } return o; };
      if (n) {
        const old = new Uint8Array(await (await c.match("/lab/first")).arrayBuffer());
        const at = []; for (let i = 0; i < Math.min(old.length, now.length) && at.length < 400; i++) if (old[i] !== now[i]) { if (!at.length || i - at[at.length - 1] > 64) at.push(i); }
        out.at = at.slice(0, 60).map(i => i + from); out.n = at.length;
        out.show = at.slice(0, 5).map(i => "WAS" + hex(old, i) + "\nNOW" + hex(now, i));
      } else await c.put("/lab/first", new Response(now));
      return out;
    }, n);
    console.log("LAB", n, JSON.stringify(r.t), JSON.stringify(r.at), r.n);
    if (!n) for (const x of r.runs || []) console.log("LAB run", JSON.stringify(x));
    for (const s of r.show || []) for (const l of s.split("\n")) console.log("LAB", n, l);
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
