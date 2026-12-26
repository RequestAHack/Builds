// The code itself, from its file, on the running game: one press, one hundred.
const { open, play } = require("./lab.js"), fs = require("fs");
const k = {}; for (const m of fs.readFileSync("exp.cht", "utf8").matchAll(/^(\w+) = "(.*)"$/gm)) k[m[1]] = m[2];
const words = []; for (let i = 0; i < +k.cheats; i++) { const n = x => +(k[`cheat${i}_${x}`]); const off = (k[`cheat${i}_hakux_pointer`] || "").split(" ").filter(Boolean).map(x => parseInt(x, 16));
  words.push(n("memory_search_size"), n("cheat_type"), 0, 255, n("address"), n("value"), 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, off.length, ...[0, 1, 2, 3, 4].map(j => off[j] || 0)); }
(async () => {
  const U = "https://web.zquestclassic.com/play/?open=quests/purezc/618";
  const g = await open(U, "");
  const now = () => g.p.evaluate(() => { const u = new Uint32Array(wasmMemory.buffer), w = new Uint16Array(wasmMemory.buffer), p = u[2760548 / 4]; if (!p) return "no game"; const c = i => w[(p + 574 - 56 + i * 2) / 2]; return `xp ${c(28)} goal ${c(25)} attack ${c(22)} magic ${c(29)} life ${c(30)} hearts ${c(0)} note ${u[6000000]}`; });
  for (let n = 0; n < 2; n++) {
    if (n) { await g.p.goto(U, { waitUntil: "domcontentloaded" }); await g.again(); }
    await g.say({ t: "quest", name: "" }); await g.p.waitForTimeout(15000);
    await g.say({ t: "cheat", id: 1, op: "cheats", words }); console.log("LAB on before the game is there:", await now());
    await play(g); for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150);
    for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await g.p.waitForTimeout(1800); } await g.shot("out"); await g.say({ t: "cheat", id: 2, op: "cheats", words });
    await g.key("ArrowRight", 700); await g.p.waitForTimeout(1500); await g.shot("walk"); console.log("LAB before", await now());
    for (const ms of [60, 80, 120, 1500]) { await g.key("Space", ms); await g.p.waitForTimeout(600); console.log("LAB select held", ms, await now()); if (ms === 60) { await g.p.waitForTimeout(1200); await g.shot("one"); } }
    await g.p.waitForTimeout(1000); await g.shot("menu"); await g.key("ArrowDown"); await g.key("ArrowDown"); await g.p.waitForTimeout(300); await g.shot("pick"); await g.key("KeyZ"); await g.p.waitForTimeout(5000); await g.shot("after"); console.log("LAB after choosing", await now());
    for (let i = 0; i < 10; i++) await g.key("Space", 50 + 9 * i); console.log("LAB ten more", await now());
    await g.p.waitForTimeout(1500); await g.shot("end"); console.log("LAB a while later", await now());
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
