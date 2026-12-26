// Each quest its own saves, nothing ever lost.
const { open } = require("./lab.js"), fs = require("fs");
(async () => {
  const site = "https://web.zquestclassic.com/play/", A = site + "?open=/questpad/t.qst", B = site + "?open=quests/purezc/618", C = site + "?open=/questpad/second.qst";
  const g = await open(A, "t.qst"); let name = "t.qst";
  const files = () => g.p.evaluate(() => { const o = {}; for (const d of ["/local/saves", ...(() => { try { return FS.readdir("/local/questpad-saves").filter(n => n[0] !== ".").map(n => "/local/questpad-saves/" + n); } catch { return []; } })()]) o[d.replace("/local/", "")] = FS.readdir(d).filter(n => n[0] !== ".").map(n => n === "order.txt" ? "order:" + FS.readFile(d + "/" + n, { encoding: "utf8" }).trim().split("\n").filter(Boolean).length : n); return o; });
  const say = async w => console.log("LAB", w, JSON.stringify(await files()));
  const go = async (u, q) => { await g.p.goto(u, { waitUntil: "domcontentloaded" }); await g.again(); if (q !== undefined) { await g.p.evaluate(() => 0); await g.say({ t: "quest", name: q }); } await g.p.waitForTimeout(18000); };
  const send = async (u, q) => { await g.p.goto(u, { waitUntil: "domcontentloaded" }); await g.say({ t: "worker", code: fs.readFileSync("../quest-pad/app/src/main/assets/ext/engine.js", "utf8") }); await g.say({ t: "bar", show: false }); if (q) { const b = fs.readFileSync("test.qst").toString("base64"); for (let i = 0; i < b.length; i += 524288) await g.say({ t: "chunk", data: b.slice(i, i + 524288) }); } await g.say({ t: "quest", name: q || "" }); await g.p.waitForTimeout(20000); };
  const register = async n => { for (let i = 0; i < n; i++) await g.key("ArrowRight"); await g.key("KeyZ"); await g.key("KeyZ"); await g.key("Enter"); await g.p.waitForTimeout(4000); };
  await g.p.waitForTimeout(20000); await register(3); await say("A, one save");
  await send(B); await g.shot("B"); await register(5); await say("B, one save");
  await send(A, "t.qst"); await g.shot("A-again"); await say("A again");
  await send(C, "second.qst"); await register(7); await say("C, one save");
  await send(B); await say("B again"); await g.shot("B-again");
  // many saves of one quest: the name page, back from it, and the pages of the list
  await send(A, "t.qst");
  await g.p.evaluate(async () => { const d = "/local/saves/", s = FS.readdir(d).find(n => /sav$/.test(n)), b = FS.readFile(d + s), l = [s]; for (let i = 2; i < 8; i++) { FS.writeFile(d + s.replace(".sav", i + ".sav"), b); l.push(s.replace(".sav", i + ".sav")); } FS.writeFile(d + "order.txt", l.join("\n") + "\n"); await new Promise(r => FS.syncfs(false, r)); });
  await send(A, "t.qst"); await say("A with seven"); await g.again(); await g.p.waitForTimeout(18000); console.log("LAB at", g.p.url()); await g.shot("many");
  await g.key("Enter"); await g.p.waitForTimeout(1500); await g.shot("list"); for (const k of ["ArrowRight", "ArrowRight"]) { await g.key(k); await g.p.waitForTimeout(900); await g.shot("m-" + k); }
  await g.key("Enter"); await g.p.waitForTimeout(6000); await g.shot("chosen");
  await send(A + "&new=1", "t.qst"); await g.shot("new"); await register(9); await say("A, a new one"); await g.shot("new-game");
  await send(A, "t.qst"); await say("A with eight"); await g.p.waitForTimeout(3000); console.log("LAB at", g.p.url());
  await send(B); await register(2); await send(B + "&new=1"); await register(4); await send(B); await g.p.waitForTimeout(18000); console.log("LAB at", g.p.url()); await say("B with two"); await g.key("Enter"); await g.p.waitForTimeout(1500); await g.shot("b-list"); await g.key("Enter"); await g.p.waitForTimeout(12000); await g.shot("b-chosen");
  await send(C, "second.qst"); await say("C again");
  await send(site); await say("the website, no quest"); await g.key("Enter"); await g.p.waitForTimeout(1500); await g.shot("all");
  await send(B); await say("B at last");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
