// Which key of the pad is Ex4 (the partner stays / rejoins) in Panoply.
const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=quests/purezc/618", "");
  await g.say({ t: "quest", name: "" }); await play(g);
  console.log("LAB cfg", await g.p.evaluate(() => { const out = []; const walk = d => { for (const n of FS.readdir(d)) { if (n === "." || n === ".." || n === "proc" || n === "dev") continue; const p = (d === "/" ? "" : d) + "/" + n; try { const s = FS.stat(p); if (FS.isDir(s.mode)) { if (p.split("/").length < 5) walk(p); } else if (/\.cfg$/.test(n)) out.push(p + ": " + FS.readFile(p, { encoding: "utf8" }).split("\n").filter(l => /key|ex\d|btn/i.test(l)).join(" | ")); } catch (e) {} } }; walk("/"); return out.join(" ## "); }));
  for (let i = 0; i < 14; i++) await g.key(i % 3 ? "KeyZ" : "Enter", 150);
  for (let i = 0; i < 24; i++) { await g.key("KeyZ", 100); await g.p.waitForTimeout(1800); }
  for (let i = 0; i < 30; i++) { await g.key("ArrowUp", 900); await g.p.waitForTimeout(900); }
  for (let i = 0; i < 8; i++) { await g.key("KeyZ", 150); await g.p.waitForTimeout(1500); }
  await g.key("ArrowUp", 800); await g.shot("land");
  const heap = () => g.p.evaluate(() => { const u = new Uint32Array(wasmMemory.buffer), w = new Uint16Array(wasmMemory.buffer), p = u[2760548 / 4]; return "life " + w[(p + 574 - 56) / 2]; });
  for (const [b, c] of [["L", "KeyQ"], ["R", "KeyW"], ["X", "KeyA"], ["Y", "KeyS"], ["L2", "KeyD"], ["R2", "KeyC"]]) {
    await g.key(c, 150); await g.p.waitForTimeout(500); await g.key("ArrowRight", 700); await g.p.waitForTimeout(400); await g.shot(b + "-right"); console.log("LAB", b, c, await heap());
    await g.key("ArrowLeft", 700); await g.p.waitForTimeout(400); await g.shot(b + "-left");
  }
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
