// A state as 1.6 kept it loads in 1.7, its sound goes on, and a menu closed without a tap leaves nothing behind.
const { open, play } = require("./lab.js");
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=/questpad/t.qst", g = await open(U, "t.qst"); let last; const wait = ms => g.p.waitForTimeout(ms);
  await g.p.exposeFunction("labApp", x => { last = x; });
  const listen = () => g.p.evaluate(() => document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "state") labApp(m); }));
  const loud = async () => { await g.p.evaluate(() => { window.__pcm = []; if (!window.__on) { window.__on = 1; document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "pcm") __pcm.push(m.data); }); } }); await g.say({ t: "listen", on: true }); await wait(2500); await g.say({ t: "listen", on: false });
    return g.p.evaluate(() => { let n = 0, q = 0; for (const d of __pcm) for (const v of new Int16Array(Uint8Array.from(atob(d), c => c.charCodeAt(0)).buffer)) { q += v * v; n++; } return n ? (20 * Math.log10(Math.sqrt(q / n) / 32768 + 1e-9)).toFixed(1) + " dB" : "no sound"; }); };
  const op = async (op, slot, ahead) => { last = null; await g.say({ t: "pause", on: true }); if (ahead) { await g.say({ t: "state", op: "ready", save: op === "save" }); await wait(ahead); } await g.say({ t: "state", op, slot }); for (let i = 0; i < 1500 && !last; i++) await wait(20); console.log("LAB", op, slot, last ? last.error || "ok" : "HUNG"); await g.say({ t: "pause", on: false }); await wait(600); };
  await listen(); await play(g); console.log("LAB sound", await loud()); await op("save", 1); await op("save", 2); await wait(4000);
  console.log("LAB as 1.6", await g.p.evaluate(async () => { const db = await new Promise(y => { const q = indexedDB.open("questpad-states", 1); q.onsuccess = () => y(q.result); }); const ask = q => new Promise(y => { q.onsuccess = () => y(q.result); });
    const key = (await ask(db.transaction("states").objectStore("states").getAllKeys())).find(k => k[1] === 1), st = await ask(db.transaction("states").objectStore("states").get(key)); const d = questpadLab.near.get(1).state.data;
    const pack = await new Response(new Blob([d.slice()]).stream().pipeThrough(new CompressionStream("gzip"))).blob(); await ask(db.transaction("states", "readwrite").objectStore("states").put({ head: st.head, pack, engine: st.engine, at: st.at }, key)); return JSON.stringify(key) + " " + pack.size; }));
  await g.key("ArrowRight", 600);
  for (let i = 0; i < 3; i++) { await g.say({ t: "pause", on: true }); await g.say({ t: "state", op: "ready", save: i % 2 === 0 }); await wait(i * 60); await g.say({ t: "pause", on: false }); await wait(500); } await g.shot("menus closed");
  await op("save", 3, 900); await op("save", 3, 0); await op("save", 3, 900); await op("load", 3, 0); await wait(3000);
  await g.p.goto(U, { waitUntil: "domcontentloaded" }); await g.again(); await listen(); await wait(28000);
  await op("load", 1, 0); console.log("LAB sound", await loud()); await g.shot("old"); await g.key("ArrowRight", 700); await g.shot("walks"); await op("load", 1, 900); console.log("LAB sound", await loud()); await op("load", 3, 900); await op("load", 2, 50); console.log("LAB sound", await loud()); await g.key("ArrowLeft", 700); await g.shot("end");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
