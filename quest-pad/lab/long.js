// A long game's save: its quest's path is far from the start. It must still go aside when another quest opens, and come back.
const { open } = require("./lab.js"), fs = require("fs");
const s = fs.readFileSync("../quest-pad/app/src/main/assets/ext/saves.js", "utf8"), i = s.indexOf("  function unpack(file)"), tools = s.slice(i, s.indexOf("  const questOf = path", i));
(async () => {
  const site = "https://web.zquestclassic.com/play/", A = site + "?open=/questpad/t.qst", B = site + "?open=quests/purezc/416";
  const g = await open(A, "t.qst");
  const files = async w => console.log("LAB", w, await g.p.evaluate(() => { const o = {}; for (const d of ["/local/saves", ...(() => { try { return FS.readdir("/local/questpad-saves").filter(n => n[0] !== ".").map(n => "/local/questpad-saves/" + n); } catch { return []; } })()]) o[d.replace("/local/", "")] = FS.readdir(d).filter(n => /sav$/.test(n)); return JSON.stringify(o) + " " + Module.arguments; }));
  const go = async (u, q) => { await g.p.goto(u, { waitUntil: "domcontentloaded" }); await g.say({ t: "worker", code: fs.readFileSync("../quest-pad/app/src/main/assets/ext/engine.js", "utf8") }); await g.say({ t: "bar", show: false }); if (q) { const b = fs.readFileSync("test.qst").toString("base64"); for (let i = 0; i < b.length; i += 524288) await g.say({ t: "chunk", data: b.slice(i, i + 524288) }); } await g.say({ t: "quest", name: q || "" }); await g.p.waitForTimeout(25000); };
  const begin = async n => { for (let i = 0; i < n; i++) await g.key("ArrowRight"); await g.key("KeyZ"); await g.key("KeyZ"); await g.key("Enter"); await g.p.waitForTimeout(4000); };
  await g.p.waitForTimeout(22000); await begin(3); await files("A begun");
  console.log("LAB longer", await g.p.evaluate(async t => { const { unpack, pack, pathIn } = (0, eval)("(() => {" + t + "; return { unpack, pack, pathIn }; })()"); const n = "/local/saves/" + FS.readdir("/local/saves").find(n => /sav$/.test(n)), d = unpack(FS.readFile(n)), at = pathIn(d), was = at.from, o = new Uint8Array(d.length + 9000); o.set(d.subarray(0, was - 2)); o.set(d.subarray(was - 2), was - 2 + 9000); FS.writeFile(n, pack(o)); await new Promise(r => FS.syncfs(false, r)); return was + " to " + pathIn(unpack(FS.readFile(n))).from + " " + at.path; }, tools));
  await go(B); await files("B opened"); await g.shot("B"); await begin(5); await files("B begun");
  await go(A, "t.qst"); await files("A again");
  await go(B); await files("B again"); await g.shot("B-again");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
