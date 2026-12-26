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
  await send(B); console.log("LAB at", g.p.url()); await g.shot("start"); await g.key("Enter"); await g.p.waitForTimeout(2000); await g.shot("list"); await g.key("Enter"); await g.p.waitForTimeout(12000); await g.shot("chosen"); await g.key("KeyZ"); await g.p.waitForTimeout(3000); await g.shot("plays"); await say("end");
  console.log("LAB told", "open", await g.p.evaluate(() => JSON.stringify({args: Module.arguments, prog: typeof programArgs === "undefined" ? null : programArgs, hook: String(window.zcTestBeforeMain).slice(0, 80), search: location.search})));
  await g.p.goto(B.split("?")[0] + "?list=quests/purezc/618"); await g.p.waitForTimeout(40000); await g.shot("bare"); console.log("LAB told", "bare", await g.p.evaluate(() => JSON.stringify({args: Module.arguments, prog: typeof programArgs === "undefined" ? null : programArgs, hook: String(window.zcTestBeforeMain).slice(0, 80), search: location.search})));
  const src = await g.p.evaluate(async () => { const out = []; for (const e of performance.getEntriesByType("resource")) if (/\.m?js/.test(e.name) && e.name.startsWith(location.origin)) { const t = await (await fetch(e.name)).text(); for (const k of ["location.search", "URLSearchParams", "zcTestBeforeMain"]) { let i = -1; while ((i = t.indexOf(k, i + 1)) >= 0) out.push(e.name.split("/").pop() + " " + k + " " + t.slice(Math.max(0, i - 150), i + 200).replace(/\s+/g, " ")); } } return out; });
  for (const l of src) if (!l.startsWith("main.js")) console.log("LAB src", l);
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
