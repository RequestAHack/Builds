// How the engine shows that its inventory is open, and what F6 does from there.
const { open, play } = require("./lab.js"), online = process.env.ONLINE;
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=" + (online || "/questpad/t.qst"), g = await open(U, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  if (online) await g.say({ t: "quest", name: "" }); await play(g);
  if (online) { for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await wait(1800); } for (let i = 0; i < 24; i++) { await g.key("ArrowUp", 900); await wait(900); } for (let i = 0; i < 12; i++) { await g.key("KeyZ", 120); await wait(900); } }
  await g.shot("play");
  const look = k => g.p.evaluate(k => { const m = new Int32Array(wasmMemory.buffer, 0, (stackSave() >> 2) - (1 << 18)); if (!window.__a) { window.__a = [m.slice(), null]; window.__ok = new Uint8Array(m.length).fill(1); return ""; }
    if (k && !__a[1]) __a[1] = m.slice(); const want = __a[k]; let n = 0; const l = [], small = v => v > -2000 && v < 2000; for (let i = 0; i < m.length; i++) if (__ok[i]) { if (m[i] !== want[i] || __a[1] && (__a[0][i] === __a[1][i] || !small(__a[0][i]) || !small(__a[1][i]))) __ok[i] = 0; else if (__a[1]) { n++; if (l.length < 120) l.push(i * 4 + ":" + __a[0][i] + ">" + __a[1][i]); } } return n + " " + l.join(" "); }, k);
  for (let i = 0; i < 6; i++) { if (i % 2) await g.key("ArrowLeft", 300); else await g.key("ArrowRight", 300); await wait(300); await look(0); await wait(200); await look(0); await g.key("Enter", 100); await wait(2500); if (!i) await g.shot("menu"); const r = await look(1); await g.key("ArrowRight", 100); await wait(300); console.log("LAB open", i, await look(1)); await g.key("Enter", 100); await wait(2500); }
  console.log("LAB closed", await look(0)); await g.key("Space", 150); await wait(2500); await g.shot("map"); console.log("LAB map", await look(0)); await g.key("Space", 150); await wait(2500); await g.shot("closed");
  const real = k => g.p.evaluate(k => { for (const t of ["keydown", "keyup"]) setTimeout(() => document.dispatchEvent(new KeyboardEvent(t, { bubbles: true, cancelable: true, code: "F6", key: "F6", keyCode: 117, which: 117 })), t === "keyup" ? 200 : 0); }, k);
  await g.key("Enter", 120); await wait(2500); await g.shot("menu-again"); await real(); await wait(700); await g.key("Enter", 100); await wait(3000); await g.shot("yes"); await wait(4000); await g.shot("over"); console.log("LAB over", await look(0)); await g.key("ArrowDown", 100); await wait(500); await g.shot("down"); await g.key("Enter", 100); await wait(6000); await g.shot("saved");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
