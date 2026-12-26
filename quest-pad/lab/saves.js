const { open, play } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await g.p.waitForTimeout(22000); await g.shot("first");
  await g.key("ArrowRight"); await g.shot("right"); await g.key("KeyZ"); await g.key("KeyZ"); await g.shot("named"); await g.key("Enter"); await g.p.waitForTimeout(2500); await g.shot("entered"); await g.key("Enter"); await g.p.waitForTimeout(6000); await g.shot("game");
  const plain = p => g.p.evaluate(p => { const b = FS.readFile(p).subarray(4), out = new Uint8Array(400000); let n = 4078; for (let p = 0; p < b.length - 2;) { const fl = b[p++]; for (let k = 0; k < 8 && p < b.length - 1; k++) { if (fl >> k & 1) { out[n++] = b[p++]; continue; } const at = b[p] | (b[p + 1] & 0xf0) << 4, len = (b[p + 1] & 15) + 3, back = (n - at & 4095) || 4096; p += 2; for (let j = 0; j < len; j++, n++) out[n] = out[n - back]; } } return [...out.subarray(4078, 4078 + 900)].map(x => x > 31 && x < 127 ? String.fromCharCode(x) : ".").join(""); }, p);
  const files = () => g.p.evaluate(() => FS.readdir("/local/saves").filter(n => n[0] !== "."));
  let f = await files(); console.log("LAB files", JSON.stringify(f)); const sav = f.find(n => /sav$/.test(n)); console.log("LAB plain", await plain("/local/saves/" + sav));
  await g.p.evaluate(async sav => { const b = FS.readFile("/local/saves/" + sav); let o = FS.readFile("/local/saves/order.txt", { encoding: "utf8" }); for (let i = 2; i < 10; i++) { const n = sav.replace(".sav", i + ".sav"); FS.writeFile("/local/saves/" + n, b); o = o.trimEnd() + "\n" + n + "\n"; } FS.writeFile("/local/saves/order.txt", o); await new Promise(r => FS.syncfs(false, r)); }, sav);
  await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again(); await g.p.waitForTimeout(22000); await g.shot("again");
  await g.key("Enter"); await g.p.waitForTimeout(2000); await g.shot("again-enter"); await g.p.waitForTimeout(3000); await g.shot("again-later"); console.log("LAB files", JSON.stringify(await files()));
  // without a quest named in the address
  await g.p.goto("https://web.zquestclassic.com/play/", { waitUntil: "domcontentloaded" }); await g.again(); await g.p.waitForTimeout(22000); await g.shot("plain");
  for (const k of ["Enter", "Enter", "ArrowDown", "ArrowDown", "ArrowDown", "ArrowRight", "ArrowRight", "KeyW", "KeyQ"]) { await g.key(k); await g.p.waitForTimeout(1500); await g.shot("p-" + k); }
  console.log("LAB files", JSON.stringify(await files()));
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
