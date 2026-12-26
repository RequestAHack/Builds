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
  await g.p.waitForTimeout(15000);
  const answer = async () => { await g.say({ t: "worker", code: fs.readFileSync("../quest-pad/app/src/main/assets/ext/engine.js", "utf8") }); await g.say({ t: "bar", show: false }); await g.say({ t: "quest", name: "" }); };
  await send(B); await register(5); await say("B one"); await send(B + "&new=1"); await g.shot("new"); await register(7); await say("B two");
  const see = async (u, q, w) => { await send(u, q); await g.p.waitForTimeout(3000); console.log("LAB", w, await g.p.evaluate(() => location.search + " " + JSON.stringify(Module.arguments))); await g.shot(w); await g.key("Enter"); await g.p.waitForTimeout(2000); await g.shot(w + "-enter"); };
  await see(B + "&list=1", "", "list"); await g.key("Enter"); await g.p.waitForTimeout(15000); await g.shot("chosen"); await say("end");
  await g.p.goto(B, { waitUntil: "domcontentloaded" }); await answer(); await g.p.waitForTimeout(6000); console.log("LAB moved to", g.p.url()); await answer(); await g.p.waitForTimeout(20000); await g.shot("fallback"); await g.key("Enter"); await g.p.waitForTimeout(2000); await g.shot("fallback-enter");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
