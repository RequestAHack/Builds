const { open } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await g.p.waitForTimeout(15000);
  const t = await g.p.evaluate(async () => (await (await fetch("/main.js")).text()));
  for (const k of ["configureMount", "callMain", "location.search", "URLSearchParams", "\"open\"", "-quest", "arguments", "\"-"]) { let i = -1, n = 0; while ((i = t.indexOf(k, i + 1)) >= 0 && n++ < 5) console.log("LAB", k, "@" + i, t.slice(Math.max(0, i - 350), i + 450).replace(/\s+/g, " ")); }
  console.log("LAB args", await g.p.evaluate(() => JSON.stringify([programArgs, Module.arguments])));
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
