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
  const T = 22805640, S = 848; await g.p.evaluate(([T, S]) => { const w = new Int32Array(Module.wasmMemory.buffer); for (let i = 20; i < 400; i++) w[(T + i * S - 8) >> 2] |= 128; }, [T, S]);
  const only = list => g.p.evaluate(list => { const b = Module.wasmMemory.buffer, u = new Uint8Array(b), w = new Uint32Array(b), at = w[(w[2760548 >> 2] + 272) >> 2]; for (const i of [19, 56, 89, 91, 121, 130, 132, 133, 134, 153, 210]) u[at + (i >> 3)] &= ~(1 << (i & 7)); for (const i of list) u[at + (i >> 3)] |= 1 << (i & 7); }, list);
  const B = "KeyX", L = "ArrowLeft";
  const keys = () => g.p.evaluate(() => { const b = Module.wasmMemory.buffer; new Uint16Array(b)[((new Uint32Array(b)[2760548 >> 2] + 518) >> 1) + 5] = 9; });
  await only([89, 130]); await go(11, 0x05, "door"); await life(); await keys(); await stand(200, 80); await g.key("ArrowRight", 600); await wait(800); await g.shot("door"); console.log("LAB at the door", await where());
  await stand(224, 16); for (let i = 0; i < 3; i++) { await life(); await g.key("ArrowDown", 60); await wait(250); const a = await where(); g.key(B, 80); await wait(400); await g.shot("roof-" + i); await wait(2500); console.log("LAB roof", a, "to", await where()); if (+(await where()).split(" ")[1] > 100) break; }
  await g.shot("landed"); await life(); await g.key("ArrowLeft", 1500); await g.shot("left"); console.log("LAB left", await where()); await g.key("ArrowDown", 900); await wait(3000); await g.shot("down"); console.log("LAB down", await where());
  // the arrow maze: left, down, down, right
  for (const [k, ms] of [["ArrowLeft", 1800], ["ArrowDown", 3200], ["ArrowDown", 3200], ["ArrowRight", 3200]]) { await life(); await g.key(k, ms); await wait(2200); console.log("LAB maze", k, await where()); await g.shot("maze-" + k); }
  await only([89, 130]); await go(11, 0x05, "switch"); await stand(190, 80); await g.key("KeyS", 120); await wait(1500); await g.shot("zelda");
  for (let i = 0; i < 12; i++) { await life(); await stand(172, 64 + 16 * (i % 3)); await g.key(L, 60); await wait(150); g.key(B, 60); await wait(160); if (i < 4) await g.shot("fired-" + i); await wait(1200); const a = await where(); console.log("LAB shot", i, "to", a); if (+a.split(" ")[0] < 130) break; } await g.shot("swapped");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
