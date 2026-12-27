// The code itself, from its file, on the running game: one press, one hundred.
const { open, play } = require("./lab.js"), fs = require("fs");
const k = {}; for (const m of fs.readFileSync("exp.cht", "utf8").matchAll(/^(\w+) = "(.*)"$/gm)) k[m[1]] = m[2];
const words = []; for (let i = 0; i < +k.cheats; i++) { const n = x => +(k[`cheat${i}_${x}`]); const off = (k[`cheat${i}_hakux_pointer`] || "").split(" ").filter(Boolean).map(x => parseInt(x, 16));
  words.push(n("memory_search_size"), n("cheat_type"), 0, 255, n("address"), n("value"), 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, off.length, ...[0, 1, 2, 3, 4].map(j => off[j] || 0)); }
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=quests/purezc/618";
  const g = await open(U, "");
  const now = () => g.p.evaluate(() => { const u = new Uint32Array(wasmMemory.buffer), w = new Uint16Array(wasmMemory.buffer), p = u[2760548 / 4]; if (!p) return "no game"; const c = i => w[(p + 574 - 56 + i * 2) / 2]; return `xp ${c(28)} goal ${c(25)} attack ${c(22)} magic ${c(29)} life ${c(30)} hearts ${c(0)} note ${u[6000000]}`; });
  for (let n = 0; n < 1; n++) {
    if (n) { await g.p.goto(U, { waitUntil: "domcontentloaded" }); await g.again(); }
    await g.say({ t: "quest", name: "" }); await g.p.waitForTimeout(15000);
    await g.say({ t: "cheat", id: 1, op: "cheats", words }); console.log("LAB on before the game is there:", await now());
    await play(g); for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150);
    for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await g.p.waitForTimeout(1800); } await g.shot("out"); await g.say({ t: "cheat", id: 2, op: "cheats", words });
    await g.key("ArrowRight", 700); await g.p.waitForTimeout(1500); await g.shot("walk"); console.log("LAB before", await now());
    const set = o => g.p.evaluate(o => { const w = new Uint16Array(wasmMemory.buffer), c = (new Uint32Array(wasmMemory.buffer)[2760548 / 4] + 518) / 2; const was = [...w.slice(c, c + 8)].join(" "); for (const k in o) w[c + +k] = o[k]; return was; }, o);
    for (let i = 0; i < 24; i++) { await g.key("ArrowUp", 900); await g.p.waitForTimeout(900); }
    const off = async () => { await g.say({ t: "cheat", id: 5, op: "cheats", words: [] }); };
    console.log("LAB with the code", await set({})); await g.shot("with"); await off(); await set({ 6: 26, 2: 21 });
    for (let i = 0; i < 12; i++) { await g.key("KeyZ", 120); await g.p.waitForTimeout(900); }
    const thrown = async w => { for (let i = 0; i < 4; i++) { await g.key("KeyX", 150); await g.p.waitForTimeout(1500); } console.log("LAB after four bombs,", w, await set({})); await g.shot(w.replace(/ /g, "-")); };
    await thrown("no code"); await g.say({ t: "cheat", id: 6, op: "cheats", words }); await g.p.waitForTimeout(400); await thrown("code on"); await off(); await thrown("code off again");
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
