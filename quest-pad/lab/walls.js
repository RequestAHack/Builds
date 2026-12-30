// Where the engine keeps what each enemy is, and does the mark "touching it does nothing" hold?
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=" + online, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  for (let i = 0; i < 26; i++) { await g.key("KeyZ", 120); await wait(1000); } for (let i = 0; i < 5; i++) { await g.key("KeyZ", 120); await wait(700); await g.key("ArrowDown", 200); await wait(700); } await g.shot("field");
  // what is on B, by its place in the inventory
  await g.p.evaluate(() => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), at = w[(w[2760548 >> 2] + 272) >> 2]; for (const i of [54, 91, 133, 169]) u[at + (i >> 3)] |= 1 << (i & 7); });
  const slot = async n => { await g.p.evaluate(n => { const b = Module.wasmMemory.buffer, w = new Uint32Array(b), p = w[21612400 >> 2]; new Uint8Array(b)[w[p >> 2]] = n; }, n); await wait(300); await g.key("KeyX"); await wait(400);
    return g.p.evaluate(n => { const b = Module.wasmMemory.buffer, h = new Uint16Array(b), p = new Uint32Array(b)[2760548 >> 2], r = []; for (let o = 0; o < 20000; o += 2) if (h[p + o >> 1] === n << 8) r.push(o); return r; }, n); };
  await g.key("Enter"); await wait(3500); for (const n of [10, 20, 6, 10]) console.log("LAB B is", n, "at", (await slot(n)).join(" ")); await g.shot("on-b"); console.log("LAB the same once more", (await slot(10)).join(" ")); await g.shot("again"); await g.key("Enter"); await wait(3500);
  const r = await g.p.evaluate(() => {
    const b = Module.wasmMemory.buffer, u = new Uint8Array(b), h = new Int16Array(b), w = new Int32Array(b), top = stackSave(), out = [];
    // a wallmaster: flags 0 0, picture 128, 1 by 1, ..., 4 hits (8 in the engine's), kind 16; the fast one 159 records further
    for (let a = 1024; a < top; a += 4) { if (w[a >> 2] !== 128) continue; for (let q = 24; q < 44; q += 2) if (h[a + q >> 1] === 16 && h[a + q - 2 >> 1] === 4) out.push([a, q, Array.from(w.subarray((a >> 2) - 2, (a >> 2) + 16))]); }
    const pairs = []; for (const [a, q] of out) for (const [c] of []) pairs.push(a);
    const fast = []; for (const [a, q] of out) for (let s = 600; s < 4000; s += 4) { const c = a + 159 * s; if (c < top && w[c >> 2] === 128 && h[c + q >> 1] === 16 && h[c + q - 2 >> 1] === 8) fast.push([a, s, c, q, w[(c >> 2) - 2], w[(c >> 2) - 1]]); }
    return { top, out, fast };
  });
  console.log("LAB", JSON.stringify(r));
  const [a, s] = r.fast[0] || []; if (!a) { await g.b.close(); return; }
  const base = a - 48 * s; console.log("LAB table", base, "each", s, "wall master", a, "wall faster", a + 159 * s);
  const N = 72; // flags to item_set
  await g.p.evaluate(([base, s, N]) => {
    const u = new Uint8Array(Module.wasmMemory.buffer); window.labKeep = u.slice(base - 8, base - 8 + 400 * s);
    window.labAs = tile => { const from = base - 8 + 291 * s; const w = new Int32Array(Module.wasmMemory.buffer); w[(base + 291 * s) >> 2] = tile; for (let i = 20; i < 291; i++) u.copyWithin(base - 8 + i * s, from, from + N); };
    window.labBack = () => u.set(labKeep, base - 8);
    window.labLife = () => { const w = new Uint16Array(Module.wasmMemory.buffer), p = new Uint32Array(Module.wasmMemory.buffer)[2760548 >> 2] + 518; w[p >> 1] = w[p + 0 >> 1] && 128; };
  }, [base, s, N]);
  console.log("LAB ceiling master's", JSON.stringify(await g.p.evaluate(a => Array.from(new Int32Array(Module.wasmMemory.buffer).subarray((a >> 2) - 2, (a >> 2) + 16)), base + 291 * s)), "tile at", base + 291 * s);
  const walk = async (name, rounds) => { for (let i = 0; i < rounds; i++) { if (i % 3 === 0) await g.key("KeyZ", 120); await g.p.evaluate(() => labLife()); await g.key(["ArrowUp", "ArrowUp", "ArrowRight", "ArrowUp", "ArrowLeft", "ArrowDown"][i % 6], 1100); await wait(1800); await g.shot(name + "-" + i); } };
  const foes = () => g.p.evaluate(() => 0);
  await g.p.evaluate(() => labAs(128)); await walk("code", 12); for (let i = 0; i < 4; i++) { for (const k of ["ArrowUp", "ArrowRight", "ArrowDown", "ArrowLeft"]) { await g.key(k, 350); await g.key("KeyZ", 120); await g.key("KeyX", 120); await wait(300); } await g.shot("fight-" + i); }
  await g.p.evaluate(() => { labBack(); labAs(2586); }); await walk("as-it-is", 10);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
