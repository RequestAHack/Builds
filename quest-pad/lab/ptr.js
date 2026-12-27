// The pointer search on Panoply's bombs over three starts, and which counter the screen shows as bombs.
const { open, play } = require("./lab.js");
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=quests/purezc/618", g = await open(U, ""); const got = new Map(); let id = 100;
  await g.p.exposeFunction("labCheat", m => { got.set(m.id, m); });
  const listen = () => g.p.evaluate(() => document.addEventListener("questpad-app", e => { const m = JSON.parse(e.detail); if (m.t === "cheat") labCheat(m); }));
  const ask = async m => { const n = ++id, t = Date.now(); await g.say({ t: "cheat", id: n, ...m }); while (!got.has(n) && Date.now() - t < 200000) await g.p.waitForTimeout(50); const r = got.get(n) || { error: "NO ANSWER" }; console.log("LAB", m.op, Date.now() - t, "ms", r.error || "", "kept", r.kept, "ways", r.ways ? r.ways.length / 8 : "?"); return r; };
  const show = r => { for (let i = 0; i < Math.min(r.ways.length, 96); i += 8) console.log("LAB way", r.ways.slice(i, i + 3 + r.ways[i + 2]).join(" ")); console.log("LAB the right one is number", Array.from({ length: r.ways.length / 8 }, (_, i) => i).find(i => r.ways[i * 8] === 2760548 && r.ways[i * 8 + 3] === 522)); };
  const at = () => g.p.evaluate(() => new Uint32Array(wasmMemory.buffer)[2760548 / 4] + 522);
  const begin = async n => { if (n) { await g.p.goto(U, { waitUntil: "domcontentloaded" }); await g.again(); } await listen(); await g.say({ t: "quest", name: "" }); if (n) await g.p.waitForTimeout(25000); else await play(g); for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150); await g.p.waitForTimeout(4000); };
  await begin(0); console.log("LAB bombs at", await at()); await g.shot("before");
  console.log("LAB counters", await g.p.evaluate(() => { const w = new Uint16Array(wasmMemory.buffer), c = (new Uint32Array(wasmMemory.buffer)[2760548 / 4] + 518) / 2; return [...w.slice(c - 128, c + 64)].join(" "); }));
  await ask({ op: "ptrkeep", at: await at() });
  await g.p.evaluate(() => { const w = new Uint16Array(wasmMemory.buffer), c = (new Uint32Array(wasmMemory.buffer)[2760548 / 4] + 518) / 2; [2, 3, 5, 6].forEach((k, i) => { w[c + k] = 41 + i; }); }); await g.p.waitForTimeout(1500); await g.shot("counters");
  await begin(1); console.log("LAB bombs at", await at()); let r = await ask({ op: "state" }); r = await ask({ op: "ptrfind", at: await at(), offset: 0x1000, levels: 3 }); show(r);
  await begin(2); console.log("LAB bombs at", await at()); r = await ask({ op: "ptrcheck", at: await at() }); show(r);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
