// Goes straight to a room (Continue there), to try a way through it and a cheat on what lives in it.
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=" + online, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  for (let i = 0; i < 26; i++) { await g.key("KeyZ", 120); await wait(1000); } for (let i = 0; i < 5; i++) { await g.key("KeyZ", 120); await wait(700); await g.key("ArrowDown", 200); await wait(700); } await g.shot("field");
  const found = await g.p.evaluate(() => {
    const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Int32Array(b), dv = new DataView(b), p = w[2760548 >> 2], top = stackSave(), r = { own: [], last: [] };
    for (let o = 930; o < 1300; o++) { const s = u[p + o]; if ((s === 0x6d || s === 0x5d) && [o + 1, o + 2].some(q => dv.getUint16(p + q, true) === 1)) r.own.push([o, s, u[p + o + 1], u[p + o + 2]]); }
    for (let a = 1024; a < top; a += 4) if (w[a >> 2] === 0x6d) for (const n of [-8, -4, 4, 8]) if (w[(a + n) >> 2] === 1) r.last.push([a, n]);
    r.around = Array.from(u.subarray(p + 935, p + 1000)).join(" "); return r; });
  console.log("LAB found", JSON.stringify(found).slice(0, 1500));
  const items = list => g.p.evaluate(list => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), at = w[(w[2760548 >> 2] + 272) >> 2]; for (const i of list) u[at + (i >> 3)] |= 1 << (i & 7); }, list);
  const onB = n => g.p.evaluate(n => { const b = Module.wasmMemory.buffer; new Int16Array(b)[(new Uint32Array(b)[2760548 >> 2] + 6922) >> 1] = n; }, n);
  const life = () => g.p.evaluate(() => { const b = Module.wasmMemory.buffer; new Uint16Array(b)[(new Uint32Array(b)[2760548 >> 2] + 518) >> 1] = 128; });
  const go = async (dmap, scr, name) => {
    await g.p.evaluate(([dmap, scr, f]) => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Int32Array(b), dv = new DataView(b), p = w[2760548 >> 2];
      for (const [o, , x] of f.own) { u[p + o] = scr; dv.setUint16(p + o + (x === 1 ? 1 : 2), dmap, true); }
      for (const [a, n] of f.last) { w[a >> 2] = scr; w[(a + n) >> 2] = dmap; } }, [dmap, scr, found]);
    await g.say({ t: "key", code: "F6", down: true }); await wait(100); await g.say({ t: "key", code: "F6", down: false }); await wait(1500); await g.shot(name + "-asks"); await g.key("KeyY", 100).catch(() => {}); await g.key("Enter", 120); await wait(3000); await g.shot(name + "-over"); await g.key("Enter", 120); await wait(6000); await life(); await g.shot(name); };
  // keys by the clock of the page itself: [when, key, how long]
  const run = async (name, keys, shots) => { await g.p.evaluate(keys => { for (const [t, code, ms] of keys) { setTimeout(() => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down: true }) })), t); setTimeout(() => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down: false }) })), t + ms); } }, keys); for (let i = 0; i < shots; i++) { await g.shot(name + "-" + i); await wait(60); } await wait(800); await g.shot(name + "-end"); };
  await items([89, 130]); await go(11, 0x35, "marui"); await onB(130); await g.key("KeyS", 150); await wait(1500); await onB(130); await wait(500); await g.shot("zelda");
  await g.key("ArrowRight", 350); await wait(500); await g.shot("ledge");
  await run("up", [[0, "ArrowUp", 200], [120, "KeyX", 100]], 10);
  for (const d of [250, 400]) { await go(11, 0x35, "again-" + d); await onB(130); await g.key("ArrowRight", 350); await wait(500);
    await run("up-right-" + d, [[0, "ArrowUp", 150], [100, "KeyX", 80], [100 + d, "ArrowRight", 120], [180 + d, "KeyX", 80], [600 + d, "ArrowRight", 700]], 14); await g.key("ArrowUp", 1200); await g.shot("climb-" + d); }
  // the real Wallmasters
  const T = 22805640, S = 848, code = on => g.p.evaluate(([T, S, on]) => { const w = new Int32Array(Module.wasmMemory.buffer); console.log("LAB flags were", w[(T + 48 * S - 8) >> 2], w[(T + 207 * S - 8) >> 2]); for (const i of [48, 207]) w[(T + i * S - 8) >> 2] = on ? 128 : 0; }, [T, S, on]);
  for (const on of [false, true]) { await code(on); const n = on ? "code" : "as-it-is"; await go(52, 0x20, n); for (let i = 0; i < 14; i++) { await life(); await g.key(["ArrowLeft", "ArrowDown", "ArrowLeft", "ArrowUp", "ArrowUp", "ArrowRight", "ArrowLeft"][i % 7], 700); await wait(900); await g.shot(n + "-" + i); } }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
