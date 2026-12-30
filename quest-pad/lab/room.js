// Goes straight to a room (Continue there), to try a way through it and a cheat on what lives in it.
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=" + online, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await play(g);
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 12; i++) { await g.key("ArrowUp", 900); await wait(900); }
  for (let i = 0; i < 26; i++) { await g.key("KeyZ", 120); await wait(1000); } for (let i = 0; i < 5; i++) { await g.key("KeyZ", 120); await wait(700); await g.key("ArrowDown", 200); await wait(700); } await g.shot("field");
  const own = await g.p.evaluate(() => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), p = new Uint32Array(b)[2760548 >> 2]; return Array.from(u.subarray(p + 1010, p + 1040)); });
  console.log("LAB from 1010", own.join(" ")); const found = { at: 1028 };
  const items = list => g.p.evaluate(list => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), at = w[(w[2760548 >> 2] + 272) >> 2]; for (const i of list) u[at + (i >> 3)] |= 1 << (i & 7); }, list);
  const onB = n => g.p.evaluate(n => { const b = Module.wasmMemory.buffer; new Int16Array(b)[(new Uint32Array(b)[2760548 >> 2] + 6922) >> 1] = n; }, n);
  const life = () => g.p.evaluate(() => { const b = Module.wasmMemory.buffer; new Uint16Array(b)[(new Uint32Array(b)[2760548 >> 2] + 518) >> 1] = 128; });
  let quits = 0;
  const f6 = async () => { await g.p.evaluate(() => { for (const t of ["keydown", "keyup"]) setTimeout(() => document.dispatchEvent(new KeyboardEvent(t, { bubbles: true, cancelable: true, code: "F6", key: "F6", keyCode: 117, which: 117 })), t === "keyup" ? 120 : 0); }); await wait(1500); await g.key("Enter", 120); await wait(3000); };
  // Save and Quit, then the same game again: it starts where its record says
  const go = async (dmap, scr, name) => { await f6(); await g.key("ArrowDown", 100); await wait(300); 
    const put = () => g.p.evaluate(([dmap, scr, at]) => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), p = new Uint32Array(b)[2760548 >> 2]; u[p + at] = scr; u[p + at + 2] = dmap; u[p + at + 3] = 0; }, [dmap, scr, found.at]);
    await put(); await g.shot(name + "-over"); await g.key("Enter", 120); await wait(5000); await g.shot(name + "-title"); await g.key("Enter", 120); await wait(4000); await g.shot(name + "-files"); await g.key("Enter", 120); await wait(6000); await back(); await g.shot(name + "-there"); };
  const back = async () => { await f6(); await g.key("Enter", 120); await wait(5000); await life(); };
  // keys by the clock of the page itself: [when, key, how long]
  const run = async (name, keys, shots) => { await g.p.evaluate(keys => { for (const [t, code, ms] of keys) { setTimeout(() => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down: true }) })), t); setTimeout(() => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down: false }) })), t + ms); } }, keys); for (let i = 0; i < shots; i++) { await g.shot(name + "-" + i); await wait(60); } await wait(800); await g.shot(name + "-end"); };
  // where the hero stands: two numbers side by side, one of which goes with each walk
  const spots = [[4535591]];
  const stand = async (x, y) => { await g.p.evaluate(([l, x, y]) => { const w = new Int32Array(Module.wasmMemory.buffer); for (const [i] of l) { w[i] = x * 10000; w[i + 1] = y * 10000; } }, [spots, x, y]); await wait(700); };
  const where = () => g.p.evaluate(l => { const w = new Int32Array(Module.wasmMemory.buffer); return l.slice(0, 1).map(([i]) => [w[i] / 1e4, w[i + 1] / 1e4]).join(" "); }, spots);
  const dn = `(code, down) => document.dispatchEvent(new CustomEvent("questpad", { detail: JSON.stringify({ t: "key", code, down }) }))`;
  // plays by looking: steps of [what to wait for, delay, key, how long]
  const plays = (steps, ms) => g.p.evaluate(([i, steps, ms, dn]) => new Promise(done => { const key = eval(dn), t0 = performance.now(), log = []; let n = 0, last = "";
    const t = setInterval(() => { const w = new Int32Array(Module.wasmMemory.buffer), x = w[i] / 1e4, y = w[i + 1] / 1e4, now = performance.now() - t0, s = Math.round(x) + "," + Math.round(y); if (s !== last) log.push(Math.round(now) + ":" + (last = s));
      while (steps[n] && eval(steps[n][0])) { const [, d, k, h] = steps[n++]; log.push("[" + Math.round(now) + " " + k + "]"); setTimeout(() => key(k, true), d); setTimeout(() => key(k, false), d + h); if (d >= 0) break; }
      if (now > ms) { clearInterval(t); done(log.join(" ")); } }, 8); }), [spots[0][0], steps, ms, dn]);
  // how fast the inventory slides: one of the hero's numbers that are 1
  const cand = await g.p.evaluate(() => { const w = new Int32Array(Module.wasmMemory.buffer), r = []; for (let i = 4535591 - 100; i < 4535591 + 2500; i++) if (w[i] === 1 && !w[i + 2] && !w[i + 3] && !w[i + 4]) r.push(i); return r; });
  console.log("LAB may be the speed", cand.map(i => (i - 4535591) + ":" + i * 4).join(" "));
  const slide = () => g.p.evaluate(dn => new Promise(done => { const key = eval(dn), y = () => new Int32Array(Module.wasmMemory.buffer)[1869016 >> 2], t0 = performance.now(), r = []; let last = null; key("Enter", true); setTimeout(() => key("Enter", false), 90); setTimeout(() => { key("Enter", true); setTimeout(() => key("Enter", false), 90); }, 2600);
    const t = setInterval(() => { const v = y(), n = performance.now() - t0; if (v !== last) { r.push(Math.round(n) + ":" + v); last = v; } if (n > 5000) { clearInterval(t); done(r); } }, 2); }), dn);
  const plain = await slide(); console.log("LAB slides as it is", plain.length, plain.slice(0, 3).join(" "), "...", plain.slice(-3).join(" "));
  let speed = 0; for (const i of cand) { await g.p.evaluate(i => { new Int32Array(Module.wasmMemory.buffer)[i] = 60; }, i); const r = await slide(); console.log("LAB with", i * 4, r.join(" ").slice(0, 200)); if (r.length < 12 && r.length > 2) { speed = i; break; } await g.p.evaluate(i => { new Int32Array(Module.wasmMemory.buffer)[i] = 1; }, i); }
  console.log("LAB THE SPEED is at", speed * 4); await g.key("Enter", 90); await wait(400); await g.shot("inventory-at-once"); await g.key("Enter", 90); await wait(400); await g.shot("shut-at-once");
  // the room with two buttons: one stays on the left one, the other goes onto the right one; and over the pit by the hookshot
  await items([89, 130]); await go(11, 0x37, "buttons"); await stand(176, 48); await g.key("ArrowDown", 60); await wait(300); await g.shot("above-the-pit"); console.log("LAB above", await where()); await g.key("KeyX", 100); await wait(1500); await g.shot("over-the-pit"); console.log("LAB below", await where());
  await stand(32, 128); await g.shot("left-button"); await g.key("KeyC", 120); await wait(800); await g.shot("stays"); await stand(180, 128); await g.key("ArrowRight", 700); await wait(1200); await g.shot("both"); console.log("LAB at", await where());
  // the real Wallmasters: everything else there is made harmless, so that only they can take her away
  const T = 22805640, S = 848, code = on => g.p.evaluate(([T, S, on]) => { const w = new Int32Array(Module.wasmMemory.buffer); for (let i = 20; i < 400; i++) w[(T + i * S - 8) >> 2] |= 128; for (const i of [48, 207]) w[(T + i * S - 8) >> 2] = on ? 128 : 0; }, [T, S, on]);
  await go(52, 0x20, "walls");
  for (const on of [false, true, false, true]) { await code(on); await back(); const n = on ? "code" : "as-it-is"; let taken = 0;
    for (let i = 0; i < 12; i++) { await life(); await stand(...[[32, 64], [32, 96], [100, 32], [140, 32]][i % 4]); await g.key(["ArrowLeft", "ArrowLeft", "ArrowUp", "ArrowUp"][i % 4], 2200); await wait(600); const p = (await where()).split(",").map(Number); if (p[0] < 20 && p[1] < 20) taken++; if (i % 3 === 0) await g.shot(n + "-" + i + "-" + p.map(Math.round).join("x")); }
    console.log("LAB", n, "taken back to the start", taken, "of 12"); }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
