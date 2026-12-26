// Where Panoply keeps its experience (its script's Counter[28]), and which byte says Select is held.
const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=quests/purezc/618", "");
  await g.say({ t: "quest", name: "" });
  await play(g); await g.shot("a");
  for (let i = 0; i < 14; i++) { await g.key(i % 3 ? "KeyZ" : "Enter", 150); if (i % 4 === 3) await g.shot("in" + i); }
  await g.p.waitForTimeout(4000); await g.key("ArrowRight", 600); await g.p.waitForTimeout(1500); await g.shot("b");
  const find = () => g.p.evaluate(() => { const b = wasmMemory.buffer, w = new Uint16Array(b), u = new Uint32Array(b), out = [];
    for (let p = 0; p < w.length - 400; p++) if (w[p + 25] === 100 && w[p + 28] === 0 && w[p] >= 16 && w[p] <= 640 && w[p] % 4 === 0 && w[p + 22] < 9 && w[p + 29] < 9 && w[p + 30] < 9) out.push([p * 2, [...w.slice(p, p + 32)].join(" ")]);
    return { n: out.length, sp: stackSave(), first: out.slice(0, 40) }; });
  const r = await find(); console.log("LAB found", r.n, "stack", r.sp); for (const x of r.first) console.log("LAB at", x[0], ":", x[1]);
  // Select
  const snap = k => g.p.evaluate(k => { const m = new Uint8Array(wasmMemory.buffer, 0, 33000000); if (k === 0) { window.__c = new Uint8Array(m.length).fill(1); }
    const want = k & 1; for (let i = 0; i < m.length; i++) if (__c[i] && (want ? m[i] === 0 : m[i] !== 0)) __c[i] = 0; let n = 0; const l = []; for (let i = 0; i < m.length; i++) if (__c[i]) { n++; if (l.length < 60) l.push(i + "=" + m[i]); } return n + " " + (n < 400 ? l.join(" ") : ""); }, k);
  for (let k = 0; k < 14; k++) { await g.say({ t: "key", code: "Space", down: !!(k & 1) }); await g.p.waitForTimeout(300 + 37 * k); console.log("LAB select", k, await snap(k)); }
  await g.say({ t: "key", code: "Space", down: false }); await g.shot("select");
  for (const c of ["KeyZ", "Enter", "KeyX", "ArrowLeft"]) { await g.say({ t: "key", code: c, down: true }); await g.p.waitForTimeout(300); console.log("LAB with", c, await g.p.evaluate(() => { const m = new Uint8Array(wasmMemory.buffer), l = []; for (let i = 0; i < __c.length; i++) if (__c[i]) l.push(i + "=" + m[i]); return l.slice(0, 40).join(" "); })); await g.say({ t: "key", code: c, down: false }); await g.p.waitForTimeout(300); }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
