// "A Boy and His Cursor": what its page says, its quest file, and what its mouse does.
const { open } = require("./lab.js"), zlib = require("zlib");
(async () => {
  const D = "https://data.zquestclassic.com/", h = { origin: "https://example.com" };
  const m = Object.values(await (await fetch(D + "manifest.json", { headers: h })).json()), q = m.find(x => /boy and his cursor/i.test(x.name));
  console.log("LAB", JSON.stringify(q).slice(0, 6000));
  const rel = q.releases[0], qst = rel.resources.filter(r => /\.qst$/i.test(r)); console.log("LAB files", JSON.stringify(rel).slice(0, 800));
  const b = Buffer.from(await (await fetch(D + [q.id, rel.name, qst[qst.length - 1]].map(encodeURI).join("/"), { headers: h })).arrayBuffer()); console.log("LAB quest", b.length, b.slice(0, 40).toString("latin1"));
  const g64 = zlib.gzipSync(b).toString("base64"); if (g64.length < 9e6) for (let i = 0; i < g64.length; i += 60000) console.log("QST", g64.slice(i, i + 60000));
  const g = await open("https://web.zquestclassic.com/play/?open=" + q.id, "t.qst"), wait = ms => g.p.waitForTimeout(ms);
  await g.say({ t: "quest", name: "" }); await wait(25000); await g.shot("start");
  for (const k of ["ArrowRight", "KeyZ", "KeyZ", "Enter"]) await g.key(k); await wait(2500); await g.key("Enter"); await wait(6000); await g.shot("in");
  for (let i = 0; i < 8; i++) { await g.key(i % 2 ? "Enter" : "KeyZ"); await wait(1500); } await g.shot("in2");
  const r = await g.p.evaluate(() => { const r = document.querySelector("canvas").getBoundingClientRect(); return [r.left, r.top, r.width, r.height]; }), at = (x, y) => [r[0] + x / 320 * r[2], r[1] + y / 240 * r[3]];
  await g.p.mouse.move(...at(160, 120)); await wait(500); await g.shot("moved"); await g.p.mouse.down(); await wait(300); await g.shot("pressed"); await g.p.mouse.move(...at(220, 100), { steps: 10 }); await wait(300); await g.shot("dragged"); await g.p.mouse.up(); await wait(500); await g.shot("let-go");
  for (const [n, x, y] of [["block", 110, 148], ["boy", 78, 165], ["gem", 250, 180]]) { await g.p.mouse.move(...at(x, y)); await wait(300); await g.p.mouse.down(); await wait(300); await g.shot(n + "-down"); await g.p.mouse.move(...at(200, 120), { steps: 15 }); await wait(400); await g.shot(n + "-drag"); await g.p.mouse.up(); await wait(500); await g.shot(n + "-up"); }
  await g.p.mouse.move(...at(110, 148)); await g.p.mouse.down({ button: "right" }); await wait(400); await g.shot("right-down"); await g.p.mouse.up({ button: "right" }); await wait(400); await g.shot("right-up");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
