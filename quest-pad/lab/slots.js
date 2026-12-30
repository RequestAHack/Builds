// The inventory: where the engine keeps its slots, and does the cursor go to one written in?
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=" + online, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  await g.shot("play");
  console.log("LAB items", JSON.stringify(await g.p.evaluate(() => {
    const u = new Uint8Array(Module.wasmMemory.buffer), w = new Uint32Array(Module.wasmMemory.buffer), p = w[2760548 >> 2], at = w[(p + 272) >> 2];
    for (const i of [25, 54, 91, 97, 123, 131, 132, 133, 143, 158, 167, 169, 190, 10, 8, 24, 19, 26, 136, 138, 12, 88]) u[at + (i >> 3)] |= 1 << (i & 7);
    return at; })));
  const words = () => g.p.evaluate(() => { const top = stackSave(), w = new Int32Array(Module.wasmMemory.buffer), r = {}; for (let i = 256; i < top >> 2 && i < 3e6; i++) if (w[i] === -224 || w[i] === -56 || w[i] === -48 || w[i] === -64) r[i * 4] = w[i]; return r; });
  const shut = await words(); console.log("LAB -224 shut", JSON.stringify(Object.keys(shut).filter(k => shut[k] === -224)));
  const inv = () => g.p.evaluate(() => new Int32Array(Module.wasmMemory.buffer)[5268 >> 2]);
  await g.key("Enter"); await wait(3500); await g.shot("inventory");
  const op = await words(); console.log("LAB went", JSON.stringify(Object.keys(shut).filter(k => shut[k] === -224 && op[k] !== -224).map(k => [k, op[k]])));
  const found = await g.p.evaluate(() => {
    const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), s = new Int16Array(b), i32 = new Int32Array(b), top = Math.min(stackSave(), 12e6), end = b.byteLength, ok = p => p > 4096 && p % 4 === 0 && p < end - 256;
    window.labPage = p => { // a ZCSubscreen at p: its pages
      const a = w[p >> 2], e = w[p + 4 >> 2], n = (e - a) / 36; if (!ok(a) || !ok(e) || !(n >= 1 && n < 20) || n % 1 || u[p + 12] >= n) return null;
      const g = a + 36 * u[p + 12], c = w[g + 4 >> 2], d = w[g + 8 >> 2], k = (d - c) / 4; if (!ok(c) || !ok(d) || k < 3 || k > 600 || k % 1) return null;
      return { g, list: Array.from({ length: k }, (_, i) => w[(c >> 2) + i]) }; };
    const r = [];
    for (let i = 256; i < top >> 2; i++) { const p = w[i]; if (!ok(p)) continue; const x = labPage(p); if (x && x.list.every(q => ok(q) && w[q >> 2] < top && w[q >> 2] > 1024 && u[q + 4] < 16 && w[q + 20 >> 2] < 65536)) r.push([i * 4, p, u[p + 13], x.list.length, u[x.g], w[x.g + 32 >> 2]]); }
    return r; });
  if (!found.length) { console.log("LAB near", JSON.stringify(await g.p.evaluate(() => { const w = new Uint32Array(Module.wasmMemory.buffer), r = []; for (let a = 1869016 - 200; a < 1869016 + 200; a += 4) { const p = w[a >> 2]; if (p) r.push([a, p, ...(p > 3e6 && p < w.length * 4 - 200 && p % 4 === 0 ? [Array.from(w.subarray(p >> 2, (p >> 2) + 10)), w[p >> 2] > 3e6 && w[p >> 2] % 4 === 0 ? Array.from(w.subarray(w[p >> 2] >> 2, (w[p >> 2] >> 2) + 14)) : 0] : [])]); } return [stackSave(), r]; }))); }
  console.log("LAB pointers", JSON.stringify(found));
  for (const f of found.slice(0, 4)) {
    const t = await g.p.evaluate(p => { const x = labPage(p), b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), s = new Int16Array(b), i32 = new Int32Array(b);
      const set = q => w[q + 8 >> 2];
      return x.list.filter(q => w[q + 20 >> 2] & 1).map(q => [i32[q + 152 >> 2], s[q + 6 >> 1], s[q + 8 >> 1], s[q + 10 >> 1], s[q + 12 >> 1], u[q + 4], w[q + 16 >> 2], w[q + 20 >> 2], [0, 1, 2, 3, 4, 5, 6].map(k => set(q + 36 + 12 * k)).join(""), [156, 160, 164, 168].map(k => i32[q + k >> 2]).join("/"), w[q >> 2]].join(",")); }, f[1]);
    console.log("LAB slots of", f[0], t.length); for (let i = 0; i < t.length; i += 14) console.log("LAB  ", t.slice(i, i + 14).join(" | "));
  }
  const act = found.find(f => f[2] === 0) || found[0], cur = () => g.p.evaluate(p => new Uint8Array(Module.wasmMemory.buffer)[labPage(p).g], act[1]);
  console.log("LAB cursor", await cur()); await g.key("ArrowRight"); console.log("LAB right", await cur()); await g.shot("right"); await g.key("ArrowDown"); console.log("LAB down", await cur());
  for (const n of [3, 10, 20]) { await g.p.evaluate(([p, n]) => { new Uint8Array(Module.wasmMemory.buffer)[labPage(p).g] = n; }, [act[1], n]); await wait(500); console.log("LAB set", n, await cur()); await g.shot("set-" + n); }
  await g.key("KeyX"); await wait(300); await g.shot("B-pressed"); await g.key("Enter"); await wait(3000); await g.shot("shut");
  const af = await words(); console.log("LAB shut again", JSON.stringify(Object.keys(shut).filter(k => shut[k] === -224 && op[k] !== -224).map(k => [k, af[k]])));
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
