// Goes straight to a room (Continue there), to try a way through it and a cheat on what lives in it.
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=" + online, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  for (let i = 0; i < 26; i++) { await g.key("KeyZ", 120); await wait(1000); } for (let i = 0; i < 5; i++) { await g.key("KeyZ", 120); await wait(700); await g.key("ArrowDown", 200); await wait(700); } await g.shot("field");
  const own = await g.p.evaluate(() => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), p = new Uint32Array(b)[2760548 >> 2]; return Array.from(u.subarray(p + 1010, p + 1040)); });
  console.log("LAB from 1010", own.join(" ")); const at = 1010 + own.findIndex((v, i) => v === 0x6d && i % 2 === 0), found = { at, own: [at] };
  const items = list => g.p.evaluate(list => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), at = w[(w[2760548 >> 2] + 272) >> 2]; for (const i of list) u[at + (i >> 3)] |= 1 << (i & 7); }, list);
  const onB = n => g.p.evaluate(n => { const b = Module.wasmMemory.buffer; new Int16Array(b)[(new Uint32Array(b)[2760548 >> 2] + 6922) >> 1] = n; }, n);
  const life = () => g.p.evaluate(() => { const b = Module.wasmMemory.buffer; new Uint16Array(b)[(new Uint32Array(b)[2760548 >> 2] + 518) >> 1] = 128; });
  let quits = 0;
  const f6 = async () => { await g.p.evaluate(() => { for (const t of ["keydown", "keyup"]) setTimeout(() => document.dispatchEvent(new KeyboardEvent(t, { bubbles: true, cancelable: true, code: "F6", key: "F6", keyCode: 117, which: 117 })), t === "keyup" ? 120 : 0); }); await wait(1500); await g.key("Enter", 120); await wait(3000); };
  // Save and Quit, then the same game again: it starts where its record says
  const go = async (dmap, scr, name) => { await f6(); await g.key("ArrowDown", 100); await wait(300); 
    const put = () => g.p.evaluate(([dmap, scr, at]) => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), p = new Uint32Array(b)[2760548 >> 2]; u[p + at] = scr; u[p + at + 2] = dmap; u[p + at + 3] = 0; }, [dmap, scr, found.at]);
    await put(); await g.shot(name + "-over"); await g.key("Enter", 120); await wait(5000); await g.shot(name + "-title"); await g.key("Enter", 120); await wait(4000); await g.shot(name + "-files"); await g.key("Enter", 120); await wait(6000); await life(); await g.shot(name + "-there"); };
  const back = async () => { await f6(); await g.key("Enter", 120); await wait(5000); await life(); };
  // keys by the clock of the page itself: [when, key, how long]
  const run = async (name, keys, shots) => { await g.p.evaluate(keys => { for (const [t, code, ms] of keys) { setTimeout(() => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down: true }) })), t); setTimeout(() => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down: false }) })), t + ms); } }, keys); for (let i = 0; i < shots; i++) { await g.shot(name + "-" + i); await wait(60); } await wait(800); await g.shot(name + "-end"); };
  await items([89, 130]); await go(11, 0x35, "marui"); await onB(130); await g.key("KeyS", 150); await wait(1500); await onB(130); await wait(500); await g.shot("zelda");
  await g.key("ArrowRight", 350); await wait(500); await g.shot("ledge");
  await run("up", [[0, "ArrowUp", 200], [120, "KeyX", 100]], 10);
  for (const d of [250, 400]) { await back(); await onB(130); await g.key("ArrowRight", 350); await wait(500);
    await run("up-right-" + d, [[0, "ArrowUp", 150], [100, "KeyX", 80], [100 + d, "ArrowRight", 120], [180 + d, "KeyX", 80], [600 + d, "ArrowRight", 700]], 14); await g.key("ArrowUp", 1200); await g.shot("climb-" + d); }
  // the real Wallmasters
  const T = 22805640, S = 848, code = on => g.p.evaluate(([T, S, on]) => { const w = new Int32Array(Module.wasmMemory.buffer); console.log("LAB flags were", w[(T + 48 * S - 8) >> 2], w[(T + 207 * S - 8) >> 2]); for (const i of [48, 207]) w[(T + i * S - 8) >> 2] = on ? 128 : 0; }, [T, S, on]);
  for (const on of [false, true]) { await code(on); const n = on ? "code" : "as-it-is"; await go(52, 0x20, n); for (let i = 0; i < 14; i++) { await life(); await g.key(["ArrowLeft", "ArrowDown", "ArrowLeft", "ArrowUp", "ArrowUp", "ArrowRight", "ArrowLeft"][i % 7], 700); await wait(900); await g.shot(n + "-" + i); } }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
