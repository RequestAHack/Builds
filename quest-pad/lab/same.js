// What must be held still for two starts of the engine to come out the same?
const { open } = require("./lab.js");
(async () => {
  const g = await open("https://web.zquestclassic.com/play/?open=/questpad/t.qst", "t.qst");
  await g.p.addInitScript(() => {
    let v = ""; try { v = localStorage.labHold || ""; } catch {}
    window.__hold = v;
    if (v.includes("r")) {
      let s = 1; Math.random = () => (s = s * 48271 % 2147483647) / 2147483647;
      crypto.getRandomValues = a => { const b = new Uint8Array(a.buffer, a.byteOffset, a.byteLength); for (let i = 0; i < b.length; i++) b[i] = Math.random() * 256; return a; };
    }
    if (v.includes("d")) { const D = Date; window.Date = class extends D { constructor(...a) { if (a.length) super(...a); else super(1.7e12); } static now() { return 1.7e12; } }; }
    if (v.includes("p")) { let t = 1000; performance.now = () => t += 0.05; }
  });
  for (const hold of ["r", "r", "r", "rd", "rd", "rd", "rdp", "rdp", "rdp", "rdp"]) {
    await g.p.evaluate(h => { localStorage.labHold = h; }, hold);
    await g.p.reload({ waitUntil: "domcontentloaded" }); await g.again();
    let t = [];
    for (let i = 0; i < 300; i++) { await g.p.waitForTimeout(100); t = await g.p.evaluate(() => { try { return Object.keys(PThread.pthreads); } catch { return []; } }).catch(() => []); if (t.length >= 8) break; }
    await g.p.waitForTimeout(3000);
    console.log("LAB", hold, JSON.stringify(t.slice(6)), await g.p.evaluate(() => { try { return Asyncify.currData; } catch (e) { return "" + e; } }));
  }
  await g.shot("held");
  await g.b.close();
})().catch(e => { console.log("LAB failed", e); process.exit(1); });
